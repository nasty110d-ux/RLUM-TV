package com.example.service

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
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
import com.example.data.local.AppDatabase
import com.example.data.local.OfflineDownloadDao
import com.example.data.local.OfflineDownloadEntity
import com.example.data.playback.NxshaNetworkConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * WorkManager background downloader for LUMTV.
 * Supports:
 * - Direct MP4/MKV HTTP Range (206 Partial Content) Pause/Resume via `.part` temp file + atomic rename
 * - HLS (.m3u8) Master -> Media -> AES-128 Key + Segments Offline Download + local `index.m3u8` rewrite
 * - Custom Referer/Cookie/Origin header propagation and HTTP 426 header profile recovery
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

        val result = executeDownloadTransfer(
            context = appContext,
            dao = dao,
            downloadKey = downloadKey,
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
                if (k.isNotBlank() && v.isNotBlank()) {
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
                    if (k.isNotBlank() && v.isNotBlank()) {
                        out[k] = v
                    }
                }
                out
            }.getOrDefault(emptyMap())
        }

        fun enqueueOrQueue(context: Context, downloadKey: String) {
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
                ExistingWorkPolicy.REPLACE,
                req
            )
        }

        suspend fun pumpQueue(context: Context) = withContext(Dispatchers.IO) {
            val appCtx = context.applicationContext
            val dao = AppDatabase.getInstance(appCtx).offlineDownloadDao()
            val activeCount = dao.countCurrentlyDownloading()
            if (activeCount >= 2) return@withContext
            val slots = (2 - activeCount).coerceAtLeast(1)
            val nextQueued = dao.getOldestQueued(slots)
            nextQueued.forEach { item ->
                enqueueOrQueue(appCtx, item.downloadKey)
            }
        }

        suspend fun executeDownloadTransfer(
            context: Context,
            dao: OfflineDownloadDao,
            downloadKey: String,
            httpClient: OkHttpClient? = null,
            onProgressReport: (suspend (
                bytesDownloaded: Long,
                totalBytes: Long,
                progressPercent: Int,
                speedBytesPerSec: Long
            ) -> Unit)? = null
        ): Result = withContext(Dispatchers.IO) {
            val client = httpClient ?: defaultHttpClient
            val entity = dao.getByKey(downloadKey) ?: return@withContext Result.failure()
            val customHeaders = decodeHeaders(entity.headersJson)
            val isHls = entity.sourceUrl.contains(".m3u8", ignoreCase = true) ||
                entity.mimeType.contains("mpegurl", ignoreCase = true) ||
                entity.localFilePath.endsWith(".m3u8", ignoreCase = true)

            try {
                dao.updateStatus(
                    downloadKey = downloadKey,
                    status = OfflineDownloadEntity.STATUS_DOWNLOADING,
                    errorMessage = null
                )
                onProgressReport?.invoke(entity.bytesDownloaded, entity.totalBytes, 0, 0L)

                if (isHls) {
                    transferHlsPlaylist(
                        context = context,
                        dao = dao,
                        entity = entity,
                        client = client,
                        customHeaders = customHeaders,
                        onProgressReport = onProgressReport
                    )
                } else {
                    transferDirectBinary(
                        context = context,
                        dao = dao,
                        entity = entity,
                        client = client,
                        customHeaders = customHeaders,
                        onProgressReport = onProgressReport
                    )
                }
                Result.success()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                dao.updateStatus(
                    downloadKey = downloadKey,
                    status = OfflineDownloadEntity.STATUS_FAILED,
                    errorMessage = e.localizedMessage?.take(120) ?: "Download failed"
                )
                dao.getByKey(downloadKey)?.let { DownloadNotificationHelper.notifyStatus(context, it) }
                Result.failure()
            }
        }

        private suspend fun transferDirectBinary(
            context: Context,
            dao: OfflineDownloadDao,
            entity: OfflineDownloadEntity,
            client: OkHttpClient,
            customHeaders: Map<String, String>,
            onProgressReport: (suspend (Long, Long, Int, Long) -> Unit)?
        ) {
            val finalFile = File(entity.localFilePath)
            finalFile.parentFile?.mkdirs()
            val partFile = File("${finalFile.absolutePath}.part")
            val existingOffset = if (partFile.exists()) partFile.length() else 0L

            executeRequestWith426Recovery(
                client = client,
                url = entity.sourceUrl,
                customHeaders = customHeaders,
                rangeStart = existingOffset
            ).use { resp ->
                if (!resp.isSuccessful && resp.code != 206) {
                    throw IOException("HTTP ${resp.code} while downloading video")
                }
                val body = resp.body ?: throw IOException("Empty download response body")
                val isPartial = resp.code == 206 && existingOffset > 0L
                val bodyLen = body.contentLength()
                val totalBytes = when {
                    isPartial && bodyLen > 0L -> existingOffset + bodyLen
                    bodyLen > 0L -> bodyLen
                    entity.totalBytes > 0L -> entity.totalBytes
                    else -> maxOf(existingOffset + 64L * 1024L, 1024L)
                }

                var downloaded = if (isPartial) existingOffset else 0L
                var lastReportMs = System.currentTimeMillis()
                var bytesSinceReport = 0L
                val buffer = ByteArray(32 * 1024)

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
                            raf.write(buffer, 0, read)
                            downloaded += read
                            bytesSinceReport += read

                            val now = System.currentTimeMillis()
                            val elapsed = now - lastReportMs
                            if (elapsed >= 350L) {
                                val speed = if (elapsed > 0L) (bytesSinceReport * 1000L) / elapsed else 0L
                                val remaining = (totalBytes - downloaded).coerceAtLeast(0L)
                                val eta = if (speed > 0L) remaining / speed else 0L
                                val pct = ((downloaded * 100L) / totalBytes.coerceAtLeast(1L)).toInt().coerceIn(0, 99)
                                dao.updateProgress(
                                    downloadKey = entity.downloadKey,
                                    status = OfflineDownloadEntity.STATUS_DOWNLOADING,
                                    bytesDownloaded = downloaded,
                                    totalBytes = totalBytes,
                                    speedBytesPerSec = speed,
                                    etaSeconds = eta,
                                    errorMessage = null
                                )
                                onProgressReport?.invoke(downloaded, totalBytes, pct, speed)
                                lastReportMs = now
                                bytesSinceReport = 0L
                            }
                        }
                    }
                }

                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }

                val finalLength = finalFile.length()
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
            client: OkHttpClient,
            customHeaders: Map<String, String>,
            onProgressReport: (suspend (Long, Long, Int, Long) -> Unit)?
        ) {
            val localPlaylistFile = File(entity.localFilePath)
            val hlsDir = localPlaylistFile.parentFile ?: File(context.cacheDir, "hls_${entity.downloadKey}")
            hlsDir.mkdirs()

            val masterBody = fetchText(client, entity.sourceUrl, customHeaders)
                ?: throw IOException("Unable to fetch HLS master playlist")

            val targetHeight = Regex("(\\d{3,4})").find(entity.qualityLabel)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 720
            val mediaPlaylistUrl = if (masterBody.contains("#EXT-X-STREAM-INF", ignoreCase = true)) {
                selectVariantUrl(entity.sourceUrl, masterBody, targetHeight)
            } else {
                entity.sourceUrl
            }

            val mediaBody = if (mediaPlaylistUrl == entity.sourceUrl) {
                masterBody
            } else {
                fetchText(client, mediaPlaylistUrl, customHeaders)
                    ?: throw IOException("Unable to fetch HLS media variant playlist")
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
                            executeRequestWith426Recovery(client, keyAbsUrl, customHeaders).use { resp ->
                                if (!resp.isSuccessful) throw IOException("Failed to fetch HLS key HTTP ${resp.code}")
                                val keyBytes = resp.body?.bytes() ?: throw IOException("Empty HLS key")
                                localKeyFile.writeBytes(keyBytes)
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

            segmentTasks.forEachIndexed { idx, (segUrl, segFile) ->
                executeRequestWith426Recovery(client, segUrl, customHeaders).use { resp ->
                    if (!resp.isSuccessful) {
                        throw IOException("HLS segment $idx failed with HTTP ${resp.code}")
                    }
                    val body = resp.body ?: throw IOException("Empty HLS segment $idx")
                    FileOutputStream(segFile, false).use { out ->
                        body.byteStream().use { input ->
                            while (true) {
                                val r = input.read(buffer)
                                if (r == -1) break
                                out.write(buffer, 0, r)
                                totalBytesDownloaded += r
                            }
                        }
                    }
                }
                val pct = (((idx + 1) * 100) / totalSegs).coerceIn(1, 99)
                val estTotal = if (idx < totalSegs - 1) {
                    (totalBytesDownloaded * totalSegs) / (idx + 1)
                } else {
                    totalBytesDownloaded
                }
                dao.updateProgress(
                    downloadKey = entity.downloadKey,
                    status = OfflineDownloadEntity.STATUS_DOWNLOADING,
                    bytesDownloaded = totalBytesDownloaded,
                    totalBytes = estTotal,
                    speedBytesPerSec = 0L,
                    etaSeconds = 0L,
                    errorMessage = null
                )
                onProgressReport?.invoke(totalBytesDownloaded, estTotal, pct, 0L)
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

        private fun fetchText(
            client: OkHttpClient,
            url: String,
            customHeaders: Map<String, String>
        ): String? = runCatching {
            executeRequestWith426Recovery(client, url, customHeaders).use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        }.getOrNull()

        private fun executeRequestWith426Recovery(
            client: OkHttpClient,
            url: String,
            customHeaders: Map<String, String>,
            rangeStart: Long = 0L
        ): Response {
            val profiles = NxshaNetworkConfig.fallbackPlaybackHeaderProfiles(customHeaders)
            var lastResp: Response? = null
            for (profile in profiles) {
                val reqBuilder = Request.Builder().url(url)
                profile.forEach { (k, v) -> reqBuilder.header(k, v) }
                customHeaders.forEach { (k, v) -> reqBuilder.header(k, v) }
                if (rangeStart > 0L) {
                    reqBuilder.header("Range", "bytes=$rangeStart-")
                }
                val resp = client.newCall(reqBuilder.build()).execute()
                if (resp.code != 426) {
                    return resp
                }
                lastResp?.close()
                lastResp = resp
            }
            return lastResp ?: throw IOException("HTTP 426 Upgrade Required")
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
    }
}
