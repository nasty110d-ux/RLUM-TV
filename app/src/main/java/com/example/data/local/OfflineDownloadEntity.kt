package com.example.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room entity storing offline downloads (Movies & TV Episodes) for the Download Manager
 * and zero-network Offline Library.
 *
 * [downloadKey] is deterministic (`movie_<id>` or `tv_<id>_s<season>_e<episode>`) to enforce
 * strict duplicate prevention at the database level.
 */
@Entity(
    tableName = "offline_downloads",
    indices = [
        Index(value = ["status"]),
        Index(value = ["mediaKey"])
    ]
)
data class OfflineDownloadEntity(
    @PrimaryKey
    val downloadKey: String,
    val mediaId: String,
    val mediaKey: String,
    val title: String,
    val mediaType: String,
    val posterUrl: String,
    val backdropUrl: String,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeTitle: String? = null,
    val qualityLabel: String = "480p",
    val providerName: String = "Provider",
    @ColumnInfo(defaultValue = "vega")
    val providerId: String = "vega",
    @ColumnInfo(defaultValue = "")
    val audioLabel: String = "",
    val sourceUrl: String,
    val headersJson: String = "{}",
    @ColumnInfo(defaultValue = "[]")
    val fallbackCandidatesJson: String = "[]",
    @ColumnInfo(defaultValue = "0")
    val retryAfterEpochMs: Long = 0L,
    @ColumnInfo(defaultValue = "0")
    val failureCount: Int = 0,
    val localFilePath: String,
    val mimeType: String = "video/mp4",
    val status: String = STATUS_QUEUED,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long = 0L,
    val errorMessage: String? = null,
    val workRequestId: String? = null,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f

    val progressPercent: Int
        get() = (progressFraction * 100f).toInt().coerceIn(0, 100)

    val isCompleted: Boolean
        get() = status == STATUS_COMPLETED

    val isActiveQueue: Boolean
        get() = status == STATUS_QUEUED || status == STATUS_DOWNLOADING || status == STATUS_PAUSED

    companion object {
        const val STATUS_QUEUED = "QUEUED"
        const val STATUS_DOWNLOADING = "DOWNLOADING"
        const val STATUS_PAUSED = "PAUSED"
        const val STATUS_COMPLETED = "COMPLETED"
        const val STATUS_FAILED = "FAILED"
        const val STATUS_CANCELLED = "CANCELLED"
        const val STATUS_CORRUPTED = "CORRUPTED"

        fun buildDownloadKey(
            mediaId: String,
            mediaType: String,
            seasonNumber: Int? = null,
            episodeNumber: Int? = null
        ): String {
            val cleanId = mediaId.trim()
            return if (mediaType.equals("series", ignoreCase = true) || (seasonNumber != null && episodeNumber != null)) {
                "tv_${cleanId}_s${seasonNumber ?: 1}_e${episodeNumber ?: 1}"
            } else {
                "movie_$cleanId"
            }
        }
    }
}
