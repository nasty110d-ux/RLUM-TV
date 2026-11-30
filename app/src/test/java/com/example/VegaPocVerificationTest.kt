package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.vega.InMemoryVegaKvStorage
import com.example.vega.VegaEngineService
import com.example.vega.VegaJsRuntime
import com.example.vega.VegaLinkGroup
import com.example.vega.VegaDirectLinkItem
import com.example.vega.VegaMeta
import com.example.vega.VegaProviderManifestEntry
import com.example.vega.VegaProviderPreferences
import com.example.vega.VegaProviderSwitchState
import com.example.vega.VegaStream
import com.example.vega.VegaUsageMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VegaPocVerificationTest {

    @Test
    fun manifestParsing_andStrictDualSwitchIsolation_preventDisabledFallback() = runTest {
        val sampleManifest = """
            [
              {"display_name":"VMovies","value":"vega","version":"2.52","type":"global","disabled":false,"hasSettings":true},
              {"display_name":"MoviesDrive","value":"drive","version":"1.8","type":"global","disabled":false,"hasSettings":false},
              {"display_name":"MultiStream","value":"autoEmbed","version":"3.12","type":"global","disabled":false},
              {"display_name":"DisabledProvider","value":"broken","version":"1.0","type":"global","disabled":true},
              {"display_name":"BothOff","value":"muted","version":"1.0","type":"global","disabled":false}
            ]
        """.trimIndent()

        val entries = VegaEngineService.parseManifestJson(sampleManifest)
        assertEquals(5, entries.size)
        assertTrue(entries.first { it.value == "broken" }.disabled)

        val switches = mapOf(
            "vega" to VegaProviderSwitchState("vega", streamingEnabled = true, downloadingEnabled = false),
            "drive" to VegaProviderSwitchState("drive", streamingEnabled = false, downloadingEnabled = true),
            "autoEmbed" to VegaProviderSwitchState("autoEmbed", streamingEnabled = true, downloadingEnabled = true),
            "muted" to VegaProviderSwitchState("muted", streamingEnabled = false, downloadingEnabled = false),
            "broken" to VegaProviderSwitchState("broken", streamingEnabled = true, downloadingEnabled = true)
        )

        val service = VegaEngineService()
        val streamAllowed = service.filterEnabledProviders(entries, switches, VegaUsageMode.STREAMING)
            .map { it.value }
        val downloadAllowed = service.filterEnabledProviders(entries, switches, VegaUsageMode.DOWNLOADING)
            .map { it.value }

        assertEquals(listOf("vega", "autoEmbed"), streamAllowed)
        assertEquals(listOf("drive", "autoEmbed"), downloadAllowed)

        val dummyMeta = VegaMeta(
            title = "Sample",
            linkList = listOf(
                VegaLinkGroup(
                    title = "1080p Hindi Dual Audio",
                    directLinks = listOf(VegaDirectLinkItem("Watch", "https://cdn.example.test/item/1"))
                )
            )
        )
        // Strict guard: drive has streamingEnabled = false -> must fail, never fallback
        val streamBlocked = service.resolveForStreaming(
            providerEntry = entries.first { it.value == "drive" },
            switchState = switches.getValue("drive"),
            scriptSource = "exports.getStream = async () => [];",
            meta = dummyMeta
        )
        assertTrue(streamBlocked.isFailure)
        assertTrue(streamBlocked.exceptionOrNull()?.message?.contains("streaming switch is OFF") == true)

        // Strict guard: vega has downloadingEnabled = false -> must fail, never fallback
        val downloadBlocked = service.resolveForDownloading(
            providerEntry = entries.first { it.value == "vega" },
            switchState = switches.getValue("vega"),
            scriptSource = "exports.getStream = async () => [];",
            meta = dummyMeta
        )
        assertTrue(downloadBlocked.isFailure)
        assertTrue(downloadBlocked.exceptionOrNull()?.message?.contains("downloading switch is OFF") == true)
    }

    @Test
    fun quickJsSandbox_executesRealProviderContext_withCookiesCheerioKvStoreAndSecurityBoundary() = runTest {
        var observedCookieHeader = ""
        lateinit var server: LoopbackHttpServer
        server = LoopbackHttpServer { req ->
            when {
                req.path.endsWith("/auth-cookie") -> {
                    LoopbackReply(
                        status = 200,
                        contentType = "application/json",
                        body = """{"ok":true}""".toByteArray(StandardCharsets.UTF_8),
                        extraHeaders = mapOf("Set-Cookie" to "vega_sess=tok_98765; Path=/")
                    )
                }
                req.path.contains("/search?q=") -> {
                    observedCookieHeader = req.headers["cookie"].orEmpty()
                    val html = """
                        <html><body>
                          <div class="post-card">
                            <a href="${server.baseUrl}/movie/550" title="Fight Club Hindi">Fight Club (Hindi)</a>
                            <img src="https://img.vega.test/550.jpg" />
                          </div>
                        </body></html>
                    """.trimIndent()
                    LoopbackReply(
                        status = 200,
                        contentType = "text/html",
                        body = html.toByteArray(StandardCharsets.UTF_8)
                    )
                }
                req.path.endsWith("/movie/550") -> {
                    val encodedStream = "aHR0cHM6Ly9jZG4udmVnYS50ZXN0L3ZpZGVvLzU1MF83MjBwLm1wNA==" // https://cdn.vega.test/video/550_720p.mp4
                    val html = """
                        <html><body>
                          <h1>Fight Club</h1>
                          <p class="plot">An insomniac office worker forms an underground club.</p>
                          <div class="dl-row" data-token="$encodedStream">Hindi Dual Audio 720p</div>
                        </body></html>
                    """.trimIndent()
                    LoopbackReply(
                        status = 200,
                        contentType = "text/html",
                        body = html.toByteArray(StandardCharsets.UTF_8)
                    )
                }
                else -> {
                    LoopbackReply(
                        status = 404,
                        contentType = "text/plain",
                        body = ByteArray(0)
                    )
                }
            }
        }

        try {
        val client = VegaJsRuntime.defaultVegaOkHttpClient()
        val kv = InMemoryVegaKvStorage()
        val runtime = VegaJsRuntime(
            httpClient = client,
            kvStorage = kv,
            baseUrlResolver = { server.baseUrl }
        )

        val providerBundleJs = """
            exports.getSearchPosts = async function({ searchQuery, providerContext }) {
              const { axios, cheerio, kvStore, getBaseUrl } = providerContext;
              const baseUrl = await getBaseUrl("vega");
              await axios.get(baseUrl + "/auth-cookie");
              await kvStore.set("lastQuery", searchQuery);
              const res = await axios.get(baseUrl + "/search", { params: { q: searchQuery } });
              const $ = cheerio.load(res.data);
              const posts = [];
              $(".post-card").each((i, el) => {
                const a = $(el).find("a");
                const img = $(el).find("img").attr("src");
                posts.push({ title: a.text(), link: a.attr("href"), image: img });
              });
              return posts;
            };

            exports.getMeta = async function({ link, providerContext }) {
              const { axios, cheerio } = providerContext;
              const res = await axios.get(link);
              const $ = cheerio.load(res.data);
              const token = $(".dl-row:contains('Hindi Dual Audio')").attr("data-token");
              return {
                title: $("h1").text(),
                synopsis: $(".plot").text(),
                type: "movie",
                linkList: [
                  {
                    title: "Hindi Dual Audio 720p",
                    directLinks: [{ title: "Stream 720p", link: token }]
                  }
                ]
              };
            };

            exports.getStream = async function({ link, isDownload }) {
              const decodedUrl = atob(link);
              return [
                {
                  server: isDownload ? "VegaDirectDL" : "VegaStream",
                  link: decodedUrl,
                  type: "mp4",
                  quality: "720p",
                  headers: { Referer: "https://mock.vega.test/" },
                  subtitles: [{ title: "English", language: "en", uri: "https://cdn.vega.test/subs/550_en.vtt", type: "vtt" }]
                },
                {
                  server: "VegaLowRes",
                  link: "https://cdn.vega.test/video/550_360p.mp4",
                  type: "mp4",
                  quality: "360p"
                },
                {
                  server: "VegaDash",
                  link: "https://cdn.vega.test/video/550.mpd",
                  type: "dash",
                  quality: "1080p"
                },
                {
                  server: "VegaHtmlEmbed",
                  link: "https://embed.vega.test/player/550.html",
                  type: "embed",
                  quality: "1080p"
                }
              ];
            };
        """.trimIndent()

        // 1. Search executes axios + cookie jar + kvStore + getBaseUrl + cheerio inside QuickJS
        val posts = runtime.executeGetSearchPosts("vega", providerBundleJs, "Fight Club", 1).getOrThrow()
        assertEquals(1, posts.size)
        assertEquals("Fight Club (Hindi)", posts.first().title)
        assertEquals("${server.baseUrl}/movie/550", posts.first().link)
        assertTrue(observedCookieHeader.contains("vega_sess=tok_98765"))
        assertEquals("Fight Club", kv.getString("vega", "lastQuery"))

        // 2. Meta executes cheerio :contains() selector
        val meta = runtime.executeGetMeta("vega", providerBundleJs, posts.first().link).getOrThrow()
        assertEquals("Fight Club", meta.title)
        assertEquals(1, meta.linkList.size)

        // 3. Service streaming resolution enforces >=480p preference, forwards headers/subtitles, and drops HTML embed
        val service = VegaEngineService(jsRuntime = runtime, httpClient = client)
        val entry = VegaProviderManifestEntry(displayName = "VMovies", value = "vega")
        val sw = VegaProviderSwitchState("vega", streamingEnabled = true, downloadingEnabled = true)

        val streamBundle = service.resolveForStreaming(
            providerEntry = entry,
            switchState = sw,
            scriptSource = providerBundleJs,
            meta = meta,
            preferredAudioLang = "hi",
            preferredQuality = "480p"
        ).getOrThrow()

        // Media3 playable: 720p MP4, 1080p DASH, 360p MP4 (HTML embed rejected)
        assertEquals(3, streamBundle.playbackServers.size)
        assertEquals("720p", streamBundle.playbackServers.first().resolutionLabel)
        assertEquals("https://mock.vega.test/", streamBundle.playbackServers.first().headers["Referer"])
        assertEquals(1, streamBundle.subtitles.size)
        assertFalse(streamBundle.subtitles.first().isAudioTrack)
        assertTrue(streamBundle.rejectedNotes.any { it.contains("unsupported non-direct link") })

        // 4. Service download resolution allows MP4, safely rejects DASH .mpd & HTML embed
        val dlBundle = service.resolveForDownloading(
            providerEntry = entry,
            switchState = sw,
            scriptSource = providerBundleJs,
            meta = meta,
            preferredAudioLang = "hi",
            preferredQuality = "720p"
        ).getOrThrow()

        assertEquals(2, dlBundle.downloadOptions.size)
        assertEquals("https://cdn.vega.test/video/550_720p.mp4", dlBundle.downloadOptions.first().downloadUrl)
        assertTrue(dlBundle.rejectedNotes.any { it.contains("DASH/non-downloadable") })

        // 5. Security boundary check: non-HTTP URL blocked
        val blockedResult = runtime.executeGetMeta(
            providerId = "vega",
            scriptSource = "exports.getMeta = async ({ providerContext }) => providerContext.axios.get('file:///etc/passwd');",
            link = "unused"
        )
        assertTrue(blockedResult.isFailure)
        assertTrue(blockedResult.exceptionOrNull()?.message?.contains("Blocked non-HTTP URL") == true)
        } finally {
            server.close()
        }
    }

    @Test
    fun audioPriority_neverConfusesHindiSubtitlesWithHindiAudio_andFallsBackCleanly() {
        val groups = listOf(
            VegaLinkGroup(title = "Japanese 1080p Hindi Subtitles ESub"),
            VegaLinkGroup(title = "Original Korean 720p"),
            VegaLinkGroup(title = "English Dub 720p"),
            VegaLinkGroup(title = "Hindi Dual Audio 480p")
        )

        val hindiFirst = VegaEngineService.rankReleaseGroups(groups, preferredAudioLang = "hi")
        assertEquals("Hindi Dual Audio 480p", hindiFirst[0].first.title)
        assertEquals("Hindi", hindiFirst[0].second.label)
        assertEquals("English Dub 720p", hindiFirst[1].first.title)
        assertEquals("English", hindiFirst[1].second.label)

        // When Hindi audio is absent, Hindi Subtitled release must NOT masquerade as Hindi audio
        val noHindiGroups = listOf(
            VegaLinkGroup(title = "Japanese 1080p Hindi Sub"),
            VegaLinkGroup(title = "English Dub 720p")
        )
        val fallbackToEng = VegaEngineService.rankReleaseGroups(noHindiGroups, preferredAudioLang = "hi")
        assertEquals("English Dub 720p", fallbackToEng[0].first.title)
        assertEquals("English", fallbackToEng[0].second.label)
        assertEquals("Original Audio", fallbackToEng[1].second.label)
    }

    @Test
    fun vegaDataStore_persistsIndependentDualSwitchesAndIsolatedKvStore() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = VegaProviderPreferences(context)

        prefs.setVegaPocEnabled(true)
        prefs.setProviderSwitches("vega", streamingEnabled = true, downloadingEnabled = false)
        prefs.setProviderSwitches("drive", streamingEnabled = false, downloadingEnabled = true)
        prefs.setString("vega", "domain_cache", "https://vega-mirror.test")
        prefs.setString("drive", "domain_cache", "https://drive-mirror.test")

        assertTrue(prefs.vegaPocEnabled.first())
        val map = prefs.providerSwitches.first()
        assertEquals(true, map["vega"]?.streamingEnabled)
        assertEquals(false, map["vega"]?.downloadingEnabled)
        assertEquals(false, map["drive"]?.streamingEnabled)
        assertEquals(true, map["drive"]?.downloadingEnabled)

        assertEquals("https://vega-mirror.test", prefs.getString("vega", "domain_cache"))
        assertEquals("https://drive-mirror.test", prefs.getString("drive", "domain_cache"))
        prefs.deleteKey("vega", "domain_cache")
        assertNull(prefs.getString("vega", "domain_cache"))
        assertEquals("https://drive-mirror.test", prefs.getString("drive", "domain_cache"))
    }

    @Test
    fun liveVegaManifestProbe_reportsRealRepositoryAvailabilityWithoutFlakingOffline() = runTest {
        val shortClient = OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
        val service = VegaEngineService(httpClient = shortClient)
        val res = service.fetchLiveManifest()
        res.onSuccess { entries ->
            println("VEGA_LIVE_MANIFEST_OK total=${entries.size} enabled=${entries.count { !it.disabled }} disabled=${entries.count { it.disabled }} names=${entries.joinToString { "${it.value}(disabled=${it.disabled})" }}")
            assertTrue(entries.isNotEmpty())
        }.onFailure { err ->
            println("VEGA_LIVE_MANIFEST_UNAVAILABLE reason=${err.javaClass.simpleName}:${err.message}")
        }
    }

    private data class LoopbackReq(
        val method: String,
        val path: String,
        val headers: Map<String, String>
    )

    private data class LoopbackReply(
        val status: Int,
        val contentType: String,
        val body: ByteArray,
        val extraHeaders: Map<String, String> = emptyMap()
    )

    private class LoopbackHttpServer(
        private val handler: (LoopbackReq) -> LoopbackReply
    ) : AutoCloseable {
        private val serverSocket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        private val running = AtomicBoolean(true)

        val baseUrl: String get() = "http://127.0.0.1:${serverSocket.localPort}"

        init {
            thread(isDaemon = true, name = "vega-loopback-${serverSocket.localPort}") {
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
                                val reply = handler(LoopbackReq(method, path, headers))
                                val statusText = if (reply.status == 200) "OK" else "Not Found"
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
}
