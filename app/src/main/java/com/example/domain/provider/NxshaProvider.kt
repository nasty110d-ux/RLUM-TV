package com.example.domain.provider

import com.example.core.AppError
import com.example.core.AppErrorException
import com.example.data.playback.ApiHubManager
import com.example.data.playback.PlaybackProvider
import com.example.model.DownloadOption
import com.example.model.MediaItem
import com.example.model.ProviderHubState

/**
 * Primary [StreamProvider] powered by the documented Nxsha embed interface
 * (`https://nxsha.space` and `https://nxsha.screenscape.me/embed`).
 *
 * Strict Policy Compliance:
 * - Embed-only playback via documented Nxsha WebView interface.
 * - NEVER extracts/scrapes direct media URLs from Nxsha embed pages.
 * - [supportsDirectDownload] is always `false` — returns exact "Download not available for this content."
 */
class NxshaProvider(
    private val playbackProvider: PlaybackProvider = PlaybackProvider(),
    private val syncedHubsProvider: () -> List<ProviderHubState> = { ApiHubManager.defaultInitialHubs() }
) : StreamProvider {

    override val providerId: String = PROVIDER_ID
    override val displayName: String = "Nxsha"
    override val supportsDirectDownload: Boolean = false

    override suspend fun resolveStreams(
        media: MediaItem,
        seasonNumber: Int,
        episodeNumber: Int,
        preferredAudioLang: String
    ): Result<ProviderStreamResult> {
        val servers = playbackProvider.resolveServers(
            media = media,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            preferredLang = preferredAudioLang,
            preferredSub = "en",
            preferredQuality = PlaybackProvider.DEFAULT_QUALITY_CODE,
            serverPriority = PlaybackProvider.PRIORITY_AUTO_HINDI_FIRST,
            syncedHubs = syncedHubsProvider(),
            screenScapeHealthy = true
        )
        if (servers.isEmpty()) {
            return Result.failure(
                AppErrorException(AppError.ContentNotFound(media.resolvedExternalId.ifBlank { media.id }))
            )
        }
        val audioOpts = playbackProvider.resolveTruthfulAudioOptionsForMedia(media)
        return Result.success(
            ProviderStreamResult(
                providerId = PROVIDER_ID,
                providerName = displayName,
                servers = servers,
                downloadOptions = emptyList(),
                subtitles = emptyList(),
                availableAudioOptions = audioOpts,
                availableQualityOptions = listOf("auto" to "Auto (Adaptive Embed)"),
                matchedTitle = media.title,
                subjectId = media.resolvedExternalId,
                sourceTier = "Nxsha Documented Embed"
            )
        )
    }

    override suspend fun resolveDownloads(
        media: MediaItem,
        seasonNumber: Int,
        episodeNumber: Int,
        preferredAudioLang: String
    ): Result<List<DownloadOption>> {
        return Result.failure(
            AppErrorException(AppError.Empty(DOWNLOAD_UNAVAILABLE_MESSAGE))
        )
    }

    companion object {
        const val PROVIDER_ID = "nxsha"
        const val DOWNLOAD_UNAVAILABLE_MESSAGE = "Download not available for this content."
    }
}
