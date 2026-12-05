package com.example.service

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.StatFs
import android.os.storage.StorageManager
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.data.download.DownloadRepository
import com.example.data.local.AppDatabase
import com.example.data.local.OfflineDownloadDao
import com.example.data.local.OfflineDownloadEntity
import com.example.data.playback.HlsManifestParser
import com.example.data.playback.NxshaNetworkConfig
import com.example.di.AppContainer
import com.example.model.DownloadOption
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.vega.VegaProviderHealthTracker
import com.example.vega.VegaProviderIds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit

data class DownloadFallbackCandidate(
    val providerRepoId: String,
    val providerRepoName: String,
    val downloadUrl: String,
    val mimeType: String = "video/mp4",
    val headers: Map<String, String> = emptyMap(),
    val resolutionCode: String = "",
    val audioLabel: String = ""
)

class DownloadHttpException(
    val httpCode: Int,
    val retryAfterSeconds: Long? = null,
    message: String
) : IOException(message)

class DownloadInsufficientStorageException(message: String) : IOException(message)

/**
 * WorkManager background downloader for LUMTV (strictly Zenda-Cross Vega / direct authorized files).
 * Supports:
 * - Pre-download & HTML/anti-bot validation
 * - HTTP 403 / 429 intelligent recovery with Retry-After respect & bounded exponential backoff
 * - Expired URL refresh via originating Vega provider & automatic failover to healthy Vega providers
 * - Direct MP4/MKV HTTP Range (206 Partial Content) Pause/Resume & 416 safe recovery
 * - HLS (.m3u8) Master -> Media -> AES-128 Key + segment-level resume + local `index.m3u8` rewrite
 */
class DownloadWorker(
    private val appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val downloadKey = inputData.getString(KEY_DOWNLOAD_KEY)?.takeIf { it.isNotBlank() }
            ?: return@withContext Result.failure()
        val dao = AppDatabase.getInstance(appContext).offlineDownloadDao()
        val initialEntity = dao.getByKey(downloadKey) ?: return@withContext Result.failure()

        runCatching {
            setForeground(buildForegroundInfo(initialEntity))
        }

        val vegaRepo = runCatching { AppContainer.getInstance(appContext).vegaProviderRepository }.getOrNull()
        val result = executeDownloadTransfer(
            context = appContext,
            dao = dao,
            downloadKey = downloadKey,
            healthTracker = vegaRepo?.healthTracker ?: VegaProviderHealthTracker.shared,
            refreshSourceCallback = { failedEntity ->
                if (vegaRepo == null) return@executeDownloadTransfer null
                val rawProvider = VegaProviderIds.extractVegaValue(failedEntity.providerId)
                if (rawProvider.isBlank() || rawProvider.equals("nxsha", ignoreCase = true)) {
                    return@executeDownloadTransfer null
                }
                val syntheticMedia = MediaItem(
                    id = failedEntity.mediaId,
                    mediaType = if (failedEntity.mediaType.equals("series", ignoreCase = true)) MediaType.SERIES else MediaType.MOVIE,
                    title = failedEntity.title,
                    overview = "",
                    posterUrl = failedEntity.posterUrl,
                    backdropUrl = failedEntity.backdropUrl,
                    rating = 0.0,
                    releaseYear = ""
                )
                vegaRepo.refreshDownloadForProvider(
                    providerId = rawProvider,
                    media = syntheticMedia,
                    seasonNumber = failedEntity.seasonNumber ?: 0,
                    episodeNumber = failedEntity.episodeNumber ?: 0,
                    preferredAudioLang = failedEntity.audioLabel.ifBlank { "hi" },
                    preferredQuality = failedEntity.qualityLabel.lowercase(Locale.US)
                ).firstOrNull { opt ->
                    opt.isAuthorizedDirect &&
                        opt.isDirectFile &&
                        !opt.providerRepoId.equals("nxsha", ignoreCase = true) &&
                        opt.downloadUrl.isNotBlank() &&
                        opt.downloadUrl != failedEntity.sourceUrl
                }
            },
            discoverBackupVegaCallback = { failedEntity, excludedUrls ->
                if (vegaRepo == null) return@executeDownloadTransfer emptyList()
                val syntheticMedia = MediaItem(
                    id = failedEntity.mediaId,
                    mediaType = if (failedEntity.mediaType.equals("series", ignoreCase = true)) MediaType.SERIES else MediaType.MOVIE,
                    title = failedEntity.title,
                    overview = "",
                    posterUrl = failedEntity.posterUrl,
                    backdropUrl = failedEntity.backdropUrl,
                    rating = 0.0,
                    releaseYear = ""
                )
                vegaRepo.resolveDownloadsForMedia(
                    media = syntheticMedia,
                    seasonNumber = failedEntity.seasonNumber ?: 0,
                    episodeNumber = failedEntity.episodeNumber ?: 0,
                    preferredAudioLang = failedEntity.audioLabel.ifBlank { "hi" },
                    preferredQuality = failedEntity.qualityLabel.lowercase(Locale.US)
                ).filter { opt ->
                    opt.isAuthorizedDirect &&
                        opt.isDirectFile &&
                        !opt.isNxshaInPlayerDownload &&
                        !opt.providerRepoId.equals("nxsha", ignoreCase = true) &&
                        opt.downloadUrl.isNotBlank() &&
                        opt.downloadUrl !in excludedUrls
                }
            },
            onProgressReport = { bytesDownloaded, totalBytes, pct, speed ->
                setProgress(
                    workDataOf(
                        KEY_DOWNLOAD_KEY to downloadKey,
                        "downloadKey" to downloadKey,
                        "bytesDownloaded" to bytesDownloaded,
                        "totalBytes" to totalBytes,
                        KEY_PROGRESS_PERCENT to pct,
                        KEY_SPEED_BPS to speed
                    )
                )
            }
        )
        pumpQueue(appContext)
        result
    }

    private fun buildForegroundInfo(entity: OfflineDownloadEntity): ForegroundInfo {
        val notification = DownloadNotificationHelper.buildProgressNotification(appContext, entity)
        val notifId = DownloadNotificationHelper.notificationIdFor(entity.downloadKey)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notifId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notifId, notification)
        }
    }

    companion object {
        const val KEY_DOWNLOAD_KEY = "download_key"
        const val KEY_PROGRESS_PERCENT = "progressPercent"
        const val KEY_SPEED_BPS = "speedBytesPerSec"
        private const val TAG_LUMTV_DOWNLOAD = "lumtv_download"
        private const val MIN_TRANSFER_HEADROOM_BYTES = 25L * 1024L * 1024L
        private const val MAX_429_INLINE_WAIT_SECONDS = 12L
        private const val MAX_CANDIDATE_ATTEMPTS = 5

        private val defaultHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .dns(NxshaNetworkConfig.IPV4_FIRST_DNS)
                .protocols(listOf(Protocol.HTTP_1_1))
                .connectTimeout(25, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .retryOnConnectionFailure(true)
                .build()
        }

        fun uniqueWorkName(downloadKey: String): String = "lumtv_dl_$downloadKey"

        fun encodeHeaders(headers: Map<String, String>): String {
            val obj = JSONObject()
            headers.forEach { (k, v) ->
                if (k.isNotBlank()) {
                    obj.put(k, v)
                }
            }
            return obj.toString()
        }

        fun decodeHeaders(rawJson: String?): Map<String, String> {
            if (rawJson.isNullOrBlank()) return emptyMap()
            return runCatching {
                val obj = JSONObject(rawJson)
                val out = linkedMapOf<String, String>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optString(k, "")
                    if (k.isNotBlank()) {
                        out[k] = v
                    }
                }
                out
            }.getOrDefault(emptyMap())
        }

        fun encodeFallbackCandidates(candidates: List<DownloadFallbackCandidate>): String {
            val arr = JSONArray()
            candidates.forEach { cand ->
                if (cand.downloadUrl.isNotBlank() && !cand.providerRepoId.equals("nxsha", ignoreCase = true)) {
                    val obj = JSONObject().apply {
                        put("providerRepoId", cand.providerRepoId)
                        put("providerRepoName", cand.providerRepoName)
                        put("downloadUrl", cand.downloadUrl)
                        put("mimeType", cand.mimeType)
                        put("headers", JSONObject(encodeHeaders(cand.headers)))
                        put("resolutionCode", cand.resolutionCode)
                        put("audioLabel", cand.audioLabel)
                    }
                    arr.put(obj)
                }
            }
            return arr.toString()
        }

        fun decodeFallbackCandidates(rawJson: String?): List<DownloadFallbackCandidate> {
            if (rawJson.isNullOrBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(rawJson)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val url = obj.optString("downloadUrl", "").trim()
                        val repoId = obj.optString("providerRepoId", "vega").trim()
                        if (url.isBlank() || repoId.equals("nxsha", ignoreCase = true)) continue
                        val headersObj = obj.optJSONObject("headers")
                        val hdrs = if (headersObj != null) decodeHeaders(headersObj.toString()) else emptyMap()
                        add(
                            DownloadFallbackCandidate(
                                providerRepoId = repoId,
                                providerRepoName = obj.optString("providerRepoName", "Vega"),
                                downloadUrl = url,
                                mimeType = obj.optString("mimeType", "video/mp4"),
                                headers = hdrs,
                                resolutionCode = obj.optString("resolutionCode", ""),
                                audioLabel = obj.optString("audioLabel", "")
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }

        fun enqueueOrQueue(
            context: Context,
            downloadKey: String,
            existingWorkPolicy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE
        ) {
            val appCtx = context.applicationContext
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val input = Data.Builder()
                .putString(KEY_DOWNLOAD_KEY, downloadKey)
                .build()
            val req = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setConstraints(constraints)
                .setInputData(input)
                .addTag(TAG_LUMTV_DOWNLOAD)
                .addTag(uniqueWorkName(downloadKey))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(appCtx).enqueueUniqueWork(
                uniqueWorkName(downloadKey),
                existingWorkPolicy,
                req
            )
        }

        @Volatile
        var maxConcurrentDownloads: Int = 2
            set(value) {
                field = value.coerceIn(1, 3)
            }

        suspend fun pumpQueue(
            context: Context,
            maxConcurrent: Int = maxConcurrentDownloads
        ) = withContext(Dispatchers.IO) {
            val limit = maxConcurrent.coerceIn(1, 3)
            val appCtx = context.applicationContext
            val dao = AppDatabase.getInstance(appCtx).offlineDownloadDao()
            val activeCount = dao.countCurrentlyDownloading()
            if (activeCount >= limit) return@withContext
            val slots = (limit - activeCount).coerceAtLeast(1)
            val nextQueued = dao.getOldestQueued(slots)
            nextQueued.forEach { item ->
                enqueueOrQueue(appCtx, item.downloadKey, ExistingWorkPolicy.KEEP)
            }
        }

        suspend fun executeDownloadTransfer(
            context: Context,
            dao: OfflineDownloadDao,
            downloadKey: String,
            httpClient: OkHttpClient? = null,
            healthTracker: VegaProviderHealthTracker = VegaProviderHealthTracker.shared,
            refreshSourceCallback: (suspend (OfflineDownloadEntity) -> DownloadOption?)? = null,
            discoverBackupVegaCallback: (suspend (OfflineDownloadEntity, Set<String>) -> List<DownloadOption>)? = null,
            onProgressReport: (suspend (
                bytesDownloaded: Long,
                totalBytes: Long,
                progressPercent: Int,
                speedBytesPerSec: Long
            ) -> Unit)? = null
        ): Result = withContext(Dispatchers.IO) {
            val client = httpClient ?: defaultHttpClient
            var entity = dao.getByKey(downloadKey) ?: return@withContext Result.failure()

            val initialCandidate = DownloadFallbackCandidate(
                providerRepoId = entity.providerId,
                providerRepoName = entity.providerName,
                downloadUrl = entity.sourceUrl,
                mimeType = entity.mimeType,
                headers = decodeHeaders(entity.headersJson),
                resolutionCode = entity.qualityLabel,
                audioLabel = entity.audioLabel
            )

            val queuedFallbacks = decodeFallbackCandidates(entity.fallbackCandidatesJson).toMutableList()
            val triedUrls = linkedSetOf<String>()
            var currentCandidate: DownloadFallbackCandidate? = initialCandidate
            var didTryRefreshForCurrent = false
            var didQueryBackupVega = false
            var attempts = 0
            var lastFailure: Exception? = null
            var lastRetryAfterMs = 0L

            try {
                dao.updateStatus(
                    downloadKey = downloadKey,
                    status = OfflineDownloadEntity.STATUS_DOWNLOADING,
                    errorMessage = null
                )
                onProgressReport?.invoke(entity.bytesDownloaded, entity.totalBytes, entity.progressPercent, 0L)

                while (currentCandidate != null && attempts < MAX_CANDIDATE_ATTEMPTS) {
                    val rawCand = currentCandidate
                    // Strict Vega-Only Enforcement: NEVER execute downloads through Nxsha
                    if (rawCand.providerRepoId.equals("nxsha", ignoreCase = true) ||
                        rawCand.downloadUrl.contains("nxsha.space/embed/", ignoreCase = true)
                    ) {
                        lastFailure = IOException("Nxsha cannot be used for offline downloads. Enable a Vega provider.")
                        currentCandidate = dequeueNextHealthyCandidate(queuedFallbacks, triedUrls)
                        didTryRefreshForCurrent = false
                        continue
                    }

                    // Enrich headers with provider-aware Referer/Origin/User-Agent (Castle TV, MovieBox Web, HubCloud, etc.)
                    val cand = rawCand.copy(
                        headers = com.example.vega.VegaProviderProfileRegistry.mergeProviderHeaders(
                            providerId = rawCand.providerRepoId,
                            streamUrl = rawCand.downloadUrl,
                            existingHeaders = rawCand.headers
                        )
                    )

                    triedUrls.add(cand.downloadUrl)
                    attempts++

                    // Update active source in Room when failing over to a new candidate
                    if (cand.downloadUrl != entity.sourceUrl || cand.providerRepoId != entity.providerId) {
                        val remainingJson = encodeFallbackCandidates(queuedFallbacks)
                        dao.updateActiveSource(
                            downloadKey = downloadKey,
                            providerId = cand.providerRepoId,
                            providerName = cand.providerRepoName,
                            sourceUrl = cand.downloadUrl,
                            headersJson = encodeHeaders(cand.headers),
                            mimeType = cand.mimeType,
                            fallbackCandidatesJson = remainingJson
                        )
                        // Reset any mismatched .part file from an earlier different provider URL
                        val targetFile = File(entity.localFilePath)
                        val oldPart = File("${targetFile.absolutePath}.part")
                        if (oldPart.exists() && attempts > 1) {
                            oldPart.delete()
                        }
                        entity = dao.getByKey(downloadKey) ?: entity
                    }

                    val isHls = cand.downloadUrl.contains(".m3u8", ignoreCase = true) ||
                        cand.mimeType.contains("mpegurl", ignoreCase = true) ||
                        entity.localFilePath.endsWith(".m3u8", ignoreCase = true)

                    try {
                        if (isHls) {
                            transferHlsPlaylist(
                                context = context,
                                dao = dao,
                                entity = entity,
                                candidate = cand,
                                client = client,
                                onProgressReport = onProgressReport
                            )
                        } else {
                            transferDirectBinary(
                                context = context,
                                dao = dao,
                                entity = entity,
                                candidate = cand,
                                client = client,
                                onProgressReport = onProgressReport
                            )
                        }
                        healthTracker.recordUrlSuccess(cand.downloadUrl, cand.providerRepoId)
                        return@withContext Result.success()
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (storageErr: DownloadInsufficientStorageException) {
                        lastFailure = storageErr
                        break
                    } catch (e: Exception) {
                        lastFailure = e
                        val httpErr = e as? DownloadHttpException
                        val httpCode = httpErr?.httpCode
                        val retrySec = httpErr?.retryAfterSeconds
                        if (retrySec != null && retrySec > 0L) {
                            lastRetryAfterMs = System.currentTimeMillis() + (retrySec * 1000L)
                        }
                        healthTracker.recordUrlFailure(
                            url = cand.downloadUrl,
                            providerId = cand.providerRepoId,
                            httpStatusCode = httpCode,
                            reason = e.localizedMessage.orEmpty(),
                            retryAfterSeconds = retrySec
                        )

                        // 1. Try refreshing expired URL on the originating Vega provider once
                        if (!didTryRefreshForCurrent && (httpCode in setOf(401, 403, 404, 410, 429) ||
                                e.localizedMessage?.contains("HTML", ignoreCase = true) == true)
                        ) {
                            didTryRefreshForCurrent = true
                            val refreshed = runCatching { refreshSourceCallback?.invoke(entity) }.getOrNull()
                            if (refreshed != null &&
                                refreshed.isAuthorizedDirect &&
                                refreshed.isDirectFile &&
                                !refreshed.providerRepoId.equals("nxsha", ignoreCase = true) &&
                                refreshed.downloadUrl !in triedUrls
                            ) {
                                currentCandidate = DownloadFallbackCandidate(
                                    providerRepoId = refreshed.providerRepoId,
                                    providerRepoName = refreshed.providerRepoName,
                                    downloadUrl = refreshed.downloadUrl,
                                    mimeType = refreshed.mimeType,
                                    headers = refreshed.headers,
                                    resolutionCode = refreshed.resolutionCode,
                                    audioLabel = refreshed.audioLabel
                                )
                                continue
                            }
                        }

                        // 2. Try next serialized Vega fallback candidate
                        var nextCand = dequeueNextHealthyCandidate(queuedFallbacks, triedUrls)

                        // 3. Dynamically query other enabled healthy Vega providers if serialized fallbacks exhausted
                        if (nextCand == null && !didQueryBackupVega && discoverBackupVegaCallback != null) {
                            didQueryBackupVega = true
                            val discovered = runCatching {
                                discoverBackupVegaCallback.invoke(entity, triedUrls)
                            }.getOrDefault(emptyList())
                            discovered.forEach { opt ->
                                if (opt.downloadUrl !in triedUrls &&
                                    !opt.providerRepoId.equals("nxsha", ignoreCase = true) &&
                                    !healthTracker.isUrlOrProviderUnavailable(opt.downloadUrl, opt.providerRepoId)
                                ) {
                                    queuedFallbacks.add(
                                        DownloadFallbackCandidate(
                                            providerRepoId = opt.providerRepoId,
                                            providerRepoName = opt.providerRepoName,
                                            downloadUrl = opt.downloadUrl,
                                            mimeType = opt.mimeType,
                                            headers = opt.headers,
                                            resolutionCode = opt.resolutionCode,
                                            audioLabel = opt.audioLabel
                                        )
                                    )
                                }
                            }
                            nextCand = dequeueNextHealthyCandidate(queuedFallbacks, triedUrls)
                        }

                        currentCandidate = nextCand
                        didTryRefreshForCurrent = false
                    }
                }

                val friendlyMsg = formatFriendlyDownloadFailure(lastFailure)
                com.example.core.LumTvDiagnostics.recordDownloadError("${entity.title}: $friendlyMsg")
                val nextFailCount = entity.failureCount + 1
                dao.updateFailureState(
                    downloadKey = downloadKey,
                    status = OfflineDownloadEntity.STATUS_FAILED,
                    errorMessage = friendlyMsg,
                    retryAfterEpochMs = lastRetryAfterMs,
                    failureCount = nextFailCount
                )
                dao.getByKey(downloadKey)?.let { DownloadNotificationHelper.notifyStatus(context, it) }
                Result.failure()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                val friendlyMsg = formatFriendlyDownloadFailure(e)
                com.example.core.LumTvDiagnostics.recordDownloadError("${entity.title}: $friendlyMsg")
                dao.updateFailureState(
                    downloadKey = downloadKey,
                    status = OfflineDownloadEntity.STATUS_FAILED,
                    errorMessage = friendlyMsg,
                    retryAfterEpochMs = lastRetryAfterMs,
                    failureCount = entity.failureCount + 1
                )
                dao.getByKey(downloadKey)?.let { DownloadNotificationHelper.notifyStatus(context, it) }
                Result.failure()
            }
        }

        private fun dequeueNextHealthyCandidate(
            queue: MutableList<DownloadFallbackCandidate>,
            triedUrls: Set<String>
        ): DownloadFallbackCandidate? {
            while (queue.isNotEmpty()) {
                val next = queue.removeAt(0)
                if (next.downloadUrl.isNotBlank() &&
                    next.downloadUrl !in triedUrls &&
                    !next.providerRepoId.equals("nxsha", ignoreCase = true)
                ) {
                    return next
                }
            }
            return null
        }

        private fun formatFriendlyDownloadFailure(error: Exception?): String {
            val raw = error?.localizedMessage.orEmpty()
            return when {
                error is DownloadInsufficientStorageException || raw.contains("ENOSPC", ignoreCase = true) ||
                    raw.contains("No space left", ignoreCase = true) ->
                    "Insufficient storage space on device."
                error is DownloadHttpException && error.httpCode == 429 -> {
                    val wait = error.retryAfterSeconds
                    if (wait != null && wait > 0L) {
                        "Rate limited (HTTP 429). Retry available in ${wait}s."
                    } else {
                        "Source rate-limited (HTTP 429). Try another Vega provider."
                    }
                }
                error is DownloadHttpException && error.httpCode == 403 ->
                    "Source denied access (HTTP 403) across available Vega providers."
                error is DownloadHttpException && error.httpCode in setOf(404, 410) ->
                    "Download link expired or missing (HTTP ${error.httpCode})."
                raw.contains("HTML", ignoreCase = true) ->
                    "Source returned a web page instead of video."
                raw.isNotBlank() -> raw.take(120)
                else -> "Download failed across available Vega providers."
            }
        }

        private suspend fun transferDirectBinary(
            context: Context,
            dao: OfflineDownloadDao,
            entity: OfflineDownloadEntity,
            candidate: DownloadFallbackCandidate,
            client: OkHttpClient,
            onProgressReport: (suspend (Long, Long, Int, Long) -> Unit)?
        ) {
            val finalFile = File(entity.localFilePath)
            val parentDir = finalFile.parentFile
            parentDir?.mkdirs()
            val partFile = File("${finalFile.absolutePath}.part")
            var existingOffset = if (partFile.exists()) partFile.length() else 0L

            var resp = executeRequestWithRecovery(
                client = client,
                url = candidate.downloadUrl,
                customHeaders = candidate.headers,
                rangeStart = existingOffset
            )

            // Handle 416 Range Not Satisfiable cleanly by resetting partial file once
            if (resp.code == 416 && existingOffset > 0L) {
                resp.close()
                partFile.delete()
                existingOffset = 0L
                resp = executeRequestWithRecovery(
                    client = client,
                    url = candidate.downloadUrl,
                    customHeaders = candidate.headers,
                    rangeStart = 0L
                )
            }

            resp.use { r ->
                if (!r.isSuccessful && r.code != 206) {
                    val retrySec = VegaProviderHealthTracker.parseRetryAfterSeconds(r.header("Retry-After"))
                    throw DownloadHttpException(
                        httpCode = r.code,
                        retryAfterSeconds = retrySec,
                        message = "HTTP ${r.code} while downloading video"
                    )
                }

                val contentType = r.header("Content-Type").orEmpty().lowercase(Locale.US)
                if (contentType.contains("text/html") ||
                    contentType.contains("application/xhtml") ||
                    contentType.contains("application/json")
                ) {
                    throw DownloadHttpException(
                        httpCode = r.code,
                        message = "Server returned HTML/JSON ($contentType) instead of downloadable media"
                    )
                }

                val body = r.body ?: throw IOException("Empty download response body")
                val isPartial = r.code == 206 && existingOffset > 0L
                val bodyLen = body.contentLength()
                val totalBytes = when {
                    isPartial && bodyLen > 0L -> existingOffset + bodyLen
                    bodyLen > 0L -> bodyLen
                    entity.totalBytes > 0L -> entity.totalBytes
                    else -> maxOf(existingOffset + 64L * 1024L, 1024L)
                }

                // Check available storage space before allocating or writing large file
                val remainingNeeded = if (bodyLen > 0L) bodyLen else (totalBytes - existingOffset).coerceAtLeast(0L)
                val usableBytes = computeAvailableBytes(context, parentDir)
                if (remainingNeeded > 0L && usableBytes in 1L until (remainingNeeded + MIN_TRANSFER_HEADROOM_BYTES)) {
                    throw DownloadInsufficientStorageException(
                        "Insufficient storage space (${usableBytes / (1024 * 1024)} MB free)"
                    )
                }

                var downloaded = if (isPartial) existingOffset else 0L
                var lastReportMs = System.currentTimeMillis()
                var bytesSinceReport = 0L
                val buffer = ByteArray(64 * 1024)
                var checkedMagicBytes = isPartial && existingOffset > 0L

                try {
                    RandomAccessFile(partFile, "rw").use { raf ->
                        if (isPartial) {
                            raf.seek(existingOffset)
                        } else {
                            raf.setLength(0L)
                        }
                        body.byteStream().use { input ->
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                if (!checkedMagicBytes) {
                                    checkedMagicBytes = true
                                    if (looksLikeHtmlOrErrorPayload(buffer, read)) {
                                        throw DownloadHttpException(
                                            httpCode = r.code,
                                            message = "Server returned HTML error page instead of media"
                                        )
                                    }
                                }
                                raf.write(buffer, 0, read)
                                downloaded += read
                                bytesSinceReport += read

                                val now = System.currentTimeMillis()
                                val elapsed = now - lastReportMs
                                if (elapsed >= 350L) {
                                    val speed = if (elapsed > 0L) (bytesSinceReport * 1000L) / elapsed else 0L
                                    val effectiveTotal = if (bodyLen > 0L) totalBytes else maxOf(totalBytes, downloaded + 256L * 1024L)
                                    val remaining = (effectiveTotal - downloaded).coerceAtLeast(0L)
                                    val eta = if (speed > 0L) remaining / speed else 0L
                                    val pct = ((downloaded * 100L) / effectiveTotal.coerceAtLeast(1L)).toInt().coerceIn(0, 99)
                                    dao.updateProgress(
                                        downloadKey = entity.downloadKey,
                                        status = OfflineDownloadEntity.STATUS_DOWNLOADING,
                                        bytesDownloaded = downloaded,
                                        totalBytes = effectiveTotal,
                                        speedBytesPerSec = speed,
                                        etaSeconds = eta,
                                        errorMessage = null
                                    )
                                    onProgressReport?.invoke(downloaded, effectiveTotal, pct, speed)
                                    lastReportMs = now
                                    bytesSinceReport = 0L
                                }
                            }
                        }
                    }
                } catch (ioe: IOException) {
                    if (ioe.message?.contains("ENOSPC", ignoreCase = true) == true ||
                        ioe.message?.contains("No space left", ignoreCase = true) == true
                    ) {
                        throw DownloadInsufficientStorageException("Insufficient storage space on device")
                    }
                    throw ioe
                }

                // Final integrity verification before renaming & marking COMPLETED
                val expectedTotalForCheck = when {
                    bodyLen > 0L && isPartial -> existingOffset + bodyLen
                    bodyLen > 0L -> bodyLen
                    else -> -1L
                }
                if (!DownloadRepository.validateCompletedFileSize(partFile.length(), expectedTotalForCheck)) {
                    throw IOException("Downloaded file is incomplete (${partFile.length()} / $expectedTotalForCheck bytes)")
                }

                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }

                val finalLength = finalFile.length()
                if (finalLength <= 0L) {
                    throw IOException("Final downloaded media file is empty")
                }

                dao.updateProgress(
                    downloadKey = entity.downloadKey,
                    status = OfflineDownloadEntity.STATUS_COMPLETED,
                    bytesDownloaded = finalLength,
                    totalBytes = finalLength,
                    speedBytesPerSec = 0L,
                    etaSeconds = 0L,
                    errorMessage = null
                )
                onProgressReport?.invoke(finalLength, finalLength, 100, 0L)
                dao.getByKey(entity.downloadKey)?.let { DownloadNotificationHelper.notifyStatus(context, it) }
            }
        }

        private suspend fun transferHlsPlaylist(
            context: Context,
            dao: OfflineDownloadDao,
            entity: OfflineDownloadEntity,
            candidate: DownloadFallbackCandidate,
            client: OkHttpClient,
            onProgressReport: (suspend (Long, Long, Int, Long) -> Unit)?
        ) {
            val localPlaylistFile = File(entity.localFilePath)
            val hlsDir = localPlaylistFile.parentFile ?: File(context.cacheDir, "hls_${entity.downloadKey}")
            hlsDir.mkdirs()

            val masterBody = fetchValidatedPlaylistText(client, candidate.downloadUrl, candidate.headers)
            if (!masterBody.contains("#EXTM3U", ignoreCase = true)) {
                throw DownloadHttpException(200, message = "Source returned invalid HLS playlist (HTML wall)")
            }

            val targetHeight = Regex("(\\d{3,4})").find(entity.qualityLabel)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 720
            val mediaPlaylistUrl = if (masterBody.contains("#EXT-X-STREAM-INF", ignoreCase = true)) {
                val parsed = HlsManifestParser.parseMasterPlaylist(candidate.downloadUrl, masterBody)
                val matched = HlsManifestParser.selectBestVideoVariant(parsed.variants, "${targetHeight}p")
                matched?.uri ?: selectVariantUrl(candidate.downloadUrl, masterBody, targetHeight)
            } else {
                candidate.downloadUrl
            }

            val mediaBody = if (mediaPlaylistUrl == candidate.downloadUrl) {
                masterBody
            } else {
                fetchValidatedPlaylistText(client, mediaPlaylistUrl, candidate.headers)
            }
            if (!mediaBody.contains("#EXTM3U", ignoreCase = true)) {
                throw DownloadHttpException(200, message = "HLS variant returned invalid playlist (HTML wall)")
            }

            val rewrittenLines = mutableListOf<String>()
            val segmentTasks = mutableListOf<Pair<String, File>>()
            var keyIndex = 0
            var segIndex = 0

            mediaBody.lineSequence().forEach { rawLine ->
                val line = rawLine.trim()
                when {
                    line.isBlank() -> Unit
                    line.startsWith("#EXT-X-KEY", ignoreCase = true) && line.contains("URI=\"") -> {
                        val uriMatch = Regex("URI=\"([^\"]+)\"").find(line)
                        val keyRelUrl = uriMatch?.groupValues?.getOrNull(1).orEmpty()
                        if (keyRelUrl.isNotBlank()) {
                            val keyAbsUrl = resolveRelativeUrl(mediaPlaylistUrl, keyRelUrl)
                            val localKeyName = String.format(Locale.US, "enc_%03d.key", keyIndex++)
                            val localKeyFile = File(hlsDir, localKeyName)
                            if (!localKeyFile.exists() || localKeyFile.length() == 0L) {
                                executeRequestWithRecovery(client, keyAbsUrl, candidate.headers).use { resp ->
                                    if (!resp.isSuccessful) {
                                        val retrySec = VegaProviderHealthTracker.parseRetryAfterSeconds(resp.header("Retry-After"))
                                        throw DownloadHttpException(resp.code, retrySec, "Failed to fetch HLS key HTTP ${resp.code}")
                                    }
                                    val keyBytes = resp.body?.bytes() ?: throw IOException("Empty HLS key")
                                    localKeyFile.writeBytes(keyBytes)
                                }
                            }
                            rewrittenLines.add(line.replace("URI=\"$keyRelUrl\"", "URI=\"$localKeyName\""))
                        } else {
                            rewrittenLines.add(line)
                        }
                    }
                    line.startsWith("#") -> {
                        rewrittenLines.add(line)
                    }
                    else -> {
                        val segAbsUrl = resolveRelativeUrl(mediaPlaylistUrl, line)
                        val localSegName = String.format(Locale.US, "seg_%05d.ts", segIndex++)
                        val localSegFile = File(hlsDir, localSegName)
                        segmentTasks.add(segAbsUrl to localSegFile)
                        rewrittenLines.add(localSegName)
                    }
                }
            }

            if (segmentTasks.isEmpty()) {
                throw IOException("HLS playlist contained zero media segments")
            }

            var totalBytesDownloaded = 0L
            val buffer = ByteArray(32 * 1024)
            val totalSegs = segmentTasks.size
            val transferStartMs = System.currentTimeMillis()
            var newlyDownloadedBytes = 0L

            segmentTasks.forEachIndexed { idx, (segUrl, segFile) ->
                // Segment-level resume: skip existing valid non-HTML segment files
                val existingValidSegment = segFile.exists() && segFile.length() > 0L && !fileStartsWithHtml(segFile)
                if (existingValidSegment) {
                    totalBytesDownloaded += segFile.length()
                } else {
                    val tempSeg = File("${segFile.absolutePath}.tmp")
                    var segSuccess = false
                    var lastSegErr: Exception? = null
                    for (attempt in 1..3) {
                        try {
                            var segBytesThisTry = 0L
                            executeRequestWithRecovery(client, segUrl, candidate.headers).use { resp ->
                                if (!resp.isSuccessful) {
                                    val retrySec = VegaProviderHealthTracker.parseRetryAfterSeconds(resp.header("Retry-After"))
                                    throw DownloadHttpException(
                                        httpCode = resp.code,
                                        retryAfterSeconds = retrySec,
                                        message = "HLS segment $idx failed with HTTP ${resp.code}"
                                    )
                                }
                                val ct = resp.header("Content-Type").orEmpty().lowercase(Locale.US)
                                if (ct.contains("text/html") || ct.contains("application/json")) {
                                    throw DownloadHttpException(resp.code, message = "HLS segment returned HTML/JSON ($ct)")
                                }
                                val body = resp.body ?: throw IOException("Empty HLS segment $idx")
                                var checkedMagic = false
                                FileOutputStream(tempSeg, false).use { out ->
                                    body.byteStream().use { input ->
                                        while (true) {
                                            val r = input.read(buffer)
                                            if (r == -1) break
                                            if (!checkedMagic) {
                                                checkedMagic = true
                                                if (looksLikeHtmlOrErrorPayload(buffer, r)) {
                                                    throw DownloadHttpException(resp.code, message = "HLS segment returned HTML wall")
                                                }
                                            }
                                            out.write(buffer, 0, r)
                                            segBytesThisTry += r
                                        }
                                    }
                                }
                            }
                            if (segBytesThisTry <= 0L) {
                                throw IOException("Empty HLS segment $idx")
                            }
                            totalBytesDownloaded += segBytesThisTry
                            newlyDownloadedBytes += segBytesThisTry
                            segSuccess = true
                            break
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (e: Exception) {
                            lastSegErr = e
                            runCatching { tempSeg.delete() }
                            if (attempt < 3) {
                                kotlinx.coroutines.delay(attempt * 700L)
                            }
                        }
                    }
                    if (!segSuccess) {
                        throw (lastSegErr ?: IOException("HLS segment $idx failed"))
                    }
                    if (segFile.exists()) segFile.delete()
                    if (!tempSeg.renameTo(segFile)) {
                        tempSeg.copyTo(segFile, overwrite = true)
                        tempSeg.delete()
                    }
                }
                val pct = (((idx + 1) * 100) / totalSegs).coerceIn(1, 99)
                val estTotal = if (idx < totalSegs - 1) {
                    (totalBytesDownloaded * totalSegs) / (idx + 1)
                } else {
                    totalBytesDownloaded
                }
                val elapsedMs = (System.currentTimeMillis() - transferStartMs).coerceAtLeast(1L)
                val speed = (newlyDownloadedBytes * 1000L) / elapsedMs
                val remaining = (estTotal - totalBytesDownloaded).coerceAtLeast(0L)
                val eta = if (speed > 0L) remaining / speed else 0L
                dao.updateProgress(
                    downloadKey = entity.downloadKey,
                    status = OfflineDownloadEntity.STATUS_DOWNLOADING,
                    bytesDownloaded = totalBytesDownloaded,
                    totalBytes = estTotal,
                    speedBytesPerSec = speed,
                    etaSeconds = eta,
                    errorMessage = null
                )
                onProgressReport?.invoke(totalBytesDownloaded, estTotal, pct, speed)
            }

            if (totalBytesDownloaded <= 0L) {
                throw IOException("HLS download produced empty media segments")
            }

            localPlaylistFile.writeText(rewrittenLines.joinToString("\n") + "\n")

            dao.updateProgress(
                downloadKey = entity.downloadKey,
                status = OfflineDownloadEntity.STATUS_COMPLETED,
                bytesDownloaded = totalBytesDownloaded,
                totalBytes = totalBytesDownloaded,
                speedBytesPerSec = 0L,
                etaSeconds = 0L,
                errorMessage = null
            )
            onProgressReport?.invoke(totalBytesDownloaded, totalBytesDownloaded, 100, 0L)
            dao.getByKey(entity.downloadKey)?.let { DownloadNotificationHelper.notifyStatus(context, it) }
        }

        private fun fetchValidatedPlaylistText(
            client: OkHttpClient,
            url: String,
            customHeaders: Map<String, String>
        ): String {
            executeRequestWithRecovery(client, url, customHeaders).use { resp ->
                if (!resp.isSuccessful) {
                    val retrySec = VegaProviderHealthTracker.parseRetryAfterSeconds(resp.header("Retry-After"))
                    throw DownloadHttpException(
                        httpCode = resp.code,
                        retryAfterSeconds = retrySec,
                        message = "HTTP ${resp.code} fetching HLS playlist"
                    )
                }
                val ct = resp.header("Content-Type").orEmpty().lowercase(Locale.US)
                if (ct.contains("text/html")) {
                    throw DownloadHttpException(resp.code, message = "HLS playlist returned HTML page")
                }
                return resp.body?.string().orEmpty()
            }
        }

        private fun executeRequestWithRecovery(
            client: OkHttpClient,
            url: String,
            customHeaders: Map<String, String>,
            rangeStart: Long = 0L
        ): Response {
            val cleanDirectHeaders = linkedMapOf<String, String>()
            if (customHeaders.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                cleanDirectHeaders["User-Agent"] =
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
            }
            customHeaders.forEach { (k, v) ->
                if (k.isNotBlank()) cleanDirectHeaders[k] = v
            }

            // 1. Try exact provider headers first
            val directReq = Request.Builder().url(url).apply {
                cleanDirectHeaders.forEach { (k, v) -> header(k, v) }
                if (rangeStart > 0L) header("Range", "bytes=$rangeStart-")
            }.build()
            var lastResp = client.newCall(directReq).execute()
            if (lastResp.isSuccessful || lastResp.code == 206) {
                return lastResp
            }

            // 2. Intelligent HTTP 429 Retry-After respect + bounded backoff
            if (lastResp.code == 429) {
                val retryAfterSec = VegaProviderHealthTracker.parseRetryAfterSeconds(lastResp.header("Retry-After"))
                if (retryAfterSec != null && retryAfterSec > MAX_429_INLINE_WAIT_SECONDS) {
                    // Long rate limit: return immediately so worker records Retry-After and switches to backup Vega provider
                    return lastResp
                }
                val delayMs = ((retryAfterSec ?: 1L) * 1000L).coerceIn(250L, 4_000L)
                runCatching { Thread.sleep(delayMs) }
                val retryReq = Request.Builder().url(url).apply {
                    cleanDirectHeaders.forEach { (k, v) -> header(k, v) }
                    if (rangeStart > 0L) header("Range", "bytes=$rangeStart-")
                }.build()
                val retryResp = client.newCall(retryReq).execute()
                if (retryResp.isSuccessful || retryResp.code == 206) {
                    lastResp.close()
                    return retryResp
                }
                lastResp.close()
                return retryResp
            }

            if (lastResp.code !in setOf(403, 426)) {
                return lastResp
            }

            // 3. Clean header recovery for 403 / 426 without polling endless retries
            val fallbackProfiles = buildList<Map<String, String>> {
                if (NxshaNetworkConfig.isNxshaHost(url)) {
                    addAll(NxshaNetworkConfig.fallbackPlaybackHeaderProfiles(customHeaders))
                } else {
                    val strippedOrigin = cleanDirectHeaders.filterKeys { !it.equals("Origin", ignoreCase = true) }
                    if (strippedOrigin != cleanDirectHeaders) add(strippedOrigin)
                    // Also try adding Referer derived from URL origin if absent
                    if (cleanDirectHeaders.keys.none { it.equals("Referer", ignoreCase = true) }) {
                        val origin = runCatching {
                            val u = URI(url)
                            "${u.scheme}://${u.host}/"
                        }.getOrNull()
                        if (!origin.isNullOrBlank()) {
                            add(cleanDirectHeaders + ("Referer" to origin))
                        }
                    }
                }
            }.distinct()

            for (profile in fallbackProfiles) {
                val reqBuilder = Request.Builder().url(url)
                profile.forEach { (k, v) -> reqBuilder.header(k, v) }
                if (rangeStart > 0L) {
                    reqBuilder.header("Range", "bytes=$rangeStart-")
                }
                val resp = client.newCall(reqBuilder.build()).execute()
                if (resp.isSuccessful || resp.code == 206) {
                    lastResp.close()
                    return resp
                }
                lastResp.close()
                lastResp = resp
                if (resp.code == 429) break
            }
            return lastResp
        }

        internal fun looksLikeHtmlOrErrorPayload(buffer: ByteArray, length: Int): Boolean {
            if (length <= 0) return false
            val sampleLen = length.coerceAtMost(512)
            val prefix = String(buffer, 0, sampleLen, Charsets.UTF_8)
                .trimStart()
                .lowercase(Locale.US)
            return prefix.startsWith("<!doctype html") ||
                prefix.startsWith("<html") ||
                prefix.startsWith("<head") ||
                prefix.startsWith("{\"error\"") ||
                prefix.startsWith("{\"message\"")
        }

        private fun fileStartsWithHtml(file: File): Boolean {
            return runCatching {
                file.inputStream().use { ins ->
                    val buf = ByteArray(256)
                    val read = ins.read(buf)
                    looksLikeHtmlOrErrorPayload(buf, read)
                }
            }.getOrDefault(false)
        }

        private fun selectVariantUrl(baseUrl: String, masterPlaylist: String, targetHeight: Int): String {
            val lines = masterPlaylist.lines().map { it.trim() }
            val variants = mutableListOf<Pair<Int, String>>()
            var i = 0
            while (i < lines.size) {
                val line = lines[i]
                if (line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                    val height = Regex("RESOLUTION=\\d+x(\\d+)", RegexOption.IGNORE_CASE)
                        .find(line)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 480
                    var j = i + 1
                    while (j < lines.size && (lines[j].isBlank() || lines[j].startsWith("#"))) {
                        j++
                    }
                    if (j < lines.size) {
                        variants.add(height to resolveRelativeUrl(baseUrl, lines[j]))
                    }
                    i = j
                }
                i++
            }
            if (variants.isEmpty()) return baseUrl
            val exactOrClosest = variants.minByOrNull { kotlin.math.abs(it.first - targetHeight) }
            return exactOrClosest?.second ?: baseUrl
        }

        private fun resolveRelativeUrl(baseUrl: String, target: String): String {
            if (target.startsWith("http://", ignoreCase = true) || target.startsWith("https://", ignoreCase = true)) {
                return target
            }
            return runCatching {
                URI(baseUrl).resolve(target).toString()
            }.getOrElse {
                val baseDir = baseUrl.substringBeforeLast('/')
                "$baseDir/${target.trimStart('/')}"
            }
        }

        private fun computeAvailableBytes(context: Context, targetDir: File?): Long {
            if (targetDir == null || !targetDir.exists()) return Long.MAX_VALUE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val allocatable = runCatching {
                    val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
                    if (sm != null) sm.getAllocatableBytes(sm.getUuidForPath(targetDir)) else null
                }.getOrNull()
                if (allocatable != null && allocatable > 0L) return allocatable
            }
            return runCatching { StatFs(targetDir.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)
        }
    }
}
