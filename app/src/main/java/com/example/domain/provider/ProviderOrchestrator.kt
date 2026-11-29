package com.example.domain.provider

import com.example.core.AppErrorException
import com.example.core.toAppError
import com.example.data.contentapi.ContentApiConfig
import com.example.model.DownloadOption
import com.example.model.MediaItem
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates Content API direct streaming/downloading (`content_api`) exclusively,
 * with session caching per title/episode/language.
 */
class ProviderOrchestrator(
    private val contentApiProvider: StreamProvider
) {

    private val sessionCache = ConcurrentHashMap<String, OrchestratedPlaybackResult>()

    fun getCachedPlayback(
        mediaKey: String,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredProviderId: String = ContentApiConfig.PROVIDER_ID,
        preferredAudioLang: String = "hi"
    ): OrchestratedPlaybackResult? {
        val langSuffix = preferredAudioLang.lowercase()
        sessionCache[buildCacheKey(mediaKey, seasonNumber, episodeNumber, "${ContentApiConfig.PROVIDER_ID}_$langSuffix")]?.let { return it }
        sessionCache[buildCacheKey(mediaKey, seasonNumber, episodeNumber, ContentApiConfig.PROVIDER_ID)]?.let { return it }
        val prefix = "${mediaKey}_s${seasonNumber}_e${episodeNumber}_"
        return sessionCache.entries.firstOrNull { it.key.startsWith(prefix) }?.value
    }

    fun clearSessionCache() {
        sessionCache.clear()
    }

    fun invalidateMediaCache(mediaKey: String? = null, subjectId: String? = null) {
        if (mediaKey.isNullOrBlank()) {
            sessionCache.clear()
        } else {
            val prefix = "${mediaKey}_"
            val keys = sessionCache.keys().toList().filter { it.startsWith(prefix) }
            keys.forEach { sessionCache.remove(it) }
        }
        (contentApiProvider as? com.example.data.contentapi.ContentApiProvider)?.invalidatePlayCache(subjectId)
    }

    suspend fun resolvePlayback(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredAudioLang: String = "hi",
        preferredProviderId: String = ContentApiConfig.PROVIDER_ID,
        allowAutoFailover: Boolean = false,
        forceRefresh: Boolean = false
    ): Result<OrchestratedPlaybackResult> = coroutineScope {
        val cacheKey = buildCacheKey(
            mediaKey = media.mediaKey,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            providerId = "${ContentApiConfig.PROVIDER_ID}_${preferredAudioLang.lowercase()}"
        )
        if (forceRefresh) {
            invalidateMediaCache(media.mediaKey, null)
        } else {
            sessionCache[cacheKey]?.let { return@coroutineScope Result.success(it) }
        }

        contentApiProvider.resolveStreams(
            media = media,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            preferredAudioLang = preferredAudioLang
        ).fold(
            onSuccess = { res ->
                val result = OrchestratedPlaybackResult(
                    activeProviderId = res.providerId,
                    activeProviderName = res.providerName,
                    servers = res.servers,
                    downloadOptions = res.downloadOptions,
                    subtitles = res.subtitles,
                    availableAudioOptions = res.availableAudioOptions,
                    availableQualityOptions = res.availableQualityOptions,
                    directFileSizeBytes = res.directFileSizeBytes,
                    matchedTitle = res.matchedTitle.ifBlank { media.title },
                    didAutoFailover = false
                )
                sessionCache[cacheKey] = result
                Result.success(result)
            },
            onFailure = { err ->
                Result.failure(AppErrorException(err.toAppError()))
            }
        )
    }

    suspend fun resolveDownloads(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredAudioLang: String = "hi"
    ): Result<List<DownloadOption>> {
        return contentApiProvider.resolveDownloads(
            media = media,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            preferredAudioLang = preferredAudioLang
        )
    }

    suspend fun switchProviderManually(
        targetProviderId: String,
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredAudioLang: String = "hi"
    ): Result<OrchestratedPlaybackResult> {
        return resolvePlayback(
            media = media,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            preferredAudioLang = preferredAudioLang,
            preferredProviderId = targetProviderId,
            allowAutoFailover = false,
            forceRefresh = true
        )
    }

    private fun buildCacheKey(
        mediaKey: String,
        seasonNumber: Int,
        episodeNumber: Int,
        providerId: String
    ): String = "${mediaKey}_s${seasonNumber}_e${episodeNumber}_${providerId.lowercase()}"
}
