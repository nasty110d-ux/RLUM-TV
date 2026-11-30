package com.example.vega

import com.example.model.DownloadOption
import com.example.model.PlaybackServer
import com.example.model.SubtitleCandidate

/**
 * Metadata entry parsed from Zenda-Cross `vega-providers/manifest.json`.
 */
data class VegaProviderManifestEntry(
    val displayName: String,
    val value: String,
    val version: String = "1.0",
    val icon: String = "",
    val type: String = "global",
    val disabled: Boolean = false,
    val hasSettings: Boolean = false
)

/**
 * Independent per-provider Streaming and Downloading switches.
 * A provider disabled for streaming is never used as a streaming fallback,
 * and a provider disabled for downloading is never used as a download fallback.
 */
data class VegaProviderSwitchState(
    val providerId: String,
    val streamingEnabled: Boolean = true,
    val downloadingEnabled: Boolean = true
)

enum class VegaUsageMode {
    STREAMING,
    DOWNLOADING
}

data class VegaCatalogCategory(
    val title: String,
    val filter: String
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
    val providerId: String = "",
    val releaseTitle: String = ""
) {
    val normalizedType: String
        get() = type.trim().lowercase()

    val isDirectPlayableInMedia3: Boolean
        get() {
            val lowerLink = link.trim().lowercase()
            if (!lowerLink.startsWith("http://") && !lowerLink.startsWith("https://")) return false
            if (normalizedType in setOf("embed", "iframe", "html", "webpage")) return false
            if (lowerLink.endsWith(".html") || lowerLink.endsWith(".htm")) return false
            return normalizedType in setOf("mp4", "m3u8", "hls", "mkv", "webm", "dash", "mpd") ||
                lowerLink.contains(".mp4") ||
                lowerLink.contains(".m3u8") ||
                lowerLink.contains(".mkv") ||
                lowerLink.contains(".webm") ||
                lowerLink.contains(".mpd")
        }

    val isDownloadableByWorkManager: Boolean
        get() {
            if (!isDirectPlayableInMedia3) return false
            val lowerLink = link.trim().lowercase()
            // DASH (.mpd) streaming works in Media3, but LUMTV's DownloadWorker only supports
            // direct MP4/MKV/WebM (HTTP Range) and HLS (.m3u8) offline playlists.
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
