package com.example.domain.provider

import com.example.core.AppError
import com.example.model.DownloadOption
import com.example.model.MediaItem
import com.example.model.PlaybackServer
import com.example.model.SubtitleCandidate

enum class ProviderHealthStatus(val label: String) {
    UNCHECKED("Not Checked"),
    HEALTHY("Online"),
    SLOW("Slow"),
    DEGRADED("Degraded"),
    UNAVAILABLE("Unavailable")
}

data class ProviderHealthCheck(
    val providerId: String,
    val displayName: String = "",
    val status: ProviderHealthStatus = ProviderHealthStatus.UNCHECKED,
    val latencyMs: Long = -1L,
    val httpCode: Int = -1,
    val message: String = "",
    val checkedAtMs: Long = System.currentTimeMillis(),
    val providerName: String = displayName
)

/**
 * Clean, typed contract for the exclusive Nxsha (`nxsha`) playback and download provider.
 */
interface StreamProvider {
    val providerId: String
    val displayName: String
    val supportsMovies: Boolean get() = true
    val supportsSeries: Boolean get() = true
    val supportsDirectDownload: Boolean

    suspend fun resolveStreams(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredAudioLang: String = "hi",
        preferredSubtitleLang: String = "",
        preferredQuality: String = "480p",
        preferredServer: String = "",
        oneServerOnly: Boolean = false,
        disableDownloadButton: Boolean = false,
        disableAppAd: Boolean = true
    ): Result<ProviderStreamResult>

    suspend fun resolveDownloads(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredAudioLang: String = "hi",
        preferredSubtitleLang: String = "",
        preferredServer: String = ""
    ): Result<List<DownloadOption>>

    suspend fun checkHealth(): ProviderHealthCheck = ProviderHealthCheck(
        providerId = providerId,
        displayName = displayName,
        status = ProviderHealthStatus.UNCHECKED,
        message = "Not checked yet"
    )

    fun invalidateCache(subjectId: String? = null) {}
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
    val sourceTier: String = "",
    val resolvedAtMs: Long = System.currentTimeMillis(),
    val expiresAtMs: Long = System.currentTimeMillis() + 8L * 60L * 1000L
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean = nowMs >= expiresAtMs
}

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
    val primaryError: AppError? = null,
    val providerDiagnostics: Map<String, String> = emptyMap(),
    val resolvedAtMs: Long = System.currentTimeMillis(),
    val expiresAtMs: Long = System.currentTimeMillis() + 8L * 60L * 1000L
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean = nowMs >= expiresAtMs
}
