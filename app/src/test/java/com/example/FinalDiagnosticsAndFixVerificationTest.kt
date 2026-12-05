package com.example

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.vega.CloudStreamSafeAdapterEngine
import com.example.vega.ProviderRepositoryType
import com.example.vega.UserRepositoryConfig
import com.example.vega.VegaJsRuntime
import com.example.vega.VegaProviderHealthTracker
import com.example.vega.VegaProviderManifestEntry
import com.example.vega.VegaProviderPreferences
import com.example.vega.VegaProviderRepository
import com.example.vega.VegaProviderSwitchState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FinalDiagnosticsAndFixVerificationTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        VegaProviderHealthTracker.shared.clearAll()
    }

    @Test
    fun vegaJsRuntime_base64BridgeWorksWithoutJavaUtilBase64() = runBlocking {
        val runtime = VegaJsRuntime(allowLoopbackForTests = true)
        val script = """
            exports.getPosts = async () => {
              const encoded = btoa("lumtv-api24-ok");
              const decoded = atob(encoded);
              return [{ title: encoded + "|" + decoded, link: "https://example.org/p/1", image: "" }];
            };
        """.trimIndent()

        val result = runtime.executeGetPosts(
            providerId = "api24test",
            scriptSource = script,
            filter = "",
            page = 1
        )
        assertTrue("QuickJS Base64 script should succeed: ${result.exceptionOrNull()}", result.isSuccess)
        val posts = result.getOrThrow()
        assertEquals(1, posts.size)
        assertEquals("bHVtdHYtYXBpMjQtb2s=|lumtv-api24-ok", posts.first().title)
    }

    @Test
    fun retryAfterParser_handlesIntegerAndHttpDatesWithoutJavaTimeApi26() {
        val nowMs = 1_760_000_000_000L // 2025-10-09T10:13:20Z
        assertEquals(120L, VegaProviderHealthTracker.parseRetryAfterSeconds("120", nowMs))
        assertEquals(1L, VegaProviderHealthTracker.parseRetryAfterSeconds("0", nowMs))
        assertNull(VegaProviderHealthTracker.parseRetryAfterSeconds("   ", nowMs))
        assertNull(VegaProviderHealthTracker.parseRetryAfterSeconds("not-a-date", nowMs))

        // Wed, 21 Oct 2026 07:28:00 GMT -> 1792567680000 ms
        val parsedFuture = VegaProviderHealthTracker.parseRetryAfterSeconds(
            "Wed, 21 Oct 2026 07:28:00 GMT",
            nowMs = 1_792_567_620_000L // 60 seconds earlier
        )
        assertEquals(60L, parsedFuture)
    }

    @Test
    fun parseOpenTabExtra_routesDownloadNotificationAndIgnoresUnknownTargets() {
        assertEquals(LumTvTab.DOWNLOADS, parseOpenTabExtra(Intent().putExtra("open_tab", "downloads")))
        assertEquals(LumTvTab.DOWNLOADS, parseOpenTabExtra(Intent().putExtra("open_tab", " DOWNLOADS ")))
        assertEquals(LumTvTab.WATCHLIST, parseOpenTabExtra(Intent().putExtra("open_tab", "watchlist")))
        assertEquals(LumTvTab.WATCHLIST, parseOpenTabExtra(Intent().putExtra("open_tab", "my_list")))
        assertEquals(LumTvTab.SEARCH, parseOpenTabExtra(Intent().putExtra("open_tab", "search")))
        assertEquals(LumTvTab.SETTINGS, parseOpenTabExtra(Intent().putExtra("open_tab", "settings")))
        assertEquals(LumTvTab.HOME, parseOpenTabExtra(Intent().putExtra("open_tab", "home")))
        assertNull(parseOpenTabExtra(Intent().putExtra("open_tab", "unknown_tab")))
        assertNull(parseOpenTabExtra(Intent()))
        assertNull(parseOpenTabExtra(null))
    }

    @Test
    fun cloudStreamAdapter_repairsSelectedProviderMirrorAndNeverPersistsBrokenMirrors() = runBlocking {
        val requestedHosts = CopyOnWriteArrayList<String>()
        val repairedPairs = CopyOnWriteArrayList<Pair<String, String>>()
        var allowSecondMirrorToWork = true

        val interceptorClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val host = req.url.host
                requestedHosts.add(host)
                val response = when {
                    host == "hianimez.to" && allowSecondMirrorToWork -> {
                        val html = """
                            <html><body>
                              <article class="post-card">
                                <a href="/watch/solo-leveling-123" title="Solo Leveling">
                                  <img src="/poster.jpg" />
                                  <h2>Solo Leveling</h2>
                                </a>
                              </article>
                            </body></html>
                        """.trimIndent()
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(html.toResponseBody("text/html".toMediaType()))
                            .build()
                    }
                    else -> {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(503)
                            .message("Service Unavailable")
                            .body("Just a moment...".toResponseBody("text/html".toMediaType()))
                            .build()
                    }
                }
                response
            }
            .build()

        val engine = CloudStreamSafeAdapterEngine(
            httpClient = interceptorClient,
            baseUrlLookup = { "https://hianime.to" },
            allowLoopbackForTests = true,
            onMirrorRepaired = { id, mirror -> repairedPairs.add(id to mirror) }
        )

        val entry = VegaProviderManifestEntry(
            displayName = "HiAnime CS",
            value = "cs_hianime",
            version = "1",
            type = "anime",
            sourceType = ProviderRepositoryType.CLOUDSTREAM,
            adapterKey = "hianime"
        )

        // 1. Primary mirror fails (503), second mirror succeeds -> verified mirror is persisted
        val repairedResult = engine.searchPosts(entry, query = "Solo Leveling", page = 1)
        assertTrue("Expected search to recover via candidate mirror", repairedResult.isSuccess)
        assertEquals("Solo Leveling", repairedResult.getOrThrow().first().title)
        assertTrue(repairedPairs.contains("cs_hianime" to "https://hianimez.to"))

        // 2. All candidate mirrors fail -> no broken mirror persisted
        repairedPairs.clear()
        allowSecondMirrorToWork = false
        val failedResult = engine.fetchHomePosts(entry, page = 1)
        assertTrue(failedResult.isFailure || failedResult.getOrNull().orEmpty().isEmpty())
        assertTrue("Broken candidate mirrors must never be persisted", repairedPairs.isEmpty())
    }

    @Test
    fun vegaRepository_mirrorAutoRepairRespectsSelectedProvidersAndRestoresOnTotalFailure() = runBlocking {
        val prefs = VegaProviderPreferences(context)
        prefs.setVegaMasterEnabled(true)

        val selectedEntry = VegaProviderManifestEntry(
            displayName = "HiAnime",
            value = "hianime",
            version = "1.0",
            type = "anime",
            adapterKey = "hianime"
        )
        val disabledEntry = VegaProviderManifestEntry(
            displayName = "Disabled Provider",
            value = "vega",
            version = "1.0",
            type = "india",
            adapterKey = "vega"
        )
        prefs.saveRepositories(
            listOf(
                UserRepositoryConfig(
                    id = "test_repo",
                    name = "Test Repo",
                    url = "https://example.org/manifest.json",
                    type = ProviderRepositoryType.VEGA,
                    providerCount = 2,
                    enabled = true
                )
            )
        )
        prefs.saveCachedManifest(listOf(selectedEntry, disabledEntry))
        prefs.saveBaseUrls(
            mapOf(
                "hianime" to "https://hianime.to",
                "vega" to "https://disabled.example.org"
            )
        )
        prefs.setBatchProviderSwitches(
            mapOf(
                "hianime" to VegaProviderSwitchState("hianime", streamingEnabled = true, downloadingEnabled = true),
                "vega" to VegaProviderSwitchState("vega", streamingEnabled = false, downloadingEnabled = false)
            )
        )

        val requestedUrls = CopyOnWriteArrayList<String>()
        var secondMirrorWorks = true
        val interceptorClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val urlStr = req.url.toString()
                requestedUrls.add(urlStr)
                when {
                    urlStr.contains("hianimez.to") && secondMirrorWorks -> {
                        val html = """
                            <html><body>
                              <article class="post-card">
                                <a href="/watch/naruto-77" title="Naruto">
                                  <img src="/naruto.jpg" />
                                  <h2>Naruto</h2>
                                </a>
                              </article>
                            </body></html>
                        """.trimIndent()
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(html.toResponseBody("text/html".toMediaType()))
                            .build()
                    }
                    else -> {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(503)
                            .message("Unavailable")
                            .body("Down".toResponseBody("text/html".toMediaType()))
                            .build()
                    }
                }
            }
            .build()

        val repo = VegaProviderRepository(
            context = context,
            preferences = prefs,
            httpClient = interceptorClient,
            rawDistBaseUrl = "http://127.0.0.1:1/raw",
            allowLoopbackForTests = true
        )

        // When primary fails and mirror hianimez.to works, repo repairs to hianimez.to and never touches disabled vega
        val cloudEngine = repo.cloudStreamEngine
        val csSelected = selectedEntry.copy(sourceType = ProviderRepositoryType.CLOUDSTREAM)
        val searchRes = cloudEngine.searchPosts(csSelected, query = "Naruto", page = 1)
        assertTrue(searchRes.isSuccess)
        assertEquals("Naruto", searchRes.getOrThrow().first().title)
        assertEquals("https://hianimez.to", prefs.baseUrls.first()["hianime"])
        assertTrue("Disabled provider must never be requested", requestedUrls.none { it.contains("disabled.example.org") })

        // Reset base URL and fail every mirror: originalBase must remain preserved
        prefs.saveBaseUrls(mapOf("hianime" to "https://hianime.to"))
        secondMirrorWorks = false
        val failedHome = cloudEngine.fetchHomePosts(csSelected, page = 1)
        assertTrue(failedHome.isFailure || failedHome.getOrNull().orEmpty().isEmpty())
        assertEquals("https://hianime.to", prefs.baseUrls.first()["hianime"])
    }
}
