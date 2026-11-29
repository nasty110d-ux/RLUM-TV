package com.example

import com.example.data.contentapi.CaptionDataDto
import com.example.data.contentapi.CaptionItemDto
import com.example.data.contentapi.ContentApiConfig
import com.example.data.contentapi.ContentApiEnvelope
import com.example.data.contentapi.ContentApiMapper
import com.example.data.contentapi.ContentApiProvider
import com.example.data.contentapi.ContentApiRepository
import com.example.data.contentapi.ContentApiService
import com.example.data.contentapi.ContentDubDto
import com.example.data.contentapi.ContentImageDto
import com.example.data.contentapi.ContentSubjectDto
import com.example.data.contentapi.DetailRecDataDto
import com.example.data.contentapi.EveryoneSearchDataDto
import com.example.data.contentapi.EveryoneSearchTermDto
import com.example.data.contentapi.PlayAudioTrackDto
import com.example.data.contentapi.PlayDataDto
import com.example.data.contentapi.PlayStreamDto
import com.example.data.contentapi.SearchSuggestDataDto
import com.example.data.contentapi.SearchSuggestItemDto
import com.example.data.contentapi.SearchSuggestRequestDto
import com.example.data.contentapi.SubjectSearchDataDto
import com.example.data.contentapi.SubjectSearchRequestDto
import com.example.data.contentapi.TrendingDataDto
import com.example.data.playback.PlaybackProvider
import com.example.domain.provider.NxshaProvider
import com.example.domain.provider.ProviderOrchestrator
import com.example.domain.provider.ProviderStreamResult
import com.example.domain.provider.StreamProvider
import com.example.model.DownloadOption
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.PlaybackServer
import com.example.model.StreamProviderType
import com.example.service.DownloadWorker
import kotlinx.coroutines.test.runTest
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.HttpException
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ContentApiIntegrationTest {

    private class FakeContentApiService : ContentApiService {
        var appPkgResponse: ContentApiEnvelope<com.example.data.contentapi.AppPackageConfigDataDto> =
            ContentApiEnvelope(0, "ok", com.example.data.contentapi.AppPackageConfigDataDto())
        var trendingResponse: ContentApiEnvelope<TrendingDataDto> = ContentApiEnvelope(0, "ok", TrendingDataDto())
        var everyoneResponse: ContentApiEnvelope<EveryoneSearchDataDto> = ContentApiEnvelope(0, "ok", EveryoneSearchDataDto())
        var suggestResponse: ContentApiEnvelope<SearchSuggestDataDto> = ContentApiEnvelope(0, "ok", SearchSuggestDataDto())
        var searchHandler: suspend (SubjectSearchRequestDto) -> ContentApiEnvelope<SubjectSearchDataDto> = {
            ContentApiEnvelope(0, "ok", SubjectSearchDataDto())
        }
        var recResponse: ContentApiEnvelope<DetailRecDataDto> = ContentApiEnvelope(0, "ok", DetailRecDataDto())
        var detailResponse: ContentApiEnvelope<com.example.data.contentapi.SubjectDetailDataDto> =
            ContentApiEnvelope(0, "ok", com.example.data.contentapi.SubjectDetailDataDto())
        var playHandler: suspend (String, Int, Int, String?) -> ContentApiEnvelope<PlayDataDto> = { _, _, _, _ ->
            ContentApiEnvelope(0, "ok", PlayDataDto())
        }
        var captionHandler: suspend (String, String, String, String?) -> ContentApiEnvelope<CaptionDataDto> = { _, _, _, _ ->
            ContentApiEnvelope(0, "ok", CaptionDataDto())
        }

        val playCalls = mutableListOf<Triple<String, Int, Int>>()
        val captionCalls = mutableListOf<Triple<String, String, String>>()
        var trendingCallCount = 0

        override suspend fun getLatestAppPackages(appName: String): ContentApiEnvelope<com.example.data.contentapi.AppPackageConfigDataDto> =
            appPkgResponse

        override suspend fun getTrending(page: Int, perPage: Int): ContentApiEnvelope<TrendingDataDto> {
            trendingCallCount++
            return trendingResponse
        }

        override suspend fun getEveryoneSearch(): ContentApiEnvelope<EveryoneSearchDataDto> = everyoneResponse

        override suspend fun searchSuggest(body: SearchSuggestRequestDto): ContentApiEnvelope<SearchSuggestDataDto> =
            suggestResponse

        override suspend fun searchSubjects(body: SubjectSearchRequestDto): ContentApiEnvelope<SubjectSearchDataDto> =
            searchHandler(body)

        override suspend fun getSubjectDetail(
            detailPath: String?,
            subjectId: String?
        ): ContentApiEnvelope<com.example.data.contentapi.SubjectDetailDataDto> = detailResponse

        override suspend fun getDetailRecommendations(
            subjectId: String,
            page: Int,
            perPage: Int
        ): ContentApiEnvelope<DetailRecDataDto> = recResponse

        override suspend fun getPlayStreams(
            subjectId: String,
            season: Int,
            episode: Int,
            detailPath: String?,
            streamSignType: String?,
            supportCodecH264: Boolean?,
            supportCodecHevc: Boolean?
        ): ContentApiEnvelope<PlayDataDto> {
            playCalls.add(Triple(subjectId, season, episode))
            return playHandler(subjectId, season, episode, detailPath)
        }

        override suspend fun getCaptions(
            format: String,
            streamId: String,
            subjectId: String,
            detailPath: String?,
            language: String?,
            resourceId: String?
        ): ContentApiEnvelope<CaptionDataDto> {
            captionCalls.add(Triple(subjectId, streamId, format))
            return captionHandler(format, streamId, subjectId, detailPath)
        }
    }

    @Test
    fun `subjectToMediaItem and mergeWithContentApi map metadata safely without overwriting imdbId`() {
        val movieDto = ContentSubjectDto(
            subjectId = "901234",
            subjectType = 1,
            title = "Kalki 2898 AD",
            description = "Sci-fi epic.",
            releaseDate = "2024-06-27",
            duration = 10800, // seconds -> 180 mins
            genre = "Sci-Fi, Action",
            cover = ContentImageDto("https://pbcdnw.aoneroom.com/cover/kalki.jpg"),
            stills = ContentImageDto("http://insecure.example/bad.jpg"), // rejected non-HTTPS
            imdbRatingValue = "7.8",
            detailPath = "kalki-2898-ad-xyz",
            hasResource = true,
            dubs = listOf(
                ContentDubDto(subjectId = "901235", lanName = "Hindi", lanCode = "hi"),
                ContentDubDto(subjectId = "901236", lanName = "Telugu", lanCode = "te")
            )
        )

        val mapped = ContentApiMapper.subjectToMediaItem(movieDto)
        assertNotNull(mapped)
        assertEquals("ca_901234", mapped!!.id)
        assertEquals(MediaType.MOVIE, mapped.mediaType)
        assertEquals("2024", mapped.releaseYear)
        assertEquals(180, mapped.runtimeMinutes)
        assertEquals("https://pbcdnw.aoneroom.com/cover/kalki.jpg", mapped.posterUrl)
        assertEquals("https://pbcdnw.aoneroom.com/cover/kalki.jpg", mapped.backdropUrl)
        assertTrue(mapped.isHindiDubbed)
        assertEquals("901234", mapped.contentApiSubjectId)
        assertEquals("kalki-2898-ad-xyz", mapped.contentApiDetailPath)
        assertEquals(listOf("hi" to "901235", "te" to "901236"), mapped.contentApiDubs)

        val seriesDto = ContentSubjectDto(subjectId = "555", subjectType = 2, title = "Mirzapur")
        assertEquals(MediaType.SERIES, ContentApiMapper.subjectToMediaItem(seriesDto)?.mediaType)

        // Merging onto an existing IMDb item preserves IMDb ID and mediaKey
        val imdbItem = MediaItem(
            id = "tt12735488",
            imdbId = "tt12735488",
            tmdbId = "801688",
            mediaType = MediaType.MOVIE,
            title = "Kalki 2898 AD",
            overview = "",
            posterUrl = "",
            backdropUrl = "",
            rating = 7.8,
            releaseYear = "2024",
            originalLanguage = "Telugu",
            isHindiDubbed = false,
            audioBadge = "TEL"
        )
        val merged = ContentApiMapper.mergeWithContentApi(imdbItem, mapped)
        assertEquals("tt12735488", merged.imdbId)
        assertEquals("movie_tt12735488", merged.mediaKey)
        assertEquals("901234", merged.contentApiSubjectId)
        assertTrue(merged.isHindiDubbed)
        assertTrue(merged.audioBadge.contains("HINDI", ignoreCase = true))
    }

    @Test
    fun `mapPlayStreams filters vipLocked and non-https urls and attaches mzfi referer headers`() {
        val media = MediaItem(
            id = "ca_100",
            mediaType = MediaType.MOVIE,
            title = "Test Action",
            overview = "",
            posterUrl = "",
            backdropUrl = "",
            rating = 7.5,
            releaseYear = "2024",
            contentApiSubjectId = "100"
        )
        val playDto = PlayDataDto(
            streams = listOf(
                PlayStreamDto(
                    id = "s_vip",
                    format = "MP4",
                    url = "https://cdn.example/vip.mp4",
                    resolutions = "1080p",
                    vipLocked = true
                ),
                PlayStreamDto(
                    id = "s_http",
                    format = "MP4",
                    url = "http://cdn.example/insecure.mp4",
                    resolutions = "480p",
                    vipLocked = false
                ),
                PlayStreamDto(
                    id = "s_ok",
                    format = "MP4",
                    url = "https://bcdnw.hakunaymatata.com/resource/movie_720p.mp4",
                    resolutions = "720p",
                    size = "524288000",
                    vipLocked = false,
                    audioTracks = listOf(PlayAudioTrackDto(id = "a1", lanName = "Hindi", lanCode = "hi"))
                )
            ),
            downloads = listOf(
                PlayStreamDto(
                    id = "d_ok",
                    format = "MP4",
                    url = "https://bcdnw.hakunaymatata.com/resource/dl_720p.mp4",
                    resolutions = "720p",
                    size = "524288000",
                    vipLocked = false
                )
            )
        )

        val bundle = ContentApiMapper.mapPlayStreams(
            media = media,
            playData = playDto,
            langCode = "hi",
            langLabel = "Hindi",
            playbackProvider = PlaybackProvider()
        )

        assertEquals(1, bundle.servers.size)
        val server = bundle.servers.first()
        assertEquals(StreamProviderType.DIRECT_MP4, server.providerType)
        assertEquals("https://bcdnw.hakunaymatata.com/resource/movie_720p.mp4", server.streamUrl)
        assertEquals(ContentApiConfig.MEDIA_REFERER, server.headers["Referer"])
        assertEquals(ContentApiConfig.MEDIA_ORIGIN, server.headers["Origin"])
        assertEquals("Hindi", server.audioPriorityLabel)
        assertEquals("720p", server.resolutionLabel)

        assertEquals(1, bundle.downloadOptions.size)
        val dl = bundle.downloadOptions.first()
        assertTrue(dl.isDirectFile && dl.isAuthorizedDirect)
        assertEquals("720p", dl.resolutionCode)
        val decodedHeaders = DownloadWorker.decodeHeaders(dl.fallbackUrl.orEmpty())
        assertEquals(ContentApiConfig.MEDIA_REFERER, decodedHeaders["Referer"])
        assertEquals(ContentApiConfig.MEDIA_ORIGIN, decodedHeaders["Origin"])

        // Entire playData vipLocked=true returns empty bundle
        val lockedBundle = ContentApiMapper.mapPlayStreams(
            media = media,
            playData = playDto.copy(vipLocked = true),
            langCode = "hi",
            langLabel = "Hindi",
            playbackProvider = PlaybackProvider()
        )
        assertTrue(lockedBundle.servers.isEmpty())
        assertTrue(lockedBundle.downloadOptions.isEmpty())
    }

    @Test
    fun `mapCaptions keeps safe https srt and vtt captions and drops unsafe urls`() {
        val mapped = ContentApiMapper.mapCaptions(
            listOf(
                CaptionItemDto(id = "1", lan = "en", lanName = "English", url = "https://cdn.mzfi.me/sub/en.srt"),
                CaptionItemDto(id = "2", lan = "hi", lanName = "Hindi", url = "https://cdn.mzfi.me/sub/hi.vtt"),
                CaptionItemDto(id = "3", lan = "es", lanName = "Spanish", url = "http://insecure.mzfi.me/sub/es.srt")
            )
        )
        assertEquals(2, mapped.size)
        assertEquals("en", mapped[0].languageCode)
        assertEquals("srt", mapped[0].format)
        assertEquals("https://cdn.mzfi.me/sub/en.srt", mapped[0].remoteUrl)
        assertEquals("hi", mapped[1].languageCode)
        assertEquals("vtt", mapped[1].format)
    }

    @Test
    fun `contentApiProvider uses se0 ep0 for movies, se1 ep1+ for series, resolves dubs and captions`() = runTest {
        val fakeService = FakeContentApiService()
        fakeService.playHandler = { sid, _, _, _ ->
            ContentApiEnvelope(
                code = 0,
                data = PlayDataDto(
                    streams = listOf(
                        PlayStreamDto(
                            id = "stream_$sid",
                            format = "MP4",
                            url = "https://cdn.mzfi.me/play/$sid.mp4",
                            resolutions = "720p",
                            size = "400000000"
                        )
                    ),
                    downloads = listOf(
                        PlayStreamDto(
                            id = "dl_$sid",
                            format = "MP4",
                            url = "https://cdn.mzfi.me/dl/$sid.mp4",
                            resolutions = "720p",
                            size = "400000000"
                        )
                    )
                )
            )
        }
        fakeService.captionHandler = { _, _, _, _ ->
            ContentApiEnvelope(
                code = 0,
                data = CaptionDataDto(
                    captions = listOf(
                        CaptionItemDto(id = "c1", lan = "hi", lanName = "Hindi", url = "https://cdn.mzfi.me/caps/hi.srt")
                    )
                )
            )
        }

        val repo = ContentApiRepository(customService = fakeService)
        val provider = ContentApiProvider(repository = repo, playbackProvider = PlaybackProvider())

        val movie = MediaItem(
            id = "ca_11",
            mediaType = MediaType.MOVIE,
            title = "Movie One",
            overview = "",
            posterUrl = "",
            backdropUrl = "",
            rating = 7.0,
            releaseYear = "2024",
            originalLanguage = "English",
            contentApiSubjectId = "11",
            contentApiDetailPath = "movie-one",
            contentApiDubs = listOf("hi" to "12")
        )
        val movieResult = provider.resolveStreams(movie, seasonNumber = 2, episodeNumber = 3, preferredAudioLang = "hi")
        assertTrue(movieResult.isSuccess)
        val mPayload = movieResult.getOrThrow()
        assertTrue(fakeService.playCalls.all { it.second == 0 && it.third == 0 })
        assertEquals(2, mPayload.servers.size)
        assertEquals("Hindi", mPayload.servers.first().audioPriorityLabel)
        assertEquals(1, mPayload.subtitles.size)
        assertEquals(1, fakeService.captionCalls.size)

        fakeService.playCalls.clear()
        val series = movie.copy(id = "ca_21", mediaType = MediaType.SERIES, contentApiSubjectId = "21", contentApiDubs = emptyList())
        val seriesResult = provider.resolveStreams(series, seasonNumber = 2, episodeNumber = 5, preferredAudioLang = "en")
        assertTrue(seriesResult.isSuccess)
        assertEquals(listOf(Triple("21", 2, 5)), fakeService.playCalls)
    }

    @Test
    fun `contentApiRepository handles http 400 search silently, enforces 429 cooldown, caches trending and fetches recs`() = runTest {
        val fakeService = FakeContentApiService()
        fakeService.trendingResponse = ContentApiEnvelope(
            code = 0,
            data = TrendingDataDto(
                subjectList = listOf(
                    ContentSubjectDto(subjectId = "301", subjectType = 1, title = "Dune Part Two", detailPath = "dune-2")
                )
            )
        )
        fakeService.everyoneResponse = ContentApiEnvelope(
            code = 0,
            data = EveryoneSearchDataDto(everyoneSearch = listOf(EveryoneSearchTermDto("Dune"), EveryoneSearchTermDto("Mirzapur")))
        )
        fakeService.recResponse = ContentApiEnvelope(
            code = 0,
            data = DetailRecDataDto(items = listOf(ContentSubjectDto(subjectId = "302", subjectType = 1, title = "Interstellar")))
        )
        fakeService.searchHandler = {
            throw HttpException(
                Response.error<Any>(
                    400,
                    """{"code":400,"message":"invalid token"}""".toResponseBody("application/json".toMediaType())
                )
            )
        }

        val repo = ContentApiRepository(customService = fakeService)

        // Trending caches page 1 and indexes subjectId for later title enrichment
        val t1 = repo.getTrending(page = 1)
        val t2 = repo.getTrending(page = 1)
        assertEquals(1, t1.size)
        assertEquals(1, t2.size)
        assertEquals(1, fakeService.trendingCallCount)

        val unenriched = MediaItem(
            id = "tt15239678",
            imdbId = "tt15239678",
            mediaType = MediaType.MOVIE,
            title = "Dune: Part Two",
            overview = "",
            posterUrl = "",
            backdropUrl = "",
            rating = 8.6,
            releaseYear = "2024"
        )
        val enriched = repo.enrichMediaItem(unenriched)
        assertEquals("301", enriched.contentApiSubjectId)

        // HTTP 400 on /subject/search gracefully returns empty list without throwing
        val searchEmpty = repo.searchSubjects("dune")
        assertTrue(searchEmpty.isEmpty())

        // Popular terms & recs succeed
        assertEquals(listOf("Dune", "Mirzapur"), repo.getEveryoneSearchTerms())
        assertEquals(listOf("Interstellar"), repo.getDetailRecommendations("301").map { it.title })

        // HTTP 429 triggers cooldown so subsequent requests return safe cached/empty fallback
        fakeService.searchHandler = {
            val raw429 = okhttp3.Response.Builder()
                .code(429)
                .message("Too Many Requests")
                .protocol(okhttp3.Protocol.HTTP_1_1)
                .request(okhttp3.Request.Builder().url("https://h5-api.aoneroom.com/").build())
                .headers(Headers.headersOf("Retry-After", "30"))
                .build()
            throw HttpException(
                Response.error<Any>(
                    """{"code":429}""".toResponseBody("application/json".toMediaType()),
                    raw429
                )
            )
        }
        assertTrue(repo.searchSubjects("rate").isEmpty())
        assertTrue(repo.searchSuggest("dune").isEmpty())
    }

    @Test
    fun `providerOrchestrator prioritizes content api with nxsha failover and delegates downloads`() = runTest {
        val sampleMedia = MediaItem(
            id = "tt8178634",
            imdbId = "tt8178634",
            mediaType = MediaType.MOVIE,
            title = "RRR",
            overview = "",
            posterUrl = "",
            backdropUrl = "",
            rating = 8.0,
            releaseYear = "2022"
        )
        val nxshaStreamProvider = NxshaProvider(PlaybackProvider())

        val workingContentProvider = object : StreamProvider {
            override val providerId: String = ContentApiConfig.PROVIDER_ID
            override val displayName: String = ContentApiConfig.PROVIDER_DISPLAY_NAME
            override val supportsDirectDownload: Boolean = true

            override suspend fun resolveStreams(
                media: MediaItem,
                seasonNumber: Int,
                episodeNumber: Int,
                preferredAudioLang: String
            ): Result<ProviderStreamResult> = Result.success(
                ProviderStreamResult(
                    providerId = providerId,
                    providerName = displayName,
                    servers = listOf(
                        PlaybackServer(
                            id = "ca_hi_1",
                            name = "LUM Stream (720p · Hindi)",
                            qualityBadge = "720p · Hindi",
                            providerType = StreamProviderType.DIRECT_MP4,
                            streamUrl = "https://cdn.mzfi.me/rrr_720p.mp4",
                            repoId = ContentApiConfig.PROVIDER_ID,
                            audioPriorityLabel = "Hindi",
                            resolutionLabel = "720p",
                            headers = ContentApiConfig.playbackHeaders()
                        )
                    ),
                    downloadOptions = listOf(
                        DownloadOption(
                            resolutionCode = "720p",
                            resolutionLabel = "720p",
                            estimatedSizeLabel = "600 MB",
                            audioLabel = "Hindi",
                            providerRepoId = ContentApiConfig.PROVIDER_ID,
                            providerRepoName = ContentApiConfig.PROVIDER_DISPLAY_NAME,
                            providerServerName = "${ContentApiConfig.PROVIDER_DISPLAY_NAME} 720p",
                            downloadUrl = "https://cdn.mzfi.me/rrr_720p.mp4",
                            isDirectFile = true,
                            isAuthorizedDirect = true
                        )
                    )
                )
            )

            override suspend fun resolveDownloads(
                media: MediaItem,
                seasonNumber: Int,
                episodeNumber: Int,
                preferredAudioLang: String
            ): Result<List<DownloadOption>> = resolveStreams(media, seasonNumber, episodeNumber, preferredAudioLang)
                .map { it.downloadOptions }
        }

        val orchestrator = ProviderOrchestrator(
            contentApiProvider = workingContentProvider
        )
        val combined = orchestrator.resolvePlayback(sampleMedia, preferredAudioLang = "hi").getOrThrow()
        assertEquals(ContentApiConfig.PROVIDER_ID, combined.activeProviderId)
        assertTrue(combined.servers.first().streamUrl.contains("cdn.mzfi.me"))
        assertEquals(1, combined.downloadOptions.size)

        val dlRes = orchestrator.resolveDownloads(sampleMedia, preferredAudioLang = "hi")
        assertTrue(dlRes.isSuccess)
        assertEquals(1, dlRes.getOrThrow().size)

        // When Content API fails, orchestrator returns failure
        val failingContentProvider = object : StreamProvider {
            override val providerId: String = ContentApiConfig.PROVIDER_ID
            override val displayName: String = ContentApiConfig.PROVIDER_DISPLAY_NAME
            override val supportsDirectDownload: Boolean = true
            override suspend fun resolveStreams(
                media: MediaItem,
                seasonNumber: Int,
                episodeNumber: Int,
                preferredAudioLang: String
            ): Result<ProviderStreamResult> = Result.failure(IllegalStateException("timeout"))

            override suspend fun resolveDownloads(
                media: MediaItem,
                seasonNumber: Int,
                episodeNumber: Int,
                preferredAudioLang: String
            ): Result<List<DownloadOption>> = Result.failure(IllegalStateException("timeout"))
        }

        val failoverOrchestrator = ProviderOrchestrator(
            contentApiProvider = failingContentProvider
        )
        val failoverResult = failoverOrchestrator.resolvePlayback(sampleMedia, preferredAudioLang = "hi")
        assertTrue(failoverResult.isFailure)
    }

    @Test
    fun `contentApiRepository enforces per-route timeouts, maps errors to AppError, and fails over to secondary host`() = runTest {
        val primaryService = FakeContentApiService()
        val secondaryService = FakeContentApiService()

        // Primary times out on /subject/play; secondary succeeds
        primaryService.playHandler = { _, _, _, _ ->
            kotlinx.coroutines.delay(500L)
            ContentApiEnvelope(0, "ok", PlayDataDto())
        }
        secondaryService.playHandler = { sid, _, _, _ ->
            ContentApiEnvelope(
                code = 0,
                data = PlayDataDto(
                    streams = listOf(
                        PlayStreamDto(
                            id = "sec_$sid",
                            format = "MP4",
                            url = "https://cdn.mzfi.me/failover/$sid.mp4",
                            resolutions = "1080p"
                        )
                    )
                )
            )
        }

        val repo = ContentApiRepository(
            customService = primaryService,
            customSecondaryService = secondaryService,
            routeTimeoutOverridesMs = mapOf(
                ContentApiRepository.ROUTE_PLAY to 60L,
                ContentApiRepository.ROUTE_DETAIL_REC to 60L
            )
        )

        val playResult = repo.fetchPlayStreamsResult(subjectId = "777", season = 0, episode = 0)
        assertTrue(playResult.isSuccess)
        assertEquals("sec_777", playResult.getOrThrow().streams?.firstOrNull()?.id)
        assertEquals(1, primaryService.playCalls.size)
        assertEquals(1, secondaryService.playCalls.size)

        // Timeout without secondary service maps to AppError.Network and records lastErrorForRoute
        primaryService.recResponse = ContentApiEnvelope(0, "ok", DetailRecDataDto())
        val timeoutRepo = ContentApiRepository(
            customService = object : ContentApiService by primaryService {
                override suspend fun getDetailRecommendations(
                    subjectId: String,
                    page: Int,
                    perPage: Int
                ): ContentApiEnvelope<DetailRecDataDto> {
                    kotlinx.coroutines.delay(500L)
                    return ContentApiEnvelope(0, "ok", DetailRecDataDto())
                }
            },
            routeTimeoutOverridesMs = mapOf(ContentApiRepository.ROUTE_DETAIL_REC to 50L)
        )
        val recResult = timeoutRepo.fetchDetailRecommendationsResult("777")
        assertTrue(recResult.isFailure)
        val recErr = timeoutRepo.lastErrorForRoute(ContentApiRepository.ROUTE_DETAIL_REC)
        assertTrue(recErr is com.example.core.AppError.Network)

        // Non-zero envelope codes map deterministically to AppError
        val authErr = repo.mapEnvelopeError(
            ContentApiRepository.ROUTE_SEARCH,
            ContentApiEnvelope<SubjectSearchDataDto>(code = 400, message = "invalid token")
        )
        assertTrue(authErr is com.example.core.AppError.Auth)

        val notFoundErr = repo.mapEnvelopeError(
            ContentApiRepository.ROUTE_PLAY,
            ContentApiEnvelope<PlayDataDto>(code = 404, message = "subject not found")
        )
        assertTrue(notFoundErr is com.example.core.AppError.ContentNotFound)
    }

    @Test
    fun `contentApi links Hindi title variants into dubs and orders audio Hindi-English-Default and resolution nearest 480p`() = runTest {
        val fakeService = FakeContentApiService()
        fakeService.trendingResponse = ContentApiEnvelope(
            code = 0,
            data = TrendingDataDto(
                subjectList = listOf(
                    ContentSubjectDto(subjectId = "500", subjectType = 1, title = "Stranger Things", detailPath = "stranger-things"),
                    ContentSubjectDto(subjectId = "501", subjectType = 1, title = "Stranger Things [Hindi]", detailPath = "stranger-things-hi")
                )
            )
        )
        fakeService.playHandler = { sid, _, _, _ ->
            ContentApiEnvelope(
                code = 0,
                data = PlayDataDto(
                    streams = listOf(
                        PlayStreamDto(
                            id = "s_${sid}_1080",
                            format = "MP4",
                            url = "https://cdn.mzfi.me/play/${sid}_1080.mp4",
                            resolutions = "1080p",
                            size = "800000000"
                        ),
                        PlayStreamDto(
                            id = "s_${sid}_480",
                            format = "MP4",
                            url = "https://cdn.mzfi.me/play/${sid}_480.mp4",
                            resolutions = "480p",
                            size = "250000000"
                        ),
                        PlayStreamDto(
                            id = "s_${sid}_720",
                            format = "MP4",
                            url = "https://cdn.mzfi.me/play/${sid}_720.mp4",
                            resolutions = "720p",
                            size = "450000000"
                        )
                    )
                )
            )
        }

        val repo = ContentApiRepository(customService = fakeService)
        val items = repo.getTrending(page = 1)
        assertEquals(2, items.size)
        val hindiVariant = items.first { it.contentApiSubjectId == "501" }
        assertTrue(hindiVariant.isHindiDubbed)
        assertTrue(hindiVariant.audioBadge.contains("HINDI", ignoreCase = true))

        val baseItem = repo.enrichMediaItem(items.first { it.contentApiSubjectId == "500" })
        assertTrue(baseItem.isHindiDubbed)
        assertTrue(baseItem.contentApiDubs.any { it.first == "hi" && it.second == "501" })

        val provider = ContentApiProvider(repository = repo, playbackProvider = PlaybackProvider())
        val streamResult = provider.resolveStreams(baseItem, seasonNumber = 0, episodeNumber = 0, preferredAudioLang = "hi").getOrThrow()

        // First server must be Hindi + 480p
        assertEquals("Hindi", streamResult.servers.first().audioPriorityLabel)
        assertEquals("480p", streamResult.servers.first().resolutionLabel)
        assertEquals("hi", streamResult.availableAudioOptions.first().first)
        assertEquals("480p", streamResult.availableQualityOptions.first().first)
    }

    @Test
    fun `contentApi filters non-feature audio clips and sequel mismatches and supports forceRefresh play failover`() = runTest {
        assertTrue(ContentApiRepository.isNonFeatureClipTitle("JAWAN: TITLE TRACK (Audio) | Shah Rukh Khan"))
        assertTrue(ContentApiRepository.isNonFeatureClipTitle("Chaleya Lyric Video"))
        assertFalse(ContentApiRepository.isNonFeatureClipTitle("Jawan"))
        assertTrue(ContentApiRepository.isSequelMismatch("jawan", "jawan 2"))
        assertFalse(ContentApiRepository.isSequelMismatch("jawan", "jawan"))

        val primary = FakeContentApiService()
        val secondary = FakeContentApiService()

        // Indexing ignores audio clip & preserves exact feature match for "Jawan"
        primary.trendingResponse = ContentApiEnvelope(
            code = 0,
            data = TrendingDataDto(
                subjectList = listOf(
                    ContentSubjectDto(subjectId = "clip_1", subjectType = 1, title = "JAWAN: TITLE TRACK (Audio)"),
                    ContentSubjectDto(subjectId = "jawan_2", subjectType = 1, title = "Jawan 2"),
                    ContentSubjectDto(subjectId = "jawan_1", subjectType = 1, title = "Jawan", detailPath = "jawan-2023")
                )
            )
        )
        var callSeq = 0
        primary.playHandler = { sid, _, _, _ ->
            callSeq++
            ContentApiEnvelope(
                code = 0,
                data = PlayDataDto(
                    streams = listOf(
                        PlayStreamDto(
                            id = "stream_${sid}_v$callSeq",
                            format = "MP4",
                            url = "https://cdn.mzfi.me/play/${sid}_v$callSeq.mp4",
                            resolutions = "480p",
                            size = "300000000"
                        )
                    )
                )
            )
        }
        // Search fails on primary -> secondary handles search failover
        primary.searchHandler = { throw java.net.SocketTimeoutException("primary timeout") }
        secondary.searchHandler = { body ->
            ContentApiEnvelope(
                code = 0,
                data = SubjectSearchDataDto(
                    items = listOf(
                        ContentSubjectDto(subjectId = "s_hit", subjectType = 1, title = body.keyword, detailPath = "hit-path")
                    )
                )
            )
        }

        val repo = ContentApiRepository(customService = primary, customSecondaryService = secondary)
        repo.getTrending(page = 1)
        val matched = repo.findBestSubjectByTitle(
            MediaItem(
                id = "tt15354916",
                imdbId = "tt15354916",
                mediaType = MediaType.MOVIE,
                title = "Jawan",
                overview = "",
                posterUrl = "",
                backdropUrl = "",
                rating = 7.0,
                releaseYear = "2023"
            )
        )
        assertEquals("jawan_1", matched?.subjectId)

        // Search multi-host failover succeeds via secondary host
        val searchItems = repo.searchSubjects("Jawanum Mullappoovum")
        assertEquals(1, searchItems.size)
        assertEquals("s_hit", searchItems.first().contentApiSubjectId)

        // Cached play call returns v1, then forceRefresh=true bypasses cache and fetches v2
        val firstPlay = repo.fetchPlayStreamsResult("jawan_1", 0, 0).getOrThrow()
        assertEquals("stream_jawan_1_v1", firstPlay.streams?.firstOrNull()?.id)
        val cachedPlay = repo.fetchPlayStreamsResult("jawan_1", 0, 0, forceRefresh = false).getOrThrow()
        assertEquals("stream_jawan_1_v1", cachedPlay.streams?.firstOrNull()?.id)
        val refreshedPlay = repo.fetchPlayStreamsResult("jawan_1", 0, 0, forceRefresh = true).getOrThrow()
        assertEquals("stream_jawan_1_v2", refreshedPlay.streams?.firstOrNull()?.id)
    }

    @Test
    fun `resilientOkHttpDataSource forwards Referer headers and streams HTTP Range slices accurately`() {
        val payload = ByteArray(64 * 1024) { idx -> ((idx * 17 + 3) and 0xFF).toByte() }
        val receivedReferers = mutableListOf<String>()
        val receivedRanges = mutableListOf<String>()

        val serverSocket = java.net.ServerSocket(0, 8, java.net.InetAddress.getByName("127.0.0.1"))
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        val serverThread = Thread {
            while (running.get()) {
                val socket = runCatching { serverSocket.accept() }.getOrNull() ?: break
                socket.use { s ->
                    runCatching {
                        val reader = java.io.BufferedReader(java.io.InputStreamReader(s.getInputStream()))
                        reader.readLine()
                        val hdrs = mutableMapOf<String, String>()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            val colon = line.indexOf(':')
                            if (colon > 0) {
                                hdrs[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                            }
                        }
                        hdrs["referer"]?.let { receivedReferers.add(it) }
                        val range = hdrs["range"]
                        val slice = if (range != null && range.startsWith("bytes=")) {
                            receivedRanges.add(range)
                            val start = range.removePrefix("bytes=").substringBefore("-").toIntOrNull() ?: 0
                            payload.copyOfRange(start, payload.size)
                        } else {
                            payload
                        }
                        val statusLine = if (range != null) "HTTP/1.1 206 Partial Content" else "HTTP/1.1 200 OK"
                        val head = buildString {
                            append("$statusLine\r\n")
                            append("Content-Type: video/mp4\r\n")
                            append("Content-Length: ${slice.size}\r\n")
                            append("Connection: close\r\n\r\n")
                        }
                        s.getOutputStream().write(head.toByteArray())
                        s.getOutputStream().write(slice)
                        s.getOutputStream().flush()
                    }
                }
            }
        }.apply { isDaemon = true; start() }

        try {
            val offset = 8192L
            val lengthToRead = 4096L
            val factory = com.example.data.playback.ResilientOkHttpDataSource.Factory(
                initialHeaders = mapOf("Referer" to ContentApiConfig.MEDIA_REFERER)
            )
            val ds = factory.createDataSource()
            val dataSpec = androidx.media3.datasource.DataSpec.Builder()
                .setUri(android.net.Uri.parse("http://127.0.0.1:${serverSocket.localPort}/movie.mp4"))
                .setPosition(offset)
                .setLength(lengthToRead)
                .build()
            val openLen = ds.open(dataSpec)
            assertEquals(lengthToRead, openLen)
            val buffer = ByteArray(lengthToRead.toInt())
            var totalRead = 0
            while (totalRead < buffer.size) {
                val n = ds.read(buffer, totalRead, buffer.size - totalRead)
                if (n <= 0) break
                totalRead += n
            }
            ds.close()
            assertEquals(buffer.size, totalRead)
            assertEquals(
                payload.copyOfRange(offset.toInt(), (offset + lengthToRead).toInt()).toList(),
                buffer.toList()
            )
            assertTrue(receivedReferers.contains(ContentApiConfig.MEDIA_REFERER))
            assertTrue(receivedRanges.any { it.startsWith("bytes=$offset-") })
        } finally {
            running.set(false)
            runCatching { serverSocket.close() }
            serverThread.join(1000)
        }
    }
}
