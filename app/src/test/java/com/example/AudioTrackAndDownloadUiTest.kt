package com.example

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.OfflineDownloadEntity
import com.example.data.playback.PlaybackProvider
import com.example.model.AudioLanguageResolver
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.service.DownloadWorker
import com.example.ui.screens.enumerateAudioTracksWithTrackSelector
import com.example.ui.screens.selectAudioTrackWithTrackSelector
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AudioTrackAndDownloadUiTest {

    @Test
    fun `AudioLanguageResolver recognizes TMDB ISO hi code and spokenLanguages Hindi`() {
        val tmdbHindiMovie = AudioLanguageResolver.resolve(
            rawLanguage = "hi",
            rawCountry = null,
            genres = listOf("Action", "Drama"),
            hasImdbId = true,
            rating = 8.1,
            title = "Kill"
        )
        assertTrue(tmdbHindiMovie.isHindiDubbed)
        assertEquals("Hindi", tmdbHindiMovie.originalLanguage)
        assertEquals("Hindi Dubbed", tmdbHindiMovie.audioBadge)

        val multiSpokenHindi = AudioLanguageResolver.resolve(
            rawLanguage = "en",
            rawCountry = null,
            genres = listOf("Sci-Fi"),
            hasImdbId = true,
            rating = 8.4,
            title = "Dune: Part Two",
            spokenLanguages = listOf("English", "Hindi"),
            originCountries = listOf("US")
        )
        assertTrue(multiSpokenHindi.isHindiDubbed)
        assertTrue(multiSpokenHindi.spokenLanguages.contains("Hindi"))
        assertTrue(multiSpokenHindi.spokenLanguages.contains("English"))

        val pureEnglish = AudioLanguageResolver.resolve(
            rawLanguage = "en",
            rawCountry = "US",
            genres = listOf("Drama"),
            hasImdbId = true,
            rating = 9.3,
            title = "The Shawshank Redemption",
            spokenLanguages = listOf("English")
        )
        assertFalse(pureEnglish.isHindiDubbed)
        assertEquals("English", pureEnglish.originalLanguage)
        assertEquals("Original Audio", pureEnglish.audioBadge)
    }

    @Test
    fun `PlaybackProvider maps ISO 639-2 and BCP-47 tags to clean Hindi English Original Audio policy`() {
        val provider = PlaybackProvider()
        assertEquals("hi", provider.mapLanguageNameToCode("hin"))
        assertEquals("hi", provider.mapLanguageNameToCode("hi-IN"))
        assertEquals("en", provider.mapLanguageNameToCode("eng"))
        assertEquals("default", provider.mapLanguageNameToCode("jpn"))
        assertEquals("Hindi", provider.resolveAudioTrackLabel("hin"))
        assertEquals("Hindi", provider.resolveAudioTrackLabel("hi-IN"))
        assertEquals("English", provider.resolveAudioTrackLabel("eng"))
        assertEquals("Original Audio", provider.resolveAudioTrackLabel("jpn"))

        val item = MediaItem(
            id = "991",
            tmdbId = "991",
            mediaType = MediaType.MOVIE,
            title = "Sample Action",
            overview = "",
            posterUrl = "",
            backdropUrl = "",
            rating = 7.5,
            releaseYear = "2024",
            isHindiDubbed = true,
            originalLanguage = "English",
            spokenLanguages = listOf("English", "Hindi")
        )
        val options = provider.resolveTruthfulAudioOptionsForMedia(item)
        assertTrue(options.any { it.first == "hi" && it.second == "Hindi" })
        assertTrue(options.any { it.first == "en" && it.second == "English" })
        assertTrue(options.any { it.first == "default" && it.second == "Original Audio" })
        assertEquals("hi", provider.resolveAvailableAudioCodeForMedia(item, "hi"))
    }

    @OptIn(UnstableApi::class)
    @Test
    fun `enumerateAudioTracksWithTrackSelector labels ISO-639-2 tracks and toggles TrackSelectionOverride`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val trackSelector = DefaultTrackSelector(context)

        val hindiFormat = Format.Builder()
            .setId("a_hin")
            .setSampleMimeType(MimeTypes.AUDIO_AAC)
            .setLanguage("hin")
            .setChannelCount(6)
            .setAverageBitrate(256_000)
            .build()
        val englishFormat = Format.Builder()
            .setId("a_eng")
            .setSampleMimeType(MimeTypes.AUDIO_AAC)
            .setLanguage("eng")
            .setChannelCount(2)
            .setAverageBitrate(128_000)
            .build()

        val audioGroup = TrackGroup("audio_group", hindiFormat, englishFormat)
        val tracks = Tracks(
            listOf(
                Tracks.Group(
                    audioGroup,
                    /* adaptiveSupported = */ false,
                    intArrayOf(C.FORMAT_HANDLED, C.FORMAT_HANDLED),
                    booleanArrayOf(false, true)
                )
            )
        )

        val enumerated = enumerateAudioTracksWithTrackSelector(
            trackSelector = trackSelector,
            currentTracks = tracks,
            playbackProvider = PlaybackProvider(),
            fallbackLabel = "English",
            preferredLangCode = "hi"
        )

        assertTrue(enumerated.any { it.isAutoOption })
        val hindiItem = enumerated.firstOrNull { !it.isAutoOption && it.languageCode == "hi" }
        val englishItem = enumerated.firstOrNull { !it.isAutoOption && it.languageCode == "en" }
        assertEquals("Hindi", hindiItem?.languageLabel)
        assertTrue(hindiItem?.secondaryDetail?.contains("5.1 Surround") == true)
        assertTrue(hindiItem?.secondaryDetail?.contains("AAC") == true)
        assertEquals("English", englishItem?.languageLabel)
        assertTrue(englishItem?.secondaryDetail?.contains("Stereo") == true)

        // Toggle Hindi override via DefaultTrackSelector
        selectAudioTrackWithTrackSelector(trackSelector, hindiItem!!)
        val overrideAfterHindi = trackSelector.parameters.overrides[audioGroup]
        assertEquals(listOf(0), overrideAfterHindi?.trackIndices)

        val afterSelectEnum = enumerateAudioTracksWithTrackSelector(
            trackSelector = trackSelector,
            currentTracks = tracks,
            playbackProvider = PlaybackProvider(),
            fallbackLabel = "English",
            preferredLangCode = "hi"
        )
        assertTrue(afterSelectEnum.first { it.languageCode == "hi" && !it.isAutoOption }.isSelected)
        assertFalse(afterSelectEnum.first { it.isAutoOption }.isSelected)

        // Clear override via Auto option
        val autoItem = afterSelectEnum.first { it.isAutoOption }
        selectAudioTrackWithTrackSelector(trackSelector, autoItem)
        assertTrue(trackSelector.parameters.overrides.values.none { it.type == C.TRACK_TYPE_AUDIO })
    }

    @Test
    fun `DownloadWorker executeDownloadTransfer emits WorkManager progress percentages 0 to 100`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.offlineDownloadDao()
            val outFile = File(context.cacheDir, "wm_progress_test.mp4").apply {
                if (exists()) delete()
            }
            val payload = ByteArray(128 * 1024) { (it % 127).toByte() }
            val fakeClient = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(payload.toResponseBody("video/mp4".toMediaType()))
                        .build()
                })
                .build()

            val key = "wm_test_key_1"
            dao.upsert(
                OfflineDownloadEntity(
                    downloadKey = key,
                    mediaId = "550",
                    mediaKey = "movie_550",
                    title = "Progress Test",
                    mediaType = "movie",
                    posterUrl = "",
                    backdropUrl = "",
                    qualityLabel = "480P",
                    providerName = "Direct",
                    sourceUrl = "https://cdn.example.com/test.mp4",
                    headersJson = "{}",
                    localFilePath = outFile.absolutePath,
                    mimeType = "video/mp4",
                    status = OfflineDownloadEntity.STATUS_QUEUED
                )
            )

            val reportedPercents = mutableListOf<Int>()
            val result = DownloadWorker.executeDownloadTransfer(
                context = context,
                dao = dao,
                downloadKey = key,
                httpClient = fakeClient,
                onProgressReport = { _, _, pct, _ ->
                    reportedPercents.add(pct)
                }
            )

            assertEquals(androidx.work.ListenableWorker.Result.success(), result)
            assertTrue("Expected initial 0% and final 100% progress reports, got $reportedPercents", reportedPercents.contains(0))
            assertTrue("Expected 100% completion progress report, got $reportedPercents", reportedPercents.contains(100))
            val saved = dao.getByKey(key)
            assertEquals(OfflineDownloadEntity.STATUS_COMPLETED, saved?.status)
            assertEquals(100, saved?.progressPercent)
            outFile.delete()
        } finally {
            db.close()
        }
    }
}
