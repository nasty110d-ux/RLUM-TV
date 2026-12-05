package com.example.vega

import com.example.model.DownloadOption
import com.example.model.MediaItem
import com.example.model.PlaybackServer
import com.example.model.SubtitleCandidate
import java.security.MessageDigest
import java.util.Locale

object VegaProviderIds {
    const val PREFIX = "vega:"

    fun toManagedId(rawVegaValue: String): String {
        val clean = rawVegaValue.trim()
        return if (clean.startsWith(PREFIX)) clean else "$PREFIX$clean"
    }

    fun extractVegaValue(managedOrRawId: String?): String {
        val clean = managedOrRawId.orEmpty().trim()
        return if (clean.startsWith(PREFIX)) clean.removePrefix(PREFIX) else clean
    }

    fun isVegaId(id: String?): Boolean {
        val clean = id.orEmpty().trim()
        return clean.startsWith(PREFIX)
    }

    fun stablePostItemId(providerValue: String, link: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("${providerValue.trim()}|${link.trim()}".toByteArray(Charsets.UTF_8))
        val hex = digest.take(8).joinToString("") { "%02x".format(it) }
        val safeProv = providerValue.trim().lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_").trim('_')
        return "vega_${safeProv}_$hex"
    }
}

enum class VegaCompatibilityLevel(val label: String) {
    WORKING("Working"),
    STREAMING_ONLY("Streaming Only"),
    LIMITED("Limited"),
    UNAVAILABLE("Unavailable"),
    DISABLED_UPSTREAM("Disabled Upstream"),
    UNCHECKED("Unchecked")
}

data class VegaProviderCompatibility(
    val level: VegaCompatibilityLevel = VegaCompatibilityLevel.UNCHECKED,
    val note: String = "Tap test or enable to check compatibility",
    val lastCheckedAtMs: Long = 0L,
    val latencyMs: Long = 0L,
    val supportsHindi: Boolean = false,
    val supportsMultiRes: Boolean = true,
    val supportsDownloads: Boolean = true,
    val probeResultCount: Int = 0,
    val compositeScore: Int = 0
)

enum class ProviderRepositoryType(val badgeLabel: String) {
    VEGA("Vega"),
    CLOUDSTREAM("CloudStream")
}

data class UserRepositoryConfig(
    val id: String,
    val name: String,
    val url: String,
    val type: ProviderRepositoryType,
    val iconUrl: String = "",
    val description: String = "",
    val providerCount: Int = 0,
    val lastSyncedAtMs: Long = 0L,
    val enabled: Boolean = true
)

/**
 * Metadata entry parsed from a user-added Vega `manifest.json` or CloudStream `plugins.json`.
 */
data class VegaProviderManifestEntry(
    val displayName: String,
    val value: String,
    val version: String = "1.0",
    val icon: String = "",
    val type: String = "global",
    val disabled: Boolean = false,
    val hasSettings: Boolean = false,
    val repositoryId: String = "",
    val repositoryName: String = "",
    val sourceType: ProviderRepositoryType = ProviderRepositoryType.VEGA,
    val scriptBaseUrl: String = "",
    val adapterKey: String = "",
    val languages: List<String> = emptyList(),
    val tvTypes: List<String> = emptyList(),
    val pluginUrl: String = ""
) {
    val managedId: String get() = VegaProviderIds.toManagedId(value)
    val isCloudStream: Boolean get() = sourceType == ProviderRepositoryType.CLOUDSTREAM
}

/**
 * Independent per-provider Streaming and Downloading switches.
 * Safe default: BOTH start `false` until explicitly enabled by the user.
 * A provider disabled for streaming is never used as a streaming fallback,
 * and a provider disabled for downloading is never used as a download fallback.
 */
data class VegaProviderSwitchState(
    val providerId: String,
    val streamingEnabled: Boolean = false,
    val downloadingEnabled: Boolean = false
) {
    val isEnabled: Boolean get() = streamingEnabled || downloadingEnabled
}

enum class VegaUsageMode {
    STREAMING,
    DOWNLOADING
}

data class VegaCatalogCategory(
    val title: String,
    val filter: String
)

data class VegaCatalogResponse(
    val catalog: List<VegaCatalogCategory> = emptyList(),
    val genres: List<VegaCatalogCategory> = emptyList()
)

data class VegaPost(
    val title: String,
    val link: String,
    val image: String = "",
    val providerId: String = ""
)

data class VegaDirectLinkItem(
    val title: String,
    val link: String,
    val quality: String = "",
    val episodesLink: String = ""
)

data class VegaLinkGroup(
    val title: String,
    val quality: String = "",
    val episodesLink: String = "",
    val directLinks: List<VegaDirectLinkItem> = emptyList()
)

data class VegaMeta(
    val title: String,
    val synopsis: String = "",
    val image: String = "",
    val imdbId: String = "",
    val type: String = "movie",
    val tags: List<String> = emptyList(),
    val linkList: List<VegaLinkGroup> = emptyList()
)

data class VegaEpisode(
    val title: String,
    val link: String
)

data class VegaSubtitle(
    val title: String,
    val language: String,
    val uri: String,
    val format: String = "srt"
)

data class VegaDrmConfig(
    val licenseServer: String = "",
    val clearKeysJson: String = ""
)

data class VegaStream(
    val server: String,
    val link: String,
    val type: String,
    val quality: String = "",
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<VegaSubtitle> = emptyList(),
    val drm: VegaDrmConfig? = null,
    val nonDownloadableServer: Boolean = false,
    val providerId: String = "",
    val releaseTitle: String = ""
) {
    val normalizedType: String
        get() {
            val raw = type.trim().lowercase(Locale.US)
            return when {
                raw in setOf("mp4", "video/mp4", "m4v") -> "mp4"
                raw in setOf("m3u8", "hls", "application/x-mpegurl", "application/vnd.apple.mpegurl") -> "m3u8"
                raw in setOf("mkv", "video/x-matroska", "matroska") -> "mkv"
                raw in setOf("webm", "video/webm") -> "webm"
                raw in setOf("dash", "mpd", "application/dash+xml") -> "mpd"
                raw in setOf("file", "direct", "video", "stream", "video/*") -> ""
                else -> raw
            }
        }

    val isDirectPlayableInMedia3: Boolean
        get() {
            val lowerLink = link.trim().lowercase(Locale.US)
            if (!lowerLink.startsWith("http://") && !lowerLink.startsWith("https://")) return false
            if (normalizedType in setOf("embed", "iframe", "html", "webpage")) return false
            val pathOnly = lowerLink.substringBefore('?').substringBefore('#')
            if (pathOnly.endsWith(".html") || pathOnly.endsWith(".htm") || pathOnly.endsWith(".php")) {
                return false
            }
            if (lowerLink.contains("nxsha.space/embed") ||
                lowerLink.contains("youtube.com/") ||
                lowerLink.contains("youtu.be/") ||
                lowerLink.contains("t.me/")
            ) {
                return false
            }
            if (normalizedType in setOf("mp4", "m3u8", "hls", "mkv", "webm", "dash", "mpd")) {
                return true
            }
            if (lowerLink.contains(".mp4") ||
                lowerLink.contains(".m3u8") ||
                lowerLink.contains(".mkv") ||
                lowerLink.contains(".webm") ||
                lowerLink.contains(".mpd")
            ) {
                return true
            }
            // Allow extensionless CDN direct file URLs (Pixeldrain API, Gofile store, FSL/Workers/R2, HubCDN, MovieBox/Castle CDN)
            val isDirectCdnUrl = lowerLink.contains("pixeldrain.") ||
                lowerLink.contains("gofile.io/") ||
                lowerLink.contains("workers.dev") ||
                lowerLink.contains("r2.dev") ||
                lowerLink.contains("hubcdn") ||
                lowerLink.contains("fsl") ||
                lowerLink.contains("fastdl") ||
                lowerLink.contains("gpdl") ||
                lowerLink.contains("video-downloads") ||
                lowerLink.contains("archive.org/download/") ||
                lowerLink.contains("mbcdn") ||
                lowerLink.contains("aoneroom") ||
                lowerLink.contains("hlowb") ||
                lowerLink.contains("googleapis.com") ||
                lowerLink.contains("/download") ||
                lowerLink.contains("/file/") ||
                lowerLink.contains("mime=video")
            return normalizedType.isBlank() || isDirectCdnUrl
        }

    val isDownloadableByWorkManager: Boolean
        get() {
            if (!isDirectPlayableInMedia3) return false
            if (drm != null || nonDownloadableServer) return false
            val lowerLink = link.trim().lowercase(Locale.US)
            // DASH (.mpd) streaming works in Media3, but LUMTV's DownloadWorker only supports
            // non-DRM direct MP4/MKV/WebM (HTTP Range) and HLS (.m3u8) offline playlists.
            if (normalizedType in setOf("dash", "mpd") || lowerLink.contains(".mpd")) return false
            return true
        }
}

data class VegaAudioClassification(
    val priorityRank: Int,       // 0 = Hindi, 1 = English, 2 = Original/Source
    val label: String,           // "Hindi", "English", "Original Audio"
    val code: String,            // "hi", "en", "default"
    val isSeparateDubbedRelease: Boolean
)

data class VegaResolvedBundle(
    val providerId: String,
    val providerName: String,
    val mode: VegaUsageMode,
    val streams: List<VegaStream>,
    val playbackServers: List<PlaybackServer>,
    val downloadOptions: List<DownloadOption>,
    val subtitles: List<SubtitleCandidate>,
    val rejectedNotes: List<String> = emptyList()
)

enum class ProviderDiagnosticStageStatus(val shortLabel: String) {
    UNCHECKED("–"),
    PASSED("OK"),
    REPAIRED("Fixed"),
    WARN("Partial"),
    FAILED("Fail")
}

data class VegaProviderDiagnosticReport(
    val providerId: String,
    val displayName: String,
    val sourceType: ProviderRepositoryType = ProviderRepositoryType.VEGA,
    val bundleStage: ProviderDiagnosticStageStatus = ProviderDiagnosticStageStatus.UNCHECKED,
    val searchStage: ProviderDiagnosticStageStatus = ProviderDiagnosticStageStatus.UNCHECKED,
    val metaStage: ProviderDiagnosticStageStatus = ProviderDiagnosticStageStatus.UNCHECKED,
    val streamAndDownloadStage: ProviderDiagnosticStageStatus = ProviderDiagnosticStageStatus.UNCHECKED,
    val activeMirrorUrl: String = "",
    val repairedMirror: Boolean = false,
    val searchMatchCount: Int = 0,
    val metaLinkGroupCount: Int = 0,
    val resolvedStreamCount: Int = 0,
    val resolvedDownloadCount: Int = 0,
    val supportsHindi: Boolean = false,
    val supports480pPlus: Boolean = true,
    val totalLatencyMs: Long = 0L,
    val summaryNote: String = "",
    val recommendedForStreaming: Boolean = false,
    val recommendedForDownloading: Boolean = false,
    val recommendationRankScore: Int = 0,
    val checkedAtMs: Long = System.currentTimeMillis()
) {
    val isFullyHealthy: Boolean
        get() = searchStage in setOf(ProviderDiagnosticStageStatus.PASSED, ProviderDiagnosticStageStatus.REPAIRED) &&
            streamAndDownloadStage in setOf(ProviderDiagnosticStageStatus.PASSED, ProviderDiagnosticStageStatus.REPAIRED, ProviderDiagnosticStageStatus.WARN)
}

data class VegaProviderUiState(
    val manifest: VegaProviderManifestEntry,
    val switchState: VegaProviderSwitchState,
    val compatibility: VegaProviderCompatibility,
    val customBaseUrl: String = "",
    val diagnosticReport: VegaProviderDiagnosticReport? = null
) {
    val isCompatibleForSelection: Boolean
        get() = !manifest.disabled && compatibility.level != VegaCompatibilityLevel.DISABLED_UPSTREAM
}

enum class VegaExpandProviderStatus {
    LOADING,
    READY,
    EMPTY,
    ERROR
}

data class SmartVegaProviderRecommendation(
    val providerId: String,
    val displayName: String,
    val compositeScore: Int,
    val latencyMs: Long = 0L,
    val supportsHindi: Boolean = false,
    val supportsMultiRes: Boolean = true,
    val supportsDownloads: Boolean = true,
    val isVerifiedWorking: Boolean = false,
    val isEnabledNow: Boolean = false,
    val reasonBadge: String = "",
    val sourceType: ProviderRepositoryType = ProviderRepositoryType.VEGA,
    val repositoryName: String = ""
)

data class VegaExpandedProviderSection(
    val providerId: String,
    val providerName: String,
    val providerIconUrl: String = "",
    val status: VegaExpandProviderStatus = VegaExpandProviderStatus.LOADING,
    val items: List<MediaItem> = emptyList(),
    val errorMessage: String? = null,
    val supportsStreaming: Boolean = true,
    val supportsDownloading: Boolean = false
)

data class CloudVegaSettingsSnapshot(
    val vegaMasterEnabled: Boolean = false,
    val vegaExpandEnabled: Boolean = false,
    val enabledStreamingIds: List<String> = emptyList(),
    val enabledDownloadingIds: List<String> = emptyList(),
    val customBaseUrlsJson: String = "",
    val repositoriesJson: String = ""
)

