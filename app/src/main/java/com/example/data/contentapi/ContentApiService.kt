package com.example.data.contentapi

import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query

/**
 * Retrofit service definition for the LUM TV Content API (`wefeed-h5api-bff`).
 *
 * Covers the recovered API routes documented in the LUM TV integration guide:
 * - A. Application configuration (`/app/get-latest-app-pkgs`)
 * - B. Trending catalogue (`/subject/trending`)
 * - C. Search (`/subject/search`)
 * - D. Search suggestions (`/subject/search-suggest`)
 * - E. Popular search terms (`/subject/everyone-search`)
 * - F. Subject detail & resource metadata (`/detail`)
 * - G. Related recommendations (`/subject/detail-rec`)
 * - H. Playback resolver (`/subject/play`)
 * - I. Playback captions/subtitles (`/subject/caption`)
 */
interface ContentApiService {

    @GET(PATH_APP_PKGS)
    suspend fun getLatestAppPackages(
        @Query("appName") appName: String
    ): ContentApiEnvelope<AppPackageConfigDataDto>

    @GET(PATH_TRENDING)
    suspend fun getTrending(
        @Query("page") page: Int = 1,
        @Query("perPage") perPage: Int = 20
    ): ContentApiEnvelope<TrendingDataDto>

    @GET(PATH_EVERYONE_SEARCH)
    suspend fun getEveryoneSearch(): ContentApiEnvelope<EveryoneSearchDataDto>

    @POST(PATH_SEARCH_SUGGEST)
    suspend fun searchSuggest(
        @Body body: SearchSuggestRequestDto
    ): ContentApiEnvelope<SearchSuggestDataDto>

    @POST(PATH_SEARCH)
    suspend fun searchSubjects(
        @Body body: SubjectSearchRequestDto
    ): ContentApiEnvelope<SubjectSearchDataDto>

    @GET(PATH_DETAIL)
    suspend fun getSubjectDetail(
        @Query("detailPath") detailPath: String? = null,
        @Query("subjectId") subjectId: String? = null
    ): ContentApiEnvelope<SubjectDetailDataDto>

    @GET(PATH_DETAIL_REC)
    suspend fun getDetailRecommendations(
        @Query("subjectId") subjectId: String,
        @Query("page") page: Int = 1,
        @Query("perPage") perPage: Int = 12
    ): ContentApiEnvelope<DetailRecDataDto>

    @GET(PATH_PLAY)
    suspend fun getPlayStreams(
        @Query("subjectId") subjectId: String,
        @Query("se") season: Int = 0,
        @Query("ep") episode: Int = 0,
        @Query("detailPath") detailPath: String? = null,
        @Query("streamSignType") streamSignType: String? = null,
        @Query("supportCodecs[h264]") supportCodecH264: Boolean? = null,
        @Query("supportCodecs[hevc]") supportCodecHevc: Boolean? = null
    ): ContentApiEnvelope<PlayDataDto>

    @GET(PATH_CAPTION)
    suspend fun getCaptions(
        @Query("format") format: String,
        @Query("id") streamId: String,
        @Query("subjectId") subjectId: String,
        @Query("detailPath") detailPath: String? = null,
        @Query("language") language: String? = null,
        @Query("resourceId") resourceId: String? = null
    ): ContentApiEnvelope<CaptionDataDto>

    companion object {
        const val PATH_APP_PKGS = "app/get-latest-app-pkgs"
        const val PATH_TRENDING = "subject/trending"
        const val PATH_EVERYONE_SEARCH = "subject/everyone-search"
        const val PATH_SEARCH_SUGGEST = "subject/search-suggest"
        const val PATH_SEARCH = "subject/search"
        const val PATH_DETAIL = "detail"
        const val PATH_DETAIL_REC = "subject/detail-rec"
        const val PATH_PLAY = "subject/play"
        const val PATH_CAPTION = "subject/caption"
    }
}
