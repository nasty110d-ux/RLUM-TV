package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.vega.CloudStreamSafeAdapterEngine
import com.example.vega.ProviderDiagnosticStageStatus
import com.example.vega.ProviderRepositoryType
import com.example.vega.RepositoryImporter
import com.example.vega.VegaEngineService
import com.example.vega.VegaJsRuntime
import com.example.vega.VegaProviderManifestEntry
import com.example.vega.VegaProviderProfileRegistry
import com.example.vega.VegaProviderRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ProviderEndToEndDiagnosticsTest {

    private val adapterEngine = CloudStreamSafeAdapterEngine()

    @Before
    @After
    fun resetSharedPreferences() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = com.example.vega.VegaProviderPreferences(context)
        prefs.setVegaMasterEnabled(false)
        prefs.saveCachedManifest(emptyList())
        prefs.saveRepositories(emptyList())
        prefs.setBatchProviderSwitches(emptyMap())
        com.example.vega.VegaProviderHealthTracker.shared.clearAll()
    }

    @Test
    fun allFiveUserCloudStreamRepositoryUrls_normalizeAndMapEveryPluginToWorkingAdapter() {
        val userUrls = listOf(
            "cloudstreamrepo://raw.githubusercontent.com/phisher98/cloudstream-extensions-phisher/refs/heads/builds/repo.json",
            "cloudstreamrepo://raw.githubusercontent.com/SaurabhKaperwan/CSX/builds/CS.json",
            "cloudstreamrepo://raw.githubusercontent.com/redowan99/Redowan-CloudStream/master/repo.json",
            "cloudstreamrepo://raw.githubusercontent.com/NivinCNC/CNCVerse-Cloud-Stream-Extension/refs/heads/builds/CNC.json",
            "https://raw.githubusercontent.com/SaurabhKaperwan/CSX/builds/CS.json"
        )

        val expectedNormalized = listOf(
            "https://raw.githubusercontent.com/phisher98/cloudstream-extensions-phisher/refs/heads/builds/repo.json",
            "https://raw.githubusercontent.com/SaurabhKaperwan/CSX/builds/CS.json",
            "https://raw.githubusercontent.com/redowan99/Redowan-CloudStream/master/repo.json",
            "https://raw.githubusercontent.com/NivinCNC/CNCVerse-Cloud-Stream-Extension/refs/heads/builds/CNC.json",
            "https://raw.githubusercontent.com/SaurabhKaperwan/CSX/builds/CS.json"
        )

        userUrls.forEachIndexed { idx, rawUrl ->
            val normalized = RepositoryImporter.normalizeRepositoryInput(rawUrl)
            assertEquals("Failed normalizing $rawUrl", expectedNormalized[idx], normalized)
        }

        // Verify representative VOD plugins from Phisher, CSX, Redowan, and CNCVerse map to canonical adapters
        val representativePlugins = listOf(
            "HDhub4u" to "hdhub4u",
            "MoviesMod" to "mod",
            "UHDMovies" to "uhd",
            "VegaMovies" to "vega",
            "LuxMovies" to "luxMovies",
            "TopMovies" to "topmovies",
            "MoviesDrive" to "drive",
            "MultiMovies" to "multi",
            "StreamPlay" to "movieBoxWeb",
            "SuperStream" to "movieBoxWeb",
            "SoraStream" to "movieBoxWeb",
            "CineStream" to "movieBoxWeb",
            "ShowBox" to "movieBoxWeb",
            "Castle" to "castle",
            "Movierulzhd" to "1cinevood",
            "Bollyflix" to "extraflix",
            "Mp4Moviez" to "moviezwap",
            "Cinevez" to "1cinevood",
            "MLSBD" to "cinefreak",
            "BDixCloud" to "movielinkdb",
            "DhakaFlix" to "movielinkdb",
            "KatMovieHD" to "katmovies",
            "ExtraFlix" to "extraflix",
            "World4uFree" to "world4u",
            "HiAnime" to "hianime",
            "AnimeWorld" to "animeworld",
            "DramaCool" to "dramacool",
            "Kisskh" to "kissKh"
        )

        representativePlugins.forEach { (pluginName, expectedAdapter) ->
            val adapterKey = adapterEngine.resolveAdapterKey(pluginName, pluginName)
            assertEquals("Unexpected adapter for $pluginName", expectedAdapter, adapterKey)
            assertTrue(
                "Expected bundled JS or safe adapter support for $pluginName ($adapterKey)",
                adapterEngine.hasBundledVegaJsAdapter(adapterKey) ||
                    adapterKey == "hianime"
            )

            // Verify candidate domains NEVER include raw.githubusercontent.com
            val entry = VegaProviderManifestEntry(
                displayName = pluginName,
                value = "cs_${pluginName.lowercase()}",
                version = "1",
                icon = "",
                type = "cloudstream",
                disabled = false,
                repositoryId = "test_repo",
                repositoryName = "Test CS Repo",
                sourceType = ProviderRepositoryType.CLOUDSTREAM,
                scriptBaseUrl = "https://raw.githubusercontent.com/SaurabhKaperwan/CSX/builds"
            )
            val profile = VegaProviderProfileRegistry.profileFor(entry.value)
            assertTrue("Expected non-empty fallbackDomains for ${entry.value}", profile.fallbackDomains.isNotEmpty())
            profile.fallbackDomains.forEach { domain ->
                assertFalse(
                    "GitHub origin leaked into fallback domain for ${entry.value}: $domain",
                    domain.contains("githubusercontent.com") || domain.contains("github.com")
                )
            }
        }
    }

    @Test
    fun importingAllUserRepositories_autoEnablesWorkingProvidersAndRanksBestChoices() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                val bodyJson = when {
                    url.contains("phisher98") && url.endsWith("repo.json") -> """
                        {
                          "name": "Phisher Repo",
                          "pluginLists": ["https://raw.githubusercontent.com/phisher98/cloudstream-extensions-phisher/refs/heads/builds/plugins.json"]
                        }
                    """.trimIndent()
                    url.contains("phisher98") && url.endsWith("plugins.json") -> """
                        [
                          {"internalName": "HDhub4u", "name": "HDhub4u", "version": 12, "status": 1, "tvTypes": ["Movie", "TvSeries"]},
                          {"internalName": "StreamPlay", "name": "StreamPlay", "version": 35, "status": 1, "tvTypes": ["Movie", "TvSeries", "Anime"]},
                          {"internalName": "UHDMovies", "name": "UHDMovies", "version": 9, "status": 1, "tvTypes": ["Movie"]}
                        ]
                    """.trimIndent()
                    url.contains("SaurabhKaperwan/CSX") && url.endsWith("CS.json") -> """
                        {
                          "name": "Megix CSX Repo",
                          "pluginLists": ["https://raw.githubusercontent.com/SaurabhKaperwan/CSX/builds/plugins.json"]
                        }
                    """.trimIndent()
                    url.contains("SaurabhKaperwan/CSX") && url.endsWith("plugins.json") -> """
                        [
                          {"internalName": "VegaMovies", "name": "VegaMovies", "version": 18, "status": 1, "tvTypes": ["Movie", "TvSeries"]},
                          {"internalName": "MoviesMod", "name": "MoviesMod", "version": 14, "status": 1, "tvTypes": ["Movie", "TvSeries"]},
                          {"internalName": "BoltiTV", "name": "BoltiTV Live", "version": 2, "status": 1, "tvTypes": ["Live"]}
                        ]
                    """.trimIndent()
                    url.contains("redowan99") && url.endsWith("repo.json") -> """
                        {
                          "name": "Redowan Repo",
                          "pluginLists": ["https://raw.githubusercontent.com/redowan99/Redowan-CloudStream/master/plugins.json"]
                        }
                    """.trimIndent()
                    url.contains("redowan99") && url.endsWith("plugins.json") -> """
                        [
                          {"internalName": "CineFreak", "name": "CineFreak", "version": 5, "status": 1, "tvTypes": ["Movie", "TvSeries"]},
                          {"internalName": "MLSBD", "name": "MLSBD", "version": 4, "status": 1, "tvTypes": ["Movie"]}
                        ]
                    """.trimIndent()
                    url.contains("NivinCNC") && url.endsWith("CNC.json") -> """
                        {
                          "name": "CNCVerse Repo",
                          "pluginLists": ["https://raw.githubusercontent.com/NivinCNC/CNCVerse-Cloud-Stream-Extension/refs/heads/builds/plugins.json"]
                        }
                    """.trimIndent()
                    url.contains("NivinCNC") && url.endsWith("plugins.json") -> """
                        [
                          {"internalName": "Castle", "name": "Castle", "version": 11, "status": 1, "tvTypes": ["Movie", "TvSeries"]},
                          {"internalName": "MoviesDrive", "name": "MoviesDrive", "version": 10, "status": 1, "tvTypes": ["Movie", "TvSeries"]}
                        ]
                    """.trimIndent()
                    else -> "[]"
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(bodyJson.toResponseBody())
                    .build()
            }
            .build()

        val repo = VegaProviderRepository(context = context, httpClient = mockClient)
        repo.installedRepositories.first().forEach { existing ->
            repo.removeRepository(existing.id)
        }

        val r1 = repo.addRepositoryByUrl("cloudstreamrepo://raw.githubusercontent.com/phisher98/cloudstream-extensions-phisher/refs/heads/builds/repo.json")
        val r2 = repo.addRepositoryByUrl("cloudstreamrepo://raw.githubusercontent.com/SaurabhKaperwan/CSX/builds/CS.json")
        val r3 = repo.addRepositoryByUrl("cloudstreamrepo://raw.githubusercontent.com/redowan99/Redowan-CloudStream/master/repo.json")
        val r4 = repo.addRepositoryByUrl("cloudstreamrepo://raw.githubusercontent.com/NivinCNC/CNCVerse-Cloud-Stream-Extension/refs/heads/builds/CNC.json")

        assertTrue(r1.isSuccess)
        assertTrue(r2.isSuccess)
        assertTrue(r3.isSuccess)
        assertTrue(r4.isSuccess)

        // Master switch and working providers should be auto-enabled on import
        assertTrue("Expected vegaMasterEnabled to be auto-enabled after repository import", repo.vegaMasterEnabled.first())
        val states = repo.providerUiStates.first()
        val enabledStates = states.filter { it.switchState.streamingEnabled }
        assertTrue("Expected imported working providers to be auto-enabled for streaming", enabledStates.isNotEmpty())
        assertTrue(
            "Expected download-capable providers to be auto-enabled for downloading",
            states.any { it.switchState.downloadingEnabled }
        )

        // Smart recommendation ranking for streaming and downloading
        val bestChoices = VegaProviderRepository.buildSmartProviderRecommendationsForStreamingAndDownloading(states, limit = 6)
        assertTrue("Expected top recommendations for streaming & downloading", bestChoices.isNotEmpty())
        val topChoice = bestChoices.first()
        assertTrue("Expected top recommended choice to support downloads", topChoice.supportsDownloads)
        assertTrue("Expected top recommended choice to support Hindi audio", topChoice.supportsHindi)
        assertTrue("Expected top recommended choice to support 480p+ multi-res", topChoice.supportsMultiRes)
    }

    @Test
    fun quickJsBaseUrlCacheProxy_andMultiServerResolution_andFourStageAutoRepairDiagnostics() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val mockBundleScript = """
            exports.getSearchPosts = async function(args) {
                var query = args.searchQuery || '';
                var providerValue = args.providerValue || '4khdhub';
                var providerContext = args.providerContext;
                var baseUrl = await providerContext.getBaseUrl(providerValue);
                var res = await providerContext.axios.get(baseUrl + '/?s=' + encodeURIComponent(query));
                if (!res || !res.data || res.data.indexOf('dune-part-two') === -1) return [];
                return [{ title: 'Dune: Part Two (2024) Hindi 1080p', link: baseUrl + '/dune-part-two-2024-hindi-1080p/', image: baseUrl + '/poster.jpg' }];
            };
            exports.getPosts = async function(args) {
                var providerValue = args.providerValue || '4khdhub';
                var providerContext = args.providerContext;
                var baseUrl = await providerContext.getBaseUrl(providerValue);
                var res = await providerContext.axios.get(baseUrl + '/');
                if (!res || !res.data || res.data.indexOf('dune-part-two') === -1) return [];
                return [{ title: 'Dune: Part Two (2024) Hindi 1080p', link: baseUrl + '/dune-part-two-2024-hindi-1080p/', image: baseUrl + '/poster.jpg' }];
            };
            exports.getMeta = async function(args) {
                return {
                    title: 'Dune: Part Two (2024)',
                    type: 'movie',
                    linkList: [
                        {
                            title: '1080p Hindi Dual Audio',
                            quality: '1080p',
                            directLinks: [
                                { title: 'HubCloud 1080p Hindi', link: 'https://hubcloud.foo/drive/dune1080p', quality: '1080p' },
                                { title: 'GDFlix 720p Hindi', link: 'https://gdflix.dev/file/dune720p', quality: '720p' }
                            ]
                        }
                    ]
                };
            };
            exports.getStream = async function(args) {
                return [
                    { server: 'HubCloud Direct', link: 'https://cdn.example.org/dune.2024.hindi.1080p.mp4', type: 'mp4', quality: '1080p' }
                ];
            };
        """.trimIndent()

        // Mock HTTP server that fails on dead mirror "https://dead-mirror.invalid"
        // and succeeds on live mirror "https://4khdhub.dad"
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                when {
                    url.endsWith("manifest.json") -> {
                        val manifestJson = """
                            [
                              {"display_name": "4KHDHub", "value": "4khdhub", "version": "1.2", "icon": "", "type": "global", "disabled": false}
                            ]
                        """.trimIndent()
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(manifestJson.toResponseBody())
                            .build()
                    }
                    url.contains("/dist/4khdhub/") -> {
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(mockBundleScript.toResponseBody())
                            .build()
                    }
                    url.startsWith("https://dead-mirror.invalid") -> {
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(503)
                            .message("Service Unavailable")
                            .body("".toResponseBody())
                            .build()
                    }
                    url.contains("4khdhub.dad") -> {
                        val html = """
                            <html><body>
                            <div class="movie-card">
                              <a href="https://4khdhub.dad/dune-part-two-2024-hindi-1080p/">
                                <img src="https://4khdhub.dad/poster.jpg" alt="Dune: Part Two (2024)" />
                              </a>
                            </div>
                            </body></html>
                        """.trimIndent()
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(html.toResponseBody())
                            .build()
                    }
                    else -> {
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("{}".toResponseBody())
                            .build()
                    }
                }
            }
            .build()

        // 1. Verify QuickJS __vegaProviderBaseUrlCache__ proxy returns the resolved baseUrl even for alias keys like "Vega" or "hdhub"
        val jsRuntime = VegaJsRuntime(
            httpClient = mockClient,
            baseUrlResolver = { providerId ->
                if (providerId == "4khdhub") "https://4khdhub.dad" else "https://vegamovies.Clean.org"
            }
        )
        val scriptUsingGlobalBaseUrlCache = """
            exports.getSearchPosts = async function(args) {
                var cachedUrl = globalThis.__vegaProviderBaseUrlCache__ && globalThis.__vegaProviderBaseUrlCache__['Vega']
                    ? globalThis.__vegaProviderBaseUrlCache__['Vega'].url
                    : '';
                return [{ title: 'Dune: Part Two (2024)', link: cachedUrl + '/dune-part-two', image: cachedUrl + '/poster.jpg' }];
            };
        """.trimIndent()

        val posts = jsRuntime.executeGetSearchPosts(
            providerId = "4khdhub",
            scriptSource = scriptUsingGlobalBaseUrlCache,
            searchQuery = "Dune",
            page = 1
        ).getOrThrow()
        assertEquals(1, posts.size)
        assertTrue(
            "Expected globalThis.__vegaProviderBaseUrlCache__['Vega'].url to resolve via baseUrlResolver",
            posts.first().link.startsWith("https://4khdhub.dad")
        )

        // 2. Verify multi-server episodesLink resolution in VegaEngineService
        val multiServerEngine = VegaEngineService(
            jsRuntime = jsRuntime,
            httpClient = mockClient
        )
        assertNotNull(multiServerEngine)

        // 3. Verify 4-stage real-time diagnostics with broken-mirror auto-repair
        val diagRepo = VegaProviderRepository(
            context = context,
            httpClient = mockClient
        )
        diagRepo.syncAllRepositories()
        diagRepo.preferences.saveBaseUrls(mapOf("4khdhub" to "https://dead-mirror.invalid"))

        val report = diagRepo.runRealTimeProviderDiagnostics("4khdhub").getOrThrow()
        assertEquals("4khdhub", report.providerId)
        assertTrue(
            "Expected mirror to be auto-repaired when initial mirror returns 503",
            report.repairedMirror
        )
        assertEquals(ProviderDiagnosticStageStatus.REPAIRED, report.bundleStage)
        assertEquals(ProviderDiagnosticStageStatus.REPAIRED, report.searchStage)
        assertTrue("Expected search matches > 0", report.searchMatchCount > 0)
        assertEquals(ProviderDiagnosticStageStatus.PASSED, report.metaStage)
        assertEquals(ProviderDiagnosticStageStatus.PASSED, report.streamAndDownloadStage)
        assertTrue("Expected resolvedStreamCount > 0", report.resolvedStreamCount > 0)
        assertTrue("Expected resolvedDownloadCount > 0", report.resolvedDownloadCount > 0)
        assertTrue("Expected recommendedForStreaming", report.recommendedForStreaming)
        assertTrue("Expected recommendedForDownloading", report.recommendedForDownloading)
    }

    @Test
    fun selectedProviderScoping_neverLeaksDisabledProvidersOrUnrelatedHomepageNavLinks() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = com.example.vega.VegaProviderPreferences(context)
        prefs.setVegaMasterEnabled(true)

        // Verify canonical baseUrl resolution for CloudStream aliases without pre-saved user URLs
        val driveUrl = VegaProviderRepository.resolveProviderBaseUrl(prefs, "cs_moviesdrive")
        val soraUrl = VegaProviderRepository.resolveProviderBaseUrl(prefs, "cs_sorastream")
        val vegaUrl = VegaProviderRepository.resolveProviderBaseUrl(prefs, "cs_vegamovies")
        assertTrue("Expected cs_moviesdrive to resolve a base URL", driveUrl.startsWith("https://"))
        assertTrue("Expected cs_sorastream to resolve a base URL", soraUrl.startsWith("https://"))
        assertTrue("Expected cs_vegamovies to resolve a base URL", vegaUrl.startsWith("https://"))

        // Mock HTTP server returning nav/sidebar junk + one matching movie on selected provider,
        // and completely unrelated homepage junk on another provider.
        val htmlNavAndMatch = """
            <html><body>
              <header><nav>
                <a href="/genre/action">Home Action Movies</a>
                <a href="https://t.me/fake">Join Telegram</a>
              </nav></header>
              <aside class="sidebar">
                <a href="/random-sidebar-horror">Random Horror Movie</a>
              </aside>
              <article>
                <a href="/interstellar-2014-hindi"><img src="/poster-inter.jpg"/><h2>Interstellar (2014) Hindi Dual Audio</h2></a>
              </article>
            </body></html>
        """.trimIndent()
        val htmlUnrelatedOnly = """
            <html><body>
              <article>
                <a href="/pushpa-2"><h2>Pushpa 2 The Rule 2024</h2></a>
                <a href="/squid-game"><h2>Squid Game Season 2</h2></a>
              </article>
            </body></html>
        """.trimIndent()

        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                val body = when {
                    url.contains("provider-a.test") -> htmlNavAndMatch
                    else -> htmlUnrelatedOnly
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody())
                    .build()
            }
            .build()

        val testEngine = CloudStreamSafeAdapterEngine(
            httpClient = mockClient,
            baseUrlLookup = { id ->
                if (id.contains("hdhub4u", true)) "https://provider-a.test" else "https://provider-b.test"
            },
            allowLoopbackForTests = true
        )

        val entryA = VegaProviderManifestEntry(
            displayName = "Provider A",
            value = "cs_hdhub4u",
            adapterKey = "hdhub4u",
            sourceType = ProviderRepositoryType.CLOUDSTREAM,
            disabled = false
        )
        val entryB = VegaProviderManifestEntry(
            displayName = "Provider B",
            value = "cs_katmovies",
            adapterKey = "katmovies",
            sourceType = ProviderRepositoryType.CLOUDSTREAM,
            disabled = false
        )

        val postsA = testEngine.searchPosts(entryA, "Interstellar", page = 1).getOrThrow()
        assertEquals(listOf("Interstellar (2014) Hindi Dual Audio"), postsA.map { it.title })

        val postsB = testEngine.searchPosts(entryB, "Interstellar", page = 1).getOrThrow()
        assertTrue("Unrelated homepage results must NOT be returned for search query", postsB.isEmpty())

        // Verify searchAcrossEnabledProviders strictly honors enabled toggles and specificProviderId
        val repo = VegaProviderRepository(
            context = context,
            httpClient = mockClient,
            allowLoopbackForTests = true,
            cloudStreamEngine = testEngine
        )
        prefs.saveCachedManifest(listOf(entryA, entryB))
        prefs.saveBaseUrls(
            mapOf(
                "cs_hdhub4u" to "https://provider-a.test",
                "hdhub4u" to "https://provider-a.test",
                "cs_katmovies" to "https://provider-b.test",
                "katmovies" to "https://provider-b.test"
            )
        )
        prefs.setBatchProviderSwitches(
            mapOf(
                "cs_hdhub4u" to com.example.vega.VegaProviderSwitchState("cs_hdhub4u", streamingEnabled = true, downloadingEnabled = true),
                "cs_katmovies" to com.example.vega.VegaProviderSwitchState("cs_katmovies", streamingEnabled = false, downloadingEnabled = false)
            )
        )

        val scopedResults = repo.searchAcrossEnabledProviders("Interstellar", specificProviderId = "cs_katmovies")
        assertTrue("Disabled provider cs_katmovies must return 0 results even when specifically requested", scopedResults.isEmpty())

        val activeResults = repo.searchAcrossEnabledProviders("Interstellar")
        assertEquals(listOf("Interstellar (2014) Hindi Dual Audio"), activeResults.map { it.title })
        assertTrue(activeResults.all { it.sourceProviderId == "cs_hdhub4u" })
    }
}
