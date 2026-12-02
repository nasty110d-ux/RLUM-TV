package com.example.data.local

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Room-only Offline Library repository.
 * Performs ZERO network calls so Offline Library works seamlessly in airplane mode.
 * Validates local file integrity and ensures Delete removes both the file on disk and the Room row.
 */
class OfflineLibraryRepository(
    private val dao: OfflineDownloadDao
) {

    val allDownloads: Flow<List<OfflineDownloadEntity>> = dao.observeAll()
    val activeDownloads: Flow<List<OfflineDownloadEntity>> = dao.observeActive()
    val completedDownloads: Flow<List<OfflineDownloadEntity>> = dao.observeCompleted()
    val totalDownloadedBytes: Flow<Long> = dao.observeTotalDownloadedBytes()

    suspend fun getByKey(downloadKey: String): OfflineDownloadEntity? = dao.getByKey(downloadKey)

    suspend fun getForMedia(mediaKey: String): List<OfflineDownloadEntity> = dao.getByMediaKey(mediaKey)

    suspend fun isDuplicate(downloadKey: String): Boolean = dao.countActiveOrCompleted(downloadKey) > 0

    /**
     * Checks whether a completed download still exists on disk and is non-empty.
     * Marks missing or corrupted files as [OfflineDownloadEntity.STATUS_CORRUPTED] so the UI can warn/offer re-download.
     */
    suspend fun verifyFileIntegrity(downloadKey: String): Boolean = withContext(Dispatchers.IO) {
        val entity = dao.getByKey(downloadKey) ?: return@withContext false
        if (entity.status != OfflineDownloadEntity.STATUS_COMPLETED) return@withContext false

        val file = File(entity.localFilePath)
        val valid = file.exists() && file.isFile && file.length() > 0L
        if (!valid) {
            dao.updateStatus(
                downloadKey = downloadKey,
                status = OfflineDownloadEntity.STATUS_CORRUPTED,
                errorMessage = "Downloaded file is missing or corrupted on device storage."
            )
        }
        valid
    }

    /**
     * Deletes both the physical media file (plus any `.part` temp file) and the Room row.
     */
    suspend fun deleteOfflineItem(downloadKey: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val entity = dao.getByKey(downloadKey)
            if (entity != null && entity.localFilePath.isNotBlank()) {
                val targetFile = File(entity.localFilePath)
                if (targetFile.exists()) {
                    targetFile.delete()
                }
                val partFile = File("${entity.localFilePath}.part")
                if (partFile.exists()) {
                    partFile.delete()
                }
            }
            dao.deleteByKey(downloadKey)
        }
    }

    suspend fun recoverInterruptedDownloads(): List<String> = withContext(Dispatchers.IO) {
        val interrupted = dao.getInterruptedOrQueued().map { it.downloadKey }
        dao.markInterruptedDownloadsPaused()
        interrupted
    }
}
