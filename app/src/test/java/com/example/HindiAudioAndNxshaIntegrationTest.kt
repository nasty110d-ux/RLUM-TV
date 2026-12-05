package com.example

import com.example.data.playback.CentralProviderManager
import com.example.data.playback.NxshaAudioPolicy
import com.example.data.playback.NxshaProvider
import com.example.data.playback.PlaybackProvider
import com.example.model.AudioLanguageResolver
import com.example.model.AudioTrackStatus
import com.example.model.EpisodeItem
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.PlayerLaunchRequest
import com.example.model.UserPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * End-to-end verification of all 7 Automatic Hindi Audio & Nxsha Embed API scenarios:
 * 1. Confirmed Hindi-dubbed movie.
 * 2. Movie without Hindi dubbing (no false Hindi badges from title, country, or subtitles).
 * 3. Multilingual movie (canonical MbPly-[Multi-Lang] URL, Hindi audio + independent English subtitles).
 * 4. Multi-season TV show (/embed/tv/{ID}/{SEASON}/{EPISODE} with lang=hi&sub=en).
 * 5. Consecutive episodes & autoplay preserving audio/quality/subtitle preferences.
 * 6. Server fallback without forced one_server=true blocking failover.
 * 7. Track-unavailable graceful status (never falsely claiming Hindi Audio Selected).
 */
class HindiAudioAndNxshaIntegrationTest {

    private val playbackProvider = PlaybackProvider()

    @Test
    fun scenario1_confirmedHindiDubbedMovie_showsTruthfulBadgeAndHindiAudioSelected() {
        val profile = AudioLanguageResolver.resolve(
            rawLanguage = "en",
            rawCountry = "US",
            spokenLanguages = listOf("English", "Hindi"),
            title = "Dune: Part Two",
            hasImdbId = true
        )
        assertTrue(profile.isHindiDubbed)
        assertEquals("Hindi Dubbed", profile.audioBadge)

        val tracks = listOf(0 to "English", 1 to "Hindi")
        val targetIdx = NxshaAudioPolicy.findPreferredAudioTrackIndex(tracks, "hi")
        assertEquals(1, targetIdx)

        // Before switching -> Hindi Audio Available (truthful: not yet selected)
        assertEquals(
            AudioTrackStatus.HINDI_AVAILABLE,
            NxshaAudioPolicy.resolveTrackStatus(
                detectedAudioTracks = tracks,
                activeAudioIndex = 0,
                preferredLangCode = "hi",
                autoSelectionEnabled = true,
                hasConfirmedHindiMetadata = true
            )
        )

        // After switching -> Hindi Audio Selected
        assertEquals(
            AudioTrackStatus.HINDI_SELECTED,
            NxshaAudioPolicy.resolveTrackStatus(
                detectedAudioTracks = tracks,
                activeAudioIndex = 1,
                preferredLangCode = "hi",
                autoSelectionEnabled = true,
                hasConfirmedHindiMetadata = true
            )
        )
    }

    @Test
    fun scenario2_movieWithoutHindiDubbing_neverLabelsHindiFromTitleCountryOrSubtitles() {
        // Country = India, Title = RRR, Hindi Subtitles present — still NOT Hindi audio!
        val profile = AudioLanguageResolver.resolve(
            rawLanguage = "te",
            rawCountry = "India",
            spokenLanguages = listOf("Telugu", "Hindi Subtitles", "Hindi (CC)"),
            title = "RRR",
            hasImdbId = true
        )
        assertFalse(profile.isHindiDubbed)
        assertEquals("Original Audio", profile.audioBadge)

        // Even when player exposes tracks with Hindi Subtitles mixed in, subtitles are ignored
        val tracks = listOf(0 to "English", 1 to "Hindi Subtitles", 2 to "Japanese")
        assertEquals(0, NxshaAudioPolicy.findPreferredAudioTrackIndex(tracks, "hi"))
        val tracksNoHindiOrEng = listOf(0 to "Telugu", 1 to "Hindi Subtitles", 2 to "Japanese")
        // With Hindi > English > Original cascade, Hindi Subtitles (index 1) is ignored and Original audio (index 0) is selected
        assertEquals(0, NxshaAudioPolicy.findPreferredAudioTrackIndex(tracksNoHindiOrEng, "hi"))
        // If only subtitle tracks exist, findPreferredAudioTrackIndex returns null
        assertNull(NxshaAudioPolicy.findPreferredAudioTrackIndex(listOf(0 to "Hindi Subtitles", 1 to "Hindi (CC)"), "hi"))
        assertEquals(
            AudioTrackStatus.HINDI_UNAVAILABLE,
            NxshaAudioPolicy.resolveTrackStatus(
                detectedAudioTracks = tracks,
                activeAudioIndex = 0,
                preferredLangCode = "hi",
                autoSelectionEnabled = true,
                hasConfirmedHindiMetadata = false
            )
        )
        assertEquals("Hindi Audio Unavailable", AudioTrackStatus.HINDI_UNAVAILABLE.displayLabel)
    }

    @Test
    fun scenario3_multilingualMovie_buildsExactCanonicalNxshaUrlAndKeepsSubtitlesIndependent() {
        val fightClub = MediaItem(
            id = "550",
            tmdbId = "550",
            mediaType = MediaType.MOVIE,
            title = "Fight Club",
            overview = "An insomniac office worker forms an underground fight club.",
            posterUrl = "",
            backdropUrl = "",
            rating = 8.4,
            releaseYear = "1999",
            isHindiDubbed = false, // Even without TMDb Hindi metadata, lang=hi must still be requested!
            originalLanguage = "English"
        )

        val canonical = NxshaProvider.buildEmbedUrl(
            mediaType = MediaType.MOVIE,
            contentId = "550",
            lang = "hi",
            sub = "en",
            server = NxshaProvider.DEFAULT_MULTI_LANG_SERVER,
            oneServer = false,
            disableDlButton = true,
            disableAppAd = true
        )
        assertEquals(
            "https://nxsha.space/embed/movie/550?lang=hi&sub=en&server=MbPly-%5BMulti-Lang%5D&disable_dl_button=true&disable_app_ad=true",
            canonical
        )

        val servers = playbackProvider.resolveServers(
            media = fightClub,
            preferredLang = "hi",
            preferredSub = "en",
            nxshaDisableDownloadButton = true,
            nxshaDisableAppAd = true
        )
        assertTrue(servers.isNotEmpty())
        assertEquals(canonical, servers.first().streamUrl)

        // Changing subtitle to off keeps lang=hi completely independent
        val noSubServers = playbackProvider.resolveServers(
            media = fightClub,
            preferredLang = "hi",
            preferredSub = "off",
            nxshaDisableDownloadButton = true,
            nxshaDisableAppAd = true
        )
        assertTrue(noSubServers.first().streamUrl.contains("lang=hi"))
        assertFalse(noSubServers.first().streamUrl.contains("sub="))
    }

    @Test
    fun scenario4_multiSeasonTvShow_requestsHindiAudioAndEnglishSubtitlesAcrossSeasons() {
        val tvShow = MediaItem(
            id = "1399",
            tmdbId = "1399",
            mediaType = MediaType.SERIES,
            title = "Game of Thrones",
            overview = "Nine noble families fight for control.",
            posterUrl = "",
            backdropUrl = "",
            rating = 8.4,
            releaseYear = "2011",
            isHindiDubbed = false,
            originalLanguage = "English"
        )

        val s1e1 = playbackProvider.resolveServers(
            media = tvShow,
            seasonNumber = 1,
            episodeNumber = 1,
            preferredLang = "hi",
            preferredSub = "en"
        )
        assertEquals(
            "https://nxsha.space/embed/tv/1399/1/1?lang=hi&sub=en&server=MbPly-%5BMulti-Lang%5D&disable_dl_button=true&disable_app_ad=true",
            s1e1.first().streamUrl
        )

        val s4e9 = playbackProvider.resolveServers(
            media = tvShow,
            seasonNumber = 4,
            episodeNumber = 9,
            preferredLang = "hi",
            preferredSub = "en"
        )
        assertEquals(
            "https://nxsha.space/embed/tv/1399/4/9?lang=hi&sub=en&server=MbPly-%5BMulti-Lang%5D&disable_dl_button=true&disable_app_ad=true",
            s4e9.first().streamUrl
        )
    }

    @Test
    fun scenario5_consecutiveEpisodesAndAutoplay_preserveLanguageAndQualityPreferences() {
        val prefs = UserPreferences()
        assertEquals("hi", prefs.preferredAudioLanguage)
        assertEquals("en", prefs.preferredSubtitleLanguage)
        assertTrue(prefs.autoAudioSelectionEnabled)

        val ep1 = EpisodeItem("ep1", 1, 1, "Pilot", "", "", 45, "2008-01-20")
        val ep2 = EpisodeItem("ep2", 1, 2, "Second Episode", "", "", 46, "2008-01-27")
        val show = MediaItem(
            id = "1396",
            tmdbId = "1396",
            mediaType = MediaType.SERIES,
            title = "Breaking Bad",
            overview = "",
            posterUrl = "",
            backdropUrl = "",
            rating = 9.5,
            releaseYear = "2008"
        )

        val reqEp1 = PlayerLaunchRequest(
            media = show,
            seasonNumber = 1,
            episodeNumber = 1,
            episodeTitle = ep1.title,
            episodesInSeason = listOf(ep1, ep2),
            initialAudioLang = prefs.preferredAudioLanguage,
            initialResolution = "720p"
        )
        val reqEp2Autoplay = reqEp1.copy(
            seasonNumber = ep2.seasonNumber,
            episodeNumber = ep2.episodeNumber,
            episodeTitle = ep2.title,
            resumePositionMs = 0L,
            initialAudioLang = reqEp1.initialAudioLang,
            initialResolution = reqEp1.initialResolution
        )

        assertEquals("hi", reqEp2Autoplay.initialAudioLang)
        assertEquals("720p", reqEp2Autoplay.initialResolution)

        val ep2Servers = playbackProvider.resolveServers(
            media = reqEp2Autoplay.media,
            seasonNumber = reqEp2Autoplay.seasonNumber,
            episodeNumber = reqEp2Autoplay.episodeNumber,
            preferredLang = reqEp2Autoplay.initialAudioLang!!,
            preferredSub = prefs.preferredSubtitleLanguage
        )
        assertTrue(ep2Servers.first().streamUrl.startsWith("https://nxsha.space/embed/tv/1399").not())
        assertTrue(ep2Servers.first().streamUrl.startsWith("https://nxsha.space/embed/tv/1396/1/2"))
        assertTrue(ep2Servers.first().streamUrl.contains("lang=hi"))
        assertTrue(ep2Servers.first().streamUrl.contains("sub=en"))
    }

    @Test
    fun scenario6_serverFallback_switchesToSupportedAlternateWithoutForcedOneServerLock() {
        val movie = MediaItem(
            id = "550",
            tmdbId = "550",
            mediaType = MediaType.MOVIE,
            title = "Fight Club",
            overview = "",
            posterUrl = "",
            backdropUrl = "",
            rating = 8.4,
            releaseYear = "1999"
        )
        val servers = playbackProvider.resolveServers(
            media = movie,
            preferredLang = "hi",
            preferredSub = "en",
            nxshaOneServerOnly = false
        )
        assertTrue("Expected primary + fallback servers", servers.size >= 2)
        // None of the default servers force one_server=true so Nxsha internal fallback remains enabled
        assertTrue(servers.none { it.streamUrl.contains("one_server=true") })

        val manager = CentralProviderManager(playbackProvider = playbackProvider)
        val fallback = manager.selectNextFallback(servers, failedServerIds = setOf(servers.first().id))
        assertTrue(fallback != null && fallback.id != servers.first().id)
        assertTrue(fallback!!.streamUrl.contains("lang=hi"))
        assertTrue(fallback.streamUrl.contains("sub=en"))
    }

    @Test
    fun scenario7_trackInfoUnavailable_reportsHindiPreferredNeverFalselyClaimingSelected() {
        // When embedded player does not expose track list, status is Hindi Preferred — NOT Hindi Audio Selected
        val statusNoMeta = NxshaAudioPolicy.resolveTrackStatus(
            detectedAudioTracks = emptyList(),
            activeAudioIndex = -1,
            preferredLangCode = "hi",
            autoSelectionEnabled = true,
            hasConfirmedHindiMetadata = false
        )
        assertEquals(AudioTrackStatus.HINDI_PREFERRED, statusNoMeta)
        assertEquals("Hindi Preferred", statusNoMeta.displayLabel)

        // When metadata confirms Hindi dubbing but player doesn't expose active track yet
        val statusWithMeta = NxshaAudioPolicy.resolveTrackStatus(
            detectedAudioTracks = emptyList(),
            activeAudioIndex = -1,
            preferredLangCode = "hi",
            autoSelectionEnabled = true,
            hasConfirmedHindiMetadata = true
        )
        assertEquals(AudioTrackStatus.HINDI_DUBBED, statusWithMeta)
        assertEquals("Hindi Dubbed", statusWithMeta.displayLabel)

        // When automatic selection is turned off and user chose Original Audio
        val statusOriginal = NxshaAudioPolicy.resolveTrackStatus(
            detectedAudioTracks = emptyList(),
            activeAudioIndex = -1,
            preferredLangCode = "default",
            autoSelectionEnabled = false,
            hasConfirmedHindiMetadata = false
        )
        assertEquals(AudioTrackStatus.ORIGINAL_AUDIO, statusOriginal)
        assertEquals("Original Audio", statusOriginal.displayLabel)
    }
}
