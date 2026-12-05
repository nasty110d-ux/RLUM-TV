package com.example.data.playback

import com.example.model.PlaybackServer
import com.example.model.ServerHealthStatus
import com.example.model.ServerProbeResult
import com.example.model.StreamProviderType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Probes configured provider servers simultaneously in parallel so playback
 * automatically selects healthy, low-latency streams and displays real-time audio/resolution
 * diagnostics.
 */
class StreamDiagnosticsService {

    private val probeClient: OkHttpClient = OkHttpClient.Builder()
        .dns(NxshaNetworkConfig.IPV4_FIRST_DNS)
        .dispatcher(
            Dispatcher().apply {
                maxRequests = 32
                maxRequestsPerHost = 6
            }
        )
        .connectionPool(ConnectionPool(20, 3, TimeUnit.MINUTES))
        .connectTimeout(3500, TimeUnit.MILLISECONDS)
        .readTimeout(4500, TimeUnit.MILLISECONDS)
        .callTimeout(5500, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    /**
     * Launches concurrent reachability & latency checks across every server simultaneously.
     */
    suspend fun probeServersSimultaneously(
        servers: List<PlaybackServer>,
        timeoutMs: Long = 6000L
    ): List<ServerProbeResult> = coroutineScope {
        if (servers.isEmpty()) return@coroutineScope emptyList()
        servers.map { server ->
            async(Dispatchers.IO) {
                withTimeoutOrNull(timeoutMs) {
                    probeSingleServer(server)
                } ?: ServerProbeResult(
                    serverId = server.id,
                    repoId = server.repoId,
                    serverName = server.name,
                    status = ServerHealthStatus.OFFLINE,
                    latencyMs = -1L,
                    httpCode = 408
                )
            }
        }.awaitAll()
    }

    private fun probeSingleServer(server: PlaybackServer): ServerProbeResult {
        val url = server.streamUrl.trim()
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return ServerProbeResult(
                serverId = server.id,
                repoId = server.repoId,
                serverName = server.name,
                status = ServerHealthStatus.OFFLINE,
                latencyMs = -1L,
                httpCode = 0
            )
        }

        // Direct verified HTTPS streams from Nxsha, Vega, or CloudStream are not Range-probed
        // simultaneously to avoid triggering HTTP 429 rate-limits on signed streaming CDNs.
        if ((server.repoId == NxshaProvider.PROVIDER_ID ||
                server.repoId.startsWith("vega:") ||
                server.repoId.startsWith("vega_") ||
                server.repoId.startsWith("cs_")) &&
            server.providerType != StreamProviderType.WEB_EMBED &&
            url.startsWith("https://", ignoreCase = true)
        ) {
            val syntheticLatency = 20L + NxshaResolutionPolicy.rankNear480pOrMore(server.resolutionLabel).toLong()
            return ServerProbeResult(
                serverId = server.id,
                repoId = server.repoId,
                serverName = server.name,
                status = ServerHealthStatus.ONLINE,
                latencyMs = syntheticLatency,
                httpCode = 200
            )
        }

        val startNanos = System.nanoTime()
        return runCatching {
            val reqBuilder = Request.Builder()
                .url(url)
                .get()
                .header("Range", "bytes=0-4095")
                .header(
                    "User-Agent",
                    server.headers["User-Agent"]
                        ?: "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                )
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            server.headers.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank() && !k.equals("User-Agent", ignoreCase = true)) {
                    reqBuilder.header(k, v)
                }
            }
            val getReq = reqBuilder.build()

            var code = 0
            var bodyBlocked = false
            probeClient.newCall(getReq).execute().use { resp ->
                code = resp.code
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                if (contentType.contains("text/html") || server.providerType == StreamProviderType.WEB_EMBED) {
                    val snippet = runCatching {
                        resp.body?.source()?.let { src ->
                            src.request(4096L)
                            src.buffer.clone().readString(
                                minOf(src.buffer.size, 4096L),
                                Charsets.UTF_8
                            )
                        }.orEmpty()
                    }.getOrDefault("")
                    if (EmbedStreamExtractor.isSoftErrorPageText(snippet)) {
                        bodyBlocked = true
                    }
                }
            }

            val elapsedMs = ((System.nanoTime() - startNanos) / 1_000_000L).coerceAtLeast(1L)
            val reachable = code in 200..399 && !bodyBlocked
            val status = when {
                !reachable -> ServerHealthStatus.OFFLINE
                elapsedMs <= 2400L -> ServerHealthStatus.ONLINE
                else -> ServerHealthStatus.SLOW
            }
            ServerProbeResult(
                serverId = server.id,
                repoId = server.repoId,
                serverName = server.name,
                status = status,
                latencyMs = if (reachable) elapsedMs else -1L,
                httpCode = if (bodyBlocked && code in 200..399) 403 else code
            )
        }.getOrElse {
            ServerProbeResult(
                serverId = server.id,
                repoId = server.repoId,
                serverName = server.name,
                status = ServerHealthStatus.OFFLINE,
                latencyMs = -1L,
                httpCode = 0
            )
        }
    }

    companion object {
        fun resolveServerAudioRank(
            server: PlaybackServer,
            preferredAudioLang: String = NxshaAudioPolicy.CODE_HINDI,
            originalLanguage: String = ""
        ): Int {
            val targetCode = NxshaAudioPolicy.normalizeCode(preferredAudioLang)
            val combinedAudioText = buildString {
                append(server.audioPriorityLabel).append(' ')
                server.supportedLanguages.forEach { append(it).append(' ') }
                append(server.qualityBadge)
            }
            val primaryCode = NxshaAudioPolicy.normalizeCode(server.audioPriorityLabel)
                .takeIf { it != NxshaAudioPolicy.CODE_DEFAULT }
                ?: NxshaAudioPolicy.normalizeCode(combinedAudioText)

            val lowerUrl = server.streamUrl.lowercase()
            val isEmbedWithHindiQuery = server.providerType == StreamProviderType.WEB_EMBED &&
                (lowerUrl.contains("lang=hi") || lowerUrl.contains("lang=hin"))
            val isEmbedWithEngQuery = server.providerType == StreamProviderType.WEB_EMBED &&
                (lowerUrl.contains("lang=en") || lowerUrl.contains("lang=eng"))

            val hasHindi = isEmbedWithHindiQuery ||
                primaryCode == NxshaAudioPolicy.CODE_HINDI ||
                NxshaAudioPolicy.normalizeCode(combinedAudioText) == NxshaAudioPolicy.CODE_HINDI
            val hasEnglish = isEmbedWithEngQuery ||
                primaryCode == NxshaAudioPolicy.CODE_ENG ||
                server.supportedLanguages.any { NxshaAudioPolicy.normalizeCode(it) == NxshaAudioPolicy.CODE_ENG } ||
                NxshaAudioPolicy.normalizeCode(combinedAudioText) == NxshaAudioPolicy.CODE_ENG
            val cleanOrig = originalLanguage.trim()
            val matchesOriginal = cleanOrig.isNotBlank() && (
                server.audioPriorityLabel.contains(cleanOrig, ignoreCase = true) ||
                    server.supportedLanguages.any { it.contains(cleanOrig, ignoreCase = true) } ||
                    primaryCode == NxshaAudioPolicy.CODE_DEFAULT
                )

            return when (targetCode) {
                NxshaAudioPolicy.CODE_ENG -> when {
                    hasEnglish -> 0
                    hasHindi -> 1
                    else -> 2
                }
                NxshaAudioPolicy.CODE_DEFAULT -> when {
                    matchesOriginal || (!hasHindi && !hasEnglish) -> 0
                    hasHindi -> 1
                    hasEnglish -> 2
                    else -> 3
                }
                else -> when {
                    // Default cascade: Hindi (0) -> English (1) -> Original Audio (2)
                    hasHindi -> 0
                    hasEnglish -> 1
                    else -> 2
                }
            }
        }

        /**
         * Ranks servers using real simultaneous probe results while strictly keeping direct
         * MP4/HLS streams ahead of any web embeds and respecting preferred audio & resolution order.
         */
        fun rankServersByHealth(
            servers: List<PlaybackServer>,
            probesById: Map<String, ServerProbeResult>,
            preferredPriority: String,
            preferredAudioLang: String = NxshaAudioPolicy.CODE_HINDI,
            targetResolutionCode: String = "",
            originalLanguage: String = ""
        ): List<PlaybackServer> {
            if (servers.isEmpty()) return servers
            val cleanPriority = preferredPriority.trim().lowercase()
            val hasExplicitRepo = cleanPriority.isNotBlank() &&
                cleanPriority != PlaybackProvider.PRIORITY_AUTO_HINDI_FIRST
            val cleanTargetRes = targetResolutionCode.trim().lowercase()
            val parsedTargetH = NxshaResolutionPolicy.parseHeight(cleanTargetRes) ?: 0
            val isExplicitTarget = cleanTargetRes.isNotBlank() &&
                cleanTargetRes != "auto" &&
                cleanTargetRes != "480p" &&
                parsedTargetH > 0
            val targetHeight = if (isExplicitTarget) parsedTargetH else 480

            return servers.sortedWith(
                compareBy<PlaybackServer> { srv ->
                    if (probesById[srv.id]?.status == ServerHealthStatus.OFFLINE) 1 else 0
                }.thenBy { srv ->
                    if (hasExplicitRepo && srv.repoId.equals(cleanPriority, ignoreCase = true)) 0 else 1
                }.thenBy { srv ->
                    // Direct Vega/CloudStream/Native streams ALWAYS stay ahead of Nxsha WEB_EMBED fallbacks
                    if (srv.providerType != StreamProviderType.WEB_EMBED) 0 else 1
                }.thenBy { srv ->
                    // #1 Priority: Preferred Audio Track (Hindi > English > Original)
                    resolveServerAudioRank(srv, preferredAudioLang, originalLanguage)
                }.thenBy { srv ->
                    // #2 Priority: Preferred Resolution Order (480p or higher always beats <480p)
                    val srvH = NxshaResolutionPolicy.parseHeight(srv.resolutionLabel) ?: 0
                    if (!isExplicitTarget) {
                        NetworkQualityAdvisor.resolutionLadderRank(srv.resolutionLabel)
                    } else if (srvH == targetHeight) {
                        0
                    } else if (srvH > 0) {
                        val sub480Penalty = if (srvH < NxshaResolutionPolicy.MIN_PREFERRED_HEIGHT &&
                            targetHeight >= NxshaResolutionPolicy.MIN_PREFERRED_HEIGHT
                        ) 10_000 else 10
                        sub480Penalty + kotlin.math.abs(srvH - targetHeight)
                    } else {
                        5000
                    }
                }.thenBy { srv ->
                    when (probesById[srv.id]?.status) {
                        ServerHealthStatus.ONLINE -> 0
                        ServerHealthStatus.SLOW -> 1
                        ServerHealthStatus.PROBING, null -> 2
                        ServerHealthStatus.OFFLINE -> 3
                    }
                }.thenBy { srv ->
                    if (srv.isPrimaryMirror) 0 else 1
                }.thenBy { srv ->
                    val lat = probesById[srv.id]?.latencyMs ?: Long.MAX_VALUE
                    if (lat > 0L) lat else Long.MAX_VALUE
                }
            )
        }

        /**
         * Diagnoses human-readable video resolution label from actual decoded video dimensions.
         */
        fun diagnoseResolutionLabel(width: Int, height: Int, requestedResolution: String): String {
            val effectiveHeight = when {
                height > 0 -> height
                width >= 3800 -> 2160
                width >= 1900 -> 1080
                width >= 1200 -> 720
                width >= 800 -> 480
                width >= 600 -> 360
                else -> 0
            }
            if (effectiveHeight <= 0) {
                return if (requestedResolution.equals("2160p", ignoreCase = true)) "4K" else requestedResolution.lowercase()
            }
            return when {
                effectiveHeight >= 2000 -> "4K"
                effectiveHeight >= 1000 -> "1080p"
                effectiveHeight >= 680 -> "720p"
                effectiveHeight >= 420 -> "480p"
                else -> "${effectiveHeight}p"
            }
        }

        /**
         * Formats active audio track label cleanly without internal fallback chains.
         */
        fun diagnoseAudioTrackLabel(
            detectedTrack: String?,
            requestedLangCode: String,
            audioTrackCount: Int = 0
        ): String {
            val cleanDetected = detectedTrack?.trim().orEmpty()
            val requestedLabel = PlaybackProvider().resolveAudioTrackLabel(requestedLangCode)
            return when {
                cleanDetected.isNotBlank() && audioTrackCount > 1 -> "$cleanDetected ($audioTrackCount tracks)"
                cleanDetected.isNotBlank() -> cleanDetected
                else -> requestedLabel
            }
        }
    }
}
