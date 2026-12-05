package com.example.data.download

import android.content.Context
import android.os.Environment
import android.os.StatFs
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkManager
import com.example.data.local.AppDatabase
import com.example.data.local.OfflineDownloadDao
import com.example.data.local.OfflineDownloadEntity
import com.example.data.playback.NxshaAudioPolicy
import com.example.data.playback.NxshaNetworkConfig
import com.example.data.playback.PlaybackManager
import com.example.model.DownloadOption
import com.example.model.DownloadRecord
import com.example.model.DownloadState
import com.example.model.DownloadStorageTarget
import com.example.model.MediaItem
import com.example.model.PlaybackServer
import com.example.service.DownloadActionReceiver
import com.example.service.DownloadFallbackCandidate
import com.example.service.DownloadNotificationHelper
import com.example.core.LumTvDiagnostics
import com.example.service.DownloadWorker
import com.example.vega.VegaProviderHealthTracker
import com.example.vega.VegaProviderProfileRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

data class DownloadProbeResult(
    val isHealthy: Boolean,
    val httpCode: Int = 200,
    val contentLengthBytes: Long = -1L,
    val retryAfterSeconds: Long? = null,
    val errorReason: String = "",
    val resolvedUrl: String = ""
)

class DownloadRepository(
    private val context: Context,
    @Suppress("UNUSED_PARAMETER")
    private val playbackManager: PlaybackManager = PlaybackManager(),
    private val storageTargetProvider: () -> DownloadStorageTarget = { DownloadStorageTarget.APP_PRIVATE },
    @Suppress("UNUSED_PARAMETER")
    private val dataSaverProvider: () -> Boolean = { false },
    daoOverride: OfflineDownloadDao? = null,
    private val healthTracker: VegaProviderHealthTracker = VegaProviderHealthTracker.shared,
    private val probeHttpClient: OkHttpClient = defaultProbeHttpClient
) {
    private val appContext = context.applicationContext
    private val dao: OfflineDownloadDao = daoOverride ?: AppDatabase.getInstance(appContext).offlineDownloadDao()
    private val workManager: WorkManager by lazy { WorkManager.getInstance(appContext) }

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

    /**
     * Proves whether a Vega download URL is genuinely reachable and serves media rather than
     * HTTP 403 / 429 / 404 / 410 or an HTML anti-bot challenge page.
     */
    suspend fun probeDownloadUrl(
        option: DownloadOption,
        client: OkHttpClient = probeHttpClient
    ): DownloadProbeResult = withContext(Dispatchers.IO) {
        val cleanUrl = option.downloadUrl.trim()
        if (cleanUrl.isBlank() ||
            !option.isAuthorizedDirect ||
            !option.isDirectFile ||
            option.isNxshaInPlayerDownload ||
            option.providerRepoId.equals("nxsha", ignoreCase = true)
        ) {
            return@withContext DownloadProbeResult(
                isHealthy = false,
                httpCode = 0,
                errorReason = DOWNLOAD_UNAVAILABLE_MESSAGE
            )
        }
        if (healthTracker.isUrlOrProviderUnavailable(cleanUrl, option.providerRepoId)) {
            val existing = healthTracker.getUrlStatus(cleanUrl) ?: healthTracker.getProviderStatus(option.providerRepoId)
            return@withContext DownloadProbeResult(
                isHealthy = false,
                httpCode = existing?.httpStatusCode ?: 403,
                retryAfterSeconds = existing?.remainingCooldownSeconds,
                errorReason = existing?.reason?.ifBlank { "Source temporarily unavailable" } ?: "Source temporarily unavailable"
            )
        }

        val headers = VegaProviderProfileRegistry.mergeProviderHeaders(
            providerId = option.providerRepoId,
            streamUrl = cleanUrl,
            existingHeaders = option.headers
        )

        val isHls = cleanUrl.contains(".m3u8", ignoreCase = true) ||
            option.mimeType.contains("mpegurl", ignoreCase = true)

        fun buildProbeRequest(useRange: Boolean, dropOrigin: Boolean = false): Request {
            return Request.Builder()
                .url(cleanUrl)
                .apply {
                    headers.forEach { (k, v) ->
                        if (!(dropOrigin && k.equals("Origin", ignoreCase = true))) {
                            header(k, v)
                        }
                    }
                    if (useRange && !isHls) header("Range", "bytes=0-1023")
                }
                .get()
                .build()
        }

        return@withContext runCatching {
            var resp = client.newCall(buildProbeRequest(useRange = !isHls)).execute()
            if (resp.code in setOf(403, 405, 416)) {
                val fallbackReq = buildProbeRequest(
                    useRange = false,
                    dropOrigin = resp.code == 403
                )
                val fallbackResp = runCatching { client.newCall(fallbackReq).execute() }.getOrNull()
                if (fallbackResp != null && (fallbackResp.isSuccessful || fallbackResp.code == 206)) {
                    runCatching { resp.close() }
                    resp = fallbackResp
                } else {
                    runCatching { fallbackResp?.close() }
                }
            }
            resp.use { finalResp ->
                val finalUrl = finalResp.request.url.toString()
                val retryAfterSec = VegaProviderHealthTracker.parseRetryAfterSeconds(finalResp.header("Retry-After"))
                if (!finalResp.isSuccessful && finalResp.code != 206) {
                    val reason = VegaProviderHealthTracker.formatReason(
                        finalResp.code,
                        "HTTP ${finalResp.code}",
                        retryAfterSec ?: 0L
                    )
                    healthTracker.recordUrlFailure(
                        url = cleanUrl,
                        providerId = option.providerRepoId,
                        httpStatusCode = finalResp.code,
                        reason = reason,
                        retryAfterSeconds = retryAfterSec
                    )
                    return@use DownloadProbeResult(
                        isHealthy = false,
                        httpCode = finalResp.code,
                        retryAfterSeconds = retryAfterSec,
                        errorReason = reason,
                        resolvedUrl = finalUrl
                    )
                }

                val ct = finalResp.header("Content-Type").orEmpty().lowercase(Locale.US)
                if (ct.contains("text/html") ||
                    ct.contains("application/xhtml") ||
                    ct.contains("application/json")
                ) {
                    val reason = "Source returned web/HTML wall instead of video"
                    healthTracker.recordUrlFailure(
                        url = cleanUrl,
                        providerId = option.providerRepoId,
                        httpStatusCode = finalResp.code,
                        reason = reason
                    )
                    return@use DownloadProbeResult(
                        isHealthy = false,
                        httpCode = finalResp.code,
                        errorReason = reason,
                        resolvedUrl = finalUrl
                    )
                }

                // Read bounded sample even on fallback full GET so we don't download gigabytes during a health probe
                val source = finalResp.body?.source()
                val sampleBuffer = ByteArray(1024)
                var readTotal = 0
                if (source != null) {
                    if (isHls) {
                        val fullTextBytes = finalResp.body?.bytes() ?: ByteArray(0)
                        if (DownloadWorker.looksLikeHtmlOrErrorPayload(fullTextBytes, fullTextBytes.size)) {
                            val reason = "Source returned an HTML error page"
                            healthTracker.recordUrlFailure(
                                url = cleanUrl,
                                providerId = option.providerRepoId,
                                httpStatusCode = finalResp.code,
                                reason = reason
                            )
                            return@use DownloadProbeResult(
                                isHealthy = false,
                                httpCode = finalResp.code,
                                errorReason = reason,
                                resolvedUrl = finalUrl
                            )
                        }
                        val textSample = String(fullTextBytes, Charsets.UTF_8)
                        if (!textSample.contains("#EXTM3U", ignoreCase = true)) {
                            val reason = "Invalid HLS manifest from source"
                            healthTracker.recordUrlFailure(
                                url = cleanUrl,
                                providerId = option.providerRepoId,
                                httpStatusCode = finalResp.code,
                                reason = reason
                            )
                            return@use DownloadProbeResult(
                                isHealthy = false,
                                httpCode = finalResp.code,
                                errorReason = reason,
                                resolvedUrl = finalUrl
                            )
                        }
                    } else {
                        while (readTotal < sampleBuffer.size) {
                            val n = source.read(sampleBuffer, readTotal, sampleBuffer.size - readTotal)
                            if (n <= 0) break
                            readTotal += n
                        }
                        if (DownloadWorker.looksLikeHtmlOrErrorPayload(sampleBuffer, readTotal)) {
                            val reason = "Source returned an HTML error page"
                            healthTracker.recordUrlFailure(
                                url = cleanUrl,
                                providerId = option.providerRepoId,
                                httpStatusCode = finalResp.code,
                                reason = reason
                            )
                            return@use DownloadProbeResult(
                                isHealthy = false,
                                httpCode = finalResp.code,
                                errorReason = reason,
                                resolvedUrl = finalUrl
                            )
                        }
                    }
                }

                val totalLen = if (isHls) {
                    // Never treat the few-KB .m3u8 playlist text Content-Length as the full video file size
                    -1L
                } else {
                    parseTotalBytesFromResponse(
                        httpCode = finalResp.code,
                        contentRange = finalResp.header("Content-Range"),
                        contentLength = finalResp.header("Content-Length")
                    )
                }
                healthTracker.recordUrlSuccess(cleanUrl, option.providerRepoId)
                DownloadProbeResult(
                    isHealthy = true,
                    httpCode = finalResp.code,
                    contentLengthBytes = totalLen,
                    resolvedUrl = finalUrl
                )
            }
        }.getOrElse { err ->
            DownloadProbeResult(
                isHealthy = false,
                httpCode = 0,
                errorReason = err.localizedMessage ?: "Connection failed"
            )
        }
    }

    suspend fun startOrSaveDownload(
        media: MediaItem,
        option: DownloadOption,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        episodeTitle: String = "",
        @Suppress("UNUSED_PARAMETER")
        candidateServers: List<PlaybackServer> = emptyList(),
        preferredAudioLang: String = "hi",
        fallbackOptions: List<DownloadOption> = emptyList(),
        validateBeforeEnqueue: Boolean = false
    ): DownloadRecord = withContext(Dispatchers.IO) {
        val cleanAudioLabel = option.audioLabel.trim().takeIf { it.isNotBlank() }
            ?: NxshaAudioPolicy.labelForCode(preferredAudioLang)
        val strictAudioLabel = NxshaAudioPolicy.labelForCode(cleanAudioLabel)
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

        // 2. Strict Vega-Only enforcement: NEVER download via Nxsha or non-direct embeds
        val allCandidates = (listOf(option) + fallbackOptions)
            .filter {
                it.isAuthorizedDirect &&
                    it.isDirectFile &&
                    !it.isNxshaInPlayerDownload &&
                    !it.providerRepoId.equals("nxsha", ignoreCase = true) &&
                    !it.downloadUrl.contains("nxsha.space/embed/", ignoreCase = true) &&
                    it.downloadUrl.isNotBlank()
            }
            .distinctBy { it.downloadUrl.trim() }

        if (allCandidates.isEmpty()) {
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
                providerName = option.providerRepoName.ifBlank { "Provider" },
                downloadUrl = option.downloadUrl,
                fallbackUrl = option.fallbackUrl,
                isDirectFile = false,
                state = DownloadState.EXTERNAL_LINK,
                errorMessage = DOWNLOAD_UNAVAILABLE_MESSAGE,
                statusLabel = DOWNLOAD_UNAVAILABLE_MESSAGE
            )
        }

        var selectedOption = allCandidates.firstOrNull { cand ->
            !healthTracker.isUrlOrProviderUnavailable(cand.downloadUrl, cand.providerRepoId)
        } ?: allCandidates.first()
        var probedSizeBytes = -1L

        if (validateBeforeEnqueue) {
            var healthyChoice: DownloadOption? = null
            var lastProbeErr = ""
            for (cand in allCandidates) {
                val probe = probeDownloadUrl(cand)
                if (probe.isHealthy) {
                    healthyChoice = if (probe.resolvedUrl.isNotBlank() && probe.resolvedUrl != cand.downloadUrl) {
                        cand.copy(downloadUrl = probe.resolvedUrl)
                    } else {
                        cand
                    }
                    probedSizeBytes = probe.contentLengthBytes
                    break
                } else {
                    lastProbeErr = probe.errorReason
                }
            }
            if (healthyChoice == null) {
                val errMsg = lastProbeErr.ifBlank { "No healthy repository download source available." }
                LumTvDiagnostics.recordDownloadError("${media.title}: $errMsg")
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
                    providerName = selectedOption.providerRepoName.ifBlank { "Provider" },
                    downloadUrl = selectedOption.downloadUrl,
                    isDirectFile = true,
                    state = DownloadState.FAILED,
                    errorMessage = errMsg,
                    statusLabel = "Unavailable"
                )
            }
            selectedOption = healthyChoice
        }

        val resolvedSourceUrl = selectedOption.downloadUrl.trim()
        val resolvedHeaders: Map<String, String> = selectedOption.headers

        // 3. Check available storage space using known Content-Length or safe baseline
        val baseDir = getDownloadsBaseDirectory()
        val availBytes = runCatching {
            val stat = StatFs(baseDir.absolutePath)
            if (stat.totalBytes > 0L) stat.availableBytes else Long.MAX_VALUE
        }.getOrDefault(Long.MAX_VALUE)
        val requiredBytes = if (probedSizeBytes > 0L) probedSizeBytes else 50L * 1024L * 1024L
        if (!isStorageSufficient(availBytes, requiredBytes)) {
            LumTvDiagnostics.recordDownloadError("${media.title}: Insufficient storage space on device.")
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
                providerName = selectedOption.providerRepoName.ifBlank { "Provider" },
                downloadUrl = resolvedSourceUrl,
                isDirectFile = true,
                state = DownloadState.FAILED,
                errorMessage = "Insufficient storage space on device.",
                statusLabel = "Failed"
            )
        }

        val isHls = resolvedSourceUrl.contains(".m3u8", ignoreCase = true) ||
            selectedOption.mimeType.contains("mpegurl", ignoreCase = true)
        val localFile = if (isHls) {
            val hlsFolder = File(baseDir, "hls_$recordId").apply { mkdirs() }
            File(hlsFolder, "index.m3u8")
        } else {
            File(baseDir, sanitizeFileName(media.title, seasonNumber, episodeNumber, resCode, strictAudioLabel))
        }

        val mime = if (isHls) "application/vnd.apple.mpegurl" else "video/mp4"
        val providerId = selectedOption.providerRepoId.ifBlank { "vega" }
        val providerName = selectedOption.providerRepoName.ifBlank { "Provider" }
        val remainingFallbacks = allCandidates
            .filter { it.downloadUrl.trim() != resolvedSourceUrl }
            .map { cand ->
                DownloadFallbackCandidate(
                    providerRepoId = cand.providerRepoId.ifBlank { "vega" },
                    providerRepoName = cand.providerRepoName.ifBlank { "Provider" },
                    downloadUrl = cand.downloadUrl.trim(),
                    mimeType = cand.mimeType,
                    headers = cand.headers,
                    resolutionCode = cand.resolutionCode,
                    audioLabel = cand.audioLabel
                )
            }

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
            audioLabel = strictAudioLabel,
            sourceUrl = resolvedSourceUrl,
            headersJson = DownloadWorker.encodeHeaders(resolvedHeaders),
            fallbackCandidatesJson = DownloadWorker.encodeFallbackCandidates(remainingFallbacks),
            localFilePath = localFile.absolutePath,
            mimeType = mime,
            status = OfflineDownloadEntity.STATUS_QUEUED,
            bytesDownloaded = 0L,
            totalBytes = probedSizeBytes.coerceAtLeast(0L)
        )
        dao.upsert(entity)
        val limit = DownloadWorker.maxConcurrentDownloads.coerceIn(1, 3)
        if (dao.countCurrentlyDownloading() < limit) {
            runCatching { DownloadWorker.enqueueOrQueue(appContext, recordId) }
        } else {
            runCatching { DownloadWorker.pumpQueue(appContext, limit) }
        }
        entity.toDownloadRecord(storageTargetProvider())
    }

    /**
     * Recovers downloads that were interrupted by process death or device reboot:
     * re-queues previously DOWNLOADING / QUEUED Vega items safely via WorkManager (`KEEP`)
     * without duplicating tasks or touching Nxsha.
     */
    suspend fun recoverInterruptedDownloadsOnLaunch(
        additionalInterruptedKeys: List<String> = emptyList()
    ): Int = withContext(Dispatchers.IO) {
        val queuedOrActive = dao.getInterruptedOrQueued()
        val extraEntities = additionalInterruptedKeys
            .distinct()
            .filter { key -> queuedOrActive.none { it.downloadKey == key } }
            .mapNotNull { key -> dao.getByKey(key) }
        val interrupted = (queuedOrActive + extraEntities)
            .filter { entity ->
                entity.status != OfflineDownloadEntity.STATUS_COMPLETED &&
                    entity.status != OfflineDownloadEntity.STATUS_CANCELLED
            }
        if (interrupted.isEmpty()) return@withContext 0
        var reQueued = 0
        val limit = DownloadWorker.maxConcurrentDownloads.coerceIn(1, 3)
        interrupted.forEach { entity ->
            if (!entity.providerId.equals("nxsha", ignoreCase = true) && entity.sourceUrl.isNotBlank()) {
                dao.updateStatus(entity.downloadKey, OfflineDownloadEntity.STATUS_QUEUED, null)
                if (reQueued < limit) {
                    runCatching {
                        DownloadWorker.enqueueOrQueue(
                            appContext,
                            entity.downloadKey,
                            ExistingWorkPolicy.KEEP
                        )
                    }
                }
                reQueued++
            } else {
                dao.updateStatus(
                    entity.downloadKey,
                    OfflineDownloadEntity.STATUS_FAILED,
                    "Download source invalid (repository provider required)."
                )
            }
        }
        runCatching { DownloadWorker.pumpQueue(appContext, limit) }
        reQueued
    }

    suspend fun pauseDownload(recordId: String) = withContext(Dispatchers.IO) {
        runCatching { workManager.cancelUniqueWork(DownloadWorker.uniqueWorkName(recordId)) }
        dao.updateStatus(recordId, OfflineDownloadEntity.STATUS_PAUSED)
        dao.getByKey(recordId)?.let { DownloadNotificationHelper.notifyStatus(appContext, it) }
        runCatching { DownloadWorker.pumpQueue(appContext) }
    }

    suspend fun resumeDownload(recordId: String) = withContext(Dispatchers.IO) {
        val existing = dao.getByKey(recordId) ?: return@withContext
        healthTracker.clearProviderCooldown(existing.providerId)
        dao.updateStatus(recordId, OfflineDownloadEntity.STATUS_QUEUED, null)
        val limit = DownloadWorker.maxConcurrentDownloads.coerceIn(1, 3)
        if (dao.countCurrentlyDownloading() < limit) {
            runCatching { DownloadWorker.enqueueOrQueue(appContext, recordId) }
        } else {
            runCatching { DownloadWorker.pumpQueue(appContext, limit) }
        }
    }

    suspend fun retryDownload(recordId: String) = withContext(Dispatchers.IO) {
        val existing = dao.getByKey(recordId) ?: return@withContext
        healthTracker.clearProviderCooldown(existing.providerId)
        dao.updateStatus(recordId, OfflineDownloadEntity.STATUS_QUEUED, null)
        val limit = DownloadWorker.maxConcurrentDownloads.coerceIn(1, 3)
        if (dao.countCurrentlyDownloading() < limit) {
            runCatching { DownloadWorker.enqueueOrQueue(appContext, recordId) }
        } else {
            runCatching { DownloadWorker.pumpQueue(appContext, limit) }
        }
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

        private val defaultProbeHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .dns(NxshaNetworkConfig.IPV4_FIRST_DNS)
                .protocols(listOf(Protocol.HTTP_1_1))
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(6, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
        }

        private fun parseTotalBytesFromResponse(
            httpCode: Int,
            contentRange: String?,
            contentLength: String?
        ): Long {
            if (!contentRange.isNullOrBlank()) {
                val totalStr = contentRange.substringAfter("/", "").trim()
                totalStr.toLongOrNull()?.takeIf { it > 0L }?.let { return it }
            }
            // For HTTP 206 Partial Content (Range: bytes=0-1023), Content-Length is only the 1 KB slice, never the full video!
            if (httpCode == 206) return -1L
            return contentLength?.trim()?.toLongOrNull()?.takeIf { it >= 2L * 1024L * 1024L } ?: -1L
        }

        /**
         * Groups duplicate failed download items sharing the same `(mediaKey, season, episode, error/resolution)`
         * so My List never renders endless repeated failure cards.
         */
        fun groupDuplicateFailedRecords(records: List<DownloadRecord>): List<DownloadRecord> {
            val nonFailed = records.filter { it.state != DownloadState.FAILED }
            val failed = records.filter { it.state == DownloadState.FAILED }
            val groupedFailed = failed
                .groupBy { "${it.mediaKey}|s${it.seasonNumber}e${it.episodeNumber}|${it.resolution.lowercase(Locale.US)}" }
                .values
                .map { group ->
                    val latest = group.maxByOrNull { it.createdAtMs } ?: group.first()
                    if (group.size <= 1) {
                        latest
                    } else {
                        val baseMsg = latest.errorMessage?.ifBlank { "Download failed" } ?: "Download failed"
                        latest.copy(errorMessage = "$baseMsg (${group.size} attempts)")
                    }
                }
            return (nonFailed + groupedFailed).sortedByDescending { it.createdAtMs }
        }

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
                .ifBlank { "Audio" }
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
            val cleanAudio = audioLabel.trim().lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "default" }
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
        audioLabel = audioLabel.ifBlank { DownloadRepository.parseAudioLabelFromKey(downloadKey) },
        providerName = providerName.ifBlank { "Provider" },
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
