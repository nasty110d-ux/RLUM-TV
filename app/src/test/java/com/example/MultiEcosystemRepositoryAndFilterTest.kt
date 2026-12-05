package com.example

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import androidx.test.core.app.ApplicationProvider
import com.example.model.DownloadOption
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.PlaybackServer
import com.example.model.StreamProviderType
import com.example.ui.screens.ManageProvidersScreen
import com.example.ui.theme.LumTvTheme
import com.example.vega.ProviderRepositoryType
import com.example.vega.ProviderSortOrder
import com.example.vega.RepositoryImporter
import com.example.vega.SmartAudioFilter
import com.example.vega.SmartContentFilterEngine
import com.example.vega.SmartContentFilterState
import com.example.vega.SmartQualityFilter
import com.example.vega.SmartSourceFilter
import com.example.vega.UserRepositoryConfig
import com.example.vega.VegaCompatibilityLevel
import com.example.vega.VegaProviderCompatibility
import com.example.vega.VegaProviderHealthTracker
import com.example.vega.VegaProviderManifestEntry
import com.example.vega.VegaProviderPreferences
import com.example.vega.VegaProviderRepository
import com.example.vega.VegaProviderRuntimeStatus
import com.example.vega.VegaProviderSwitchState
import com.example.vega.VegaProviderUiState
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MultiEcosystemRepositoryAndFilterTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        VegaProviderHealthTracker.shared.clearAll()
    }

    @Test
    fun repositoryImporter_normalizesCloudStreamAndVegaInputs() {
        assertEquals(
            "https://raw.githubusercontent.com/phisher98/cloudstream-extensions/builds/repo.json",
            RepositoryImporter.normalizeRepositoryInput(
                "cloudstreamrepo://raw.githubusercontent.com/phisher98/cloudstream-extensions/builds/repo.json"
            )
        )
        assertEquals(
            "https://raw.githubusercontent.com/Zenda-Cross/vega-providers/refs/heads/main",
            RepositoryImporter.normalizeRepositoryInput("Zenda-Cross/vega-providers")
        )
        assertEquals(
            "https://raw.githubusercontent.com/owner/repo/main/manifest.json",
            RepositoryImporter.normalizeRepositoryInput("https://github.com/owner/repo/blob/main/manifest.json")
        )
    }

    @Test
    fun repositoryImporter_importsBothCloudStreamRepoJsonAndVegaManifestJson() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val base = "http://127.0.0.1:$port"

        val csRepoJson = """
            {
              "name": "Phisher CloudStream",
              "description": "Multi-language CloudStream extensions",
              "pluginLists": ["$base/cs/plugins.json"]
            }
        """.trimIndent()
        val csPluginsJson = """
            [
              {
                "name": "HDHub4u CS",
                "internalName": "HDHub4u",
                "version": 4,
                "language": "hi",
                "status": 1,
                "tvTypes": ["Movie", "TvSeries"],
                "url": "$base/cs/HDHub4u.cs3"
              },
              {
                "name": "HiAnime CS",
                "internalName": "HiAnime",
                "version": 2,
                "language": "en",
                "status": 1,
                "tvTypes": ["Anime"],
                "url": "$base/cs/HiAnime.cs3"
              }
            ]
        """.trimIndent()
        val vegaManifestJson = """
            [
              {
                "display_name": "VegaMovies",
                "value": "vega",
                "version": "2.1",
                "type": "india",
                "disabled": false
              }
            ]
        """.trimIndent()
        val vegaUrlsJson = """{"vega": {"url": "https://vegamovies.example.org"}}"""

        server.createContext("/cs/repo.json") { ex ->
            val bytes = csRepoJson.toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/cs/plugins.json") { ex ->
            val bytes = csPluginsJson.toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/vega/manifest.json") { ex ->
            val bytes = vegaManifestJson.toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/vega/urls.json") { ex ->
            val bytes = vegaUrlsJson.toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()

        try {
            val importer = RepositoryImporter(allowLoopbackForTests = true)

            val csResult = importer.importRepository("$base/cs/repo.json")
            assertTrue("CloudStream repo import should succeed: ${csResult.exceptionOrNull()}", csResult.isSuccess)
            val csBundle = csResult.getOrThrow()
            assertEquals(ProviderRepositoryType.CLOUDSTREAM, csBundle.config.type)
            assertEquals("Phisher CloudStream", csBundle.config.name)
            assertEquals(2, csBundle.providers.size)
            assertTrue(csBundle.providers.all { it.isCloudStream && it.value.startsWith("cs_") })
            assertEquals("hdhub4u", csBundle.providers.first { it.value == "cs_hdhub4u" }.adapterKey)
            assertEquals("hianime", csBundle.providers.first { it.value == "cs_hianime" }.adapterKey)

            val vegaResult = importer.importRepository("$base/vega/manifest.json")
            assertTrue("Vega repo import should succeed: ${vegaResult.exceptionOrNull()}", vegaResult.isSuccess)
            val vegaBundle = vegaResult.getOrThrow()
            assertEquals(ProviderRepositoryType.VEGA, vegaBundle.config.type)
            assertEquals(1, vegaBundle.providers.size)
            assertEquals("vega", vegaBundle.providers.first().value)
            assertEquals("https://vegamovies.example.org", vegaBundle.syncedBaseUrls["vega"])

            // End-to-end persistence with CloudStream-only repository (no Vega repo required)
            val prefs = VegaProviderPreferences(context)
            val repo = VegaProviderRepository(
                context = context,
                preferences = prefs,
                repositoryImporter = importer,
                rawDistBaseUrl = "http://127.0.0.1:1/"
            )
            // With 0 repos installed, enabling master stays inactive safely
            repo.setVegaMasterEnabled(true)
            assertFalse(repo.isVegaEffectivelyActiveOnce())

            // Adding CloudStream-only repo and enabling master activates CloudStream providers cleanly
            val added = repo.addRepositoryByUrl("$base/cs/repo.json")
            assertTrue(added.isSuccess)
            repo.setVegaMasterEnabled(true)
            assertTrue(
                "CloudStream-only installation must activate cleanly without any Vega repo",
                repo.isVegaEffectivelyActiveOnce()
            )
            val repos = repo.installedRepositories.first()
            assertEquals(1, repos.size)
            assertEquals(ProviderRepositoryType.CLOUDSTREAM, repos.first().type)

            // Removing the CloudStream repo cleans up its providers and disables master cleanly
            repo.removeRepository(repos.first().id)
            assertTrue(repo.installedRepositories.first().isEmpty())
            assertFalse(repo.isVegaEffectivelyActiveOnce())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun smartContentFilterEngine_separatesVegaCloudStreamNxshaAndRanksHealthyFirst() {
        val vegaProvider = VegaProviderUiState(
            manifest = VegaProviderManifestEntry(
                displayName = "VegaMovies",
                value = "vega",
                version = "2.1",
                repositoryId = "repo_vega",
                repositoryName = "Vega Hub",
                sourceType = ProviderRepositoryType.VEGA
            ),
            switchState = VegaProviderSwitchState("vega", streamingEnabled = true, downloadingEnabled = true),
            compatibility = VegaProviderCompatibility(VegaCompatibilityLevel.WORKING, "Healthy", latencyMs = 240L, compositeScore = 800)
        )
        val coolingProvider = VegaProviderUiState(
            manifest = VegaProviderManifestEntry(
                displayName = "AlphaMod",
                value = "mod",
                version = "1.9",
                repositoryId = "repo_vega",
                repositoryName = "Vega Hub",
                sourceType = ProviderRepositoryType.VEGA
            ),
            switchState = VegaProviderSwitchState("mod", streamingEnabled = true, downloadingEnabled = true),
            compatibility = VegaProviderCompatibility(VegaCompatibilityLevel.WORKING, "HTTP 403", latencyMs = 100L, compositeScore = 900)
        )
        val csProvider = VegaProviderUiState(
            manifest = VegaProviderManifestEntry(
                displayName = "HDHub4u CS",
                value = "cs_hdhub4u",
                version = "4",
                repositoryId = "repo_cs",
                repositoryName = "Phisher CS",
                sourceType = ProviderRepositoryType.CLOUDSTREAM,
                adapterKey = "hdhub4u",
                languages = listOf("hi")
            ),
            switchState = VegaProviderSwitchState("cs_hdhub4u", streamingEnabled = true, downloadingEnabled = true),
            compatibility = VegaProviderCompatibility(VegaCompatibilityLevel.WORKING, "Healthy", latencyMs = 190L, compositeScore = 850)
        )

        val runtimeHealth = mapOf(
            "mod" to VegaProviderRuntimeStatus(
                providerId = "mod",
                isTemporarilyUnavailable = true,
                httpStatusCode = 403,
                reason = "Blocked",
                unavailableUntilMs = System.currentTimeMillis() + 60_000L
            )
        )

        // Healthy providers rank above cooling-down provider even if cooling provider has higher score/alphabetical rank
        val smartSorted = SmartContentFilterEngine.filterAndSortProviders(
            providers = listOf(coolingProvider, vegaProvider, csProvider),
            sortOrder = ProviderSortOrder.SMART_BEST,
            runtimeHealth = runtimeHealth
        )
        assertEquals("cs_hdhub4u", smartSorted[0].manifest.value)
        assertEquals("vega", smartSorted[1].manifest.value)
        assertEquals("mod", smartSorted[2].manifest.value)

        // CloudStream-only filter returns ONLY CloudStream providers
        val onlyCs = SmartContentFilterEngine.filterAndSortProviders(
            providers = listOf(coolingProvider, vegaProvider, csProvider),
            repoFilter = SmartSourceFilter.CLOUDSTREAM
        )
        assertEquals(listOf("cs_hdhub4u"), onlyCs.map { it.manifest.value })

        // Server & download source filtering distinguishes Vega vs CloudStream vs Nxsha
        val servers = listOf(
            PlaybackServer(
                id = "srv_vega",
                name = "Vega Direct 720p Hindi",
                qualityBadge = "720p",
                resolutionLabel = "720p",
                audioPriorityLabel = "Hindi",
                providerType = StreamProviderType.DIRECT_MP4,
                streamUrl = "https://cdn.vega.test/video.mp4",
                repoId = "vega:vega",
                providerGroup = "VegaMovies"
            ),
            PlaybackServer(
                id = "srv_cs",
                name = "HDHub4u CS 1080p Hindi",
                qualityBadge = "1080p",
                resolutionLabel = "1080p",
                audioPriorityLabel = "Hindi",
                providerType = StreamProviderType.ADAPTIVE_HLS,
                streamUrl = "https://cdn.cs.test/index.m3u8",
                repoId = "vega:cs_hdhub4u",
                providerGroup = "HDHub4u CS"
            ),
            PlaybackServer(
                id = "srv_nxsha",
                name = "Nxsha Auto",
                qualityBadge = "Auto",
                providerType = StreamProviderType.WEB_EMBED,
                streamUrl = "https://nxsha.space/embed/1",
                repoId = "nxsha",
                providerGroup = "Nxsha"
            )
        )
        assertEquals(
            listOf("srv_cs"),
            SmartContentFilterEngine.filterAndSortServers(
                servers = servers,
                filter = SmartContentFilterState(source = SmartSourceFilter.CLOUDSTREAM)
            ).map { it.id }
        )
        assertEquals(
            listOf("srv_vega"),
            SmartContentFilterEngine.filterAndSortServers(
                servers = servers,
                filter = SmartContentFilterState(source = SmartSourceFilter.VEGA)
            ).map { it.id }
        )

        // Download options filter by CloudStream & preferred quality
        val downloads = listOf(
            DownloadOption(
                resolutionCode = "720p",
                resolutionLabel = "720p Hindi MP4",
                estimatedSizeLabel = "900 MB",
                audioLabel = "Hindi",
                downloadUrl = "https://cdn.vega.test/movie720.mp4",
                mimeType = "video/mp4",
                isDirectFile = true,
                isAuthorizedDirect = true,
                providerRepoId = "vega:vega",
                providerRepoName = "VegaMovies",
                providerServerName = "Vega Direct 720p"
            ),
            DownloadOption(
                resolutionCode = "1080p",
                resolutionLabel = "1080p Hindi MP4",
                estimatedSizeLabel = "1.8 GB",
                audioLabel = "Hindi",
                downloadUrl = "https://cdn.cs.test/movie1080.mp4",
                mimeType = "video/mp4",
                isDirectFile = true,
                isAuthorizedDirect = true,
                providerRepoId = "vega:cs_hdhub4u",
                providerRepoName = "HDHub4u CS",
                providerServerName = "HDHub4u CS 1080p"
            )
        )
        val filteredDl = SmartContentFilterEngine.filterAndSortDownloadOptions(
            options = downloads,
            filter = SmartContentFilterState(
                audio = SmartAudioFilter.HINDI,
                quality = SmartQualityFilter.FHD_1080,
                source = SmartSourceFilter.CLOUDSTREAM
            )
        )
        assertEquals(1, filteredDl.size)
        assertEquals("vega:cs_hdhub4u", filteredDl.first().providerRepoId)

        // MediaItem filter cleanly separates CloudStream vs Vega items
        val items = listOf(
            MediaItem(
                id = "m1",
                mediaType = MediaType.MOVIE,
                title = "Dune 2024 Hindi 1080p",
                overview = "",
                posterUrl = "",
                backdropUrl = "",
                rating = 8.4,
                releaseYear = "2024",
                isHindiDubbed = true,
                sourceProviderId = "vega",
                sourceProviderName = "VegaMovies",
                sourceRepoType = "Vega"
            ),
            MediaItem(
                id = "m2",
                mediaType = MediaType.MOVIE,
                title = "Kalki 2024 Hindi 1080p",
                overview = "",
                posterUrl = "",
                backdropUrl = "",
                rating = 8.1,
                releaseYear = "2024",
                isHindiDubbed = true,
                sourceProviderId = "cs_hdhub4u",
                sourceProviderName = "HDHub4u CS",
                sourceRepoType = "CloudStream"
            )
        )
        val csOnlyItems = SmartContentFilterEngine.filterAndSortMediaItems(
            items = items,
            filter = SmartContentFilterState(source = SmartSourceFilter.CLOUDSTREAM)
        )
        assertEquals(listOf("m2"), csOnlyItems.map { it.id })
    }

    @Test
    @Config(sdk = [33], qualifiers = "w412dp-h915dp")
    fun manageProvidersScreen_displaysVegaAndCloudStreamReposFiltersAndAddDialog() {
        var syncedRepoId: String? = null
        var removedRepoId: String? = null
        var addedUrl: String? = null

        val repos = listOf(
            UserRepositoryConfig(
                id = "repo_cs_1",
                name = "Phisher CloudStream",
                url = "https://example.com/repo.json",
                type = ProviderRepositoryType.CLOUDSTREAM,
                providerCount = 1
            ),
            UserRepositoryConfig(
                id = "repo_vega_1",
                name = "Vega Community",
                url = "https://example.com/manifest.json",
                type = ProviderRepositoryType.VEGA,
                providerCount = 1
            )
        )
        val providers = listOf(
            VegaProviderUiState(
                manifest = VegaProviderManifestEntry(
                    displayName = "HDHub4u CS",
                    value = "cs_hdhub4u",
                    version = "4",
                    repositoryId = "repo_cs_1",
                    repositoryName = "Phisher CloudStream",
                    sourceType = ProviderRepositoryType.CLOUDSTREAM
                ),
                switchState = VegaProviderSwitchState("cs_hdhub4u", streamingEnabled = true, downloadingEnabled = true),
                compatibility = VegaProviderCompatibility(VegaCompatibilityLevel.WORKING, "Healthy")
            ),
            VegaProviderUiState(
                manifest = VegaProviderManifestEntry(
                    displayName = "VegaMovies",
                    value = "vega",
                    version = "2.1",
                    repositoryId = "repo_vega_1",
                    repositoryName = "Vega Community",
                    sourceType = ProviderRepositoryType.VEGA
                ),
                switchState = VegaProviderSwitchState("vega", streamingEnabled = true, downloadingEnabled = true),
                compatibility = VegaProviderCompatibility(VegaCompatibilityLevel.WORKING, "Healthy")
            )
        )

        composeRule.setContent {
            LumTvTheme {
                ManageProvidersScreen(
                    vegaEffectiveActive = true,
                    vegaProviders = providers,
                    installedRepositories = repos,
                    onAddRepository = { url, _, done ->
                        addedUrl = url
                        done(false, "")
                    },
                    onSyncRepository = { syncedRepoId = it },
                    onRemoveRepository = { removedRepoId = it },
                    onBack = {}
                )
            }
        }

        // Repositories Hub renders both CloudStream and Vega repository cards
        composeRule.onNodeWithTag("manage_providers_repos_section").assertIsDisplayed()
        composeRule.onNodeWithTag("manage_repo_card_repo_cs_1").assertIsDisplayed()
        composeRule.onNodeWithTag("manage_repo_card_repo_vega_1").assertIsDisplayed()
        composeRule.onAllNodesWithText("Phisher CloudStream")[0].assertIsDisplayed()

        // Sync & Remove callbacks trigger with exact CloudStream repo ID
        composeRule.onNodeWithTag("manage_repo_sync_repo_cs_1").performClick()
        composeRule.waitForIdle()
        assertEquals("repo_cs_1", syncedRepoId)
        composeRule.onNodeWithTag("manage_repo_remove_repo_cs_1").performClick()
        composeRule.waitForIdle()
        assertEquals("repo_cs_1", removedRepoId)

        // CloudStream filter chip shows ONLY CloudStream provider and hides Vega provider
        composeRule.onNodeWithTag("manage_providers_filter_cloudstream").performClick()
        composeRule.onNodeWithTag("manage_providers_list")
            .performScrollToNode(hasTestTag("manage_provider_card_cs_hdhub4u"))
        composeRule.onNodeWithTag("manage_provider_card_cs_hdhub4u").assertIsDisplayed()
        composeRule.onNodeWithTag("manage_provider_switch_cs_hdhub4u").assertIsDisplayed()
        composeRule.onNodeWithTag("manage_provider_stream_cs_hdhub4u").assertDoesNotExist()
        composeRule.onNodeWithTag("manage_provider_download_cs_hdhub4u").assertDoesNotExist()
        composeRule.onNodeWithTag("manage_provider_card_vega").assertDoesNotExist()

        // Add Repo dialog opens and accepts both Vega & CloudStream URLs
        composeRule.onNodeWithTag("manage_providers_add_repo_btn").performClick()
        composeRule.onNodeWithText("cloudstreamrepo://", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("add_repo_url_input").performSemanticsAction(SemanticsActions.SetText) {
            it(AnnotatedString("cloudstreamrepo://example.com/repo.json"))
        }
        composeRule.onNodeWithTag("add_repo_confirm_btn").performClick()
        assertEquals("cloudstreamrepo://example.com/repo.json", addedUrl)
    }

    @Test
    fun nxshaAndProviders_enforceHindiThenEnglishThenOriginalAudio_480pPlusResolution_andProvidersBeforeNxsha() = runBlocking {
        // 1. NxshaAudioPolicy: Hindi > English > Original cascade (and ignores subtitle tracks)
        val audioTracks = listOf(
            0 to "Subtitles CC",
            1 to "Japanese (Original)",
            2 to "English Dub",
            3 to "Hindi 5.1"
        )
        assertEquals(
            "Default (hi) must pick Hindi first",
            3,
            com.example.data.playback.NxshaAudioPolicy.findPreferredAudioTrackIndex(
                detectedAudioTracks = audioTracks,
                preferredLangCode = "hi",
                originalLangCode = "ja"
            )
        )
        assertEquals(
            "When Hindi is absent, default (hi) must fall back to English before Original",
            2,
            com.example.data.playback.NxshaAudioPolicy.findPreferredAudioTrackIndex(
                detectedAudioTracks = listOf(0 to "Subtitles CC", 1 to "Japanese (Original)", 2 to "English Audio"),
                preferredLangCode = "hi",
                originalLangCode = "ja"
            )
        )
        assertEquals(
            "When Hindi & English are absent, default (hi) must fall back to Original audio",
            1,
            com.example.data.playback.NxshaAudioPolicy.findPreferredAudioTrackIndex(
                detectedAudioTracks = listOf(0 to "Subtitles CC", 1 to "Japanese (Original)"),
                preferredLangCode = "hi",
                originalLangCode = "ja"
            )
        )
        assertEquals(
            "Explicit Original (default) must pick Original track ahead of Hindi/English",
            1,
            com.example.data.playback.NxshaAudioPolicy.findPreferredAudioTrackIndex(
                detectedAudioTracks = audioTracks,
                preferredLangCode = "default",
                originalLangCode = "ja"
            )
        )

        // 2. NxshaResolutionPolicy: 480p or higher always wins over <480p (360p/240p)
        val availableHeights = listOf(360, 720, 1080)
        assertEquals(
            "480p target must pick 720p (480p+) rather than dropping to 360p",
            720,
            com.example.data.playback.NxshaResolutionPolicy.selectBestHeight(availableHeights, "480p")
        )
        assertEquals(
            "When 480p is available, 480p target picks 480p over 360p",
            480,
            com.example.data.playback.NxshaResolutionPolicy.selectBestHeight(listOf(360, 480, 1080), "480p")
        )

        // 3. NxshaProvider stream resolution on non-Hindi catalog metadata still ranks Hindi-first routes ahead of English & Original
        val animeItem = MediaItem(
            id = "anime_101",
            tmdbId = "101",
            mediaType = MediaType.SERIES,
            title = "Solo Leveling",
            overview = "",
            posterUrl = "",
            backdropUrl = "",
            rating = 8.9,
            releaseYear = "2024",
            isHindiDubbed = false,
            originalLanguage = "Japanese"
        )
        val nxshaResult = com.example.data.playback.NxshaProvider().resolveStreams(
            media = animeItem,
            seasonNumber = 1,
            episodeNumber = 1,
            preferredAudioLang = "hi",
            preferredSubtitleLang = "off",
            preferredQuality = "480p",
            preferredServer = "",
            oneServerOnly = false,
            disableDownloadButton = false,
            disableAppAd = true
        ).getOrThrow()
        val rankedNxsha = com.example.data.playback.StreamDiagnosticsService.rankServersByHealth(
            servers = nxshaResult.servers,
            probesById = emptyMap(),
            preferredPriority = "",
            preferredAudioLang = "hi",
            targetResolutionCode = "480p",
            originalLanguage = "Japanese"
        )
        val enFallbackIdx = rankedNxsha.indexOfFirst { it.id == "nxsha_en_fallback" }
        val origFallbackIdx = rankedNxsha.indexOfFirst { it.id == "nxsha_universal_orig" }
        val autoHiIdx = rankedNxsha.indexOfFirst { it.id == "nxsha_auto_router_hi" }
        assertTrue("Hindi auto-router must rank ahead of English fallback", autoHiIdx in 0 until enFallbackIdx)
        assertTrue("English fallback must rank ahead of Original fallback (Hindi > English > Original)", enFallbackIdx in 0 until origFallbackIdx)

        // 4. Providers (Vega + CloudStream) > Nxsha streaming priority + 480p+ over 360p + Hindi > English > Original
        val mixedServers = listOf(
            PlaybackServer(
                id = "nxsha_hi",
                name = "Nxsha Auto-Router",
                qualityBadge = "Auto 480p+",
                resolutionLabel = "480p",
                audioPriorityLabel = "Hindi",
                providerType = StreamProviderType.WEB_EMBED,
                streamUrl = "https://nxsha.space/movie/101?lang=hi",
                repoId = "nxsha",
                providerGroup = "Nxsha"
            ),
            PlaybackServer(
                id = "vega_360_hi",
                name = "Vega 360p Hindi",
                qualityBadge = "360p",
                resolutionLabel = "360p",
                audioPriorityLabel = "Hindi",
                providerType = StreamProviderType.DIRECT_MP4,
                streamUrl = "https://cdn.vega.test/360.mp4",
                repoId = "vega:vega",
                providerGroup = "VegaMovies"
            ),
            PlaybackServer(
                id = "cs_720_orig",
                name = "HiAnime CS 720p Original",
                qualityBadge = "720p",
                resolutionLabel = "720p",
                audioPriorityLabel = "Japanese",
                providerType = StreamProviderType.ADAPTIVE_HLS,
                streamUrl = "https://cdn.cs.test/orig720.m3u8",
                repoId = "vega:cs_hianime",
                providerGroup = "HiAnime CS"
            ),
            PlaybackServer(
                id = "cs_720_en",
                name = "HDHub4u CS 720p English",
                qualityBadge = "720p",
                resolutionLabel = "720p",
                audioPriorityLabel = "English",
                providerType = StreamProviderType.ADAPTIVE_HLS,
                streamUrl = "https://cdn.cs.test/en720.m3u8",
                repoId = "vega:cs_hdhub4u",
                providerGroup = "HDHub4u CS"
            ),
            PlaybackServer(
                id = "vega_720_hi",
                name = "Vega 720p Hindi",
                qualityBadge = "720p",
                resolutionLabel = "720p",
                audioPriorityLabel = "Hindi",
                providerType = StreamProviderType.DIRECT_MP4,
                streamUrl = "https://cdn.vega.test/hi720.mp4",
                repoId = "vega:vega",
                providerGroup = "VegaMovies"
            )
        )

        val smartRanked = SmartContentFilterEngine.filterAndSortServers(
            servers = mixedServers,
            filter = SmartContentFilterState(
                audio = SmartAudioFilter.PREFERRED,
                quality = SmartQualityFilter.PREFERRED,
                source = SmartSourceFilter.ALL
            ),
            preferredAudioLang = "hi",
            preferredQuality = "480p",
            originalLanguage = "Japanese"
        )
        // Direct Provider streams must all come BEFORE Nxsha (Providers > Nxsha),
        // and within Providers: Hindi 480p+ (720p) > Hindi <480p (360p) > English 720p > Original 720p > Nxsha
        assertEquals(
            listOf("vega_720_hi", "vega_360_hi", "cs_720_en", "cs_720_orig", "nxsha_hi"),
            smartRanked.map { it.id }
        )

        // Also verify StreamDiagnosticsService ranks 720p (480p+) ahead of 360p when targetResolutionCode is 720p or 480p
        val healthRankedProviders = com.example.data.playback.StreamDiagnosticsService.rankServersByHealth(
            servers = listOf(mixedServers[1], mixedServers[4]), // 360p Hindi vs 720p Hindi
            probesById = emptyMap(),
            preferredPriority = "",
            preferredAudioLang = "hi",
            targetResolutionCode = "480p",
            originalLanguage = "Japanese"
        )
        assertEquals(listOf("vega_720_hi", "vega_360_hi"), healthRankedProviders.map { it.id })
    }

    @Test
    fun smartFilterEngine_strictModeSpecificProviderAndDirectVideoDownload() {
        val downloads = listOf(
            DownloadOption(
                resolutionCode = "720p",
                resolutionLabel = "720p Hindi MKV",
                estimatedSizeLabel = "850 MB",
                audioLabel = "Hindi",
                downloadUrl = "https://cdn.vega.test/movie720.mkv",
                mimeType = "video/x-matroska",
                isDirectFile = true,
                isAuthorizedDirect = true,
                providerRepoId = "vega:vega",
                providerRepoName = "VegaMovies",
                providerServerName = "Vega 720p"
            ),
            DownloadOption(
                resolutionCode = "1080p",
                resolutionLabel = "1080p Hindi ZIP",
                estimatedSizeLabel = "2.1 GB",
                audioLabel = "Hindi",
                downloadUrl = "https://cdn.cs.test/pack.zip",
                mimeType = "application/zip",
                isDirectFile = true,
                isAuthorizedDirect = true,
                providerRepoId = "vega:cs_hdhub4u",
                providerRepoName = "HDHub4u CS",
                providerServerName = "HDHub4u Pack"
            ),
            DownloadOption(
                resolutionCode = "1080p",
                resolutionLabel = "1080p English MP4",
                estimatedSizeLabel = "1.7 GB",
                audioLabel = "English",
                downloadUrl = "https://cdn.cs.test/movie1080.mp4",
                mimeType = "video/mp4",
                isDirectFile = true,
                isAuthorizedDirect = true,
                providerRepoId = "vega:cs_hdhub4u",
                providerRepoName = "HDHub4u CS",
                providerServerName = "HDHub4u Direct MP4"
            )
        )

        // Direct MP4/MKV filter should exclude ZIP pack even if 1080p
        val direct1080 = SmartContentFilterEngine.filterAndSortDownloadOptions(
            options = downloads,
            filter = SmartContentFilterState(quality = SmartQualityFilter.FHD_1080),
            fallbackToUnfiltered = false,
            directVideoOnly = true
        )
        assertEquals(listOf("https://cdn.cs.test/movie1080.mp4"), direct1080.map { it.downloadUrl })

        // Specific provider filter normalized across "vega:cs_hdhub4u" vs "cs_hdhub4u"
        val scopedToHdhub = SmartContentFilterEngine.filterAndSortDownloadOptions(
            options = downloads,
            filter = SmartContentFilterState(specificProviderId = "cs_hdhub4u"),
            fallbackToUnfiltered = false
        )
        assertEquals(2, scopedToHdhub.size)
        assertTrue(scopedToHdhub.all { it.providerRepoId == "vega:cs_hdhub4u" })

        // Strict no-fallback returns empty list when no option satisfies filter (e.g. 4K)
        val no4k = SmartContentFilterEngine.filterAndSortDownloadOptions(
            options = downloads,
            filter = SmartContentFilterState(quality = SmartQualityFilter.UHD_4K),
            fallbackToUnfiltered = false
        )
        assertTrue(no4k.isEmpty())
    }
}
