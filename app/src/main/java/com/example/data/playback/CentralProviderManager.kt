package com.example.data.playback

import com.example.core.ContentIdentityMatcher
import com.example.core.ProviderCapabilityProfile
import com.example.domain.provider.ProviderOrchestrator
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.PlaybackServer
import com.example.model.PreStreamTrackSummary
import com.example.model.ProviderHubState
import com.example.model.ServerHealthStatus
import com.example.model.ServerProbeResult
import com.example.model.StreamProviderType
import com.example.vega.VegaProviderRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class ProviderCircuitState(
    val providerKey: String,
    val consecutiveFailures: Int = 0,
    val openUntilMs: Long = 0L,
    val rateLimitedUntilMs: Long = 0L,
    val lastLatencyMs: Long = -1L
) {
    fun isBlocked(nowMs: Long = System.currentTimeMillis()): Boolean {
        return openUntilMs > nowMs || rateLimitedUntilMs > nowMs
    }
}

data class SourceMatchCandidate(
    val server: PlaybackServer,
    val probe: ServerProbeResult?,
    val audioMatchRank: Int,      // 0 = Hindi, 1 = Eng, 2 = Default Audio
    val resolutionMatchRank: Int, // Near 480p or more ranking
    val isCircuitBlocked: Boolean
)

/**
 * Central Provider & Unified Source Selection Engine coordinating:
 * - Nxsha (`https://nxsha.space`) for built-in streaming
 * - Zenda-Cross Vega (`vega-providers`) for dual-switch direct Media3 streaming
 *
 * Enforces:
 * - Audio Track Priority: `Hindi` > `Eng` > `Default Audio`
 * - Resolution Priority: Near `480p` or more (`480p` -> `540p` -> `720p` -> `1080p` -> `2160p`),
 *   avoiding `< 480p` whenever any `480p+` stream is available.
 * - Pre-play track synchronization with Nxsha live server catalog, [NxshaLiveTrackStore], and [ExtractedStreamCache].
 */
class CentralProviderManager(
    private val playbackProvider: PlaybackProvider = PlaybackProvider(),
    private val diagnosticsService: StreamDiagnosticsService = StreamDiagnosticsService(),
    private val maxConcurrency: Int = 5,
    private val providerOrchestrator: ProviderOrchestrator? = null,
    private val nxshaLiveTrackStore: NxshaLiveTrackStore? = null,
    private val vegaProviderRepository: VegaProviderRepository? = null,
    private val externalIdResolver: (suspend (MediaItem) -> MediaItem)? = null
) {
    private val probeSemaphore = Semaphore(maxConcurrency.coerceIn(1, 8))
    private val circuitStates = ConcurrentHashMap<String, ProviderCircuitState>()
    private val inspectClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(NxshaNetworkConfig.IPV4_FIRST_DNS)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun recordProviderResult(
        providerKey: String,
        succeeded: Boolean,
        httpCode: Int = 200,
        latencyMs: Long = -1L,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val current = circuitStates[providerKey] ?: ProviderCircuitState(providerKey)
        if (succeeded) {
            circuitStates[providerKey] = current.copy(
                consecutiveFailures = 0,
                openUntilMs = 0L,
                rateLimitedUntilMs = 0L,
                lastLatencyMs = if (latencyMs > 0L) latencyMs else current.lastLatencyMs
            )
            return
        }

        val failures = current.consecutiveFailures + 1
        val rateLimitUntil = if (httpCode == 429) {
            nowMs + RATE_LIMIT_COOLDOWN_MS
        } else {
            current.rateLimitedUntilMs
        }
        val circuitOpenUntil = if (failures >= FAILURE_THRESHOLD) {
            nowMs + CIRCUIT_COOLDOWN_MS
        } else {
            current.openUntilMs
        }

        circuitStates[providerKey] = current.copy(
            consecutiveFailures = failures,
            openUntilMs = circuitOpenUntil,
            rateLimitedUntilMs = rateLimitUntil
        )
        if (com.example.vega.VegaProviderIds.isVegaId(providerKey) || providerKey.startsWith("vega_")) {
            val provId = when {
                com.example.vega.VegaProviderIds.isVegaId(providerKey) ->
                    com.example.vega.VegaProviderIds.extractVegaValue(providerKey)
                else -> Regex("""^vega_(.+?)_\d+_""").find(providerKey)?.groupValues?.getOrNull(1)
                    ?: providerKey.removePrefix("vega_").substringBefore("_")
            }
            if (httpCode == 403 || httpCode == 429 || httpCode >= 500 || failures >= FAILURE_THRESHOLD) {
                vegaProviderRepository?.healthTracker?.recordProviderFailure(
                    providerId = provId,
                    httpStatusCode = httpCode.takeIf { it > 0 },
                    reason = if (httpCode > 0) "HTTP $httpCode" else "Playback failed"
                )
            }
        }
    }

    fun isCircuitOpen(providerKey: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        return circuitStates[providerKey]?.isBlocked(nowMs) == true
    }

    fun getCircuitState(providerKey: String): ProviderCircuitState? = circuitStates[providerKey]

    fun resetCircuits() {
        circuitStates.clear()
    }

    /**
     * Returns the explicit capability profile for a provider ID (`nxsha` or `vega:<id>`),
     * ensuring unsupported capabilities (such as Nxsha downloads) are never invoked.
     */
    fun getProviderCapabilities(providerId: String, displayName: String = providerId): ProviderCapabilityProfile {
        return ContentIdentityMatcher.capabilityProfileFor(providerId, displayName)
    }

    /**
     * Non-blocking candidate resolution strictly scoped to:
     * 1. Verified local offline `file://` downloads
     * 2. Cached Nxsha (`nxsha`) servers & direct streams
     * 3. Immediate Nxsha Embed API servers from [PlaybackProvider.resolveServers]
     */
    fun resolveCandidates(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredAudioLang: String = PlaybackProvider.DEFAULT_AUDIO_LANG,
        preferredSub: String = PlaybackProvider.DEFAULT_SUBTITLE_LANG,
        effectiveResolutionCode: String = PlaybackProvider.DEFAULT_QUALITY_CODE,
        serverPriority: String = PlaybackProvider.PRIORITY_AUTO_HINDI_FIRST,
        syncedHubs: List<ProviderHubState> = ApiHubManager.defaultInitialHubs(),
        screenScapeHealthy: Boolean = false,
        preferredProviderId: String = NxshaProvider.PROVIDER_ID,
        preferredNxshaServer: String = "",
        nxshaOneServerOnly: Boolean = false,
        nxshaDisableDownloadButton: Boolean = true,
        nxshaDisableAppAd: Boolean = true
    ): List<PlaybackServer> {
        val localOffline = resolveLocalOfflineServer(media, preferredAudioLang, effectiveResolutionCode)
        if (localOffline.isNotEmpty()) return localOffline

        // When Vega is active, NEVER prematurely start Nxsha before Vega async resolution completes.
        // Return cached Vega streams immediately if present; otherwise let async resolution populate Vega first.
        val vegaActive = vegaProviderRepository?.isVegaActiveSnapshot() == true
        if (vegaActive) {
            val cachedVegaServers = vegaProviderRepository
                ?.getCachedStreamingBundlesForMedia(media, seasonNumber, episodeNumber)
                .orEmpty()
                .flatMap { it.playbackServers }
            return rankCompatibleSources(
                servers = cachedVegaServers,
                probesById = emptyMap(),
                requestedAudioLang = preferredAudioLang,
                targetResolutionCode = effectiveResolutionCode
            )
        }

        val cachedOrchestrated = providerOrchestrator?.getCachedPlayback(
            mediaKey = media.mediaKey,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            preferredAudioLang = preferredAudioLang
        )
        val cachedServers = cachedOrchestrated?.servers.orEmpty()
        val immediateNxsha = playbackProvider.resolveServers(
            media = media,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            preferredLang = preferredAudioLang,
            preferredSub = preferredSub,
            preferredQuality = effectiveResolutionCode,
            serverPriority = serverPriority,
            syncedHubs = syncedHubs,
            preferredNxshaServer = preferredNxshaServer,
            nxshaOneServerOnly = nxshaOneServerOnly,
            nxshaDisableDownloadButton = nxshaDisableDownloadButton,
            nxshaDisableAppAd = nxshaDisableAppAd
        )
        return rankCompatibleSources(
            servers = cachedServers + immediateNxsha,
            probesById = emptyMap(),
            requestedAudioLang = preferredAudioLang,
            targetResolutionCode = effectiveResolutionCode
        )
    }

    suspend fun resolveCandidatesAsync(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredAudioLang: String = PlaybackProvider.DEFAULT_AUDIO_LANG,
        preferredSub: String = PlaybackProvider.DEFAULT_SUBTITLE_LANG,
        effectiveResolutionCode: String = PlaybackProvider.DEFAULT_QUALITY_CODE,
        serverPriority: String = PlaybackProvider.PRIORITY_AUTO_HINDI_FIRST,
        syncedHubs: List<ProviderHubState> = ApiHubManager.defaultInitialHubs(),
        screenScapeHealthy: Boolean = false,
        preferredProviderId: String = NxshaProvider.PROVIDER_ID,
        allowAutoFailover: Boolean = true,
        forceRefresh: Boolean = false,
        preferredNxshaServer: String = "",
        nxshaOneServerOnly: Boolean = false,
        nxshaDisableDownloadButton: Boolean = true,
        nxshaDisableAppAd: Boolean = true
    ): List<PlaybackServer> = withContext(Dispatchers.IO) {
        val localOffline = resolveLocalOfflineServer(media, preferredAudioLang, effectiveResolutionCode)
        if (localOffline.isNotEmpty() && !forceRefresh) {
            return@withContext localOffline
        }

        // Strict Single-Active-Engine Gate:
        // When Vega is ON, Nxsha MUST remain strictly disabled. Resolve ONLY enabled Vega providers
        // ranked globally by #1 Preferred Audio Track -> #2 Preferred Resolution.
        val vegaActive = vegaProviderRepository?.isVegaEffectivelyActiveOnce() == true
        if (vegaActive) {
            val manualProviderId = serverPriority.trim().takeIf { p ->
                p.isNotBlank() &&
                    !p.equals(PlaybackProvider.PRIORITY_AUTO_HINDI_FIRST, ignoreCase = true) &&
                    !p.equals("auto", ignoreCase = true) &&
                    !p.equals(NxshaProvider.PROVIDER_ID, ignoreCase = true)
            }?.removePrefix("vega_")
            val vegaBundles = runCatching {
                withTimeoutOrNull(20_000L) {
                    vegaProviderRepository?.resolveStreamingForMedia(
                        media = media,
                        seasonNumber = seasonNumber,
                        episodeNumber = episodeNumber,
                        preferredAudioLang = preferredAudioLang,
                        preferredQuality = effectiveResolutionCode,
                        manualPreferredProviderId = manualProviderId
                    )
                }
            }.getOrNull().orEmpty()

            val tracker = vegaProviderRepository?.healthTracker
            val vegaServers = vegaBundles.flatMap { it.playbackServers }
                .filter { srv -> ContentIdentityMatcher.isServerAccurateForRequest(srv, media, seasonNumber, episodeNumber) }
                .filterNot { srv -> tracker?.isUrlOrProviderUnavailable(srv.streamUrl, srv.repoId) == true }
            val rankedVega = if (manualProviderId != null) {
                val (preferred, others) = vegaServers.partition { srv ->
                    srv.repoId.removePrefix("vega_").equals(manualProviderId, ignoreCase = true)
                }
                val rankedPreferred = rankCompatibleSources(
                    servers = preferred,
                    probesById = emptyMap(),
                    requestedAudioLang = preferredAudioLang,
                    targetResolutionCode = effectiveResolutionCode
                )
                val rankedOthers = rankCompatibleSources(
                    servers = others,
                    probesById = emptyMap(),
                    requestedAudioLang = preferredAudioLang,
                    targetResolutionCode = effectiveResolutionCode
                )
                rankedPreferred + rankedOthers
            } else {
                // Global cross-bundle ranking: #1 Preferred Audio Track -> #2 Preferred Resolution
                rankCompatibleSources(
                    servers = vegaServers,
                    probesById = emptyMap(),
                    requestedAudioLang = preferredAudioLang,
                    targetResolutionCode = effectiveResolutionCode
                )
            }

            // When Vega returns playable streams, prioritize Vega direct streams first.
            if (rankedVega.isNotEmpty() || !allowAutoFailover) {
                return@withContext deduplicateSources(localOffline + rankedVega)
            }
            // Unified Auto Failover: Vega returned zero playable streams for this title,
            // so resolve external IDs if missing and automatically fail over to Nxsha streaming.
        }

        val nxshaReadyMedia = if (media.hasNxshaPlayableId) {
            media
        } else {
            runCatching { externalIdResolver?.invoke(media) }.getOrNull() ?: media
        }
        if (!nxshaReadyMedia.hasNxshaPlayableId) {
            return@withContext deduplicateSources(localOffline)
        }

        // Resolve Nxsha streaming candidates (primary when Vega is OFF, or Unified Auto failover when Vega yields none)
        val nxshaCandidates = resolveNxshaCandidatesInternal(
            media = nxshaReadyMedia,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            preferredAudioLang = preferredAudioLang,
            preferredSub = preferredSub,
            effectiveResolutionCode = effectiveResolutionCode,
            serverPriority = serverPriority,
            syncedHubs = syncedHubs,
            forceRefresh = forceRefresh,
            preferredNxshaServer = preferredNxshaServer,
            nxshaOneServerOnly = nxshaOneServerOnly,
            nxshaDisableDownloadButton = nxshaDisableDownloadButton,
            nxshaDisableAppAd = nxshaDisableAppAd
        )
        deduplicateSources(localOffline + nxshaCandidates)
    }

    /**
     * Explicit Unified Auto runtime failover: invoked by PlayerScreen when all resolved Vega
     * streams fail during playback (e.g., expired CDN links or HTTP 403/5xx) and the title has
     * a valid Nxsha ID so playback continues seamlessly without dead-ending.
     */
    suspend fun resolveNxshaFailoverCandidatesAsync(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredAudioLang: String = PlaybackProvider.DEFAULT_AUDIO_LANG,
        preferredSub: String = PlaybackProvider.DEFAULT_SUBTITLE_LANG,
        effectiveResolutionCode: String = PlaybackProvider.DEFAULT_QUALITY_CODE,
        serverPriority: String = PlaybackProvider.PRIORITY_AUTO_HINDI_FIRST,
        syncedHubs: List<ProviderHubState> = ApiHubManager.defaultInitialHubs(),
        preferredNxshaServer: String = "",
        nxshaOneServerOnly: Boolean = false,
        nxshaDisableDownloadButton: Boolean = true,
        nxshaDisableAppAd: Boolean = true
    ): List<PlaybackServer> = withContext(Dispatchers.IO) {
        val targetMedia = if (media.hasNxshaPlayableId) {
            media
        } else {
            runCatching { externalIdResolver?.invoke(media) }.getOrNull() ?: media
        }
        if (!targetMedia.hasNxshaPlayableId) return@withContext emptyList()
        deduplicateSources(
            resolveNxshaCandidatesInternal(
                media = targetMedia,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                preferredAudioLang = preferredAudioLang,
                preferredSub = preferredSub,
                effectiveResolutionCode = effectiveResolutionCode,
                serverPriority = serverPriority,
                syncedHubs = syncedHubs,
                forceRefresh = true,
                preferredNxshaServer = preferredNxshaServer,
                nxshaOneServerOnly = nxshaOneServerOnly,
                nxshaDisableDownloadButton = nxshaDisableDownloadButton,
                nxshaDisableAppAd = nxshaDisableAppAd
            )
        )
    }

    private suspend fun resolveNxshaCandidatesInternal(
        media: MediaItem,
        seasonNumber: Int,
        episodeNumber: Int,
        preferredAudioLang: String,
        preferredSub: String,
        effectiveResolutionCode: String,
        serverPriority: String,
        syncedHubs: List<ProviderHubState>,
        forceRefresh: Boolean,
        preferredNxshaServer: String,
        nxshaOneServerOnly: Boolean,
        nxshaDisableDownloadButton: Boolean,
        nxshaDisableAppAd: Boolean
    ): List<PlaybackServer> {
        val orchestrated = withTimeoutOrNull(12_000L) {
            providerOrchestrator?.resolvePlayback(
                media = media,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                preferredAudioLang = preferredAudioLang,
                preferredSubtitleLang = preferredSub,
                preferredQuality = effectiveResolutionCode,
                preferredServer = preferredNxshaServer,
                oneServerOnly = nxshaOneServerOnly,
                disableDownloadButton = nxshaDisableDownloadButton,
                disableAppAd = nxshaDisableAppAd,
                forceRefresh = forceRefresh
            )?.getOrNull()
        }

        val orchestratedServers = orchestrated?.servers.orEmpty()
        val fallbackNxsha = if (orchestratedServers.isEmpty()) {
            playbackProvider.resolveServers(
                media = media,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                preferredLang = preferredAudioLang,
                preferredSub = preferredSub,
                preferredQuality = effectiveResolutionCode,
                serverPriority = serverPriority,
                syncedHubs = syncedHubs,
                preferredNxshaServer = preferredNxshaServer,
                nxshaOneServerOnly = nxshaOneServerOnly,
                nxshaDisableDownloadButton = nxshaDisableDownloadButton,
                nxshaDisableAppAd = nxshaDisableAppAd
            )
        } else {
            emptyList()
        }
        return rankCompatibleSources(
            servers = orchestratedServers + fallbackNxsha,
            probesById = emptyMap(),
            requestedAudioLang = preferredAudioLang,
            targetResolutionCode = effectiveResolutionCode
        )
    }

    private fun resolveLocalOfflineServer(
        media: MediaItem,
        preferredAudioLang: String,
        effectiveResolutionCode: String
    ): List<PlaybackServer> {
        val directUrl = media.previewStreamUrl?.trim()?.takeIf { it.startsWith("file://") }
            ?: return emptyList()
        val filePath = directUrl.removePrefix("file://")
        val file = File(filePath)
        if (!file.exists() || file.length() <= 0L) return emptyList()
        val lower = directUrl.lowercase()
        val providerType = if (lower.contains(".m3u8")) {
            StreamProviderType.ADAPTIVE_HLS
        } else {
            StreamProviderType.DIRECT_MP4
        }
        val audioLabel = playbackProvider.resolveAudioTrackLabel(preferredAudioLang)
        val resLabel = effectiveResolutionCode.takeIf { it.isNotBlank() && it != "auto" } ?: "480p"
        return listOf(
            PlaybackServer(
                id = "offline_${media.mediaKey}_${file.name.hashCode()}",
                name = "Offline Download ($resLabel)",
                qualityBadge = "Offline · $resLabel",
                providerType = providerType,
                streamUrl = directUrl,
                providerGroup = "Offline Download",
                upstreamGroup = "offline_local",
                repoId = "offline_local",
                audioPriorityLabel = audioLabel,
                resolutionLabel = resLabel,
                isAuthorized = true,
                statusNote = "Saved on device",
                isPrimaryMirror = true
            )
        )
    }

    suspend fun probeCandidatesControlled(
        servers: List<PlaybackServer>,
        timeoutMs: Long = 5500L
    ): List<ServerProbeResult> = coroutineScope {
        if (servers.isEmpty()) return@coroutineScope emptyList()
        val now = System.currentTimeMillis()
        val hasAnyHealthyCircuit = servers.any { !isCircuitOpen(it.id, now) }

        servers.map { server ->
            async(Dispatchers.IO) {
                if (hasAnyHealthyCircuit && isCircuitOpen(server.id, now)) {
                    return@async ServerProbeResult(
                        serverId = server.id,
                        repoId = server.repoId,
                        serverName = server.name,
                        status = ServerHealthStatus.OFFLINE,
                        latencyMs = -1L,
                        httpCode = 503
                    )
                }

                probeSemaphore.withPermit {
                    probeWithBoundedRetry(server, timeoutMs)
                }
            }
        }.awaitAll()
    }

    private suspend fun probeWithBoundedRetry(
        server: PlaybackServer,
        timeoutMs: Long
    ): ServerProbeResult {
        var attempt = 0
        var lastResult = ServerProbeResult(
            serverId = server.id,
            repoId = server.repoId,
            serverName = server.name,
            status = ServerHealthStatus.OFFLINE,
            latencyMs = -1L,
            httpCode = 0
        )

        while (attempt <= MAX_PROBE_RETRIES) {
            val result = withTimeoutOrNull(timeoutMs) {
                diagnosticsService.probeServersSimultaneously(listOf(server), timeoutMs).firstOrNull()
            } ?: ServerProbeResult(
                serverId = server.id,
                repoId = server.repoId,
                serverName = server.name,
                status = ServerHealthStatus.OFFLINE,
                latencyMs = -1L,
                httpCode = 408
            )
            lastResult = result

            val ok = result.status == ServerHealthStatus.ONLINE || result.status == ServerHealthStatus.SLOW
            if (ok) {
                recordProviderResult(server.id, succeeded = true, httpCode = result.httpCode, latencyMs = result.latencyMs)
                return result
            }

            if (result.httpCode == 429 || result.httpCode == 404 || result.httpCode == 410) {
                recordProviderResult(server.id, succeeded = false, httpCode = result.httpCode)
                return result
            }

            attempt++
            if (attempt <= MAX_PROBE_RETRIES) {
                delay(RETRY_BASE_DELAY_MS * attempt)
            }
        }

        recordProviderResult(server.id, succeeded = false, httpCode = lastResult.httpCode)
        return lastResult
    }

    fun rankCompatibleSources(
        servers: List<PlaybackServer>,
        probesById: Map<String, ServerProbeResult>,
        requestedAudioLang: String,
        targetResolutionCode: String,
        nowMs: Long = System.currentTimeMillis()
    ): List<PlaybackServer> {
        if (servers.isEmpty()) return emptyList()
        val requestedAudioCode = NxshaAudioPolicy.normalizeCode(requestedAudioLang)
        val requestedAudioLabel = playbackProvider.resolveAudioTrackLabel(requestedAudioLang)
        val isAutoTarget = targetResolutionCode.isBlank() ||
            targetResolutionCode.equals("auto", ignoreCase = true)
        val effectiveTargetRes = if (isAutoTarget) "480p" else targetResolutionCode
        val targetHeight = (NxshaResolutionPolicy.parseHeight(effectiveTargetRes) ?: 0)
            .takeIf { it > 0 } ?: 480

        val candidates = deduplicateSources(servers).map { srv ->
            val probe = probesById[srv.id]
            val blocked = isCircuitOpen(srv.id, nowMs)
            val audioRank = StreamDiagnosticsService.resolveServerAudioRank(srv, requestedAudioLang)
            val parsedHeight = NxshaResolutionPolicy.parseHeight(srv.resolutionLabel) ?: 0
            val resRank = when {
                isAutoTarget || effectiveTargetRes.equals("480p", ignoreCase = true) ->
                    NetworkQualityAdvisor.resolutionLadderRank(srv.resolutionLabel)
                srv.resolutionLabel.equals(effectiveTargetRes, ignoreCase = true) || parsedHeight == targetHeight -> 0
                parsedHeight > 0 && (parsedHeight >= NxshaResolutionPolicy.MIN_PREFERRED_HEIGHT || targetHeight < NxshaResolutionPolicy.MIN_PREFERRED_HEIGHT) ->
                    10 + kotlin.math.abs(parsedHeight - targetHeight)
                parsedHeight > 0 ->
                    800 + kotlin.math.abs(parsedHeight - targetHeight)
                else -> 1200 + NetworkQualityAdvisor.resolutionLadderRank(srv.resolutionLabel)
            }
            SourceMatchCandidate(
                server = srv,
                probe = probe,
                audioMatchRank = audioRank,
                resolutionMatchRank = resRank,
                isCircuitBlocked = blocked
            )
        }

        return candidates.sortedWith(
            compareBy<SourceMatchCandidate> { if (it.isCircuitBlocked) 1 else 0 }
                .thenBy {
                    when (it.probe?.status) {
                        ServerHealthStatus.ONLINE -> 0
                        ServerHealthStatus.SLOW -> 1
                        ServerHealthStatus.PROBING, null -> 2
                        ServerHealthStatus.OFFLINE -> 3
                    }
                }
                // Primary focus: Hindi (0) -> English (1) -> Original Source Language (2)
                .thenBy { it.audioMatchRank }
                // Within the same audio tier, direct ExoPlayer streams beat WebView embeds
                .thenBy {
                    if (it.server.providerType != StreamProviderType.WEB_EMBED) 0 else 1
                }
                // Primary resolution ladder: 480p -> 720p -> 1080p -> higher -> <480p
                .thenBy { it.resolutionMatchRank }
                .thenBy { if (it.server.isPrimaryMirror) 0 else 1 }
                .thenBy {
                    val lat = it.probe?.latencyMs ?: Long.MAX_VALUE
                    if (lat > 0L) lat else Long.MAX_VALUE
                }
        ).map { it.server }
    }

    fun countIndependentUpstreamBackups(servers: List<PlaybackServer>): Int {
        return servers.map { it.upstreamGroup.trim().lowercase() }.distinct().size
    }

    fun selectNextFallback(
        rankedServers: List<PlaybackServer>,
        failedServerIds: Set<String>
    ): PlaybackServer? {
        val tracker = vegaProviderRepository?.healthTracker
        val failedGroups = rankedServers
            .filter { it.id in failedServerIds }
            .map { it.upstreamGroup }
            .toSet()

        return rankedServers.firstOrNull {
            it.id !in failedServerIds &&
                !isCircuitOpen(it.id) &&
                tracker?.isUrlOrProviderUnavailable(it.streamUrl, it.repoId) != true &&
                it.upstreamGroup !in failedGroups
        } ?: rankedServers.firstOrNull {
            it.id !in failedServerIds &&
                !isCircuitOpen(it.id) &&
                tracker?.isUrlOrProviderUnavailable(it.streamUrl, it.repoId) != true
        } ?: rankedServers.firstOrNull {
            it.id !in failedServerIds && !isCircuitOpen(it.id)
        }
    }

    fun deduplicateSources(servers: List<PlaybackServer>): List<PlaybackServer> {
        val seenKeys = HashSet<String>()
        val seenIds = HashSet<String>()
        return servers.filter { srv ->
            val normalizedUrl = srv.streamUrl.trim().lowercase().removeSuffix("/")
            val compositeKey = "${srv.repoId.lowercase()}_${normalizedUrl}_${srv.audioPriorityLabel.lowercase()}_${srv.resolutionLabel.lowercase()}"
            normalizedUrl.isNotBlank() && seenKeys.add(compositeKey) && seenIds.add(srv.id)
        }
    }

    /**
     * Synchronizes actual available audio tracks, resolutions, subtitles, and sources BEFORE playback:
     * - Local offline `file://` downloads always resolve immediately.
     * - When **Zenda-Cross Vega** is ON (`vegaEffectiveActive == true`): inspects enabled Vega providers
     *   in parallel for streaming & direct downloading. **Nxsha stays completely disabled.**
     * - When **Vega** is OFF (`vegaEffectiveActive == false`): inspects **Nxsha** exclusively
     *   (live snapshot, extracted manifest, HLS playlist, live server catalog), streaming-only.
     */
    suspend fun inspectPreStreamTracks(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        syncedHubs: List<ProviderHubState> = ApiHubManager.defaultInitialHubs(),
        preferredAudioLang: String = NxshaAudioPolicy.CODE_HINDI,
        preferredQuality: String = "480p"
    ): PreStreamTrackSummary = withContext(Dispatchers.IO) {
        val runtimeMins = media.runtimeMinutes
            ?: if (media.mediaType == MediaType.SERIES) 45 else 120
        val requestedAudioCode = NxshaAudioPolicy.normalizeCode(preferredAudioLang)
        val requestedQualityCode = preferredQuality.ifBlank { "480p" }

        // 1. Inspect direct offline local file if present
        val directUrl = media.previewStreamUrl?.trim()?.takeIf {
            playbackProvider.isDirectPlayableMediaUrl(it)
        }
        if (directUrl != null && directUrl.startsWith("file://")) {
            val filePath = directUrl.removePrefix("file://")
            val fileSize = runCatching { File(filePath).takeIf { it.exists() }?.length() ?: -1L }
                .getOrDefault(-1L)
            val lower = directUrl.lowercase()
            val matchedRes = Regex("(2160p|1080p|720p|480p|360p)", RegexOption.IGNORE_CASE)
                .find(lower)?.value?.lowercase() ?: "480p"
            val sizeText = formatBytesCompact(fileSize)
            val qualLabel = when {
                matchedRes == "2160p" && sizeText != null -> "4K · $sizeText"
                matchedRes == "2160p" -> "4K (Offline File)"
                sizeText != null -> "$matchedRes · $sizeText"
                else -> "$matchedRes (Offline File)"
            }
            val strictAudio = playbackProvider.resolveTruthfulAudioOptionsForMedia(media)
            return@withContext PreStreamTrackSummary(
                mediaKey = media.mediaKey,
                isInspecting = false,
                availableAudioOptions = strictAudio,
                availableQualityOptions = listOf(matchedRes to qualLabel),
                directFileSizeBytes = fileSize,
                sourceNote = "Verified offline file",
                isVerifiedManifest = true,
                activeAudioLabel = strictAudio.firstOrNull()?.second
                    ?: media.originalLanguage.ifBlank { NxshaAudioPolicy.LABEL_DEFAULT },
                activeQualityLabel = matchedRes
            )
        }

        // Strict Single-Active-Engine Gate:
        // If Vega is ON, inspect ONLY enabled Vega providers in parallel (Nxsha stays disabled).
        val vegaActive = vegaProviderRepository?.isVegaEffectivelyActiveOnce() == true
        if (vegaActive) {
            // Run streaming resolution first; dual-enabled providers populate downloadOptions in the same pass,
            // so resolveDownloadsForMedia reuses the warm cache in 0ms and only queries download-only providers.
            val vegaBundles = runCatching {
                withTimeoutOrNull(20_000L) {
                    vegaProviderRepository?.resolveStreamingForMedia(
                        media = media,
                        seasonNumber = seasonNumber,
                        episodeNumber = episodeNumber,
                        preferredAudioLang = requestedAudioCode,
                        preferredQuality = requestedQualityCode
                    )
                }
            }.getOrNull().orEmpty()

            val vegaDownloads = runCatching {
                withTimeoutOrNull(18_000L) {
                    vegaProviderRepository?.resolveDownloadsForMedia(
                        media = media,
                        seasonNumber = seasonNumber,
                        episodeNumber = episodeNumber,
                        preferredAudioLang = requestedAudioCode,
                        preferredQuality = requestedQualityCode
                    )
                }
            }.getOrNull().orEmpty()

            val tracker = vegaProviderRepository?.healthTracker
            val vegaServers = rankCompatibleSources(
                servers = vegaBundles.flatMap { it.playbackServers }
                    .filterNot { tracker?.isUrlOrProviderUnavailable(it.streamUrl, it.repoId) == true },
                probesById = emptyMap(),
                requestedAudioLang = requestedAudioCode,
                targetResolutionCode = requestedQualityCode
            )
            val vegaSubtitles = vegaBundles.flatMap { it.subtitles }.distinctBy { it.fileId }
            val combinedVegaDownloads = (vegaDownloads + vegaBundles.flatMap { it.downloadOptions })
                .filter {
                    it.isAuthorizedDirect &&
                        it.isDirectFile &&
                        !it.isNxshaInPlayerDownload &&
                        !it.providerRepoId.equals(NxshaProvider.PROVIDER_ID, ignoreCase = true) &&
                        it.downloadUrl.isNotBlank() &&
                        tracker?.isUrlOrProviderUnavailable(it.downloadUrl, it.providerRepoId) != true
                }
                .distinctBy { "${it.providerRepoId.lowercase()}|${it.providerServerName.lowercase()}|${it.resolutionCode.lowercase()}|${it.audioLabel.lowercase()}" }

            // Inspect top HLS Vega stream manifest for genuine audio & resolution options if needed
            val parsedPrimaryHls = vegaServers.firstOrNull {
                it.providerType == StreamProviderType.ADAPTIVE_HLS || it.streamUrl.contains(".m3u8", ignoreCase = true)
            }?.let { hlsServer ->
                withTimeoutOrNull(2_800L) {
                    runCatching {
                        val req = Request.Builder().url(hlsServer.streamUrl).apply {
                            hlsServer.headers.forEach { (k, v) -> if (k.isNotBlank()) header(k, v) }
                        }.get().build()
                        inspectClient.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful) {
                                val body = resp.body?.string().orEmpty()
                                if (body.contains("#EXTM3U", ignoreCase = true)) {
                                    HlsManifestParser.parseMasterPlaylist(hlsServer.streamUrl, body)
                                } else null
                            } else null
                        }
                    }.getOrNull()
                }
            }

            val parsedHlsAudios = parsedPrimaryHls?.availableAudioLabels.orEmpty()
                .filter { it.isNotBlank() && !NxshaAudioPolicy.isSubtitleOrCaptionLabel(it) }
            val verifiedDownloadAudios = combinedVegaDownloads.mapNotNull { opt ->
                opt.audioLabel.takeIf {
                    com.example.vega.VegaEngineService.classifyReleaseAudio(it).isSeparateDubbedRelease
                }
            }
            val detectedVegaAudioLabels = (
                parsedHlsAudios +
                    vegaServers.flatMap { it.supportedLanguages } +
                    verifiedDownloadAudios
                ).filter {
                    it.isNotBlank() &&
                        !it.equals("Original Audio", ignoreCase = true) &&
                        !it.equals("Default Audio", ignoreCase = true) &&
                        !NxshaAudioPolicy.isSubtitleOrCaptionLabel(it)
                }.distinct()

            val strictAudioOpts = if (detectedVegaAudioLabels.isNotEmpty()) {
                buildVerifiedAudioOptionsFromLabels(detectedVegaAudioLabels)
            } else {
                emptyList()
            }

            val detectedVegaResolutions = (
                parsedPrimaryHls?.availableResolutions.orEmpty() +
                    vegaServers.map { it.resolutionLabel } +
                    vegaServers.flatMap { it.availableQualities } +
                    combinedVegaDownloads.map { it.resolutionCode }
                ).filter { it.isNotBlank() && !it.equals("auto", ignoreCase = true) }.distinct()

            if (vegaServers.isNotEmpty() || combinedVegaDownloads.isNotEmpty()) {
                val qualOpts = buildTruthfulQualityOptions(
                    rawResolutions = detectedVegaResolutions,
                    runtimeMinutes = runtimeMins,
                    includeAutoWhenMultiple = true
                )
                return@withContext PreStreamTrackSummary(
                    mediaKey = media.mediaKey,
                    isInspecting = false,
                    availableAudioOptions = strictAudioOpts,
                    availableQualityOptions = qualOpts,
                    directFileSizeBytes = -1L,
                    sourceNote = "",
                    isVerifiedManifest = strictAudioOpts.isNotEmpty() || qualOpts.isNotEmpty(),
                    isLiveSynced = parsedPrimaryHls != null || strictAudioOpts.isNotEmpty(),
                    activeAudioLabel = strictAudioOpts.firstOrNull()?.second.orEmpty(),
                    activeQualityLabel = vegaServers.firstOrNull()?.resolutionLabel?.takeIf { it.isNotBlank() }
                        ?: qualOpts.firstOrNull { it.first != "auto" }?.first.orEmpty(),
                    resolvedDirectServers = vegaServers,
                    resolvedDownloadOptions = combinedVegaDownloads,
                    resolvedSubtitles = vegaSubtitles
                )
            }

            return@withContext PreStreamTrackSummary(
                mediaKey = media.mediaKey,
                isInspecting = false,
                availableAudioOptions = emptyList(),
                availableQualityOptions = emptyList(),
                sourceNote = "",
                isVerifiedManifest = false,
                isLiveSynced = false,
                activeAudioLabel = "",
                activeQualityLabel = "",
                resolvedDirectServers = emptyList(),
                resolvedDownloadOptions = emptyList(),
                resolvedSubtitles = emptyList()
            )
        }

        // Vega is OFF -> Nxsha Engine is active exclusively (Streaming-Only)
        // 2. Check live-synced Nxsha player telemetry snapshot
        val liveSnapshot = nxshaLiveTrackStore?.get(
            mediaKey = media.mediaKey,
            seasonNumber = seasonNumber.coerceAtLeast(1),
            episodeNumber = episodeNumber.coerceAtLeast(1)
        )
        if (liveSnapshot != null && liveSnapshot.hasLiveData) {
            val detectedLabels = liveSnapshot.audioTracks.map { it.second }
            val strictAudio = if (detectedLabels.isNotEmpty()) {
                playbackProvider.resolveTruthfulAudioOptionsForMedia(
                    media = media,
                    detectedAudioLabels = detectedLabels
                )
            } else {
                emptyList()
            }
            val orderedHeights = liveSnapshot.availableHeights
                .sortedBy { NxshaResolutionPolicy.rankHeightNear480pOrMore(it) }
            val syncedQuality = if (orderedHeights.isNotEmpty()) {
                buildTruthfulQualityOptions(
                    rawResolutions = orderedHeights.map { "${it}p" },
                    runtimeMinutes = runtimeMins,
                    includeAutoWhenMultiple = false
                )
            } else if (liveSnapshot.activeHeight > 0) {
                val activeCode = NxshaResolutionPolicy.formatQualityCode(liveSnapshot.activeHeight)
                listOf(activeCode to activeCode)
            } else {
                emptyList()
            }
            val bestHeight = NxshaResolutionPolicy.selectBestHeight(liveSnapshot.availableHeights, requestedQualityCode)
                ?: liveSnapshot.activeHeight.takeIf { it >= 480 }
                ?: 0
            val bestQualityCode = if (bestHeight > 0) NxshaResolutionPolicy.formatQualityCode(bestHeight) else ""

            return@withContext PreStreamTrackSummary(
                mediaKey = media.mediaKey,
                isInspecting = false,
                availableAudioOptions = strictAudio,
                availableQualityOptions = syncedQuality,
                directFileSizeBytes = -1L,
                sourceNote = "",
                isVerifiedManifest = true,
                isLiveSynced = true,
                activeAudioLabel = liveSnapshot.activeAudioLabel.ifBlank { strictAudio.firstOrNull()?.second.orEmpty() },
                activeQualityLabel = bestQualityCode,
                resolvedDownloadOptions = emptyList()
            )
        }

        // 3. Check verified extracted stream cache from Nxsha
        val cached = ExtractedStreamCache.getFresh(
            ExtractedStreamCache.buildKey(media.mediaKey, seasonNumber, episodeNumber)
        ) ?: ExtractedStreamCache.getForMediaKey(media.mediaKey)
        if (cached != null && (cached.availableAudioTracks.isNotEmpty() || cached.availableResolutions.isNotEmpty())) {
            val audioOpts = if (cached.availableAudioTracks.isNotEmpty()) {
                buildVerifiedAudioOptionsFromLabels(cached.availableAudioTracks)
            } else {
                emptyList()
            }
            val qualOpts = buildTruthfulQualityOptions(
                rawResolutions = cached.availableResolutions,
                runtimeMinutes = runtimeMins,
                includeAutoWhenMultiple = true
            )
            return@withContext PreStreamTrackSummary(
                mediaKey = media.mediaKey,
                isInspecting = false,
                availableAudioOptions = audioOpts,
                availableQualityOptions = qualOpts,
                sourceNote = "",
                isVerifiedManifest = true,
                isLiveSynced = true,
                activeAudioLabel = audioOpts.firstOrNull()?.second.orEmpty(),
                activeQualityLabel = qualOpts.firstOrNull { it.first != "auto" }?.first.orEmpty(),
                resolvedDownloadOptions = emptyList()
            )
        }

        // 4. Inspect remote direct stream URL if present (.m3u8 or .mpd)
        if (directUrl != null && (directUrl.lowercase().contains(".m3u8") || directUrl.lowercase().contains(".mpd"))) {
            if (directUrl.lowercase().contains(".mpd")) {
                val dashParsed = withTimeoutOrNull(4_000L) {
                    runCatching {
                        val req = Request.Builder().url(directUrl).get().build()
                        inspectClient.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful) {
                                val body = resp.body?.string().orEmpty()
                                if (body.contains("<MPD", ignoreCase = true)) parseDashMpdSummary(body) else null
                            } else null
                        }
                    }.getOrNull()
                }
                if (dashParsed != null && (dashParsed.first.isNotEmpty() || dashParsed.second.isNotEmpty())) {
                    val audioOpts = buildVerifiedAudioOptionsFromLabels(dashParsed.first)
                    val qualOpts = buildTruthfulQualityOptions(
                        rawResolutions = dashParsed.second,
                        runtimeMinutes = runtimeMins,
                        includeAutoWhenMultiple = true
                    )
                    return@withContext PreStreamTrackSummary(
                        mediaKey = media.mediaKey,
                        isInspecting = false,
                        availableAudioOptions = audioOpts,
                        availableQualityOptions = qualOpts,
                        sourceNote = "",
                        isVerifiedManifest = true,
                        isLiveSynced = true,
                        activeAudioLabel = audioOpts.firstOrNull()?.second.orEmpty(),
                        activeQualityLabel = qualOpts.firstOrNull { it.first != "auto" }?.first.orEmpty(),
                        resolvedDownloadOptions = emptyList()
                    )
                }
            }
            val parsed = withTimeoutOrNull(4_000L) {
                runCatching {
                    val req = Request.Builder().url(directUrl).get().build()
                    inspectClient.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val body = resp.body?.string().orEmpty()
                            HlsManifestParser.parseMasterPlaylist(directUrl, body)
                        } else null
                    }
                }.getOrNull()
            }
            if (parsed != null && (parsed.availableResolutions.isNotEmpty() || parsed.availableAudioLabels.isNotEmpty())) {
                val audioOpts = if (parsed.availableAudioLabels.isNotEmpty()) {
                    buildVerifiedAudioOptionsFromLabels(parsed.availableAudioLabels)
                } else {
                    emptyList()
                }
                val qualOpts = buildTruthfulQualityOptions(
                    rawResolutions = parsed.availableResolutions,
                    runtimeMinutes = runtimeMins,
                    includeAutoWhenMultiple = true
                )
                return@withContext PreStreamTrackSummary(
                    mediaKey = media.mediaKey,
                    isInspecting = false,
                    availableAudioOptions = audioOpts,
                    availableQualityOptions = qualOpts,
                    sourceNote = "",
                    isVerifiedManifest = true,
                    isLiveSynced = true,
                    activeAudioLabel = audioOpts.firstOrNull()?.second.orEmpty(),
                    activeQualityLabel = qualOpts.firstOrNull { it.first != "auto" }?.first.orEmpty(),
                    resolvedDownloadOptions = emptyList()
                )
            }
        }

        // 5. Inspect Nxsha live servers exclusively (do NOT invent unverified audio/resolutions before stream prepares)
        val orchestrated = if (providerOrchestrator != null && media.hasNxshaPlayableId) {
            withTimeoutOrNull(8_000L) {
                providerOrchestrator.resolvePlayback(
                    media = media,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    preferredAudioLang = requestedAudioCode,
                    preferredSubtitleLang = PlaybackProvider.DEFAULT_SUBTITLE_LANG,
                    preferredQuality = requestedQualityCode,
                    disableDownloadButton = true,
                    disableAppAd = true
                ).getOrNull()
            }
        } else null

        val orchestratedServers = orchestrated?.servers.orEmpty()
        if (orchestratedServers.isNotEmpty()) {
            val realResolutions = orchestratedServers
                .filter { it.providerType != StreamProviderType.WEB_EMBED }
                .flatMap { it.availableQualities + listOf(it.resolutionLabel) }
                .filter { it.isNotBlank() && !it.equals("auto", ignoreCase = true) }
                .distinct()
            val qualOpts = buildTruthfulQualityOptions(
                rawResolutions = realResolutions,
                runtimeMinutes = runtimeMins,
                includeAutoWhenMultiple = true
            )
            return@withContext PreStreamTrackSummary(
                mediaKey = media.mediaKey,
                isInspecting = false,
                availableAudioOptions = emptyList(),
                availableQualityOptions = qualOpts,
                directFileSizeBytes = orchestrated?.directFileSizeBytes ?: -1L,
                sourceNote = "",
                isVerifiedManifest = qualOpts.isNotEmpty(),
                isLiveSynced = false,
                activeAudioLabel = "",
                activeQualityLabel = "",
                resolvedDirectServers = orchestratedServers,
                resolvedDownloadOptions = emptyList(),
                resolvedSubtitles = orchestrated?.subtitles.orEmpty()
            )
        }

        val fallbackServers = resolveCandidates(
            media = media,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            preferredAudioLang = requestedAudioCode,
            effectiveResolutionCode = requestedQualityCode,
            syncedHubs = syncedHubs
        )
        PreStreamTrackSummary(
            mediaKey = media.mediaKey,
            isInspecting = false,
            availableAudioOptions = emptyList(),
            availableQualityOptions = emptyList(),
            sourceNote = "",
            isVerifiedManifest = false,
            isLiveSynced = false,
            activeAudioLabel = "",
            activeQualityLabel = "",
            resolvedDirectServers = fallbackServers
        )
    }

    private fun buildVerifiedAudioOptionsFromLabels(rawLabels: List<String>): List<Pair<String, String>> {
        val merged = linkedMapOf<String, String>()
        rawLabels.forEach { raw ->
            val trimmed = raw.trim()
            if (trimmed.isNotBlank() && !NxshaAudioPolicy.isSubtitleOrCaptionLabel(trimmed)) {
                val code = playbackProvider.mapLanguageNameToCode(trimmed)
                val cleanLabel = playbackProvider.resolveAudioTrackLabel(code)
                merged[code] = cleanLabel
            }
        }
        return merged.entries
            .map { it.key to it.value }
            .sortedBy { (code, _) -> NxshaAudioPolicy.priorityRank(code) }
    }

    internal fun buildTruthfulQualityOptions(
        rawResolutions: List<String>,
        @Suppress("UNUSED_PARAMETER") runtimeMinutes: Int,
        includeAutoWhenMultiple: Boolean
    ): List<Pair<String, String>> {
        val normalized = rawResolutions
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.equals("auto", ignoreCase = true) }
            .map { playbackProvider.resolveResolutionCode(it) }
            .distinct()
            .sortedBy { NxshaResolutionPolicy.rankNear480pOrMore(it) }
        if (normalized.isEmpty()) {
            return emptyList()
        }
        val out = mutableListOf<Pair<String, String>>()
        if (includeAutoWhenMultiple && normalized.size > 1) {
            out.add("auto" to "Auto")
        }
        normalized.forEach { code ->
            val label = if (code == "2160p") "4K" else code
            out.add(code to label)
        }
        return out.distinctBy { it.first }
    }

    internal fun parseDashMpdSummary(mpdXml: String): Pair<List<String>, List<String>> {
        val audioLangs = linkedSetOf<String>()
        val heights = linkedSetOf<String>()

        val adaptRegex = Regex("<AdaptationSet\\b([^>]*)>", RegexOption.IGNORE_CASE)
        adaptRegex.findAll(mpdXml).forEach { m ->
            val attrs = m.groupValues[1]
            if (attrs.contains("audio", ignoreCase = true)) {
                val langMatch = Regex("\\blang\\s*=\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(attrs)
                val langVal = langMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
                if (langVal.isNotBlank() && !langVal.equals("und", ignoreCase = true)) {
                    val code = playbackProvider.mapLanguageNameToCode(langVal)
                    audioLangs.add(playbackProvider.resolveAudioTrackLabel(code))
                }
            }
        }

        val repRegex = Regex("<Representation\\b([^>]*)>", RegexOption.IGNORE_CASE)
        repRegex.findAll(mpdXml).forEach { m ->
            val attrs = m.groupValues[1]
            val hMatch = Regex("\\bheight\\s*=\\s*\"([0-9]+)\"", RegexOption.IGNORE_CASE).find(attrs)
            val h = hMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            if (h > 0) {
                val code = when {
                    h >= 1800 -> "2160p"
                    h >= 900 -> "1080p"
                    h >= 600 -> "720p"
                    h >= 400 -> "480p"
                    else -> "360p"
                }
                heights.add(code)
            }
        }
        return audioLangs.toList() to heights.toList()
    }

    private fun formatBytesCompact(bytes: Long): String? {
        if (bytes <= 0L) return null
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1024.0) {
            String.format(Locale.US, "%.1f GB", mb / 1024.0)
        } else {
            "${mb.toInt().coerceAtLeast(1)} MB"
        }
    }

    companion object {
        private const val FAILURE_THRESHOLD = 3
        private const val CIRCUIT_COOLDOWN_MS = 90_000L
        private const val RATE_LIMIT_COOLDOWN_MS = 60_000L
        private const val MAX_PROBE_RETRIES = 1
        private const val RETRY_BASE_DELAY_MS = 350L
    }
}
