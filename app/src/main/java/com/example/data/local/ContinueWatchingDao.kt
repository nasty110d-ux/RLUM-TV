package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ContinueWatchingDao {

    @Query("SELECT * FROM continue_watching ORDER BY updatedAtEpochMs DESC LIMIT :limit")
    fun observeAll(limit: Int = 30): Flow<List<ContinueWatchingEntity>>

    @Query("SELECT * FROM continue_watching WHERE mediaKey = :mediaKey LIMIT 1")
    suspend fun getByMediaKey(mediaKey: String): ContinueWatchingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ContinueWatchingEntity)

    @Query(
        "UPDATE continue_watching SET " +
            "positionMs = :positionMs, " +
            "durationMs = :durationMs, " +
            "seasonNumber = :seasonNumber, " +
            "episodeNumber = :episodeNumber, " +
            "episodeTitle = :episodeTitle, " +
            "lastProviderName = :lastProviderName, " +
            "updatedAtEpochMs = :updatedAtEpochMs " +
            "WHERE mediaKey = :mediaKey"
    )
    suspend fun updatePosition(
        mediaKey: String,
        positionMs: Long,
        durationMs: Long,
        seasonNumber: Int?,
        episodeNumber: Int?,
        episodeTitle: String?,
        lastProviderName: String?,
        updatedAtEpochMs: Long = System.currentTimeMillis()
    )

    @Query(
        "UPDATE continue_watching SET " +
            "preferredAudioLang = :audioLang, " +
            "updatedAtEpochMs = :updatedAtEpochMs " +
            "WHERE mediaKey = :mediaKey"
    )
    suspend fun updateAudioOverride(
        mediaKey: String,
        audioLang: String?,
        updatedAtEpochMs: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM continue_watching WHERE mediaKey = :mediaKey")
    suspend fun deleteByMediaKey(mediaKey: String)

    @Query("DELETE FROM continue_watching")
    suspend fun clearAll()
}
