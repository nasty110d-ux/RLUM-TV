package com.example.service

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.StatFs
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.local.AppDatabase
import com.example.data.local.OfflineDownloadDao
import com.example.data.local.OfflineDownloadEntity
import com.example.data.playback.HlsManifestParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * WorkManager [CoroutineWorker] powering Lum-TV offline downloads:
 * - Enforces max 2 concurrent active downloads via Room queue pumping
 * - Propagates authorized CDN headers (`Referer`, `Origin`, `Cookie`, `User-Agent`)
 * - Direct MP4/MKV/WebM: HTTP `Range` resumable downloading into `.part` + atomic rename
 * - HLS (`.m3u8`): Fetches variant playlist + segments (+ optional AES-128 key) into a dedicated
 *   local directory and writes a local `index.m3u8` playable 100% offline in Media3 ExoPlayer
 * - Pre-checks free storage and reports live progress, speed, and ETA to Room + Notifications
 */
class DownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val dao by lazy { AppDatabase.getInstance(applicationContext).offlineDownloadDao() }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val downloadKey = inputData.getString(KEY_DOWNLOAD_KEY)
            ?.takeIf { it.isNotBlank() }
            ?: return@withContext Result.failure()

        val entity = dao.getByKey(downloadKey) ?: return@withContext Result.success()
        if (entity.status == OfflineDownloadEntity.STATUS_COMPLETED) {
            return@withContext Result.success()
        }

        // Foreground promotion for reliable background transfer (Play-compliant dataSync type)
        runCatching {
            setForeground(createForegroundInfo(entity))
        }

        executeDownloadTransfer(
            context = applicationContext,
            dao = dao,
            downloadKey = downloadKey,
            httpClient = sharedHttpClient,
            isStoppedCheck = { isStopped },
            pumpQueueAfter = true,
            onProgressReport = { downloaded, total, percent, speed ->
                runCatching {
                    setProgress(
                        Data.Builder()
                            .putString(KEY_DOWNLOAD_KEY, downloadKey)
                            .putInt(KEY_PROGRESS_PERCENT, percent.coerceIn(0, 100))
                            .putLong(KEY_BYTES_DOWNLOADED, downloaded)
                            .putLong(KEY_TOTAL_BYTES, total)
                            .putLong(KEY_SPEED_BPS, speed)
                            .build()
                    )
                }
            }
        )
    }

    private fun createForegroundInfo(entity: OfflineDownloadEntity): ForegroundInfo {
        val notification = DownloadNotificationHelper.buildProgressNotification(applicationContext, entity)
        val notificationId = DownloadNotificationHelper.notificationIdFor(entity.downloadKey)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    companion object {
        const val KEY_DOWNLOAD_KEY = "download_key"
        const val KEY_PROGRESS_PERCENT = "progress_percent"
        const val KEY_BYTES_DOWNLOADED = "bytes_downloaded"
        const val KEY_TOTAL_BYTES = "total_bytes"
        const val KEY_SPEED_BPS = "speed_bps"
        const val MAX_CONCURRENT_DOWNLOADS = 2
        private const val MIN_BUFFER_STORAGE_BYTES = 20L * 1024L * 1024L
        private const val DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

        internal val sharedHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .dns(com.example.data.contentapi.ContentApiConfig.IPV4_FIRST_DNS)
                .connectTimeout(20, TimeUnit.SECONDS)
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
                if (k.isNotBlank() && v.isNotBlank()) obj.put(k, v)
            }
            return obj.toString()
        }

        fun decodeHeaders(rawJson: String): Map<String, String> = runCatching {
            val clean = rawJson.trim()
            if (clean.isBlank() || !clean.startsWith("{")) return@runCatching emptyMap()
            val obj = JSONObject(clean)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val v = obj.optString(key)
                    if (v.isNotBlank()) put(key, v)
                }
            }
        }.getOrDefault(emptyMap())

        fun resolveRelativeUrl(baseUrl: String, relative: String): String {
            val trimmed = relative.trim()
            if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
            return runCatching {
                URI(baseUrl).resolve(trimmed).toString()
            }.getOrDefault(trimmed)
        }

        private suspend fun tryRefreshExpiredDownloadUrl(
            entity: OfflineDownloadEntity
        ): Pair<String, Map<String, String>>? = runCatching {
            val repo = com.example.data.contentapi.ContentApiRepository()
            val provider = com.example.data.contentapi.ContentApiProvider(repo)
            val mediaType = if (entity.mediaType.equals("series", ignoreCase = true)) {
                com.example.model.MediaType.SERIES
            } else {
                com.example.model.MediaType.MOVIE
            }
            val probeMedia = com.example.model.MediaItem(
                id = entity.mediaId,
                title = entity.title,
                mediaType = mediaType,
                overview = "",
                posterUrl = entity.posterUrl,
                backdropUrl = entity.backdropUrl,
                rating = 0.0,
                releaseYear = ""
            )
            val audioFromKey = entity.downloadKey.substringAfterLast("_", "hindi")
            val audioCode = com.example.data.contentapi.ContentApiMapper.mapDubLanguageToCode(audioFromKey)
            val options = provider.resolveDownloads(
                media = probeMedia,
                seasonNumber = entity.seasonNumber ?: 0,
                episodeNumber = entity.episodeNumber ?: 0,
                preferredAudioLang = audioCode
            ).getOrNull().orEmpty()
            val targetRes = entity.qualityLabel.trim().lowercase()
            val best = options.firstOrNull {
                it.isAuthorizedDirect &&
                    it.downloadUrl.isNotBlank() &&
                    it.resolutionCode.equals(targetRes, ignoreCase = true)
            } ?: options.firstOrNull {
                it.isAuthorizedDirect && it.downloadUrl.isNotBlank()
            } ?: return@runCatching null
            val refreshedHeaders = decodeHeaders(best.fallbackUrl).ifEmpty {
                com.example.data.contentapi.ContentApiConfig.playbackHeaders()
            }
            best.downloadUrl to refreshedHeaders
        }.getOrNull()

        /**
         * Core production transfer executor used directly by [doWork] and verified by unit/Robolectric tests.
         */
        internal suspend fun executeDownloadTransfer(
            context: Context,
            dao: OfflineDownloadDao,
            downloadKey: String,
            httpClient: OkHttpClient = sharedHttpClient,
            isStoppedCheck: () -> Boolean = { false },
            pumpQueueAfter: Boolean = false,
            onProgressReport: (suspend (downloadedBytes: Long, totalBytes: Long, percent: Int, speedBytesPerSec: Long) -> Unit)? = null
        ): Result = withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            val entity = dao.getByKey(downloadKey) ?: return@withContext Result.success()
            if (entity.status == OfflineDownloadEntity.STATUS_COMPLETED) {
                return@withContext Result.success()
            }

            val decodedHeaders = decodeHeaders(entity.headersJson)
            val headers = if (decodedHeaders.isEmpty() &&
                com.example.data.contentapi.ContentApiConfig.isContentApiHost(entity.sourceUrl)
            ) {
                com.example.data.contentapi.ContentApiConfig.playbackHeaders()
            } else {
                decodedHeaders
            }
            val isHls = entity.sourceUrl.contains(".m3u8", ignoreCase = true) ||
                entity.mimeType.contains("mpegurl", ignoreCase = true)

            return@withContext try {
                dao.updateStatus(downloadKey, OfflineDownloadEntity.STATUS_DOWNLOADING, null)
                onProgressReport?.invoke(entity.bytesDownloaded, entity.totalBytes, entity.progressPercent, 0L)
                dao.getByKey(downloadKey)?.let {
                    runCatching { DownloadNotificationHelper.notifyStatus(appContext, it) }
                }

                if (isHls) {
                    downloadHlsStream(appContext, dao, httpClient, entity, headers, isStoppedCheck, onProgressReport)
                } else {
                    downloadDirectFileWithRange(appContext, dao, httpClient, entity, headers, isStoppedCheck, onProgressReport)
                }

                dao.getByKey(downloadKey)?.let { completedEntity ->
                    onProgressReport?.invoke(
                        completedEntity.bytesDownloaded,
                        completedEntity.totalBytes.coerceAtLeast(completedEntity.bytesDownloaded),
                        100,
                        0L
                    )
                    runCatching { DownloadNotificationHelper.notifyStatus(appContext, completedEntity) }
                }
                if (pumpQueueAfter) runCatching { pumpQueue(appContext) }
                Result.success()
            } catch (ce: CancellationException) {
                val latest = dao.getByKey(downloadKey)
                if (latest != null && latest.status == OfflineDownloadEntity.STATUS_DOWNLOADING) {
                    dao.updateStatus(downloadKey, OfflineDownloadEntity.STATUS_PAUSED, null)
                    dao.getByKey(downloadKey)?.let {
                        runCatching { DownloadNotificationHelper.notifyStatus(appContext, it) }
                    }
                }
                if (pumpQueueAfter) runCatching { pumpQueue(appContext) }
                throw ce
            } catch (e: Throwable) {
                val errMsg = e.localizedMessage?.take(140) ?: "Download failed"
                dao.updateStatus(downloadKey, OfflineDownloadEntity.STATUS_FAILED, errMsg)
                dao.getByKey(downloadKey)?.let {
                    runCatching { DownloadNotificationHelper.notifyStatus(appContext, it) }
                }
                if (pumpQueueAfter) runCatching { pumpQueue(appContext) }
                Result.failure(Data.Builder().putString("error", errMsg).build())
            }
        }

        private suspend fun downloadDirectFileWithRange(
            appContext: Context,
            dao: OfflineDownloadDao,
            httpClient: OkHttpClient,
            entity: OfflineDownloadEntity,
            headers: Map<String, String>,
            isStoppedCheck: () -> Boolean,
            onProgressReport: (suspend (downloadedBytes: Long, totalBytes: Long, percent: Int, speedBytesPerSec: Long) -> Unit)? = null,
            hasRetriedWithFreshLink: Boolean = false
        ) {
            val targetFile = File(entity.localFilePath)
            targetFile.parentFile?.mkdirs()
            val partFile = File("${entity.localFilePath}.part")
            var existingBytes = if (partFile.exists()) partFile.length().coerceAtLeast(0L) else 0L

            val reqBuilder = Request.Builder()
                .url(entity.sourceUrl)
                .get()
            applyHeaders(reqBuilder, headers)
            if (existingBytes > 0L) {
                reqBuilder.header("Range", "bytes=$existingBytes-")
            }

            var needsFreshLinkRetry = false
            var lastHttpCode = 0

            httpClient.newCall(reqBuilder.build()).execute().use { response ->
                lastHttpCode = response.code
                if (!response.isSuccessful && response.code != 206) {
                    if (!hasRetriedWithFreshLink && response.code in setOf(401, 403, 410, 416, 426)) {
                        needsFreshLinkRetry = true
                        return@use
                    }
                    throw IllegalStateException("Server returned HTTP ${response.code}")
                }
                val body = response.body ?: throw IllegalStateException("Empty response body")
                val isResumed = response.code == 206 && existingBytes > 0L
                if (!isResumed) {
                    existingBytes = 0L
                    if (partFile.exists()) partFile.delete()
                }

                val contentLength = body.contentLength().coerceAtLeast(-1L)
                val totalBytes = if (contentLength > 0L) existingBytes + contentLength else entity.totalBytes

                val remainingBytes = (totalBytes - existingBytes).coerceAtLeast(MIN_BUFFER_STORAGE_BYTES)
                val freeBytes = queryFreeBytes(appContext, targetFile.parentFile ?: appContext.filesDir)
                if (freeBytes in 1L until remainingBytes) {
                    throw IllegalStateException("Not enough storage space available.")
                }

                var downloaded = existingBytes
                var lastTickMs = System.currentTimeMillis()
                var bytesSinceTick = 0L

                FileOutputStream(partFile, isResumed).use { fos ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            if (isStoppedCheck()) throw CancellationException("Download stopped")
                            val read = input.read(buffer)
                            if (read == -1) break
                            fos.write(buffer, 0, read)
                            downloaded += read
                            bytesSinceTick += read

                            val now = System.currentTimeMillis()
                            val elapsedMs = now - lastTickMs
                            if (elapsedMs >= 600L) {
                                val speed = ((bytesSinceTick * 1000L) / elapsedMs.coerceAtLeast(1L)).coerceAtLeast(0L)
                                val safeTotal = totalBytes.coerceAtLeast(downloaded)
                                val eta = if (safeTotal > downloaded && speed > 0L) {
                                    (safeTotal - downloaded) / speed
                                } else {
                                    0L
                                }
                                val pct = if (safeTotal > 0L) ((downloaded * 100L) / safeTotal).toInt().coerceIn(0, 99) else 0
                                dao.updateProgress(
                                    downloadKey = entity.downloadKey,
                                    status = OfflineDownloadEntity.STATUS_DOWNLOADING,
                                    bytesDownloaded = downloaded,
                                    totalBytes = safeTotal,
                                    speedBytesPerSec = speed,
                                    etaSeconds = eta,
                                    errorMessage = null
                                )
                                onProgressReport?.invoke(downloaded, safeTotal, pct, speed)
                                dao.getByKey(entity.downloadKey)?.let {
                                    runCatching { DownloadNotificationHelper.notifyStatus(appContext, it) }
                                }
                                lastTickMs = now
                                bytesSinceTick = 0L
                            }
                        }
                        fos.flush()
                    }
                }

                if (targetFile.exists()) targetFile.delete()
                if (!partFile.renameTo(targetFile)) {
                    partFile.copyTo(targetFile, overwrite = true)
                    partFile.delete()
                }

                val finalSize = targetFile.length().coerceAtLeast(downloaded)
                if (finalSize <= 0L) {
                    throw IllegalStateException("Downloaded file is empty")
                }
                dao.updateProgress(
                    downloadKey = entity.downloadKey,
                    status = OfflineDownloadEntity.STATUS_COMPLETED,
                    bytesDownloaded = finalSize,
                    totalBytes = finalSize,
                    speedBytesPerSec = 0L,
                    etaSeconds = 0L,
                    errorMessage = null
                )
            }

            if (needsFreshLinkRetry) {
                if (lastHttpCode == 416 && partFile.exists()) {
                    partFile.delete()
                }
                val refreshed = tryRefreshExpiredDownloadUrl(entity)
                if (refreshed != null && refreshed.first.isNotBlank()) {
                    val refreshedEntity = entity.copy(
                        sourceUrl = refreshed.first,
                        headersJson = encodeHeaders(refreshed.second),
                        updatedAtEpochMs = System.currentTimeMillis()
                    )
                    dao.upsert(refreshedEntity)
                    downloadDirectFileWithRange(
                        appContext = appContext,
                        dao = dao,
                        httpClient = httpClient,
                        entity = refreshedEntity,
                        headers = refreshed.second,
                        isStoppedCheck = isStoppedCheck,
                        onProgressReport = onProgressReport,
                        hasRetriedWithFreshLink = true
                    )
                    return
                }
                throw IllegalStateException("Server returned HTTP $lastHttpCode")
            }
        }

        private suspend fun downloadHlsStream(
            appContext: Context,
            dao: OfflineDownloadDao,
            httpClient: OkHttpClient,
            entity: OfflineDownloadEntity,
            headers: Map<String, String>,
            isStoppedCheck: () -> Boolean,
            onProgressReport: (suspend (downloadedBytes: Long, totalBytes: Long, percent: Int, speedBytesPerSec: Long) -> Unit)? = null
        ) {
            val localPlaylistFile = File(entity.localFilePath)
            val hlsDir = localPlaylistFile.parentFile
                ?: File(appContext.getExternalFilesDir(null) ?: appContext.filesDir, "hls_${entity.downloadKey}")
            hlsDir.mkdirs()

            val initialPlaylistText = fetchText(httpClient, entity.sourceUrl, headers)
            val mediaPlaylistUrl: String
            val mediaPlaylistText: String

            if (initialPlaylistText.contains("#EXT-X-STREAM-INF", ignoreCase = true)) {
                val master = HlsManifestParser.parseMasterPlaylist(entity.sourceUrl, initialPlaylistText)
                val chosen = HlsManifestParser.selectBestVideoVariant(
                    variants = master.variants,
                    requestedResolutionCode = entity.qualityLabel
                ) ?: master.variants.maxByOrNull { it.height }
                mediaPlaylistUrl = chosen?.uri ?: entity.sourceUrl
                mediaPlaylistText = if (mediaPlaylistUrl == entity.sourceUrl) {
                    initialPlaylistText
                } else {
                    fetchText(httpClient, mediaPlaylistUrl, headers)
                }
            } else {
                mediaPlaylistUrl = entity.sourceUrl
                mediaPlaylistText = initialPlaylistText
            }

            val lines = mediaPlaylistText.lines()
            val segmentEntries = mutableListOf<Pair<Int, String>>()
            lines.forEachIndexed { idx, rawLine ->
                val trimmed = rawLine.trim()
                if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
                    segmentEntries.add(idx to resolveRelativeUrl(mediaPlaylistUrl, trimmed))
                }
            }

            if (segmentEntries.isEmpty()) {
                throw IllegalStateException("HLS playlist contained no downloadable media segments.")
            }

            val rewrittenLines = lines.toMutableList()
            lines.forEachIndexed { idx, rawLine ->
                if (rawLine.startsWith("#EXT-X-KEY", ignoreCase = true) && rawLine.contains("URI=\"")) {
                    val uriMatch = Regex("""URI="([^"]+)"""").find(rawLine)
                    val keyUri = uriMatch?.groupValues?.getOrNull(1)
                    if (!keyUri.isNullOrBlank()) {
                        val resolvedKeyUrl = resolveRelativeUrl(mediaPlaylistUrl, keyUri)
                        val keyFile = File(hlsDir, "enc_$idx.key")
                        if (!keyFile.exists() || keyFile.length() == 0L) {
                            downloadBytesToFile(httpClient, resolvedKeyUrl, headers, keyFile, isStoppedCheck)
                        }
                        rewrittenLines[idx] = rawLine.replace(keyUri, keyFile.name)
                    }
                }
            }

            var downloadedBytes = 0L
            val totalSegments = segmentEntries.size
            var lastTickMs = System.currentTimeMillis()
            var bytesSinceTick = 0L

            segmentEntries.forEachIndexed { segIndex, (lineIdx, segUrl) ->
                if (isStoppedCheck()) throw CancellationException("HLS download stopped")
                val ext = segUrl.substringBefore("?").substringAfterLast('.', "ts")
                    .takeIf { it.length in 2..4 } ?: "ts"
                val segFile = File(hlsDir, String.format(Locale.US, "seg_%05d.%s", segIndex, ext))
                rewrittenLines[lineIdx] = segFile.name

                if (segFile.exists() && segFile.length() > 0L) {
                    downloadedBytes += segFile.length()
                } else {
                    val partSeg = File(hlsDir, "${segFile.name}.part")
                    val segBytes = downloadBytesToFile(httpClient, segUrl, headers, partSeg, isStoppedCheck)
                    if (segFile.exists()) segFile.delete()
                    if (!partSeg.renameTo(segFile)) {
                        partSeg.copyTo(segFile, overwrite = true)
                        partSeg.delete()
                    }
                    downloadedBytes += segBytes
                    bytesSinceTick += segBytes
                }

                val completedSegs = segIndex + 1
                val avgSegSize = (downloadedBytes / completedSegs.coerceAtLeast(1)).coerceAtLeast(1L)
                val estimatedTotal = (avgSegSize * totalSegments).coerceAtLeast(downloadedBytes)

                val now = System.currentTimeMillis()
                val elapsedMs = now - lastTickMs
                if (elapsedMs >= 500L || completedSegs == totalSegments) {
                    val speed = ((bytesSinceTick * 1000L) / elapsedMs.coerceAtLeast(1L)).coerceAtLeast(0L)
                    val eta = if (estimatedTotal > downloadedBytes && speed > 0L) {
                        (estimatedTotal - downloadedBytes) / speed
                    } else {
                        0L
                    }
                    val pct = ((completedSegs * 100L) / totalSegments.coerceAtLeast(1)).toInt().coerceIn(0, 100)
                    dao.updateProgress(
                        downloadKey = entity.downloadKey,
                        status = OfflineDownloadEntity.STATUS_DOWNLOADING,
                        bytesDownloaded = downloadedBytes,
                        totalBytes = estimatedTotal,
                        speedBytesPerSec = speed,
                        etaSeconds = eta,
                        errorMessage = null
                    )
                    onProgressReport?.invoke(downloadedBytes, estimatedTotal, pct, speed)
                    dao.getByKey(entity.downloadKey)?.let {
                        runCatching { DownloadNotificationHelper.notifyStatus(appContext, it) }
                    }
                    lastTickMs = now
                    bytesSinceTick = 0L
                }
            }

            localPlaylistFile.writeText(rewrittenLines.joinToString("\n"))

            dao.updateProgress(
                downloadKey = entity.downloadKey,
                status = OfflineDownloadEntity.STATUS_COMPLETED,
                bytesDownloaded = downloadedBytes,
                totalBytes = downloadedBytes,
                speedBytesPerSec = 0L,
                etaSeconds = 0L,
                errorMessage = null
            )
        }

        private fun fetchText(httpClient: OkHttpClient, url: String, headers: Map<String, String>): String {
            val reqBuilder = Request.Builder().url(url).get()
            applyHeaders(reqBuilder, headers)
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("HLS playlist fetch failed (HTTP ${resp.code})")
                }
                return resp.body?.string().orEmpty()
            }
        }

        private fun downloadBytesToFile(
            httpClient: OkHttpClient,
            url: String,
            headers: Map<String, String>,
            dest: File,
            isStoppedCheck: () -> Boolean
        ): Long {
            val reqBuilder = Request.Builder().url(url).get()
            applyHeaders(reqBuilder, headers)
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Segment fetch failed (HTTP ${resp.code})")
                }
                val body = resp.body ?: throw IllegalStateException("Empty segment body")
                var written = 0L
                FileOutputStream(dest).use { fos ->
                    body.byteStream().use { input ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            if (isStoppedCheck()) throw CancellationException("Segment download stopped")
                            val read = input.read(buf)
                            if (read == -1) break
                            fos.write(buf, 0, read)
                            written += read
                        }
                        fos.flush()
                    }
                }
                return written
            }
        }

        private fun applyHeaders(builder: Request.Builder, headers: Map<String, String>) {
            if (headers.none { it.key.equals("User-Agent", ignoreCase = true) }) {
                builder.header("User-Agent", DEFAULT_UA)
            }
            headers.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank()) {
                    builder.header(k, v)
                }
            }
        }

        private fun queryFreeBytes(appContext: Context, dir: File): Long = runCatching {
            if (!dir.exists()) dir.mkdirs()
            StatFs(dir.absolutePath).availableBytes
        }.getOrDefault(Long.MAX_VALUE)

        suspend fun enqueueOrQueue(context: Context, downloadKey: String) {
            val appContext = context.applicationContext
            val dao = AppDatabase.getInstance(appContext).offlineDownloadDao()
            val activeCount = dao.countCurrentlyDownloading()
            if (activeCount < MAX_CONCURRENT_DOWNLOADS) {
                enqueueWorkRequest(appContext, downloadKey)
            }
        }

        suspend fun pumpQueue(context: Context) {
            val appContext = context.applicationContext
            val dao = AppDatabase.getInstance(appContext).offlineDownloadDao()
            val activeCount = dao.countCurrentlyDownloading()
            val availableSlots = (MAX_CONCURRENT_DOWNLOADS - activeCount).coerceAtLeast(0)
            if (availableSlots <= 0) return
            val nextItems = dao.getOldestQueued(availableSlots)
            nextItems.forEach { item ->
                enqueueWorkRequest(appContext, item.downloadKey)
            }
        }

        private fun enqueueWorkRequest(context: Context, downloadKey: String) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setInputData(Data.Builder().putString(KEY_DOWNLOAD_KEY, downloadKey).build())
                .setConstraints(constraints)
                .addTag("lumtv_download")
                .addTag(uniqueWorkName(downloadKey))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                uniqueWorkName(downloadKey),
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}
