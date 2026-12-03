package com.example

import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.ContentIdentityMatcher
import com.example.core.LumTvBackupManager
import com.example.core.LumTvDiagnostics
import com.example.data.catalog.DynamicSuggestionRows
import com.example.data.firebase.formatGoogleSignInError
import com.example.data.firebase.resolveDefaultWebClientId
import com.example.data.local.AppDatabase
import com.example.data.local.ContinueWatchingRepository
import com.example.data.playback.CentralProviderManager
import com.example.data.playback.NxshaProvider
import com.example.domain.provider.ProviderOrchestrator
import com.example.model.AuthSession
import com.example.model.DownloadStorageTarget
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.PlaybackServer
import com.example.model.StreamProviderType
import com.example.model.UiState
import com.example.model.UserPreferences
import com.example.model.WatchHistoryItem
import com.example.model.WatchlistItem
import com.example.service.DownloadWorker
import com.example.ui.components.PosterCard
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.filterSearchCatalog
import com.example.ui.theme.LumTvTheme
import com.example.vega.VegaProviderPreferences
import com.example.vega.VegaProviderRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LumTvMasterOverhaulTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun googleSignIn_usesGeneratedClientId_andFormatsActionableErrors() {
        val clientId = resolveDefaultWebClientId(context)
        assertTrue("Expected real google-services web client ID", clientId.isNotBlank())
        assertFalse("Old broken hardcoded client ID must never appear", clientId.startsWith("266550149941-"))

        val shaMismatch = formatGoogleSignInError(IllegalStateException("DEVELOPER_ERROR 10: SHA-1 mismatch"))
        assertTrue(shaMismatch.contains("signing key", ignoreCase = true))

        val networkErr = formatGoogleSignInError(IllegalStateException("network timeout while connecting"))
        assertTrue(networkErr.contains("internet", ignoreCase = true))
    }

    @Test
    fun diagnostics_sanitizesSensitiveTokensEmailsAndUrls() {
        LumTvDiagnostics.clearHistory()
        val raw = "Failed for user jane.doe@example.com with Bearer secretJwt12345 at https://cdn.example.com/play.m3u8?token=abc999&sig=xyz123&cookie=sess42"
        val cleaned = LumTvDiagnostics.sanitize(raw)

        assertFalse("Email must be redacted", cleaned.contains("jane.doe@example.com"))
        assertFalse("Bearer token must be redacted", cleaned.contains("secretJwt12345"))
        assertFalse("Query token must be redacted", cleaned.contains("abc999"))
        assertFalse("Signature must be redacted", cleaned.contains("xyz123"))
        assertFalse("Cookie must be redacted", cleaned.contains("sess42"))

        LumTvDiagnostics.recordPlaybackError(raw)
        val snapshot = LumTvDiagnostics.buildSnapshot(
            context = context,
            isOnline = true,
            vegaActive = true,
            healthyProvidersCount = 3,
            unavailableProvidersCount = 1,
            downloadsBytes = 50L * 1024L * 1024L,
            availableStorageBytes = 2L * 1024L * 1024L * 1024L
        )
        val report = LumTvDiagnostics.formatExportReport(snapshot)
        assertTrue(report.contains("LUMTV Diagnostics Report (Sanitized)"))
        assertTrue(report.contains("Unified Auto"))
        assertFalse(report.contains("jane.doe@example.com"))
        assertFalse(report.contains("secretJwt12345"))
    }

    @Test
    fun unifiedAutoMode_failsOverToNxshaWhenVegaReturnsZeroStreams_andKeepsDownloadsVegaOnly() = runBlocking {
        val prefs = VegaProviderPreferences(context)
        val vegaRepo = VegaProviderRepository(
            context = context,
            preferences = prefs,
            rawDistBaseUrl = "http://127.0.0.1:1/"
        )
        prefs.setProviderSwitches("emptyMock", streamingEnabled = true, downloadingEnabled = true)
        prefs.setVegaMasterEnabled(true)

        val central = CentralProviderManager(
            providerOrchestrator = ProviderOrchestrator(nxshaProvider = NxshaProvider()),
            vegaProviderRepository = vegaRepo
        )
        val movie = MediaItem(
            id = "550",
            mediaType = MediaType.MOVIE,
            title = "Fight Club",
            overview = "Test movie",
            posterUrl = "",
            backdropUrl = "",
            rating = 8.4,
            releaseYear = "1999"
        )

        val autoFailoverServers = central.resolveCandidatesAsync(movie, allowAutoFailover = true)
        assertTrue(
            "Unified Auto mode must fail over to Nxsha streaming when Vega yields zero streams",
            autoFailoverServers.any { it.repoId == NxshaProvider.PROVIDER_ID }
        )

        val directFailoverServers = central.resolveNxshaFailoverCandidatesAsync(movie)
        assertTrue(
            "Runtime cross-engine failover must provide Nxsha streaming candidates",
            directFailoverServers.any { it.repoId == NxshaProvider.PROVIDER_ID }
        )

        val preStream = central.inspectPreStreamTracks(media = movie)
        assertTrue(
            "Downloads must stay strictly Vega-only and never include Nxsha",
            preStream.resolvedDownloadOptions.none { it.providerRepoId.equals(NxshaProvider.PROVIDER_ID, ignoreCase = true) }
        )
    }

    @Test
    fun contentIdentityMatcher_enforcesStrictContentAccuracy_andFuzzySearch() {
        val kgf1 = MediaItem(
            id = "kgf_1",
            mediaType = MediaType.MOVIE,
            title = "K.G.F: Chapter 1",
            overview = "",
            posterUrl = "",
            backdropUrl = "",
            rating = 8.2,
            releaseYear = "2018"
        )
        val kgf2 = kgf1.copy(id = "kgf_2", title = "K.G.F: Chapter 2", releaseYear = "2022")
        assertFalse(
            "Sequels with different chapter numbers must never be treated as the same content",
            ContentIdentityMatcher.isSameContentIdentity(kgf1, kgf2)
        )

        val remake2022 = MediaItem(
            id = "sne_2022",
            mediaType = MediaType.MOVIE,
            title = "Speak No Evil",
            overview = "",
            posterUrl = "",
            backdropUrl = "",
            rating = 7.0,
            releaseYear = "2022"
        )
        val remake2024 = remake2022.copy(id = "sne_2024", releaseYear = "2024")
        assertFalse(
            "Remakes with different release years must not be merged",
            ContentIdentityMatcher.isSameContentIdentity(remake2022, remake2024)
        )

        val seriesTarget = MediaItem(
            id = "series_101",
            mediaType = MediaType.SERIES,
            title = "Mirzapur",
            overview = "",
            posterUrl = "",
            backdropUrl = "",
            rating = 8.5,
            releaseYear = "2018"
        )
        val correctEpisodeServer = PlaybackServer(
            id = "vega_s1e2",
            name = "Vega Direct S01E02",
            qualityBadge = "1080p",
            providerType = StreamProviderType.DIRECT_MP4,
            streamUrl = "https://cdn.example.com/mirzapur_s01e02_1080p.m3u8"
        )
        val wrongEpisodeServer = PlaybackServer(
            id = "vega_s1e3",
            name = "Vega Direct S01E03",
            qualityBadge = "1080p",
            providerType = StreamProviderType.DIRECT_MP4,
            streamUrl = "https://cdn.example.com/mirzapur_s01e03_1080p.m3u8"
        )
        assertTrue(
            "Server matching S01E02 must pass content accuracy verification",
            ContentIdentityMatcher.isServerAccurateForRequest(correctEpisodeServer, seriesTarget, 1, 2)
        )
        assertFalse(
            "Server carrying S01E03 must be rejected when S01E02 was requested",
            ContentIdentityMatcher.isServerAccurateForRequest(wrongEpisodeServer, seriesTarget, 1, 2)
        )

        val inception = MediaItem(
            id = "27205",
            mediaType = MediaType.MOVIE,
            title = "Inception",
            overview = "Dream heist thriller",
            posterUrl = "",
            backdropUrl = "",
            rating = 8.8,
            releaseYear = "2010"
        )
        assertTrue(
            "Fuzzy matcher must match minor typos like 'Incepton' to 'Inception'",
            ContentIdentityMatcher.scoreFuzzySearchMatch(inception, "Incepton") >= 25
        )

        val nxshaCaps = ContentIdentityMatcher.capabilityProfileFor("nxsha", "Nxsha")
        val vegaCaps = ContentIdentityMatcher.capabilityProfileFor("vega:hdhub4u", "HDHub4u")
        assertFalse("Nxsha must never advertise download capability", nxshaCaps.supportsDownloads)
        assertTrue("Compatible Vega provider must advertise download capability", vegaCaps.supportsDownloads)
    }

    @Test
    fun searchFilteringAndSorting_ordersByRatingNewestTitleAndFuzzyRelevance() {
        val items = listOf(
            MediaItem(
                id = "1",
                mediaType = MediaType.MOVIE,
                title = "Beta Horizon",
                overview = "",
                posterUrl = "",
                backdropUrl = "",
                rating = 7.4,
                releaseYear = "2021"
            ),
            MediaItem(
                id = "2",
                mediaType = MediaType.MOVIE,
                title = "Alpha Odyssey",
                overview = "",
                posterUrl = "",
                backdropUrl = "",
                rating = 9.1,
                releaseYear = "2025"
            ),
            MediaItem(
                id = "3",
                mediaType = MediaType.SERIES,
                title = "Gamma Chronicles",
                overview = "",
                posterUrl = "",
                backdropUrl = "",
                rating = 8.3,
                releaseYear = "2023"
            )
        )

        val byRating = filterSearchCatalog(items, "All", "All", "All", "All", sortBy = "Rating")
        assertEquals(listOf("2", "3", "1"), byRating.map { it.id })

        val byTitle = filterSearchCatalog(items, "All", "All", "All", "All", sortBy = "Title A-Z")
        assertEquals(listOf("2", "1", "3"), byTitle.map { it.id })

        val byNewest = filterSearchCatalog(items, "All", "All", "All", "All", sortBy = "Newest")
        assertEquals(listOf("2", "3", "1"), byNewest.map { it.id })
    }

    @Test
    fun continueWatchingRepository_tracksPerEpisodeResume_andProtectsCompletedProgress() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = ContinueWatchingRepository(db.continueWatchingDao())
            val series = MediaItem(
                id = "9999",
                mediaType = MediaType.SERIES,
                title = "Panchayat",
                overview = "",
                posterUrl = "",
                backdropUrl = "",
                rating = 8.9,
                releaseYear = "2020"
            )

            // Save progress on S1E1 (15 mins into 30 min episode)
            repo.saveProgress(
                media = series,
                positionMs = 15L * 60_000L,
                durationMs = 30L * 60_000L,
                seasonNumber = 1,
                episodeNumber = 1,
                episodeTitle = "Gram Panchayat"
            )
            // Switch to S1E2 (5 mins into 32 min episode)
            repo.saveProgress(
                media = series,
                positionMs = 5L * 60_000L,
                durationMs = 32L * 60_000L,
                seasonNumber = 1,
                episodeNumber = 2,
                episodeTitle = "Bhootha Ped"
            )

            val ep1Resume = repo.getEpisodeResumeEntry(series.mediaKey, 1, 1)
            val ep2Resume = repo.getEpisodeResumeEntry(series.mediaKey, 1, 2)
            assertNotNull("S1E1 progress must remain saved after watching S1E2", ep1Resume)
            assertEquals(15L * 60_000L, ep1Resume?.positionMs)
            assertEquals(5L * 60_000L, ep2Resume?.positionMs)

            val homeRollup = repo.continueWatchingItems.first()
            assertEquals(
                "Home Continue Watching rail must show 1 deduplicated series rollup card",
                1,
                homeRollup.size
            )

            // Mark S1E1 completed (97%), then verify a 0ms startup tick does not wipe completion
            repo.saveProgress(
                media = series,
                positionMs = 29L * 60_000L,
                durationMs = 30L * 60_000L,
                seasonNumber = 1,
                episodeNumber = 1
            )
            repo.saveProgress(
                media = series,
                positionMs = 500L,
                durationMs = 30L * 60_000L,
                seasonNumber = 1,
                episodeNumber = 1
            )
            val protectedEp1 = repo.getEpisodeResumeEntry(series.mediaKey, 1, 1)
            assertEquals(
                "Completed episode must be protected from accidental <5s startup overwrite",
                29L * 60_000L,
                protectedEp1?.positionMs
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun backupAndConcurrency_roundTripsJsonPayload_andClampsConcurrencyLimit() {
        DownloadWorker.maxConcurrentDownloads = 5
        assertEquals(3, DownloadWorker.maxConcurrentDownloads)
        DownloadWorker.maxConcurrentDownloads = 0
        assertEquals(1, DownloadWorker.maxConcurrentDownloads)
        DownloadWorker.maxConcurrentDownloads = 2
        assertEquals(2, DownloadWorker.maxConcurrentDownloads)

        val prefs = UserPreferences(
            preferredAudioLanguage = "hi",
            preferredStreamQuality = "1080p",
            preferredPlaybackSpeed = 1.25f,
            maxConcurrentDownloads = 3,
            downloadStorageTarget = DownloadStorageTarget.PUBLIC_DOWNLOADS
        )
        val watchlist = listOf(
            WatchlistItem(
                id = "movie_101",
                mediaId = "101",
                mediaType = "movie",
                title = "Kalki 2898 AD",
                rating = 8.1,
                releaseYear = "2024",
                genres = listOf("Sci-Fi", "Action")
            )
        )
        val history = listOf(
            WatchHistoryItem(
                id = "series_202",
                mediaId = "202",
                mediaType = "series",
                title = "The Family Man",
                seasonNumber = 2,
                episodeNumber = 4,
                positionMs = 1_200_000L,
                durationMs = 2_400_000L
            )
        )

        val json = LumTvBackupManager.encodeBackupJson(prefs, watchlist, history)
        val decoded = LumTvBackupManager.decodeBackupJson(json).getOrThrow()

        assertEquals(1.25f, decoded.preferences.preferredPlaybackSpeed, 0.001f)
        assertEquals(3, decoded.preferences.maxConcurrentDownloads)
        assertEquals(DownloadStorageTarget.PUBLIC_DOWNLOADS, decoded.preferences.downloadStorageTarget)
        assertEquals(1, decoded.watchlist.size)
        assertEquals("Kalki 2898 AD", decoded.watchlist.first().title)
        assertEquals(1, decoded.watchHistory.size)
        assertEquals(1_200_000L, decoded.watchHistory.first().positionMs)
    }

    @Test
    fun localizedStrings_resolveEnglishHindiAndOdiaCoreLabels() {
        val enConfig = Configuration(context.resources.configuration).apply {
            setLocale(Locale.ENGLISH)
        }
        val hiConfig = Configuration(context.resources.configuration).apply {
            setLocale(Locale("hi"))
        }
        val orConfig = Configuration(context.resources.configuration).apply {
            setLocale(Locale("or"))
        }

        val enCtx = context.createConfigurationContext(enConfig)
        val hiCtx = context.createConfigurationContext(hiConfig)
        val orCtx = context.createConfigurationContext(orConfig)

        assertEquals("Continue Watching", enCtx.getString(R.string.continue_watching))
        assertEquals("देखना जारी रखें", hiCtx.getString(R.string.continue_watching))
        assertEquals("ଦେଖିବା ଜାରି ରଖନ୍ତୁ", orCtx.getString(R.string.continue_watching))
    }

    @Test
    fun posterCard_doesNotRenderHardcodedUnverifiedResolutionBadge() {
        val movie = MediaItem(
            id = "999",
            mediaType = MediaType.MOVIE,
            title = "Obsidian Horizon",
            overview = "Verified badges only",
            posterUrl = "",
            backdropUrl = "",
            rating = 8.2,
            releaseYear = "2026"
        )
        composeRule.setContent {
            LumTvTheme {
                PosterCard(
                    media = movie,
                    transitionKey = "test_poster_999",
                    onClick = {}
                )
            }
        }
        assertEquals(
            "PosterCard must never render hardcoded unverified '480p | 720p | 1080p' badge",
            0,
            composeRule.onAllNodesWithText("480p | 720p | 1080p", substring = true).fetchSemanticsNodes().size
        )
    }

    @Test
    fun homeScreen_offlineErrorState_showsRecoveryAndOpensDownloads() {
        var openedDownloads = false
        composeRule.setContent {
            LumTvTheme {
                HomeScreen(
                    homeState = UiState.Error("Unable to reach catalog"),
                    dynamicSuggestions = DynamicSuggestionRows(),
                    filmsState = UiState.Loading,
                    filmsGenre = "All",
                    seriesState = UiState.Loading,
                    seriesGenre = "All",
                    authSession = AuthSession.Guest,
                    guestAvatarId = "obsidian",
                    categories = emptyList(),
                    continueWatching = emptyList(),
                    isSaved = { false },
                    onRetry = {},
                    onRetryFilms = {},
                    onRetrySeries = {},
                    onSelectFilmsGenre = {},
                    onSelectSeriesGenre = {},
                    onWatchNow = {},
                    onResumeHistory = {},
                    onRemoveContinueWatching = {},
                    onOpenDetails = { _, _ -> },
                    onToggleWatchlist = {},
                    onNavigateSearch = {},
                    onOpenSettings = {},
                    isOnline = false,
                    onOpenDownloads = { openedDownloads = true }
                )
            }
        }
        composeRule.onNodeWithTag("home_error_recovery_card").assertIsDisplayed()
        composeRule.onNodeWithTag("home_offline_downloads_button").assertIsDisplayed().performClick()
        assertTrue("Offline Downloads button must trigger navigation callback", openedDownloads)
    }
}
