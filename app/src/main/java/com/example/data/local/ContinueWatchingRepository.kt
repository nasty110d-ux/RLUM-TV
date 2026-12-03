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
    companion object {
        private val EPISODE_KEY_REGEX = Regex("""^.+\_s\d+\_e\d+$""")

        fun buildEpisodeKey(mediaKey: String, seasonNumber: Int, episodeNumber: Int): String =
            "${mediaKey}_s${seasonNumber}_e${episodeNumber}"

        fun isEpisodeSpecificKey(mediaKey: String): Boolean =
            EPISODE_KEY_REGEX.matches(mediaKey)
    }

    val continueWatchingItems: Flow<List<ContinueWatchingEntity>> = dao.observeAll().map { rows ->
        rows.filterNot { isEpisodeSpecificKey(it.mediaKey) }
    }

    val watchHistoryItems: Flow<List<WatchHistoryItem>> = dao.observeAll().map { rows ->
        rows.filterNot { isEpisodeSpecificKey(it.mediaKey) }.map { it.toWatchHistoryItem() }
    }

    val episodeProgressMap: Flow<Map<String, WatchHistoryItem>> = dao.observeAll().map { rows ->
        rows.associate { it.mediaKey to it.toWatchHistoryItem() }
    }

    suspend fun getResumeEntry(mediaKey: String): ContinueWatchingEntity? = dao.getByMediaKey(mediaKey)

    suspend fun getEpisodeResumeEntry(
        mediaKey: String,
        seasonNumber: Int,
        episodeNumber: Int
    ): ContinueWatchingEntity? {
        if (seasonNumber > 0 && episodeNumber > 0) {
            val epSpecific = dao.getByMediaKey(buildEpisodeKey(mediaKey, seasonNumber, episodeNumber))
            if (epSpecific != null) return epSpecific
        }
        val parent = dao.getByMediaKey(mediaKey) ?: return null
        if (seasonNumber > 0 && episodeNumber > 0) {
            return if (parent.seasonNumber == seasonNumber && parent.episodeNumber == episodeNumber) {
                parent
            } else {
                null
            }
        }
        return parent
    }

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
        val now = System.currentTimeMillis()

        val existing = dao.getByMediaKey(media.mediaKey)
        val isSameEpisodeAsExisting = (seasonNumber == null && episodeNumber == null) ||
            (existing?.seasonNumber == seasonNumber && existing?.episodeNumber == episodeNumber)
        val existingAlreadyCompleted = existing != null &&
            isSameEpisodeAsExisting &&
            existing.durationMs > 0L &&
            existing.positionMs >= (existing.durationMs * 0.95).toLong()

        // Completed-item protection: never overwrite a completed movie/episode with a 0ms startup tick
        val effectiveParentPosition = if (existingAlreadyCompleted && safePosition < 5_000L) {
            existing!!.positionMs
        } else {
            safePosition
        }
        val effectiveParentDuration = if (safeDuration > 0L) safeDuration else (existing?.durationMs ?: 0L)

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
            positionMs = effectiveParentPosition,
            durationMs = effectiveParentDuration,
            preferredAudioLang = existing?.preferredAudioLang,
            preferredQuality = existing?.preferredQuality,
            lastProviderName = providerName ?: existing?.lastProviderName,
            updatedAtEpochMs = now
        )
        dao.upsert(merged)

        // Also persist an episode-specific resume entry so switching episodes never loses earlier episode progress
        if (seasonNumber != null && seasonNumber > 0 && episodeNumber != null && episodeNumber > 0) {
            val epKey = buildEpisodeKey(media.mediaKey, seasonNumber, episodeNumber)
            val existingEp = dao.getByMediaKey(epKey)
            val epAlreadyCompleted = existingEp != null &&
                existingEp.durationMs > 0L &&
                existingEp.positionMs >= (existingEp.durationMs * 0.95).toLong()
            val effectiveEpPosition = if (epAlreadyCompleted && safePosition < 5_000L) {
                existingEp!!.positionMs
            } else {
                safePosition
            }
            val effectiveEpDuration = if (safeDuration > 0L) safeDuration else (existingEp?.durationMs ?: effectiveParentDuration)
            dao.upsert(
                ContinueWatchingEntity(
                    mediaKey = epKey,
                    mediaId = media.id,
                    title = media.title,
                    mediaType = media.mediaType.wireValue,
                    posterUrl = media.posterUrl,
                    backdropUrl = media.backdropUrl,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    episodeTitle = episodeTitle ?: existingEp?.episodeTitle,
                    positionMs = effectiveEpPosition,
                    durationMs = effectiveEpDuration,
                    preferredAudioLang = existingEp?.preferredAudioLang ?: existing?.preferredAudioLang,
                    preferredQuality = existingEp?.preferredQuality ?: existing?.preferredQuality,
                    lastProviderName = providerName ?: existingEp?.lastProviderName ?: existing?.lastProviderName,
                    updatedAtEpochMs = now
                )
            )
        }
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
