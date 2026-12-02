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
import androidx.test.core.app.ApplicationProvider
import com.example.data.playback.PlaybackProvider
import com.example.model.AudioLanguageResolver
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.ui.screens.enumerateAudioTracksWithTrackSelector
import com.example.vega.VegaDirectLinkItem
import com.example.vega.VegaEngineService
import com.example.vega.VegaJsRuntime
import com.example.vega.VegaLinkGroup
import com.example.vega.VegaMeta
import com.example.vega.VegaPost
import com.example.vega.VegaProviderManifestEntry
import com.example.vega.VegaProviderRepository
import com.example.vega.VegaProviderSwitchState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StrictStreamingAndAudioVerificationTest {

    @Test
    fun `rankMatchingPosts rejects unrelated Japanese movies and non-sequel Jailer when searching Jailer 2`() {
        val targetMedia = MediaItem(
            id = "tmdb_1289456",
            tmdbId = "1289456",
            imdbId = "tt31950011",
            mediaType = MediaType.MOVIE,
            title = "Jailer 2",
            overview = "Sequel to Jailer",
            posterUrl = "",
            backdropUrl = "",
            rating = 8.4,
            releaseYear = "2026"
        )

        val rawScrapedPosts = listOf(
            VegaPost(
                title = "Tokyo Courtroom Confession (2024) Japanese 720p WEB-DL",
                link = "https://vega.example.test/tokyo-courtroom",
                image = ""
            ),
            VegaPost(
                title = "Jailer (2023) Dual Audio [Hindi + Tamil] 1080p BluRay",
                link = "https://vega.example.test/jailer-2023",
                image = ""
            ),
            VegaPost(
                title = "The Jailer's Daughter (2022) English 720p",
                link = "https://vega.example.test/jailers-daughter",
                image = ""
            )
        )

        val matchedWhenUnreleased = VegaProviderRepository.rankMatchingPosts(
            posts = rawScrapedPosts,
            targetTitle = targetMedia.title,
            releaseYear = targetMedia.releaseYear,
            preferredAudioLang = "hi",
            mediaType = targetMedia.mediaType
        )
        assertTrue(
            "Expected zero false matches when only unrelated Japanese films or Jailer (2023) exist, got: $matchedWhenUnreleased",
            matchedWhenUnreleased.isEmpty()
        )

        val postsWithGenuineSequel = rawScrapedPosts + listOf(
            VegaPost(
                title = "Jailer 2 (2026) English Audio 720p WEB-DL",
                link = "https://vega.example.test/jailer-2-eng",
                image = ""
            ),
            VegaPost(
                title = "Jailer 2 (2026) Dual Audio [Hindi + Tamil] 480p 720p 1080p WEB-DL",
                link = "https://vega.example.test/jailer-2-hindi",
                image = ""
            )
        )

        val matchedWithSequel = VegaProviderRepository.rankMatchingPosts(
            posts = postsWithGenuineSequel,
            targetTitle = targetMedia.title,
            releaseYear = targetMedia.releaseYear,
            preferredAudioLang = "hi",
            mediaType = targetMedia.mediaType
        )
        assertEquals(2, matchedWithSequel.size)
        assertEquals(
            "https://vega.example.test/jailer-2-hindi",
            matchedWithSequel.first().link
        )
    }

    @Test
    fun `isAcceptableTitleMatch enforces sequel consistency and release year bounds`() {
        // "Jailer" must NEVER match "Jailer 2" and vice versa
        assertFalse(
            VegaProviderRepository.isAcceptableTitleMatch(
                candidateTitle = "Jailer (2023) Hindi Dual Audio 1080p",
                targetTitle = "Jailer 2",
                releaseYear = "2026",
                mediaType = MediaType.MOVIE
            )
        )
        assertFalse(
            VegaProviderRepository.isAcceptableTitleMatch(
                candidateTitle = "Jailer 2 (2026) Hindi Dual Audio 1080p",
                targetTitle = "Jailer",
                releaseYear = "2023",
                mediaType = MediaType.MOVIE
            )
        )
        // Roman numeral II matches 2
        assertTrue(
            VegaProviderRepository.isAcceptableTitleMatch(
                candidateTitle = "Jailer II (2026) Dual Audio [Hindi-Tamil] 1080p",
                targetTitle = "Jailer 2",
                releaseYear = "2026",
                mediaType = MediaType.MOVIE
            )
        )
        // Completely unrelated Japanese movie rejected
        assertFalse(
            VegaProviderRepository.isAcceptableTitleMatch(
                candidateTitle = "Shoplifters (2018) Japanese 720p BluRay",
                targetTitle = "Jailer 2",
                releaseYear = "2026",
                mediaType = MediaType.MOVIE
            )
        )
    }

    @Test
    fun `isProviderRelevantForMedia skips anime-only providers for live-action movies`() {
        val hianimeEntry = VegaProviderManifestEntry(
            displayName = "HiAnime",
            value = "hianime",
            version = "1.0",
            icon = "",
            type = "global",
            disabled = false
        )
        val tokyoEntry = VegaProviderManifestEntry(
            displayName = "TokyoInsider",
            value = "tokyoInsider",
            version = "1.0",
            icon = "",
            type = "global",
            disabled = false
        )
        val vegaMoviesEntry = VegaProviderManifestEntry(
            displayName = "VegaMovies",
            value = "vega",
            version = "2.5",
            icon = "",
            type = "global",
            disabled = false
        )

        val liveActionMovie = MediaItem(
            id = "tmdb_9901",
            tmdbId = "9901",
            mediaType = MediaType.MOVIE,
            title = "Jailer 2",
            overview = "Action movie",
            posterUrl = "",
            backdropUrl = "",
            rating = 8.1,
            releaseYear = "2026",
            genres = listOf("Action", "Thriller"),
            originalLanguage = "Tamil"
        )

        assertFalse(VegaProviderRepository.isProviderRelevantForMedia(hianimeEntry, liveActionMovie))
        assertFalse(VegaProviderRepository.isProviderRelevantForMedia(tokyoEntry, liveActionMovie))
        assertTrue(VegaProviderRepository.isProviderRelevantForMedia(vegaMoviesEntry, liveActionMovie))

        val animeSeries = MediaItem(
            id = "anilist_21",
            aniListId = "21",
            mediaType = MediaType.SERIES,
            title = "One Piece",
            overview = "Anime series",
            posterUrl = "",
            backdropUrl = "",
            rating = 9.0,
            releaseYear = "1999",
            genres = listOf("Anime", "Action"),
            originalLanguage = "Japanese"
        )
        assertTrue(VegaProviderRepository.isProviderRelevantForMedia(hianimeEntry, animeSeries))
    }

    @Test
    fun `VegaEngineService aggregates Hindi and English across 480p 720p 1080p groups and prioritizes Hindi`() = runTest {
        val entry = VegaProviderManifestEntry(
            displayName = "VegaMovies",
            value = "vega",
            version = "2.5",
            icon = "",
            type = "global",
            disabled = false
        )
        val switchState = VegaProviderSwitchState(
            providerId = "vega",
            streamingEnabled = true,
            downloadingEnabled = true
        )

        val meta = VegaMeta(
            title = "Jailer 2",
            type = "movie",
            imdbId = "tt31950011",
            linkList = listOf(
                VegaLinkGroup(
                    title = "Jailer 2 (2026) Dual Audio {Hindi-Tamil} WEB-DL",
                    quality = "Multi",
                    directLinks = listOf(
                        VegaDirectLinkItem(
                            title = "480p Hindi Dubbed",
                            link = "https://hub.example.test/dl/hindi-480",
                            quality = "480p"
                        ),
                        VegaDirectLinkItem(
                            title = "720p Hindi Dubbed",
                            link = "https://hub.example.test/dl/hindi-720",
                            quality = "720p"
                        ),
                        VegaDirectLinkItem(
                            title = "1080p Hindi Dubbed",
                            link = "https://hub.example.test/dl/hindi-1080",
                            quality = "1080p"
                        )
                    )
                ),
                VegaLinkGroup(
                    title = "Jailer 2 (2026) English Audio WEB-DL",
                    quality = "1080p",
                    directLinks = listOf(
                        VegaDirectLinkItem(
                            title = "720p English",
                            link = "https://hub.example.test/dl/eng-720",
                            quality = "720p"
                        ),
                        VegaDirectLinkItem(
                            title = "1080p English",
                            link = "https://hub.example.test/dl/eng-1080",
                            quality = "1080p"
                        )
                    )
                )
            )
        )

        val scriptSource = """
            exports.getStream = async function({ link, type }) {
              if (link.indexOf("hindi-480") !== -1) {
                return [{ server: "HubCloud", link: "https://cdn.example.test/jailer2_hi_480.mp4", type: "mp4", quality: "480p" }];
              }
              if (link.indexOf("hindi-720") !== -1) {
                return [{ server: "HubCloud", link: "https://cdn.example.test/jailer2_hi_720.mp4", type: "mp4", quality: "720p" }];
              }
              if (link.indexOf("hindi-1080") !== -1) {
                return [{ server: "HubCloud", link: "https://cdn.example.test/jailer2_hi_1080.mkv", type: "mkv", quality: "1080p" }];
              }
              if (link.indexOf("eng-720") !== -1) {
                return [{ server: "PixelDrain", link: "https://cdn.example.test/jailer2_en_720.mp4", type: "mp4", quality: "720p" }];
              }
              if (link.indexOf("eng-1080") !== -1) {
                return [{ server: "PixelDrain", link: "https://cdn.example.test/jailer2_en_1080.mp4", type: "mp4", quality: "1080p" }];
              }
              return [];
            };
        """.trimIndent()

        val engine = VegaEngineService(jsRuntime = VegaJsRuntime())

        val streamBundle = engine.resolveForStreaming(
            providerEntry = entry,
            switchState = switchState,
            scriptSource = scriptSource,
            meta = meta,
            preferredAudioLang = "hi",
            preferredQuality = "720p"
        ).getOrThrow()

        val servers = streamBundle.playbackServers
        assertEquals("Expected all 5 multi-resolution Hindi & English servers", 5, servers.size)
        // Unique IDs so no server is lost in UI lists
        assertEquals(5, servers.map { it.id }.distinct().size)

        // Top server should be Hindi 720p (matches preferredAudioLang="hi" and preferredQuality="720p")
        assertEquals("Hindi", servers.first().audioPriorityLabel)
        assertEquals("720p", servers.first().resolutionLabel)

        val resolvedResolutions = servers.map { it.resolutionLabel }.toSet()
        assertTrue(resolvedResolutions.containsAll(setOf("480p", "720p", "1080p")))

        val resolvedAudioLabels = servers.map { it.audioPriorityLabel }.toSet()
        assertTrue(resolvedAudioLabels.containsAll(setOf("Hindi", "English")))

        // Verify Vega downloading also aggregates all 5 direct file options
        val downloadBundle = engine.resolveForDownloading(
            providerEntry = entry,
            switchState = switchState,
            scriptSource = scriptSource,
            meta = meta,
            preferredAudioLang = "hi",
            preferredQuality = "720p"
        ).getOrThrow()

        val downloads = downloadBundle.downloadOptions
        assertEquals(5, downloads.size)
        assertEquals("Hindi", downloads.first().audioLabel)
        assertEquals("720p", downloads.first().resolutionCode)
        assertTrue(downloads.all { it.isAuthorizedDirect && it.isDirectFile && !it.isNxshaInPlayerDownload })
    }

    @OptIn(UnstableApi::class)
    @Test
    fun `undetermined single track defaults to Original Audio or server audio label and never invents English`() {
        val unknownLangProfile = AudioLanguageResolver.resolve(
            rawLanguage = null,
            rawCountry = null,
            genres = listOf("Action"),
            hasImdbId = false,
            rating = 7.0,
            title = "Mystery Film"
        )
        assertEquals("", unknownLangProfile.originalLanguage)
        assertFalse(unknownLangProfile.spokenLanguages.contains("English"))
        assertEquals("Original Audio", unknownLangProfile.audioBadge)

        val mediaWithUnknownOrigin = MediaItem(
            id = "vega_post_1",
            mediaType = MediaType.MOVIE,
            title = "Jailer 2",
            overview = "",
            posterUrl = "",
            backdropUrl = "",
            rating = 8.0,
            releaseYear = "2026"
        )
        val provider = PlaybackProvider()
        assertEquals(
            "Original Audio",
            provider.resolveTruthfulAudioLabelForMedia(mediaWithUnknownOrigin, "hi")
        )

        val context = ApplicationProvider.getApplicationContext<Context>()
        val trackSelector = DefaultTrackSelector(context)
        val undFormat = Format.Builder()
            .setId("1")
            .setSampleMimeType(MimeTypes.AUDIO_AAC)
            .setLanguage("und")
            .setChannelCount(2)
            .build()
        val group = TrackGroup("und_group", undFormat)
        val tracks = Tracks(
            listOf(
                Tracks.Group(
                    group,
                    false,
                    intArrayOf(C.FORMAT_HANDLED),
                    booleanArrayOf(true)
                )
            )
        )

        // Default fallbackLabel must be "Original Audio", not "English"
        val enumeratedDefault = enumerateAudioTracksWithTrackSelector(
            trackSelector = trackSelector,
            currentTracks = tracks,
            playbackProvider = provider
        )
        assertEquals(1, enumeratedDefault.size)
        assertEquals("Original Audio", enumeratedDefault.first().languageLabel)

        // When server explicitly provides Hindi audio metadata, single und track uses "Hindi"
        val enumeratedHindiServer = enumerateAudioTracksWithTrackSelector(
            trackSelector = trackSelector,
            currentTracks = tracks,
            playbackProvider = provider,
            fallbackLabel = "Hindi"
        )
        assertEquals(1, enumeratedHindiServer.size)
        assertEquals("Hindi", enumeratedHindiServer.first().languageLabel)
        assertEquals("hi", enumeratedHindiServer.first().languageCode)
    }

    @Test
    fun `IMDb-aware post ranking and collection year filtering pick exact movie and populate downloads in single pass`() = runTest {
        // 1. Verify Cinemeta/AutoEmbed post ranking rejects 1961 TV series (tt0054518) when 2012 movie (tt0848228) is requested
        val cinemetaPosts = listOf(
            VegaPost(
                title = "The Avengers",
                link = "https://v3-cinemeta.strem.io/meta/series/tt0054518.json",
                image = ""
            ),
            VegaPost(
                title = "The Avengers",
                link = "https://v3-cinemeta.strem.io/meta/movie/tt0848228.json",
                image = ""
            )
        )
        val rankedCinemeta = VegaProviderRepository.rankMatchingPosts(
            posts = cinemetaPosts,
            targetTitle = "The Avengers",
            releaseYear = "2012",
            preferredAudioLang = "hi",
            mediaType = MediaType.MOVIE,
            targetImdb = "tt0848228"
        )
        assertEquals(1, rankedCinemeta.size)
        assertEquals("https://v3-cinemeta.strem.io/meta/movie/tt0848228.json", rankedCinemeta.first().link)

        // 2. Verify Collection post ("The Avengers Collection (2012-2019)") matches 2012 movie and filters out 2015/2018/2019 sequels
        val collectionMeta = VegaMeta(
            title = "Download The Avengers Collection (2012-2019) Dual Audio {Hindi-English} 480p 720p 1080p",
            type = "movie",
            linkList = listOf(
                VegaLinkGroup(
                    title = "Download The Avengers (2012) Dual Audio {Hindi-English}",
                    directLinks = listOf(
                        VegaDirectLinkItem(title = "480p", link = "https://nex.test/avengers_2012_480", quality = "480p"),
                        VegaDirectLinkItem(title = "720p", link = "https://nex.test/avengers_2012_720", quality = "720p"),
                        VegaDirectLinkItem(title = "1080p", link = "https://nex.test/avengers_2012_1080", quality = "1080p")
                    )
                ),
                VegaLinkGroup(
                    title = "Download Avengers: Age of Ultron (2015) Dual Audio {Hindi-English}",
                    directLinks = listOf(
                        VegaDirectLinkItem(title = "1080p", link = "https://nex.test/ultron_2015_1080", quality = "1080p")
                    )
                ),
                VegaLinkGroup(
                    title = "Download Avengers: Infinity War (2018) Dual Audio {Hindi-English}",
                    directLinks = listOf(
                        VegaDirectLinkItem(title = "1080p", link = "https://nex.test/infinity_2018_1080", quality = "1080p")
                    )
                )
            )
        )
        val collectionScript = """
            exports.getStream = async function({ link }) {
              if (link.includes("2012_480")) return [{ server: "GoogleCDN", link: "https://cdn.test/2012_hi_480p.mkv", type: "mkv", quality: "480p" }];
              if (link.includes("2012_720")) return [{ server: "GoogleCDN", link: "https://cdn.test/2012_hi_720p.mkv", type: "mkv", quality: "720p" }];
              if (link.includes("2012_1080")) return [{ server: "GoogleCDN", link: "https://cdn.test/2012_hi_1080p.mkv", type: "mkv", quality: "1080p" }];
              if (link.includes("2015") || link.includes("2018")) return [{ server: "WrongSequel", link: "https://cdn.test/wrong_sequel.mkv", type: "mkv", quality: "1080p" }];
              return [];
            };
        """.trimIndent()

        val engine = VegaEngineService(jsRuntime = VegaJsRuntime())
        val entry = VegaProviderManifestEntry(displayName = "VMovies", value = "vega")
        val sw = VegaProviderSwitchState("vega", streamingEnabled = true, downloadingEnabled = true)

        val bundle = engine.resolveForStreaming(
            providerEntry = entry,
            switchState = sw,
            scriptSource = collectionScript,
            meta = collectionMeta,
            preferredAudioLang = "hi",
            preferredQuality = "1080p",
            targetYear = "2012"
        ).getOrThrow()

        assertEquals(3, bundle.playbackServers.size)
        assertTrue(bundle.playbackServers.none { it.streamUrl.contains("wrong_sequel") })
        assertEquals("1080p", bundle.playbackServers.first().resolutionLabel)
        assertEquals("Hindi", bundle.playbackServers.first().audioPriorityLabel)
        // Single-pass extraction: downloadOptions must also be populated when downloadingEnabled = true
        assertEquals(3, bundle.downloadOptions.size)
        assertEquals("1080p", bundle.downloadOptions.first().resolutionCode)
        assertEquals("Hindi", bundle.downloadOptions.first().audioLabel)
    }

    @OptIn(UnstableApi::class)
    @Test
    fun `applyPreferredAudioCascade and NxshaAudioPolicy select Hindi first and fall back to English when Hindi is unavailable`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val trackSelector = DefaultTrackSelector(context)

        val jaFormat = Format.Builder()
            .setId("a_ja")
            .setSampleMimeType(MimeTypes.AUDIO_AAC)
            .setLanguage("ja")
            .setLabel("Japanese")
            .setChannelCount(2)
            .build()
        val hiFormat = Format.Builder()
            .setId("a_hi")
            .setSampleMimeType(MimeTypes.AUDIO_AAC)
            .setLanguage("und")
            .setLabel("Audio 2 [HIN]")
            .setChannelCount(6)
            .build()
        val enFormat = Format.Builder()
            .setId("a_en")
            .setSampleMimeType(MimeTypes.AUDIO_AAC)
            .setLanguage("en")
            .setLabel("English 5.1")
            .setChannelCount(6)
            .build()

        // Case 1: Stream has Japanese, Hindi, and English -> Hindi must be chosen when preferredLang = "hi"
        val groupWithHindi = TrackGroup("multi_hi", jaFormat, hiFormat, enFormat)
        val tracksWithHindi = Tracks(
            listOf(
                Tracks.Group(
                    groupWithHindi,
                    false,
                    intArrayOf(C.FORMAT_HANDLED, C.FORMAT_HANDLED, C.FORMAT_HANDLED),
                    booleanArrayOf(true, false, false)
                )
            )
        )
        val pickedHindi = com.example.ui.screens.applyPreferredAudioCascade(
            tracks = tracksWithHindi,
            trackSelector = trackSelector,
            preferredLang = "hi"
        )
        assertEquals("hi", pickedHindi)
        val overrideHindi = trackSelector.parameters.overrides[groupWithHindi]
        assertEquals(listOf(1), overrideHindi?.trackIndices)

        // Case 2: Stream has Japanese and English only (no Hindi) -> English must be automatically selected as fallback
        val groupNoHindi = TrackGroup("multi_no_hi", jaFormat, enFormat)
        val tracksNoHindi = Tracks(
            listOf(
                Tracks.Group(
                    groupNoHindi,
                    false,
                    intArrayOf(C.FORMAT_HANDLED, C.FORMAT_HANDLED),
                    booleanArrayOf(true, false)
                )
            )
        )
        val pickedFallbackEng = com.example.ui.screens.applyPreferredAudioCascade(
            tracks = tracksNoHindi,
            trackSelector = trackSelector,
            preferredLang = "hi"
        )
        assertEquals("en", pickedFallbackEng)
        val overrideEng = trackSelector.parameters.overrides[groupNoHindi]
        assertEquals(listOf(1), overrideEng?.trackIndices)

        // Case 3: NxshaAudioPolicy.findPreferredAudioTrackIndex cascades Hindi -> English for embed streams
        val embedTracksWithHindi = listOf(0 to "Japanese", 1 to "Hindi Dubbed", 2 to "English")
        assertEquals(
            1,
            com.example.data.playback.NxshaAudioPolicy.findPreferredAudioTrackIndex(
                detectedAudioTracks = embedTracksWithHindi,
                preferredLangCode = "hi"
            )
        )
        val embedTracksWithoutHindi = listOf(0 to "Japanese", 1 to "Tamil", 2 to "English [ENG]")
        assertEquals(
            2,
            com.example.data.playback.NxshaAudioPolicy.findPreferredAudioTrackIndex(
                detectedAudioTracks = embedTracksWithoutHindi,
                preferredLangCode = "hi"
            )
        )
    }

    @Test
    fun `when Vega is OFF PlaybackProvider resolves Nxsha servers with Hindi priority router and English fallback`() {
        val provider = PlaybackProvider()
        val media = MediaItem(
            id = "tmdb_1289456",
            tmdbId = "1289456",
            imdbId = "tt31950011",
            mediaType = MediaType.MOVIE,
            title = "Jailer 2",
            overview = "Action thriller",
            posterUrl = "",
            backdropUrl = "",
            rating = 8.4,
            releaseYear = "2026"
        )

        val nxshaServers = provider.resolveServers(
            media = media,
            preferredLang = "hi",
            preferredQuality = "720p"
        )
        assertTrue("Expected multiple Nxsha mirrors when Vega is OFF", nxshaServers.size >= 4)
        // Primary server must target Nxsha Multi-Lang with lang=hi
        val primary = nxshaServers.first()
        assertTrue(primary.streamUrl.contains("nxsha.space/embed/movie/"))
        assertTrue(primary.streamUrl.contains("lang=hi"))
        assertEquals("Hindi", primary.audioPriorityLabel)
        assertEquals("720p", primary.resolutionLabel)
        assertTrue(primary.availableQualities.containsAll(listOf("480p", "720p", "1080p")))

        // Must also include Nxsha Auto router (?lang=hi) and English fallback mirror (?lang=en)
        assertTrue(nxshaServers.any { it.id == "nxsha_0_router_hi" && it.streamUrl.contains("lang=hi") })
        assertTrue(nxshaServers.any { it.id == "nxsha_en_fallback" && it.streamUrl.contains("lang=en") && it.audioPriorityLabel == "English" })
    }
}
