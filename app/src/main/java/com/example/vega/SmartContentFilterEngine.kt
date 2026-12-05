package com.example.vega

import com.example.data.playback.NetworkQualityAdvisor
import com.example.data.playback.NxshaAudioPolicy
import com.example.data.playback.NxshaResolutionPolicy
import com.example.data.playback.StreamDiagnosticsService
import com.example.model.DownloadOption
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.PlaybackServer
import com.example.model.StreamProviderType
import java.util.Locale

enum class SmartAudioFilter(val label: String, val code: String) {
    PREFERRED("Preferred", "auto"),
    HINDI("Hindi / Dual", "hi"),
    ENGLISH("English", "en"),
    ORIGINAL("Original", "default"),
    SUBBED("Subbed", "sub")
}

enum class SmartQualityFilter(val label: String, val targetHeight: Int) {
    PREFERRED("Preferred", 0),
    SD_480("480p", 480),
    HD_720("720p", 720),
    FHD_1080("1080p", 1080),
    UHD_4K("4K", 2160)
}

enum class SmartModeFilter(val label: String) {
    ALL("All"),
    STREAM_READY("Stream Ready"),
    DOWNLOAD_READY("Download Ready")
}

enum class SmartMediaTypeFilter(val label: String) {
    ALL("All"),
    MOVIES("Movies"),
    SERIES("Series"),
    ANIME("Anime")
}

enum class SmartSourceFilter(val label: String) {
    ALL("All Sources"),
    VEGA("Vega"),
    CLOUDSTREAM("CloudStream"),
    NXSHA("Nxsha")
}

enum class SmartSortOrder(val label: String) {
    SMART_BEST("Smart Best"),
    FASTEST("Fastest"),
    HIGHEST_QUALITY("Highest Quality"),
    DATA_SAVER("Data Saver"),
    LATEST("Latest")
}

enum class ProviderSortOrder(val label: String) {
    SMART_BEST("Smart Best"),
    ENABLED_FIRST("Enabled First"),
    FASTEST("Fastest Latency"),
    NAME_ASC("A–Z")
}

/**
 * Shared reactive filter state across Home, Search, Provider Manager, Player Sources,
 * and Download Sheets so user audio, resolution, mode, and source preferences stay unified.
 */
data class SmartContentFilterState(
    val audio: SmartAudioFilter = SmartAudioFilter.PREFERRED,
    val quality: SmartQualityFilter = SmartQualityFilter.PREFERRED,
    val mode: SmartModeFilter = SmartModeFilter.ALL,
    val mediaType: SmartMediaTypeFilter = SmartMediaTypeFilter.ALL,
    val source: SmartSourceFilter = SmartSourceFilter.ALL,
    val specificProviderId: String = "",
    val sortOrder: SmartSortOrder = SmartSortOrder.SMART_BEST
) {
    val activeFilterCount: Int
        get() {
            var count = 0
            if (audio != SmartAudioFilter.PREFERRED) count++
            if (quality != SmartQualityFilter.PREFERRED) count++
            if (mode != SmartModeFilter.ALL) count++
            if (mediaType != SmartMediaTypeFilter.ALL) count++
            if (source != SmartSourceFilter.ALL) count++
            if (specificProviderId.isNotBlank()) count++
            if (sortOrder != SmartSortOrder.SMART_BEST) count++
            return count
        }

    val isDefault: Boolean get() = activeFilterCount == 0
}

/**
 * Unified Smart Filter & Ranking Engine for:
 * 1. Providers in ManageProvidersScreen (ecosystem, status, capabilities, speed, sort).
 * 2. Provider-direct MediaItems in Home, Films, Series, and Search.
 * 3. Live PlaybackServers inside PlayerScreen.
 * 4. Direct DownloadOptions inside DetailsScreen / DownloadSheet.
 */
object SmartContentFilterEngine {

    fun filterAndSortProviders(
        providers: List<VegaProviderUiState>,
        query: String = "",
        repoFilter: SmartSourceFilter = SmartSourceFilter.ALL,
        onlyEnabled: Boolean = false,
        onlyWorking: Boolean = false,
        onlyHindi: Boolean = false,
        onlyMultiRes: Boolean = false,
        onlyDownloadCapable: Boolean = false,
        onlyStreamEnabled: Boolean = false,
        onlyDownloadEnabled: Boolean = false,
        onlyAnime: Boolean = false,
        onlyFast: Boolean = false,
        repositoryIdFilter: String = "",
        sortOrder: ProviderSortOrder = ProviderSortOrder.SMART_BEST,
        runtimeHealth: Map<String, VegaProviderRuntimeStatus> = emptyMap()
    ): List<VegaProviderUiState> {
        val q = query.trim()
        val nowMs = System.currentTimeMillis()
        fun isCoolingDown(item: VegaProviderUiState): Boolean {
            val rt = runtimeHealth[item.manifest.value.lowercase(Locale.US)]
                ?: runtimeHealth[item.manifest.value]
            return rt?.isCoolingDown(nowMs) == true
        }
        val filtered = providers.filter { item ->
            val profile = VegaProviderProfileRegistry.profileFor(item.manifest.adapterKey.ifBlank { item.manifest.value })
            val matchesQuery = q.isBlank() ||
                item.manifest.displayName.contains(q, ignoreCase = true) ||
                item.manifest.value.contains(q, ignoreCase = true) ||
                item.manifest.repositoryName.contains(q, ignoreCase = true) ||
                item.manifest.languages.any { it.contains(q, ignoreCase = true) }

            val matchesRepoType = when (repoFilter) {
                SmartSourceFilter.ALL, SmartSourceFilter.NXSHA -> true
                SmartSourceFilter.VEGA -> item.manifest.sourceType == ProviderRepositoryType.VEGA
                SmartSourceFilter.CLOUDSTREAM -> item.manifest.sourceType == ProviderRepositoryType.CLOUDSTREAM
            }
            val matchesRepoId = repositoryIdFilter.isBlank() ||
                item.manifest.repositoryId.equals(repositoryIdFilter, ignoreCase = true)
            val matchesEnabled = !onlyEnabled || item.switchState.isEnabled
            val matchesWorking = !onlyWorking ||
                item.compatibility.level == VegaCompatibilityLevel.WORKING ||
                item.compatibility.level == VegaCompatibilityLevel.STREAMING_ONLY
            val matchesHindi = !onlyHindi ||
                item.compatibility.supportsHindi ||
                profile.supportsHindi ||
                item.manifest.languages.any { it.equals("hi", true) || it.contains("hindi", true) }
            val matchesMultiRes = !onlyMultiRes || item.compatibility.supportsMultiRes || profile.supportsMultiRes
            val matchesDownloadCapable = !onlyDownloadCapable || (item.compatibility.supportsDownloads && profile.supportsDownloads)
            val matchesStreamOn = !onlyStreamEnabled || item.switchState.streamingEnabled
            val matchesDownloadOn = !onlyDownloadEnabled || item.switchState.downloadingEnabled
            val matchesAnime = !onlyAnime ||
                profile.categories.any { it.equals("Anime", ignoreCase = true) } ||
                item.manifest.tvTypes.any { it.contains("anime", ignoreCase = true) }
            val matchesFast = !onlyFast ||
                (item.compatibility.latencyMs in 1L..1500L) ||
                (item.compatibility.compositeScore >= 650)

            matchesQuery &&
                matchesRepoType &&
                matchesRepoId &&
                matchesEnabled &&
                matchesWorking &&
                matchesHindi &&
                matchesMultiRes &&
                matchesDownloadCapable &&
                matchesStreamOn &&
                matchesDownloadOn &&
                matchesAnime &&
                matchesFast
        }

        return when (sortOrder) {
            ProviderSortOrder.SMART_BEST -> filtered.sortedWith(
                compareByDescending<VegaProviderUiState> { it.switchState.isEnabled }
                    .thenBy { if (isCoolingDown(it)) 1 else 0 }
                    .thenBy { levelRank(it.compatibility.level) }
                    .thenByDescending { it.compatibility.compositeScore }
                    .thenBy { if (it.compatibility.latencyMs > 0L) it.compatibility.latencyMs else Long.MAX_VALUE }
                    .thenBy { it.manifest.displayName.lowercase(Locale.US) }
            )
            ProviderSortOrder.ENABLED_FIRST -> filtered.sortedWith(
                compareByDescending<VegaProviderUiState> { it.switchState.isEnabled }
                    .thenBy { if (isCoolingDown(it)) 1 else 0 }
                    .thenByDescending { it.switchState.streamingEnabled && it.switchState.downloadingEnabled }
                    .thenByDescending { it.compatibility.compositeScore }
                    .thenBy { it.manifest.displayName.lowercase(Locale.US) }
            )
            ProviderSortOrder.FASTEST -> filtered.sortedWith(
                compareBy<VegaProviderUiState> {
                    val lat = it.compatibility.latencyMs
                    if (lat > 0L) lat else Long.MAX_VALUE
                }
                    .thenBy { levelRank(it.compatibility.level) }
                    .thenByDescending { it.compatibility.compositeScore }
            )
            ProviderSortOrder.NAME_ASC -> filtered.sortedBy { it.manifest.displayName.lowercase(Locale.US) }
        }
    }

    fun filterAndSortMediaItems(
        items: List<MediaItem>,
        filter: SmartContentFilterState,
        preferredAudioLang: String = "hi",
        preferredQuality: String = "480p",
        downloadEnabledProviderIds: Set<String> = emptySet()
    ): List<MediaItem> {
        if (items.isEmpty()) return emptyList()
        val filtered = items.filter { item ->
            val combinedMeta = "${item.title} ${item.audioBadge} ${item.originalLanguage} ${item.spokenLanguages.joinToString(" ")} ${item.genres.joinToString(" ")}".lowercase(Locale.US)
            val matchesAudio = when (filter.audio) {
                SmartAudioFilter.PREFERRED -> true
                SmartAudioFilter.HINDI -> item.isHindiDubbed ||
                    combinedMeta.contains("hindi") ||
                    combinedMeta.contains("dual audio") ||
                    combinedMeta.contains("multi audio")
                SmartAudioFilter.ENGLISH -> combinedMeta.contains("english") ||
                    combinedMeta.contains("eng") ||
                    item.originalLanguage.equals("English", ignoreCase = true)
                SmartAudioFilter.ORIGINAL -> !item.isHindiDubbed || combinedMeta.contains("original")
                SmartAudioFilter.SUBBED -> combinedMeta.contains("sub") ||
                    combinedMeta.contains("esub") ||
                    combinedMeta.contains("subtitle")
            }

            val detectedHeight = NxshaResolutionPolicy.parseHeight(
                item.detectedQualityTag.ifBlank { item.title }
            ) ?: 0
            val matchesQuality = when (filter.quality) {
                SmartQualityFilter.PREFERRED -> true
                else -> detectedHeight == 0 || detectedHeight >= filter.quality.targetHeight
            }

            val matchesMode = when (filter.mode) {
                SmartModeFilter.ALL -> true
                SmartModeFilter.STREAM_READY -> item.isFromVegaProvider || item.hasNxshaPlayableId || !item.previewStreamUrl.isNullOrBlank()
                SmartModeFilter.DOWNLOAD_READY -> {
                    val cleanProv = VegaProviderIds.extractVegaValue(item.sourceProviderId)
                    item.isFromVegaProvider && (
                        downloadEnabledProviderIds.isEmpty() ||
                            cleanProv in downloadEnabledProviderIds ||
                            VegaProviderProfileRegistry.profileFor(cleanProv).supportsDownloads
                        )
                }
            }

            val isAnime = item.aniListId != null ||
                item.genres.any { it.contains("anime", ignoreCase = true) } ||
                combinedMeta.contains("anime") ||
                normalizeProviderKey(item.sourceProviderId).removePrefix("cs_") in VegaProviderRepository.ANIME_ONLY_PROVIDERS
            val matchesType = when (filter.mediaType) {
                SmartMediaTypeFilter.ALL -> true
                SmartMediaTypeFilter.MOVIES -> item.mediaType == MediaType.MOVIE && !isAnime
                SmartMediaTypeFilter.SERIES -> item.mediaType == MediaType.SERIES
                SmartMediaTypeFilter.ANIME -> isAnime
            }

            val repoTypeUpper = item.sourceRepoType.uppercase(Locale.US)
            val matchesSource = when (filter.source) {
                SmartSourceFilter.ALL -> true
                SmartSourceFilter.VEGA -> item.isFromVegaProvider && (repoTypeUpper.isBlank() || repoTypeUpper == "VEGA")
                SmartSourceFilter.CLOUDSTREAM -> repoTypeUpper == "CLOUDSTREAM"
                SmartSourceFilter.NXSHA -> !item.isFromVegaProvider && item.hasNxshaPlayableId
            }

            val matchesProvider = matchesSpecificProvider(item.sourceProviderId, filter.specificProviderId)

            matchesAudio && matchesQuality && matchesMode && matchesType && matchesSource && matchesProvider
        }

        val prefAudioCode = if (filter.audio != SmartAudioFilter.PREFERRED) filter.audio.code else NxshaAudioPolicy.normalizeCode(preferredAudioLang)
        val targetH = if (filter.quality != SmartQualityFilter.PREFERRED) {
            filter.quality.targetHeight
        } else {
            NxshaResolutionPolicy.parseHeight(preferredQuality) ?: 480
        }

        return when (filter.sortOrder) {
            SmartSortOrder.SMART_BEST -> filtered.sortedWith(
                compareBy<MediaItem> { mediaAudioPreferenceRank(it, prefAudioCode) }
                    .thenBy { item ->
                        val h = NxshaResolutionPolicy.parseHeight(item.detectedQualityTag.ifBlank { item.title }) ?: 0
                        if (h > 0) kotlin.math.abs(h - targetH) else 500
                    }
                    .thenByDescending { if (it.isFromVegaProvider) 1 else 0 }
                    .thenByDescending { it.rating }
            )
            SmartSortOrder.FASTEST -> filtered.sortedWith(
                compareByDescending<MediaItem> { if (it.isFromVegaProvider) 1 else 0 }
                    .thenBy { mediaAudioPreferenceRank(it, prefAudioCode) }
            )
            SmartSortOrder.HIGHEST_QUALITY -> filtered.sortedByDescending { item ->
                NxshaResolutionPolicy.parseHeight(item.detectedQualityTag.ifBlank { item.title }) ?: 0
            }
            SmartSortOrder.DATA_SAVER -> filtered.sortedBy { item ->
                val h = NxshaResolutionPolicy.parseHeight(item.detectedQualityTag.ifBlank { item.title }) ?: 720
                if (h in 360..480) 0 else h
            }
            SmartSortOrder.LATEST -> filtered.sortedByDescending {
                Regex("""(19\d{2}|20\d{2})""").find(it.releaseYear.ifBlank { it.title })?.value?.toIntOrNull() ?: 0
            }
        }
    }

    fun filterAndSortServers(
        servers: List<PlaybackServer>,
        filter: SmartContentFilterState,
        preferredAudioLang: String = "hi",
        preferredQuality: String = "480p",
        originalLanguage: String = "",
        fallbackToUnfiltered: Boolean = true
    ): List<PlaybackServer> {
        if (servers.isEmpty()) return emptyList()
        val effectiveAudioCode = if (filter.audio != SmartAudioFilter.PREFERRED) {
            filter.audio.code
        } else {
            NxshaAudioPolicy.normalizeCode(preferredAudioLang)
        }
        val targetHeight = if (filter.quality != SmartQualityFilter.PREFERRED) {
            filter.quality.targetHeight
        } else {
            NxshaResolutionPolicy.parseHeight(preferredQuality) ?: 480
        }

        val matching = servers.filter { srv ->
            val text = "${srv.name} ${srv.audioPriorityLabel} ${srv.supportedLanguages.joinToString(" ")} ${srv.qualityBadge}".lowercase(Locale.US)
            val matchesAudio = when (filter.audio) {
                SmartAudioFilter.PREFERRED -> true
                SmartAudioFilter.HINDI -> text.contains("hindi") || text.contains("dual") || text.contains("multi")
                SmartAudioFilter.ENGLISH -> text.contains("english") || text.contains("eng")
                SmartAudioFilter.ORIGINAL -> !text.contains("hindi") || text.contains("original")
                SmartAudioFilter.SUBBED -> text.contains("sub") || text.contains("esub")
            }
            val srvHeight = NxshaResolutionPolicy.parseHeight(srv.resolutionLabel) ?: 0
            val matchesQuality = when (filter.quality) {
                SmartQualityFilter.PREFERRED -> true
                else -> srvHeight == 0 || srvHeight == filter.quality.targetHeight || srvHeight >= filter.quality.targetHeight
            }
            val matchesMode = when (filter.mode) {
                SmartModeFilter.ALL, SmartModeFilter.STREAM_READY -> true
                SmartModeFilter.DOWNLOAD_READY -> srv.providerType != StreamProviderType.WEB_EMBED
            }
            val matchesSource = when (filter.source) {
                SmartSourceFilter.ALL -> true
                SmartSourceFilter.VEGA -> (srv.repoId.startsWith("vega:") && !srv.repoId.startsWith("vega:cs_")) ||
                    srv.repoId.startsWith("vega_") ||
                    srv.providerGroup.contains("Vega", ignoreCase = true)
                SmartSourceFilter.CLOUDSTREAM -> srv.repoId.startsWith("vega:cs_") ||
                    srv.repoId.startsWith("cs_") ||
                    srv.providerGroup.contains("CloudStream", ignoreCase = true)
                SmartSourceFilter.NXSHA -> srv.providerType == StreamProviderType.WEB_EMBED ||
                    srv.repoId.equals("nxsha", ignoreCase = true) ||
                    srv.providerGroup.contains("Nxsha", ignoreCase = true)
            }
            val matchesProvider = matchesSpecificProvider(srv.repoId, filter.specificProviderId) ||
                (filter.specificProviderId.isNotBlank() && srv.providerGroup.contains(normalizeProviderKey(filter.specificProviderId).removePrefix("cs_"), ignoreCase = true))
            matchesAudio && matchesQuality && matchesMode && matchesSource && matchesProvider
        }
        val filtered = if (fallbackToUnfiltered) matching.ifEmpty { servers } else matching
        if (filtered.isEmpty()) return emptyList()

        return when (filter.sortOrder) {
            SmartSortOrder.SMART_BEST -> filtered.sortedWith(
                compareBy<PlaybackServer> { srv ->
                    if (srv.providerType == StreamProviderType.WEB_EMBED) 1 else 0
                }.thenBy { srv ->
                    StreamDiagnosticsService.resolveServerAudioRank(
                        server = srv,
                        preferredAudioLang = effectiveAudioCode,
                        originalLanguage = originalLanguage
                    )
                }.thenBy { srv ->
                    val h = NxshaResolutionPolicy.parseHeight(srv.resolutionLabel) ?: 0
                    if (h > 0) {
                        val sub480Penalty = if (h < NxshaResolutionPolicy.MIN_PREFERRED_HEIGHT &&
                            targetHeight >= NxshaResolutionPolicy.MIN_PREFERRED_HEIGHT
                        ) 10_000 else 0
                        sub480Penalty + kotlin.math.abs(h - targetHeight)
                    } else {
                        NetworkQualityAdvisor.resolutionLadderRank(srv.resolutionLabel)
                    }
                }
            )
            SmartSortOrder.FASTEST -> filtered.sortedWith(
                compareBy<PlaybackServer> { srv -> if (srv.providerType == StreamProviderType.WEB_EMBED) 1 else 0 }
                    .thenBy { NetworkQualityAdvisor.resolutionLadderRank(it.resolutionLabel) }
            )
            SmartSortOrder.HIGHEST_QUALITY -> filtered.sortedByDescending {
                NxshaResolutionPolicy.parseHeight(it.resolutionLabel) ?: 0
            }
            SmartSortOrder.DATA_SAVER -> filtered.sortedBy {
                val h = NxshaResolutionPolicy.parseHeight(it.resolutionLabel) ?: 720
                if (h in 360..480) 0 else h
            }
            SmartSortOrder.LATEST -> filtered
        }
    }

    fun filterAndSortDownloadOptions(
        options: List<DownloadOption>,
        filter: SmartContentFilterState,
        preferredAudioLang: String = "hi",
        preferredQuality: String = "480p",
        fallbackToUnfiltered: Boolean = true,
        directVideoOnly: Boolean = false
    ): List<DownloadOption> {
        if (options.isEmpty()) return emptyList()
        val effectiveAudioCode = if (filter.audio != SmartAudioFilter.PREFERRED) {
            filter.audio.code
        } else {
            NxshaAudioPolicy.normalizeCode(preferredAudioLang)
        }
        val targetHeight = if (filter.quality != SmartQualityFilter.PREFERRED) {
            filter.quality.targetHeight
        } else {
            NxshaResolutionPolicy.parseHeight(preferredQuality) ?: 480
        }

        fun isDirectVideoContainer(opt: DownloadOption): Boolean {
            val mime = opt.mimeType.lowercase(Locale.US)
            val url = opt.downloadUrl.lowercase(Locale.US)
            return mime.contains("mp4") || mime.contains("matroska") || url.contains(".mp4") || url.contains(".mkv")
        }

        val matching = options.filter { opt ->
            val text = "${opt.resolutionLabel} ${opt.audioLabel} ${opt.providerRepoName} ${opt.providerServerName}".lowercase(Locale.US)
            val matchesAudio = when (filter.audio) {
                SmartAudioFilter.PREFERRED -> true
                SmartAudioFilter.HINDI -> text.contains("hindi") || text.contains("dual") || text.contains("multi")
                SmartAudioFilter.ENGLISH -> text.contains("english") || text.contains("eng")
                SmartAudioFilter.ORIGINAL -> !text.contains("hindi") || text.contains("original")
                SmartAudioFilter.SUBBED -> text.contains("sub") || text.contains("esub")
            }
            val optHeight = NxshaResolutionPolicy.parseHeight(opt.resolutionCode.ifBlank { opt.resolutionLabel }) ?: 0
            val matchesQuality = when (filter.quality) {
                SmartQualityFilter.PREFERRED -> true
                SmartQualityFilter.UHD_4K -> optHeight >= 2160 || (fallbackToUnfiltered && optHeight == 0)
                else -> optHeight == filter.quality.targetHeight || (fallbackToUnfiltered && optHeight == 0)
            }
            val isCs = opt.providerRepoId.startsWith("vega:cs_") ||
                opt.providerRepoId.startsWith("cs_") ||
                opt.providerRepoName.contains("CloudStream", ignoreCase = true)
            val matchesSource = when (filter.source) {
                SmartSourceFilter.ALL -> true
                SmartSourceFilter.VEGA -> !isCs && opt.providerRepoId.startsWith("vega:")
                SmartSourceFilter.CLOUDSTREAM -> isCs
                SmartSourceFilter.NXSHA -> !opt.providerRepoId.startsWith("vega:")
            }
            val matchesProvider = matchesSpecificProvider(opt.providerRepoId, filter.specificProviderId) ||
                (filter.specificProviderId.isNotBlank() && opt.providerRepoName.contains(normalizeProviderKey(filter.specificProviderId).removePrefix("cs_"), ignoreCase = true))
            val matchesDirect = !directVideoOnly || (opt.isDirectFile && isDirectVideoContainer(opt))
            matchesAudio && matchesQuality && matchesSource && matchesProvider && matchesDirect
        }
        val filtered = if (fallbackToUnfiltered) matching.ifEmpty { options } else matching
        if (filtered.isEmpty()) return emptyList()

        return when (filter.sortOrder) {
            SmartSortOrder.SMART_BEST -> filtered.sortedWith(
                compareBy<DownloadOption> { opt ->
                    val cls = VegaEngineService.classifyReleaseAudio(
                        title = "${opt.audioLabel} ${opt.providerServerName} ${opt.resolutionLabel}"
                    )
                    when (effectiveAudioCode) {
                        NxshaAudioPolicy.CODE_ENG -> when (cls.priorityRank) { 1 -> 0; 0 -> 1; else -> 2 }
                        NxshaAudioPolicy.CODE_DEFAULT -> when (cls.priorityRank) { 2 -> 0; 0 -> 1; else -> 2 }
                        else -> cls.priorityRank
                    }
                }.thenBy { opt ->
                    val h = NxshaResolutionPolicy.parseHeight(opt.resolutionCode.ifBlank { opt.resolutionLabel }) ?: 0
                    if (h > 0) {
                        val sub480Penalty = if (h < NxshaResolutionPolicy.MIN_PREFERRED_HEIGHT &&
                            targetHeight >= NxshaResolutionPolicy.MIN_PREFERRED_HEIGHT
                        ) 10_000 else 0
                        sub480Penalty + kotlin.math.abs(h - targetHeight)
                    } else {
                        500
                    }
                }.thenBy { opt -> if (isDirectVideoContainer(opt)) 0 else 1 }
            )
            SmartSortOrder.FASTEST -> filtered.sortedBy { opt ->
                if (isDirectVideoContainer(opt)) 0 else 1
            }
            SmartSortOrder.HIGHEST_QUALITY -> filtered.sortedByDescending { opt ->
                NxshaResolutionPolicy.parseHeight(opt.resolutionCode.ifBlank { opt.resolutionLabel }) ?: 0
            }
            SmartSortOrder.DATA_SAVER -> filtered.sortedBy { opt ->
                val h = NxshaResolutionPolicy.parseHeight(opt.resolutionCode.ifBlank { opt.resolutionLabel }) ?: 720
                if (h in 360..480) 0 else h
            }
            SmartSortOrder.LATEST -> filtered
        }
    }

    private fun normalizeProviderKey(raw: String?): String =
        VegaProviderIds.extractVegaValue(raw)
            .removePrefix("vega:")
            .trim()
            .lowercase(Locale.US)

    private fun matchesSpecificProvider(candidateProviderId: String?, specificProviderId: String): Boolean {
        val target = normalizeProviderKey(specificProviderId)
        if (target.isBlank()) return true
        val candidate = normalizeProviderKey(candidateProviderId)
        if (candidate.isBlank()) return false
        return candidate == target || candidate.removePrefix("cs_") == target.removePrefix("cs_")
    }

    private fun mediaAudioPreferenceRank(item: MediaItem, preferredAudioCode: String): Int {
        val text = "${item.title} ${item.audioBadge} ${item.originalLanguage}".lowercase(Locale.US)
        val hasHindi = item.isHindiDubbed || text.contains("hindi") || text.contains("dual audio")
        val hasEng = text.contains("english") || item.originalLanguage.equals("English", ignoreCase = true)
        return when (preferredAudioCode) {
            NxshaAudioPolicy.CODE_ENG -> when {
                hasEng -> 0
                hasHindi -> 1
                else -> 2
            }
            NxshaAudioPolicy.CODE_DEFAULT -> when {
                !hasHindi -> 0
                else -> 1
            }
            else -> when {
                hasHindi -> 0
                hasEng -> 1
                else -> 2
            }
        }
    }

    private fun levelRank(level: VegaCompatibilityLevel): Int = when (level) {
        VegaCompatibilityLevel.WORKING -> 0
        VegaCompatibilityLevel.STREAMING_ONLY -> 1
        VegaCompatibilityLevel.UNCHECKED -> 2
        VegaCompatibilityLevel.LIMITED -> 3
        VegaCompatibilityLevel.UNAVAILABLE -> 4
        VegaCompatibilityLevel.DISABLED_UPSTREAM -> 5
    }
}
