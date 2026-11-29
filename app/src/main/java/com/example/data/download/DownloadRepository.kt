package com.example.data.download

import android.content.Context
import android.os.Environment
import android.os.StatFs
import androidx.work.WorkManager
import com.example.data.local.AppDatabase
import com.example.data.local.OfflineDownloadDao
import com.example.data.local.OfflineDownloadEntity
import com.example.data.playback.ConnectionKind
import com.example.data.playback.NetworkQualityAdvisor
import com.example.data.playback.NetworkSnapshot
import com.example.data.playback.PlaybackManager
import com.example.data.playback.PlaybackProvider
import com.example.domain.provider.NxshaProvider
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

/**
 * Room + WorkManager Download Repository for Lum-TV.
 *
 * Guarantees:
 * - Persists every download in Room ([OfflineDownloadEntity]) so Offline Library works 100% offline.
 * - Executes transfers via WorkManager ([DownloadWorker]) supporting:
 *   - Direct MP4/MKV/WebM with HTTP `Range` pause/resume + atomic rename.
 *   - HLS (`.m3u8`) offline segment packages with rewritten local `index.m3u8`.
 *   - Custom CDN header propagation (`Referer`, `Origin`, `Cookie`, `User-Agent`).
 * - Strictly blocks scraping of Nxsha / protected embeds and returns
 *   `"Download not available for this content."` whenever no direct URL is provided.
 * - Enforces Room duplicate prevention, free-storage pre-check, max 2 concurrent downloads,
 *   and grouped `"Lum-TV Downloads"` notifications.
 */
class DownloadRepository(
    context: Context,
    private val playbackManager: PlaybackManager? = null,
    private val storageTargetProvider: () -> DownloadStorageTarget = { DownloadStorageTarget.APP_PRIVATE },
    private val dataSaverProvider: () -> Boolean = { true },
    private val networkSnapshotProvider: () -> NetworkSnapshot = {
        NetworkQualityAdvisor.inspectNetwork(context.applicationContext)
    },
    private val daoOverride: OfflineDownloadDao? = null
) {

    private val appContext = context.applicationContext
    private val dao: OfflineDownloadDao by lazy {
        daoOverride ?: AppDatabase.getInstance(appContext).offlineDownloadDao()
    }

    val downloads: Flow<List<DownloadRecord>> = dao.observeAll().map { entities ->
        entities.map { it.toDownloadRecord() }
    }

    suspend fun startOrSaveDownload(
        media: MediaItem,
        option: DownloadOption,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        episodeTitle: String = "",
        candidateServers: List<PlaybackServer> = emptyList(),
        preferredAudioLang: String = PlaybackProvider.DEFAULT_AUDIO_LANG
    ): DownloadRecord = withContext(Dispatchers.IO) {
        val cleanUrl = option.downloadUrl.trim()
        val normalizedRes = option.resolutionCode.trim().lowercase().ifBlank { "720p" }
        val cleanAudio = option.audioLabel.trim().ifBlank { "Hindi" }
        val recordId = buildDownloadRecordId(
            mediaKey = media.mediaKey,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            resolutionCode = normalizedRes,
            audioLabel = cleanAudio
        )

        // Room-backed duplicate prevention
        val existingEntity = dao.getByKey(recordId)
        if (existingEntity != null &&
            (existingEntity.status == OfflineDownloadEntity.STATUS_DOWNLOADING ||
                existingEntity.status == OfflineDownloadEntity.STATUS_QUEUED ||
                existingEntity.status == OfflineDownloadEntity.STATUS_COMPLETED)
        ) {
            return@withContext existingEntity.toDownloadRecord()
        }

        // Resolve direct authorized URL (Direct MP4 or HLS .m3u8) + CDN headers
        val matchedServer = candidateServers.firstOrNull {
            it.isAuthorized &&
                isDirectMediaUrl(it.streamUrl) &&
                (it.streamUrl == cleanUrl || it.resolutionLabel.equals(normalizedRes, ignoreCase = true))
        } ?: candidateServers.firstOrNull { it.isAuthorized && isDirectMediaUrl(it.streamUrl) }

        val directCandidateUrl = cleanUrl.takeIf { option.isAuthorizedDirect && isDirectMediaUrl(it) }
            ?: matchedServer?.streamUrl

        if (directCandidateUrl.isNullOrBlank()) {
            return@withContext DownloadRecord(
                id = recordId,
                mediaKey = media.mediaKey,
                mediaId = media.resolvedExternalId,
                mediaType = media.mediaType.wireValue,
                title = media.title,
                posterUrl = media.posterUrl,
                backdropUrl = media.backdropUrl,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                episodeTitle = episodeTitle,
                resolution = normalizedRes.uppercase(),
                audioLabel = cleanAudio,
                providerName = option.providerServerName.ifBlank { "Nxsha" },
                downloadUrl = "",
                fallbackUrl = "",
                isDirectFile = false,
                state = DownloadState.EXTERNAL_LINK,
                localFilePath = "",
                estimatedSizeLabel = "Stream Only",
                errorMessage = NxshaProvider.DOWNLOAD_UNAVAILABLE_MESSAGE,
                statusLabel = NxshaProvider.DOWNLOAD_UNAVAILABLE_MESSAGE,
                createdAtMs = System.currentTimeMillis(),
                storageTarget = storageTargetProvider()
            )
        }

        val targetDir = getAppPrivateDownloadsDirectory()
        val requiredBytes = minimumRequiredStorageBytes(normalizedRes)
        val availableBytes = queryAvailableStorageBytes(targetDir)
        if (!isStorageSufficient(availableBytes, requiredBytes)) {
            val failedEntity = OfflineDownloadEntity(
                downloadKey = recordId,
                mediaId = media.resolvedExternalId,
                mediaKey = media.mediaKey,
                title = media.title,
                mediaType = media.mediaType.wireValue,
                posterUrl = media.posterUrl,
                backdropUrl = media.backdropUrl,
                seasonNumber = seasonNumber.takeIf { it > 0 },
                episodeNumber = episodeNumber.takeIf { it > 0 },
                episodeTitle = episodeTitle.takeIf { it.isNotBlank() },
                qualityLabel = normalizedRes.uppercase(),
                providerName = option.providerServerName.ifBlank { "Direct" },
                sourceUrl = directCandidateUrl,
                headersJson = "{}",
                localFilePath = "",
                mimeType = inferMimeType(directCandidateUrl),
                status = OfflineDownloadEntity.STATUS_FAILED,
                errorMessage = "Not enough storage space (${DownloadRecord.formatBytes(availableBytes)} free)"
            )
            dao.upsert(failedEntity)
            return@withContext failedEntity.toDownloadRecord()
        }

        // Propagate CDN headers (Referer, Origin, Cookie, User-Agent) from PlaybackServer or JSON fallback
        val decodedFromOption = DownloadWorker.decodeHeaders(option.fallbackUrl)
        val effectiveHeaders = buildMap {
            if (com.example.data.contentapi.ContentApiConfig.isContentApiHost(directCandidateUrl)) {
                putAll(com.example.data.contentapi.ContentApiConfig.playbackHeaders())
            }
            matchedServer?.headers?.forEach { (k, v) -> if (k.isNotBlank() && v.isNotBlank()) put(k, v) }
            decodedFromOption.forEach { (k, v) -> if (k.isNotBlank() && v.isNotBlank()) put(k, v) }
        }
        val headersJson = DownloadWorker.encodeHeaders(effectiveHeaders)

        val isHls = directCandidateUrl.contains(".m3u8", ignoreCase = true)
        val localPath = if (isHls) {
            val hlsDir = File(targetDir, sanitizeFolderName(recordId)).apply { mkdirs() }
            File(hlsDir, "index.m3u8").absolutePath
        } else {
            val fileName = sanitizeFileName(
                title = media.title,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                resolutionCode = normalizedRes,
                audioLabel = cleanAudio,
                sourceUrl = directCandidateUrl
            )
            File(targetDir, fileName).absolutePath
        }

        val entity = OfflineDownloadEntity(
            downloadKey = recordId,
            mediaId = media.resolvedExternalId,
            mediaKey = media.mediaKey,
            title = media.title,
            mediaType = media.mediaType.wireValue,
            posterUrl = media.posterUrl,
            backdropUrl = media.backdropUrl,
            seasonNumber = seasonNumber.takeIf { it > 0 },
            episodeNumber = episodeNumber.takeIf { it > 0 },
            episodeTitle = episodeTitle.takeIf { it.isNotBlank() },
            qualityLabel = normalizedRes.uppercase(),
            providerName = option.providerServerName.ifBlank { "Direct" },
            sourceUrl = directCandidateUrl,
            headersJson = headersJson,
            localFilePath = localPath,
            mimeType = inferMimeType(directCandidateUrl),
            status = OfflineDownloadEntity.STATUS_QUEUED,
            bytesDownloaded = 0L,
            totalBytes = 0L,
            speedBytesPerSec = 0L,
            etaSeconds = 0L,
            errorMessage = null,
            workRequestId = DownloadWorker.uniqueWorkName(recordId),
            createdAtEpochMs = System.currentTimeMillis(),
            updatedAtEpochMs = System.currentTimeMillis()
        )
        dao.upsert(entity)
        runCatching {
            DownloadNotificationHelper.notifyStatus(appContext, entity)
            DownloadWorker.enqueueOrQueue(appContext, recordId)
        }
        entity.toDownloadRecord()
    }

    suspend fun pauseDownload(recordId: String) = withContext(Dispatchers.IO) {
        val current = dao.getByKey(recordId) ?: return@withContext
        if (current.status == OfflineDownloadEntity.STATUS_COMPLETED) return@withContext
        runCatching {
            WorkManager.getInstance(appContext).cancelUniqueWork(DownloadWorker.uniqueWorkName(recordId))
        }
        dao.updateStatus(recordId, OfflineDownloadEntity.STATUS_PAUSED, null)
        dao.getByKey(recordId)?.let { updated ->
            runCatching { DownloadNotificationHelper.notifyStatus(appContext, updated) }
        }
        runCatching { DownloadWorker.pumpQueue(appContext) }
    }

    suspend fun resumeDownload(recordId: String) = withContext(Dispatchers.IO) {
        val current = dao.getByKey(recordId) ?: return@withContext
        if (current.status == OfflineDownloadEntity.STATUS_COMPLETED) return@withContext
        if (!isDirectMediaUrl(current.sourceUrl)) {
            dao.updateStatus(
                recordId,
                OfflineDownloadEntity.STATUS_FAILED,
                NxshaProvider.DOWNLOAD_UNAVAILABLE_MESSAGE
            )
            return@withContext
        }
        dao.updateStatus(recordId, OfflineDownloadEntity.STATUS_QUEUED, null)
        dao.getByKey(recordId)?.let { updated ->
            runCatching { DownloadNotificationHelper.notifyStatus(appContext, updated) }
        }
        runCatching { DownloadWorker.enqueueOrQueue(appContext, recordId) }
    }

    suspend fun retryDownload(recordId: String) {
        resumeDownload(recordId)
    }

    suspend fun cancelDownload(recordId: String, downloadManagerId: Long = -1L) {
        removeDownload(recordId, downloadManagerId)
    }

    suspend fun removeDownload(recordId: String, downloadManagerId: Long = -1L) = withContext(Dispatchers.IO) {
        runCatching {
            WorkManager.getInstance(appContext).cancelUniqueWork(DownloadWorker.uniqueWorkName(recordId))
        }
        val existing = dao.getByKey(recordId)
        if (existing != null && existing.localFilePath.isNotBlank()) {
            DownloadActionReceiver.deleteLocalDownloadArtifacts(existing.localFilePath)
        }
        val fallbackHlsDir = File(getAppPrivateDownloadsDirectory(), sanitizeFolderName(recordId))
        if (fallbackHlsDir.exists() && fallbackHlsDir.isDirectory) {
            fallbackHlsDir.deleteRecursively()
        }
        dao.deleteByKey(recordId)
        runCatching {
            DownloadNotificationHelper.cancelNotification(appContext, recordId)
            DownloadWorker.pumpQueue(appContext)
        }
    }

    suspend fun clearAllDownloads() = withContext(Dispatchers.IO) {
        val all = dao.getAllOnce()
        all.forEach { entity ->
            runCatching {
                WorkManager.getInstance(appContext)
                    .cancelUniqueWork(DownloadWorker.uniqueWorkName(entity.downloadKey))
            }
            if (entity.localFilePath.isNotBlank()) {
                DownloadActionReceiver.deleteLocalDownloadArtifacts(entity.localFilePath)
            }
            runCatching { DownloadNotificationHelper.cancelNotification(appContext, entity.downloadKey) }
        }
        dao.deleteAll()
    }

    /**
     * Reconciles interrupted transfers after app-kill and detects missing/corrupted local files.
     */
    suspend fun refreshDownloadStatuses() = withContext(Dispatchers.IO) {
        val all = dao.getAllOnce()
        val wm = runCatching { WorkManager.getInstance(appContext) }.getOrNull()
        all.forEach { entity ->
            when (entity.status) {
                OfflineDownloadEntity.STATUS_DOWNLOADING -> {
                    val running = wm?.let {
                        runCatching {
                            val infos = it.getWorkInfosForUniqueWork(
                                DownloadWorker.uniqueWorkName(entity.downloadKey)
                            ).get()
                            infos.any { info -> !info.state.isFinished }
                        }.getOrDefault(false)
                    } ?: false
                    if (!running) {
                        dao.updateStatus(entity.downloadKey, OfflineDownloadEntity.STATUS_PAUSED, null)
                    }
                }
                OfflineDownloadEntity.STATUS_COMPLETED -> {
                    val f = File(entity.localFilePath)
                    if (entity.localFilePath.isBlank() || !f.exists() || f.length() <= 0L) {
                        dao.updateStatus(
                            downloadKey = entity.downloadKey,
                            status = OfflineDownloadEntity.STATUS_CORRUPTED,
                            errorMessage = "Downloaded file is missing or corrupted on device storage."
                        )
                    }
                }
            }
        }
        runCatching { DownloadWorker.pumpQueue(appContext) }
    }

    private fun getAppPrivateDownloadsDirectory(): File {
        val dir = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(appContext.filesDir, "downloads")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun queryAvailableStorageBytes(dir: File): Long {
        return runCatching {
            val target = if (dir.exists()) dir else appContext.filesDir
            StatFs(target.absolutePath).availableBytes
        }.getOrDefault(Long.MAX_VALUE)
    }

    private fun inferMimeType(url: String): String {
        val clean = url.lowercase().substringBefore("?")
        return when {
            clean.endsWith(".m3u8") || clean.contains(".m3u8") -> "application/vnd.apple.mpegurl"
            clean.endsWith(".mkv") -> "video/x-matroska"
            clean.endsWith(".webm") -> "video/webm"
            else -> "video/mp4"
        }
    }

    private fun isDirectMediaUrl(url: String): Boolean {
        val clean = url.trim().lowercase()
        if (clean.isBlank()) return false
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) return false
        // Explicitly disallow embed iframe pages
        if (clean.contains("nxsha.space") ||
            clean.contains("screenscape.me") ||
            clean.contains("/embed/")
        ) {
            return false
        }
        val path = clean.substringBefore("?").substringBefore("#")
        return path.endsWith(".mp4") ||
            path.endsWith(".mkv") ||
            path.endsWith(".webm") ||
            path.endsWith(".m3u8") ||
            path.endsWith(".mpd") ||
            clean.contains(".mp4") ||
            clean.contains(".m3u8") ||
            clean.contains("/download") ||
            clean.contains("/stream")
    }

    private fun OfflineDownloadEntity.toDownloadRecord(): DownloadRecord {
        val mappedState = when (status) {
            OfflineDownloadEntity.STATUS_QUEUED -> DownloadState.QUEUED
            OfflineDownloadEntity.STATUS_DOWNLOADING -> DownloadState.DOWNLOADING
            OfflineDownloadEntity.STATUS_PAUSED -> DownloadState.PAUSED
            OfflineDownloadEntity.STATUS_COMPLETED -> DownloadState.COMPLETED
            OfflineDownloadEntity.STATUS_FAILED,
            OfflineDownloadEntity.STATUS_CORRUPTED,
            OfflineDownloadEntity.STATUS_CANCELLED -> DownloadState.FAILED
            else -> DownloadState.QUEUED
        }
        val isHlsLocal = localFilePath.endsWith(".m3u8", ignoreCase = true)
        val label = when (status) {
            OfflineDownloadEntity.STATUS_QUEUED -> "Queued · Waiting for slot"
            OfflineDownloadEntity.STATUS_DOWNLOADING ->
                if (progressPercent > 0) "Downloading · $progressPercent%" else "Starting download..."
            OfflineDownloadEntity.STATUS_PAUSED -> "Paused · $progressPercent%"
            OfflineDownloadEntity.STATUS_COMPLETED -> {
                val kind = if (isHlsLocal) "Offline HLS" else "Offline MP4"
                "Ready · $kind · ${DownloadRecord.formatBytes(totalBytes.coerceAtLeast(bytesDownloaded))}"
            }
            OfflineDownloadEntity.STATUS_CORRUPTED -> "File Missing · Tap Retry"
            OfflineDownloadEntity.STATUS_FAILED -> errorMessage ?: "Failed · Tap Retry"
            else -> "Ready"
        }
        val sizeText = when {
            totalBytes > 0L -> DownloadRecord.formatBytes(totalBytes)
            bytesDownloaded > 0L -> DownloadRecord.formatBytes(bytesDownloaded)
            else -> qualityLabel
        }
        val audioFromKey = downloadKey.substringAfterLast("_", "Hindi")
            .replaceFirstChar { it.uppercase() }
            .takeIf { it.length in 2..16 } ?: "Hindi"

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
            audioLabel = audioFromKey,
            providerName = providerName,
            downloadUrl = sourceUrl,
            fallbackUrl = "",
            isDirectFile = true,
            downloadManagerId = -1L,
            state = mappedState,
            progressPercent = progressPercent,
            downloadedBytes = bytesDownloaded,
            totalBytes = if (totalBytes > 0L) totalBytes else -1L,
            speedBytesPerSec = speedBytesPerSec,
            etaSeconds = if (etaSeconds > 0L) etaSeconds else -1L,
            localFilePath = localFilePath,
            estimatedSizeLabel = sizeText,
            errorMessage = errorMessage,
            statusLabel = label,
            createdAtMs = createdAtEpochMs,
            storageTarget = DownloadStorageTarget.APP_PRIVATE,
            isThrottledForPlayback = false
        )
    }

    companion object {
        private const val SAFETY_STORAGE_BUFFER_BYTES = 100L * 1024L * 1024L

        fun computeMaxConcurrentDownloads(isMetered: Boolean, isWifi: Boolean): Int {
            return if (isMetered && !isWifi) 1 else 2
        }

        fun buildDownloadRecordId(
            mediaKey: String,
            seasonNumber: Int,
            episodeNumber: Int,
            resolutionCode: String,
            audioLabel: String
        ): String {
            val cleanRes = resolutionCode.trim().lowercase().ifBlank { "480p" }
            val cleanAudio = audioLabel.trim().lowercase().replace(Regex("[^a-z0-9]+"), "_").ifBlank { "hindi" }
            return "${mediaKey}_${seasonNumber}_${episodeNumber}_${cleanRes}_${cleanAudio}"
        }

        fun findDuplicateDownload(
            existing: List<DownloadRecord>,
            recordId: String
        ): DownloadRecord? = existing.firstOrNull { it.id == recordId }

        fun sanitizeFolderName(recordId: String): String {
            return recordId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(80).ifBlank { "lumtv_dl" }
        }

        fun sanitizeFileName(
            title: String,
            seasonNumber: Int = 0,
            episodeNumber: Int = 0,
            resolutionCode: String = "480p",
            audioLabel: String = "Hindi",
            sourceUrl: String = ""
        ): String {
            val safeTitle = title
                .replace(Regex("[^a-zA-Z0-9._\\- ]"), "")
                .replace(Regex("\\s+"), "_")
                .trim('_')
                .take(48)
                .ifBlank { "LUMTV_Video" }
            val epPart = if (seasonNumber > 0 && episodeNumber > 0) {
                "_S${seasonNumber.toString().padStart(2, '0')}E${episodeNumber.toString().padStart(2, '0')}"
            } else {
                ""
            }
            val safeAudio = audioLabel.replace(Regex("[^a-zA-Z0-9]+"), "").ifBlank { "Hindi" }
            val safeRes = resolutionCode.replace(Regex("[^a-zA-Z0-9]+"), "").lowercase().ifBlank { "480p" }
            val cleanExt = sourceUrl.substringBefore("?").substringAfterLast('.', "").lowercase()
                .takeIf { it in setOf("mp4", "mkv", "webm") } ?: "mp4"
            return "${safeTitle}${epPart}_${safeAudio}_${safeRes}.$cleanExt"
        }

        fun minimumRequiredStorageBytes(resolutionCode: String): Long {
            return when (resolutionCode.lowercase()) {
                "2160p", "4k" -> 1_000L * 1024L * 1024L
                "1080p" -> 500L * 1024L * 1024L
                "720p" -> 250L * 1024L * 1024L
                else -> 120L * 1024L * 1024L
            }
        }

        fun isStorageSufficient(availableBytes: Long, requiredBytes: Long): Boolean {
            return availableBytes >= (requiredBytes + SAFETY_STORAGE_BUFFER_BYTES)
        }

        fun validateCompletedFileSize(actualBytes: Long, expectedBytes: Long): Boolean {
            if (actualBytes <= 0L) return false
            if (expectedBytes > 0L && actualBytes < expectedBytes) return false
            return true
        }
    }
}
