package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room entity storing Continue Watching resume positions (saved every 5s and onStop)
 * as well as per-content manual audio language overrides.
 */
@Entity(
    tableName = "continue_watching",
    indices = [
        Index(value = ["updatedAtEpochMs"])
    ]
)
data class ContinueWatchingEntity(
    @PrimaryKey
    val mediaKey: String,
    val mediaId: String,
    val title: String,
    val mediaType: String,
    val posterUrl: String,
    val backdropUrl: String,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeTitle: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val preferredAudioLang: String? = null,
    val preferredQuality: String? = null,
    val lastProviderName: String? = null,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}
