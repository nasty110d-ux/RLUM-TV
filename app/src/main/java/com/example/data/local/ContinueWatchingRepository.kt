package com.example.data.local

import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.WatchHistoryItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Room-backed Continue Watching repository.
 * Saves resume position every 5s and onStop, plus per-content manual audio overrides.
 */
class ContinueWatchingRepository(
    private val dao: ContinueWatchingDao
) {

    val continueWatchingItems: Flow<List<ContinueWatchingEntity>> = dao.observeAll()

    val watchHistoryItems: Flow<List<WatchHistoryItem>> = dao.observeAll().map { rows ->
        rows.map { it.toWatchHistoryItem() }
    }

    suspend fun getResumeEntry(mediaKey: String): ContinueWatchingEntity? = dao.getByMediaKey(mediaKey)

    suspend fun saveProgress(
        media: MediaItem,
        positionMs: Long,
        durationMs: Long,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null,
        episodeTitle: String? = null,
        providerName: String? = null
    ) {
        if (media.mediaKey.isBlank()) return
        val safePosition = positionMs.coerceAtLeast(0L)
        val safeDuration = durationMs.coerceAtLeast(0L)

        val existing = dao.getByMediaKey(media.mediaKey)
        val merged = ContinueWatchingEntity(
            mediaKey = media.mediaKey,
            mediaId = media.id,
            title = media.title,
            mediaType = media.mediaType.wireValue,
            posterUrl = media.posterUrl,
            backdropUrl = media.backdropUrl,
            seasonNumber = seasonNumber ?: existing?.seasonNumber,
            episodeNumber = episodeNumber ?: existing?.episodeNumber,
            episodeTitle = episodeTitle ?: existing?.episodeTitle,
            positionMs = safePosition,
            durationMs = safeDuration,
            preferredAudioLang = existing?.preferredAudioLang,
            preferredQuality = existing?.preferredQuality,
            lastProviderName = providerName ?: existing?.lastProviderName,
            updatedAtEpochMs = System.currentTimeMillis()
        )
        dao.upsert(merged)
    }

    suspend fun saveAudioOverride(media: MediaItem, audioLanguageCode: String?) {
        val existing = dao.getByMediaKey(media.mediaKey)
        if (existing != null) {
            dao.updateAudioOverride(media.mediaKey, audioLanguageCode)
        } else {
            dao.upsert(
                ContinueWatchingEntity(
                    mediaKey = media.mediaKey,
                    mediaId = media.id,
                    title = media.title,
                    mediaType = media.mediaType.wireValue,
                    posterUrl = media.posterUrl,
                    backdropUrl = media.backdropUrl,
                    preferredAudioLang = audioLanguageCode,
                    updatedAtEpochMs = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun getAudioOverride(mediaKey: String): String? =
        dao.getByMediaKey(mediaKey)?.preferredAudioLang

    suspend fun remove(mediaKey: String) {
        dao.deleteByMediaKey(mediaKey)
    }

    suspend fun clearAll() {
        dao.clearAll()
    }
}

fun ContinueWatchingEntity.toWatchHistoryItem(): WatchHistoryItem = WatchHistoryItem(
    id = mediaKey,
    userId = "local",
    mediaId = mediaId,
    mediaType = mediaType,
    title = title,
    posterUrl = posterUrl,
    backdropUrl = backdropUrl,
    seasonNumber = seasonNumber ?: 0,
    episodeNumber = episodeNumber ?: 0,
    episodeTitle = episodeTitle.orEmpty(),
    positionMs = positionMs,
    durationMs = durationMs,
    completed = durationMs > 0L && positionMs >= (durationMs * 0.95).toLong(),
    serverName = lastProviderName.orEmpty()
)
