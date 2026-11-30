package com.example.data.playback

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
    val audioMatchRank: Int,      // 0 = Hindi, 1 = Eng, 2 = Default Audio
    val resolutionMatchRank: Int, // Near 480p or more ranking
    val isCircuitBlocked: Boolean
)

/**
 * Central Provider & Unified Source Selection Engine exclusively synced with Nxsha (`https://nxsha.space`).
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
    private val nxshaLiveTrackStore: NxshaLiveTrackStore? = null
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
    }

    fun isCircuitOpen(providerKey: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        return circuitStates[providerKey]?.isBlocked(nowMs) == true
    }

    fun getCircuitState(providerKey: String): ProviderCircuitState? = circuitStates[providerKey]

    fun resetCircuits() {
        circuitStates.clear()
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
        return deduplicateSources(cachedServers + immediateNxsha)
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
        deduplicateSources(localOffline + orchestratedServers + fallbackNxsha)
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
                srv.audioPriorityLabel.equals(NxshaAudioPolicy.LABEL_HINDI, ignoreCase = true) -> 0
                srv.audioPriorityLabel.equals(NxshaAudioPolicy.LABEL_ENG, ignoreCase = true) ||
                    srv.audioPriorityLabel.equals("English", ignoreCase = true) -> 1
                else -> 2
            }
            val srvHeight = NetworkQualityAdvisor.heightFor(srv.resolutionLabel)
            val resRank = when {
                srv.resolutionLabel.equals(effectiveTargetRes, ignoreCase = true) || srvHeight == targetHeight -> 0
                effectiveTargetRes == "480p" -> NxshaResolutionPolicy.rankNear480pOrMore(srv.resolutionLabel)
                srvHeight >= NxshaResolutionPolicy.MIN_PREFERRED_HEIGHT -> kotlin.math.abs(srvHeight - targetHeight)
                else -> NxshaResolutionPolicy.rankHeightNear480pOrMore(srvHeight)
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

    fun countIndependentUpstreamBackups(servers: List<PlaybackServer>): Int {
        return servers.map { it.upstreamGroup.trim().lowercase() }.distinct().size
    }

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
     * Synchronizes available audio tracks (`Hindi > Eng > Default Audio`), resolutions (`near 480p or more`),
     * and Nxsha servers BEFORE playback begins:
     * 1. Verified local `file://` offline download
     * 2. Live-synced Nxsha player telemetry snapshot in [NxshaLiveTrackStore]
     * 3. Cached verified HLS/MP4 capture in [ExtractedStreamCache]
     * 4. Live Nxsha server discovery via [ProviderOrchestrator] (`https://nxsha.space/api/ItsNitroX/servers`)
     */
    suspend fun inspectPreStreamTracks(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        syncedHubs: List<ProviderHubState> = ApiHubManager.defaultInitialHubs()
    ): PreStreamTrackSummary = withContext(Dispatchers.IO) {
        val runtimeMins = media.runtimeMinutes
            ?: if (media.mediaType == MediaType.SERIES) 45 else 120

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
                activeAudioLabel = strictAudio.firstOrNull()?.second ?: NxshaAudioPolicy.LABEL_HINDI,
                activeQualityLabel = matchedRes
            )
        }

        // 2. Check live-synced Nxsha player telemetry snapshot
        val liveSnapshot = nxshaLiveTrackStore?.get(
            mediaKey = media.mediaKey,
            seasonNumber = seasonNumber.coerceAtLeast(1),
            episodeNumber = episodeNumber.coerceAtLeast(1)
        )
        if (liveSnapshot != null && liveSnapshot.hasLiveData) {
            val detectedLabels = liveSnapshot.audioTracks.map { it.second }
            val strictAudio = playbackProvider.resolveTruthfulAudioOptionsForMedia(
                media = media,
                detectedAudioLabels = detectedLabels
            )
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
                listOf(activeCode to "$activeCode · Live Synced")
            } else {
                NxshaResolutionPolicy.defaultQualityOptions()
            }
            val bestHeight = NxshaResolutionPolicy.selectBestHeight(liveSnapshot.availableHeights, "480p")
                ?: liveSnapshot.activeHeight.takeIf { it >= 480 }
                ?: 480
            val bestQualityCode = NxshaResolutionPolicy.formatQualityCode(bestHeight)

            return@withContext PreStreamTrackSummary(
                mediaKey = media.mediaKey,
                isInspecting = false,
                availableAudioOptions = strictAudio,
                availableQualityOptions = syncedQuality,
                directFileSizeBytes = -1L,
                sourceNote = "Synced with Nxsha Live Tracks",
                isVerifiedManifest = true,
                isLiveSynced = true,
                activeAudioLabel = strictAudio.firstOrNull()?.second ?: NxshaAudioPolicy.LABEL_HINDI,
                activeQualityLabel = bestQualityCode
            )
        }

        // 3. Check verified extracted stream cache from Nxsha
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
                includeAutoWhenMultiple = false
            )
            val dlOpts = playbackProvider.resolveDownloadOptions(
                media = media,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                preferredLang = audioOpts.firstOrNull()?.first ?: NxshaAudioPolicy.CODE_HINDI,
                detectedResolutions = cached.availableResolutions
            )
            return@withContext PreStreamTrackSummary(
                mediaKey = media.mediaKey,
                isInspecting = false,
                availableAudioOptions = audioOpts,
                availableQualityOptions = qualOpts,
                sourceNote = "Synced with Nxsha Stream Manifest",
                isVerifiedManifest = true,
                isLiveSynced = true,
                activeAudioLabel = audioOpts.firstOrNull()?.second ?: NxshaAudioPolicy.LABEL_HINDI,
                activeQualityLabel = qualOpts.firstOrNull()?.first ?: "480p",
                resolvedDownloadOptions = dlOpts
            )
        }

        // 4. Inspect remote direct stream URL if present (.m3u8 / .mpd / .mp4)
        if (directUrl != null) {
            val lower = directUrl.lowercase()
            if (lower.contains(".m3u8")) {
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
                    val audioOpts = playbackProvider.resolveTruthfulAudioOptionsForMedia(
                        media = media,
                        detectedAudioLabels = parsed.availableAudioLabels
                    )
                    val qualOpts = buildTruthfulQualityOptions(
                        rawResolutions = parsed.availableResolutions,
                        runtimeMinutes = runtimeMins,
                        includeAutoWhenMultiple = false
                    )
                    return@withContext PreStreamTrackSummary(
                        mediaKey = media.mediaKey,
                        isInspecting = false,
                        availableAudioOptions = audioOpts,
                        availableQualityOptions = qualOpts,
                        sourceNote = "Synced with Nxsha HLS Master Playlist",
                        isVerifiedManifest = true,
                        isLiveSynced = true,
                        activeAudioLabel = audioOpts.firstOrNull()?.second ?: NxshaAudioPolicy.LABEL_HINDI,
                        activeQualityLabel = qualOpts.firstOrNull()?.first ?: "480p"
                    )
                }
            }
        }

        // 5. Sync directly with Nxsha live servers via ProviderOrchestrator
        val requestedAudioCode = NxshaAudioPolicy.CODE_HINDI
        val orchestrated = if (providerOrchestrator != null && media.hasNxshaPlayableId) {
            withTimeoutOrNull(8_000L) {
                providerOrchestrator.resolvePlayback(
                    media = media,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    preferredAudioLang = requestedAudioCode,
                    preferredSubtitleLang = PlaybackProvider.DEFAULT_SUBTITLE_LANG,
                    preferredQuality = "480p",
                    disableDownloadButton = true,
                    disableAppAd = true
                ).getOrNull()
            }
        } else null

        val strictAudioOpts = playbackProvider.resolveTruthfulAudioOptionsForMedia(media)
        val primaryAudioLabel = strictAudioOpts.firstOrNull()?.second ?: NxshaAudioPolicy.LABEL_DEFAULT

        if (orchestrated != null && orchestrated.servers.isNotEmpty()) {
            val qualOpts = orchestrated.availableQualityOptions.ifEmpty {
                NxshaResolutionPolicy.defaultQualityOptions()
            }
            return@withContext PreStreamTrackSummary(
                mediaKey = media.mediaKey,
                isInspecting = false,
                availableAudioOptions = strictAudioOpts,
                availableQualityOptions = qualOpts,
                directFileSizeBytes = orchestrated.directFileSizeBytes,
                sourceNote = "Nxsha ready (${orchestrated.servers.size} servers)",
                isVerifiedManifest = false,
                isLiveSynced = false,
                activeAudioLabel = primaryAudioLabel,
                activeQualityLabel = "480p",
                resolvedDirectServers = orchestrated.servers,
                resolvedDownloadOptions = orchestrated.downloadOptions,
                resolvedSubtitles = orchestrated.subtitles
            )
        }

        val fallbackServers = resolveCandidates(
            media = media,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            preferredAudioLang = requestedAudioCode,
            syncedHubs = syncedHubs
        )
        val hasPlayableSource = fallbackServers.isNotEmpty()
        val qualityOpts = if (hasPlayableSource) {
            NxshaResolutionPolicy.defaultQualityOptions()
        } else {
            emptyList()
        }
        val note = if (hasPlayableSource) {
            "Nxsha ready"
        } else {
            "Requires TMDb or IMDb ID for Nxsha playback"
        }
        PreStreamTrackSummary(
            mediaKey = media.mediaKey,
            isInspecting = false,
            availableAudioOptions = strictAudioOpts,
            availableQualityOptions = qualityOpts,
            sourceNote = note,
            isVerifiedManifest = false,
            isLiveSynced = false,
            activeAudioLabel = primaryAudioLabel,
            activeQualityLabel = if (hasPlayableSource) "480p" else "",
            resolvedDirectServers = fallbackServers
        )
    }

    internal fun buildTruthfulQualityOptions(
        rawResolutions: List<String>,
        @Suppress("UNUSED_PARAMETER") runtimeMinutes: Int,
        includeAutoWhenMultiple: Boolean
    ): List<Pair<String, String>> {
        val normalized = rawResolutions
            .map { playbackProvider.resolveResolutionCode(it) }
            .distinct()
            .sortedBy { NxshaResolutionPolicy.rankNear480pOrMore(it) }
        if (normalized.isEmpty()) {
            return NxshaResolutionPolicy.defaultQualityOptions()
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
