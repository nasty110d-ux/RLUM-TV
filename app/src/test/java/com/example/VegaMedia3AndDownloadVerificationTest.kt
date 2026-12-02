package com.example

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import com.example.data.download.DownloadRepository
import com.example.data.local.AppDatabase
import com.example.data.local.OfflineDownloadEntity
import com.example.data.local.OfflineLibraryRepository
import com.example.data.playback.EmbedStreamExtractor
import com.example.data.playback.HlsManifestParser
import com.example.data.playback.NxshaProvider
import com.example.data.playback.ResilientOkHttpDataSource
import com.example.domain.provider.ProviderOrchestrator
import com.example.model.DownloadOption
import com.example.model.DownloadState
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.StreamProviderType
import com.example.service.DownloadWorker
import com.example.vega.InMemoryVegaKvStorage
import com.example.vega.VegaDirectLinkItem
import com.example.vega.VegaEngineService
import com.example.vega.VegaJsRuntime
import com.example.vega.VegaLinkGroup
import com.example.vega.VegaMeta
import com.example.vega.VegaProviderManifestEntry
import com.example.vega.VegaProviderPreferences
import com.example.vega.VegaProviderSwitchState
import com.example.vega.VegaUsageMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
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
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Deterministic Robolectric + Loopback verification suite proving:
 * - Requirement 2: Real Media3 (`ExoPlayer` + `ResilientOkHttpDataSource`) playback wiring with
 *   custom headers/cookies, real `DownloadWorker` transfer with Pause/Resume (HTTP 206), Retry after
 *   transient 503 failure, and safe rejection of unsupported formats.
 * - Requirement 3: Clean Nxsha + Vega coexistence (disabling Vega or Vega crashes leave Nxsha
 *   intact; strict dual ON/OFF switches prevent fallback).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VegaMedia3AndDownloadVerificationTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private val serversToClose = mutableListOf<LoopbackHttpServer>()

    private val sampleMovie = MediaItem(
        id = "tt1375666",
        imdbId = "tt1375666",
        tmdbId = "27205",
        mediaType = MediaType.MOVIE,
        title = "Inception",
        overview = "Dream-sharing heist film.",
        posterUrl = "",
        backdropUrl = "",
        rating = 8.8,
        releaseYear = "2010"
    )

    private val sampleSeries = MediaItem(
        id = "tt0903747",
        imdbId = "tt0903747",
        tmdbId = "1396",
        mediaType = MediaType.SERIES,
        title = "Breaking Bad",
        overview = "Chemistry teacher series.",
        posterUrl = "",
        backdropUrl = "",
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

    @OptIn(UnstableApi::class)
    @Test
    fun media3_opensVegaResolvedStreamThroughResilientOkHttpDataSource_withHeadersAndCookies() = runBlocking {
        val masterM3u8 = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="Hindi",LANGUAGE="hi",DEFAULT=YES,AUTOSELECT=YES
            #EXT-X-STREAM-INF:BANDWIDTH=1800000,RESOLUTION=1280x720,AUDIO="aud"
            variant_720p.m3u8
        """.trimIndent()
        val variantM3u8 = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:6
            #EXTINF:6.0,
            seg_000.ts
            #EXT-X-ENDLIST
        """.trimIndent()

        val observedReferers = CopyOnWriteArrayList<String>()
        val observedCookies = CopyOnWriteArrayList<String>()
        val server = startServer { req ->
            val ref = req.headers["referer"].orEmpty()
            val cookie = req.headers["cookie"].orEmpty()
            observedReferers.add(ref)
            observedCookies.add(cookie)
            if (ref != "https://vega-player.test/" || !cookie.contains("session_key=lumtv_ok")) {
                return@startServer HttpReply(403, "text/plain", "Forbidden".toByteArray())
            }
            when (req.path) {
                "/stream/master.m3u8" -> HttpReply(200, "application/vnd.apple.mpegurl", masterM3u8.toByteArray())
                "/stream/variant_720p.m3u8" -> HttpReply(200, "application/vnd.apple.mpegurl", variantM3u8.toByteArray())
                else -> HttpReply(404, "text/plain", ByteArray(0))
            }
        }

        val vegaJs = """
            exports.getStream = async function({ link }) {
              return [
                {
                  server: "VegaHLS",
                  link: "${server.baseUrl}/stream/master.m3u8",
                  type: "m3u8",
                  quality: "720p",
                  headers: {
                    "Referer": "https://vega-player.test/",
                    "Cookie": "session_key=lumtv_ok",
                    "User-Agent": "${EmbedStreamExtractor.DEFAULT_MOBILE_USER_AGENT}"
                  },
                  subtitles: [
                    { title: "English", language: "en", uri: "${server.baseUrl}/subs/en.vtt", type: "vtt" }
                  ]
                }
              ];
            };
        """.trimIndent()

        val service = VegaEngineService(jsRuntime = VegaJsRuntime())
        val bundle = service.resolveForStreaming(
            providerEntry = VegaProviderManifestEntry("VMovies", "vega"),
            switchState = VegaProviderSwitchState("vega", streamingEnabled = true, downloadingEnabled = true),
            scriptSource = vegaJs,
            meta = VegaMeta(
                title = "Inception",
                linkList = listOf(VegaLinkGroup(title = "Hindi 720p", directLinks = listOf(VegaDirectLinkItem("Play", "id_1"))))
            )
        ).getOrThrow()

        assertEquals(1, bundle.playbackServers.size)
        val resolvedServer = bundle.playbackServers.first()
        assertEquals(StreamProviderType.ADAPTIVE_HLS, resolvedServer.providerType)
        assertEquals("https://vega-player.test/", resolvedServer.headers["Referer"])
        assertEquals("session_key=lumtv_ok", resolvedServer.headers["Cookie"])

        // 1. Open through LUMTV's actual Media3 HttpDataSource (ResilientOkHttpDataSource)
        val httpFactory = ResilientOkHttpDataSource.Factory(initialHeaders = resolvedServer.headers)
        val dataSource = httpFactory.createDataSource()
        val fetchedPlaylist: String
        try {
            dataSource.open(DataSpec(Uri.parse(resolvedServer.streamUrl)))
            val out = ByteArrayOutputStream()
            val buf = ByteArray(1024)
            while (true) {
                val read = dataSource.read(buf, 0, buf.size)
                if (read <= 0) break
                out.write(buf, 0, read)
            }
            fetchedPlaylist = out.toString(StandardCharsets.UTF_8.name())
        } finally {
            runCatching { dataSource.close() }
        }

        assertTrue("Referer must be sent by ResilientOkHttpDataSource", observedReferers.contains("https://vega-player.test/"))
        assertTrue("Cookie must be sent by ResilientOkHttpDataSource", observedCookies.any { it.contains("session_key=lumtv_ok") })
        assertTrue(fetchedPlaylist.contains("#EXT-X-STREAM-INF"))

        val parsedManifest = HlsManifestParser.parseMasterPlaylist(resolvedServer.streamUrl, fetchedPlaylist)
        assertTrue(parsedManifest.availableResolutions.contains("720p"))
        assertTrue(parsedManifest.availableAudioLabels.contains("Hindi"))

        // 2. Wire into actual LUMTV ExoPlayer + DefaultMediaSourceFactory
        val mediaSourceFactory = DefaultMediaSourceFactory(DefaultDataSource.Factory(context, httpFactory))
        val exoMediaItem = ExoMediaItem.Builder()
            .setUri(resolvedServer.streamUrl)
            .setMimeType(MimeTypes.APPLICATION_M3U8)
            .build()
        val exoPlayer = ExoPlayer.Builder(context)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
        try {
            val mediaSource = mediaSourceFactory.createMediaSource(exoMediaItem)
            exoPlayer.setMediaSource(mediaSource)
            exoPlayer.prepare()
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertEquals(1, exoPlayer.mediaItemCount)
            assertEquals(resolvedServer.streamUrl, exoPlayer.currentMediaItem?.localConfiguration?.uri.toString())
        } finally {
            exoPlayer.release()
        }
    }

    @Test
    fun downloadWorker_downloadsPauseResumesAndRetriesVegaStream_andFailsSafelyOnUnsupportedFormats() = runBlocking {
        val fullPayload = ByteArray(96 * 1024) { idx -> ((idx * 17 + 5) and 0xFF).toByte() }
        val attemptCounter = AtomicInteger(0)
        val observedRanges = CopyOnWriteArrayList<String>()
        val observedCookies = CopyOnWriteArrayList<String>()

        val server = startServer { req ->
            val ref = req.headers["referer"].orEmpty()
            val cookie = req.headers["cookie"].orEmpty()
            observedCookies.add(cookie)
            if (ref != "https://vega-dl.test/" || !cookie.contains("dl_sess=tok42")) {
                return@startServer HttpReply(403, "text/plain", ByteArray(0))
            }
            val attempt = attemptCounter.incrementAndGet()
            // Simulate transient 503 on first request -> tests DownloadWorker failure + Retry path
            if (attempt == 1) {
                return@startServer HttpReply(503, "text/plain", "Upstream busy".toByteArray())
            }
            val rangeHeader = req.headers["range"]
            if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                observedRanges.add(rangeHeader)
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
                HttpReply(200, "video/mp4", fullPayload, mapOf("Accept-Ranges" to "bytes"))
            }
        }

        val vegaJs = """
            exports.getStream = async function({ isDownload }) {
              return [
                {
                  server: "VegaDirectMP4",
                  link: "${server.baseUrl}/dl/inception_hindi_720p.mp4",
                  type: "mp4",
                  quality: "720p",
                  headers: {
                    "Referer": "https://vega-dl.test/",
                    "Cookie": "dl_sess=tok42"
                  }
                },
                {
                  server: "VegaUnsupportedDash",
                  link: "${server.baseUrl}/dl/inception.mpd",
                  type: "dash",
                  quality: "1080p"
                },
                {
                  server: "VegaUnsupportedHtmlEmbed",
                  link: "https://embed.vega.test/watch/123",
                  type: "embed",
                  quality: "1080p"
                }
              ];
            };
        """.trimIndent()

        val service = VegaEngineService(jsRuntime = VegaJsRuntime())
        val dlBundle = service.resolveForDownloading(
            providerEntry = VegaProviderManifestEntry("VMovies", "vega"),
            switchState = VegaProviderSwitchState("vega", streamingEnabled = false, downloadingEnabled = true),
            scriptSource = vegaJs,
            meta = VegaMeta(
                title = "Inception",
                linkList = listOf(VegaLinkGroup(title = "Hindi 720p", directLinks = listOf(VegaDirectLinkItem("DL", "id_dl"))))
            )
        ).getOrThrow()

        // Unsupported DASH + HTML embed rejected safely
        assertEquals(1, dlBundle.downloadOptions.size)
        assertTrue(dlBundle.rejectedNotes.any { it.contains("DASH/non-downloadable") })
        assertTrue(dlBundle.rejectedNotes.any { it.contains("unsupported non-direct link") })

        val dao = db.offlineDownloadDao()
        val repo = DownloadRepository(context = context, daoOverride = dao)
        val outFile = File(context.cacheDir, "vega_dl_test_${System.currentTimeMillis()}.mp4")
        val partFile = File("${outFile.absolutePath}.part")
        val opt = dlBundle.downloadOptions.first()
        val headers = dlBundle.playbackServers.firstOrNull { it.streamUrl == opt.downloadUrl }?.headers
            ?: mapOf("Referer" to "https://vega-dl.test/", "Cookie" to "dl_sess=tok42")

        val downloadKey = "vega_vega_${sampleMovie.mediaKey}_hindi_720p"
        dao.upsert(
            OfflineDownloadEntity(
                downloadKey = downloadKey,
                mediaId = sampleMovie.id,
                mediaKey = sampleMovie.mediaKey,
                title = sampleMovie.title,
                mediaType = sampleMovie.mediaType.wireValue,
                posterUrl = "",
                backdropUrl = "",
                qualityLabel = "720P",
                providerName = opt.providerRepoName,
                providerId = opt.providerRepoId,
                sourceUrl = opt.downloadUrl,
                headersJson = DownloadWorker.encodeHeaders(headers),
                localFilePath = outFile.absolutePath,
                mimeType = "video/mp4",
                status = OfflineDownloadEntity.STATUS_QUEUED,
                bytesDownloaded = 0L,
                totalBytes = fullPayload.size.toLong()
            )
        )

        // Attempt 1 fails with HTTP 503 -> Room records STATUS_FAILED
        val failRes = DownloadWorker.executeDownloadTransfer(context, dao, downloadKey)
        assertEquals(ListenableWorker.Result.failure(), failRes)
        assertEquals(OfflineDownloadEntity.STATUS_FAILED, dao.getByKey(downloadKey)?.status)

        // Retry + Pause mid-transfer simulation: write first 32 KB .part and mark PAUSED via DownloadRepository
        repo.retryDownload(downloadKey)
        val pausedOffset = 32 * 1024
        partFile.writeBytes(fullPayload.copyOfRange(0, pausedOffset))
        dao.updateProgress(
            downloadKey = downloadKey,
            status = OfflineDownloadEntity.STATUS_DOWNLOADING,
            bytesDownloaded = pausedOffset.toLong(),
            totalBytes = fullPayload.size.toLong(),
            speedBytesPerSec = 1024L,
            etaSeconds = 5L,
            errorMessage = null
        )
        repo.pauseDownload(downloadKey)
        assertEquals(OfflineDownloadEntity.STATUS_PAUSED, dao.getByKey(downloadKey)?.status)

        // Resume via DownloadRepository + executeDownloadTransfer -> sends Range: bytes=32768- + Cookie/Referer
        repo.resumeDownload(downloadKey)
        assertEquals(OfflineDownloadEntity.STATUS_QUEUED, dao.getByKey(downloadKey)?.status)
        val okRes = DownloadWorker.executeDownloadTransfer(context, dao, downloadKey)
        assertEquals(ListenableWorker.Result.success(), okRes)

        assertTrue("Resume must send HTTP Range offset", observedRanges.contains("bytes=$pausedOffset-"))
        assertTrue("Cookie must be sent by DownloadWorker", observedCookies.any { it.contains("dl_sess=tok42") })
        assertTrue(outFile.exists())
        assertFalse(partFile.exists())
        assertArrayEquals(fullPayload, outFile.readBytes())
        assertEquals(OfflineDownloadEntity.STATUS_COMPLETED, dao.getByKey(downloadKey)?.status)
        assertTrue(OfflineLibraryRepository(dao).verifyFileIntegrity(downloadKey))

        // Safe failure on non-direct / unsupported option in DownloadRepository
        val rejectedOption = DownloadOption(
            resolutionCode = "1080p",
            resolutionLabel = "1080p",
            estimatedSizeLabel = "Stream Only",
            audioLabel = "Hindi",
            providerRepoId = "vega:vega",
            providerRepoName = "Vega",
            providerServerName = "Embed",
            downloadUrl = "https://embed.vega.test/watch/123",
            isDirectFile = false,
            isAuthorizedDirect = false
        )
        val rejectedRecord = repo.startOrSaveDownload(sampleMovie, rejectedOption)
        assertEquals(DownloadState.EXTERNAL_LINK, rejectedRecord.state)
        assertEquals(DownloadRepository.DOWNLOAD_UNAVAILABLE_MESSAGE, rejectedRecord.errorMessage)
    }

    @Test
    fun nxshaAndVegaCoexistence_isolatesFailuresAndEnforcesStrictDualSwitches() = runBlocking {
        val nxsha = NxshaProvider()
        val orchestrator = ProviderOrchestrator(nxshaProvider = nxsha)
        val vegaPrefs = VegaProviderPreferences(context)

        // 1. Disabling Vega completely does NOT affect Nxsha playback or downloads
        vegaPrefs.setVegaPocEnabled(false)
        vegaPrefs.setProviderSwitches("vega", streamingEnabled = false, downloadingEnabled = false)
        assertFalse(vegaPrefs.vegaPocEnabled.first())

        val nxshaMovie = orchestrator.resolvePlayback(sampleMovie).getOrThrow()
        assertTrue(nxshaMovie.servers.isNotEmpty())
        assertTrue(nxshaMovie.servers.all { it.repoId == NxshaProvider.PROVIDER_ID })

        val nxshaSeries = orchestrator.resolvePlayback(sampleSeries, seasonNumber = 1, episodeNumber = 1).getOrThrow()
        assertTrue(nxshaSeries.servers.first().streamUrl.contains("/embed/tv/"))

        val nxshaDownloads = nxsha.resolveDownloads(sampleMovie).getOrThrow()
        assertTrue(nxshaDownloads.isNotEmpty())

        // 2. Vega runtime failure (JS uncaught error) cannot break Nxsha
        val vegaService = VegaEngineService(jsRuntime = VegaJsRuntime(kvStorage = InMemoryVegaKvStorage()))
        val vegaMeta = VegaMeta(
            title = "Broken Item",
            linkList = listOf(VegaLinkGroup(title = "Hindi 720p", directLinks = listOf(VegaDirectLinkItem("Play", "x"))))
        )
        val brokenVegaResult = vegaService.resolveForStreaming(
            providerEntry = VegaProviderManifestEntry("BrokenVega", "broken"),
            switchState = VegaProviderSwitchState("broken", streamingEnabled = true, downloadingEnabled = true),
            scriptSource = "exports.getStream = async () => { throw new Error('Simulated Cloudflare/JS failure'); };",
            meta = vegaMeta
        )
        assertTrue(brokenVegaResult.isFailure)

        // Nxsha continues working cleanly immediately after Vega failure
        val nxshaAfterFailure = orchestrator.resolvePlayback(sampleMovie, forceRefresh = true).getOrThrow()
        assertTrue(nxshaAfterFailure.servers.isNotEmpty())

        // 3. Strict dual-switch isolation: streaming ON/downloading OFF vs streaming OFF/downloading ON
        val entries = listOf(
            VegaProviderManifestEntry("StreamOnly", "streamOnly"),
            VegaProviderManifestEntry("DownloadOnly", "dlOnly")
        )
        val switches = mapOf(
            "streamOnly" to VegaProviderSwitchState("streamOnly", streamingEnabled = true, downloadingEnabled = false),
            "dlOnly" to VegaProviderSwitchState("dlOnly", streamingEnabled = false, downloadingEnabled = true)
        )
        assertEquals(
            listOf("streamOnly"),
            vegaService.filterEnabledProviders(entries, switches, VegaUsageMode.STREAMING).map { it.value }
        )
        assertEquals(
            listOf("dlOnly"),
            vegaService.filterEnabledProviders(entries, switches, VegaUsageMode.DOWNLOADING).map { it.value }
        )

        val validVegaJs = """
            exports.getStream = async () => [
              { server: "OK", link: "https://cdn.vega.test/ok.mp4", type: "mp4", quality: "720p" }
            ];
        """.trimIndent()

        // StreamOnly provider CAN stream, MUST FAIL download (no fallback)
        assertTrue(
            vegaService.resolveForStreaming(entries[0], switches.getValue("streamOnly"), validVegaJs, vegaMeta).isSuccess
        )
        assertTrue(
            vegaService.resolveForDownloading(entries[0], switches.getValue("streamOnly"), validVegaJs, vegaMeta).isFailure
        )

        // DownloadOnly provider MUST FAIL streaming, CAN download (no fallback)
        assertTrue(
            vegaService.resolveForStreaming(entries[1], switches.getValue("dlOnly"), validVegaJs, vegaMeta).isFailure
        )
        assertTrue(
            vegaService.resolveForDownloading(entries[1], switches.getValue("dlOnly"), validVegaJs, vegaMeta).isSuccess
        )
    }

    @Test
    fun vegaProviderRepository_andCentralProviderManager_respectMasterAndDualSwitches_andPropagateDownloadHeaders() = runBlocking {
        val server = startServer { req ->
            when (req.path) {
                "/manifest.json" -> {
                    val json = """
                        [
                          {"display_name":"MockVegaA","value":"mockA","version":"1.0","type":"global","disabled":false},
                          {"display_name":"MockVegaB","value":"mockB","version":"1.0","type":"global","disabled":false}
                        ]
                    """.trimIndent()
                    HttpReply(200, "application/json", json.toByteArray())
                }
                "/dist/mockA/posts.js", "/dist/mockB/posts.js" -> {
                    val js = """
                        exports.getSearchPosts = async function({ searchQuery }) {
                          return [{ title: searchQuery + " (2010) Hindi Dual Audio", link: "https://vega.test/item/1", image: "" }];
                        };
                    """.trimIndent()
                    HttpReply(200, "application/javascript", js.toByteArray())
                }
                "/dist/mockA/meta.js", "/dist/mockB/meta.js" -> {
                    val js = """
                        exports.getMeta = async function({ link }) {
                          return {
                            title: "Inception",
                            type: "movie",
                            linkList: [
                              {
                                title: "Hindi Dual Audio 720p",
                                directLinks: [{ title: "720p", link: "https://vega.test/stream/1" }]
                              }
                            ]
                          };
                        };
                    """.trimIndent()
                    HttpReply(200, "application/javascript", js.toByteArray())
                }
                "/dist/mockA/stream.js" -> {
                    val js = """
                        exports.getStream = async function({ isDownload }) {
                          return [{
                            server: "MockAServer",
                            link: "https://cdn.vega.test/mockA_720p.mp4",
                            type: "mp4",
                            quality: "720p",
                            headers: { "Referer": "https://mocka.vega.test/", "Cookie": "a_tok=1" }
                          }];
                        };
                    """.trimIndent()
                    HttpReply(200, "application/javascript", js.toByteArray())
                }
                "/dist/mockB/stream.js" -> {
                    val js = """
                        exports.getStream = async function({ isDownload }) {
                          return [{
                            server: "MockBServer",
                            link: "https://cdn.vega.test/mockB_1080p.mp4",
                            type: "mp4",
                            quality: "1080p",
                            headers: { "Referer": "https://mockb.vega.test/", "Cookie": "b_tok=2" }
                          }];
                        };
                    """.trimIndent()
                    HttpReply(200, "application/javascript", js.toByteArray())
                }
                else -> HttpReply(404, "text/plain", ByteArray(0))
            }
        }

        val prefs = VegaProviderPreferences(context)
        val vegaRepo = com.example.vega.VegaProviderRepository(
            context = context,
            preferences = prefs,
            rawDistBaseUrl = server.baseUrl
        )
        vegaRepo.syncManifest().getOrThrow()

        // Configure MockA: Streaming ON, Downloading OFF
        // Configure MockB: Streaming OFF, Downloading ON
        prefs.setProviderSwitches("mockA", streamingEnabled = true, downloadingEnabled = false)
        prefs.setProviderSwitches("mockB", streamingEnabled = false, downloadingEnabled = true)

        // 1. Master switch OFF -> zero Vega streams and zero Vega downloads
        prefs.setVegaMasterEnabled(false)
        assertTrue(vegaRepo.resolveStreamingForMedia(sampleMovie).isEmpty())
        assertTrue(vegaRepo.resolveDownloadsForMedia(sampleMovie).isEmpty())

        // 2. Master switch ON -> Streaming uses ONLY MockA; Downloading uses ONLY MockB
        prefs.setVegaMasterEnabled(true)
        val streamBundles = vegaRepo.resolveStreamingForMedia(sampleMovie)
        assertEquals(1, streamBundles.size)
        assertEquals("mockA", streamBundles.first().providerId)
        assertEquals("https://cdn.vega.test/mockA_720p.mp4", streamBundles.first().playbackServers.first().streamUrl)

        val dlOptions = vegaRepo.resolveDownloadsForMedia(sampleMovie)
        assertEquals(1, dlOptions.size)
        assertEquals("vega:mockB", dlOptions.first().providerRepoId)
        assertEquals("https://mockb.vega.test/", dlOptions.first().headers["Referer"])
        assertEquals("b_tok=2", dlOptions.first().headers["Cookie"])

        // 3. Strict Engine Exclusivity: When Vega is ON, Nxsha MUST stay completely disabled
        val central = com.example.data.playback.CentralProviderManager(
            providerOrchestrator = ProviderOrchestrator(nxshaProvider = NxshaProvider()),
            vegaProviderRepository = vegaRepo
        )
        assertTrue(vegaRepo.isVegaEffectivelyActiveOnce())
        val vegaOnlyServers = central.resolveCandidatesAsync(sampleMovie)
        assertTrue(vegaOnlyServers.any { it.repoId == "vega:mockA" })
        assertFalse(
            "Nxsha MUST be disabled whenever Vega providers are active",
            vegaOnlyServers.any { it.repoId == NxshaProvider.PROVIDER_ID }
        )
        assertFalse(vegaOnlyServers.any { it.repoId == "vega:mockB" })

        // 3b. Turning Vega Master OFF disables Vega, re-enables Nxsha (streaming-only), and remembers individual switches
        vegaRepo.setVegaMasterEnabled(false)
        assertFalse(vegaRepo.isVegaEffectivelyActiveOnce())
        val nxshaOnlyServers = central.resolveCandidatesAsync(sampleMovie)
        assertTrue(nxshaOnlyServers.any { it.repoId == NxshaProvider.PROVIDER_ID })
        assertFalse(nxshaOnlyServers.any { it.repoId.startsWith("vega:") })
        val nxshaPreStream = central.inspectPreStreamTracks(media = sampleMovie)
        assertTrue(
            "Nxsha must remain strictly streaming-only with zero download options",
            nxshaPreStream.resolvedDownloadOptions.isEmpty()
        )

        // 3c. Turning Vega Master back ON restores saved switches and disables Nxsha again
        vegaRepo.setVegaMasterEnabled(true)
        assertTrue(vegaRepo.isVegaEffectivelyActiveOnce())
        val restoredVegaServers = central.resolveCandidatesAsync(sampleMovie)
        assertTrue(restoredVegaServers.any { it.repoId == "vega:mockA" })
        assertFalse(restoredVegaServers.any { it.repoId == NxshaProvider.PROVIDER_ID })

        // 4. DownloadRepository.startOrSaveDownload persists Vega headers into OfflineDownloadEntity
        val dao = db.offlineDownloadDao()
        val dlRepo = DownloadRepository(context = context, daoOverride = dao)
        val record = dlRepo.startOrSaveDownload(sampleMovie, dlOptions.first())
        val savedEntity = dao.getByKey(record.id)
        assertNotNull(savedEntity)
        val decodedHeaders = DownloadWorker.decodeHeaders(savedEntity!!.headersJson)
        assertEquals("https://mockb.vega.test/", decodedHeaders["Referer"])
        assertEquals("b_tok=2", decodedHeaders["Cookie"])

        // 5. Verify Disable All turns Vega Master OFF (re-enabling Nxsha), and Enable All turns Vega ON (disabling Nxsha)
        vegaRepo.disableAllProviders()
        assertFalse(prefs.vegaMasterEnabled.first())
        assertFalse(vegaRepo.isVegaEffectivelyActiveOnce())
        assertTrue(prefs.providerSwitches.first().values.none { it.isEnabled })
        assertTrue(vegaRepo.searchAcrossEnabledProviders("Inception").isEmpty())
        val backToNxsha = central.resolveCandidatesAsync(sampleMovie)
        assertTrue(backToNxsha.any { it.repoId == NxshaProvider.PROVIDER_ID })
        assertFalse(backToNxsha.any { it.repoId.startsWith("vega:") })

        vegaRepo.enableAllCompatibleProviders()
        assertTrue(prefs.vegaMasterEnabled.first())
        assertTrue(vegaRepo.isVegaEffectivelyActiveOnce())
        val searchResults = vegaRepo.searchAcrossEnabledProviders("Inception")
        assertTrue(searchResults.isNotEmpty())
        assertTrue(searchResults.first().title.contains("Inception", ignoreCase = true))

        // 6. Verify Pre-Stream Track Inspection under Vega gathers Vega metadata & downloads with zero Nxsha leakage
        val preStream = central.inspectPreStreamTracks(
            media = sampleMovie,
            preferredAudioLang = "hi",
            preferredQuality = "720p"
        )
        assertTrue(preStream.resolvedDirectServers.isNotEmpty())
        assertFalse(preStream.resolvedDirectServers.any { it.repoId == NxshaProvider.PROVIDER_ID })
        assertTrue(preStream.availableQualityOptions.map { it.first }.containsAll(listOf("720p", "1080p")))
        assertTrue(preStream.availableAudioOptions.any { it.second.contains("Hindi", ignoreCase = true) })
        assertTrue(preStream.resolvedDownloadOptions.isNotEmpty())
        assertTrue(preStream.resolvedDownloadOptions.none { it.providerRepoId.equals("nxsha", ignoreCase = true) || it.isNxshaInPlayerDownload })

        // 7. Turning OFF each remaining provider automatically turns Vega Master OFF and re-enables Nxsha
        vegaRepo.setProviderEnabled("mockA", false)
        assertTrue("Still active while mockB is ON", vegaRepo.isVegaEffectivelyActiveOnce())
        vegaRepo.setProviderEnabled("mockB", false)
        assertFalse("Turning off the last active Vega provider must deactivate Vega", vegaRepo.isVegaEffectivelyActiveOnce())
        assertFalse(prefs.vegaMasterEnabled.first())
        val finalNxshaServers = central.resolveCandidatesAsync(sampleMovie)
        assertTrue(finalNxshaServers.any { it.repoId == NxshaProvider.PROVIDER_ID })
        assertFalse(finalNxshaServers.any { it.repoId.startsWith("vega:") })
    }

    @Test
    fun centralProviderManager_ranksPreferredAudioFirstThenTargetResolution() {
        val central = com.example.data.playback.CentralProviderManager()
        val hindi720 = com.example.model.PlaybackServer(
            id = "srv_hi_720",
            name = "Vega Hindi 720p",
            qualityBadge = "720p",
            providerType = StreamProviderType.DIRECT_MP4,
            streamUrl = "https://cdn.test/hi_720.mp4",
            resolutionLabel = "720p",
            audioPriorityLabel = "Hindi",
            supportedLanguages = listOf("Hindi"),
            repoId = "vega:mockA"
        )
        val english1080 = com.example.model.PlaybackServer(
            id = "srv_en_1080",
            name = "Vega English 1080p",
            qualityBadge = "1080p",
            providerType = StreamProviderType.DIRECT_MP4,
            streamUrl = "https://cdn.test/en_1080.mp4",
            resolutionLabel = "1080p",
            audioPriorityLabel = "English",
            supportedLanguages = listOf("English"),
            repoId = "vega:mockB"
        )
        val english720 = english1080.copy(
            id = "srv_en_720",
            name = "Vega English 720p",
            qualityBadge = "720p",
            streamUrl = "https://cdn.test/en_720.mp4",
            resolutionLabel = "720p"
        )

        val rankedForEnglish1080 = central.rankCompatibleSources(
            servers = listOf(hindi720, english720, english1080),
            probesById = emptyMap(),
            requestedAudioLang = "en",
            targetResolutionCode = "1080p"
        )
        assertEquals("srv_en_1080", rankedForEnglish1080.first().id)
        assertEquals("srv_en_720", rankedForEnglish1080[1].id)
        assertEquals("srv_hi_720", rankedForEnglish1080[2].id)

        val rankedForHindi720 = central.rankCompatibleSources(
            servers = listOf(english1080, english720, hindi720),
            probesById = emptyMap(),
            requestedAudioLang = "hi",
            targetResolutionCode = "720p"
        )
        assertEquals("srv_hi_720", rankedForHindi720.first().id)
    }

    private data class HttpReq(val method: String, val path: String, val headers: Map<String, String>)
    private data class HttpReply(
        val status: Int,
        val contentType: String,
        val body: ByteArray,
        val extraHeaders: Map<String, String> = emptyMap()
    )

    private class LoopbackHttpServer(
        private val handler: (HttpReq) -> HttpReply
    ) : AutoCloseable {
        private val serverSocket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        private val running = AtomicBoolean(true)
        val baseUrl: String get() = "http://127.0.0.1:${serverSocket.localPort}"

        init {
            thread(isDaemon = true, name = "vega-media3-loopback-${serverSocket.localPort}") {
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
                                        headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                                    }
                                }
                                val reply = handler(HttpReq(method, path, headers))
                                val statusText = when (reply.status) {
                                    200 -> "OK"
                                    206 -> "Partial Content"
                                    403 -> "Forbidden"
                                    503 -> "Service Unavailable"
                                    else -> "Not Found"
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

    private fun startServer(handler: (HttpReq) -> HttpReply): LoopbackHttpServer {
        return LoopbackHttpServer(handler).also { serversToClose.add(it) }
    }
}
