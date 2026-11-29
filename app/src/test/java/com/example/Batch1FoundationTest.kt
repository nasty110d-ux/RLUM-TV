package com.example

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.AppError
import com.example.data.catalog.CatalogRepository
import com.example.data.catalog.HomeFeedData
import com.example.data.local.AppDatabase
import com.example.data.local.ContinueWatchingRepository
import com.example.data.local.OfflineDownloadEntity
import com.example.data.local.OfflineLibraryRepository
import com.example.data.playback.NxshaLiveTrackStore
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.WatchHistoryItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class Batch1FoundationTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun appError_failoverEligibility_strictlyFollowsPolicy() {
        assertTrue(AppError.Network("timeout", isOffline = false).isEligibleForProviderFallback)
        assertFalse(AppError.Network("offline", isOffline = true).isEligibleForProviderFallback)
        assertTrue(AppError.Http(500, "Internal").isEligibleForProviderFallback)
        assertTrue(AppError.Http(503, "Unavailable").isEligibleForProviderFallback)
        assertTrue(AppError.Empty("No sources").isEligibleForProviderFallback)

        // NEVER auto-fallback on Auth, ContentNotFound, or 4xx client errors
        assertFalse(AppError.Auth("Invalid token").isEligibleForProviderFallback)
        assertFalse(AppError.ContentNotFound("tt12345").isEligibleForProviderFallback)
        assertFalse(AppError.Http(401, "Unauthorized").isEligibleForProviderFallback)
        assertFalse(AppError.Http(403, "Forbidden").isEligibleForProviderFallback)
        assertFalse(AppError.Http(404, "Not found").isEligibleForProviderFallback)
        assertFalse(AppError.Http(429, "Rate limited").isEligibleForProviderFallback)
    }

    @Test
    fun nxshaLiveTrackStore_persistsAndRestoresRealTimeAudioAndResolutionSnapshots() {
        val store = NxshaLiveTrackStore(context)
        store.record(
            mediaKey = "movie_tt15239678",
            audioTracks = listOf("hi" to "Hindi", "en" to "English"),
            activeAudioLabel = "Hindi",
            activeAudioCode = "hi",
            availableHeights = listOf(480, 720, 1080),
            activeHeight = 1080,
            bitrateKbps = 4200
        )

        // Verify in-memory and cold-start SharedPreferences reload both return exact live tracks
        val reloadedStore = NxshaLiveTrackStore(context)
        val snap = reloadedStore.get("movie_tt15239678")
        assertNotNull(snap)
        assertEquals(listOf("hi" to "Hindi", "en" to "English"), snap!!.audioTracks)
        assertEquals("Hindi", snap.activeAudioLabel)
        assertEquals("hi", snap.activeAudioCode)
        assertEquals(listOf(1080, 720, 480), snap.availableHeights)
        assertEquals(1080, snap.activeHeight)
        assertEquals(4200, snap.bitrateKbps)
    }

    @Test
    fun dynamicSuggestions_adaptToNewReleasesAndWatchHistoryGenres() {
        val scifiMovieNew = MediaItem(
            id = "tt1001", imdbId = "tt1001", mediaType = MediaType.MOVIE,
            title = "Nova Horizon", overview = "", posterUrl = "https://img/1.jpg", backdropUrl = "",
            rating = 8.4, releaseYear = "2026", genres = listOf("Sci-Fi", "Action")
        )
        val scifiMoviePick = MediaItem(
            id = "tt1002", imdbId = "tt1002", mediaType = MediaType.MOVIE,
            title = "Quantum Drift", overview = "", posterUrl = "https://img/2.jpg", backdropUrl = "",
            rating = 8.1, releaseYear = "2025", genres = listOf("Sci-Fi")
        )
        val comedyMovie = MediaItem(
            id = "tt1003", imdbId = "tt1003", mediaType = MediaType.MOVIE,
            title = "Sunny Laughs", overview = "", posterUrl = "https://img/3.jpg", backdropUrl = "",
            rating = 7.2, releaseYear = "2022", genres = listOf("Comedy")
        )
        val scifiSeriesNew = MediaItem(
            id = "tt2001", imdbId = "tt2001", mediaType = MediaType.SERIES,
            title = "Orbital Protocol", overview = "", posterUrl = "https://img/4.jpg", backdropUrl = "",
            rating = 8.7, releaseYear = "2026", genres = listOf("Sci-Fi", "Thriller")
        )

        val feed = HomeFeedData(
            featured = listOf(scifiMovieNew, scifiSeriesNew),
            trendingNow = listOf(scifiMovieNew, scifiMoviePick, comedyMovie, scifiSeriesNew),
            highAdrenaline = listOf(scifiMovieNew),
            horrorUnexplained = emptyList(),
            popularMovies = listOf(scifiMovieNew, scifiMoviePick, comedyMovie),
            seriesSpotlight = listOf(scifiSeriesNew),
            recentlyReleased = listOf(scifiMovieNew),
            newReleaseMovies = listOf(scifiMovieNew),
            newReleaseSeries = listOf(scifiSeriesNew)
        )

        val history = listOf(
            WatchHistoryItem(
                id = scifiMovieNew.mediaKey,
                mediaId = scifiMovieNew.id,
                mediaType = "MOVIE",
                title = scifiMovieNew.title,
                positionMs = 115_000L,
                durationMs = 120_000L,
                completed = true
            )
        )

        val rows = CatalogRepository.buildDynamicSuggestions(
            feed = feed,
            watchHistory = history,
            watchlist = emptyList(),
            recentSearched = emptyList()
        )

        assertTrue(rows.freshNewReleases.any { it.id == "tt1001" })
        assertTrue(rows.freshNewReleases.any { it.id == "tt2001" })
        assertEquals("Nova Horizon", rows.becauseYouWatchedTitle)
        assertTrue(rows.becauseYouWatchedItems.any { it.id == "tt1002" || it.id == "tt2001" })
        assertTrue(rows.suggestedMovies.all { it.mediaType == MediaType.MOVIE })
        assertTrue(rows.suggestedSeries.all { it.mediaType == MediaType.SERIES })
        assertEquals("tt1002", rows.suggestedMovies.first().id)
    }

    @Test
    fun roomDatabase_offlineDownloadsAndContinueWatching_persistAndRecover() = runTest {
        val downloadDao = db.offlineDownloadDao()
        val offlineRepo = OfflineLibraryRepository(downloadDao)

        val tempFile = File(context.cacheDir, "test_movie.mp4").apply { writeText("video-bytes") }
        val key = OfflineDownloadEntity.buildDownloadKey(mediaId = "tt15239678", mediaType = "movie")
        val entity = OfflineDownloadEntity(
            downloadKey = key,
            mediaId = "tt15239678",
            mediaKey = "movie_tt15239678",
            title = "Dune: Part Two",
            mediaType = "movie",
            posterUrl = "",
            backdropUrl = "",
            qualityLabel = "1080p",
            sourceUrl = "https://cdn.example/dune.mp4",
            localFilePath = tempFile.absolutePath,
            status = OfflineDownloadEntity.STATUS_DOWNLOADING,
            bytesDownloaded = 100L,
            totalBytes = 1000L
        )
        downloadDao.upsert(entity)
        assertTrue(offlineRepo.isDuplicate(key))

        // App-kill recovery pauses interrupted DOWNLOADING items
        offlineRepo.recoverInterruptedDownloads()
        assertEquals(OfflineDownloadEntity.STATUS_PAUSED, downloadDao.getByKey(key)?.status)

        // Complete & verify file integrity
        downloadDao.updateStatus(key, OfflineDownloadEntity.STATUS_COMPLETED)
        assertTrue(offlineRepo.verifyFileIntegrity(key))

        // Delete removes both disk file and Room row
        offlineRepo.deleteOfflineItem(key)
        assertFalse(tempFile.exists())
        assertNull(downloadDao.getByKey(key))

        // Continue Watching + per-content audio override
        val cwRepo = ContinueWatchingRepository(db.continueWatchingDao())
        val sampleMedia = MediaItem(
            id = "tt15239678",
            mediaType = MediaType.MOVIE,
            title = "Dune: Part Two",
            overview = "Epic sci-fi",
            posterUrl = "",
            backdropUrl = "",
            rating = 8.5,
            releaseYear = "2024"
        )
        cwRepo.saveProgress(sampleMedia, positionMs = 125_000L, durationMs = 600_000L, providerName = "Nxsha")
        cwRepo.saveAudioOverride(sampleMedia, "en")

        val saved = cwRepo.getResumeEntry(sampleMedia.mediaKey)
        assertNotNull(saved)
        assertEquals(125_000L, saved!!.positionMs)
        assertEquals("en", saved.preferredAudioLang)
        assertEquals(1, cwRepo.continueWatchingItems.first().size)
    }
}
