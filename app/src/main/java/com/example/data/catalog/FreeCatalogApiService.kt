package com.example.data.catalog

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Cinemeta Public Free Catalog API (https://v3-cinemeta.strem.io/)
 * Zero API key required. Returns real IMDb IDs (tt...), high-res posters,
 * backdrops, IMDb ratings, genres, cast, and full series episode lists.
 */
interface CinemetaApiService {
    @GET("catalog/movie/top.json")
    suspend fun getTopMovies(): CinemetaCatalogResponse

    @GET("catalog/movie/top/genre={genre}.json")
    suspend fun getMoviesByGenre(@Path("genre") genre: String): CinemetaCatalogResponse

    @GET("catalog/movie/year.json")
    suspend fun getRecentMovies(): CinemetaCatalogResponse

    @GET("catalog/series/top.json")
    suspend fun getTopSeries(): CinemetaCatalogResponse

    @GET("catalog/series/year.json")
    suspend fun getRecentSeries(): CinemetaCatalogResponse

    @GET("catalog/series/top/genre={genre}.json")
    suspend fun getSeriesByGenre(@Path("genre") genre: String): CinemetaCatalogResponse

    @GET("catalog/movie/top/search={query}.json")
    suspend fun searchMovies(@Path("query", encoded = false) query: String): CinemetaCatalogResponse

    @GET("catalog/series/top/search={query}.json")
    suspend fun searchSeries(@Path("query", encoded = false) query: String): CinemetaCatalogResponse

    @GET("meta/{type}/{id}.json")
    suspend fun getMeta(
        @Path("type") type: String,
        @Path("id") id: String
    ): CinemetaMetaResponse
}

/**
 * TVMaze Official Free Public API (https://api.tvmaze.com/)
 * Zero API key required. Includes real IMDb IDs via externals.imdb and actor portraits.
 */
interface TvMazeApiService {
    @GET("shows")
    suspend fun getShows(@Query("page") page: Int = 0): List<TvMazeShowDto>

    @GET("search/shows")
    suspend fun searchShows(@Query("q") query: String): List<TvMazeSearchResultDto>

    @GET("search/people")
    suspend fun searchPeople(@Query("q") query: String): List<TvMazePersonSearchResultDto>

    @GET("lookup/shows")
    suspend fun lookupShowByImdb(@Query("imdb") imdbId: String): TvMazeShowDto

    @GET("shows/{id}")
    suspend fun getShowDetails(
        @Path("id") id: String,
        @Query("embed[]") embed: List<String> = listOf("episodes", "cast", "crew")
    ): TvMazeShowDetailDto
}

/**
 * Wikipedia REST Summary & MediaWiki PageImages API (https://en.wikipedia.org/)
 * Zero API key required. Used to automatically resolve cast & crew portrait thumbnails
 * with redirect resolution and full-text person search fallback.
 */
interface WikipediaSummaryApiService {
    @GET("api/rest_v1/page/summary/{title}")
    suspend fun getPageSummary(@Path("title", encoded = true) title: String): WikipediaSummaryDto

    @GET("w/api.php?action=query&prop=pageimages|pageprops&piprop=thumbnail&pithumbsize=320&redirects=1&format=json&formatversion=2")
    suspend fun queryPageImage(@Query("titles") titles: String): MediaWikiQueryResponse

    @GET("w/api.php?action=query&generator=search&gsrlimit=5&prop=pageimages|pageprops&piprop=thumbnail&pithumbsize=320&redirects=1&format=json&formatversion=2")
    suspend fun searchPageImage(@Query("gsrsearch") searchQuery: String): MediaWikiQueryResponse
}

@JsonClass(generateAdapter = true)
data class WikipediaThumbnailDto(
    val source: String? = null
)

@JsonClass(generateAdapter = true)
data class WikipediaSummaryDto(
    val title: String? = null,
    val type: String? = null,
    val description: String? = null,
    val extract: String? = null,
    val thumbnail: WikipediaThumbnailDto? = null
)

@JsonClass(generateAdapter = true)
data class MediaWikiPagePropsDto(
    val disambiguation: String? = null,
    @Json(name = "wikibase-shortdesc") val shortDescription: String? = null
)

@JsonClass(generateAdapter = true)
data class MediaWikiRedirectDto(
    val from: String? = null,
    val to: String? = null
)

@JsonClass(generateAdapter = true)
data class MediaWikiNormalizedDto(
    val from: String? = null,
    val to: String? = null
)

@JsonClass(generateAdapter = true)
data class MediaWikiPageDto(
    val title: String? = null,
    val index: Int? = null,
    val thumbnail: WikipediaThumbnailDto? = null,
    val pageprops: MediaWikiPagePropsDto? = null
)

@JsonClass(generateAdapter = true)
data class MediaWikiQueryBodyDto(
    val normalized: List<MediaWikiNormalizedDto>? = null,
    val redirects: List<MediaWikiRedirectDto>? = null,
    val pages: List<MediaWikiPageDto>? = null
)

@JsonClass(generateAdapter = true)
data class MediaWikiQueryResponse(
    val query: MediaWikiQueryBodyDto? = null
)

@JsonClass(generateAdapter = true)
data class TvMazePersonSearchResultDto(
    val person: TvMazePersonDto? = null
)

@JsonClass(generateAdapter = true)
data class CinemetaCatalogResponse(
    val metas: List<CinemetaMetaDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class CinemetaMetaResponse(
    val meta: CinemetaMetaDto? = null
)

@JsonClass(generateAdapter = true)
data class CinemetaVideoDto(
    val id: String? = null,
    val title: String? = null,
    val name: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val number: Int? = null,
    val overview: String? = null,
    val description: String? = null,
    val thumbnail: String? = null,
    val released: String? = null
)

@JsonClass(generateAdapter = true)
data class CinemetaCreditCastDto(
    val id: Long? = null,
    val name: String? = null,
    val character: String? = null,
    @Json(name = "profile_path") val profilePath: String? = null
)

@JsonClass(generateAdapter = true)
data class CinemetaCreditCrewDto(
    val id: Long? = null,
    val name: String? = null,
    val job: String? = null,
    val department: String? = null,
    @Json(name = "profile_path") val profilePath: String? = null
)

@JsonClass(generateAdapter = true)
data class CinemetaLinkDto(
    val name: String? = null,
    val category: String? = null
)

@JsonClass(generateAdapter = true)
data class CinemetaMetaDto(
    val id: String = "",
    @Json(name = "imdb_id") val imdbId: String? = null,
    val type: String = "movie",
    val name: String? = null,
    val poster: String? = null,
    val background: String? = null,
    val description: String? = null,
    val releaseInfo: String? = null,
    val year: String? = null,
    val imdbRating: String? = null,
    val runtime: String? = null,
    val language: String? = null,
    val country: String? = null,
    val genres: List<String>? = null,
    val genre: List<String>? = null,
    val cast: List<String>? = null,
    val director: List<String>? = null,
    val writer: List<String>? = null,
    @Json(name = "credits_cast") val creditsCast: List<CinemetaCreditCastDto>? = null,
    @Json(name = "credits_crew") val creditsCrew: List<CinemetaCreditCrewDto>? = null,
    val links: List<CinemetaLinkDto>? = null,
    val videos: List<CinemetaVideoDto>? = null
)

@JsonClass(generateAdapter = true)
data class TvMazeImageDto(
    val medium: String? = null,
    val original: String? = null
)

@JsonClass(generateAdapter = true)
data class TvMazeRatingDto(
    val average: Double? = null
)

@JsonClass(generateAdapter = true)
data class TvMazeCountryDto(
    val name: String? = null,
    val code: String? = null
)

@JsonClass(generateAdapter = true)
data class TvMazeNetworkDto(
    val name: String? = null,
    val country: TvMazeCountryDto? = null
)

@JsonClass(generateAdapter = true)
data class TvMazeExternalsDto(
    val imdb: String? = null
)

@JsonClass(generateAdapter = true)
data class TvMazeShowDto(
    val id: Long = 0L,
    val name: String? = null,
    val language: String? = null,
    val genres: List<String> = emptyList(),
    val premiered: String? = null,
    val averageRuntime: Int? = null,
    val rating: TvMazeRatingDto? = null,
    val image: TvMazeImageDto? = null,
    val summary: String? = null,
    val network: TvMazeNetworkDto? = null,
    val webChannel: TvMazeNetworkDto? = null,
    val externals: TvMazeExternalsDto? = null
)

@JsonClass(generateAdapter = true)
data class TvMazeSearchResultDto(
    val show: TvMazeShowDto? = null
)

@JsonClass(generateAdapter = true)
data class TvMazeEpisodeDto(
    val id: Long = 0L,
    val name: String? = null,
    val season: Int = 1,
    val number: Int? = null,
    val airdate: String? = null,
    val runtime: Int? = null,
    val image: TvMazeImageDto? = null,
    val summary: String? = null
)

@JsonClass(generateAdapter = true)
data class TvMazePersonDto(
    val name: String? = null,
    val image: TvMazeImageDto? = null
)

@JsonClass(generateAdapter = true)
data class TvMazeCharacterDto(
    val name: String? = null
)

@JsonClass(generateAdapter = true)
data class TvMazeCastEntryDto(
    val person: TvMazePersonDto? = null,
    val character: TvMazeCharacterDto? = null
)

@JsonClass(generateAdapter = true)
data class TvMazeCrewEntryDto(
    val type: String? = null,
    val person: TvMazePersonDto? = null
)

@JsonClass(generateAdapter = true)
data class TvMazeEmbeddedDto(
    val episodes: List<TvMazeEpisodeDto> = emptyList(),
    val cast: List<TvMazeCastEntryDto> = emptyList(),
    val crew: List<TvMazeCrewEntryDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class TvMazeShowDetailDto(
    val id: Long = 0L,
    val name: String? = null,
    val genres: List<String> = emptyList(),
    val premiered: String? = null,
    val averageRuntime: Int? = null,
    val rating: TvMazeRatingDto? = null,
    val image: TvMazeImageDto? = null,
    val summary: String? = null,
    val network: TvMazeNetworkDto? = null,
    val webChannel: TvMazeNetworkDto? = null,
    val externals: TvMazeExternalsDto? = null,
    @Json(name = "_embedded") val embedded: TvMazeEmbeddedDto? = null
)
