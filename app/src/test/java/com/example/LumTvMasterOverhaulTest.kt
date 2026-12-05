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
            setLocale(Locale.forLanguageTag("hi"))
        }
        val orConfig = Configuration(context.resources.configuration).apply {
            setLocale(Locale.forLanguageTag("or"))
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

    @Test
    fun vegaJsRuntime_supportsBinaryBuffer_openSslAes_urlParse_andZeroRedirects() = runBlocking {
        val salt = byteArrayOf(0x01, 0x23, 0x45, 0x67, 0x7A.toByte(), 0x89.toByte(), 0xAB.toByte(), 0xCD.toByte())
        val password = "secret-passphrase".toByteArray(Charsets.UTF_8)
        val totalLen = 48
        val md5 = java.security.MessageDigest.getInstance("MD5")
        val derived = java.io.ByteArrayOutputStream()
        var block = ByteArray(0)
        while (derived.size() < totalLen) {
            md5.reset()
            if (block.isNotEmpty()) md5.update(block)
            md5.update(password)
            md5.update(salt)
            block = md5.digest()
            derived.write(block)
        }
        val keyIv = derived.toByteArray()
        val cipher = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            javax.crypto.Cipher.ENCRYPT_MODE,
            javax.crypto.spec.SecretKeySpec(keyIv.copyOfRange(0, 32), "AES"),
            javax.crypto.spec.IvParameterSpec(keyIv.copyOfRange(32, 48))
        )
        val encrypted = cipher.doFinal("https://cdn.example.com/stream.m3u8".toByteArray(Charsets.UTF_8))
        val opensslPayload = "Salted__".toByteArray(Charsets.US_ASCII) + salt + encrypted
        val opensslB64 = java.util.Base64.getEncoder().encodeToString(opensslPayload)

        val serverSocket = java.net.ServerSocket(0, 16, java.net.InetAddress.getByName("127.0.0.1"))
        val port = serverSocket.localPort
        val serverThread = Thread {
            while (!serverSocket.isClosed) {
                runCatching {
                    serverSocket.accept().use { sock ->
                        val reader = sock.getInputStream().bufferedReader()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                        }
                        val resp = "HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:$port/target.mp4\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                        sock.getOutputStream().write(resp.toByteArray(Charsets.US_ASCII))
                        sock.getOutputStream().flush()
                    }
                }
            }
        }.apply { start() }

        try {
            val runtime = com.example.vega.VegaJsRuntime(allowLoopbackForTests = true)
            val testScript = """
                const { Buffer } = require("buffer");
                const urlMod = require("url");
                exports.getStream = async function() {
                  const rawBytes = Buffer.from([0x00, 0x80, 0xFE, 0xFF]);
                  const b64 = rawBytes.toString("base64");
                  const roundTrip = Buffer.from(b64, "base64");
                  const hexOk = roundTrip[1] === 0x80 && roundTrip[3] === 0xFF && Buffer.isBuffer(roundTrip);
                  const decrypted = CryptoJS.AES.decrypt("$opensslB64", "secret-passphrase").toString(CryptoJS.enc.Utf8);
                  const parsed = urlMod.parse("https://api.hlowb.com:8443/v1/play?id=42#frag");
                  let redirectStatus = 0;
                  let redirectLocation = "";
                  let redirectErr = "";
                  try {
                    await axios.get("http://127.0.0.1:$port/hop", { maxRedirects: 0, validateStatus: () => true })
                      .then(r => { redirectStatus = r.status; redirectLocation = r.headers.location || ""; });
                  } catch (e) {
                    redirectErr = String(e && e.message ? e.message : e);
                  }
                  if (!hexOk || decrypted !== "https://cdn.example.com/stream.m3u8" || parsed.host !== "api.hlowb.com:8443" || redirectStatus !== 302 || !redirectLocation.includes("/target.mp4")) {
                    throw new Error("Polyfill mismatch: hexOk=" + hexOk + " dec=" + decrypted + " host=" + parsed.host + " st=" + redirectStatus + " loc=" + redirectLocation + " err=" + redirectErr);
                  }
                  return [{
                    server: "PolyfillVerified 720p",
                    link: decrypted,
                    type: "m3u8",
                    quality: "720p"
                  }];
                };
            """.trimIndent()

            val result = runtime.executeGetStream(
                providerId = "castle",
                scriptSource = testScript,
                link = "https://api.hlowb.com/item/1",
                type = "movie"
            )
            assertTrue("Expected JS polyfill test script to succeed: ${result.exceptionOrNull()}", result.isSuccess)
            assertEquals("https://cdn.example.com/stream.m3u8", result.getOrThrow().first().link)
        } finally {
            runCatching { serverSocket.close() }
            runCatching { serverThread.join(1000) }
        }
    }

    @Test
    fun castleAndMovieBoxEnhancements_enableComfortProviders_normalizeMirrors_andInjectCorsHeaders() = runBlocking {
        val serverSocket = java.net.ServerSocket(0)
        val port = serverSocket.localPort
        val serverThread = Thread {
            while (!serverSocket.isClosed) {
                runCatching {
                    serverSocket.accept().use { sock ->
                        val reader = sock.getInputStream().bufferedReader()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                        }
                        val body = """{"movieBox":{"url":"https://officialmoviebox.com"},"castleTv":{"url":"https://api.hlowb.com"}}"""
                        val resp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"
                        sock.getOutputStream().write(resp.toByteArray(Charsets.UTF_8))
                        sock.getOutputStream().flush()
                    }
                }
            }
        }.apply { start() }

        try {
            val prefs = VegaProviderPreferences(context)
            val repo = VegaProviderRepository(
                context = context,
                preferences = prefs,
                rawDistBaseUrl = "http://127.0.0.1:$port"
            )
            repo.enableCastleAndMovieBoxProviders()
            assertTrue("Master switch must activate", prefs.isVegaMasterEnabledOnce())
            assertTrue("Castle streaming must be ON", prefs.getSwitchState("castle").streamingEnabled)
            assertTrue("Castle downloading must be ON", prefs.getSwitchState("castle").downloadingEnabled)
            assertTrue("MovieBox Web streaming must be ON", prefs.getSwitchState("movieBoxWeb").streamingEnabled)
            assertTrue("MovieBox Web downloading must be ON", prefs.getSwitchState("movieBoxWeb").downloadingEnabled)

            assertEquals("castle", VegaProviderRepository.RECOMMENDED_ACTIVE_PROVIDERS.first())
            assertTrue("movieBoxWeb must be in recommended providers", "movieBoxWeb" in VegaProviderRepository.RECOMMENDED_ACTIVE_PROVIDERS)

            val syncedUrls = repo.syncBaseUrlsRegistry()
            assertEquals("https://officialmoviebox.com", syncedUrls["movieBoxWeb"])
            assertEquals("https://api.hlowb.com", syncedUrls["castle"])

            val movieBoxHeaders = com.example.vega.VegaProviderProfileRegistry.mergeProviderHeaders(
                providerId = "movieBoxWeb",
                streamUrl = "https://cdn.hakunaymatata.com/video/play.mp4"
            )
            assertTrue("MovieBox CDN headers must include Referer", movieBoxHeaders["Referer"]?.contains("officialmoviebox.com") == true)
            assertTrue("MovieBox CDN headers must include Origin", movieBoxHeaders["Origin"]?.contains("officialmoviebox.com") == true)
        } finally {
            runCatching { serverSocket.close() }
            runCatching { serverThread.join(1000) }
        }
    }

    @Test
    fun cloudProviderSettings_exportAndRestoreSnapshot_survivesAppReinstallState() = runBlocking {
        val prefs = VegaProviderPreferences(context)
        prefs.setVegaMasterEnabled(true)
        prefs.setVegaExpandEnabled(true)
        prefs.setProviderSwitches("castle", streamingEnabled = true, downloadingEnabled = true)
        prefs.setProviderSwitches("movieBoxWeb", streamingEnabled = true, downloadingEnabled = false)
        prefs.setCustomBaseUrl("castle", "https://api.hlowb.com")

        val exported = prefs.exportCloudSnapshot()
        assertTrue(exported.vegaMasterEnabled)
        assertTrue(exported.vegaExpandEnabled)
        assertTrue("castle" in exported.enabledStreamingIds)
        assertTrue("castle" in exported.enabledDownloadingIds)
        assertTrue("movieBoxWeb" in exported.enabledStreamingIds)
        assertFalse("movieBoxWeb" in exported.enabledDownloadingIds)

        // Wipe local switches as on fresh reinstall, then restore from cloud snapshot
        prefs.setVegaMasterEnabled(false)
        prefs.setVegaExpandEnabled(false)
        prefs.setProviderSwitches("castle", streamingEnabled = false, downloadingEnabled = false)
        prefs.restoreCloudSnapshot(
            vegaMasterEnabled = exported.vegaMasterEnabled,
            vegaExpandEnabled = exported.vegaExpandEnabled,
            enabledStreamingIds = exported.enabledStreamingIds,
            enabledDownloadingIds = exported.enabledDownloadingIds,
            customBaseUrlsJson = exported.customBaseUrlsJson
        )

        assertTrue(prefs.isVegaMasterEnabledOnce())
        assertTrue(prefs.isVegaExpandEnabledOnce())
        assertTrue(prefs.getSwitchState("castle").streamingEnabled)
        assertTrue(prefs.getSwitchState("castle").downloadingEnabled)
        assertTrue(prefs.getSwitchState("movieBoxWeb").streamingEnabled)
        assertEquals("https://api.hlowb.com", prefs.getBaseUrl("castle"))
    }

    @Test
    fun audioAndResolutionOrdering_respectsHindiEnglishOriginal_andExactQualityTarget() {
        val hindi720 = PlaybackServer(
            id = "s_hi_720",
            name = "CDN Hindi 720p",
            qualityBadge = "720p Hindi",
            resolutionLabel = "720p",
            audioPriorityLabel = "Hindi",
            supportedLanguages = listOf("hi"),
            providerType = StreamProviderType.DIRECT_MP4,
            streamUrl = "https://cdn.example.com/hi_720.mp4"
        )
        val hindi1080 = PlaybackServer(
            id = "s_hi_1080",
            name = "CDN Hindi 1080p",
            qualityBadge = "1080p Hindi",
            resolutionLabel = "1080p",
            audioPriorityLabel = "Hindi",
            supportedLanguages = listOf("hi"),
            providerType = StreamProviderType.DIRECT_MP4,
            streamUrl = "https://cdn.example.com/hi_1080.mp4"
        )
        val eng720 = PlaybackServer(
            id = "s_en_720",
            name = "CDN English 720p",
            qualityBadge = "720p English",
            resolutionLabel = "720p",
            audioPriorityLabel = "English",
            supportedLanguages = listOf("en"),
            providerType = StreamProviderType.DIRECT_MP4,
            streamUrl = "https://cdn.example.com/en_720.mp4"
        )
        val origJapanese = PlaybackServer(
            id = "s_ja_720",
            name = "CDN Japanese 720p",
            qualityBadge = "720p Japanese",
            resolutionLabel = "720p",
            audioPriorityLabel = "Japanese",
            supportedLanguages = listOf("ja"),
            providerType = StreamProviderType.DIRECT_MP4,
            streamUrl = "https://cdn.example.com/ja_720.mp4"
        )

        val candidates = listOf(origJapanese, eng720, hindi1080, hindi720)
        val rankedHindi720 = com.example.data.playback.StreamDiagnosticsService.rankServersByHealth(
            servers = candidates,
            probesById = emptyMap(),
            preferredPriority = com.example.data.playback.PlaybackProvider.PRIORITY_AUTO_HINDI_FIRST,
            preferredAudioLang = "hi",
            targetResolutionCode = "720p",
            originalLanguage = "Japanese"
        )
        assertEquals("s_hi_720", rankedHindi720.first().id)

        val rankedEng720 = com.example.data.playback.StreamDiagnosticsService.rankServersByHealth(
            servers = candidates,
            probesById = emptyMap(),
            preferredPriority = com.example.data.playback.PlaybackProvider.PRIORITY_AUTO_HINDI_FIRST,
            preferredAudioLang = "en",
            targetResolutionCode = "720p",
            originalLanguage = "Japanese"
        )
        assertEquals("s_en_720", rankedEng720.first().id)

        val rankedOriginal = com.example.data.playback.StreamDiagnosticsService.rankServersByHealth(
            servers = candidates,
            probesById = emptyMap(),
            preferredPriority = com.example.data.playback.PlaybackProvider.PRIORITY_AUTO_HINDI_FIRST,
            preferredAudioLang = "default",
            targetResolutionCode = "720p",
            originalLanguage = "Japanese"
        )
        assertEquals("s_ja_720", rankedOriginal.first().id)
    }

    @Test
    fun toggledOnProvidersInCooldown_stayVisibleInProviderUiStates() = runBlocking {
        val prefs = VegaProviderPreferences(context)
        val tracker = com.example.vega.VegaProviderHealthTracker.shared
        tracker.clearAll()
        val repo = VegaProviderRepository(
            context = context,
            preferences = prefs,
            healthTracker = tracker,
            rawDistBaseUrl = "http://127.0.0.1:1/"
        )
        try {
            prefs.saveCachedManifest(
                listOf(
                    com.example.vega.VegaProviderManifestEntry(
                        displayName = "Castle TV",
                        value = "castle",
                        version = "1.0"
                    )
                )
            )
            prefs.setProviderSwitches("castle", streamingEnabled = true, downloadingEnabled = true)
            tracker.recordProviderFailure(providerId = "castle", httpStatusCode = 504, reason = "Simulated transient network timeout")
            tracker.recordProviderFailure(providerId = "castle", httpStatusCode = 504, reason = "Simulated transient network timeout 2")
            tracker.recordProviderFailure(providerId = "castle", httpStatusCode = 504, reason = "Simulated transient network timeout 3")

            val uiStates = repo.providerUiStates.first()
            val castleState = uiStates.firstOrNull { it.manifest.value == "castle" }
            assertNotNull("Toggled-ON Castle provider must never be hidden during cooldown", castleState)
            assertTrue("Castle switch must stay enabled", castleState?.switchState?.isEnabled == true)
        } finally {
            prefs.saveCachedManifest(emptyList())
        }
    }
}
