package com.example

import android.content.Context
import android.graphics.Rect
import androidx.test.core.app.ApplicationProvider
import com.example.data.catalog.MultiApiIntegrationService
import com.example.data.download.DownloadRepository
import com.example.data.playback.ApiHubManager
import com.example.data.playback.PlaybackManager
import com.example.data.playback.PlaybackProvider
import com.example.data.playback.ProviderRegistry
import com.example.model.CastMember
import com.example.model.DownloadStorageTarget
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.UserPreferences
import com.example.model.WatchHistoryItem
import com.example.model.WatchlistItem
import com.example.ui.player.PipHelper
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

    @Test
    fun `watchlist and history items preserve imdbId when converting to MediaItem`() {
        val watchlistItem = WatchlistItem(
            id = "movie_tt8178634",
            mediaId = "tt8178634",
            mediaType = "MOVIE",
            title = "RRR",
            posterUrl = "https://example.com/rrr.jpg",
            backdropUrl = "https://example.com/rrr_bg.jpg",
            releaseYear = "2022",
            rating = 8.0
        )
        val mediaFromWatchlist = watchlistItem.toMediaItem()
        assertEquals("tt8178634", mediaFromWatchlist.imdbId)
        assertEquals("tt8178634", mediaFromWatchlist.resolvedExternalId)
        assertEquals(MediaType.MOVIE, mediaFromWatchlist.mediaType)

        val historyItem = WatchHistoryItem(
            id = "series_tt6473300",
            mediaId = "tt6473300",
            mediaType = "SERIES",
            title = "Mirzapur",
            seasonNumber = 1,
            episodeNumber = 2,
            positionMs = 60_000L,
            durationMs = 120_000L
        )
        val mediaFromHistory = historyItem.toMediaItem()
        assertEquals("tt6473300", mediaFromHistory.imdbId)
        assertEquals(0.5f, historyItem.progressFraction, 0.01f)
    }

    @Test
    fun `cast member stores name character role and portrait url`() {
        val cast = CastMember(
            name = "Shah Rukh Khan",
            role = "Vikram Rathore",
            photoUrl = "https://image.tmdb.org/t/p/w342/profile.jpg"
        )
        assertEquals("Shah Rukh Khan", cast.name)
        assertEquals("Vikram Rathore", cast.role)
        assertNotNull(cast.photoUrl)
    }

    @Test
    fun `nxsha-only resolution configures nxsha hubs and registry with zero legacy providers`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val apiHubManager = ApiHubManager(context)
        val hubs = apiHubManager.hubs.value
        assertEquals(2, hubs.size)
        assertTrue(hubs.any { it.id == ApiHubManager.HUB_NXSHA_MOVIES && it.enabled })
        assertTrue(hubs.any { it.id == ApiHubManager.HUB_NXSHA_TV && it.enabled })
        assertTrue(hubs.none { it.id.contains("moviebox", ignoreCase = true) })
        assertTrue(hubs.none { it.repoUrl.contains("jikan.moe", ignoreCase = true) })

        val registry = ProviderRegistry(context)
        val nxsha = registry.providers.value.first { it.id == "nxsha" }
        assertTrue(nxsha.enabled)
        assertTrue(registry.providers.value.none { it.id == "movieBoxWeb" || it.id == "castle" })

        val playbackManager = PlaybackManager()
        val downloadRepo = DownloadRepository(
            context = context,
            playbackManager = playbackManager,
            storageTargetProvider = { UserPreferences().downloadStorageTarget }
        )
        assertNotNull(downloadRepo)
        assertEquals(DownloadStorageTarget.APP_PRIVATE, UserPreferences().downloadStorageTarget)

        val sampleMedia = MediaItem(
            id = "579974",
            tmdbId = "579974",
            imdbId = "tt8178634",
            mediaType = MediaType.MOVIE,
            title = "RRR",
            overview = "",
            posterUrl = "",
            backdropUrl = "",
            rating = 8.0,
            releaseYear = "2022",
            isHindiDubbed = true,
            originalLanguage = "Hindi"
        )
        val provider = PlaybackProvider()
        val servers = provider.resolveServers(
            media = sampleMedia,
            preferredLang = "hi",
            preferredQuality = "2160p Ultra 4K"
        )
        assertTrue(servers.isNotEmpty())
        assertTrue(servers.any { it.id.startsWith("nxsha_") })
        assertEquals("2160p", provider.resolveResolutionCode("2160p Ultra 4K"))
    }

    @Test
    fun `tvmaze anilist and opensubtitles parsers preserve attribution id isolation and subtitle priority`() {
        val service = MultiApiIntegrationService()

        val tvMazeJson = JSONObject(
            """
            {
              "id": 82,
              "name": "Game of Thrones",
              "language": "English",
              "premiered": "2011-04-17",
              "averageRuntime": 60,
              "genres": ["Drama", "Fantasy"],
              "rating": { "average": 8.9 },
              "externals": { "imdb": "tt0944947" },
              "image": { "original": "http://static.tvmaze.com/uploads/images/original_untouched/got.jpg" }
            }
            """.trimIndent()
        )
        val parsedTv = service.parseTvMazeShowJson(tvMazeJson)
        assertNotNull(parsedTv)
        assertNull(parsedTv?.tmdbId)
        assertEquals("82", parsedTv?.tvMazeId)
        assertEquals("tt0944947", parsedTv?.imdbId)
        assertTrue(parsedTv?.attributionNote?.contains("CC BY-SA") == true)

        val episodes = service.parseTvMazeEpisodesJson(
            JSONArray("""[{"season":1,"number":1,"name":"Winter Is Coming","runtime":62}]"""),
            tvMazeId = "82"
        )
        assertEquals(1, episodes.size)
        assertEquals("Winter Is Coming", episodes.first().title)

        val aniJson = JSONObject(
            """
            {
              "id": 16498,
              "format": "TV",
              "season": "SPRING",
              "seasonYear": 2013,
              "episodes": 25,
              "averageScore": 85,
              "genres": ["Action", "Drama"],
              "title": { "english": "Attack on Titan", "romaji": "Shingeki no Kyojin" },
              "coverImage": { "large": "https://s4.anilist.co/file/anilistcdn/media/anime/aot.jpg" },
              "characters": {
                "edges": [{"role": "MAIN", "node": {"name": {"full": "Eren Yeager"}}}]
              },
              "recommendations": {
                "nodes": [{"mediaRecommendation": {"id": 1535, "title": {"english": "Death Note"}, "averageScore": 84, "episodes": 37}}]
              }
            }
            """.trimIndent()
        )
        val (aniItem, aniExt) = service.parseAniListMediaDetailJson(aniJson)
        assertNotNull(aniItem)
        assertEquals("16498", aniItem?.aniListId)
        assertNull(aniItem?.tmdbId)
        assertTrue(aniExt?.isMetadataOnly == true)
        assertEquals("Eren Yeager", aniExt?.characters?.firstOrNull()?.name)
        assertEquals("Death Note", aniExt?.recommendations?.firstOrNull()?.title)

        val openSubsJson = JSONObject(
            """
            {
              "data": [
                {
                  "id": "101",
                  "attributes": {
                    "language": "en",
                    "release": "Bluray.EN",
                    "download_count": 900,
                    "files": [{"file_id": 1001, "file_name": "movie.en.vtt"}]
                  }
                },
                {
                  "id": "102",
                  "attributes": {
                    "language": "hi",
                    "release": "WEB-DL.HI",
                    "download_count": 250,
                    "files": [{"file_id": 1002, "file_name": "movie.hi.srt"}]
                  }
                }
              ]
            }
            """.trimIndent()
        )
        val subs = service.parseOpenSubtitlesSearchJson(openSubsJson)
        assertEquals(2, subs.size)
        assertEquals("hi", subs.first().languageCode)
        assertEquals("srt", subs.first().format)
        assertEquals("en", subs[1].languageCode)
        assertEquals("vtt", subs[1].format)
        assertTrue(subs.all { !it.isAudioTrack })
    }

    @Test
    fun `pip aspect ratio preserves 16_9 21_9 4_3 portrait and safely clamps extremes`() {
        val r16x9 = PipHelper.computeClampedAspectRatio(1920, 1080)
        assertEquals(16f / 9f, r16x9.toFloat(), 0.01f)

        val r21x9 = PipHelper.computeClampedAspectRatio(2560, 1080)
        assertEquals(2560f / 1080f, r21x9.toFloat(), 0.02f)

        val r4x3 = PipHelper.computeClampedAspectRatio(1440, 1080)
        assertEquals(4f / 3f, r4x3.toFloat(), 0.01f)

        val rPortrait = PipHelper.computeClampedAspectRatio(1080, 1920)
        assertEquals(9f / 16f, rPortrait.toFloat(), 0.01f)

        val rUltraWide = PipHelper.computeClampedAspectRatio(4000, 1000)
        assertTrue(rUltraWide.toFloat() <= 2.381f)

        val rUltraTall = PipHelper.computeClampedAspectRatio(400, 2000)
        assertTrue(rUltraTall.toFloat() >= 0.419f)

        val rZero = PipHelper.computeClampedAspectRatio(0, 0)
        assertEquals(16f / 9f, rZero.toFloat(), 0.01f)
    }

    @Test
    fun `pip params on android 12 plus configures auto enter remote actions and source rect`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sourceBounds = Rect(0, 0, 1920, 1080)

        val playingParams = PipHelper.buildPipParams(
            context = context,
            isPlaying = true,
            autoEnterEnabled = true,
            videoWidth = 1920,
            videoHeight = 1080,
            sourceRectHint = sourceBounds
        )
        assertTrue(playingParams.isAutoEnterEnabled)
        assertTrue(playingParams.isSeamlessResizeEnabled)
        assertEquals(sourceBounds, playingParams.sourceRectHint)
        assertEquals(3, playingParams.actions.size)
        assertEquals("Rewind 10s", playingParams.actions[0].title.toString())
        assertEquals("Pause", playingParams.actions[1].title.toString())
        assertEquals("Forward 10s", playingParams.actions[2].title.toString())

        val pausedParams = PipHelper.buildPipParams(
            context = context,
            isPlaying = false,
            autoEnterEnabled = false,
            videoWidth = 1080,
            videoHeight = 1920,
            sourceRectHint = Rect(0, 0, 1080, 1920)
        )
        assertFalse(pausedParams.isAutoEnterEnabled)
        assertEquals(3, pausedParams.actions.size)
        assertEquals("Play", pausedParams.actions[1].title.toString())
    }

    @Test
    fun `pip params build safely for 4_3 aspect ratio content`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val params = PipHelper.buildPipParams(
            context = context,
            isPlaying = true,
            autoEnterEnabled = true,
            videoWidth = 1440,
            videoHeight = 1080,
            sourceRectHint = Rect(0, 0, 1440, 1080)
        )
        assertNotNull(params)
        assertEquals(3, params.actions.size)
        assertEquals("Rewind 10s", params.actions[0].title.toString())
        assertEquals("Pause", params.actions[1].title.toString())
        assertEquals("Forward 10s", params.actions[2].title.toString())
    }
}
