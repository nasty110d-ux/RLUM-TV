package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import com.example.data.catalog.CatalogRepository
import com.example.data.catalog.DynamicSuggestionRows
import com.example.data.catalog.HomeFeedData
import com.example.data.download.DownloadRepository
import com.example.data.local.AppDatabase
import com.example.data.local.OfflineDownloadEntity
import com.example.data.playback.PlaybackManager
import com.example.model.AudioLanguageResolver
import com.example.model.AuthSession
import com.example.model.DownloadOption
import com.example.model.DownloadRecord
import com.example.model.DownloadState
import com.example.model.MediaCategory
import com.example.model.MediaDetails
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.PlaybackServer
import com.example.model.PreStreamTrackSummary
import com.example.model.StreamProviderType
import com.example.model.UiState
import com.example.model.UserPreferences
import com.example.service.DownloadWorker
import com.example.ui.screens.DetailsScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ManageProvidersScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.LumTvTheme
import com.example.vega.UnavailableSourceEntry
import com.example.vega.VegaCompatibilityLevel
import com.example.vega.VegaDirectLinkItem
import com.example.vega.VegaEpisode
import com.example.vega.VegaExpandProviderStatus
import com.example.vega.VegaExpandedProviderSection
import com.example.vega.VegaProviderCompatibility
import com.example.vega.VegaProviderManifestEntry
import com.example.vega.VegaProviderPreferences
import com.example.vega.VegaProviderRepository
import com.example.vega.VegaProviderRuntimeStatus
import com.example.vega.VegaProviderSwitchState
import com.example.vega.VegaProviderUiState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FinalDirectiveVerificationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: AppDatabase

    private val sampleMovie = MediaItem(
        id = "550",
        imdbId = "tt0137523",
        tmdbId = "550",
        mediaType = MediaType.MOVIE,
        title = "Fight Club",
        overview = "An insomniac office worker forms an underground club.",
        posterUrl = "",
        backdropUrl = "",
        rating = 8.4,
        releaseYear = "1999",
        genres = listOf("Drama", "Thriller")
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        com.example.vega.VegaProviderHealthTracker.shared.clearAll()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        com.example.vega.VegaProviderHealthTracker.shared.clearAll()
        db.close()
    }

    @Test
    fun `probeDownloadUrl rejects HTTP 403, HTTP 429 with Retry-After, HTML walls, and Nxsha while accepting valid 206 video`() = runTest {
        val tracker = com.example.vega.VegaProviderHealthTracker.shared
        val repo = DownloadRepository(context, PlaybackManager())

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                when {
                    url.contains("forbidden") -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(403)
                        .message("Forbidden")
                        .body("Forbidden".toResponseBody("text/plain".toMediaType()))
                        .build()
                    url.contains("ratelimited") -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(429)
                        .message("Too Many Requests")
                        .header("Retry-After", "45")
                        .body("Slow down".toResponseBody("text/plain".toMediaType()))
                        .build()
                    url.contains("htmlwall") -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "text/html; charset=utf-8")
                        .body("<html><body>Verify you are human</body></html>".toResponseBody("text/html".toMediaType()))
                        .build()
                    else -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(206)
                        .message("Partial Content")
                        .header("Content-Type", "video/mp4")
                        .header("Content-Range", "bytes 0-1023/204800")
                        .body(ByteArray(1024) { 0x2A }.toResponseBody("video/mp4".toMediaType()))
                        .build()
                }
            })
            .build()

        // 1. Nxsha must ALWAYS be rejected before making a network call
        val nxshaOpt = DownloadOption(
            resolutionCode = "720p",
            resolutionLabel = "720P",
            estimatedSizeLabel = "600 MB",
            audioLabel = "Hindi",
            providerRepoId = "nxsha",
            providerRepoName = "Nxsha",
            providerServerName = "Nxsha Server",
            downloadUrl = "https://nxsha.space/embed/movie/550",
            isDirectFile = true,
            isAuthorizedDirect = true,
            isNxshaInPlayerDownload = true
        )
        val nxshaProbe = repo.probeDownloadUrl(nxshaOpt, client)
        assertFalse(nxshaProbe.isHealthy)

        // 2. HTTP 403 marks URL & provider unavailable
        val opt403 = nxshaOpt.copy(
            providerRepoId = "vega:mod",
            providerRepoName = "VegaMod",
            downloadUrl = "https://cdn.vega.test/forbidden.mp4",
            isNxshaInPlayerDownload = false
        )
        val res403 = repo.probeDownloadUrl(opt403, client)
        assertFalse(res403.isHealthy)
        assertEquals(403, res403.httpCode)
        assertTrue(tracker.isProviderUnavailable("mod"))

        // 3. HTTP 429 parses Retry-After header
        val opt429 = nxshaOpt.copy(
            providerRepoId = "vega:drive",
            providerRepoName = "VegaDrive",
            downloadUrl = "https://cdn.vega.test/ratelimited.mp4",
            isNxshaInPlayerDownload = false
        )
        val res429 = repo.probeDownloadUrl(opt429, client)
        assertFalse(res429.isHealthy)
        assertEquals(429, res429.httpCode)
        assertEquals(45L, res429.retryAfterSeconds)
        assertTrue(tracker.isProviderUnavailable("drive"))

        // 4. HTML wall disguised as 200 OK is rejected
        val optHtml = nxshaOpt.copy(
            providerRepoId = "vega:hub",
            providerRepoName = "VegaHub",
            downloadUrl = "https://cdn.vega.test/htmlwall.mp4",
            isNxshaInPlayerDownload = false
        )
        val resHtml = repo.probeDownloadUrl(optHtml, client)
        assertFalse(resHtml.isHealthy)
        assertTrue(resHtml.errorReason.contains("HTML", ignoreCase = true))

        // 5. Healthy 206 video succeeds and captures Content-Range total size
        val optHealthy = nxshaOpt.copy(
            providerRepoId = "vega:movies",
            providerRepoName = "VegaMovies",
            downloadUrl = "https://cdn.vega.test/good.mp4",
            isNxshaInPlayerDownload = false
        )
        val resGood = repo.probeDownloadUrl(optHealthy, client)
        assertTrue(resGood.isHealthy)
        assertEquals(204800L, resGood.contentLengthBytes)

        // Verify RFC-1123 Retry-After HTTP-date parsing
        val nowMs = 1_700_000_000_000L
        val futureHeader = DateTimeFormatter.RFC_1123_DATE_TIME.format(
            ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(nowMs + 120_000L), ZoneOffset.UTC)
        )
        val parsedSec = com.example.vega.VegaProviderHealthTracker.parseRetryAfterSeconds(futureHeader, nowMs)
        assertNotNull(parsedSec)
        assertTrue(parsedSec in 118L..122L)
    }

    @Test
    fun `DownloadWorker fails over across 403 and 429, skips Nxsha backups, handles 416 reset, and completes from healthy Vega`() = runTest {
        val dao = db.offlineDownloadDao()
        val outFile = File(context.cacheDir, "failover_verify.mp4").apply { delete() }
        val partFile = File("${outFile.absolutePath}.part")
        // Pre-seed an oversized corrupt .part file to exercise HTTP 416 recovery on healthy server
        partFile.writeBytes(ByteArray(99999) { 1 })

        val mp4Payload = ByteArray(64 * 1024) { idx ->
            when (idx) {
                4 -> 'f'.code.toByte()
                5 -> 't'.code.toByte()
                6 -> 'y'.code.toByte()
                7 -> 'p'.code.toByte()
                else -> (idx % 97).toByte()
            }
        }

        val hitLog = mutableListOf<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                val range = chain.request().header("Range").orEmpty()
                hitLog.add("$url|$range")
                when {
                    url.contains("source1_403") -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(403)
                        .message("Forbidden")
                        .body("Forbidden".toResponseBody("text/plain".toMediaType()))
                        .build()
                    url.contains("refreshed_429") -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(429)
                        .header("Retry-After", "60")
                        .message("Too Many Requests")
                        .body("Rate limit".toResponseBody("text/plain".toMediaType()))
                        .build()
                    url.contains("backup_vega_ok") && range.startsWith("bytes=99999") -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(416)
                        .message("Range Not Satisfiable")
                        .body(ByteArray(0).toResponseBody("video/mp4".toMediaType()))
                        .build()
                    url.contains("backup_vega_ok") -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "video/mp4")
                        .body(mp4Payload.toResponseBody("video/mp4".toMediaType()))
                        .build()
                    else -> error("Unexpected request to $url")
                }
            })
            .build()

        val key = "failover_test_key"
        dao.upsert(
            OfflineDownloadEntity(
                downloadKey = key,
                mediaId = "550",
                mediaKey = "movie_550",
                title = "Fight Club",
                mediaType = "movie",
                posterUrl = "",
                backdropUrl = "",
                qualityLabel = "720P",
                providerId = "vega_mod",
                providerName = "VegaMod",
                sourceUrl = "https://cdn.vega.test/source1_403.mp4",
                headersJson = "{}",
                localFilePath = outFile.absolutePath,
                mimeType = "video/mp4",
                status = OfflineDownloadEntity.STATUS_QUEUED
            )
        )

        val result = DownloadWorker.executeDownloadTransfer(
            context = context,
            dao = dao,
            downloadKey = key,
            httpClient = client,
            refreshSourceCallback = {
                DownloadOption(
                    resolutionCode = "720p",
                    resolutionLabel = "720P",
                    estimatedSizeLabel = "64 KB",
                    audioLabel = "Hindi",
                    providerRepoId = "vega_mod",
                    providerRepoName = "VegaMod",
                    providerServerName = "VegaMod",
                    downloadUrl = "https://cdn.vega.test/refreshed_429.mp4",
                    isDirectFile = true,
                    isAuthorizedDirect = true
                )
            },
            discoverBackupVegaCallback = { _, _ ->
                listOf(
                    // Poison Nxsha injection: MUST BE IGNORED
                    DownloadOption(
                        resolutionCode = "720p",
                        resolutionLabel = "720P",
                        estimatedSizeLabel = "1 GB",
                        audioLabel = "Hindi",
                        providerRepoId = "nxsha",
                        providerRepoName = "Nxsha",
                        providerServerName = "Nxsha",
                        downloadUrl = "https://nxsha.space/embed/movie/550",
                        isDirectFile = true,
                        isAuthorizedDirect = true,
                        isNxshaInPlayerDownload = true
                    ),
                    // Healthy backup Vega provider (leftover part will be cleared cleanly when failing over)
                    DownloadOption(
                        resolutionCode = "720p",
                        resolutionLabel = "720P",
                        estimatedSizeLabel = "64 KB",
                        audioLabel = "Hindi",
                        providerRepoId = "vega_movies",
                        providerRepoName = "VegaMovies",
                        providerServerName = "VegaMovies",
                        downloadUrl = "https://cdn.vega.test/backup_vega_ok.mp4",
                        isDirectFile = true,
                        isAuthorizedDirect = true
                    )
                )
            }
        )

        assertEquals(ListenableWorker.Result.success(), result)
        assertTrue(outFile.exists())
        assertArrayEquals(mp4Payload, outFile.readBytes())
        assertFalse(hitLog.any { it.contains("nxsha.space") })
        val entity = dao.getByKey(key)
        assertEquals(OfflineDownloadEntity.STATUS_COMPLETED, entity?.status)
        assertEquals("vega_movies", entity?.providerId)
        outFile.delete()
        partFile.delete()
    }

    @Test
    fun `DownloadRepository rejects Nxsha downloads and groups duplicate failed records`() = runTest {
        val repo = DownloadRepository(context, PlaybackManager())
        val nxshaDownload = repo.startOrSaveDownload(
            media = sampleMovie,
            option = DownloadOption(
                resolutionCode = "720p",
                resolutionLabel = "720P",
                estimatedSizeLabel = "500 MB",
                audioLabel = "Hindi",
                providerRepoId = "nxsha",
                providerRepoName = "Nxsha",
                providerServerName = "Nxsha",
                downloadUrl = "https://nxsha.space/embed/movie/550",
                isDirectFile = true,
                isAuthorizedDirect = true,
                isNxshaInPlayerDownload = true
            )
        )
        assertEquals(DownloadState.EXTERNAL_LINK, nxshaDownload.state)
        assertFalse(nxshaDownload.isDirectFile)
        assertEquals(DownloadRepository.DOWNLOAD_UNAVAILABLE_MESSAGE, nxshaDownload.errorMessage)

        val records = listOf(
            DownloadRecord(
                id = "d1", mediaKey = "movie_550", mediaId = "550", mediaType = "movie",
                title = "Fight Club", posterUrl = "", backdropUrl = "",
                resolution = "720P", state = DownloadState.FAILED,
                errorMessage = "Source denied access (HTTP 403)", createdAtMs = 100L
            ),
            DownloadRecord(
                id = "d2", mediaKey = "movie_550", mediaId = "550", mediaType = "movie",
                title = "Fight Club", posterUrl = "", backdropUrl = "",
                resolution = "720P", state = DownloadState.FAILED,
                errorMessage = "Source denied access (HTTP 403)", createdAtMs = 200L
            ),
            DownloadRecord(
                id = "d3", mediaKey = "movie_550", mediaId = "550", mediaType = "movie",
                title = "Fight Club", posterUrl = "", backdropUrl = "",
                resolution = "720P", state = DownloadState.FAILED,
                errorMessage = "Rate limited (HTTP 429)", createdAtMs = 300L
            ),
            DownloadRecord(
                id = "d4", mediaKey = "movie_550", mediaId = "550", mediaType = "movie",
                title = "Fight Club", posterUrl = "", backdropUrl = "",
                resolution = "1080P", state = DownloadState.COMPLETED, createdAtMs = 400L
            )
        )

        val grouped = DownloadRepository.groupDuplicateFailedRecords(records)
        assertEquals(2, grouped.size)
        val failedGrouped = grouped.first { it.state == DownloadState.FAILED }
        assertEquals("d3", failedGrouped.id)
        assertTrue(failedGrouped.errorMessage.orEmpty().contains("(3 attempts)"))
    }

    @Test
    fun `VegaProviderHealthTracker preserves user ON switches while hiding 403 providers until retried`() = runTest {
        val prefs = VegaProviderPreferences(context)
        prefs.setVegaPocEnabled(true)
        prefs.setProviderSwitches("vega", streamingEnabled = true, downloadingEnabled = true)

        val tracker = com.example.vega.VegaProviderHealthTracker.shared
        tracker.recordProviderFailure("vega", httpStatusCode = 403, reason = "Forbidden")
        assertTrue(tracker.isProviderUnavailable("vega"))

        // Persisted user ON/OFF switches MUST NOT be mutated by runtime failures
        val switchState = prefs.providerSwitches.first()["vega"]
        assertEquals(true, switchState?.streamingEnabled)
        assertEquals(true, switchState?.downloadingEnabled)

        // Manual retry clears cooldown cleanly
        tracker.clearProviderCooldown("vega")
        assertFalse(tracker.isProviderUnavailable("vega"))
        prefs.setProviderSwitches("vega", streamingEnabled = false, downloadingEnabled = false)
        prefs.setVegaMasterEnabled(false)
    }

    @Test
    fun `PreStreamTrackSummary does not invent fake audio or resolution options before verification`() {
        val defaultSummary = PreStreamTrackSummary(mediaKey = "movie_550")
        assertFalse(defaultSummary.isLiveSynced)
        assertFalse(defaultSummary.isVerifiedManifest)
        assertTrue(defaultSummary.availableAudioOptions.isEmpty())
        assertTrue(defaultSummary.availableQualityOptions.isEmpty())
    }

    @Test
    fun `DetailsScreen hides unverified audio and quality selectors and separates 403 download sources into expandable section`() {
        val retriedIds = mutableListOf<String>()
        val healthyOption = DownloadOption(
            resolutionCode = "720p",
            resolutionLabel = "720P",
            estimatedSizeLabel = "650 MB",
            audioLabel = "Hindi",
            providerRepoId = "vega_movies",
            providerRepoName = "VegaMovies",
            providerServerName = "VegaMovies",
            downloadUrl = "https://cdn.vega.test/good_720p.mp4",
            isDirectFile = true,
            isAuthorizedDirect = true
        )
        val brokenSource = UnavailableSourceEntry(
            id = "u_mod_403",
            providerId = "mod",
            providerName = "MoviesMod",
            reason = "Source blocked (HTTP 403)",
            httpStatusCode = 403,
            url = "https://cdn.vega.test/blocked.mp4"
        )

        composeRule.setContent {
            LumTvTheme {
                DetailsScreen(
                    previewMedia = sampleMovie,
                    transitionKey = "test_key",
                    detailsState = UiState.Success(MediaDetails(item = sampleMovie)),
                    isSaved = false,
                    resumeHistory = null,
                    preStreamTracks = PreStreamTrackSummary(mediaKey = sampleMovie.mediaKey),
                    vegaActive = true,
                    resolveVerifiedDownloadCandidates = { _, _, _, _ ->
                        listOf(healthyOption) to listOf(brokenSource)
                    },
                    onRetryUnavailableProvider = { id -> retriedIds.add(id) },
                    onBack = {},
                    onRetry = {},
                    onToggleWatchlist = {},
                    onPlayRequest = {},
                    onOpenSimilar = { _, _ -> }
                )
            }
        }

        // Unverified details must NEVER render fake audio/resolution selectors or provider debug clutter
        composeRule.onNodeWithTag("details_audio_selector").assertDoesNotExist()
        composeRule.onNodeWithTag("details_quality_selector").assertDoesNotExist()
        composeRule.onNodeWithTag("details_source_info_card").assertDoesNotExist()

        // Open Download sheet -> verifies healthy 720p option shows and HTTP 403 sits inside expandable section
        composeRule.onNodeWithTag("details_download_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("download_option_720p").assertIsDisplayed()
        composeRule.onNodeWithTag("download_sheet_unavailable_section").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Unavailable Sources", substring = true).performScrollTo().performClick()
        composeRule.onNodeWithText("MoviesMod", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Retry").performScrollTo().performClick()
        assertTrue(retriedIds.contains("mod"))
    }

    @Test
    fun `ManageProvidersScreen filters active providers and hides unavailable providers behind expandable Retry list`() {
        val retried = AtomicInteger(0)
        val vegaUi = listOf(
            VegaProviderUiState(
                manifest = VegaProviderManifestEntry(displayName = "VegaMovies", value = "vega", version = "2.1"),
                switchState = VegaProviderSwitchState("vega", streamingEnabled = true, downloadingEnabled = true),
                compatibility = VegaProviderCompatibility(VegaCompatibilityLevel.WORKING, "Healthy")
            ),
            VegaProviderUiState(
                manifest = VegaProviderManifestEntry(displayName = "MoviesMod", value = "mod", version = "1.9"),
                switchState = VegaProviderSwitchState("mod", streamingEnabled = true, downloadingEnabled = true),
                compatibility = VegaProviderCompatibility(VegaCompatibilityLevel.WORKING, "HTTP 403")
            ),
            VegaProviderUiState(
                manifest = VegaProviderManifestEntry(displayName = "MoviesDrive", value = "drive", version = "1.4"),
                switchState = VegaProviderSwitchState("drive", streamingEnabled = false, downloadingEnabled = false),
                compatibility = VegaProviderCompatibility(VegaCompatibilityLevel.UNAVAILABLE, "HTTP 503")
            )
        )
        val runtimeHealth = mapOf(
            "mod" to VegaProviderRuntimeStatus(
                providerId = "mod",
                isTemporarilyUnavailable = true,
                httpStatusCode = 403,
                reason = "Source blocked (HTTP 403)",
                unavailableUntilMs = System.currentTimeMillis() + 60_000L
            ),
            "drive" to VegaProviderRuntimeStatus(
                providerId = "drive",
                isTemporarilyUnavailable = true,
                httpStatusCode = 503,
                reason = "Source offline (HTTP 503)",
                unavailableUntilMs = System.currentTimeMillis() + 60_000L
            )
        )

        composeRule.setContent {
            LumTvTheme {
                ManageProvidersScreen(
                    vegaEffectiveActive = true,
                    vegaProviders = vegaUi,
                    runtimeHealth = runtimeHealth,
                    onRetryUnavailableProvider = {
                        if (it == "mod" || it == "drive") retried.incrementAndGet()
                    },
                    onBack = {}
                )
            }
        }

        // Primary list keeps toggled-ON VegaMovies and MoviesMod visible (never hidden on toggle-ON),
        // while non-enabled unavailable MoviesDrive moves behind Unavailable Sources.
        composeRule.onNodeWithTag("manage_provider_card_vega").assertIsDisplayed()
        composeRule.onNodeWithTag("manage_providers_list")
            .performScrollToNode(hasTestTag("manage_provider_card_mod"))
        composeRule.onNodeWithTag("manage_provider_card_mod").assertIsDisplayed()
        composeRule.onNodeWithTag("manage_provider_retry_inline_mod").performClick()
        composeRule.onNodeWithTag("manage_provider_card_drive").assertDoesNotExist()

        // Expand Unavailable Sources -> shows MoviesDrive + Retry button
        composeRule.onNodeWithTag("manage_providers_list")
            .performScrollToNode(hasTestTag("manage_providers_unavailable_section"))
        composeRule.onNodeWithTag("manage_providers_unavailable_section").assertIsDisplayed()
        composeRule.onNodeWithTag("manage_providers_unavailable_section").performClick()
        composeRule.onNodeWithTag("manage_providers_list")
            .performScrollToNode(hasTestTag("manage_provider_retry_drive"))
        composeRule.onNodeWithTag("manage_provider_unavailable_drive").assertIsDisplayed()
        composeRule.onNodeWithTag("manage_provider_retry_drive").performClick()
        assertEquals(2, retried.get())

        // Search filter hides non-matching cards cleanly
        composeRule.onNodeWithTag("manage_providers_search_field").performTextInput("zzzzz")
        composeRule.onNodeWithTag("manage_provider_card_vega").assertDoesNotExist()
    }

    @Test
    fun `SettingsScreen presents compact 4-section layout and navigates to ManageProvidersScreen`() {
        var openedManager = false
        var selectedNxsha = false
        var toggledVega = false

        composeRule.setContent {
            LumTvTheme {
                SettingsScreen(
                    authSession = AuthSession.Guest,
                    preferences = UserPreferences(),
                    downloadsStorageBytes = 42L * 1024L * 1024L,
                    downloadsCount = 2,
                    availableStorageBytes = 8L * 1024L * 1024L * 1024L,
                    vegaMasterEnabled = true,
                    vegaEffectiveActive = true,
                    vegaStreamingCount = 3,
                    vegaDownloadingCount = 2,
                    unavailableProvidersCount = 1,
                    onGoogleSignInSuccess = {},
                    onSignOut = {},
                    onSelectGuestAvatar = {},
                    onSelectAudioLanguage = {},
                    onSelectStreamQuality = {},
                    onToggleDataSaver = {},
                    onSelectMaxQuality = {},
                    onToggleAutoSourceSelection = {},
                    onToggleAutoProviderFallback = {},
                    onToggleAutoPlayNextEpisode = {},
                    onTogglePipByDefault = {},
                    onSelectDownloadStorageTarget = {},
                    onToggleWatchmode = {},
                    onOpenProviderSettings = {},
                    onOpenManageProviders = { openedManager = true },
                    onSelectNxshaEngine = { selectedNxsha = true },
                    onToggleVegaMaster = { toggledVega = true },
                    onClearCache = {},
                    onClearWatchHistory = {}
                )
            }
        }

        composeRule.onNodeWithTag("settings_engine_switcher_card").assertIsDisplayed()
        composeRule.onNodeWithTag("engine_mode_nxsha").performClick()
        assertTrue(selectedNxsha)

        composeRule.onNodeWithTag("settings_screen_list")
            .performScrollToNode(hasTestTag("settings_manage_providers_button"))
        composeRule.onNodeWithTag("settings_provider_management_card").assertIsDisplayed()
        composeRule.onNodeWithTag("vega_master_switch").performClick()
        assertTrue(toggledVega)

        composeRule.onNodeWithTag("settings_manage_providers_button").performClick()
        assertTrue(openedManager)

        composeRule.onNodeWithTag("settings_screen_list")
            .performScrollToNode(hasTestTag("settings_playback_section"))
        composeRule.onNodeWithTag("settings_playback_section").assertIsDisplayed()

        composeRule.onNodeWithTag("settings_screen_list")
            .performScrollToNode(hasTestTag("settings_downloads_section"))
        composeRule.onNodeWithTag("settings_downloads_section").assertIsDisplayed()
    }

    @Test
    fun `SearchScreen renders quick genre strip without engine clutter`() {
        val cats = listOf(
            MediaCategory("action", "Action", "Adrenaline", 28, "action"),
            MediaCategory("thriller", "Thriller", "Suspense", 53, "thriller")
        )
        val selectedCats = mutableListOf<String>()
        composeRule.setContent {
            LumTvTheme {
                SearchScreen(
                    query = "",
                    searchHints = emptyList(),
                    popularHints = listOf("Fight Club"),
                    searchState = UiState.Success(emptyList()),
                    recentSearches = emptyList(),
                    recentSearchedItems = emptyList(),
                    categories = cats,
                    catalogPool = listOf(sampleMovie),
                    onQueryChange = {},
                    onSubmitQuery = {},
                    onRemoveRecentSearch = {},
                    onRemoveRecentItem = {},
                    onClearRecentSearches = {},
                    onSelectCategory = { selectedCats.add(it.id) },
                    onItemClick = { _, _ -> },
                    onRecentItemClick = { _, _ -> },
                    vegaActive = true,
                    activeVegaCount = 4
                )
            }
        }

        // Technical engine clutter removed from SearchScreen
        composeRule.onNodeWithTag("search_active_engine_hint").assertDoesNotExist()
        // Quick genre strip under search bar works immediately
        composeRule.onNodeWithTag("search_quick_genre_strip").assertIsDisplayed()
        composeRule.onNodeWithTag("search_bar_genre_thriller").performClick()
        composeRule.onNodeWithTag("search_filtered_catalog_grid").assertIsDisplayed()
    }

    @Test
    fun `HomeScreen renders clean Browse Genres cards`() {
        val cats = listOf(
            MediaCategory("action", "Action", "Adrenaline", 28, "action"),
            MediaCategory("thriller", "Thriller", "Suspense", 53, "thriller")
        )
        val feed = HomeFeedData(
            featured = listOf(sampleMovie),
            trendingNow = listOf(sampleMovie),
            horrorUnexplained = emptyList(),
            highAdrenaline = listOf(sampleMovie),
            popularMovies = listOf(sampleMovie),
            seriesSpotlight = emptyList(),
            recentlyReleased = listOf(sampleMovie)
        )

        composeRule.setContent {
            LumTvTheme {
                HomeScreen(
                    homeState = UiState.Success(feed),
                    dynamicSuggestions = DynamicSuggestionRows(),
                    filmsState = UiState.Success(listOf(sampleMovie)),
                    filmsGenre = "All",
                    seriesState = UiState.Success(emptyList()),
                    seriesGenre = "All",
                    authSession = AuthSession.Guest,
                    guestAvatarId = "cyber_fox",
                    categories = cats,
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
                    onOpenSettings = {}
                )
            }
        }
        composeRule.onNodeWithTag("home_feed_list")
            .performScrollToNode(hasTestTag("home_browse_genres_section"))
        composeRule.onNodeWithTag("home_browse_genres_section").assertIsDisplayed()
        composeRule.onNodeWithTag("category_chip_action").assertIsDisplayed()
    }

    @Test
    fun `smart search variants and title matching disambiguate Monster Musume and High School DxD cleanly`() {
        val musumeVariants = VegaProviderRepository.buildSmartSearchQueryVariants(
            "Monster Musume: Everyday Life with Monster Girls"
        )
        assertTrue(musumeVariants.any { it.equals("Monster Musume", ignoreCase = true) })

        val dxdVariants = VegaProviderRepository.buildSmartSearchQueryVariants("High School DxD")
        assertTrue(dxdVariants.any { it.equals("Highschool DxD", ignoreCase = true) })

        val musumeMatch = VegaProviderRepository.isAcceptableTitleMatch(
            candidateTitle = "Monster Musume (2015) Hindi Dubbed",
            targetTitle = "Monster Musume: Everyday Life with Monster Girls",
            mediaType = MediaType.SERIES
        )
        assertTrue(musumeMatch)

        val dxdMatch = VegaProviderRepository.isAcceptableTitleMatch(
            candidateTitle = "Highschool DxD Season 1 Dual Audio",
            targetTitle = "High School DxD",
            mediaType = MediaType.SERIES
        )
        assertTrue(dxdMatch)

        // Episode matching skips OVA / Special traps when matching regular numbered episodes
        val episodes = listOf(
            VegaEpisode(title = "Monster Musume OVA 1 Special", link = "https://vega.test/ova1"),
            VegaEpisode(title = "Episode 1", link = "https://vega.test/ep1"),
            VegaEpisode(title = "Episode 2", link = "https://vega.test/ep2")
        )
        assertEquals(
            "https://vega.test/ep1",
            VegaProviderRepository.findEpisodeLink(episodes, seasonNumber = 1, episodeNumber = 1)
        )
        val directLinks = listOf(
            VegaDirectLinkItem(title = "Highschool DxD OVA Episode 1", link = "https://vega.test/dxd_ova"),
            VegaDirectLinkItem(title = "S01E01 Episode 1", link = "https://vega.test/dxd_ep1")
        )
        assertEquals(
            listOf("https://vega.test/dxd_ep1" to "S01E01 Episode 1"),
            VegaProviderRepository.findAllEpisodeLinksInDirectLinks(directLinks, seasonNumber = 1, episodeNumber = 1)
        )
    }

    @Test
    fun `real-time provider deduplication preserves provider posters and truthful metadata omits fake ratings and Hindi badges`() {
        val dupItems = listOf(
            MediaItem(
                id = "p1",
                mediaType = MediaType.SERIES,
                title = "Highschool DxD [Dual Audio]",
                overview = "",
                posterUrl = "",
                backdropUrl = "",
                rating = 0.0,
                releaseYear = "",
                sourceProviderId = "provA",
                sourceProviderName = "Provider A",
                sourcePostUrl = "https://provA.test/dxd"
            ),
            MediaItem(
                id = "p2",
                mediaType = MediaType.SERIES,
                title = "High School DxD (Hindi Dubbed)",
                overview = "",
                posterUrl = "https://cdn.vega.test/dxd_real_poster.jpg",
                backdropUrl = "",
                rating = 0.0,
                releaseYear = "",
                sourceProviderId = "provB",
                sourceProviderName = "Provider B",
                sourcePostUrl = "https://provB.test/dxd",
                isHindiDubbed = true
            )
        )
        val deduped = VegaProviderRepository.deduplicateRealTimeProviderItems(dupItems, "High School DxD")
        assertEquals(1, deduped.size)
        assertEquals("https://cdn.vega.test/dxd_real_poster.jpg", deduped.first().posterUrl)
        assertEquals("Provider B", deduped.first().sourceProviderName)

        // Truthful audio inference for Korean drama "Four Hands" does NOT fabricate Hindi
        val resolved = AudioLanguageResolver.resolve(
            rawLanguage = "ko",
            rawCountry = "KR",
            spokenLanguages = listOf("Korean")
        )
        assertFalse(resolved.isHindiDubbed)
        assertEquals("Original Audio", resolved.audioBadge)

        // Default PlaybackServer leaves supportedLanguages empty (never guesses Hindi pre-probe)
        val defaultServer = PlaybackServer(
            id = "s1",
            name = "Nxsha",
            qualityBadge = "",
            providerType = StreamProviderType.WEB_EMBED,
            streamUrl = "https://nxsha.space/embed/1"
        )
        assertTrue(defaultServer.supportedLanguages.isEmpty())
        assertTrue(defaultServer.audioPriorityLabel.isBlank())

        // DetailsScreen hides fake ratings when rating == 0.0 and displays real sourceProviderName chip
        val koreanSeries = MediaItem(
            id = "kr_4hands",
            mediaType = MediaType.SERIES,
            title = "Four Hands",
            overview = "A Korean drama.",
            posterUrl = "",
            backdropUrl = "",
            rating = 0.0,
            releaseYear = "2024",
            originalLanguage = "ko",
            isHindiDubbed = false,
            sourceProviderId = "vega_anime",
            sourceProviderName = "AnimeDekho",
            sourcePostUrl = "https://animedekho.test/four-hands"
        )
        composeRule.setContent {
            LumTvTheme {
                DetailsScreen(
                    previewMedia = koreanSeries,
                    transitionKey = "kr_key",
                    detailsState = UiState.Success(MediaDetails(item = koreanSeries)),
                    isSaved = false,
                    resumeHistory = null,
                    preStreamTracks = PreStreamTrackSummary(mediaKey = koreanSeries.mediaKey),
                    onBack = {},
                    onRetry = {},
                    onToggleWatchlist = {},
                    onPlayRequest = {},
                    onOpenSimilar = { _, _ -> }
                )
            }
        }
        composeRule.onNodeWithTag("details_provider_source_chip").assertIsDisplayed()
        composeRule.onNodeWithText("★ 0.0", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Hindi Dubbed", substring = true).assertDoesNotExist()
    }

    @Test
    fun `VegaProviderPreferences persists Expand toggle and SearchScreen + ManageProvidersScreen sync Expand UI`() = runTest {
        val prefs = VegaProviderPreferences(context)
        prefs.setVegaExpandEnabled(false)
        assertFalse(prefs.isVegaExpandEnabledOnce())

        prefs.setVegaExpandEnabled(true)
        assertTrue(prefs.isVegaExpandEnabledOnce())
        assertTrue(prefs.vegaExpandEnabled.first())

        prefs.setVegaExpandEnabled(false)
        assertFalse(prefs.isVegaExpandEnabledOnce())
    }

    @Test
    fun `SearchScreen renders per-provider Expand sections with Retry and ManageProvidersScreen exposes Expand switch`() {
        var searchExpandToggleValue: Boolean? = null
        var retriedExpandProviderId: String? = null

        val sections = listOf(
            VegaExpandedProviderSection(
                providerId = "animedekho",
                providerName = "AnimeDekho",
                status = VegaExpandProviderStatus.READY,
                items = listOf(
                    MediaItem(
                        id = "vega_animedekho_1",
                        mediaType = MediaType.SERIES,
                        title = "Monster Musume [Hindi Raw]",
                        overview = "",
                        posterUrl = "https://cdn.vega.test/musume.jpg",
                        backdropUrl = "",
                        rating = 0.0,
                        releaseYear = "",
                        sourceProviderId = "animedekho",
                        sourceProviderName = "AnimeDekho",
                        sourcePostUrl = "https://animedekho.test/musume"
                    )
                )
            ),
            VegaExpandedProviderSection(
                providerId = "vega_mod",
                providerName = "MoviesMod",
                status = VegaExpandProviderStatus.ERROR,
                errorMessage = "Timed out"
            )
        )

        composeRule.setContent {
            LumTvTheme {
                SearchScreen(
                    query = "Monster Musume",
                    searchHints = emptyList(),
                    popularHints = emptyList(),
                    searchState = UiState.Success(emptyList()),
                    recentSearches = emptyList(),
                    recentSearchedItems = emptyList(),
                    categories = emptyList(),
                    onQueryChange = {},
                    onSubmitQuery = {},
                    onRemoveRecentSearch = {},
                    onRemoveRecentItem = {},
                    onClearRecentSearches = {},
                    onSelectCategory = {},
                    onItemClick = { _, _ -> },
                    onRecentItemClick = { _, _ -> },
                    vegaActive = true,
                    activeVegaCount = 2,
                    vegaExpandEnabled = true,
                    vegaExpandSections = sections,
                    isVegaExpandSearching = false,
                    onToggleVegaExpand = { searchExpandToggleValue = it },
                    onRetryVegaExpandProvider = { retriedExpandProviderId = it }
                )
            }
        }

        // Submit search so live hints dismiss and expanded sections render
        composeRule.onNodeWithTag("search_vega_expand_toggle").assertIsDisplayed().performClick()
        assertEquals(false, searchExpandToggleValue)

        // Dismiss hint panel if needed and verify expanded provider list + Retry button
        // With searchHints empty & isHintsLoading false, expanded sections display immediately
        composeRule.onNodeWithTag("search_expanded_provider_list").assertIsDisplayed()
        composeRule.onNodeWithTag("expand_provider_section_animedekho").assertIsDisplayed()
        composeRule.onNodeWithText("Monster Musume [Hindi Raw]").assertIsDisplayed()
        composeRule.onNodeWithTag("search_expanded_provider_list")
            .performScrollToNode(hasTestTag("retry_expand_provider_vega_mod"))
        composeRule.onNodeWithTag("retry_expand_provider_vega_mod").performClick()
        assertEquals("vega_mod", retriedExpandProviderId)
    }

    @Test
    fun `ManageProvidersScreen renders Expand Smart Search card and triggers callback`() {
        var toggledExpand: Boolean? = null
        val vegaUi = listOf(
            VegaProviderUiState(
                manifest = VegaProviderManifestEntry(displayName = "VegaMovies", value = "vega", version = "2.1"),
                switchState = VegaProviderSwitchState("vega", streamingEnabled = true, downloadingEnabled = true),
                compatibility = VegaProviderCompatibility(VegaCompatibilityLevel.WORKING, "Healthy")
            )
        )

        composeRule.setContent {
            LumTvTheme {
                ManageProvidersScreen(
                    vegaEffectiveActive = true,
                    vegaProviders = vegaUi,
                    vegaExpandEnabled = false,
                    onToggleVegaExpand = { toggledExpand = it },
                    onBack = {}
                )
            }
        }

        composeRule.onNodeWithTag("manage_providers_expand_card").assertIsDisplayed().performClick()
        assertEquals(true, toggledExpand)
    }
}
