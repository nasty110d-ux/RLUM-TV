package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.download.DownloadRepository
import com.example.data.local.AppDatabase
import com.example.data.local.OfflineDownloadEntity
import com.example.data.local.OfflineLibraryRepository
import com.example.data.playback.CentralProviderManager
import com.example.data.playback.NxshaLiveTrackStore
import com.example.data.playback.NxshaProvider
import com.example.data.playback.PlaybackProvider
import com.example.domain.provider.ProviderOrchestrator
import com.example.model.DownloadOption
import com.example.model.DownloadState
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.service.DownloadWorker
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Comprehensive verification suite covering:
 * 1. Nxsha-only ProviderOrchestrator primary resolution (movies & web series, zero MovieBox fallback)
 * 2. Real-time Nxsha audio/resolution track synchronization between PlayerScreen telemetry and DetailsScreen
 * 3. Nxsha embed-only compliance (no scraping, exact "Download not available for this content." copy)
 * 4. Direct MP4 HTTP Range (206 Partial Content) Pause/Resume + Header Propagation + Integrity + Delete
 * 5. HLS (.m3u8) Master -> Media -> AES-128 Key + Segments Offline Download + Local index.m3u8 Rewrite
 * 6. Duplicate prevention & corrupted file detection
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StreamingAndDownloadVerificationTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private val serversToClose = mutableListOf<MiniHttpServer>()

    private val sampleMovie = MediaItem(
        id = "tt1375666",
        imdbId = "tt1375666",
        tmdbId = "27205",
        mediaType = MediaType.MOVIE,
        title = "Inception",
        overview = "A thief who steals corporate secrets through dream-sharing technology.",
        posterUrl = "https://example.com/poster.jpg",
        backdropUrl = "https://example.com/backdrop.jpg",
        rating = 8.8,
        releaseYear = "2010"
    )

    private val sampleSeries = MediaItem(
        id = "tt0903747",
        imdbId = "tt0903747",
        tmdbId = "1396",
        mediaType = MediaType.SERIES,
        title = "Breaking Bad",
        overview = "A chemistry teacher turns to manufacturing methamphetamine.",
        posterUrl = "https://example.com/bb.jpg",
        backdropUrl = "https://example.com/bb_bg.jpg",
        rating = 9.5,
        releaseYear = "2008"
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        serversToClose.forEach { runCatching { it.close() } }
        serversToClose.clear()
        db.close()
    }

    @Test
    fun providerOrchestrator_routesExclusivelyThroughNxshaForMoviesAndSeries() = runBlocking {
        val nxsha = NxshaProvider()
        val orchestrator = ProviderOrchestrator(nxshaProvider = nxsha)
        assertNotNull(orchestrator)
        assertTrue(orchestrator.isProviderEnabled("nxsha"))

        val movieResult = orchestrator.resolvePlayback(sampleMovie)
        assertTrue(movieResult.isSuccess)
        val movieServers = movieResult.getOrThrow().servers
        assertTrue(movieServers.isNotEmpty())
        assertTrue(movieServers.all { it.repoId == NxshaProvider.PROVIDER_ID })
        assertTrue(movieServers.first().streamUrl.startsWith("https://nxsha.space/embed/movie/"))

        val tvResult = orchestrator.resolvePlayback(sampleSeries, seasonNumber = 1, episodeNumber = 1)
        assertTrue(tvResult.isSuccess)
        assertTrue(tvResult.getOrThrow().servers.first().streamUrl.startsWith("https://nxsha.space/embed/tv/"))
    }

    @Test
    fun nxshaLiveTrackSync_updatesDetailsPreStreamSummaryFromRealPlayerTelemetry() = runBlocking {
        val store = NxshaLiveTrackStore(context)
        val central = CentralProviderManager(
            playbackProvider = PlaybackProvider(),
            nxshaLiveTrackStore = store
        )

        // Before playback: truthful metadata baseline
        val initial = central.inspectPreStreamTracks(sampleMovie)
        assertFalse(initial.isLiveSynced)

        // PlayerScreen detects live Nxsha HLS tracks & active resolution -> records to store
        store.record(
            mediaKey = sampleMovie.mediaKey,
            audioTracks = listOf("en" to "Eng", "hi" to "Hindi"),
            activeAudioLabel = "Hindi",
            activeAudioCode = "hi",
            availableHeights = listOf(360, 480, 720, 1080),
            activeHeight = 1080,
            bitrateKbps = 4500
        )

        // DetailsScreen re-inspects -> immediately synced with strict audio & 480p+ resolutions
        val synced = central.inspectPreStreamTracks(sampleMovie)
        assertTrue(synced.isLiveSynced)
        assertEquals("Hindi", synced.activeAudioLabel)
        assertEquals("480p", synced.activeQualityLabel)
        assertEquals(listOf("hi" to "Hindi", "en" to "English", "default" to "Original Audio"), synced.availableAudioOptions)
        assertEquals(listOf("480p", "720p", "1080p", "360p"), synced.availableQualityOptions.map { it.first })
    }

    @Test
    fun nonDirectOrProtectedSource_returnsExactDownloadUnavailableCopy() = runBlocking {
        val nxsha = NxshaProvider()
        val dlResult = nxsha.resolveDownloads(sampleMovie)
        assertTrue(dlResult.isSuccess)
        assertTrue(dlResult.getOrThrow().all { it.isNxshaInPlayerDownload })

        val repo = DownloadRepository(context = context, daoOverride = db.offlineDownloadDao())
        val embedOption = DownloadOption(
            resolutionCode = "480p",
            resolutionLabel = "480p",
            estimatedSizeLabel = "Stream Only",
            audioLabel = "Hindi",
            providerRepoId = "nxsha",
            providerRepoName = "Nxsha",
            providerServerName = "Nxsha Auto",
            downloadUrl = "https://nxsha.space/embed/movie/tt1375666",
            isDirectFile = false,
            isAuthorizedDirect = false
        )
        val record = repo.startOrSaveDownload(sampleMovie, embedOption)
        assertEquals(DownloadState.EXTERNAL_LINK, record.state)
        assertEquals(DownloadRepository.DOWNLOAD_UNAVAILABLE_MESSAGE, record.errorMessage)
    }

    @Test
    fun directMp4Download_rangePauseResumeHeaderPropagationAndDelete_succeedsByteForByte() = runBlocking {
        // Build deterministic 128 KB synthetic MP4 binary payload
        val fullPayload = ByteArray(128 * 1024) { idx -> ((idx * 31 + 7) and 0xFF).toByte() }
        val receivedReferers = CopyOnWriteArrayList<String>()
        val receivedCookies = CopyOnWriteArrayList<String>()
        val receivedRanges = CopyOnWriteArrayList<String>()

        val server = startMiniServer { req ->
            req.headers["referer"]?.let { receivedReferers.add(it) }
            req.headers["cookie"]?.let { receivedCookies.add(it) }
            val rangeHeader = req.headers["range"]
            if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                receivedRanges.add(rangeHeader)
                val start = rangeHeader.removePrefix("bytes=").substringBefore("-").toIntOrNull() ?: 0
                val slice = fullPayload.copyOfRange(start.coerceIn(0, fullPayload.size), fullPayload.size)
                HttpReply(
                    status = 206,
                    contentType = "video/mp4",
                    body = slice,
                    extraHeaders = mapOf(
                        "Accept-Ranges" to "bytes",
                        "Content-Range" to "bytes $start-${fullPayload.size - 1}/${fullPayload.size}"
                    )
                )
            } else {
                HttpReply(
                    status = 200,
                    contentType = "video/mp4",
                    body = fullPayload,
                    extraHeaders = mapOf("Accept-Ranges" to "bytes")
                )
            }
        }

        val dao = db.offlineDownloadDao()
        val outFile = File(context.cacheDir, "test_mp4_resume_${System.currentTimeMillis()}.mp4")
        val partFile = File("${outFile.absolutePath}.part")
        // Simulate an already-paused half-downloaded .part file (first 48 KB written before pause)
        val initialChunkSize = 48 * 1024
        partFile.writeBytes(fullPayload.copyOfRange(0, initialChunkSize))

        val downloadKey = "movie_tt1375666_range_test"
        dao.upsert(
            OfflineDownloadEntity(
                downloadKey = downloadKey,
                mediaId = "tt1375666",
                mediaKey = "movie_tt1375666",
                title = "Inception",
                mediaType = "movie",
                posterUrl = "",
                backdropUrl = "",
                qualityLabel = "1080P",
                providerName = "Direct",
                sourceUrl = "${server.baseUrl}/video/inception.mp4",
                headersJson = DownloadWorker.encodeHeaders(
                    mapOf(
                        "Referer" to "https://cdn.example.com/",
                        "Cookie" to "cdn_token=xyz999"
                    )
                ),
                localFilePath = outFile.absolutePath,
                mimeType = "video/mp4",
                status = OfflineDownloadEntity.STATUS_PAUSED,
                bytesDownloaded = initialChunkSize.toLong(),
                totalBytes = fullPayload.size.toLong()
            )
        )

        val workResult = DownloadWorker.executeDownloadTransfer(
            context = context,
            dao = dao,
            downloadKey = downloadKey
        )
        assertEquals(androidx.work.ListenableWorker.Result.success(), workResult)

        // Verify Range header resumed from exact byte offset 49152
        assertTrue("Expected HTTP Range resume header", receivedRanges.contains("bytes=$initialChunkSize-"))
        assertTrue("Expected Referer header", receivedReferers.contains("https://cdn.example.com/"))
        assertTrue("Expected Cookie header", receivedCookies.contains("cdn_token=xyz999"))

        // Verify atomic rename + byte-for-byte integrity + Room COMPLETED status
        assertTrue("Final MP4 must exist", outFile.exists())
        assertFalse(".part temp file must be cleaned up after atomic rename", partFile.exists())
        assertArrayEquals("Resumed MP4 bytes must match original byte-for-byte", fullPayload, outFile.readBytes())

        val stored = dao.getByKey(downloadKey)
        assertNotNull(stored)
        assertEquals(OfflineDownloadEntity.STATUS_COMPLETED, stored!!.status)
        assertEquals(fullPayload.size.toLong(), stored.bytesDownloaded)

        // Verify OfflineLibraryRepository integrity check + Delete removes BOTH disk file and Room row
        val offlineRepo = OfflineLibraryRepository(dao)
        assertTrue(offlineRepo.verifyFileIntegrity(downloadKey))
        offlineRepo.deleteOfflineItem(downloadKey).getOrThrow()
        assertFalse("Physical file must be deleted", outFile.exists())
        assertNull("Room row must be deleted", dao.getByKey(downloadKey))
    }

    @Test
    fun hlsOfflineDownload_fetchesMasterVariantKeyAndSegmentsAndRewritesLocalPlaylist() = runBlocking {
        val aesKeyBytes = ByteArray(16) { (it + 1).toByte() }
        val seg0 = "TS_SEGMENT_ZERO_BYTES_0123456789".toByteArray()
        val seg1 = "TS_SEGMENT_ONE_BYTES_ABCDEFGHIJK".toByteArray()
        val seg2 = "TS_SEGMENT_TWO_BYTES_LMNOPQRSTUV".toByteArray()
        val receivedReferers = CopyOnWriteArrayList<String>()

        val server = startMiniServer { req ->
            req.headers["referer"]?.let { receivedReferers.add(it) }
            when (req.path) {
                "/hls/master.m3u8" -> HttpReply(
                    200,
                    "application/vnd.apple.mpegurl",
                    """
                    #EXTM3U
                    #EXT-X-VERSION:3
                    #EXT-X-STREAM-INF:BANDWIDTH=1500000,RESOLUTION=1280x720
                    variant_720p.m3u8
                    #EXT-X-STREAM-INF:BANDWIDTH=3500000,RESOLUTION=1920x1080
                    variant_1080p.m3u8
                    """.trimIndent().toByteArray()
                )
                "/hls/variant_720p.m3u8" -> HttpReply(
                    200,
                    "application/vnd.apple.mpegurl",
                    """
                    #EXTM3U
                    #EXT-X-VERSION:3
                    #EXT-X-TARGETDURATION:6
                    #EXT-X-MEDIA-SEQUENCE:0
                    #EXT-X-KEY:METHOD=AES-128,URI="secret.key"
                    #EXTINF:6.0,
                    seg0.ts
                    #EXTINF:6.0,
                    seg1.ts
                    #EXTINF:6.0,
                    seg2.ts
                    #EXT-X-ENDLIST
                    """.trimIndent().toByteArray()
                )
                "/hls/secret.key" -> HttpReply(200, "application/octet-stream", aesKeyBytes)
                "/hls/seg0.ts" -> HttpReply(200, "video/mp2t", seg0)
                "/hls/seg1.ts" -> HttpReply(200, "video/mp2t", seg1)
                "/hls/seg2.ts" -> HttpReply(200, "video/mp2t", seg2)
                else -> HttpReply(404, "text/plain", "not found".toByteArray())
            }
        }

        val dao = db.offlineDownloadDao()
        val hlsDir = File(context.cacheDir, "hls_offline_test_${System.currentTimeMillis()}").apply { mkdirs() }
        val localPlaylist = File(hlsDir, "index.m3u8")
        val downloadKey = "movie_tt1375666_hls_720p"

        dao.upsert(
            OfflineDownloadEntity(
                downloadKey = downloadKey,
                mediaId = "tt1375666",
                mediaKey = "movie_tt1375666",
                title = "Inception",
                mediaType = "movie",
                posterUrl = "",
                backdropUrl = "",
                qualityLabel = "720p",
                providerName = "Direct",
                sourceUrl = "${server.baseUrl}/hls/master.m3u8",
                headersJson = DownloadWorker.encodeHeaders(mapOf("Referer" to "https://cdn.example.com/")),
                localFilePath = localPlaylist.absolutePath,
                mimeType = "application/vnd.apple.mpegurl",
                status = OfflineDownloadEntity.STATUS_QUEUED
            )
        )

        val workResult = DownloadWorker.executeDownloadTransfer(
            context = context,
            dao = dao,
            downloadKey = downloadKey
        )
        assertEquals(androidx.work.ListenableWorker.Result.success(), workResult)

        // Verify local rewritten index.m3u8 + AES key + all 3 TS segments exist on disk
        assertTrue("Local offline index.m3u8 must exist", localPlaylist.exists())
        val playlistText = localPlaylist.readText()
        assertTrue(playlistText.contains("seg_00000.ts"))
        assertTrue(playlistText.contains("seg_00001.ts"))
        assertTrue(playlistText.contains("seg_00002.ts"))
        assertFalse("Local playlist must NOT still reference remote secret.key URL", playlistText.contains("secret.key"))
        assertTrue("Local playlist must reference local enc key", playlistText.contains(".key"))

        assertArrayEquals(seg0, File(hlsDir, "seg_00000.ts").readBytes())
        assertArrayEquals(seg1, File(hlsDir, "seg_00001.ts").readBytes())
        assertArrayEquals(seg2, File(hlsDir, "seg_00002.ts").readBytes())
        assertTrue(receivedReferers.all { it == "https://cdn.example.com/" } && receivedReferers.size >= 5)

        val stored = dao.getByKey(downloadKey)
        assertEquals(OfflineDownloadEntity.STATUS_COMPLETED, stored?.status)
        assertEquals((seg0.size + seg1.size + seg2.size).toLong(), stored?.bytesDownloaded)

        hlsDir.deleteRecursively()
        Unit
    }

    @Test
    fun downloadRepository_duplicatePrevention_andCorruptedFileDetection() = runBlocking {
        val dao = db.offlineDownloadDao()
        val repo = DownloadRepository(context = context, daoOverride = dao)
        val existingFile = File(context.cacheDir, "dup_test_${System.currentTimeMillis()}.mp4").apply {
            writeBytes(ByteArray(4096) { 1 })
        }

        val key = DownloadRepository.buildDownloadRecordId(sampleMovie.mediaKey, 0, 0, "720p", "Hindi")
        dao.upsert(
            OfflineDownloadEntity(
                downloadKey = key,
                mediaId = sampleMovie.id,
                mediaKey = sampleMovie.mediaKey,
                title = "Inception",
                mediaType = "movie",
                posterUrl = "",
                backdropUrl = "",
                qualityLabel = "720P",
                providerName = "Direct",
                sourceUrl = "https://cdn.example.com/inception.mp4",
                localFilePath = existingFile.absolutePath,
                status = OfflineDownloadEntity.STATUS_COMPLETED,
                bytesDownloaded = 4096L,
                totalBytes = 4096L
            )
        )

        // Attempt duplicate download -> returns existing COMPLETED record without overwriting
        val dupAttempt = repo.startOrSaveDownload(
            media = sampleMovie,
            option = DownloadOption(
                resolutionCode = "720p",
                resolutionLabel = "720p",
                estimatedSizeLabel = "4 KB",
                audioLabel = "Hindi",
                providerRepoId = "direct_media",
                providerRepoName = "Direct",
                providerServerName = "Direct 720p",
                downloadUrl = "https://cdn.example.com/inception.mp4",
                isDirectFile = true,
                isAuthorizedDirect = true
            )
        )
        assertEquals(DownloadState.COMPLETED, dupAttempt.state)

        // Delete physical file externally -> refreshDownloadStatuses marks it CORRUPTED
        existingFile.delete()
        repo.refreshDownloadStatuses()
        val afterCheck = dao.getByKey(key)
        assertEquals(OfflineDownloadEntity.STATUS_CORRUPTED, afterCheck?.status)
    }

    // --- Lightweight Zero-Dependency Loopback HTTP Server for Real Wire Tests ---

    private data class HttpReq(
        val method: String,
        val path: String,
        val headers: Map<String, String>
    )

    private data class HttpReply(
        val status: Int,
        val contentType: String,
        val body: ByteArray,
        val extraHeaders: Map<String, String> = emptyMap()
    )

    private class MiniHttpServer(
        private val handler: (HttpReq) -> HttpReply
    ) : AutoCloseable {
        private val serverSocket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        private val running = AtomicBoolean(true)

        val baseUrl: String get() = "http://127.0.0.1:${serverSocket.localPort}"

        init {
            thread(isDaemon = true, name = "mini-http-${serverSocket.localPort}") {
                while (running.get()) {
                    val socket = runCatching { serverSocket.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) {
                        socket.use { s ->
                            runCatching {
                                val reader = BufferedReader(InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8))
                                val requestLine = reader.readLine() ?: return@runCatching
                                val parts = requestLine.split(" ")
                                val method = parts.getOrNull(0) ?: "GET"
                                val path = parts.getOrNull(1) ?: "/"
                                val headers = mutableMapOf<String, String>()
                                while (true) {
                                    val line = reader.readLine() ?: break
                                    if (line.isEmpty()) break
                                    val idx = line.indexOf(':')
                                    if (idx > 0) {
                                        headers[line.substring(0, idx).trim().lowercase()] =
                                            line.substring(idx + 1).trim()
                                    }
                                }
                                val reply = handler(HttpReq(method, path, headers))
                                val statusText = when (reply.status) {
                                    200 -> "OK"
                                    206 -> "Partial Content"
                                    401 -> "Unauthorized"
                                    404 -> "Not Found"
                                    else -> "Error"
                                }
                                val out = ByteArrayOutputStream()
                                val headerBlock = buildString {
                                    append("HTTP/1.1 ${reply.status} $statusText\r\n")
                                    append("Content-Type: ${reply.contentType}\r\n")
                                    append("Content-Length: ${reply.body.size}\r\n")
                                    append("Connection: close\r\n")
                                    reply.extraHeaders.forEach { (k, v) -> append("$k: $v\r\n") }
                                    append("\r\n")
                                }
                                out.write(headerBlock.toByteArray(StandardCharsets.UTF_8))
                                out.write(reply.body)
                                s.getOutputStream().write(out.toByteArray())
                                s.getOutputStream().flush()
                            }
                        }
                    }
                }
            }
        }

        override fun close() {
            running.set(false)
            runCatching { serverSocket.close() }
        }
    }

    private fun startMiniServer(handler: (HttpReq) -> HttpReply): MiniHttpServer {
        return MiniHttpServer(handler).also { serversToClose.add(it) }
    }
}
