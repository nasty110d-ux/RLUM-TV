package com.example.vega

import com.example.data.playback.NxshaAudioPolicy
import com.example.data.playback.NxshaResolutionPolicy
import com.example.model.DownloadOption
import com.example.model.PlaybackServer
import com.example.model.StreamProviderType
import com.example.model.SubtitleCandidate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.Locale

/**
 * Isolated Vega orchestration engine.
 *
 * Enforces:
 * 1. Strict dual-switch isolation: streaming uses ONLY providers where `streamingEnabled == true`,
 *    downloading uses ONLY providers where `downloadingEnabled == true` (zero cross-fallback).
 * 2. Audio priority (`Hindi > English > Original/Source`) for separate dubbed releases
 *    without confusing subtitles with spoken audio.
 * 3. Resolution targeting (`>= 480p` preferred first, stepping up or falling back to `360p` only when needed),
 *    inferring quality accurately from `quality`, `server`, or `link`.
 * 4. Safe format routing into LUMTV's existing Media3 ExoPlayer and DownloadWorker (rejecting DRM,
 *    embeds, DASH downloads, and `nonDownloadableServer` cleanly).
 */
class VegaEngineService(
    private val jsRuntime: VegaJsRuntime = VegaJsRuntime(),
    private val httpClient: OkHttpClient = VegaJsRuntime.defaultVegaOkHttpClient()
) {

    suspend fun fetchLiveManifest(
        manifestUrl: String = OFFICIAL_VEGA_MANIFEST_URL
    ): Result<List<VegaProviderManifestEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(manifestUrl)
                .header("Accept", "application/json")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("HTTP ${resp.code} fetching Vega manifest")
                }
                val body = VegaJsRuntime.readBoundedResponseText(resp.body, VegaJsRuntime.DEFAULT_MAX_RESPONSE_BYTES)
                parseManifestJson(body)
            }
        }
    }

    fun filterEnabledProviders(
        providers: List<VegaProviderManifestEntry>,
        switches: Map<String, VegaProviderSwitchState>,
        mode: VegaUsageMode
    ): List<VegaProviderManifestEntry> {
        return providers.filter { entry ->
            if (entry.disabled) return@filter false
            val state = switches[entry.value] ?: VegaProviderSwitchState(entry.value)
            when (mode) {
                VegaUsageMode.STREAMING -> state.streamingEnabled
                VegaUsageMode.DOWNLOADING -> state.downloadingEnabled
            }
        }
    }

    /**
     * Resolves playable Media3 streams from [providerEntry] ONLY when its Streaming switch is ON.
     * Never falls back to a provider whose streaming switch is OFF.
     */
    suspend fun resolveForStreaming(
        providerEntry: VegaProviderManifestEntry,
        switchState: VegaProviderSwitchState,
        scriptSource: String,
        meta: VegaMeta,
        preferredAudioLang: String = "hi",
        preferredQuality: String = "480p",
        manualReleaseIndex: Int? = null,
        targetYear: String = ""
    ): Result<VegaResolvedBundle> {
        if (providerEntry.disabled) {
            return Result.failure(IllegalStateException("${providerEntry.displayName} is disabled in manifest"))
        }
        if (!switchState.streamingEnabled) {
            return Result.failure(
                IllegalStateException("${providerEntry.displayName} streaming switch is OFF (no fallback allowed)")
            )
        }
        return resolveForMode(
            providerEntry = providerEntry,
            mode = VegaUsageMode.STREAMING,
            scriptSource = scriptSource,
            meta = meta,
            preferredAudioLang = preferredAudioLang,
            preferredQuality = preferredQuality,
            manualReleaseIndex = manualReleaseIndex,
            alsoBuildDownloads = switchState.downloadingEnabled,
            targetYear = targetYear
        )
    }

    /**
     * Resolves downloadable files from [providerEntry] ONLY when its Downloading switch is ON.
     * Never falls back to a provider whose downloading switch is OFF.
     */
    suspend fun resolveForDownloading(
        providerEntry: VegaProviderManifestEntry,
        switchState: VegaProviderSwitchState,
        scriptSource: String,
        meta: VegaMeta,
        preferredAudioLang: String = "hi",
        preferredQuality: String = "480p",
        manualReleaseIndex: Int? = null,
        targetYear: String = ""
    ): Result<VegaResolvedBundle> {
        if (providerEntry.disabled) {
            return Result.failure(IllegalStateException("${providerEntry.displayName} is disabled in manifest"))
        }
        if (!switchState.downloadingEnabled) {
            return Result.failure(
                IllegalStateException("${providerEntry.displayName} downloading switch is OFF (no fallback allowed)")
            )
        }
        return resolveForMode(
            providerEntry = providerEntry,
            mode = VegaUsageMode.DOWNLOADING,
            scriptSource = scriptSource,
            meta = meta,
            preferredAudioLang = preferredAudioLang,
            preferredQuality = preferredQuality,
            manualReleaseIndex = manualReleaseIndex,
            alsoBuildDownloads = true,
            targetYear = targetYear
        )
    }

    /**
     * Direct link / episode stream resolution respecting dual-switch enforcement.
     */
    suspend fun resolveLinkForMode(
        providerEntry: VegaProviderManifestEntry,
        switchState: VegaProviderSwitchState,
        mode: VegaUsageMode,
        scriptSource: String,
        targetLink: String,
        mediaType: String = "movie",
        releaseTitle: String = "",
        preferredQuality: String = "480p",
        preferredAudioLabelOverride: String? = null
    ): Result<VegaResolvedBundle> {
        if (providerEntry.disabled) {
            return Result.failure(IllegalStateException("${providerEntry.displayName} is disabled in manifest"))
        }
        val switchOn = when (mode) {
            VegaUsageMode.STREAMING -> switchState.streamingEnabled
            VegaUsageMode.DOWNLOADING -> switchState.downloadingEnabled
        }
        if (!switchOn) {
            val modeLabel = if (mode == VegaUsageMode.STREAMING) "streaming" else "downloading"
            return Result.failure(
                IllegalStateException("${providerEntry.displayName} $modeLabel switch is OFF (no fallback allowed)")
            )
        }
        val releaseAudio = if (!preferredAudioLabelOverride.isNullOrBlank()) {
            classifyReleaseAudio(
                title = preferredAudioLabelOverride,
                fallbackOriginalLang = "Original Audio",
                providerId = providerEntry.value
            )
        } else {
            classifyReleaseAudio(
                title = releaseTitle,
                fallbackOriginalLang = "Original Audio",
                providerId = providerEntry.value
            )
        }
        val extracted = jsRuntime.executeGetStream(
            providerId = providerEntry.value,
            scriptSource = scriptSource,
            link = targetLink,
            type = mediaType,
            isDownload = (mode == VegaUsageMode.DOWNLOADING),
            releaseTitle = releaseTitle
        ).getOrElse { return Result.failure(it) }

        val screened = screenAndDemotePreviewStreams(
            providerId = providerEntry.value,
            streams = extracted,
            isMovie = !mediaType.equals("series", ignoreCase = true) && !mediaType.equals("tv", ignoreCase = true)
        )

        return Result.success(
            buildResolvedBundle(
                providerEntry = providerEntry,
                mode = mode,
                extracted = screened,
                releaseAudio = releaseAudio,
                preferredQuality = preferredQuality,
                preferredAudioLang = releaseAudio.code,
                alsoBuildDownloads = switchState.downloadingEnabled
            )
        )
    }

    /**
     * Routes externally extracted streams (such as CloudStream safe adapters) through the exact
     * same dual-switch guard, audio classification, preview-clip screening, and WorkManager
     * download validation pipeline as Vega providers.
     */
    suspend fun buildBundleFromExternalStreams(
        providerEntry: VegaProviderManifestEntry,
        switchState: VegaProviderSwitchState,
        mode: VegaUsageMode,
        extractedStreams: List<VegaStream>,
        releaseTitle: String = "",
        mediaType: String = "movie",
        preferredAudioLang: String = "hi",
        preferredQuality: String = "480p"
    ): Result<VegaResolvedBundle> {
        if (providerEntry.disabled) {
            return Result.failure(IllegalStateException("${providerEntry.displayName} is disabled"))
        }
        val switchOn = when (mode) {
            VegaUsageMode.STREAMING -> switchState.streamingEnabled
            VegaUsageMode.DOWNLOADING -> switchState.downloadingEnabled
        }
        if (!switchOn) {
            val modeLabel = if (mode == VegaUsageMode.STREAMING) "streaming" else "downloading"
            return Result.failure(
                IllegalStateException("${providerEntry.displayName} $modeLabel switch is OFF")
            )
        }
        if (extractedStreams.isEmpty()) {
            return Result.failure(IllegalStateException("No streams extracted from ${providerEntry.displayName}"))
        }
        val fallbackLabel = when (NxshaAudioPolicy.normalizeCode(preferredAudioLang)) {
            NxshaAudioPolicy.CODE_ENG -> NxshaAudioPolicy.LABEL_ENG
            else -> "Original Audio"
        }
        val releaseAudio = classifyReleaseAudio(
            title = releaseTitle,
            fallbackOriginalLang = fallbackLabel,
            providerId = providerEntry.adapterKey.ifBlank { providerEntry.value }
        )
        val isMovie = !mediaType.equals("series", ignoreCase = true) && !mediaType.equals("tv", ignoreCase = true)
        val screened = screenAndDemotePreviewStreams(
            providerId = providerEntry.adapterKey.ifBlank { providerEntry.value },
            streams = extractedStreams,
            isMovie = isMovie
        )
        return Result.success(
            buildResolvedBundle(
                providerEntry = providerEntry,
                mode = mode,
                extracted = screened,
                releaseAudio = releaseAudio,
                preferredQuality = preferredQuality,
                preferredAudioLang = preferredAudioLang,
                alsoBuildDownloads = switchState.downloadingEnabled
            )
        )
    }

    private data class CandidateLinkTask(
        val group: VegaLinkGroup,
        val directItem: VegaDirectLinkItem?,
        val targetLink: String,
        val releaseContextText: String,
        val resolutionHint: String?
    )

    private suspend fun resolveForMode(
        providerEntry: VegaProviderManifestEntry,
        mode: VegaUsageMode,
        scriptSource: String,
        meta: VegaMeta,
        preferredAudioLang: String,
        preferredQuality: String,
        manualReleaseIndex: Int?,
        alsoBuildDownloads: Boolean = false,
        targetYear: String = ""
    ): Result<VegaResolvedBundle> {
        val rankedGroups = rankReleaseGroups(
            groups = meta.linkList,
            preferredAudioLang = preferredAudioLang,
            providerId = providerEntry.value
        )
        if (rankedGroups.isEmpty()) {
            return Result.failure(IllegalStateException("No playable release groups returned by ${providerEntry.displayName}"))
        }
        val isComfortMultiProvider = providerEntry.value.equals("castle", ignoreCase = true) ||
            providerEntry.value.equals("movieBoxWeb", ignoreCase = true)
        val maxGroupSample = if (isComfortMultiProvider) 12 else 10
        val maxDirectPerGroup = if (isComfortMultiProvider) 8 else 6
        val maxTaskSample = if (isComfortMultiProvider) 12 else 10
        val parsedTargetYear = Regex("""\b(19\d{2}|20\d{2})\b""").find(targetYear)?.value?.toIntOrNull()
        val yearFilteredGroups = if (parsedTargetYear != null) {
            val allGroups = rankedGroups.map { it.first }
            val anyExplicitTargetYear = allGroups.any { grp ->
                val yrs = Regex("""\b(19\d{2}|20\d{2})\b""").findAll(grp.title).mapNotNull { it.value.toIntOrNull() }.toList()
                yrs.any { kotlin.math.abs(it - parsedTargetYear) <= 1 }
            }
            if (anyExplicitTargetYear) {
                allGroups.filter { grp ->
                    val yrs = Regex("""\b(19\d{2}|20\d{2})\b""").findAll(grp.title).mapNotNull { it.value.toIntOrNull() }.toList()
                    yrs.isEmpty() || yrs.any { kotlin.math.abs(it - parsedTargetYear) <= 1 }
                }.ifEmpty { allGroups }
            } else {
                allGroups
            }
        } else {
            rankedGroups.map { it.first }
        }

        val candidateGroups = if (manualReleaseIndex != null && manualReleaseIndex in meta.linkList.indices) {
            listOf(meta.linkList[manualReleaseIndex])
        } else {
            // Keep up to 10-12 release groups covering Hindi, English, Original, and 480p/720p/1080p/4K resolutions
            yearFilteredGroups.take(maxGroupSample)
        }

        val tasks = mutableListOf<CandidateLinkTask>()
        for (selectedGroup in candidateGroups) {
            if (tasks.size >= maxTaskSample) break
            val nonBlankDirects = selectedGroup.directLinks.filter { it.link.isNotBlank() }
            if (nonBlankDirects.isNotEmpty()) {
                val prefCode = NxshaAudioPolicy.normalizeCode(preferredAudioLang)
                val sortedDirects = nonBlankDirects.sortedWith(
                    compareBy<VegaDirectLinkItem> { item ->
                        val cls = classifyReleaseAudio(
                            title = "${selectedGroup.title} ${selectedGroup.quality} ${item.title} ${item.quality}",
                            providerId = providerEntry.value
                        )
                        when (prefCode) {
                            NxshaAudioPolicy.CODE_ENG -> when (cls.priorityRank) { 1 -> 0; 0 -> 1; else -> 2 }
                            NxshaAudioPolicy.CODE_DEFAULT -> when (cls.priorityRank) { 2 -> 0; 0 -> 1; else -> 2 }
                            else -> cls.priorityRank
                        }
                    }.thenBy { item ->
                        val token = detectResolutionToken("${item.quality} ${item.title}") ?: "480p"
                        com.example.data.playback.NetworkQualityAdvisor.resolutionLadderRank(token)
                    }
                )
                for (item in sortedDirects.take(maxDirectPerGroup)) {
                    if (tasks.size >= maxTaskSample) break
                    val ctxText = listOf(selectedGroup.title, selectedGroup.quality, item.title, item.quality)
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                    val resHint = listOf(item.quality, item.title, selectedGroup.quality, selectedGroup.title)
                        .firstNotNullOfOrNull { detectResolutionToken(it) }
                    tasks.add(
                        CandidateLinkTask(
                            group = selectedGroup,
                            directItem = item,
                            targetLink = item.link,
                            releaseContextText = ctxText,
                            resolutionHint = resHint
                        )
                    )
                }
            } else {
                val epLink = selectedGroup.episodesLink.takeIf { it.isNotBlank() } ?: continue
                val resolvedEpisodes = jsRuntime.executeGetEpisodes(
                    providerId = providerEntry.value,
                    scriptSource = scriptSource,
                    url = epLink
                ).getOrNull().orEmpty().filter { it.link.isNotBlank() }
                if (resolvedEpisodes.isNotEmpty()) {
                    val prefCode = NxshaAudioPolicy.normalizeCode(preferredAudioLang)
                    val sortedEps = resolvedEpisodes.sortedWith(
                        compareBy<VegaEpisode> { ep ->
                            val cls = classifyReleaseAudio(
                                title = "${selectedGroup.title} ${selectedGroup.quality} ${ep.title}",
                                providerId = providerEntry.value
                            )
                            when (prefCode) {
                                NxshaAudioPolicy.CODE_ENG -> when (cls.priorityRank) { 1 -> 0; 0 -> 1; else -> 2 }
                                NxshaAudioPolicy.CODE_DEFAULT -> when (cls.priorityRank) { 2 -> 0; 0 -> 1; else -> 2 }
                                else -> cls.priorityRank
                            }
                        }.thenBy { ep ->
                            val token = detectResolutionToken("${ep.title} ${selectedGroup.quality} ${selectedGroup.title}") ?: "480p"
                            com.example.data.playback.NetworkQualityAdvisor.resolutionLadderRank(token)
                        }
                    )
                    for (ep in sortedEps.take(maxDirectPerGroup)) {
                        if (tasks.size >= maxTaskSample) break
                        val ctxText = listOf(selectedGroup.title, selectedGroup.quality, ep.title)
                            .filter { it.isNotBlank() }
                            .joinToString(" ")
                        val resHint = listOf(ep.title, selectedGroup.quality, selectedGroup.title)
                            .firstNotNullOfOrNull { detectResolutionToken(it) }
                        tasks.add(
                            CandidateLinkTask(
                                group = selectedGroup,
                                directItem = null,
                                targetLink = ep.link,
                                releaseContextText = ctxText,
                                resolutionHint = resHint
                            )
                        )
                    }
                } else {
                    val ctxText = listOf(selectedGroup.title, selectedGroup.quality)
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                    val resHint = listOf(selectedGroup.quality, selectedGroup.title)
                        .firstNotNullOfOrNull { detectResolutionToken(it) }
                    tasks.add(
                        CandidateLinkTask(
                            group = selectedGroup,
                            directItem = null,
                            targetLink = epLink,
                            releaseContextText = ctxText,
                            resolutionHint = resHint
                        )
                    )
                }
            }
        }

        if (tasks.isEmpty()) {
            return Result.failure(IllegalStateException("Selected release has no resolvable link"))
        }

        var lastFailure: Throwable? = null
        val linkSemaphore = Semaphore(4)
        val perLinkBundles = coroutineScope {
            tasks.distinctBy { it.targetLink.trim() }.map { task ->
                async(Dispatchers.IO) {
                    linkSemaphore.withPermit {
                        val specificAudio = classifyReleaseAudio(
                            title = task.releaseContextText,
                            fallbackOriginalLang = "Original Audio",
                            providerId = providerEntry.value
                        )
                        val releaseAudio = if (specificAudio.isSeparateDubbedRelease) {
                            specificAudio
                        } else {
                            classifyReleaseAudio(
                                title = "${meta.title} ${task.releaseContextText}",
                                fallbackOriginalLang = "Original Audio",
                                providerId = providerEntry.value
                            )
                        }
                        val extractedResult = jsRuntime.executeGetStream(
                            providerId = providerEntry.value,
                            scriptSource = scriptSource,
                            link = task.targetLink,
                            type = meta.type,
                            isDownload = (mode == VegaUsageMode.DOWNLOADING),
                            releaseTitle = task.releaseContextText.ifBlank { task.group.title }
                        )
                        extractedResult.fold(
                            onSuccess = { extracted ->
                                val isMovie = !meta.type.equals("series", ignoreCase = true) && !meta.type.equals("tv", ignoreCase = true)
                                val screened = screenAndDemotePreviewStreams(
                                    providerId = providerEntry.value,
                                    streams = extracted,
                                    isMovie = isMovie
                                )
                                buildResolvedBundle(
                                    providerEntry = providerEntry,
                                    mode = mode,
                                    extracted = screened,
                                    releaseAudio = releaseAudio,
                                    preferredQuality = preferredQuality,
                                    contextResolutionHint = task.resolutionHint,
                                    alsoBuildDownloads = alsoBuildDownloads
                                ) to null
                            },
                            onFailure = { err ->
                                null to err
                            }
                        )
                    }
                }
            }.awaitAll()
        }

        val resolvedBundles = perLinkBundles.mapNotNull { (b, err) ->
            if (err != null) lastFailure = err
            b
        }
        if (resolvedBundles.isEmpty()) {
            return Result.failure(
                lastFailure ?: IllegalStateException("Selected release has no resolvable link")
            )
        }

        val targetAudioCode = NxshaAudioPolicy.normalizeCode(preferredAudioLang)
        val targetResCode = normalizeResolutionCode(preferredQuality)

        val mergedStreams = resolvedBundles.flatMap { it.streams }
            .distinctBy { it.link.trim() }
        val mergedServers = resolvedBundles.flatMap { it.playbackServers }
            .distinctBy { "${it.streamUrl.trim().lowercase(Locale.US)}|${it.resolutionLabel.lowercase(Locale.US)}|${it.audioPriorityLabel.lowercase(Locale.US)}" }
            .sortedWith(
                compareBy<PlaybackServer> { srv ->
                    val srvCode = NxshaAudioPolicy.normalizeCode(srv.audioPriorityLabel)
                    when (targetAudioCode) {
                        NxshaAudioPolicy.CODE_ENG -> when (srvCode) {
                            NxshaAudioPolicy.CODE_ENG -> 0
                            NxshaAudioPolicy.CODE_HINDI -> 1
                            else -> 2
                        }
                        NxshaAudioPolicy.CODE_DEFAULT -> when (srvCode) {
                            NxshaAudioPolicy.CODE_DEFAULT -> 0
                            NxshaAudioPolicy.CODE_HINDI -> 1
                            NxshaAudioPolicy.CODE_ENG -> 2
                            else -> 3
                        }
                        else -> when (srvCode) {
                            NxshaAudioPolicy.CODE_HINDI -> 0
                            NxshaAudioPolicy.CODE_ENG -> 1
                            else -> 2
                        }
                    }
                }.thenBy { srv ->
                    val code = normalizeResolutionCode(srv.resolutionLabel)
                    if (code == targetResCode) 0 else NxshaResolutionPolicy.rankNear480pOrMore(code) + 1
                }.thenBy { if (it.isPrimaryMirror) 0 else 1 }
            )
            .mapIndexed { idx, srv -> srv.copy(isPrimaryMirror = idx == 0) }

        val mergedDownloads = resolvedBundles.flatMap { it.downloadOptions }
            .distinctBy { "${it.downloadUrl.trim().lowercase(Locale.US)}|${it.resolutionCode.lowercase(Locale.US)}|${it.audioLabel.lowercase(Locale.US)}" }
            .sortedWith(
                compareBy<DownloadOption> { opt ->
                    val optCode = NxshaAudioPolicy.normalizeCode(opt.audioLabel)
                    when (targetAudioCode) {
                        NxshaAudioPolicy.CODE_ENG -> when (optCode) {
                            NxshaAudioPolicy.CODE_ENG -> 0
                            NxshaAudioPolicy.CODE_HINDI -> 1
                            else -> 2
                        }
                        NxshaAudioPolicy.CODE_DEFAULT -> when (optCode) {
                            NxshaAudioPolicy.CODE_DEFAULT -> 0
                            NxshaAudioPolicy.CODE_HINDI -> 1
                            NxshaAudioPolicy.CODE_ENG -> 2
                            else -> 3
                        }
                        else -> when (optCode) {
                            NxshaAudioPolicy.CODE_HINDI -> 0
                            NxshaAudioPolicy.CODE_ENG -> 1
                            else -> 2
                        }
                    }
                }.thenBy { opt ->
                    val code = normalizeResolutionCode(opt.resolutionCode)
                    if (code == targetResCode) 0 else NxshaResolutionPolicy.rankNear480pOrMore(code) + 1
                }
            )

        val mergedSubtitles = resolvedBundles.flatMap { it.subtitles }.distinctBy { it.remoteUrl }
        val mergedRejected = resolvedBundles.flatMap { it.rejectedNotes }.distinct()

        return Result.success(
            VegaResolvedBundle(
                providerId = providerEntry.value,
                providerName = providerEntry.displayName,
                mode = mode,
                streams = mergedStreams,
                playbackServers = mergedServers,
                downloadOptions = mergedDownloads,
                subtitles = mergedSubtitles,
                rejectedNotes = mergedRejected
            )
        )
    }

    private suspend fun screenAndDemotePreviewStreams(
        providerId: String,
        streams: List<VegaStream>,
        isMovie: Boolean
    ): List<VegaStream> {
        if (streams.isEmpty()) return streams
        val profile = VegaProviderProfileRegistry.profileFor(providerId)
        val nonPreview = mutableListOf<VegaStream>()
        val previewOnly = mutableListOf<VegaStream>()

        for (stream in streams) {
            if (isMovie && VegaProviderProfileRegistry.isLikelyPreviewOrTrailerStream(stream)) {
                previewOnly.add(stream)
                continue
            }
            // For preview-prone providers (e.g., Castle TV on full movies), quickly inspect HLS media playlist
            // duration when available so 10-minute preview clips are separated from full-length streams.
            if (isMovie && profile.mayReturnPreviewClips &&
                (stream.normalizedType in setOf("m3u8", "hls") || stream.link.lowercase(Locale.US).contains(".m3u8"))
            ) {
                val hlsSec = probeHlsPlaylistDurationSeconds(providerId, stream)
                if (hlsSec != null && hlsSec in 180.0..840.0) {
                    previewOnly.add(
                        stream.copy(
                            server = "${stream.server} (Preview Clip)",
                            nonDownloadableServer = true
                        )
                    )
                    continue
                }
            }
            nonPreview.add(stream)
        }
        return if (nonPreview.isNotEmpty()) nonPreview else previewOnly
    }

    private suspend fun probeHlsPlaylistDurationSeconds(
        providerId: String,
        stream: VegaStream
    ): Double? = withContext(Dispatchers.IO) {
        runCatching {
            val headers = VegaProviderProfileRegistry.mergeProviderHeaders(providerId, stream.link, stream.headers)
            val reqBuilder = Request.Builder().url(stream.link)
            headers.forEach { (k, v) -> reqBuilder.header(k, v) }
            val probeClient = httpClient.newBuilder()
                .connectTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            probeClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val bodyText = VegaJsRuntime.readBoundedResponseText(resp.body, 512L * 1024L)
                VegaProviderProfileRegistry.estimateHlsDurationSeconds(bodyText)
            }
        }.getOrNull()
    }

    private fun buildResolvedBundle(
        providerEntry: VegaProviderManifestEntry,
        mode: VegaUsageMode,
        extracted: List<VegaStream>,
        releaseAudio: VegaAudioClassification,
        preferredQuality: String,
        contextResolutionHint: String? = null,
        alsoBuildDownloads: Boolean = false,
        preferredAudioLang: String = "hi"
    ): VegaResolvedBundle {
        val rejected = mutableListOf<String>()
        val sortedStreams = rankStreamsByResolution(extracted, preferredQuality, contextResolutionHint)
        val targetAudioCode = NxshaAudioPolicy.normalizeCode(preferredAudioLang)
        val targetResCode = normalizeResolutionCode(preferredQuality)

        val servers = mutableListOf<PlaybackServer>()
        val downloadOptions = mutableListOf<DownloadOption>()
        val subtitles = mutableListOf<SubtitleCandidate>()
        val managedProviderId = VegaProviderIds.toManagedId(providerEntry.value)

        sortedStreams.forEachIndexed { idx, stream ->
            stream.subtitles.forEachIndexed { subIdx, sub ->
                subtitles.add(
                    SubtitleCandidate(
                        fileId = "vega_${providerEntry.value}_${idx}_$subIdx",
                        languageCode = sub.language.ifBlank { "en" },
                        languageLabel = sub.title.ifBlank { sub.language.ifBlank { "Subtitle" } },
                        releaseName = "${providerEntry.displayName} · ${stream.server}",
                        format = sub.format.ifBlank { "srt" },
                        isAudioTrack = false,
                        remoteUrl = sub.uri
                    )
                )
            }

            if (!stream.isDirectPlayableInMedia3) {
                rejected.add("${stream.server}: unsupported non-direct link (${stream.type})")
                return@forEachIndexed
            }

            val providerType = when {
                stream.normalizedType in setOf("m3u8", "hls") || stream.link.lowercase().contains(".m3u8") ->
                    StreamProviderType.ADAPTIVE_HLS
                else -> StreamProviderType.DIRECT_MP4
            }
            val detectedRes = inferStreamResolutionCode(stream, contextResolutionHint)
            val fallback480PlusRes = normalizeResolutionCode(preferredQuality)
                .takeIf { it in setOf("480p", "720p", "1080p", "2160p") }
                ?: "720p"
            val effectiveResCode = detectedRes ?: fallback480PlusRes
            val resLabel = when (effectiveResCode) {
                "2160p" -> "4K"
                else -> effectiveResCode
            }
            // Inspect human-readable server/release metadata plus explicit Hindi filename keyword only
            // (never inspect opaque CDN paths for short tokens like "multi", "dual", or "hi").
            val filenameHint = stream.link.substringBefore('?').substringAfterLast('/')
                .takeIf { Regex("""\b(hindi|dubbed)\b""", RegexOption.IGNORE_CASE).containsMatchIn(it.replace(Regex("[_.\\-]+"), " ")) }
                .orEmpty()
            val humanAudioText = "${stream.server} ${stream.releaseTitle} $filenameHint".trim()
            val streamSpecificAudio = classifyReleaseAudio(
                title = humanAudioText,
                fallbackOriginalLang = releaseAudio.label,
                providerId = providerEntry.value
            )
            val effectiveAudio = when {
                streamSpecificAudio.isSeparateDubbedRelease && streamSpecificAudio.code == NxshaAudioPolicy.CODE_HINDI -> streamSpecificAudio
                releaseAudio.isSeparateDubbedRelease -> releaseAudio
                else -> streamSpecificAudio
            }
            val normalizedHuman = humanAudioText.replace(Regex("[_.\\-/|\\[\\]()+]+"), " ").lowercase(Locale.US)
            val hasExplicitEnglishToo = Regex("""\b(english|eng)\b""").containsMatchIn(normalizedHuman)
            val verifiedAudioList = when {
                effectiveAudio.isSeparateDubbedRelease && effectiveAudio.code == NxshaAudioPolicy.CODE_HINDI ->
                    if (hasExplicitEnglishToo) listOf(NxshaAudioPolicy.LABEL_HINDI, NxshaAudioPolicy.LABEL_ENG)
                    else listOf(NxshaAudioPolicy.LABEL_HINDI)
                effectiveAudio.isSeparateDubbedRelease -> listOf(effectiveAudio.label)
                else -> listOfNotNull(
                    releaseAudio.label.takeIf {
                        it.isNotBlank() &&
                            !it.equals(NxshaAudioPolicy.LABEL_DEFAULT, ignoreCase = true) &&
                            !it.equals("Original Audio", ignoreCase = true)
                    }
                )
            }
            val audioBadgeText = when {
                effectiveAudio.isSeparateDubbedRelease -> effectiveAudio.label
                releaseAudio.label.isNotBlank() -> releaseAudio.label
                else -> NxshaAudioPolicy.LABEL_DEFAULT
            }
            val streamQualities = when {
                detectedRes != null && providerType == StreamProviderType.DIRECT_MP4 -> listOf(detectedRes)
                providerType == StreamProviderType.ADAPTIVE_HLS -> listOf("480p", "720p", "1080p", effectiveResCode).distinct()
                else -> listOf(effectiveResCode)
            }

            val enrichedHeaders = VegaProviderProfileRegistry.mergeProviderHeaders(
                providerId = providerEntry.value,
                streamUrl = stream.link,
                existingHeaders = stream.headers
            )

            if (mode == VegaUsageMode.STREAMING) {
                val badgeParts = listOfNotNull(
                    resLabel.takeIf { it.isNotBlank() },
                    audioBadgeText.takeIf { it.isNotBlank() }
                )
                val safeSrvSlug = stream.server.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "srv" }
                val urlSlug = (stream.link.hashCode().toUInt()).toString(16)
                servers.add(
                    PlaybackServer(
                        id = "vega_${providerEntry.value}_${idx}_${safeSrvSlug}_$urlSlug",
                        name = "${providerEntry.displayName} · ${stream.server}",
                        qualityBadge = badgeParts.joinToString(" · "),
                        providerType = providerType,
                        streamUrl = stream.link,
                        providerGroup = providerEntry.displayName,
                        upstreamGroup = managedProviderId,
                        repoId = managedProviderId,
                        audioPriorityLabel = audioBadgeText,
                        resolutionLabel = resLabel,
                        supportedLanguages = verifiedAudioList,
                        supportedSubtitles = stream.subtitles.map { it.language }.distinct(),
                        availableQualities = streamQualities,
                        subtitleUrl = stream.subtitles.firstOrNull()?.uri,
                        headers = enrichedHeaders,
                        statusNote = null,
                        isPrimaryMirror = idx == 0,
                        supportsDownload = stream.isDownloadableByWorkManager
                    )
                )
            }

            if (mode == VegaUsageMode.DOWNLOADING || alsoBuildDownloads) {
                if (!stream.isDownloadableByWorkManager) {
                    if (mode == VegaUsageMode.DOWNLOADING) {
                        val reason = when {
                            stream.drm != null -> "DRM-protected stream rejected"
                            stream.nonDownloadableServer -> "marked non-downloadable by provider"
                            else -> "DASH/non-downloadable stream rejected for WorkManager"
                        }
                        rejected.add("${stream.server}: $reason")
                    }
                    return@forEachIndexed
                }
                val mime = when {
                    stream.normalizedType in setOf("m3u8", "hls") || stream.link.lowercase().contains(".m3u8") ->
                        "application/x-mpegURL"
                    stream.normalizedType == "mkv" || stream.link.lowercase().contains(".mkv") ->
                        "video/x-matroska"
                    stream.normalizedType == "webm" || stream.link.lowercase().contains(".webm") ->
                        "video/webm"
                    else -> "video/mp4"
                }
                val dlResCode = detectedRes ?: fallback480PlusRes
                val dlResLabel = when (dlResCode) {
                    "2160p" -> "4K"
                    else -> dlResCode
                }
                downloadOptions.add(
                    DownloadOption(
                        resolutionCode = dlResCode,
                        resolutionLabel = dlResLabel,
                        estimatedSizeLabel = "${providerEntry.displayName} · ${stream.normalizedType.ifBlank { "VIDEO" }.uppercase(Locale.US)}",
                        audioLabel = audioBadgeText.ifBlank { releaseAudio.label },
                        providerRepoId = managedProviderId,
                        providerRepoName = providerEntry.displayName,
                        providerServerName = stream.server,
                        downloadUrl = stream.link,
                        isDirectFile = true,
                        fallbackUrl = "",
                        mimeType = mime,
                        isAuthorizedDirect = true,
                        isNxshaInPlayerDownload = false,
                        headers = enrichedHeaders
                    )
                )
            }
        }

        fun rankAudioLabel(label: String): Int {
            val code = NxshaAudioPolicy.normalizeCode(label)
            return when (targetAudioCode) {
                NxshaAudioPolicy.CODE_ENG -> when (code) {
                    NxshaAudioPolicy.CODE_ENG -> 0
                    NxshaAudioPolicy.CODE_HINDI -> 1
                    else -> 2
                }
                NxshaAudioPolicy.CODE_DEFAULT -> when (code) {
                    NxshaAudioPolicy.CODE_DEFAULT -> 0
                    NxshaAudioPolicy.CODE_HINDI -> 1
                    NxshaAudioPolicy.CODE_ENG -> 2
                    else -> 3
                }
                else -> when (code) {
                    NxshaAudioPolicy.CODE_HINDI -> 0
                    NxshaAudioPolicy.CODE_ENG -> 1
                    else -> 2
                }
            }
        }

        val rankedServers = servers.sortedWith(
            compareBy<PlaybackServer> { rankAudioLabel(it.audioPriorityLabel) }
                .thenBy { srv ->
                    val code = normalizeResolutionCode(srv.resolutionLabel)
                    if (code == targetResCode && code != "360p") 0 else NxshaResolutionPolicy.rankNear480pOrMore(code) + 1
                }
        ).mapIndexed { i, srv -> srv.copy(isPrimaryMirror = i == 0) }

        val rankedDownloads = downloadOptions.sortedWith(
            compareBy<DownloadOption> { rankAudioLabel(it.audioLabel) }
                .thenBy { opt ->
                    val code = normalizeResolutionCode(opt.resolutionCode)
                    if (code == targetResCode && code != "360p") 0 else NxshaResolutionPolicy.rankNear480pOrMore(code) + 1
                }
        )

        return VegaResolvedBundle(
            providerId = providerEntry.value,
            providerName = providerEntry.displayName,
            mode = mode,
            streams = sortedStreams,
            playbackServers = rankedServers,
            downloadOptions = rankedDownloads,
            subtitles = subtitles.distinctBy { it.remoteUrl },
            rejectedNotes = rejected
        )
    }

    companion object {
        const val OFFICIAL_VEGA_MANIFEST_URL =
            "https://raw.githubusercontent.com/Zenda-Cross/vega-providers/main/manifest.json"

        fun parseManifestJson(rawJson: String): List<VegaProviderManifestEntry> {
            val trimmed = rawJson.trim()
            if (trimmed.isBlank()) return emptyList()
            val arr = JSONArray(trimmed)
            return buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val value = obj.optString("value", "").trim()
                    if (value.isBlank()) continue
                    val sourceType = ProviderRepositoryType.entries.firstOrNull {
                        it.name.equals(obj.optString("sourceType", ""), ignoreCase = true)
                    } ?: ProviderRepositoryType.VEGA
                    val languagesArr = obj.optJSONArray("languages")
                    val languages = buildList {
                        if (languagesArr != null) {
                            for (j in 0 until languagesArr.length()) {
                                val s = languagesArr.optString(j, "").trim()
                                if (s.isNotBlank()) add(s)
                            }
                        }
                    }
                    val tvTypesArr = obj.optJSONArray("tvTypes")
                    val tvTypes = buildList {
                        if (tvTypesArr != null) {
                            for (j in 0 until tvTypesArr.length()) {
                                val s = tvTypesArr.optString(j, "").trim()
                                if (s.isNotBlank()) add(s)
                            }
                        }
                    }
                    add(
                        VegaProviderManifestEntry(
                            displayName = obj.optString("display_name", value).trim(),
                            value = value,
                            version = obj.optString("version", "1.0").trim(),
                            icon = obj.optString("icon", "").trim(),
                            type = obj.optString("type", "global").trim(),
                            disabled = obj.optBoolean("disabled", false),
                            hasSettings = obj.optBoolean("hasSettings", false),
                            repositoryId = obj.optString("repositoryId", "").trim(),
                            repositoryName = obj.optString("repositoryName", "").trim(),
                            sourceType = sourceType,
                            scriptBaseUrl = obj.optString("scriptBaseUrl", "").trim(),
                            adapterKey = obj.optString("adapterKey", "").trim(),
                            languages = languages,
                            tvTypes = tvTypes,
                            pluginUrl = obj.optString("pluginUrl", "").trim()
                        )
                    )
                }
            }
        }

        private val INDIAN_DUB_PROVIDER_IDS = setOf(
            "moviesmod", "moviesdrive", "hdhub4u", "4khdhub", "vegamovies", "vmovies",
            "bollyflix", "uhdmovies", "luxmovies", "cinemaluxe", "filmyfly", "worldfree4u",
            "topmovies", "vega", "katmoviehd", "mkvcinemas", "extramovies", "castle", "movieboxweb"
        )

        /**
         * Classifies a separate dubbed release title strictly for spoken audio:
         * `Hindi > English > Original/Source audio`.
         * Never mistakes Hindi subtitles (`Hindi Sub`, `ESub`, `Subtitles`), `Multi-Sub`,
         * or global non-Hindi `Dual/Multi` releases for Hindi audio.
         */
        fun classifyReleaseAudio(
            title: String,
            fallbackOriginalLang: String = "Original Audio",
            providerId: String = ""
        ): VegaAudioClassification {
            // Normalize underscores, dots, slashes, brackets so filenames like Movie_2025_Hindi_720p match cleanly
            val normalizedText = title
                .replace(Regex("[_.\\-/|\\[\\]()+]+"), " ")
                .replace(Regex("""\b(hindi|english|eng|hi|tamil|telugu|japanese|korean|multi|dual)\s*(sub|subs|subtitle|subtitles|cc|quality|server|cdn)\b""", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("""\b(e\s*sub|esub|hc\s*sub|hardsub|msub|msubs|multisub|multisubs)\b""", RegexOption.IGNORE_CASE), " ")
                .lowercase(Locale.US)

            val hasExplicitHindi = Regex("""\b(hindi|hin|hnd|hind|bollywood|hi\s*in|hin\s*eng|eng\s*hin)\b""")
                .containsMatchIn(normalizedText) ||
                title.contains("हिन्दी") ||
                title.contains("हिंदी")
            val hasExplicitDualOrMultiAudio = Regex("""\b(dual\s*audio|multi\s*audio)\b""")
                .containsMatchIn(normalizedText)
            val isIndianDubProvider = providerId.lowercase(Locale.US).let { pid ->
                pid.isNotBlank() && INDIAN_DUB_PROVIDER_IDS.any { pid.contains(it) }
            }
            val hasNonHindiAsianOrEuroLang = Regex("""\b(korean|kor|japanese|jpn|chinese|mandarin|cantonese|thai|spanish|french|german|italian|turkish|russian)\b""")
                .containsMatchIn(normalizedText)
            // Only treat "Dual Audio" / "Multi Audio" as Hindi when it comes from an Indian dub catalog
            // AND does not name a foreign-only non-Hindi language without explicitly mentioning Hindi.
            val hasHindi = hasExplicitHindi ||
                (hasExplicitDualOrMultiAudio && isIndianDubProvider && !hasNonHindiAsianOrEuroLang)
            val hasEnglish = Regex("""\b(english|eng)\b""")
                .containsMatchIn(normalizedText)
            val regionalOrForeign: Pair<String, String>? = when {
                Regex("""\b(tamil|tam)\b""").containsMatchIn(normalizedText) -> "ta" to "Tamil"
                Regex("""\b(telugu|tel)\b""").containsMatchIn(normalizedText) -> "te" to "Telugu"
                Regex("""\b(malayalam|mal)\b""").containsMatchIn(normalizedText) -> "ml" to "Malayalam"
                Regex("""\b(kannada|kan)\b""").containsMatchIn(normalizedText) -> "kn" to "Kannada"
                Regex("""\b(japanese|jpn)\b""").containsMatchIn(normalizedText) -> "ja" to "Japanese"
                Regex("""\b(korean|kor)\b""").containsMatchIn(normalizedText) -> "ko" to "Korean"
                Regex("""\b(bengali|bangla)\b""").containsMatchIn(normalizedText) -> "bn" to "Bengali"
                Regex("""\b(marathi)\b""").containsMatchIn(normalizedText) -> "mr" to "Marathi"
                Regex("""\b(punjabi)\b""").containsMatchIn(normalizedText) -> "pa" to "Punjabi"
                else -> null
            }

            return when {
                hasHindi -> VegaAudioClassification(
                    priorityRank = 0,
                    label = NxshaAudioPolicy.LABEL_HINDI,
                    code = NxshaAudioPolicy.CODE_HINDI,
                    isSeparateDubbedRelease = true
                )
                hasEnglish -> VegaAudioClassification(
                    priorityRank = 1,
                    label = NxshaAudioPolicy.LABEL_ENG,
                    code = NxshaAudioPolicy.CODE_ENG,
                    isSeparateDubbedRelease = true
                )
                regionalOrForeign != null -> VegaAudioClassification(
                    priorityRank = 2,
                    label = regionalOrForeign.second,
                    code = regionalOrForeign.first,
                    isSeparateDubbedRelease = true
                )
                else -> VegaAudioClassification(
                    priorityRank = 2,
                    label = fallbackOriginalLang.ifBlank { NxshaAudioPolicy.LABEL_DEFAULT },
                    code = NxshaAudioPolicy.CODE_DEFAULT,
                    isSeparateDubbedRelease = false
                )
            }
        }

        fun rankReleaseGroups(
            groups: List<VegaLinkGroup>,
            preferredAudioLang: String = "hi",
            providerId: String = ""
        ): List<Pair<VegaLinkGroup, VegaAudioClassification>> {
            val pref = preferredAudioLang.trim().lowercase(Locale.US)
            return groups.map { grp ->
                val fullGroupText = buildString {
                    append(grp.title).append(' ')
                    append(grp.quality).append(' ')
                    grp.directLinks.take(6).forEach { dl ->
                        append(dl.title).append(' ').append(dl.quality).append(' ')
                    }
                }
                val cls = classifyReleaseAudio(fullGroupText, providerId = providerId)
                grp to cls
            }.sortedWith(compareBy { (_, cls) ->
                when (pref) {
                    "en", "eng", "english" -> when (cls.priorityRank) {
                        1 -> 0
                        0 -> 1
                        else -> 2
                    }
                    "orig", "original", "default" -> when (cls.priorityRank) {
                        2 -> 0
                        0 -> 1
                        else -> 2
                    }
                    else -> cls.priorityRank // Default: Hindi (0) > English (1) > Original (2)
                }
            })
        }

        internal fun inferStreamResolutionCode(
            stream: VegaStream,
            fallbackHint: String? = null
        ): String? {
            val sources = listOf(stream.quality, stream.server, stream.link, stream.releaseTitle, fallbackHint.orEmpty())
            for (src in sources) {
                val matched = detectResolutionToken(src)
                if (matched != null) return matched
            }
            return null
        }

        internal fun detectResolutionToken(raw: String?): String? {
            val clean = raw.orEmpty().trim().lowercase(Locale.US)
            if (clean.isBlank()) return null
            return when {
                Regex("""\b(2160p?|4k|uhd)\b""").containsMatchIn(clean) || clean.contains("2160") -> "2160p"
                Regex("""\b(1440p?|2k|qhd)\b""").containsMatchIn(clean) || clean.contains("1440") -> "1440p"
                Regex("""\b(1080p?|fhd|full\s*hd)\b""").containsMatchIn(clean) || clean.contains("1080p") || clean.contains("_1080") -> "1080p"
                Regex("""\b(720p?|hd\s*720)\b""").containsMatchIn(clean) || clean.contains("720p") || clean.contains("_720") -> "720p"
                Regex("""\b(480p?|sd\s*480)\b""").containsMatchIn(clean) || clean.contains("480p") || clean.contains("_480") -> "480p"
                Regex("""\b360p?\b""").containsMatchIn(clean) || clean.contains("360p") || clean.contains("_360") -> "360p"
                else -> null
            }
        }

        fun normalizeResolutionCode(raw: String?): String {
            return detectResolutionToken(raw) ?: "480p"
        }

        fun rankStreamsByResolution(
            streams: List<VegaStream>,
            preferredQuality: String = "480p",
            fallbackHint: String? = null
        ): List<VegaStream> {
            val cleanPref = preferredQuality.trim().lowercase(Locale.US)
            val isExplicitTarget = cleanPref.isNotBlank() &&
                cleanPref != "auto" &&
                detectResolutionToken(cleanPref) != null
            val target = normalizeResolutionCode(preferredQuality)
            fun heightOf(code: String): Int = when (code) {
                "360p" -> 360
                "480p" -> 480
                "720p" -> 720
                "1080p" -> 1080
                "1440p" -> 1440
                "2160p" -> 2160
                else -> 480
            }
            val targetHeight = heightOf(target)
            fun score(stream: VegaStream): Int {
                val res = inferStreamResolutionCode(stream, fallbackHint) ?: "480p"
                if (res == target) return 0
                if (isExplicitTarget && target != "480p") {
                    val h = heightOf(res)
                    val delta = kotlin.math.abs(h - targetHeight)
                    return if (res == "360p" && target != "360p") 4000 + delta else 10 + delta
                }
                return when (res) {
                    "480p" -> 1
                    "720p" -> 2
                    "1080p" -> 3
                    "1440p" -> 4
                    "2160p" -> 5
                    "360p" -> 10 // Avoid sub-480p whenever >= 480p exists
                    else -> 6
                }
            }
            return streams.sortedBy { score(it) }
        }
    }
}
