package com.example.domain.provider

import com.example.core.AppError
import com.example.model.DownloadOption
import com.example.model.MediaItem
import com.example.model.PlaybackServer
import com.example.model.SubtitleCandidate

/**
 * Unified abstraction for streaming/download providers (Nxsha Primary).
 */
interface StreamProvider {
    val providerId: String
    val displayName: String
    val supportsDirectDownload: Boolean

    suspend fun resolveStreams(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredAudioLang: String = "hi"
    ): Result<ProviderStreamResult>

    suspend fun resolveDownloads(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredAudioLang: String = "hi"
    ): Result<List<DownloadOption>>
}

data class ProviderStreamResult(
    val providerId: String,
    val providerName: String,
    val servers: List<PlaybackServer>,
    val downloadOptions: List<DownloadOption> = emptyList(),
    val subtitles: List<SubtitleCandidate> = emptyList(),
    val availableAudioOptions: List<Pair<String, String>> = emptyList(),
    val availableQualityOptions: List<Pair<String, String>> = emptyList(),
    val matchedTitle: String = "",
    val subjectId: String = "",
    val directFileSizeBytes: Long = -1L,
    val sourceTier: String = ""
)

data class OrchestratedPlaybackResult(
    val activeProviderId: String,
    val activeProviderName: String,
    val servers: List<PlaybackServer>,
    val downloadOptions: List<DownloadOption>,
    val subtitles: List<SubtitleCandidate>,
    val availableAudioOptions: List<Pair<String, String>>,
    val availableQualityOptions: List<Pair<String, String>>,
    val directFileSizeBytes: Long = -1L,
    val matchedTitle: String = "",
    val didAutoFailover: Boolean = false,
    val failoverNotice: String? = null,
    val primaryError: AppError? = null
)
