package com.example

import com.example.data.catalog.CatalogRepository
import com.example.data.download.DownloadRepository
import com.example.data.playback.ApiHubManager
import com.example.data.playback.CentralProviderManager
import com.example.data.playback.ConnectionKind
import com.example.data.playback.EmbedStreamExtractor
import com.example.data.playback.HlsManifestParser
import com.example.data.playback.NetworkQualityAdvisor
import com.example.data.playback.NetworkSnapshot
import com.example.data.playback.PlaybackManager
import com.example.data.playback.PlaybackProvider
import com.example.data.playback.ProviderAvailabilityStatus
import com.example.data.playback.ProviderGroup
import com.example.data.playback.ProviderRegistry
import com.example.data.playback.StreamDiagnosticsService
import com.example.model.AudioLanguageResolver
import com.example.model.DownloadRecord
import com.example.model.DownloadState
import com.example.model.DownloadStorageTarget
import com.example.model.GuestAvatars
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.PlaybackServer
import com.example.model.ServerHealthStatus
import com.example.model.ServerProbeResult
import com.example.model.StreamProviderType
import com.example.model.UserPreferences
import com.example.model.WatchHistoryItem
import com.example.ui.player.PipHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LumTvCoreUnitTest {

    private val provider = PlaybackProvider()

    private fun sampleMovie() = MediaItem(
        id = "tt8178634",
        imdbId = "tt8178634",
        mediaType = MediaType.MOVIE,
        title = "RRR",
        overview = "Epic action drama.",
        posterUrl = "https://example.com/rrr.jpg",
        backdropUrl = "https://example.com/rrr_bg.jpg",
        rating = 8.0,
        releaseYear = "2022",
        isHindiDubbed = true,
        audioBadge = "HINDI",
        originalLanguage = "Hindi"
    )

    private fun sampleSeries() = MediaItem(
        id = "tt6473300",
        imdbId = "tt6473300",
        mediaType = MediaType.SERIES,
        title = "Mirzapur",
        overview = "Crime thriller series.",
        posterUrl = "https://example.com/mirzapur.jpg",
        backdropUrl = "https://example.com/mirzapur_bg.jpg",
        rating = 8.4,
        releaseYear = "2018",
        isHindiDubbed = true,
        audioBadge = "HINDI",
        originalLanguage = "Hindi"
    )

    @Test
    fun `api hub manager registers 2 nxsha hubs only and zero moviebox or legacy hubs`() {
        val hubs = ApiHubManager.DEFAULT_HUBS
        assertEquals(2, hubs.size)
        assertEquals(ApiHubManager.HUB_NXSHA_MOVIES, hubs[0].id)
        assertEquals(ApiHubManager.HUB_NXSHA_TV, hubs[1].id)
        assertTrue(hubs.all { it.repoUrl.startsWith("https://nxsha.space") })
        assertTrue(hubs.none { it.id.contains("moviebox", ignoreCase = true) })
        assertTrue(hubs.none { it.repoUrl.contains("jikan.moe", ignoreCase = true) })
        assertTrue(hubs.none { it.repoUrl.contains("rapidapi", ignoreCase = true) })
    }

    @Test
    fun `nxsha live track store syncs strict audio labels and 480p plus resolutions to pre-stream inspection`() = kotlinx.coroutines.runBlocking {
        val liveStore = com.example.data.playback.NxshaLiveTrackStore(context = null)
        val manager = CentralProviderManager(
            playbackProvider = provider,
            nxshaLiveTrackStore = liveStore
        )
        val movie = sampleMovie()
        liveStore.record(
            mediaKey = movie.mediaKey,
            audioTracks = listOf("hi" to "Hindi", "en" to "Eng", "te" to "Telugu"),
            activeAudioLabel = "Hindi",
            activeAudioCode = "hi",
            availableHeights = listOf(360, 480, 720, 1080),
            activeHeight = 720,
            bitrateKbps = 2400
        )

        val summary = manager.inspectPreStreamTracks(movie)
        assertTrue(summary.isLiveSynced)
        assertEquals("Hindi", summary.activeAudioLabel)
        assertEquals("480p", summary.activeQualityLabel)
        assertEquals(listOf("hi" to "Hindi", "en" to "English", "default" to "Original Audio"), summary.availableAudioOptions)
        assertEquals(listOf("480p", "720p", "1080p", "360p"), summary.availableQualityOptions.map { it.first })
    }

    @Test
    fun `nxsha embed url builders match exact nxsha docs with proper URL encoding and omit lang for default audio`() {
        // Movie TMDb and IMDb examples
        assertEquals(
            "https://nxsha.space/embed/movie/550",
            provider.buildNxshaMovieEmbedUrl(
                id = "550",
                lang = null,
                sub = null,
                server = null,
                oneServer = false,
                disableDlButton = false,
                disableAppAd = false
            )
        )
        assertEquals(
            "https://nxsha.space/embed/movie/tt0137523",
            provider.buildNxshaMovieEmbedUrl(
                id = "tt0137523",
                lang = "default",
                sub = "off",
                server = null,
                oneServer = false,
                disableDlButton = false,
                disableAppAd = false
            )
        )

        // Canonical Fight Club multilingual Hindi example from Nxsha Embed API spec
        assertEquals(
            "https://nxsha.space/embed/movie/550?lang=hi&sub=en&server=MbPly-%5BMulti-Lang%5D&disable_dl_button=true&disable_app_ad=true",
            provider.buildNxshaMovieEmbedUrl(
                id = "550",
                lang = "hi",
                sub = "en",
                server = "MbPly-[Multi-Lang]",
                oneServer = false,
                disableDlButton = true,
                disableAppAd = true
            )
        )

        // TV Show example with combined parameters
        assertEquals(
            "https://nxsha.space/embed/tv/1399/1/1?lang=hi&sub=en&disable_dl_button=true",
            provider.buildNxshaTvEmbedUrl(
                id = "1399",
                season = 1,
                episode = 1,
                lang = "hi",
                sub = "en",
                server = null,
                oneServer = false,
                disableDlButton = true,
                disableAppAd = false
            )
        )

        // Server pinning + one_server=true + disable_app_ad=true with proper URL encoding
        assertEquals(
            "https://nxsha.space/embed/movie/550?lang=en&server=MbPly-%5BMulti-Lang%5D&one_server=true&disable_app_ad=true",
            provider.buildNxshaMovieEmbedUrl(
                id = "550",
                lang = "en",
                sub = "",
                server = "MbPly-[Multi-Lang]",
                oneServer = true,
                disableDlButton = false,
                disableAppAd = true
            )
        )
    }

    @Test
    fun `resolveServers routes movies and series exclusively via nxsha`() {
        val tmdbMovie = sampleMovie().copy(tmdbId = "579974")
        val movieServers = provider.resolveServers(
            media = tmdbMovie,
            preferredLang = "hi",
            preferredSub = "en",
            preferredQuality = "480p",
            serverPriority = PlaybackProvider.PRIORITY_AUTO_HINDI_FIRST,
            dataSaverEnabled = true
        )
        assertTrue(movieServers.all { it.id.startsWith("nxsha_") })
        assertEquals(StreamProviderType.WEB_EMBED, movieServers.first().providerType)
        assertEquals("Hindi", movieServers.first().audioPriorityLabel)
        assertEquals("480p", movieServers.first().resolutionLabel)
        assertTrue(movieServers.first().streamUrl.startsWith("https://nxsha.space/embed/movie/579974"))
        assertTrue(movieServers.first().streamUrl.contains("lang=hi"))
        assertTrue(movieServers.first().streamUrl.contains("sub=en"))
        assertTrue(movieServers.first().streamUrl.contains("disable_app_ad=true"))
        assertTrue(movieServers.any { it.streamUrl.contains("server=MbPly-%5BMulti-Lang%5D") })
        // Fallback must NOT be blocked by forced one_server=true on default routing
        assertFalse(movieServers.first().streamUrl.contains("one_server=true"))

        val imdbOnlyServers = provider.resolveServers(
            media = sampleMovie().copy(tmdbId = null, imdbId = "tt8178634"),
            preferredLang = "hi"
        )
        assertTrue(imdbOnlyServers.first().streamUrl.startsWith("https://nxsha.space/embed/movie/tt8178634"))

        val series4k = provider.resolveServers(
            media = sampleSeries().copy(tmdbId = "84105"),
            seasonNumber = 2,
            episodeNumber = 5,
            preferredLang = "hi",
            preferredQuality = "2160p",
            serverPriority = ApiHubManager.HUB_NXSHA_TV,
            dataSaverEnabled = false
        )
        assertTrue(series4k.all { it.id.startsWith("nxsha_") })
        assertEquals("Hindi", series4k.first().audioPriorityLabel)
        assertEquals("4K", series4k.first().resolutionLabel)
        assertTrue(series4k.first().streamUrl.startsWith("https://nxsha.space/embed/tv/84105/2/5"))

        assertTrue(PlaybackProvider.isTrustedMainFrameNavigation("nxsha.space", "nxsha.space"))
        assertFalse(PlaybackProvider.isTrustedMainFrameNavigation("malicious-popup.xyz", "nxsha.space"))
    }

    @Test
    fun `resolveServers prioritizes local offline downloaded file in native ExoPlayer mode`() {
        val downloadedMovie = sampleMovie().copy(previewStreamUrl = "file:///storage/emulated/0/Android/data/com.aistudio.lumtv/files/Movies/RRR_Hindi_720p.mp4")
        val servers = provider.resolveServers(downloadedMovie, preferredLang = "hi", preferredQuality = "720p")
        assertEquals(1, servers.size)
        assertEquals(StreamProviderType.DIRECT_MP4, servers.first().providerType)
        assertTrue(servers.first().streamUrl.startsWith("file://"))
    }

    @Test
    fun `network quality advisor selects optimal resolution for slow mobile normal mobile wifi and 4k`() {
        val slowMobile = NetworkSnapshot(ConnectionKind.CELLULAR_SLOW, isMetered = true, downstreamKbps = 1_500)
        val slowDecision = NetworkQualityAdvisor.resolveDecision("Auto", dataSaverEnabled = false, preferredMaxQuality = "1080p", network = slowMobile)
        assertEquals("480p", slowDecision.effectiveResolutionCode)
        assertTrue(slowDecision.isAutoSelected)

        val normalMobile = NetworkSnapshot(ConnectionKind.CELLULAR_FAST, isMetered = true, downstreamKbps = 8_500)
        assertEquals("480p", NetworkQualityAdvisor.resolveDecision("Auto", dataSaverEnabled = true, preferredMaxQuality = "1080p", network = normalMobile).effectiveResolutionCode)
        assertEquals("720p", NetworkQualityAdvisor.resolveDecision("Auto", dataSaverEnabled = false, preferredMaxQuality = "1080p", network = normalMobile).effectiveResolutionCode)

        val stableWifi = NetworkSnapshot(ConnectionKind.WIFI_UNMETERED, isMetered = false, downstreamKbps = 15_000)
        assertEquals("480p", NetworkQualityAdvisor.resolveDecision("Auto", dataSaverEnabled = true, preferredMaxQuality = "1080p", network = stableWifi).effectiveResolutionCode)
        assertEquals("1080p", NetworkQualityAdvisor.resolveDecision("Auto", dataSaverEnabled = false, preferredMaxQuality = "1080p", network = stableWifi).effectiveResolutionCode)
        assertEquals("480p", NetworkQualityAdvisor.resolveDecision("Auto", dataSaverEnabled = false, preferredMaxQuality = "480p", network = stableWifi).effectiveResolutionCode)

        val fastWifi = NetworkSnapshot(ConnectionKind.WIFI_UNMETERED, isMetered = false, downstreamKbps = 40_000)
        assertEquals("1080p", NetworkQualityAdvisor.resolveDecision("Auto", dataSaverEnabled = false, preferredMaxQuality = "1080p", network = fastWifi).effectiveResolutionCode)
        assertEquals("2160p", NetworkQualityAdvisor.resolveDecision("Auto", dataSaverEnabled = false, preferredMaxQuality = "2160p", network = fastWifi).effectiveResolutionCode)

        // Manual unavailable 4K falls back truthfully to actual max available 720p
        val limitedAvail = NetworkQualityAdvisor.resolveDecision(
            requestedQuality = "2160p",
            dataSaverEnabled = false,
            availableResolutions = listOf("480p", "720p")
        )
        assertEquals("720p", limitedAvail.effectiveResolutionCode)
        assertFalse(limitedAvail.isAutoSelected)
        assertTrue(limitedAvail.reason.contains("720p"))
    }

    @Test
    fun `central provider manager deduplicates shared upstreams ranks hindi audio first and manages circuits`() {
        val manager = CentralProviderManager(playbackProvider = provider)
        val now = 1_000_000L

        val english1080 = PlaybackServer(
            id = "srv_en_1080",
            name = "Stream 1",
            qualityBadge = "1080p · Eng",
            providerType = StreamProviderType.WEB_EMBED,
            upstreamGroup = "nxsha_awsply",
            streamUrl = "https://nxsha.space/embed/movie/550?lang=en&server=AwsPly",
            repoId = ApiHubManager.HUB_NXSHA_MOVIES,
            audioPriorityLabel = "Eng",
            resolutionLabel = "1080p"
        )
        val hindiSharedNxsha = PlaybackServer(
            id = "srv_hi_nxsha",
            name = "Stream 2",
            qualityBadge = "720p · Hindi",
            providerType = StreamProviderType.WEB_EMBED,
            upstreamGroup = "nxsha_core",
            streamUrl = "https://nxsha.space/embed/movie/550?lang=hi",
            repoId = ApiHubManager.HUB_NXSHA_MOVIES,
            audioPriorityLabel = "Hindi",
            resolutionLabel = "720p"
        )
        val sharedNitro = hindiSharedNxsha.copy(
            id = "srv_nitro",
            upstreamGroup = "nxsha_core",
            streamUrl = "https://nxsha.space/embed/movie/550?lang=hi&server=Nitro"
        )
        val duplicateHindi = hindiSharedNxsha.copy(id = "srv_hi_dup")

        val probes = mapOf(
            english1080.id to ServerProbeResult(english1080.id, ApiHubManager.HUB_NXSHA_MOVIES, "Stream 1", ServerHealthStatus.ONLINE, 120L, 200),
            hindiSharedNxsha.id to ServerProbeResult(hindiSharedNxsha.id, ApiHubManager.HUB_NXSHA_MOVIES, "Stream 2", ServerHealthStatus.ONLINE, 210L, 200),
            sharedNitro.id to ServerProbeResult(sharedNitro.id, ApiHubManager.HUB_NXSHA_MOVIES, "Stream 3", ServerHealthStatus.ONLINE, 190L, 200)
        )

        val ranked = manager.rankCompatibleSources(
            servers = listOf(english1080, hindiSharedNxsha, sharedNitro, duplicateHindi),
            probesById = probes,
            requestedAudioLang = "hi",
            targetResolutionCode = "1080p",
            nowMs = now
        )
        // Duplicate URL removed, Hindi wins over English 1080p, and shared nxsha_core upstreams aren't double-counted
        assertEquals(3, ranked.size)
        assertTrue(ranked.first().audioPriorityLabel == "Hindi")
        assertEquals(2, manager.countIndependentUpstreamBackups(ranked))

        // Circuit breaker trips after 3 consecutive failures
        manager.recordProviderResult(hindiSharedNxsha.id, succeeded = false, httpCode = 500, nowMs = now)
        assertFalse(manager.isCircuitOpen(hindiSharedNxsha.id, now + 1000L))
        manager.recordProviderResult(hindiSharedNxsha.id, succeeded = false, httpCode = 500, nowMs = now + 1000L)
        assertFalse(manager.isCircuitOpen(hindiSharedNxsha.id, now + 2000L))
        manager.recordProviderResult(hindiSharedNxsha.id, succeeded = false, httpCode = 500, nowMs = now + 2000L)
        assertTrue(manager.isCircuitOpen(hindiSharedNxsha.id, now + 3000L))

        // HTTP 429 rate-limit triggers immediate cooldown
        manager.recordProviderResult("srv_rate_limited", succeeded = false, httpCode = 429, nowMs = now)
        assertTrue(manager.isCircuitOpen("srv_rate_limited", now + 5000L))

        // When an nxsha_core server fails, fallback prefers an independent upstream (nxsha_awsply) over another nxsha_core mirror
        val fallback = manager.selectNextFallback(ranked, failedServerIds = setOf(hindiSharedNxsha.id))
        assertNotNull(fallback)
        assertEquals("srv_en_1080", fallback?.id)
        assertEquals("srv_nitro", manager.selectNextFallback(ranked, failedServerIds = setOf(hindiSharedNxsha.id, "srv_en_1080"))?.id)
        assertNull(manager.selectNextFallback(ranked, failedServerIds = setOf(hindiSharedNxsha.id, "srv_en_1080", "srv_nitro")))
    }

    @Test
    fun `download repository validates filenames duplicate prevention storage checks and completed file sizes`() {
        val movieFile = DownloadRepository.sanitizeFileName("Spider-Man: No Way Home!", 0, 0, "720p", "Hindi")
        assertEquals("Spider-Man_No_Way_Home_Hindi_720p.mp4", movieFile)

        val epFile = DownloadRepository.sanitizeFileName("Mirzapur", 2, 5, "1080p", "Hindi")
        assertEquals("Mirzapur_S02E05_Hindi_1080p.mp4", epFile)

        val recId = DownloadRepository.buildDownloadRecordId("movie_tt8178634", 0, 0, "720p", "Hindi")
        val existing = listOf(
            DownloadRecord(
                id = recId,
                mediaKey = "movie_tt8178634",
                mediaId = "tt8178634",
                mediaType = "movie",
                title = "RRR",
                posterUrl = "",
                backdropUrl = "",
                resolution = "720P",
                audioLabel = "Hindi",
                state = DownloadState.DOWNLOADING,
                progressPercent = 45,
                downloadedBytes = 450L * 1024L * 1024L,
                totalBytes = 1000L * 1024L * 1024L,
                speedBytesPerSec = 2L * 1024L * 1024L,
                etaSeconds = 275L
            )
        )
        assertNotNull(DownloadRepository.findDuplicateDownload(existing, recId))
        assertEquals("450.0 MB / 1000.0 MB", existing.first().formattedFileSize)
        assertEquals("2.0 MB/s", existing.first().formattedSpeed)
        assertEquals("4m 35s left", existing.first().formattedEta)

        // Storage sufficiency check enforces 100 MB headroom
        assertFalse(DownloadRepository.isStorageSufficient(availableBytes = 150L * 1024 * 1024, requiredBytes = 120L * 1024 * 1024))
        assertTrue(DownloadRepository.isStorageSufficient(availableBytes = 800L * 1024 * 1024, requiredBytes = 500L * 1024 * 1024))

        // Completed file validation rejects 0-byte and truncated files
        assertFalse(DownloadRepository.validateCompletedFileSize(actualBytes = 0L, expectedBytes = 10_000L))
        assertFalse(DownloadRepository.validateCompletedFileSize(actualBytes = 5_000L, expectedBytes = 10_000L))
        assertTrue(DownloadRepository.validateCompletedFileSize(actualBytes = 10_000L, expectedBytes = 10_000L))
        assertTrue(DownloadRepository.validateCompletedFileSize(actualBytes = 4_096L, expectedBytes = -1L))
        // Controlled concurrency cap: 1 on metered cellular, 2 on Wi-Fi
        assertEquals(1, DownloadRepository.computeMaxConcurrentDownloads(isMetered = true, isWifi = false))
        assertEquals(2, DownloadRepository.computeMaxConcurrentDownloads(isMetered = false, isWifi = true))
    }

    @Test
    fun `strict id isolation prevents anilist or tvmaze ids from masquerading as tmdb ids`() {
        assertEquals("tt8178634", provider.normalizeExternalId(sampleMovie()))
        assertEquals(
            "550",
            provider.normalizeExternalId(sampleMovie().copy(id = "tmdb_550", imdbId = null, tmdbId = "550"))
        )
        val aniOnly = MediaItem(
            id = "anilist_16498",
            aniListId = "16498",
            mediaType = MediaType.SERIES,
            title = "Attack on Titan",
            overview = "",
            posterUrl = "",
            backdropUrl = "",
            rating = 8.9,
            releaseYear = "2013"
        )
        assertEquals("", provider.normalizeExternalId(aniOnly))
        assertFalse(aniOnly.hasNxshaPlayableId)

        val tvmOnly = aniOnly.copy(id = "tvm_82", aniListId = null, tvMazeId = "82")
        assertEquals("", provider.normalizeExternalId(tvmOnly))
        assertFalse(tvmOnly.hasNxshaPlayableId)
    }

    @Test
    fun `resolveDownloadOptions refuses scraping protected embeds and authorizes only genuine direct resolutions`() {
        // Embed-only title has zero fake downloadable tiers (Stream Only)
        val embedOnlyOptions = provider.resolveDownloadOptions(
            media = sampleMovie().copy(previewStreamUrl = null),
            preferredLang = "hi",
            preferredRepoId = ApiHubManager.HUB_NXSHA_MOVIES
        )
        assertTrue(embedOnlyOptions.isEmpty())

        // Single direct MP4 file returns 1 truthful item with real probed size (no fake 4-tier duplication)
        val directMovie = sampleMovie().copy(
            previewStreamUrl = "https://archive.org/download/night_of_the_living_dead/night_of_the_living_dead_512kb.mp4"
        )
        val directOptions = provider.resolveDownloadOptions(
            media = directMovie,
            preferredLang = "hi",
            directFileSizeBytes = 120L * 1024 * 1024
        )
        assertEquals(1, directOptions.size)
        assertEquals("480p", directOptions.first().resolutionCode)
        assertEquals("480p", directOptions.first().resolutionLabel)
        assertEquals("120 MB", directOptions.first().estimatedSizeLabel)
        assertTrue(directOptions.first().isAuthorizedDirect && directOptions.first().isDirectFile)
        assertTrue(directOptions.first().downloadUrl.endsWith(".mp4"))

        // Adaptive HLS stream with detected manifest resolutions returns ONLY those genuine resolutions
        val hlsMovie = sampleMovie().copy(
            previewStreamUrl = "https://cdn.example.com/hls/master.m3u8"
        )
        val hlsOptions = provider.resolveDownloadOptions(
            media = hlsMovie,
            preferredLang = "hi",
            detectedResolutions = listOf("480p", "1080p")
        )
        assertEquals(listOf("480p", "1080p"), hlsOptions.map { it.resolutionCode })
        assertTrue(hlsOptions.all { it.isAuthorizedDirect && it.isDirectFile })
    }

    @Test
    fun `stream diagnostics ranks healthy low-latency servers first and reports truthful tracks`() {
        val servers = provider.resolveServers(sampleMovie())
        val probes = mapOf(
            servers[0].id to ServerProbeResult(
                serverId = servers[0].id,
                repoId = servers[0].repoId,
                serverName = servers[0].name,
                status = ServerHealthStatus.OFFLINE,
                latencyMs = -1L
            ),
            servers[1].id to ServerProbeResult(
                serverId = servers[1].id,
                repoId = servers[1].repoId,
                serverName = servers[1].name,
                status = ServerHealthStatus.SLOW,
                latencyMs = 1900L
            ),
            servers[2].id to ServerProbeResult(
                serverId = servers[2].id,
                repoId = servers[2].repoId,
                serverName = servers[2].name,
                status = ServerHealthStatus.ONLINE,
                latencyMs = 140L
            )
        )
        val ranked = StreamDiagnosticsService.rankServersByHealth(
            servers = servers,
            probesById = probes,
            preferredPriority = PlaybackProvider.PRIORITY_AUTO_HINDI_FIRST
        )
        assertEquals(servers[2].id, ranked.first().id)
        assertEquals("480p", StreamDiagnosticsService.diagnoseResolutionLabel(0, 480, "480p"))
        assertEquals("1080p", StreamDiagnosticsService.diagnoseResolutionLabel(1920, 1080, "480p"))
        assertEquals("4K", StreamDiagnosticsService.diagnoseResolutionLabel(3840, 2160, "2160p"))
        // Truthful audio reporting: never falsely label detected English as Hindi
        assertEquals("English", StreamDiagnosticsService.diagnoseAudioTrackLabel("English", "hi"))
        assertEquals("Japanese", StreamDiagnosticsService.diagnoseAudioTrackLabel("Japanese", "hi"))
        assertEquals("Hindi", StreamDiagnosticsService.diagnoseAudioTrackLabel(null, "hi"))
    }

    @Test
    fun `catalog search normalizer generates clean variants for punctuation and subtitles`() {
        val variants1 = CatalogRepository.normalizeSearchVariants("Spider-Man: No Way Home")
        assertTrue(variants1.contains("Spider-Man: No Way Home"))
        assertTrue(variants1.contains("Spider Man No Way Home"))
        assertTrue(variants1.contains("Spider-Man"))

        val variants2 = CatalogRepository.normalizeSearchVariants("K.G.F. Chapter 2")
        assertTrue(variants2.contains("KGF Chapter 2"))
    }

    @Test
    fun `audio language resolver never guesses Hindi from title country or subtitles and uses truthful badges`() {
        // Country = India alone does NOT prove Hindi audio
        val indiaCountryOnly = AudioLanguageResolver.resolve(null, "India", hasImdbId = true, rating = 8.0)
        assertEquals("Original Audio", indiaCountryOnly.audioBadge)
        assertFalse(indiaCountryOnly.isHindiDubbed)

        // Title = Mirzapur / RRR / Avengers alone does NOT prove Hindi audio without metadata
        val titleOnlyMirzapur = AudioLanguageResolver.resolve(null, null, title = "Mirzapur", hasImdbId = true, rating = 8.4)
        assertEquals("Original Audio", titleOnlyMirzapur.audioBadge)
        assertFalse(titleOnlyMirzapur.isHindiDubbed)

        val titleOnlyAvengers = AudioLanguageResolver.resolve("English", "United States", title = "Avengers: Endgame", hasImdbId = true, rating = 8.4)
        assertEquals("English", titleOnlyAvengers.originalLanguage)
        assertEquals("Original Audio", titleOnlyAvengers.audioBadge)
        assertFalse(titleOnlyAvengers.isHindiDubbed)

        // Confirmed Hindi in rawLanguage or spokenLanguages -> Hindi Dubbed
        val confirmedHindiOriginal = AudioLanguageResolver.resolve("hi", "India", title = "Kill", hasImdbId = true, rating = 8.1)
        assertEquals("Hindi", confirmedHindiOriginal.originalLanguage)
        assertEquals("Hindi Dubbed", confirmedHindiOriginal.audioBadge)
        assertTrue(confirmedHindiOriginal.isHindiDubbed)

        val bilingualIndian = AudioLanguageResolver.resolve("Tamil, Hindi", "India", hasImdbId = true, rating = 8.2)
        assertEquals("Hindi Dubbed", bilingualIndian.audioBadge)
        assertTrue(bilingualIndian.isHindiDubbed)

        // Hindi subtitle string in spokenLanguages MUST NOT trigger Hindi Dubbed
        val hindiSubtitlesOnly = AudioLanguageResolver.resolve(
            rawLanguage = "en",
            rawCountry = "US",
            spokenLanguages = listOf("English", "Hindi Subtitles"),
            hasImdbId = true,
            rating = 8.0
        )
        assertFalse(hindiSubtitlesOnly.isHindiDubbed)
        assertEquals("Original Audio", hindiSubtitlesOnly.audioBadge)

        val tamilOnly = AudioLanguageResolver.resolve("Tamil", "India", hasImdbId = true, rating = 8.1)
        assertEquals("Tamil", tamilOnly.originalLanguage)
        assertEquals("Original Audio", tamilOnly.audioBadge)
        assertFalse(tamilOnly.isHindiDubbed)

        val koreanSeries = AudioLanguageResolver.resolve("Korean", "South Korea", hasImdbId = true, rating = 8.1)
        assertEquals("Korean", koreanSeries.originalLanguage)
        assertEquals("Original Audio", koreanSeries.audioBadge)
        assertFalse(koreanSeries.isHindiDubbed)

        val englishMovie = AudioLanguageResolver.resolve("English", "United States", title = "The Shawshank Redemption", hasImdbId = true, rating = 8.5)
        assertEquals("English", englishMovie.originalLanguage)
        assertEquals("Original Audio", englishMovie.audioBadge)
        assertFalse(englishMovie.isHindiDubbed)

        // Truthful playback/download audio fallback: Hindi > English > Original Audio
        val englishOnlyItem = sampleMovie().copy(
            title = "The Shawshank Redemption",
            isHindiDubbed = false,
            audioBadge = "Original Audio",
            originalLanguage = "English"
        )
        assertEquals("en", provider.resolveAvailableAudioCodeForMedia(englishOnlyItem, "hi"))
        assertEquals("English", provider.resolveTruthfulAudioLabelForMedia(englishOnlyItem, "hi"))
        assertEquals("hi", provider.resolveAvailableAudioCodeForMedia(sampleMovie(), "hi"))
        assertEquals("Hindi", provider.resolveTruthfulAudioLabelForMedia(sampleMovie(), "hi"))
        assertEquals("default", provider.resolveAvailableAudioCodeForMedia(
            englishOnlyItem.copy(originalLanguage = "Korean", audioBadge = "Original Audio"),
            "hi"
        ))
    }

    @Test
    fun `auto pip eligibility enables only while playing and setting enabled`() {
        assertTrue(PipHelper.shouldAutoEnterPip(true, true, false, false, false))
        assertFalse(PipHelper.shouldAutoEnterPip(true, false, false, false))
        assertFalse(PipHelper.shouldAutoEnterPip(false, true, false, false))
        assertFalse(PipHelper.shouldAutoEnterPip(true, true, true, false))
        assertFalse(PipHelper.shouldAutoEnterPip(true, true, false, true))
        assertFalse(PipHelper.shouldAutoEnterPip(true, true, false, false, true))
    }

    @Test
    fun `watch history computes resume progress fraction and remaining minutes accurately`() {
        val history = WatchHistoryItem(
            id = "movie_tt8178634",
            mediaId = "tt8178634",
            title = "RRR",
            positionMs = 30L * 60_000L,
            durationMs = 120L * 60_000L,
            completed = false
        )
        assertEquals(0.25f, history.progressFraction, 0.001f)
        assertEquals(90, history.remainingMinutes)
    }

    @Test
    fun `user preferences default to nxsha automatic hindi audio english subtitles 480p watchmode off and app private storage`() {
        val prefs = UserPreferences()
        assertTrue(prefs.autoAudioSelectionEnabled)
        assertEquals("hi", prefs.preferredAudioLanguage)
        assertEquals("en", prefs.fallbackAudioLanguage)
        assertEquals("en", prefs.preferredSubtitleLanguage)
        assertTrue(prefs.subtitlesDefaultEnabled)
        assertTrue(prefs.nxshaDisableDownloadButton)
        assertTrue(prefs.nxshaDisableAppAd)
        assertEquals("480p", prefs.preferredStreamQuality)
        assertFalse(prefs.dataSaverEnabled)
        assertEquals("1080p", prefs.preferredMaxQuality)
        assertEquals("nxsha", prefs.preferredProvider)
        assertTrue(prefs.autoSourceSelection)
        assertTrue(prefs.autoProviderFallback)
        assertTrue(prefs.autoPlayNextEpisode)
        assertTrue(prefs.pipEnabledByDefault)
        assertFalse(prefs.watchmodeEnabled)
        assertEquals(DownloadStorageTarget.APP_PRIVATE, prefs.downloadStorageTarget)
        assertEquals(12, GuestAvatars.all.size)
    }

    @Test
    fun `smart search local hints prioritize prefix and multi-token matches with posters`() {
        val repo = CatalogRepository()
        val itemsField = repo.javaClass.getDeclaredField("cachedItems")
        itemsField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val map = itemsField.get(repo) as java.util.concurrent.ConcurrentHashMap<String, MediaItem>

        val prefixMovie = sampleMovie().copy(id = "tt1111111", imdbId = "tt1111111", title = "Interstellar")
        val containsMovie = sampleMovie().copy(id = "tt2222222", imdbId = "tt2222222", title = "The Interstellar Journey", rating = 9.0)
        val noMatchMovie = sampleMovie().copy(id = "tt3333333", imdbId = "tt3333333", title = "Inception")
        map[prefixMovie.mediaKey] = prefixMovie
        map[containsMovie.mediaKey] = containsMovie
        map[noMatchMovie.mediaKey] = noMatchMovie

        val hints = repo.getLocalHints("inter", limit = 6)
        assertEquals(2, hints.size)
        assertEquals("Interstellar", hints.first().title)
        assertTrue(hints.all { it.posterUrl.isNotBlank() })
    }

    @Test
    fun `hls manifest parser extracts real resolutions hindi audio cascade and builds offline playlists`() {
        val masterM3u8 = """
            #EXTM3U
            #EXT-X-VERSION:4
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="Japanese",LANGUAGE="ja",DEFAULT=YES,URI="audio/ja.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="English",LANGUAGE="en",DEFAULT=NO,URI="audio/en.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="Hindi Dub",LANGUAGE="hi",DEFAULT=NO,URI="audio/hi.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=950000,RESOLUTION=854x480,AUDIO="aud"
            video/480p.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2400000,RESOLUTION=1280x720,AUDIO="aud"
            video/720p.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=5200000,RESOLUTION=1920x1080,AUDIO="aud"
            video/1080p.m3u8
        """.trimIndent()

        val parsed = HlsManifestParser.parseMasterPlaylist("https://cdn.example/aot/master.m3u8", masterM3u8)
        assertTrue(parsed.isMaster)
        assertTrue(parsed.hasHindiAudio)
        assertEquals(listOf("480p", "720p", "1080p"), parsed.availableResolutions)
        assertTrue(parsed.availableAudioLabels.contains("Hindi"))
        assertTrue(parsed.availableAudioLabels.contains("English"))
        assertTrue(parsed.availableAudioLabels.contains("Japanese"))

        // Selecting 480p + Hindi picks exact 480p variant & Hindi audio track
        val picked480 = HlsManifestParser.selectBestVideoVariant(parsed.variants, "480p")
        assertEquals(480, picked480?.height)
        assertEquals("https://cdn.example/aot/video/480p.m3u8", picked480?.uri)

        val pickedHindi = HlsManifestParser.selectBestAudioTrack(parsed.audioTracks, "hi", picked480?.audioGroupId)
        assertEquals("hi", pickedHindi?.language)
        assertEquals("https://cdn.example/aot/audio/hi.m3u8", pickedHindi?.uri)

        // Fallback to English when requested language (Tamil) is unavailable
        val pickedFallback = HlsManifestParser.selectBestAudioTrack(parsed.audioTracks, "ta", picked480?.audioGroupId)
        assertEquals("en", pickedFallback?.language)

        val offlineMaster = HlsManifestParser.buildOfflineMasterPlaylist(
            videoPlaylistFileName = "video.m3u8",
            videoWidth = 854,
            videoHeight = 480,
            videoBandwidth = 950_000,
            audioPlaylistFileName = "audio.m3u8",
            audioLanguageCode = "hi",
            audioLabel = "Hindi"
        )
        assertTrue(offlineMaster.contains("#EXTM3U"))
        assertTrue(offlineMaster.contains("URI=\"audio.m3u8\""))
        assertTrue(offlineMaster.contains("video.m3u8"))
    }

    @Test
    fun `embed stream extractor filters media urls accurately and catches soft 404 error pages`() {
        assertTrue(EmbedStreamExtractor.isLikelyMediaUrl("https://cdn.example.com/hls/master.m3u8?token=abc"))
        assertTrue(EmbedStreamExtractor.isLikelyMediaUrl("https://cdn.example.com/movies/jawan_480p.mp4"))
        assertFalse(EmbedStreamExtractor.isLikelyMediaUrl("https://pagead2.googlesyndication.com/ad/master.m3u8"))
        assertFalse(EmbedStreamExtractor.isLikelyMediaUrl("https://cdn.example.com/assets/poster.jpg"))
        assertFalse(EmbedStreamExtractor.isLikelyMediaUrl("https://cdn.example.com/seg_001.ts"))

        assertTrue(EmbedStreamExtractor.isSoftErrorPageText("We Couldn't Find This Content. Please check back another time."))
        assertTrue(EmbedStreamExtractor.isSoftErrorPageText("Error 404 - Media not found"))
        assertTrue(EmbedStreamExtractor.isSoftErrorPageText("Sorry, you have been blocked — You are unable to access vidsrc.cc"))
        assertTrue(EmbedStreamExtractor.isSoftErrorPageText("Attention Required! | Cloudflare"))
        assertFalse(EmbedStreamExtractor.isSoftErrorPageText("Now playing Attack on Titan S01E01"))
    }

    @Test
    fun `provider registry strictly exposes nxsha only as playback provider starting unchecked`() {
        val registry = ProviderRegistry()
        val initial = registry.providers.value

        val playbackProviders = initial.filter { it.group == ProviderGroup.PLAYBACK_PROVIDERS }
        assertEquals(1, playbackProviders.size)
        assertEquals("nxsha", playbackProviders.first().id)
        assertTrue(playbackProviders.all { it.availabilityStatus == ProviderAvailabilityStatus.UNCHECKED })

        val metadataServices = initial.filter { it.group == ProviderGroup.METADATA_SERVICES }
        assertTrue(metadataServices.isNotEmpty())
        assertTrue(metadataServices.none { it.compatibilityStatus.isStreamableInApp })

        registry.recordProviderHealthChecks(
            mapOf(
                "nxsha" to com.example.domain.provider.ProviderHealthCheck(
                    providerId = "nxsha",
                    displayName = "Nxsha",
                    status = com.example.domain.provider.ProviderHealthStatus.HEALTHY,
                    latencyMs = 95L,
                    httpCode = 200,
                    message = "HTTPS endpoint reachable (95 ms)"
                )
            )
        )
        val updatedNxsha = registry.providers.value.first { it.id == "nxsha" }
        assertEquals(ProviderAvailabilityStatus.HEALTHY, updatedNxsha.availabilityStatus)
        assertEquals(95L, updatedNxsha.responseTimeMs)
        assertTrue(registry.isBuiltInServerEnabled("nxsha_0_auto"))

        // URL validator blocks HTTP, executable binaries, and discontinued Jikan API
        assertNotNull(ProviderRegistry.validateRepositoryUrl("http://insecure.example/repo.json"))
        assertNotNull(ProviderRegistry.validateRepositoryUrl("https://evil.example/plugin.cs3"))
        assertNotNull(ProviderRegistry.validateRepositoryUrl("https://evil.example/app.apk"))
        assertNotNull(ProviderRegistry.validateRepositoryUrl("https://api.jikan.moe/v4/anime"))
    }

    @Test
    fun `playback manager audio cascade prioritizes hindi then english then original ignoring subtitles`() {
        val tracksWithSub = listOf("Hindi (Subtitle)", "Japanese", "English", "Hindi")
        assertEquals(
            3,
            PlaybackManager.selectBestAudioTrackCascade(tracksWithSub, preferredLang = "hi", originalLang = "ja")
        )
        // When Hindi audio is absent, Hindi subtitle must be ignored and English chosen instead!
        val tracksNoHindiAudio = listOf("Hindi (Subtitle)", "Japanese", "English")
        assertEquals(
            2,
            PlaybackManager.selectBestAudioTrackCascade(tracksNoHindiAudio, preferredLang = "hi", originalLang = "ja")
        )
        // Manual override picks Original Japanese audio
        assertEquals(
            1,
            PlaybackManager.selectBestAudioTrackCascade(tracksNoHindiAudio, preferredLang = "orig", originalLang = "ja")
        )
    }

    @Test
    fun `quality labels are crisp minimal resolution tags`() {
        assertEquals(
            listOf("Auto", "480p", "720p", "1080p", "4K"),
            PlaybackProvider.SUPPORTED_QUALITIES.map { it.second }
        )
        assertEquals("~360 MB", PlaybackProvider.estimateMediaFileSizeLabel("480p", 120))
        assertEquals("~1.5 GB", PlaybackProvider.estimateMediaFileSizeLabel("1080p", 120))
    }

    @Test
    fun `resolveTruthfulAudioOptionsForMedia enforces clean Hindi English Original Audio order`() {
        val englishOnly = MediaItem(
            id = "tt0111161",
            imdbId = "tt0111161",
            mediaType = MediaType.MOVIE,
            title = "The Shawshank Redemption",
            overview = "Drama",
            posterUrl = "",
            backdropUrl = "",
            rating = 9.3,
            releaseYear = "1994",
            originalLanguage = "en",
            isHindiDubbed = false
        )
        val englishOpts = provider.resolveTruthfulAudioOptionsForMedia(englishOnly)
        assertEquals(listOf("en" to "English", "default" to "Original Audio"), englishOpts)

        val rrrOptions = provider.resolveTruthfulAudioOptionsForMedia(
            sampleMovie().copy(originalLanguage = "Telugu", isHindiDubbed = true)
        )
        assertEquals(listOf("hi" to "Hindi", "default" to "Original Audio"), rrrOptions)

        val detectedOverride = provider.resolveTruthfulAudioOptionsForMedia(
            media = englishOnly,
            detectedAudioLabels = listOf("Hindi", "English")
        )
        assertEquals(listOf("hi" to "Hindi", "en" to "English", "default" to "Original Audio"), detectedOverride)
    }

    @Test
    fun `parseDashMpdSummary and buildTruthfulQualityOptions extract exact audio and clean resolution ladders`() {
        val manager = CentralProviderManager(playbackProvider = provider)
        val mpd = """
            <MPD>
              <Period>
                <AdaptationSet mimeType="audio/mp4" lang="hi" />
                <AdaptationSet mimeType="audio/mp4" lang="en" />
                <AdaptationSet mimeType="video/mp4">
                  <Representation id="v1" width="1280" height="720" bandwidth="1800000" />
                  <Representation id="v2" width="1920" height="1080" bandwidth="3800000" />
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()

        val (audioLangs, heights) = manager.parseDashMpdSummary(mpd)
        assertEquals(listOf("Hindi", "English"), audioLangs)
        assertEquals(listOf("720p", "1080p"), heights)

        val multiQuality = manager.buildTruthfulQualityOptions(
            rawResolutions = heights,
            runtimeMinutes = 120,
            includeAutoWhenMultiple = true
        )
        assertEquals(listOf("auto", "720p", "1080p"), multiQuality.map { it.first })
        assertEquals(listOf("Auto", "720p", "1080p"), multiQuality.map { it.second })

        val singleQuality = manager.buildTruthfulQualityOptions(
            rawResolutions = listOf("720p"),
            runtimeMinutes = 120,
            includeAutoWhenMultiple = true
        )
        assertEquals(listOf("720p"), singleQuality.map { it.first })
    }
}
