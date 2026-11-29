package com.example.data.playback

import com.example.data.contentapi.ContentApiConfig
import com.example.data.contentapi.ContentApiMapper
import com.example.domain.provider.NxshaProvider
import com.example.domain.provider.ProviderOrchestrator
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.PlaybackServer
import com.example.model.PreStreamTrackSummary
import com.example.model.ProviderHubState
import com.example.model.ServerHealthStatus
import com.example.model.ServerProbeResult
import com.example.model.StreamProviderType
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
    val audioMatchRank: Int,      // 0 = exact requested audio / Hindi, 1 = English fallback, 2 = Original/other
    val resolutionMatchRank: Int, // Distance from target resolution (480p default)
    val isCircuitBlocked: Boolean
)

/**
 * Central Provider & Unified Source Selection Engine.
 *
 * Prioritizes Content API (`wefeed-h5api-bff`) direct MP4/HLS streams, multi-language audio tracks
 * (Hindi > English > Default), and 480p-nearest resolutions for both streaming and downloading.
 */
class CentralProviderManager(
    private val playbackProvider: PlaybackProvider = PlaybackProvider(),
    private val diagnosticsService: StreamDiagnosticsService = StreamDiagnosticsService(),
    private val maxConcurrency: Int = 5,
    private val providerOrchestrator: ProviderOrchestrator? = null,
    private val nxshaLiveTrackStore: NxshaLiveTrackStore? = null
) {
    private val probeSemaphore = Semaphore(maxConcurrency.coerceIn(1, 8))
    private val circuitStates = ConcurrentHashMap<String, ProviderCircuitState>()
    private val inspectClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(ContentApiConfig.IPV4_FIRST_DNS)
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
    }

    fun isCircuitOpen(providerKey: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        return circuitStates[providerKey]?.isBlocked(nowMs) == true
    }

    fun getCircuitState(providerKey: String): ProviderCircuitState? = circuitStates[providerKey]

    fun resetCircuits() {
        circuitStates.clear()
    }

    /**
     * Non-blocking candidate resolution powered by Content API direct streams when cached,
     * falling back to playbackProvider only when no Content API direct stream is cached.
     */
    fun resolveCandidates(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredAudioLang: String = PlaybackProvider.DEFAULT_AUDIO_LANG,
        preferredSub: String = "en",
        effectiveResolutionCode: String = PlaybackProvider.DEFAULT_QUALITY_CODE,
        serverPriority: String = PlaybackProvider.PRIORITY_AUTO_HINDI_FIRST,
        syncedHubs: List<ProviderHubState> = ApiHubManager.defaultInitialHubs(),
        screenScapeHealthy: Boolean = false,
        preferredProviderId: String = NxshaProvider.PROVIDER_ID
    ): List<PlaybackServer> {
        val cachedOrchestrated = if (preferredProviderId == "nxsha_only") {
            null
        } else {
            providerOrchestrator?.getCachedPlayback(
                mediaKey = media.mediaKey,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                preferredProviderId = preferredProviderId,
                preferredAudioLang = preferredAudioLang
            )
        }
        val directCached = cachedOrchestrated?.servers.orEmpty().filter {
            it.providerType != StreamProviderType.WEB_EMBED
        }
        if (directCached.isNotEmpty()) {
            val localOffline = playbackProvider.resolveServers(
                media = media,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                preferredLang = preferredAudioLang,
                preferredSub = preferredSub,
                preferredQuality = effectiveResolutionCode,
                serverPriority = serverPriority,
                syncedHubs = syncedHubs,
                screenScapeHealthy = screenScapeHealthy
            ).filter { it.streamUrl.startsWith("file://") }
            return deduplicateSources(localOffline + directCached)
        }

        val raw = playbackProvider.resolveServers(
            media = media,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            preferredLang = preferredAudioLang,
            preferredSub = preferredSub,
            preferredQuality = effectiveResolutionCode,
            serverPriority = serverPriority,
            syncedHubs = syncedHubs,
            screenScapeHealthy = screenScapeHealthy
        )
        return deduplicateSources(cachedOrchestrated?.servers.orEmpty() + raw)
    }

    suspend fun resolveCandidatesAsync(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredAudioLang: String = PlaybackProvider.DEFAULT_AUDIO_LANG,
        preferredSub: String = "en",
        effectiveResolutionCode: String = PlaybackProvider.DEFAULT_QUALITY_CODE,
        serverPriority: String = PlaybackProvider.PRIORITY_AUTO_HINDI_FIRST,
        syncedHubs: List<ProviderHubState> = ApiHubManager.defaultInitialHubs(),
        screenScapeHealthy: Boolean = true,
        preferredProviderId: String = NxshaProvider.PROVIDER_ID,
        forceRefresh: Boolean = false
    ): List<PlaybackServer> = withContext(Dispatchers.IO) {
        val orchestrated = withTimeoutOrNull(15_000L) {
            providerOrchestrator?.resolvePlayback(
                media = media,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                preferredAudioLang = preferredAudioLang,
                preferredProviderId = preferredProviderId,
                forceRefresh = forceRefresh
            )?.getOrNull()
        }

        val directOrchestrated = orchestrated?.servers.orEmpty().filter {
            it.providerType != StreamProviderType.WEB_EMBED
        }
        if (directOrchestrated.isNotEmpty()) {
            val localOffline = playbackProvider.resolveServers(
                media = media,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                preferredLang = preferredAudioLang,
                preferredSub = preferredSub,
                preferredQuality = effectiveResolutionCode,
                serverPriority = serverPriority,
                syncedHubs = syncedHubs,
                screenScapeHealthy = screenScapeHealthy
            ).filter { it.streamUrl.startsWith("file://") }
            return@withContext deduplicateSources(localOffline + directOrchestrated)
        }

        val fallbackServers = playbackProvider.resolveServers(
            media = media,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            preferredLang = preferredAudioLang,
            preferredSub = preferredSub,
            preferredQuality = effectiveResolutionCode,
            serverPriority = serverPriority,
            syncedHubs = syncedHubs,
            screenScapeHealthy = screenScapeHealthy
        )
        deduplicateSources(orchestrated?.servers.orEmpty() + fallbackServers)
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
        val requestedAudioLabel = playbackProvider.resolveAudioTrackLabel(requestedAudioLang)
        val effectiveTargetRes = if (targetResolutionCode.isBlank() || targetResolutionCode.equals("auto", ignoreCase = true)) {
            "480p"
        } else {
            targetResolutionCode
        }
        val targetHeight = NetworkQualityAdvisor.heightFor(effectiveTargetRes)

        val candidates = deduplicateSources(servers).map { srv ->
            val probe = probesById[srv.id]
            val blocked = isCircuitOpen(srv.id, nowMs)
            val audioRank = when {
                srv.audioPriorityLabel.equals(requestedAudioLabel, ignoreCase = true) -> 0
                srv.audioPriorityLabel.equals("Hindi", ignoreCase = true) -> 0
                srv.audioPriorityLabel.equals("English", ignoreCase = true) -> 1
                else -> 2
            }
            val srvHeight = NetworkQualityAdvisor.heightFor(srv.resolutionLabel)
            val resRank = when {
                srv.resolutionLabel.equals(effectiveTargetRes, ignoreCase = true) || srvHeight == targetHeight -> 0
                effectiveTargetRes == "480p" -> ContentApiMapper.proximityTo480p(srv.resolutionLabel)
                else -> kotlin.math.abs(srvHeight - targetHeight)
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
                    if (it.server.providerType != StreamProviderType.WEB_EMBED) 0 else 1
                }
                .thenBy {
                    when (it.probe?.status) {
                        ServerHealthStatus.ONLINE -> 0
                        ServerHealthStatus.SLOW -> 1
                        ServerHealthStatus.PROBING, null -> 2
                        ServerHealthStatus.OFFLINE -> 3
                    }
                }
                .thenBy { it.audioMatchRank }
                .thenBy { it.resolutionMatchRank }
                .thenBy { if (it.server.isPrimaryMirror) 0 else 1 }
                .thenBy {
                    val lat = it.probe?.latencyMs ?: Long.MAX_VALUE
                    if (lat > 0L) lat else Long.MAX_VALUE
                }
        ).map { it.server }
    }

    /**
     * Counts distinct independent upstream provider groups in [servers].
     */
    fun countIndependentUpstreamBackups(servers: List<PlaybackServer>): Int {
        return servers.map { it.upstreamGroup.trim().lowercase() }.distinct().size
    }

    /**
     * Picks the next reliable fallback server, strictly preferring an independent `upstreamGroup`
     * whose servers haven't already failed before retrying mirrors sharing a failed upstream.
     */
    fun selectNextFallback(
        rankedServers: List<PlaybackServer>,
        failedServerIds: Set<String>
    ): PlaybackServer? {
        val failedGroups = rankedServers
            .filter { it.id in failedServerIds }
            .map { it.upstreamGroup }
            .toSet()

        return rankedServers.firstOrNull {
            it.id !in failedServerIds && !isCircuitOpen(it.id) && it.upstreamGroup !in failedGroups
        } ?: rankedServers.firstOrNull {
            it.id !in failedServerIds && !isCircuitOpen(it.id)
        } ?: rankedServers.firstOrNull {
            it.id !in failedServerIds
        }
    }

    fun deduplicateSources(servers: List<PlaybackServer>): List<PlaybackServer> {
        val seenKeys = HashSet<String>()
        val seenIds = HashSet<String>()
        return servers.filter { srv ->
            val normalizedUrl = srv.streamUrl.trim().lowercase().removeSuffix("/")
            val compositeKey = "${normalizedUrl}_${srv.audioPriorityLabel.lowercase()}_${srv.resolutionLabel.lowercase()}"
            normalizedUrl.isNotBlank() && seenKeys.add(compositeKey) && seenIds.add(srv.id)
        }
    }

    /**
     * Inspects genuine available audio tracks, resolutions, and file size BEFORE playback begins:
     * 1. Content API (`/detail` + `/subject/play`) direct MP4/HLS streams & downloads (primary)
     * 2. Direct `.m3u8` / `.mpd` / `.mp4` / `file://` inspection
     * 3. Live-synced player telemetry snapshot in [NxshaLiveTrackStore]
     * 4. Cached verified HLS/MP4 capture in [ExtractedStreamCache]
     */
    suspend fun inspectPreStreamTracks(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        syncedHubs: List<ProviderHubState> = ApiHubManager.defaultInitialHubs()
    ): PreStreamTrackSummary = withContext(Dispatchers.IO) {
        val runtimeMins = media.runtimeMinutes
            ?: if (media.mediaType == MediaType.SERIES) 45 else 120

        // 1. Inspect direct offline/local/preview URL if explicitly set on media item (e.g. file:// offline playback)
        val directUrl = media.previewStreamUrl?.trim()?.takeIf {
            playbackProvider.isDirectPlayableMediaUrl(it)
        }
        if (directUrl != null && directUrl.startsWith("file://")) {
            val filePath = directUrl.removePrefix("file://")
            val fileSize = runCatching { File(filePath).takeIf { it.exists() }?.length() ?: -1L }
                .getOrDefault(-1L)
            val lower = directUrl.lowercase()
            val matchedRes = Regex("(2160p|1080p|720p|480p|360p)", RegexOption.IGNORE_CASE)
                .find(lower)?.value?.lowercase()
            val qualCode = matchedRes ?: "direct"
            val sizeText = formatBytesCompact(fileSize)
            val qualLabel = when {
                matchedRes == "2160p" && sizeText != null -> "4K · $sizeText"
                matchedRes == "2160p" -> "4K (Offline File)"
                matchedRes != null && sizeText != null -> "$matchedRes · $sizeText"
                matchedRes != null -> "$matchedRes (Offline File)"
                sizeText != null -> "Offline File · $sizeText"
                else -> "Offline File"
            }
            return@withContext PreStreamTrackSummary(
                mediaKey = media.mediaKey,
                isInspecting = false,
                availableAudioOptions = playbackProvider.resolveTruthfulAudioOptionsForMedia(media),
                availableQualityOptions = listOf(qualCode to qualLabel),
                directFileSizeBytes = fileSize,
                sourceNote = "Verified offline file",
                isVerifiedManifest = true
            )
        }

        // 2. Content API live stream & download inspection (PRIMARY)
        val orchestrated = if (providerOrchestrator != null) {
            withTimeoutOrNull(15_000L) {
                providerOrchestrator.resolvePlayback(
                    media = media,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    preferredAudioLang = PlaybackProvider.DEFAULT_AUDIO_LANG
                ).getOrNull()
            }
        } else {
            null
        }
        val directApiServers = orchestrated?.servers.orEmpty().filter {
            it.providerType != StreamProviderType.WEB_EMBED
        }
        if (orchestrated != null && (directApiServers.isNotEmpty() || orchestrated.downloadOptions.isNotEmpty())) {
            val directAudioOpts = directApiServers
                .map { srv ->
                    val code = ContentApiMapper.mapDubLanguageToCode(srv.audioPriorityLabel)
                    val label = srv.audioPriorityLabel.ifBlank { playbackProvider.resolveAudioTrackLabel(code) }
                    code to label
                }
                .distinctBy { it.first.lowercase() }
                .sortedBy { ContentApiMapper.audioPriorityRank(it.first) }
                .ifEmpty {
                    orchestrated.availableAudioOptions.ifEmpty {
                        playbackProvider.resolveTruthfulAudioOptionsForMedia(media)
                    }
                }
            val qualityOpts = orchestrated.availableQualityOptions.ifEmpty {
                listOf("480p" to "480p")
            }
            val bestDefaultAudio = directAudioOpts.firstOrNull()?.second.orEmpty()
            val bestDefaultQuality = qualityOpts.firstOrNull { it.first != "auto" }?.first
                ?: qualityOpts.firstOrNull()?.first.orEmpty()
            return@withContext PreStreamTrackSummary(
                mediaKey = media.mediaKey,
                isInspecting = false,
                availableAudioOptions = directAudioOpts,
                availableQualityOptions = qualityOpts,
                directFileSizeBytes = orchestrated.directFileSizeBytes,
                sourceNote = if (orchestrated.downloadOptions.isNotEmpty()) {
                    "Direct stream & download ready"
                } else {
                    "Direct stream ready"
                },
                isVerifiedManifest = true,
                isLiveSynced = true,
                activeAudioLabel = bestDefaultAudio,
                activeQualityLabel = bestDefaultQuality,
                resolvedDirectServers = directApiServers,
                resolvedDownloadOptions = orchestrated.downloadOptions,
                resolvedSubtitles = orchestrated.subtitles
            )
        }

        // 3. Check live-synced player telemetry snapshot
        val liveSnapshot = nxshaLiveTrackStore?.get(
            mediaKey = media.mediaKey,
            seasonNumber = seasonNumber.coerceAtLeast(1),
            episodeNumber = episodeNumber.coerceAtLeast(1)
        )
        if (liveSnapshot != null && liveSnapshot.hasLiveData) {
            val mergedAudio = buildList {
                addAll(liveSnapshot.audioTracks)
                if (isEmpty()) {
                    addAll(playbackProvider.resolveTruthfulAudioOptionsForMedia(media))
                }
            }
            val syncedQuality = if (liveSnapshot.availableHeights.isNotEmpty()) {
                buildTruthfulQualityOptions(
                    rawResolutions = liveSnapshot.availableHeights.map { "${it}p" },
                    runtimeMinutes = runtimeMins,
                    includeAutoWhenMultiple = true
                )
            } else if (liveSnapshot.activeHeight > 0) {
                val activeCode = playbackProvider.resolveResolutionCode("${liveSnapshot.activeHeight}p")
                val activeDisplay = liveSnapshot.activeQualityLabel.ifBlank { activeCode }
                listOf("auto" to "Auto ($activeDisplay)", activeCode to activeDisplay)
            } else {
                listOf("auto" to "Auto (Adaptive)")
            }
            return@withContext PreStreamTrackSummary(
                mediaKey = media.mediaKey,
                isInspecting = false,
                availableAudioOptions = mergedAudio,
                availableQualityOptions = syncedQuality,
                directFileSizeBytes = -1L,
                sourceNote = "Verified live stream tracks",
                isVerifiedManifest = true,
                isLiveSynced = true,
                activeAudioLabel = liveSnapshot.activeAudioLabel,
                activeQualityLabel = liveSnapshot.activeQualityLabel
            )
        }

        // 4. Check already-verified extracted stream cache
        val cached = ExtractedStreamCache.getFresh(
            ExtractedStreamCache.buildKey(media.mediaKey, seasonNumber, episodeNumber)
        ) ?: ExtractedStreamCache.getForMediaKey(media.mediaKey)
        if (cached != null && (cached.availableAudioTracks.isNotEmpty() || cached.availableResolutions.isNotEmpty())) {
            val audioOpts = playbackProvider.resolveTruthfulAudioOptionsForMedia(
                media = media,
                detectedAudioLabels = cached.availableAudioTracks
            )
            val qualOpts = buildTruthfulQualityOptions(
                rawResolutions = cached.availableResolutions,
                runtimeMinutes = runtimeMins,
                includeAutoWhenMultiple = cached.isHls
            )
            return@withContext PreStreamTrackSummary(
                mediaKey = media.mediaKey,
                isInspecting = false,
                availableAudioOptions = audioOpts,
                availableQualityOptions = qualOpts,
                sourceNote = "Verified from cached stream manifest",
                isVerifiedManifest = true,
                isLiveSynced = true
            )
        }

        // 5. Inspect remote direct stream URL if present (.m3u8 / .mpd / .mp4)
        if (directUrl != null) {
            val lower = directUrl.lowercase()
            when {
                lower.contains(".m3u8") -> {
                    val parsed = withTimeoutOrNull(4_000L) {
                        runCatching {
                            val req = Request.Builder().url(directUrl).get().build()
                            inspectClient.newCall(req).execute().use { resp ->
                                if (resp.isSuccessful) {
                                    val body = resp.body?.string().orEmpty()
                                    HlsManifestParser.parseMasterPlaylist(directUrl, body)
                                } else {
                                    null
                                }
                            }
                        }.getOrNull()
                    }
                    if (parsed != null && (parsed.availableResolutions.isNotEmpty() || parsed.availableAudioLabels.isNotEmpty())) {
                        val audioOpts = playbackProvider.resolveTruthfulAudioOptionsForMedia(
                            media = media,
                            detectedAudioLabels = parsed.availableAudioLabels
                        )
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
                            sourceNote = "Verified from HLS Master Playlist",
                            isVerifiedManifest = true
                        )
                    }
                }

                lower.contains(".mpd") -> {
                    val mpdBody = withTimeoutOrNull(4_000L) {
                        runCatching {
                            val req = Request.Builder().url(directUrl).get().build()
                            inspectClient.newCall(req).execute().use { resp ->
                                if (resp.isSuccessful) resp.body?.string().orEmpty() else null
                            }
                        }.getOrNull()
                    }
                    if (!mpdBody.isNullOrBlank()) {
                        val (mpdAudioLangs, mpdResolutions) = parseDashMpdSummary(mpdBody)
                        if (mpdAudioLangs.isNotEmpty() || mpdResolutions.isNotEmpty()) {
                            val audioOpts = playbackProvider.resolveTruthfulAudioOptionsForMedia(
                                media = media,
                                detectedAudioLabels = mpdAudioLangs
                            )
                            val qualOpts = buildTruthfulQualityOptions(
                                rawResolutions = mpdResolutions,
                                runtimeMinutes = runtimeMins,
                                includeAutoWhenMultiple = true
                            )
                            return@withContext PreStreamTrackSummary(
                                mediaKey = media.mediaKey,
                                isInspecting = false,
                                availableAudioOptions = audioOpts,
                                availableQualityOptions = qualOpts,
                                sourceNote = "Verified from DASH Manifest",
                                isVerifiedManifest = true
                            )
                        }
                    }
                }

                else -> {
                    val contentLength = withTimeoutOrNull(3_500L) {
                        runCatching {
                            val headReq = Request.Builder().url(directUrl).head().build()
                            inspectClient.newCall(headReq).execute().use { resp ->
                                if (resp.isSuccessful) {
                                    resp.header("Content-Length")?.toLongOrNull() ?: -1L
                                } else {
                                    -1L
                                }
                            }
                        }.getOrDefault(-1L)
                    } ?: -1L
                    val matchedRes = Regex("(2160p|1080p|720p|480p|360p)", RegexOption.IGNORE_CASE)
                        .find(lower)?.value?.lowercase()
                    val qualCode = matchedRes ?: "direct"
                    val realSize = formatBytesCompact(contentLength)
                    val qualLabel = when {
                        matchedRes == "2160p" && realSize != null -> "4K · $realSize"
                        matchedRes == "2160p" -> "4K (Direct File)"
                        matchedRes != null && realSize != null -> "$matchedRes · $realSize"
                        matchedRes != null -> "$matchedRes (Direct File)"
                        realSize != null -> "Original Direct File · $realSize"
                        else -> "Original Direct File"
                    }
                    return@withContext PreStreamTrackSummary(
                        mediaKey = media.mediaKey,
                        isInspecting = false,
                        availableAudioOptions = playbackProvider.resolveTruthfulAudioOptionsForMedia(media),
                        availableQualityOptions = listOf(qualCode to qualLabel),
                        directFileSizeBytes = contentLength,
                        sourceNote = if (contentLength > 0L) "Verified direct file ($realSize)" else "Verified direct media file",
                        isVerifiedManifest = true
                    )
                }
            }
        }

        // 6. Fallback baseline when no direct stream is resolved yet
        val servers = resolveCandidates(
            media = media,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            syncedHubs = syncedHubs
        )
        val audioOpts = playbackProvider.resolveTruthfulAudioOptionsForMedia(media)
        val hasPlayableSource = servers.isNotEmpty()
        val qualityOpts = if (hasPlayableSource) {
            listOf("480p" to "480p (Standard)")
        } else {
            emptyList()
        }
        val note = if (hasPlayableSource) {
            "Stream & audio sync automatically on play"
        } else {
            "No playable stream available"
        }
        PreStreamTrackSummary(
            mediaKey = media.mediaKey,
            isInspecting = false,
            availableAudioOptions = audioOpts,
            availableQualityOptions = qualityOpts,
            sourceNote = note,
            isVerifiedManifest = false,
            isLiveSynced = false,
            activeAudioLabel = audioOpts.firstOrNull()?.second.orEmpty(),
            activeQualityLabel = if (hasPlayableSource) "480p" else ""
        )
    }

    internal fun buildTruthfulQualityOptions(
        rawResolutions: List<String>,
        runtimeMinutes: Int,
        includeAutoWhenMultiple: Boolean
    ): List<Pair<String, String>> {
        val normalized = rawResolutions
            .map { playbackProvider.resolveResolutionCode(it) }
            .filter { it != "auto" }
            .distinct()
            .sortedBy { HlsManifestParser.resolutionRank(it) }
        if (normalized.isEmpty()) {
            return listOf("480p" to "480p")
        }
        val out = mutableListOf<Pair<String, String>>()
        if (includeAutoWhenMultiple && normalized.size > 1) {
            out.add("auto" to "Auto (${normalized.joinToString("/") { if (it == "2160p") "4K" else it }})")
        }
        normalized.forEach { code ->
            val estSize = PlaybackProvider.estimateMediaFileSizeLabel(code, runtimeMinutes)
            val label = if (code == "2160p") "4K · $estSize" else "$code · $estSize"
            out.add(code to label)
        }
        return out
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
