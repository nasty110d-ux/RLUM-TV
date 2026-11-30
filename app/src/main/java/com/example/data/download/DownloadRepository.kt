package com.example.data.download

import android.content.Context
import android.os.Environment
import android.os.StatFs
import androidx.work.WorkManager
import com.example.data.local.AppDatabase
import com.example.data.local.OfflineDownloadDao
import com.example.data.local.OfflineDownloadEntity
import com.example.data.playback.CapturedStream
import com.example.data.playback.EmbedStreamExtractor
import com.example.data.playback.ExtractedStreamCache
import com.example.data.playback.NxshaAudioPolicy
import com.example.data.playback.NxshaProvider
import com.example.data.playback.PlaybackManager
import com.example.model.AudioLanguageResolver
import com.example.model.DownloadOption
import com.example.model.DownloadRecord
import com.example.model.DownloadState
import com.example.model.DownloadStorageTarget
import com.example.model.MediaItem
import com.example.model.PlaybackServer
import com.example.service.DownloadActionReceiver
import com.example.service.DownloadNotificationHelper
import com.example.service.DownloadWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

class DownloadRepository(
    private val context: Context,
    @Suppress("UNUSED_PARAMETER")
    private val playbackManager: PlaybackManager = PlaybackManager(),
    private val storageTargetProvider: () -> DownloadStorageTarget = { DownloadStorageTarget.APP_PRIVATE },
    @Suppress("UNUSED_PARAMETER")
    private val dataSaverProvider: () -> Boolean = { false },
    daoOverride: OfflineDownloadDao? = null
) {
    private val appContext = context.applicationContext
    private val dao: OfflineDownloadDao = daoOverride ?: AppDatabase.getInstance(appContext).offlineDownloadDao()
    private val workManager: WorkManager by lazy { WorkManager.getInstance(appContext) }
    private val embedExtractor: EmbedStreamExtractor by lazy { EmbedStreamExtractor(appContext) }

    val downloads: Flow<List<DownloadRecord>> = dao.observeAll().map { entities ->
        entities.map { entity -> entity.toDownloadRecord(storageTargetProvider()) }
    }

    fun getDownloadsBaseDirectory(): File {
        val target = storageTargetProvider()
        val dir = if (target == DownloadStorageTarget.PUBLIC_DOWNLOADS) {
            appContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
                ?: File(appContext.filesDir, "offline_downloads")
        } else {
            File(appContext.filesDir, "offline_downloads")
        }
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    suspend fun startOrSaveDownload(
        media: MediaItem,
        option: DownloadOption,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        episodeTitle: String = "",
        candidateServers: List<PlaybackServer> = emptyList(),
        preferredAudioLang: String = "hi"
    ): DownloadRecord = withContext(Dispatchers.IO) {
        val strictAudioLabel = NxshaAudioPolicy.labelForCode(
            option.audioLabel.ifBlank { preferredAudioLang }
        )
        val resCode = option.resolutionCode.ifBlank { "480p" }
        val recordId = buildDownloadRecordId(
            mediaKey = media.mediaKey,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            resolution = resCode,
            audioLabel = strictAudioLabel
        )

        // 1. Check duplicate active/completed download in Room
        val existing = dao.getByKey(recordId)
        if (existing != null && (existing.status == OfflineDownloadEntity.STATUS_COMPLETED ||
                existing.status == OfflineDownloadEntity.STATUS_DOWNLOADING ||
                existing.status == OfflineDownloadEntity.STATUS_QUEUED ||
                existing.status == OfflineDownloadEntity.STATUS_PAUSED)
        ) {
            if (existing.status == OfflineDownloadEntity.STATUS_COMPLETED) {
                val file = File(existing.localFilePath)
                if (file.exists() && file.length() > 0L) {
                    return@withContext existing.toDownloadRecord(storageTargetProvider())
                }
            } else {
                return@withContext existing.toDownloadRecord(storageTargetProvider())
            }
        }

        // 2. Determine whether we have a direct stream or a captured stream from Nxsha
        val cachedCapture: CapturedStream? = ExtractedStreamCache.getFresh(
            ExtractedStreamCache.buildKey(media.mediaKey, seasonNumber, episodeNumber)
        ) ?: ExtractedStreamCache.getForMediaKey(media.mediaKey)

        var resolvedSourceUrl = option.downloadUrl.trim()
        var resolvedHeaders: Map<String, String> = emptyMap()
        var isDirectStream = option.isAuthorizedDirect && option.isDirectFile

        if (!isDirectStream && cachedCapture != null && cachedCapture.mediaUrl.isNotBlank()) {
            resolvedSourceUrl = cachedCapture.mediaUrl
            resolvedHeaders = cachedCapture.headers
            isDirectStream = true
        }

        if (!isDirectStream && candidateServers.isNotEmpty()) {
            val extracted = runCatching {
                embedExtractor.extractFromMirrors(
                    servers = candidateServers,
                    preferredAudioLang = preferredAudioLang,
                    perMirrorTimeoutMs = 7_500L
                )
            }.getOrNull()
            if (extracted != null && extracted.mediaUrl.isNotBlank()) {
                ExtractedStreamCache.put(
                    ExtractedStreamCache.buildKey(media.mediaKey, seasonNumber, episodeNumber),
                    extracted
                )
                resolvedSourceUrl = extracted.mediaUrl
                resolvedHeaders = extracted.headers
                isDirectStream = true
            }
        }

        if (!isDirectStream || resolvedSourceUrl.isBlank()) {
            return@withContext DownloadRecord(
                id = recordId,
                mediaKey = media.mediaKey,
                mediaId = media.id,
                mediaType = media.mediaType.wireValue,
                title = media.title,
                posterUrl = media.posterUrl,
                backdropUrl = media.backdropUrl,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                episodeTitle = episodeTitle,
                resolution = resCode.uppercase(Locale.US),
                audioLabel = strictAudioLabel,
                providerName = option.providerRepoName.ifBlank { "Nxsha" },
                downloadUrl = option.downloadUrl,
                fallbackUrl = option.fallbackUrl,
                isDirectFile = false,
                state = DownloadState.EXTERNAL_LINK,
                errorMessage = DOWNLOAD_UNAVAILABLE_MESSAGE,
                statusLabel = DOWNLOAD_UNAVAILABLE_MESSAGE
            )
        }

        // 3. Check available storage space
        val baseDir = getDownloadsBaseDirectory()
        val availBytes = runCatching { StatFs(baseDir.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)
        if (!isStorageSufficient(availBytes, 50L * 1024L * 1024L)) {
            return@withContext DownloadRecord(
                id = recordId,
                mediaKey = media.mediaKey,
                mediaId = media.id,
                mediaType = media.mediaType.wireValue,
                title = media.title,
                posterUrl = media.posterUrl,
                backdropUrl = media.backdropUrl,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                episodeTitle = episodeTitle,
                resolution = resCode.uppercase(Locale.US),
                audioLabel = strictAudioLabel,
                providerName = option.providerRepoName.ifBlank { "Nxsha" },
                downloadUrl = resolvedSourceUrl,
                isDirectFile = true,
                state = DownloadState.FAILED,
                errorMessage = "Insufficient storage space on device.",
                statusLabel = "Failed"
            )
        }

        val isHls = resolvedSourceUrl.contains(".m3u8", ignoreCase = true) ||
            option.mimeType.contains("mpegurl", ignoreCase = true)
        val localFile = if (isHls) {
            val hlsFolder = File(baseDir, "hls_$recordId").apply { mkdirs() }
            File(hlsFolder, "index.m3u8")
        } else {
            File(baseDir, sanitizeFileName(media.title, seasonNumber, episodeNumber, resCode, strictAudioLabel))
        }

        val mime = if (isHls) "application/vnd.apple.mpegurl" else "video/mp4"
        val providerId = option.providerRepoId.ifBlank { NxshaProvider.PROVIDER_ID }
        val providerName = option.providerRepoName.ifBlank { "Nxsha" }

        val entity = OfflineDownloadEntity(
            downloadKey = recordId,
            mediaId = media.id,
            mediaKey = media.mediaKey,
            title = media.title,
            mediaType = media.mediaType.wireValue,
            posterUrl = media.posterUrl,
            backdropUrl = media.backdropUrl,
            seasonNumber = seasonNumber.takeIf { it > 0 },
            episodeNumber = episodeNumber.takeIf { it > 0 },
            episodeTitle = episodeTitle.takeIf { it.isNotBlank() },
            qualityLabel = resCode.uppercase(Locale.US),
            providerName = providerName,
            providerId = providerId,
            sourceUrl = resolvedSourceUrl,
            headersJson = DownloadWorker.encodeHeaders(resolvedHeaders),
            localFilePath = localFile.absolutePath,
            mimeType = mime,
            status = OfflineDownloadEntity.STATUS_QUEUED,
            bytesDownloaded = 0L,
            totalBytes = 0L
        )
        dao.upsert(entity)
        runCatching { DownloadWorker.enqueueOrQueue(appContext, recordId) }
        entity.toDownloadRecord(storageTargetProvider())
    }

    suspend fun pauseDownload(recordId: String) = withContext(Dispatchers.IO) {
        runCatching { workManager.cancelUniqueWork(DownloadWorker.uniqueWorkName(recordId)) }
        dao.updateStatus(recordId, OfflineDownloadEntity.STATUS_PAUSED)
        dao.getByKey(recordId)?.let { DownloadNotificationHelper.notifyStatus(appContext, it) }
        runCatching { DownloadWorker.pumpQueue(appContext) }
    }

    suspend fun resumeDownload(recordId: String) = withContext(Dispatchers.IO) {
        dao.updateStatus(recordId, OfflineDownloadEntity.STATUS_QUEUED, null)
        runCatching { DownloadWorker.enqueueOrQueue(appContext, recordId) }
    }

    suspend fun retryDownload(recordId: String) = withContext(Dispatchers.IO) {
        dao.updateStatus(recordId, OfflineDownloadEntity.STATUS_QUEUED, null)
        runCatching { DownloadWorker.enqueueOrQueue(appContext, recordId) }
    }

    suspend fun cancelDownload(recordId: String, @Suppress("UNUSED_PARAMETER") downloadManagerId: Long = -1L) =
        removeDownload(recordId, downloadManagerId)

    suspend fun removeDownload(recordId: String, @Suppress("UNUSED_PARAMETER") downloadManagerId: Long = -1L) =
        withContext(Dispatchers.IO) {
            runCatching { workManager.cancelUniqueWork(DownloadWorker.uniqueWorkName(recordId)) }
            val entity = dao.getByKey(recordId)
            if (entity != null && entity.localFilePath.isNotBlank()) {
                DownloadActionReceiver.deleteLocalDownloadArtifacts(entity.localFilePath)
            }
            dao.deleteByKey(recordId)
            DownloadNotificationHelper.cancelNotification(appContext, recordId)
            runCatching { DownloadWorker.pumpQueue(appContext) }
        }

    suspend fun clearAllDownloads() = withContext(Dispatchers.IO) {
        val all = dao.getAllOnce()
        all.forEach { entity ->
            runCatching { workManager.cancelUniqueWork(DownloadWorker.uniqueWorkName(entity.downloadKey)) }
            if (entity.localFilePath.isNotBlank()) {
                DownloadActionReceiver.deleteLocalDownloadArtifacts(entity.localFilePath)
            }
            DownloadNotificationHelper.cancelNotification(appContext, entity.downloadKey)
        }
        dao.deleteAll()
    }

    suspend fun refreshDownloadStatuses() = withContext(Dispatchers.IO) {
        val all = dao.getAllOnce()
        all.forEach { entity ->
            if (entity.status == OfflineDownloadEntity.STATUS_COMPLETED) {
                val f = File(entity.localFilePath)
                if (!f.exists() || f.length() <= 0L) {
                    dao.updateStatus(
                        downloadKey = entity.downloadKey,
                        status = OfflineDownloadEntity.STATUS_CORRUPTED,
                        errorMessage = "Downloaded file is missing or corrupted."
                    )
                }
            }
        }
    }

    suspend fun computeTotalDownloadsBytes(): Long = withContext(Dispatchers.IO) {
        val dir = getDownloadsBaseDirectory()
        val diskBytes = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val dbBytes = dao.getAllOnce().sumOf { it.bytesDownloaded.coerceAtLeast(0L) }
        maxOf(diskBytes, dbBytes)
    }

    suspend fun computeAvailableStorageBytes(): Long = withContext(Dispatchers.IO) {
        runCatching {
            val dir = getDownloadsBaseDirectory()
            if (!dir.exists()) dir.mkdirs()
            StatFs(dir.absolutePath).availableBytes.coerceAtLeast(0L)
        }.getOrDefault(0L)
    }

    companion object {
        const val DOWNLOAD_UNAVAILABLE_MESSAGE = "Download not available for this content."
        private const val MIN_HEADROOM_BYTES = 100L * 1024L * 1024L

        fun sanitizeFileName(
            title: String,
            seasonNumber: Int,
            episodeNumber: Int,
            resolution: String,
            audioLabel: String
        ): String {
            val cleanTitle = title.trim()
                .replace(Regex("[^A-Za-z0-9\\-]+"), "_")
                .trim('_')
                .ifBlank { "Video" }
            val cleanAudio = audioLabel.trim()
                .replace(Regex("[^A-Za-z0-9]+"), "_")
                .trim('_')
                .ifBlank { "Hindi" }
            val cleanRes = resolution.trim()
                .replace(Regex("[^A-Za-z0-9]+"), "")
                .ifBlank { "480p" }
            return if (seasonNumber > 0 && episodeNumber > 0) {
                val epTag = String.format(Locale.US, "S%02dE%02d", seasonNumber, episodeNumber)
                "${cleanTitle}_${epTag}_${cleanAudio}_${cleanRes}.mp4"
            } else {
                "${cleanTitle}_${cleanAudio}_${cleanRes}.mp4"
            }
        }

        fun buildDownloadRecordId(
            mediaKey: String,
            seasonNumber: Int,
            episodeNumber: Int,
            resolution: String,
            audioLabel: String
        ): String {
            val cleanKey = mediaKey.trim().lowercase(Locale.US)
            val cleanRes = resolution.trim().lowercase(Locale.US).ifBlank { "480p" }
            val cleanAudio = audioLabel.trim().lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "hindi" }
            return if (seasonNumber > 0 || episodeNumber > 0) {
                "${cleanKey}_s${seasonNumber}_e${episodeNumber}_${cleanAudio}_$cleanRes"
            } else {
                "${cleanKey}_${cleanAudio}_$cleanRes"
            }
        }

        fun parseAudioLabelFromKey(downloadKey: String): String {
            val lowered = downloadKey.lowercase(Locale.US)
            return when {
                "_english_" in lowered || "_eng_" in lowered || "_en_" in lowered -> "English"
                "_original_" in lowered || "_default_" in lowered -> "Original Audio"
                "_japanese_" in lowered || "_ja_" in lowered -> "Japanese"
                "_korean_" in lowered || "_ko_" in lowered -> "Korean"
                "_tamil_" in lowered || "_ta_" in lowered -> "Tamil"
                "_telugu_" in lowered || "_te_" in lowered -> "Telugu"
                else -> "Hindi"
            }
        }

        fun findDuplicateDownload(records: List<DownloadRecord>, recordId: String): DownloadRecord? {
            return records.firstOrNull {
                it.id == recordId && it.state in setOf(
                    DownloadState.QUEUED,
                    DownloadState.DOWNLOADING,
                    DownloadState.PAUSED,
                    DownloadState.COMPLETED
                )
            }
        }

        fun isStorageSufficient(availableBytes: Long, requiredBytes: Long): Boolean {
            return availableBytes >= (requiredBytes + MIN_HEADROOM_BYTES)
        }

        fun validateCompletedFileSize(actualBytes: Long, expectedBytes: Long): Boolean {
            if (actualBytes < 1024L) return false
            if (expectedBytes > 0L && actualBytes < (expectedBytes * 0.95).toLong()) return false
            return true
        }

        fun computeMaxConcurrentDownloads(isMetered: Boolean, isWifi: Boolean): Int {
            return if (isWifi && !isMetered) 2 else 1
        }
    }
}

private fun OfflineDownloadEntity.toDownloadRecord(
    storageTarget: DownloadStorageTarget
): DownloadRecord {
    val mappedState = when (status) {
        OfflineDownloadEntity.STATUS_QUEUED -> DownloadState.QUEUED
        OfflineDownloadEntity.STATUS_DOWNLOADING -> DownloadState.DOWNLOADING
        OfflineDownloadEntity.STATUS_PAUSED -> DownloadState.PAUSED
        OfflineDownloadEntity.STATUS_COMPLETED -> DownloadState.COMPLETED
        OfflineDownloadEntity.STATUS_FAILED,
        OfflineDownloadEntity.STATUS_CORRUPTED,
        OfflineDownloadEntity.STATUS_CANCELLED -> DownloadState.FAILED
        else -> DownloadState.EXTERNAL_LINK
    }
    val label = when (status) {
        OfflineDownloadEntity.STATUS_QUEUED -> "Queued"
        OfflineDownloadEntity.STATUS_DOWNLOADING -> "Downloading (${progressPercent}%)"
        OfflineDownloadEntity.STATUS_PAUSED -> "Paused (${progressPercent}%)"
        OfflineDownloadEntity.STATUS_COMPLETED -> "Ready Offline"
        OfflineDownloadEntity.STATUS_CORRUPTED -> "File Missing / Corrupted"
        OfflineDownloadEntity.STATUS_FAILED -> errorMessage ?: "Failed"
        else -> "Ready"
    }
    return DownloadRecord(
        id = downloadKey,
        mediaKey = mediaKey,
        mediaId = mediaId,
        mediaType = mediaType,
        title = title,
        posterUrl = posterUrl,
        backdropUrl = backdropUrl,
        seasonNumber = seasonNumber ?: 0,
        episodeNumber = episodeNumber ?: 0,
        episodeTitle = episodeTitle.orEmpty(),
        resolution = qualityLabel,
        audioLabel = DownloadRepository.parseAudioLabelFromKey(downloadKey),
        providerName = providerName.ifBlank { "Nxsha" },
        downloadUrl = sourceUrl,
        isDirectFile = true,
        state = mappedState,
        progressPercent = progressPercent,
        downloadedBytes = bytesDownloaded,
        totalBytes = totalBytes,
        speedBytesPerSec = speedBytesPerSec,
        etaSeconds = etaSeconds,
        localFilePath = localFilePath,
        errorMessage = errorMessage,
        statusLabel = label,
        createdAtMs = createdAtEpochMs,
        storageTarget = storageTarget
    )
}
