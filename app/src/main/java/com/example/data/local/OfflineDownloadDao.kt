package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface OfflineDownloadDao {

    @Query("SELECT * FROM offline_downloads ORDER BY updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<OfflineDownloadEntity>>

    @Query(
        "SELECT * FROM offline_downloads " +
            "WHERE status IN ('QUEUED', 'DOWNLOADING', 'PAUSED', 'FAILED') " +
            "ORDER BY updatedAtEpochMs DESC"
    )
    fun observeActive(): Flow<List<OfflineDownloadEntity>>

    @Query(
        "SELECT * FROM offline_downloads " +
            "WHERE status IN ('COMPLETED', 'CORRUPTED') " +
            "ORDER BY updatedAtEpochMs DESC"
    )
    fun observeCompleted(): Flow<List<OfflineDownloadEntity>>

    @Query("SELECT * FROM offline_downloads WHERE downloadKey = :downloadKey LIMIT 1")
    suspend fun getByKey(downloadKey: String): OfflineDownloadEntity?

    @Query("SELECT * FROM offline_downloads WHERE mediaKey = :mediaKey ORDER BY seasonNumber ASC, episodeNumber ASC")
    suspend fun getByMediaKey(mediaKey: String): List<OfflineDownloadEntity>

    @Query(
        "SELECT COUNT(*) FROM offline_downloads " +
            "WHERE downloadKey = :downloadKey AND status IN ('QUEUED', 'DOWNLOADING', 'PAUSED', 'COMPLETED')"
    )
    suspend fun countActiveOrCompleted(downloadKey: String): Int

    @Query("SELECT COUNT(*) FROM offline_downloads WHERE status = 'DOWNLOADING'")
    suspend fun countCurrentlyDownloading(): Int

    @Query("SELECT * FROM offline_downloads WHERE status = 'QUEUED' ORDER BY createdAtEpochMs ASC LIMIT :limit")
    suspend fun getOldestQueued(limit: Int): List<OfflineDownloadEntity>

    @Query("SELECT COALESCE(SUM(bytesDownloaded), 0) FROM offline_downloads WHERE status IN ('COMPLETED', 'DOWNLOADING', 'PAUSED')")
    fun observeTotalDownloadedBytes(): Flow<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: OfflineDownloadEntity)

    @Query(
        "UPDATE offline_downloads SET " +
            "status = :status, " +
            "bytesDownloaded = :bytesDownloaded, " +
            "totalBytes = :totalBytes, " +
            "speedBytesPerSec = :speedBytesPerSec, " +
            "etaSeconds = :etaSeconds, " +
            "errorMessage = :errorMessage, " +
            "updatedAtEpochMs = :updatedAtEpochMs " +
            "WHERE downloadKey = :downloadKey"
    )
    suspend fun updateProgress(
        downloadKey: String,
        status: String,
        bytesDownloaded: Long,
        totalBytes: Long,
        speedBytesPerSec: Long,
        etaSeconds: Long,
        errorMessage: String?,
        updatedAtEpochMs: Long = System.currentTimeMillis()
    )

    @Query(
        "UPDATE offline_downloads SET " +
            "status = :status, " +
            "errorMessage = :errorMessage, " +
            "speedBytesPerSec = 0, " +
            "etaSeconds = 0, " +
            "updatedAtEpochMs = :updatedAtEpochMs " +
            "WHERE downloadKey = :downloadKey"
    )
    suspend fun updateStatus(
        downloadKey: String,
        status: String,
        errorMessage: String? = null,
        updatedAtEpochMs: Long = System.currentTimeMillis()
    )

    @Query(
        "UPDATE offline_downloads SET " +
            "status = 'PAUSED', " +
            "speedBytesPerSec = 0, " +
            "etaSeconds = 0, " +
            "updatedAtEpochMs = :updatedAtEpochMs " +
            "WHERE status = 'DOWNLOADING'"
    )
    suspend fun markInterruptedDownloadsPaused(updatedAtEpochMs: Long = System.currentTimeMillis())

    @Query("SELECT * FROM offline_downloads WHERE status IN ('DOWNLOADING', 'QUEUED') ORDER BY createdAtEpochMs ASC")
    suspend fun getInterruptedOrQueued(): List<OfflineDownloadEntity>

    @Query(
        "UPDATE offline_downloads SET " +
            "providerId = :providerId, " +
            "providerName = :providerName, " +
            "sourceUrl = :sourceUrl, " +
            "headersJson = :headersJson, " +
            "mimeType = :mimeType, " +
            "fallbackCandidatesJson = :fallbackCandidatesJson, " +
            "retryAfterEpochMs = 0, " +
            "errorMessage = NULL, " +
            "updatedAtEpochMs = :updatedAtEpochMs " +
            "WHERE downloadKey = :downloadKey"
    )
    suspend fun updateActiveSource(
        downloadKey: String,
        providerId: String,
        providerName: String,
        sourceUrl: String,
        headersJson: String,
        mimeType: String,
        fallbackCandidatesJson: String,
        updatedAtEpochMs: Long = System.currentTimeMillis()
    )

    @Query(
        "UPDATE offline_downloads SET " +
            "status = :status, " +
            "errorMessage = :errorMessage, " +
            "retryAfterEpochMs = :retryAfterEpochMs, " +
            "failureCount = :failureCount, " +
            "speedBytesPerSec = 0, " +
            "etaSeconds = 0, " +
            "updatedAtEpochMs = :updatedAtEpochMs " +
            "WHERE downloadKey = :downloadKey"
    )
    suspend fun updateFailureState(
        downloadKey: String,
        status: String,
        errorMessage: String?,
        retryAfterEpochMs: Long,
        failureCount: Int,
        updatedAtEpochMs: Long = System.currentTimeMillis()
    )

    @Query("SELECT * FROM offline_downloads ORDER BY updatedAtEpochMs DESC")
    suspend fun getAllOnce(): List<OfflineDownloadEntity>

    @Query("DELETE FROM offline_downloads WHERE downloadKey = :downloadKey")
    suspend fun deleteByKey(downloadKey: String)

    @Query("DELETE FROM offline_downloads")
    suspend fun deleteAll()
}
