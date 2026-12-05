package com.example.data.catalog

import android.content.Context
import com.example.data.playback.NxshaLiveTrackStore
import com.example.model.AudioLanguageResolver
import com.example.model.CastMember
import com.example.model.EpisodeItem
import com.example.model.MediaCategory
import com.example.model.MediaDetails
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.OttOffer
import com.example.model.SeasonInfo
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class HomeFeedData(
    val featured: List<MediaItem>,
    val hindiIndianHits: List<MediaItem> = emptyList(),
    val animeSpotlight: List<MediaItem> = emptyList(),
    val classicHits: List<MediaItem> = emptyList(),
    val trendingNow: List<MediaItem>,
    val horrorUnexplained: List<MediaItem>,
    val highAdrenaline: List<MediaItem>,
    val popularMovies: List<MediaItem>,
    val seriesSpotlight: List<MediaItem>,
    val recentlyReleased: List<MediaItem>,
    val newReleaseMovies: List<MediaItem> = emptyList(),
    val newReleaseSeries: List<MediaItem> = emptyList(),
    val providerDirectRows: List<Pair<String, List<MediaItem>>> = emptyList(),
    val isProviderDirectSynced: Boolean = false,
    val refreshedAtMs: Long = System.currentTimeMillis()
)

data class DynamicSuggestionRows(
    val becauseYouWatchedTitle: String? = null,
    val becauseYouWatchedItems: List<MediaItem> = emptyList(),
    val suggestedMovies: List<MediaItem> = emptyList(),
    val suggestedSeries: List<MediaItem> = emptyList(),
    val freshNewReleases: List<MediaItem> = emptyList()
)

/**
 * Movie & Web Series catalog repository strictly synchronized with Nxsha (`https://nxsha.space`).
 * Every poster and release item is required to carry a valid TMDb or IMDb ID (`hasNxshaPlayableId`)
 * and carries a strict `Hindi > Eng > Default Audio` badge synchronized with [NxshaLiveTrackStore].
 */
class CatalogRepository(
    private val nxshaLiveTrackStore: NxshaLiveTrackStore? = null
) {

    private val moshi: Moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(
            okhttp3.Dispatcher().apply {
                maxRequests = 32
                maxRequestsPerHost = 12
            }
        )
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val req = chain.request().newBuilder()
                .header("User-Agent", "LUMTV/1.0 (https://lumtv.app; contact@lumtv.app)")
                .build()
            chain.proceed(req)
        }
        .build()

    private val fastLookupClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    private val cinemetaApi: CinemetaApiService = Retrofit.Builder()
        .baseUrl("https://v3-cinemeta.strem.io/")
        .client(httpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(CinemetaApiService::class.java)

    private val tvMazeApi: TvMazeApiService = Retrofit.Builder()
        .baseUrl("https://api.tvmaze.com/")
        .client(httpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(TvMazeApiService::class.java)

    private val wikiApi: WikipediaSummaryApiService = Retrofit.Builder()
        .baseUrl("https://en.wikipedia.org/")
        .client(fastLookupClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(WikipediaSummaryApiService::class.java)

    private val tvMazeFastApi: TvMazeApiService = Retrofit.Builder()
        .baseUrl("https://api.tvmaze.com/")
        .client(fastLookupClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(TvMazeApiService::class.java)

    val multiApi: MultiApiIntegrationService = MultiApiIntegrationService(httpClient)

    private data class TimedEntry<T>(val value: T, val savedAtMs: Long)

    private val cachedItems = ConcurrentHashMap<String, MediaItem>()
    private val personPhotoCache = ConcurrentHashMap<String, String>()
    private val searchCache = ConcurrentHashMap<String, TimedEntry<List<MediaItem>>>()
    private val detailsCache = ConcurrentHashMap<String, TimedEntry<MediaDetails>>()

    val categories: List<MediaCategory> = listOf(
        MediaCategory("hindi", "Hindi & Indian", "Desi cinema & Hindi hits", 0, "Hindi"),
        MediaCategory("anime", "Anime", "Top anime series & films", 16, "Anime"),
        MediaCategory("classics", "Classics", "Timeless legends", 0, "Classic"),
        MediaCategory("action", "Action", "High-octane hits", 28, "Action"),
        MediaCategory("horror", "Horror", "Dim the lights", 27, "Horror"),
        MediaCategory("thriller", "Thriller", "Edge of your seat", 53, "Thriller"),
        MediaCategory("scifi", "Sci-Fi", "Beyond tomorrow", 878, "Sci-Fi"),
        MediaCategory("comedy", "Comedy", "Feel-good laughs", 35, "Comedy"),
        MediaCategory("drama", "Drama", "Acclaimed stories", 18, "Drama"),
        MediaCategory("mystery", "Mystery", "Twists & clues", 9648, "Mystery"),
        MediaCategory("animation", "Animation", "Visual worlds", 16, "Animation")
    )

    val popularSearchHints: List<String> = listOf(
        "RRR",
        "Jawan",
        "KGF",
        "Mirzapur",
        "Panchayat",
        "Attack on Titan",
        "Naruto",
        "The Godfather",
        "Sholay",
        "Stranger Things"
    )

    suspend fun loadHomeFeed(): HomeFeedData = coroutineScope {
        val popularMoviesDeferred = async {
            withTimeoutOrNull(6500L) {
                runCatching { cinemetaApi.getTopMovies().metas.mapNotNull { it.toMediaItem(MediaType.MOVIE) } }
                    .getOrDefault(emptyList())
            }.orEmpty()
        }
        val hindiIndianDeferred = async {
            withTimeoutOrNull(5500L) {
                fetchHindiIndianCatalog(limit = 18)
            }.orEmpty()
        }
        val animeDeferred = async {
            withTimeoutOrNull(5500L) {
                fetchAnimeCatalog(limit = 18)
            }.orEmpty()
        }
        val classicsDeferred = async {
            withTimeoutOrNull(5500L) {
                fetchClassicsCatalog(limit = 18)
            }.orEmpty()
        }
        val horrorDeferred = async {
            withTimeoutOrNull(6500L) {
                runCatching { cinemetaApi.getMoviesByGenre("Horror").metas.mapNotNull { it.toMediaItem(MediaType.MOVIE) } }
                    .getOrDefault(emptyList())
            }.orEmpty()
        }
        val actionDeferred = async {
            withTimeoutOrNull(6500L) {
                runCatching { cinemetaApi.getMoviesByGenre("Action").metas.mapNotNull { it.toMediaItem(MediaType.MOVIE) } }
                    .getOrDefault(emptyList())
            }.orEmpty()
        }
        val seriesDeferred = async {
            withTimeoutOrNull(6500L) {
                runCatching { cinemetaApi.getTopSeries().metas.mapNotNull { it.toMediaItem(MediaType.SERIES) } }
                    .getOrDefault(emptyList())
            }.orEmpty()
        }
        val recentDeferred = async {
            withTimeoutOrNull(6500L) {
                runCatching {
                    val rawMetas = cinemetaApi.getRecentMovies().metas
                    val verifiedMetas = rawMetas.filter { meta ->
                        !meta.poster.isNullOrBlank() &&
                            !meta.imdbRating.isNullOrBlank() &&
                            (meta.imdbRating.toDoubleOrNull() ?: 0.0) >= 5.2 &&
                            !meta.description.isNullOrBlank()
                    }.ifEmpty { rawMetas.filter { !it.poster.isNullOrBlank() }.ifEmpty { rawMetas } }
                    verifiedMetas.mapNotNull { it.toMediaItem(MediaType.MOVIE) }
                }.getOrDefault(emptyList())
            }.orEmpty()
        }
        val recentSeriesDeferred = async {
            withTimeoutOrNull(6500L) {
                runCatching {
                    val rawMetas = cinemetaApi.getRecentSeries().metas
                    val verifiedMetas = rawMetas.filter { meta ->
                        !meta.poster.isNullOrBlank() &&
                            !meta.imdbRating.isNullOrBlank() &&
                            (meta.imdbRating.toDoubleOrNull() ?: 0.0) >= 5.2 &&
                            !meta.description.isNullOrBlank()
                    }.ifEmpty { rawMetas.filter { !it.poster.isNullOrBlank() }.ifEmpty { rawMetas } }
                    verifiedMetas.mapNotNull { it.toMediaItem(MediaType.SERIES) }
                }.getOrDefault(emptyList())
            }.orEmpty()
        }

        val popularMovies = mergeCatalogStreams(
            primary = popularMoviesDeferred.await(),
            secondary = emptyList()
        ).also(::cacheAll)
        val hindiIndianHits = mergeCatalogStreams(
            primary = hindiIndianDeferred.await(),
            secondary = emptyList()
        ).also(::cacheAll)
        val animeSpotlight = mergeCatalogStreams(
            primary = animeDeferred.await(),
            secondary = emptyList()
        ).also(::cacheAll)
        val classicHits = mergeCatalogStreams(
            primary = classicsDeferred.await(),
            secondary = emptyList()
        ).also(::cacheAll)
        val horrorMovies = mergeCatalogStreams(
            primary = horrorDeferred.await(),
            secondary = emptyList()
        ).also(::cacheAll)
        val actionMovies = mergeCatalogStreams(
            primary = actionDeferred.await(),
            secondary = emptyList()
        ).also(::cacheAll)
        var topSeries = mergeCatalogStreams(
            primary = seriesDeferred.await(),
            secondary = emptyList()
        ).also(::cacheAll)
        val recentMovies = mergeCatalogStreams(
            primary = recentDeferred.await(),
            secondary = emptyList()
        ).also(::cacheAll)
        val recentSeries = mergeCatalogStreams(
            primary = recentSeriesDeferred.await(),
            secondary = emptyList()
        ).also(::cacheAll)

        if (topSeries.isEmpty()) {
            topSeries = mergeCatalogStreams(
                primary = runCatching {
                    tvMazeApi.getShows(0).mapNotNull { it.toMediaItem() }.sortedByDescending { it.rating }
                }.getOrDefault(emptyList()),
                secondary = emptyList()
            ).also(::cacheAll)
        }

        if (popularMovies.isEmpty() &&
            topSeries.isEmpty() &&
            actionMovies.isEmpty() &&
            hindiIndianHits.isEmpty() &&
            animeSpotlight.isEmpty()
        ) {
            throw IllegalStateException("Unable to reach catalog. Check your internet connection.")
        }

        val popularKeys = (popularMovies + topSeries + hindiIndianHits + actionMovies).map { it.mediaKey }.toSet()

        val freshMoviesSorted = (recentMovies + popularMovies)
            .distinctBy { it.mediaKey }
            .sortedWith(
                compareByDescending<MediaItem> { parsePrimaryYear(it.releaseYear).coerceAtMost(2026) }
                    .thenByDescending { if (it.mediaKey in popularKeys) 1 else 0 }
                    .thenByDescending { it.rating }
            )
            .take(18)

        val freshSeriesSorted = (recentSeries + topSeries)
            .distinctBy { it.mediaKey }
            .sortedWith(
                compareByDescending<MediaItem> { parsePrimaryYear(it.releaseYear).coerceAtMost(2026) }
                    .thenByDescending { if (it.mediaKey in popularKeys) 1 else 0 }
                    .thenByDescending { it.rating }
            )
            .take(18)

        val interleavedNewReleases = buildList {
            val maxLen = maxOf(freshMoviesSorted.size, freshSeriesSorted.size).coerceAtMost(12)
            for (i in 0 until maxLen) {
                if (i < freshMoviesSorted.size) add(freshMoviesSorted[i])
                if (i < freshSeriesSorted.size) add(freshSeriesSorted[i])
            }
        }.distinctBy { it.mediaKey }.take(20)

        val trendingCombined = mergeCatalogStreams(
            primary = buildList {
                val maxCount = maxOf(popularMovies.size, topSeries.size).coerceAtMost(10)
                for (i in 0 until maxCount) {
                    if (i < popularMovies.size) add(popularMovies[i])
                    if (i < topSeries.size && i % 2 == 1) add(topSeries[i])
                }
            },
            secondary = hindiIndianHits
        ).distinctBy { it.mediaKey }

        val featuredPool = (
            hindiIndianHits.filter { it.backdropUrl.isNotBlank() && it.overview.isNotBlank() }.take(2) +
                popularMovies.filter { it.backdropUrl.isNotBlank() && it.overview.isNotBlank() }.take(2) +
                freshMoviesSorted.filter { it.backdropUrl.isNotBlank() && it.overview.isNotBlank() }.take(1) +
                freshSeriesSorted.filter { it.backdropUrl.isNotBlank() && it.overview.isNotBlank() }.take(1) +
                animeSpotlight.filter { it.backdropUrl.isNotBlank() }.take(1)
            )
            .distinctBy { it.mediaKey }
            .take(6)
            .ifEmpty { trendingCombined.take(6) }

        HomeFeedData(
            featured = featuredPool,
            hindiIndianHits = hindiIndianHits.ifEmpty {
                (popularMovies + topSeries).filter { it.isHindiDubbed }.distinctBy { it.mediaKey }.take(18)
            },
            animeSpotlight = animeSpotlight.ifEmpty {
                (popularMovies + topSeries).filter { m ->
                    m.genres.any { it.contains("Animation", true) || it.contains("Anime", true) }
                }.distinctBy { it.mediaKey }.take(18)
            },
            classicHits = classicHits.ifEmpty {
                popularMovies.filter { it.releaseYear.toIntOrNull()?.let { y -> y in 1940..2012 } == true }
                    .sortedByDescending { it.rating }
                    .take(18)
            },
            trendingNow = trendingCombined.take(18),
            horrorUnexplained = horrorMovies.ifEmpty {
                popularMovies.filter { m -> m.genres.any { it.contains("Horror", true) || it.contains("Thriller", true) } }
            }.take(18),
            highAdrenaline = actionMovies.ifEmpty {
                popularMovies.filter { m -> m.genres.any { it.contains("Action", true) } }
            }.take(18),
            popularMovies = popularMovies.drop(3).ifEmpty { popularMovies }.take(18),
            seriesSpotlight = topSeries.take(18),
            recentlyReleased = interleavedNewReleases.ifEmpty {
                popularMovies.sortedByDescending { parsePrimaryYear(it.releaseYear) }.take(18)
            },
            newReleaseMovies = freshMoviesSorted,
            newReleaseSeries = freshSeriesSorted,
            refreshedAtMs = System.currentTimeMillis()
        )
    }

    suspend fun fetchPopularSearchTerms(): List<String> {
        return popularSearchHints
    }

    companion object {
        private const val SEARCH_CACHE_TTL_MS = 3L * 60_000L
        private const val DETAILS_CACHE_TTL_MS = 5L * 60_000L

        /**
         * Produces clean search query variations to handle spelling/punctuation differences
         * (e.g., "Spider-Man" -> "Spider Man", "K.G.F." -> "KGF", extra whitespace or colons).
         */
        fun normalizeSearchVariants(rawQuery: String): List<String> {
            val trimmed = rawQuery.trim().replace(Regex("\\s+"), " ")
            if (trimmed.isEmpty()) return emptyList()
            val variants = LinkedHashSet<String>()
            variants.add(trimmed)

            val spacedPunct = trimmed
                .replace(Regex("[\\-_:/]+"), " ")
                .replace(Regex("[^a-zA-Z0-9\\s]"), "")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (spacedPunct.isNotBlank()) variants.add(spacedPunct)

            val compactDots = trimmed
                .replace(".", "")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (compactDots.isNotBlank()) variants.add(compactDots)

            val withoutSubtitle = trimmed.substringBefore(":").trim()
            if (withoutSubtitle.length >= 3) variants.add(withoutSubtitle)

            return variants.toList()
        }

        fun parsePrimaryYear(rawYear: String?): Int {
            if (rawYear.isNullOrBlank()) return 0
            val match = Regex("(19|20)\\d{2}").find(rawYear)
            return match?.value?.toIntOrNull() ?: 0
        }

        /**
         * Dynamic Movie & Web Series Suggestion Engine.
         * Continuously adapts recommendations based on:
         * - Latest new releases (auto-boosts newest movies & web series)
         * - User Watch History, Watchlist, and Recent Searches (genre/language affinity)
         * - Excludes already-completed items from fresh suggestions
         */
        fun buildDynamicSuggestions(
            feed: HomeFeedData,
            watchHistory: List<com.example.model.WatchHistoryItem> = emptyList(),
            watchlist: List<com.example.model.WatchlistItem> = emptyList(),
            recentSearched: List<MediaItem> = emptyList()
        ): DynamicSuggestionRows {
            val allPool = (
                feed.newReleaseMovies +
                    feed.newReleaseSeries +
                    feed.recentlyReleased +
                    feed.trendingNow +
                    feed.hindiIndianHits +
                    feed.popularMovies +
                    feed.seriesSpotlight +
                    feed.highAdrenaline +
                    feed.horrorUnexplained +
                    feed.animeSpotlight +
                    feed.classicHits
                ).distinctBy { it.mediaKey }

            val completedKeys = watchHistory
                .filter { it.completed }
                .map { it.id.ifBlank { "${it.mediaType}_${it.mediaId}" } }
                .toSet()

            // Collect taste signals from Watch History, Watchlist & Recent Searches
            val genreWeights = mutableMapOf<String, Double>()
            val languageWeights = mutableMapOf<String, Double>()

            fun addTasteSignal(genres: List<String>, language: String, isHindi: Boolean, weight: Double) {
                genres.forEach { g ->
                    val key = g.trim().lowercase()
                    if (key.isNotBlank()) genreWeights[key] = (genreWeights[key] ?: 0.0) + weight
                }
                val langKey = language.trim().lowercase()
                if (langKey.isNotBlank()) {
                    languageWeights[langKey] = (languageWeights[langKey] ?: 0.0) + weight
                }
                if (isHindi) {
                    languageWeights["hindi"] = (languageWeights["hindi"] ?: 0.0) + (weight * 0.6)
                }
            }

            watchHistory.take(8).forEachIndexed { idx, item ->
                val matched = allPool.firstOrNull { it.mediaKey == item.id || it.id == item.mediaId }
                val w = (3.0 - idx * 0.25).coerceAtLeast(1.0)
                addTasteSignal(
                    genres = matched?.genres.orEmpty(),
                    language = item.originalLanguage.ifBlank { matched?.originalLanguage.orEmpty() },
                    isHindi = item.audioBadge.contains("HINDI", true) || (matched?.isHindiDubbed == true),
                    weight = w
                )
            }
            watchlist.take(10).forEach { item ->
                addTasteSignal(
                    genres = item.genres,
                    language = item.originalLanguage,
                    isHindi = item.audioBadge.contains("HINDI", true),
                    weight = 2.0
                )
            }
            recentSearched.take(6).forEach { item ->
                addTasteSignal(
                    genres = item.genres,
                    language = item.originalLanguage,
                    isHindi = item.isHindiDubbed,
                    weight = 1.5
                )
            }

            fun isHindiFriendly(item: MediaItem): Boolean {
                return item.isHindiDubbed ||
                    item.originalLanguage.equals("hi", ignoreCase = true) ||
                    item.originalLanguage.equals("hindi", ignoreCase = true) ||
                    item.audioBadge.contains("hindi", ignoreCase = true) ||
                    item.audioBadge.contains("dual", ignoreCase = true)
            }

            fun scoreCandidate(item: MediaItem): Double {
                val year = parsePrimaryYear(item.releaseYear)
                val recencyBoost = when {
                    year >= 2026 -> 5.4
                    year >= 2025 -> 4.6
                    year >= 2023 -> 3.1
                    year >= 2020 -> 1.8
                    else -> 0.5
                }
                val genreAffinity = item.genres.sumOf { g -> genreWeights[g.trim().lowercase()] ?: 0.0 }
                val langAffinity = (languageWeights[item.originalLanguage.trim().lowercase()] ?: 0.0) +
                    if (isHindiFriendly(item)) ((languageWeights["hindi"] ?: 1.5) * 0.65) + 1.6 else 0.0
                val ratingScore = item.rating.coerceIn(0.0, 10.0) * 0.62
                val posterBonus = if (item.posterUrl.isNotBlank()) 0.75 else -1.5
                return recencyBoost + genreAffinity + langAffinity + ratingScore + posterBonus
            }

            fun diversifyByPrimaryGenre(sorted: List<MediaItem>, limit: Int): List<MediaItem> {
                if (sorted.size <= 3) return sorted.take(limit)
                val result = mutableListOf<MediaItem>()
                val deferred = mutableListOf<MediaItem>()
                val genreCounts = mutableMapOf<String, Int>()
                for (item in sorted) {
                    if (result.size >= limit) break
                    val primaryGenre = item.genres.firstOrNull()?.trim()?.lowercase().orEmpty()
                    val count = genreCounts[primaryGenre] ?: 0
                    if (primaryGenre.isBlank() || count < 3) {
                        result.add(item)
                        if (primaryGenre.isNotBlank()) genreCounts[primaryGenre] = count + 1
                    } else {
                        deferred.add(item)
                    }
                }
                if (result.size < limit) {
                    result.addAll(deferred.take(limit - result.size))
                }
                return result
            }

            // "Because You Watched / Saved <Title>" anchor
            val anchorMedia: MediaItem? = watchHistory.firstOrNull()?.let { hist ->
                allPool.firstOrNull { it.mediaKey == hist.id || it.id == hist.mediaId } ?: hist.toMediaItem()
            } ?: watchlist.firstOrNull()?.toMediaItem()
                ?: recentSearched.firstOrNull()

            val becauseItems = if (anchorMedia != null) {
                val anchorGenres = anchorMedia.genres.map { it.lowercase() }.toSet()
                val rankedBecause = allPool
                    .filter { it.mediaKey != anchorMedia.mediaKey && it.mediaKey !in completedKeys }
                    .sortedByDescending { cand ->
                        val overlap = cand.genres.count { it.lowercase() in anchorGenres } * 4.5
                        val sameType = if (cand.mediaType == anchorMedia.mediaType) 2.5 else 0.6
                        val sameLang = if (cand.originalLanguage.equals(anchorMedia.originalLanguage, true)) 2.2 else 0.0
                        val hindiBonus = if (isHindiFriendly(cand)) 1.4 else 0.0
                        overlap + sameType + sameLang + hindiBonus + scoreCandidate(cand)
                    }
                diversifyByPrimaryGenre(rankedBecause, 14)
            } else {
                emptyList()
            }

            val suggestedMovies = diversifyByPrimaryGenre(
                allPool
                    .filter { it.mediaType == MediaType.MOVIE && it.mediaKey !in completedKeys }
                    .sortedByDescending { scoreCandidate(it) },
                limit = 16
            )

            val suggestedSeries = diversifyByPrimaryGenre(
                allPool
                    .filter { it.mediaType == MediaType.SERIES && it.mediaKey !in completedKeys }
                    .sortedByDescending { scoreCandidate(it) },
                limit = 16
            )

            val freshReleases = diversifyByPrimaryGenre(
                (feed.newReleaseMovies.take(12) + feed.newReleaseSeries.take(12) + feed.recentlyReleased + feed.hindiIndianHits.take(6))
                    .distinctBy { it.mediaKey }
                    .sortedWith(
                        compareByDescending<MediaItem> { parsePrimaryYear(it.releaseYear) }
                            .thenByDescending { if (isHindiFriendly(it)) 1 else 0 }
                            .thenByDescending { it.rating }
                    ),
                limit = 18
            )

            return DynamicSuggestionRows(
                becauseYouWatchedTitle = anchorMedia?.title?.takeIf { becauseItems.isNotEmpty() },
                becauseYouWatchedItems = becauseItems,
                suggestedMovies = suggestedMovies,
                suggestedSeries = suggestedSeries,
                freshNewReleases = freshReleases
            )
        }
    }

    private suspend fun fetchHindiIndianCatalog(
        moviesOnly: Boolean = false,
        seriesOnly: Boolean = false,
        limit: Int = 24
    ): List<MediaItem> = coroutineScope {
        val movieTerms = if (seriesOnly) emptyList() else listOf("Jawan", "RRR", "KGF")
        val seriesTerms = if (moviesOnly) emptyList() else listOf("Mirzapur", "Panchayat")

        val movieDeferreds = movieTerms.map { term ->
            async {
                withTimeoutOrNull(4000L) {
                    runCatching {
                        cinemetaApi.searchMovies(term).metas.take(5).mapNotNull {
                            it.toMediaItem(MediaType.MOVIE, isHindiCatalogContext = true)
                        }
                    }.getOrDefault(emptyList())
                }.orEmpty()
            }
        }
        val seriesDeferreds = seriesTerms.map { term ->
            async {
                withTimeoutOrNull(4000L) {
                    runCatching {
                        cinemetaApi.searchSeries(term).metas.take(5).mapNotNull {
                            it.toMediaItem(MediaType.SERIES, isHindiCatalogContext = true)
                        }
                    }.getOrDefault(emptyList())
                }.orEmpty()
            }
        }

        val combined = (movieDeferreds.awaitAll().flatten() + seriesDeferreds.awaitAll().flatten())
            .filter { it.posterUrl.isNotBlank() && it.resolvedExternalId.startsWith("tt") }
            .distinctBy { it.mediaKey }
            .sortedWith(
                compareByDescending<MediaItem> { it.originalLanguage.equals("Hindi", ignoreCase = true) }
                    .thenByDescending { it.isHindiDubbed }
                    .thenByDescending { it.rating }
            )

        combined.take(limit)
    }

    private suspend fun fetchAnimeCatalog(
        moviesOnly: Boolean = false,
        seriesOnly: Boolean = false,
        limit: Int = 24
    ): List<MediaItem> = coroutineScope {
        val movieTerms = if (seriesOnly) emptyList() else listOf("Spirited Away", "Demon Slayer")
        val seriesTerms = if (moviesOnly) emptyList() else listOf("Attack on Titan", "Naruto", "One Piece")

        val movieDeferreds = movieTerms.map { term ->
            async {
                withTimeoutOrNull(4000L) {
                    runCatching {
                        cinemetaApi.searchMovies(term).metas.take(4).mapNotNull {
                            it.toMediaItem(MediaType.MOVIE, isAnimeCatalogContext = true)
                        }
                    }.getOrDefault(emptyList())
                }.orEmpty()
            }
        }
        val seriesDeferreds = seriesTerms.map { term ->
            async {
                withTimeoutOrNull(4000L) {
                    runCatching {
                        cinemetaApi.searchSeries(term).metas.take(4).mapNotNull {
                            it.toMediaItem(MediaType.SERIES, isAnimeCatalogContext = true)
                        }
                    }.getOrDefault(emptyList())
                }.orEmpty()
            }
        }

        val cinemetaItems = (seriesDeferreds.awaitAll().flatten() + movieDeferreds.awaitAll().flatten())
            .filter { it.posterUrl.isNotBlank() && it.hasNxshaPlayableId }

        cinemetaItems
            .distinctBy { it.title.trim().lowercase() }
            .sortedByDescending { it.rating }
            .take(limit)
    }

    private suspend fun fetchClassicsCatalog(
        moviesOnly: Boolean = false,
        seriesOnly: Boolean = false,
        limit: Int = 24
    ): List<MediaItem> = coroutineScope {
        val movieTerms = if (seriesOnly) emptyList() else listOf(
            "The Godfather",
            "Sholay",
            "The Dark Knight",
            "3 Idiots"
        )
        val seriesTerms = if (moviesOnly) emptyList() else listOf(
            "Breaking Bad",
            "Friends"
        )

        val movieDeferreds = movieTerms.map { term ->
            async {
                withTimeoutOrNull(4000L) {
                    runCatching {
                        cinemetaApi.searchMovies(term).metas.take(3).mapNotNull { it.toMediaItem(MediaType.MOVIE) }
                    }.getOrDefault(emptyList())
                }.orEmpty()
            }
        }
        val seriesDeferreds = seriesTerms.map { term ->
            async {
                withTimeoutOrNull(4000L) {
                    runCatching {
                        cinemetaApi.searchSeries(term).metas.take(3).mapNotNull { it.toMediaItem(MediaType.SERIES) }
                    }.getOrDefault(emptyList())
                }.orEmpty()
            }
        }

        (movieDeferreds.awaitAll().flatten() + seriesDeferreds.awaitAll().flatten())
            .filter { it.posterUrl.isNotBlank() && it.resolvedExternalId.startsWith("tt") }
            .distinctBy { it.mediaKey }
            .sortedByDescending { it.rating }
            .take(limit)
    }

    suspend fun loadFilms(genreFilter: String? = null): List<MediaItem> = coroutineScope {
        val rawGenre = genreFilter?.trim().orEmpty()
        val isAll = rawGenre.isBlank() || rawGenre.equals("All", true)
        val isHindiFilter = rawGenre.equals("Hindi & Indian", true) || rawGenre.equals("Hindi", true)
        val isAnimeFilter = rawGenre.equals("Anime", true)
        val isClassicsFilter = rawGenre.equals("Classics", true) || rawGenre.equals("Classic", true)

        val primary = runCatching {
            when {
                isHindiFilter -> fetchHindiIndianCatalog(moviesOnly = true, limit = 36)
                isAnimeFilter -> fetchAnimeCatalog(moviesOnly = true, limit = 36)
                isClassicsFilter -> fetchClassicsCatalog(moviesOnly = true, limit = 36)
                isAll -> cinemetaApi.getTopMovies().metas.mapNotNull { it.toMediaItem(MediaType.MOVIE) }
                else -> cinemetaApi.getMoviesByGenre(rawGenre).metas.mapNotNull { it.toMediaItem(MediaType.MOVIE) }
            }
        }.getOrDefault(emptyList())

        val mergedPrimary = mergeCatalogStreams(primary = primary, secondary = emptyList())

        val resolved = if (mergedPrimary.isNotEmpty() || isAll) {
            mergedPrimary
        } else {
            val topPool = runCatching {
                cinemetaApi.getTopMovies().metas.mapNotNull { it.toMediaItem(MediaType.MOVIE) }
            }.getOrDefault(emptyList()) + cachedItems.values.filter { it.mediaType == MediaType.MOVIE }
            val filtered = when {
                isHindiFilter -> topPool.filter { it.isHindiDubbed }.ifEmpty { topPool }
                isAnimeFilter -> topPool.filter { m ->
                    m.genres.any { it.contains("Animation", true) || it.contains("Anime", true) }
                }.ifEmpty { topPool }
                isClassicsFilter -> topPool.filter {
                    it.releaseYear.toIntOrNull()?.let { y -> y <= 2012 } == true
                }.ifEmpty { topPool }
                else -> topPool.filter { m -> m.genres.any { it.contains(rawGenre, ignoreCase = true) } }
                    .ifEmpty { topPool }
            }
            mergeCatalogStreams(filtered, emptyList())
        }

        if (resolved.isEmpty()) {
            throw IllegalStateException("Unable to load films right now. Please retry.")
        }
        resolved.distinctBy { it.mediaKey }.take(48).also(::cacheAll)
    }

    suspend fun loadSeries(genreFilter: String? = null): List<MediaItem> = coroutineScope {
        val rawGenre = genreFilter?.trim().orEmpty()
        val isAll = rawGenre.isBlank() || rawGenre.equals("All", true)
        val isHindiFilter = rawGenre.equals("Hindi & Indian", true) || rawGenre.equals("Hindi", true)
        val isAnimeFilter = rawGenre.equals("Anime", true)
        val isClassicsFilter = rawGenre.equals("Classics", true) || rawGenre.equals("Classic", true)

        val list = runCatching {
            when {
                isHindiFilter -> fetchHindiIndianCatalog(seriesOnly = true, limit = 36)
                isAnimeFilter -> fetchAnimeCatalog(seriesOnly = true, limit = 36)
                isClassicsFilter -> fetchClassicsCatalog(seriesOnly = true, limit = 36)
                isAll -> cinemetaApi.getTopSeries().metas.mapNotNull { it.toMediaItem(MediaType.SERIES) }
                else -> cinemetaApi.getSeriesByGenre(rawGenre).metas.mapNotNull { it.toMediaItem(MediaType.SERIES) }
            }
        }.getOrDefault(emptyList())

        val mergedList = mergeCatalogStreams(primary = list, secondary = emptyList())

        val finalList = mergedList.ifEmpty {
            val shows = runCatching {
                tvMazeApi.getShows(0).mapNotNull { it.toMediaItem() }
            }.getOrDefault(emptyList()) + cachedItems.values.filter { it.mediaType == MediaType.SERIES }
            val filtered = when {
                isAll -> shows
                isHindiFilter -> shows.filter { it.isHindiDubbed }.ifEmpty { shows }
                isAnimeFilter -> shows.filter { s ->
                    s.genres.any { it.contains("Animation", true) || it.contains("Anime", true) }
                }.ifEmpty { shows }
                isClassicsFilter -> shows.filter {
                    it.releaseYear.toIntOrNull()?.let { y -> y <= 2014 } == true
                }.ifEmpty { shows }
                else -> shows.filter { s -> s.genres.any { it.contains(rawGenre, ignoreCase = true) } }
                    .ifEmpty { shows }
            }
            mergeCatalogStreams(filtered, emptyList())
        }
        if (finalList.isEmpty()) {
            throw IllegalStateException("Unable to load series right now. Please retry.")
        }
        finalList.distinctBy { it.mediaKey }.take(48).also(::cacheAll)
    }

    /**
     * Instant zero-latency smart local search hints from already loaded catalog items,
     * including typo-tolerant fuzzy matching via [com.example.core.ContentIdentityMatcher].
     */
    fun getLocalHints(query: String, limit: Int = 6): List<MediaItem> {
        val clean = query.trim()
        if (clean.isEmpty()) return emptyList()
        val tokens = clean.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }

        return cachedItems.values
            .filter { it.hasNxshaPlayableId }
            .mapNotNull { rawItem ->
                val item = hydrateWithNxshaSync(rawItem)
                val titleLower = item.title.lowercase()
                val genreHit = item.genres.any { it.contains(clean, ignoreCase = true) }
                val allTokensMatch = tokens.all { token ->
                    titleLower.contains(token) ||
                        item.genres.any { it.contains(token, ignoreCase = true) } ||
                        item.releaseYear.contains(token)
                }
                val fuzzyScore = com.example.core.ContentIdentityMatcher.scoreFuzzySearchMatch(item, clean)
                if (!titleLower.contains(clean, ignoreCase = true) && !genreHit && !allTokensMatch && fuzzyScore <= 0) {
                    return@mapNotNull null
                }

                var score = fuzzyScore
                if (titleLower == clean.lowercase()) score += 220
                if (titleLower.startsWith(clean.lowercase())) score += 120
                if (titleLower.split(Regex("\\s+")).any { it.startsWith(clean.lowercase()) }) score += 65
                if (titleLower.contains(clean.lowercase())) score += 35
                if (allTokensMatch) score += 20
                if (item.posterUrl.isNotBlank()) score += 12
                if (item.isHindiDubbed) score += 6
                item to score
            }
            .sortedWith(
                compareByDescending<Pair<MediaItem, Int>> { it.second }
                    .thenByDescending { it.first.rating }
            )
            .map { it.first }
            .distinctBy { it.mediaKey }
            .take(limit)
    }

    /**
     * Fast live Smart Search hint lookup with posters synced with Nxsha IDs.
     */
    suspend fun fetchSmartHints(query: String, limit: Int = 6): List<MediaItem> = coroutineScope {
        val trimmed = query.trim()
        if (trimmed.length < 2) return@coroutineScope getLocalHints(trimmed, limit)

        val local = getLocalHints(trimmed, limit)
        val remoteMovies = async {
            withTimeoutOrNull(2500L) {
                runCatching {
                    cinemetaApi.searchMovies(trimmed).metas.mapNotNull { it.toMediaItem(MediaType.MOVIE) }
                }.getOrDefault(emptyList())
            }.orEmpty()
        }
        val remoteSeries = async {
            withTimeoutOrNull(2500L) {
                runCatching {
                    cinemetaApi.searchSeries(trimmed).metas.mapNotNull { it.toMediaItem(MediaType.SERIES) }
                }.getOrDefault(emptyList())
            }.orEmpty()
        }

        val movies = remoteMovies.await()
        val series = remoteSeries.await()
        val baseCombined = buildList {
            val max = maxOf(movies.size, series.size)
            for (i in 0 until max) {
                if (i < movies.size) add(movies[i])
                if (i < series.size) add(series[i])
            }
            addAll(local)
        }
        val combined = mergeCatalogStreams(baseCombined, emptyList())
            .distinctBy { it.mediaKey }
            .sortedWith(
                compareByDescending<MediaItem> { it.hasNxshaPlayableId }
                    .thenByDescending { it.title.startsWith(trimmed, ignoreCase = true) }
                    .thenByDescending { it.posterUrl.isNotBlank() }
                    .thenByDescending { it.rating }
            )

        cacheAll(combined)
        combined.take(limit)
    }

    suspend fun search(query: String): List<MediaItem> = coroutineScope {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@coroutineScope emptyList()

        val cacheKey = trimmed.lowercase()
        val now = System.currentTimeMillis()
        searchCache[cacheKey]?.takeIf { now - it.savedAtMs <= SEARCH_CACHE_TTL_MS }?.let { cached ->
            return@coroutineScope cached.value.map(::hydrateWithNxshaSync)
        }

        // Direct TMDB ID lookup (e.g., "550" or "tmdb:550")
        MultiApiIntegrationService.parseExplicitTmdbId(trimmed)?.let { explicitTmdb ->
            val tmdbDirect = withTimeoutOrNull(3500L) { multiApi.fetchTmdbById(explicitTmdb) }?.item
            if (tmdbDirect != null) {
                val single = listOf(hydrateWithNxshaSync(tmdbDirect)).filter { it.hasNxshaPlayableId }
                cacheAll(single)
                searchCache[cacheKey] = TimedEntry(single, now)
                return@coroutineScope single
            }
        }

        val variants = normalizeSearchVariants(trimmed)
        var merged: List<MediaItem> = emptyList()

        for (variant in variants) {
            val tmdbDeferred = async {
                withTimeoutOrNull(3500L) { multiApi.searchTmdbMulti(variant) }.orEmpty()
            }
            val moviesDeferred = async {
                runCatching { cinemetaApi.searchMovies(variant).metas.mapNotNull { it.toMediaItem(MediaType.MOVIE) } }
                    .getOrDefault(emptyList())
            }
            val seriesDeferred = async {
                runCatching { cinemetaApi.searchSeries(variant).metas.mapNotNull { it.toMediaItem(MediaType.SERIES) } }
                    .getOrDefault(emptyList())
            }
            val tmdbResults = tmdbDeferred.await()
            val movies = moviesDeferred.await()
            var series = seriesDeferred.await()

            if (series.isEmpty() && tmdbResults.none { it.mediaType == MediaType.SERIES }) {
                series = withTimeoutOrNull(3000L) {
                    multiApi.searchTvMazeShows(variant)
                }.orEmpty().filter { it.hasNxshaPlayableId }
            }

            val primaryList = buildList {
                addAll(tmdbResults)
                val max = maxOf(movies.size, series.size)
                for (i in 0 until max) {
                    if (i < movies.size) add(movies[i])
                    if (i < series.size) add(series[i])
                }
            }
            val combined = mergeCatalogStreams(primaryList, emptyList())
                .distinctBy { "${it.mediaType}_${normalizeTitleKey(it.title).ifBlank { it.mediaKey }}" }
                .sortedWith(
                    compareByDescending<MediaItem> { it.hasNxshaPlayableId }
                        .thenByDescending { it.title.equals(variant, ignoreCase = true) }
                        .thenByDescending { it.title.startsWith(variant, ignoreCase = true) }
                        .thenByDescending { it.rating }
                )

            if (combined.isNotEmpty()) {
                merged = combined
                break
            }
        }

        cacheAll(merged)
        if (merged.isNotEmpty()) {
            searchCache[cacheKey] = TimedEntry(merged, System.currentTimeMillis())
        }
        merged
    }

    /**
     * Loads full movie/series details synchronized with Nxsha (`https://nxsha.space`).
     */
    suspend fun loadDetails(
        media: MediaItem,
        watchmodeEnabled: Boolean = false
    ): MediaDetails = coroutineScope {
        val now = System.currentTimeMillis()
        val enrichedInput = hydrateWithNxshaSync(media)

        detailsCache[media.mediaKey]?.takeIf { now - it.savedAtMs <= DETAILS_CACHE_TTL_MS }?.let { cached ->
            val updatedItem = hydrateWithNxshaSync(cached.value.item)
            return@coroutineScope cached.value.copy(
                item = updatedItem,
                similar = cached.value.similar.map(::hydrateWithNxshaSync)
            )
        }

        // 1. TMDB primary details path (by TMDB ID or via IMDb -> TMDB mapping when TMDB key configured)
        val explicitTmdbId = enrichedInput.tmdbId?.takeIf { it.isNotBlank() }
            ?: enrichedInput.id.takeIf { it.startsWith("tmdb_") }?.removePrefix("tmdb_")
        val resolvedTmdbFromImdb = if (explicitTmdbId == null && enrichedInput.imdbId?.startsWith("tt") == true && multiApi.tmdbApiKey != null) {
            withTimeoutOrNull(3000L) { multiApi.findTmdbByImdbId(enrichedInput.imdbId) }?.first
        } else null
        val targetTmdbId = explicitTmdbId ?: resolvedTmdbFromImdb

        if (!targetTmdbId.isNullOrBlank() && multiApi.tmdbApiKey != null) {
            val tmdbDetails = withTimeoutOrNull(4500L) {
                multiApi.fetchTmdbById(targetTmdbId, enrichedInput.mediaType)
            }
            if (tmdbDetails != null) {
                val workingItem = hydrateWithNxshaSync(tmdbDetails.item)
                var seasons = tmdbDetails.seasons
                var attr = MultiApiIntegrationService.TMDB_ATTRIBUTION
                if (workingItem.mediaType == MediaType.SERIES && seasons.isEmpty() && !workingItem.imdbId.isNullOrBlank()) {
                    val tvMazeFallback = enrichTvSeasonsFromTvMaze(workingItem.imdbId, workingItem)
                    if (tvMazeFallback.isNotEmpty()) {
                        seasons = tvMazeFallback
                        attr = "${MultiApiIntegrationService.TMDB_ATTRIBUTION} · ${MultiApiIntegrationService.TVMAZE_ATTRIBUTION}"
                    }
                }
                val offers = if (!workingItem.imdbId.isNullOrBlank()) {
                    multiApi.fetchWatchmodeOffers(workingItem.imdbId, enabled = watchmodeEnabled)
                } else emptyList()
                val combinedSimilar = tmdbDetails.similar
                    .filter { it.mediaKey != workingItem.mediaKey && it.hasNxshaPlayableId }
                    .map(::hydrateWithNxshaSync)
                    .distinctBy { it.mediaKey }
                    .take(14)
                val enriched = tmdbDetails.copy(
                    item = workingItem.copy(ottOffers = offers, attributionNote = attr),
                    seasons = seasons,
                    similar = combinedSimilar,
                    ottOffers = offers,
                    attributionNote = attr
                )
                cacheAll(listOf(enriched.item) + combinedSimilar)
                detailsCache[media.mediaKey] = TimedEntry(enriched, now)
                return@coroutineScope enriched
            }
        }

        // 2. Cinemeta zero-key details path via real IMDb ID (tt...)
        val externalId = enrichedInput.imdbId?.takeIf { it.startsWith("tt") }
            ?: enrichedInput.id.takeIf { it.startsWith("tt") }
        if (!externalId.isNullOrBlank()) {
            val typePath = if (enrichedInput.mediaType == MediaType.SERIES) "series" else "movie"
            val cinemetaDetail = runCatching {
                cinemetaApi.getMeta(typePath, externalId).meta
            }.getOrNull()

            if (cinemetaDetail != null) {
                val baseUpdated = cinemetaDetail.toMediaItem(enrichedInput.mediaType) ?: enrichedInput
                val updated = hydrateWithNxshaSync(
                    baseUpdated.copy(
                        tmdbId = enrichedInput.tmdbId ?: baseUpdated.tmdbId,
                        tvMazeId = enrichedInput.tvMazeId ?: baseUpdated.tvMazeId,
                        aniListId = enrichedInput.aniListId ?: baseUpdated.aniListId
                    )
                )
                cacheAll(listOf(updated))

                val rawExtractedCast = extractCastAndCrewFromCinemeta(cinemetaDetail)
                val extractedCast = withTimeoutOrNull(2800L) {
                    batchPopulateWikiPortraits(rawExtractedCast, updated.title)
                } ?: rawExtractedCast

                var seasons = cinemetaDetail.videos.orEmpty()
                    .filter { (it.season ?: 0) > 0 && ((it.episode ?: it.number ?: 0) > 0) }
                    .groupBy { it.season ?: 1 }
                    .toSortedMap()
                    .map { (seasonNum, vids) ->
                        SeasonInfo(
                            seasonNumber = seasonNum,
                            name = "Season $seasonNum",
                            episodes = vids.sortedBy { it.episode ?: it.number ?: 0 }.map { ep ->
                                val epNum = ep.episode ?: ep.number ?: 1
                                EpisodeItem(
                                    id = ep.id ?: "${externalId}_s${seasonNum}_e${epNum}",
                                    seasonNumber = seasonNum,
                                    episodeNumber = epNum,
                                    title = (ep.title ?: ep.name)?.ifBlank { "Episode $epNum" } ?: "Episode $epNum",
                                    overview = (ep.overview ?: ep.description).orEmpty()
                                        .ifBlank { "Season $seasonNum, Episode $epNum" },
                                    stillUrl = ep.thumbnail?.let(::upgradeHttps)
                                        ?: updated.backdropUrl.ifBlank { updated.posterUrl },
                                    runtimeMinutes = updated.runtimeMinutes,
                                    airDate = ep.released?.take(10).orEmpty()
                                )
                            }
                        )
                    }

                var attrNote = updated.attributionNote
                if (updated.mediaType == MediaType.SERIES && seasons.isEmpty()) {
                    val tvMazeFallback = enrichTvSeasonsFromTvMaze(externalId, updated)
                    if (tvMazeFallback.isNotEmpty()) {
                        seasons = tvMazeFallback
                        attrNote = MultiApiIntegrationService.TVMAZE_ATTRIBUTION
                    }
                }

                val offers = multiApi.fetchWatchmodeOffers(externalId, enabled = watchmodeEnabled)
                val primaryGenre = updated.genres.firstOrNull()
                val similar = cachedItems.values
                    .filter { it.mediaKey != updated.mediaKey && it.mediaType == updated.mediaType && it.hasNxshaPlayableId }
                    .sortedByDescending { candidate ->
                        if (primaryGenre != null && candidate.genres.any { it.equals(primaryGenre, true) }) 1 else 0
                    }
                    .map(::hydrateWithNxshaSync)
                    .distinctBy { it.mediaKey }
                    .take(14)

                val finalItem = updated.copy(ottOffers = offers, attributionNote = attrNote)
                val details = MediaDetails(
                    item = finalItem,
                    cast = extractedCast,
                    seasons = seasons,
                    similar = similar,
                    ottOffers = offers,
                    attributionNote = attrNote
                )
                cacheAll(listOf(details.item))
                detailsCache[media.mediaKey] = TimedEntry(details, System.currentTimeMillis())
                return@coroutineScope details
            }
        }

        // 3. AniList GraphQL anime details + accurate IMDb/TMDB cross-match
        val aniId = enrichedInput.aniListId ?: enrichedInput.id.takeIf { it.startsWith("anilist_") }?.removePrefix("anilist_")
        if (!aniId.isNullOrBlank()) {
            val (fetchedItem, extMeta) = withTimeoutOrNull(4000L) {
                multiApi.fetchAniListDetails(aniId)
            } ?: (null to null)
            var workingItem = hydrateWithNxshaSync(
                (fetchedItem ?: enrichedInput).copy(
                    aniListId = aniId,
                    animeMetadata = extMeta
                )
            )
            val matchedPlayable = findPlayableMatchByTitle(workingItem.title, workingItem.mediaType)
            if (matchedPlayable != null) {
                workingItem = hydrateWithNxshaSync(
                    workingItem.copy(
                        imdbId = matchedPlayable.imdbId ?: workingItem.imdbId,
                        tmdbId = matchedPlayable.tmdbId ?: workingItem.tmdbId
                    )
                )
            }
            val aniCast = extMeta?.characters.orEmpty().map { c ->
                CastMember(name = c.name, role = c.role, photoUrl = c.imageUrl)
            }
            val similar = cachedItems.values
                .filter { it.mediaKey != workingItem.mediaKey && it.hasNxshaPlayableId }
                .map(::hydrateWithNxshaSync)
                .take(12)
            val details = MediaDetails(
                item = workingItem,
                cast = aniCast,
                similar = similar,
                animeMetadata = extMeta,
                attributionNote = "Anime metadata via AniList GraphQL"
            )
            cacheAll(listOf(details.item))
            detailsCache[media.mediaKey] = TimedEntry(details, System.currentTimeMillis())
            return@coroutineScope details
        }

        // 4. TVmaze secondary TV details path
        if (enrichedInput.mediaType == MediaType.SERIES && (!enrichedInput.tvMazeId.isNullOrBlank() || enrichedInput.id.startsWith("tvm_"))) {
            val tvDetails = loadTvMazeDetails(enrichedInput, watchmodeEnabled)
            val mergedItem = hydrateWithNxshaSync(tvDetails.item)
            val enrichedTv = tvDetails.copy(
                item = mergedItem,
                similar = tvDetails.similar.filter { it.hasNxshaPlayableId }.map(::hydrateWithNxshaSync).distinctBy { it.mediaKey }.take(14)
            )
            cacheAll(listOf(enrichedTv.item))
            detailsCache[media.mediaKey] = TimedEntry(enrichedTv, System.currentTimeMillis())
            return@coroutineScope enrichedTv
        }

        val finalFallbackItem = if (!enrichedInput.hasNxshaPlayableId) {
            ensurePlayableExternalIds(enrichedInput)
        } else {
            enrichedInput
        }
        val similar = cachedItems.values
            .filter { it.mediaKey != finalFallbackItem.mediaKey && it.mediaType == finalFallbackItem.mediaType && it.hasNxshaPlayableId }
            .map(::hydrateWithNxshaSync)
            .take(12)
        val fallbackDetails = MediaDetails(item = finalFallbackItem, similar = similar)
        if (finalFallbackItem.hasNxshaPlayableId) {
            cacheAll(listOf(finalFallbackItem))
            detailsCache[media.mediaKey] = TimedEntry(fallbackDetails, System.currentTimeMillis())
        }
        fallbackDetails
    }

    /**
     * Resolves a verified TMDB/IMDb external ID for Vega-origin or AniList-only items whose IDs
     * are missing (`hasNxshaPlayableId == false`), enabling seamless Nxsha automatic failover.
     */
    suspend fun ensurePlayableExternalIds(media: MediaItem): MediaItem {
        val initial = hydrateWithNxshaSync(media)
        if (initial.hasNxshaPlayableId) return initial

        val cleanedTitle = com.example.model.MediaTitleSanitizer.cleanTitle(initial.title)
        val normTarget = normalizeTitleKey(cleanedTitle)
        if (normTarget.length < 2) return initial

        // 1. Fast in-memory catalog check
        val localMatch = cachedItems.values
            .filter { it.hasNxshaPlayableId }
            .sortedByDescending { if (it.mediaType == initial.mediaType) 1 else 0 }
            .firstOrNull { candidate ->
                val normCand = normalizeTitleKey(com.example.model.MediaTitleSanitizer.cleanTitle(candidate.title))
                normCand == normTarget ||
                    (normTarget.length >= 6 && (normCand.startsWith(normTarget) || normTarget.startsWith(normCand)))
            }
        if (localMatch != null) {
            return hydrateWithNxshaSync(
                initial.copy(
                    imdbId = localMatch.imdbId ?: initial.imdbId,
                    tmdbId = localMatch.tmdbId ?: initial.tmdbId,
                    mediaType = if (initial.isFromVegaProvider || initial.id.startsWith("vega_")) localMatch.mediaType else initial.mediaType
                )
            )
        }

        // 2. Network resolution across title variants (TMDB + zero-key Cinemeta)
        val variants = com.example.vega.VegaProviderRepository.buildSmartSearchQueryVariants(cleanedTitle)
            .ifEmpty { listOf(cleanedTitle) }
            .take(3)

        for (variant in variants) {
            val match = findPlayableMatchAcrossTypes(variant, initial.mediaType, initial.releaseYear)
            if (match != null && match.hasNxshaPlayableId) {
                val resolved = hydrateWithNxshaSync(
                    initial.copy(
                        imdbId = match.imdbId ?: initial.imdbId,
                        tmdbId = match.tmdbId ?: initial.tmdbId,
                        mediaType = if (initial.isFromVegaProvider || initial.id.startsWith("vega_")) match.mediaType else initial.mediaType
                    )
                )
                cacheAll(listOf(match))
                return resolved
            }
        }
        return initial
    }

    private suspend fun findPlayableMatchAcrossTypes(
        title: String,
        preferredType: MediaType,
        releaseYear: String
    ): MediaItem? = coroutineScope {
        val clean = title.trim()
        if (clean.length < 2) return@coroutineScope null
        val normClean = normalizeTitleKey(clean)

        val tmdbDef = async {
            withTimeoutOrNull(3000L) { multiApi.searchTmdbMulti(clean) }.orEmpty()
                .filter { it.hasNxshaPlayableId }
        }
        val seriesDef = async {
            withTimeoutOrNull(3000L) {
                runCatching { cinemetaApi.searchSeries(clean).metas }.getOrDefault(emptyList())
                    .mapNotNull { it.toMediaItem(MediaType.SERIES) }
                    .filter { it.hasNxshaPlayableId }
            }.orEmpty()
        }
        val moviesDef = async {
            withTimeoutOrNull(3000L) {
                runCatching { cinemetaApi.searchMovies(clean).metas }.getOrDefault(emptyList())
                    .mapNotNull { it.toMediaItem(MediaType.MOVIE) }
                    .filter { it.hasNxshaPlayableId }
            }.orEmpty()
        }

        val candidates = (tmdbDef.await() + seriesDef.await() + moviesDef.await())
            .filter { cand ->
                val normCand = normalizeTitleKey(com.example.model.MediaTitleSanitizer.cleanTitle(cand.title))
                normCand == normClean ||
                    normCand.startsWith(normClean) ||
                    normClean.startsWith(normCand) ||
                    com.example.vega.VegaProviderRepository.isAcceptableTitleMatch(
                        candidateTitle = cand.title,
                        targetTitle = clean,
                        releaseYear = releaseYear,
                        mediaType = cand.mediaType
                    )
            }
        if (candidates.isEmpty()) return@coroutineScope null

        candidates.maxByOrNull { cand ->
            val normCand = normalizeTitleKey(com.example.model.MediaTitleSanitizer.cleanTitle(cand.title))
            var score = 0
            if (normCand == normClean) score += 200
            else if (normCand.startsWith(normClean)) score += 120
            if (cand.mediaType == preferredType) score += 40
            if (!cand.tmdbId.isNullOrBlank()) score += 25
            if (!cand.imdbId.isNullOrBlank()) score += 20
            if (releaseYear.isNotBlank() && cand.releaseYear == releaseYear) score += 30
            score
        }
    }

    private suspend fun enrichTvSeasonsFromTvMaze(imdbId: String, media: MediaItem): List<SeasonInfo> {
        val show = withTimeoutOrNull(3500L) { multiApi.lookupTvMazeByImdb(imdbId) } ?: return emptyList()
        val tvId = show.tvMazeId ?: return emptyList()
        val eps = withTimeoutOrNull(3500L) { multiApi.fetchTvMazeEpisodes(tvId) }.orEmpty()
        return eps.groupBy { it.seasonNumber }.toSortedMap().map { (sNum, list) ->
            SeasonInfo(
                seasonNumber = sNum,
                name = "Season $sNum",
                episodes = list.map { ep ->
                    ep.copy(stillUrl = ep.stillUrl.ifBlank { media.backdropUrl.ifBlank { media.posterUrl } })
                }
            )
        }
    }

    private suspend fun findPlayableMatchByTitle(title: String, mediaType: MediaType): MediaItem? {
        val clean = title.trim()
        if (clean.length < 2) return null
        val tmdbMatch = withTimeoutOrNull(2500L) {
            multiApi.searchTmdbMulti(clean).firstOrNull {
                it.mediaType == mediaType && !it.tmdbId.isNullOrBlank()
            }
        }
        if (tmdbMatch != null) return tmdbMatch
        return withTimeoutOrNull(2500L) {
            val metas = if (mediaType == MediaType.SERIES) {
                runCatching { cinemetaApi.searchSeries(clean).metas }.getOrDefault(emptyList())
            } else {
                runCatching { cinemetaApi.searchMovies(clean).metas }.getOrDefault(emptyList())
            }
            metas.mapNotNull { it.toMediaItem(mediaType) }
                .firstOrNull { !it.imdbId.isNullOrBlank() }
        }
    }

    suspend fun loadSubtitlesForPlayback(
        context: Context,
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0
    ): Pair<OpenSubtitleSearchResult, List<com.example.model.SubtitleCandidate>> {
        val searchResult = multiApi.searchSubtitles(
            imdbId = media.imdbId,
            title = media.title,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            languages = "hi,en"
        )
        val cached = mutableListOf<com.example.model.SubtitleCandidate>()
        // Cache top Hindi subtitle and top English subtitle automatically if quota allows
        val topHindi = searchResult.candidates.firstOrNull { it.languageCode.equals("hi", true) }
        val topEnglish = searchResult.candidates.firstOrNull { it.languageCode.equals("en", true) }
        listOfNotNull(topHindi, topEnglish).forEach { candidate ->
            val downloaded = multiApi.downloadAndCacheSubtitle(context, candidate)
            cached.add(downloaded ?: candidate)
        }
        val remaining = searchResult.candidates.filterNot { c -> cached.any { it.fileId == c.fileId } }
        return searchResult to (cached + remaining)
    }

    /**
     * Enriches cast & crew members with verified portrait photos asynchronously so the Details UI
     * never blocks waiting for actor photo lookups. Enforces strict name-to-person verification
     * so an actor or director is NEVER assigned another person's photo.
     */
    suspend fun enrichDetailsCastPhotos(details: MediaDetails): MediaDetails = coroutineScope {
        var workingCast = details.cast

        // For series with an IMDb ID, TVMaze's IMDb lookup provides instant full cast & crew with real portraits
        val externalId = details.item.resolvedExternalId
        if (details.item.mediaType == MediaType.SERIES && externalId.startsWith("tt") &&
            (workingCast.isEmpty() || workingCast.any { it.photoUrl.isNullOrBlank() })
        ) {
            val tvMazeCast = fetchTvMazeCastByImdb(externalId)
            if (tvMazeCast.isNotEmpty()) {
                workingCast = mergeCastWithPhotos(workingCast, tvMazeCast)
            }
        }

        if (workingCast.isEmpty()) return@coroutineScope details
        val enriched = enrichCastPhotos(workingCast, details.item.title)
        details.copy(cast = enriched)
    }

    private fun extractCastAndCrewFromCinemeta(meta: CinemetaMetaDto): List<CastMember> {
        val result = mutableListOf<CastMember>()
        val seenNames = mutableSetOf<String>()

        fun addMember(name: String?, role: String, photoUrl: String?) {
            val clean = name?.trim().orEmpty()
            if (clean.isBlank()) return
            val key = normalizePersonKey(clean)
            if (key.isBlank()) return
            val cachedPhoto = personPhotoCache[key]?.takeIf { it.isNotBlank() && isValidPortraitThumbnailUrl(it) }
            val resolvedPhoto = photoUrl?.takeIf { it.isNotBlank() && isValidPortraitThumbnailUrl(it) } ?: cachedPhoto
            if (seenNames.add(key)) {
                if (!resolvedPhoto.isNullOrBlank()) {
                    personPhotoCache[key] = resolvedPhoto
                }
                result.add(
                    CastMember(
                        name = clean,
                        role = role.ifBlank { "Cast" },
                        photoUrl = resolvedPhoto
                    )
                )
            }
        }

        // 1. Rich Crew (Director, Writer, Creator, Producer) with direct TMDB portrait photos when available
        val keyJobs = setOf("Director", "Writer", "Screenplay", "Creator", "Executive Producer", "Producer")
        meta.creditsCrew.orEmpty()
            .filter { it.job in keyJobs }
            .sortedBy {
                when (it.job) {
                    "Director" -> 0
                    "Creator" -> 1
                    "Writer", "Screenplay" -> 2
                    else -> 3
                }
            }
            .take(5)
            .forEach { crew ->
                addMember(
                    name = crew.name,
                    role = crew.job ?: "Crew",
                    photoUrl = toTmdbProfileUrl(crew.profilePath)
                )
            }

        // 2. Fallback Directors & Writers from top-level arrays or links
        meta.director.orEmpty().take(3).forEach { dir ->
            addMember(name = dir, role = "Director", photoUrl = null)
        }
        meta.writer.orEmpty().take(2).forEach { writer ->
            addMember(name = writer, role = "Writer", photoUrl = null)
        }
        meta.links.orEmpty()
            .filter { it.category.equals("Directors", true) || it.category.equals("Director", true) }
            .take(3)
            .forEach { link -> addMember(name = link.name, role = "Director", photoUrl = null) }
        meta.links.orEmpty()
            .filter { it.category.equals("Writers", true) || it.category.equals("Writer", true) }
            .take(2)
            .forEach { link -> addMember(name = link.name, role = "Writer", photoUrl = null) }

        // 3. Rich Cast with Character names & direct TMDB portrait photos
        meta.creditsCast.orEmpty().take(14).forEach { actor ->
            addMember(
                name = actor.name,
                role = actor.character?.trim()?.takeIf { it.isNotBlank() } ?: "Cast",
                photoUrl = toTmdbProfileUrl(actor.profilePath)
            )
        }

        // 4. Fallback Cast from top-level cast array or links
        meta.cast.orEmpty().take(14).forEach { actor ->
            addMember(name = actor, role = "Cast", photoUrl = null)
        }
        meta.links.orEmpty()
            .filter { it.category.equals("Cast", true) }
            .take(14)
            .forEach { link -> addMember(name = link.name, role = "Cast", photoUrl = null) }

        return result.take(16)
    }

    private fun toTmdbProfileUrl(profilePath: String?): String? {
        val path = profilePath?.trim().orEmpty()
        if (path.isBlank()) return null
        return if (path.startsWith("http")) upgradeHttps(path)
        else "https://image.tmdb.org/t/p/w185${if (path.startsWith("/")) path else "/$path"}"
    }

    /**
     * Normalizes a person's name or Wikipedia page title for strict identity verification.
     * Strips parenthetical disambiguations like "(actor)", "(director)", "(born 1974)"
     * and punctuation/diacritics so "Robert Downey Jr." matches "Robert Downey Jr. (actor)"
     * while NEVER matching a different person like "Robert Duvall" or a movie page.
     */
    private fun normalizePersonKey(raw: String): String {
        val withoutParens = raw.replace(Regex("\\s*\\([^)]*\\)"), "").trim()
        val deAccented = java.text.Normalizer.normalize(withoutParens, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        return deAccented
            .lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun hasScreenProfessionKeyword(text: String?): Boolean {
        val lower = text?.lowercase().orEmpty()
        if (lower.isBlank()) return false
        val keywords = listOf(
            "actor",
            "actress",
            "director",
            "filmmaker",
            "screenwriter",
            "producer",
            "comedian",
            "cinematographer",
            "composer",
            "film",
            "television",
            "voice",
            "stunt",
            "entertainer",
            "performer",
            "writer",
            "author",
            "creator",
            "showrunner"
        )
        return keywords.any { lower.contains(it) }
    }

    private fun hasNonScreenHomonymProfession(text: String?): Boolean {
        val lower = text?.lowercase().orEmpty()
        if (lower.isBlank()) return false
        val nonScreenProfessions = listOf(
            "politician",
            "footballer",
            "baseball",
            "basketball",
            "cricketer",
            "ice hockey",
            "rugby",
            "golfer",
            "swimmer",
            "cyclist",
            "bishop",
            "archbishop",
            "general",
            "admiral",
            "judge",
            "GOVERNOR".lowercase(),
            "senator",
            "mp ",
            "member of parliament",
            "physicist",
            "chemist",
            "botanist",
            "mathematician"
        )
        return nonScreenProfessions.any { lower.contains(it) } && !hasScreenProfessionKeyword(lower)
    }

    /**
     * Verifies that a candidate Wikipedia/TVMaze person title actually corresponds to `targetPersonName`
     * and is a film/television cast or crew member — never a movie title, disambiguation page,
     * politician/athlete homonym, or a different person.
     */
    private fun isVerifiedPersonTitleMatch(
        targetPersonName: String,
        candidateTitle: String?,
        shortDescription: String? = null,
        isDisambiguation: Boolean = false,
        requireScreenProfessionInWikiDesc: Boolean = false
    ): Boolean {
        if (isDisambiguation) return false
        val rawCandidate = candidateTitle?.trim().orEmpty()
        if (rawCandidate.isBlank()) return false

        // Reject Wikipedia pages whose parenthetical suffix is clearly not a screen person
        val parenSuffix = Regex("\\(([^)]*)\\)").find(rawCandidate)?.groupValues?.getOrNull(1)?.lowercase().orEmpty()
        if (parenSuffix.isNotBlank()) {
            val nonPersonTags = listOf(
                "film", "movie", "series", "season", "episode", "album", "song", "novel",
                "book", "band", "company", "character", "disambiguation", "politician",
                "footballer", "baseball", "basketball", "cricketer", "hockey", "bishop",
                "judge", "general", "senator", "governor", "physicist"
            )
            if (nonPersonTags.any { parenSuffix.contains(it) }) return false
        }

        val descLower = shortDescription?.lowercase().orEmpty()
        if (descLower.isNotBlank()) {
            val nonPersonDesc = listOf(
                "disambiguation page", "television series", "feature film", "film by",
                "studio album", "video game", "fictional character", "wikimedia list"
            )
            if (nonPersonDesc.any { descLower.contains(it) }) return false
            if (hasNonScreenHomonymProfession(descLower)) return false
            if (requireScreenProfessionInWikiDesc && !hasScreenProfessionKeyword(descLower) && !hasScreenProfessionKeyword(parenSuffix)) {
                return false
            }
        }

        val targetKey = normalizePersonKey(targetPersonName)
        val candidateKey = normalizePersonKey(rawCandidate)
        if (targetKey.isBlank() || candidateKey.isBlank()) return false
        if (targetKey == candidateKey) return true

        val targetTokens = targetKey.split(" ").filter { it.isNotBlank() }
        val candidateTokens = candidateKey.split(" ").filter { it.isNotBlank() }
        if (targetTokens.size < 2 || candidateTokens.size < 2) return false

        // Reject if one has a generational suffix (jr, sr, ii, iii, iv) and the other does not
        val suffixes = setOf("jr", "sr", "ii", "iii", "iv")
        val targetSuffix = targetTokens.lastOrNull()?.takeIf { it in suffixes }
        val candidateSuffix = candidateTokens.lastOrNull()?.takeIf { it in suffixes }
        if (targetSuffix != candidateSuffix) return false

        // First and last name must match exactly (allows middle initial/name in Wikipedia title, e.g., "Michael B. Jordan" / "Samuel L. Jackson")
        val firstMatches = targetTokens.first() == candidateTokens.first()
        val lastMatches = targetTokens.last() == candidateTokens.last()
        return firstMatches && lastMatches && targetTokens.all { tok ->
            candidateTokens.any { cTok -> cTok == tok || (tok.length == 1 && cTok.startsWith(tok)) }
        }
    }

    /**
     * Filters out generic non-portrait Wikimedia icons (flags, maps, film clapperboards, speaker icons, logos).
     */
    private fun isValidPortraitThumbnailUrl(url: String?): Boolean {
        val clean = url?.trim().orEmpty()
        if (clean.isBlank()) return false
        val lower = clean.lowercase()
        val bannedPatterns = listOf(
            "flag_of_",
            "locator_map",
            "map_of_",
            "commons-logo",
            "ambox_",
            "question_book",
            "disambig",
            "no_image",
            "replace_this_image",
            "defaut.svg",
            "default_avatar",
            "crystal_clear",
            "nuvola_",
            "folder_",
            "red_pog",
            "blue_pog",
            "symbol_support",
            "oojs_ui",
            "edit-clear",
            "wikidata-logo",
            "wikisource-logo",
            "speaker_icon",
            "audio_icon",
            ".svg.png"
        )
        return bannedPatterns.none { lower.contains(it) }
    }

    /**
     * Resolves up to 16 cast & crew portraits in a single MediaWiki `pageimages` batch call,
     * tracking exact `normalized` and `redirects` chains and verifying `wikibase-shortdesc`
     * so homonym non-actor pages (e.g. politicians or athletes with the same name) are skipped
     * and resolved with role/film disambiguation instead.
     */
    private suspend fun batchPopulateWikiPortraits(
        cast: List<CastMember>,
        mediaTitle: String = ""
    ): List<CastMember> {
        val missing = cast.filter { it.photoUrl.isNullOrBlank() }
        if (missing.isEmpty()) return cast

        val titlesParam = missing.map { it.name.trim() }.distinct().take(16).joinToString("|")
        val queryBody = runCatching {
            wikiApi.queryPageImage(titlesParam).query
        }.getOrNull() ?: return cast

        val pages = queryBody.pages.orEmpty()
        val normalizedMap = queryBody.normalized.orEmpty()
            .mapNotNull { n ->
                val from = n.from?.trim()
                val to = n.to?.trim()
                if (!from.isNullOrBlank() && !to.isNullOrBlank()) from.lowercase() to to else null
            }.toMap()
        val redirectMap = queryBody.redirects.orEmpty()
            .mapNotNull { r ->
                val from = r.from?.trim()
                val to = r.to?.trim()
                if (!from.isNullOrBlank() && !to.isNullOrBlank()) from.lowercase() to to else null
            }.toMap()

        val validPageByLowerTitle = pages.mapNotNull { page ->
            val t = page.title?.trim()
            val src = page.thumbnail?.source?.let(::upgradeHttps)
            val isDisambig = page.pageprops?.disambiguation != null
            if (!t.isNullOrBlank() && !src.isNullOrBlank() && !isDisambig && isValidPortraitThumbnailUrl(src)) {
                t.lowercase() to (page to src)
            } else {
                null
            }
        }.toMap()

        return cast.map { member ->
            if (!member.photoUrl.isNullOrBlank()) {
                member
            } else {
                val rawName = member.name.trim()
                val step1 = normalizedMap[rawName.lowercase()] ?: rawName
                val finalWikiTitle = redirectMap[step1.lowercase()] ?: step1

                val matchedPair = validPageByLowerTitle[finalWikiTitle.lowercase()]
                    ?: validPageByLowerTitle.values.firstOrNull { (page, _) ->
                        isVerifiedPersonTitleMatch(
                            targetPersonName = rawName,
                            candidateTitle = page.title,
                            shortDescription = page.pageprops?.shortDescription,
                            isDisambiguation = page.pageprops?.disambiguation != null,
                            requireScreenProfessionInWikiDesc = true
                        )
                    }

                val verifiedUrl = matchedPair?.takeIf { (page, _) ->
                    isVerifiedPersonTitleMatch(
                        targetPersonName = rawName,
                        candidateTitle = page.title,
                        shortDescription = page.pageprops?.shortDescription,
                        isDisambiguation = page.pageprops?.disambiguation != null,
                        requireScreenProfessionInWikiDesc = true
                    )
                }?.second

                if (!verifiedUrl.isNullOrBlank()) {
                    personPhotoCache[normalizePersonKey(rawName)] = verifiedUrl
                    member.copy(photoUrl = verifiedUrl)
                } else {
                    member
                }
            }
        }
    }

    private suspend fun fetchTvMazeCastByImdb(imdbId: String): List<CastMember> {
        return withTimeoutOrNull(4500L) {
            val show = runCatching { tvMazeFastApi.lookupShowByImdb(imdbId) }.getOrNull()
                ?: return@withTimeoutOrNull emptyList()
            val detail = runCatching { tvMazeFastApi.getShowDetails(show.id.toString()) }.getOrNull()
                ?: return@withTimeoutOrNull emptyList()

            buildList {
                detail.embedded?.crew.orEmpty()
                    .filter { it.type.equals("Creator", true) || it.type.equals("Executive Producer", true) }
                    .take(3)
                    .forEach { crew ->
                        val name = crew.person?.name?.trim().orEmpty()
                        if (name.isNotBlank()) {
                            add(
                                CastMember(
                                    name = name,
                                    role = crew.type ?: "Crew",
                                    photoUrl = (crew.person?.image?.medium ?: crew.person?.image?.original)?.let(::upgradeHttps)
                                )
                            )
                        }
                    }
                detail.embedded?.cast.orEmpty().take(14).forEach { entry ->
                    val name = entry.person?.name?.trim().orEmpty()
                    if (name.isNotBlank()) {
                        add(
                            CastMember(
                                name = name,
                                role = entry.character?.name?.trim()?.ifBlank { "Cast" } ?: "Cast",
                                photoUrl = (entry.person?.image?.medium ?: entry.person?.image?.original)?.let(::upgradeHttps)
                            )
                        )
                    }
                }
            }
        }.orEmpty()
    }

    private fun mergeCastWithPhotos(existing: List<CastMember>, incoming: List<CastMember>): List<CastMember> {
        if (existing.isEmpty()) return incoming.take(16)
        val byName = incoming.associateBy { normalizePersonKey(it.name) }
        val updated = existing.map { member ->
            val match = byName[normalizePersonKey(member.name)]
            if (match != null) {
                member.copy(
                    photoUrl = member.photoUrl ?: match.photoUrl,
                    role = if (member.role == "Cast" && match.role != "Cast") match.role else member.role
                )
            } else {
                member
            }
        }.toMutableList()

        val existingNames = updated.map { normalizePersonKey(it.name) }.toSet()
        incoming.forEach { candidate ->
            if (updated.size < 16 && normalizePersonKey(candidate.name) !in existingNames) {
                updated.add(candidate)
            }
        }
        return updated
    }

    /**
     * Automatically resolves verified portrait photos for cast & crew members in parallel.
     * Never assigns another person's photo; if no verified photo exists for that exact person,
     * leaves `photoUrl = null` so the UI displays their clean gold-bordered monogram initials.
     */
    private suspend fun enrichCastPhotos(
        cast: List<CastMember>,
        mediaTitle: String = ""
    ): List<CastMember> = coroutineScope {
        if (cast.isEmpty()) return@coroutineScope emptyList()
        val batchUpdated = runCatching { batchPopulateWikiPortraits(cast, mediaTitle) }.getOrDefault(cast)
        batchUpdated.mapIndexed { index, member ->
            async {
                if (!member.photoUrl.isNullOrBlank()) {
                    member
                } else if (index >= 16) {
                    member
                } else {
                    val photo = resolvePersonPhoto(member.name, member.role, mediaTitle)
                    member.copy(photoUrl = photo)
                }
            }
        }.awaitAll()
    }

    /**
     * Resolves a verified portrait photo for a specific actor/director `name`.
     * Uses strict name matching across TVMaze People Search, Wikipedia disambiguated titles
     * (`Name (actor)`, `Name (director)`), MediaWiki search with film context, and Wikipedia REST Summary.
     * Returns `null` if no verified match exists, ensuring we NEVER show a wrong person's image.
     */
    private suspend fun resolvePersonPhoto(
        name: String,
        role: String,
        mediaTitle: String = ""
    ): String? {
        val cleanName = name.trim()
        val cacheKey = normalizePersonKey(cleanName)
        if (cacheKey.isBlank()) return null
        personPhotoCache[cacheKey]?.takeIf { it.isNotBlank() && isValidPortraitThumbnailUrl(it) }?.let { cached ->
            return cached
        }

        val roleHint = when {
            role.contains("Director", true) -> "director"
            role.contains("Writer", true) || role.contains("Screenplay", true) -> "screenwriter"
            role.contains("Creator", true) || role.contains("Producer", true) -> "producer"
            else -> "actor"
        }

        val resolved = withTimeoutOrNull(5500L) {
            // 1. TVMaze People Search — strictly requires verified person name match (never picks a random first result!)
            val tvMazeThumb = runCatching {
                val results = tvMazeFastApi.searchPeople(cleanName)
                val exact = results.firstOrNull { hit ->
                    val person = hit.person
                    person?.image != null && isVerifiedPersonTitleMatch(cleanName, person.name)
                }
                (exact?.person?.image?.medium ?: exact?.person?.image?.original)
                    ?.let(::upgradeHttps)
                    ?.takeIf(::isValidPortraitThumbnailUrl)
            }.getOrNull()
            if (!tvMazeThumb.isNullOrBlank()) return@withTimeoutOrNull tvMazeThumb

            // 2. MediaWiki batch query with explicit role disambiguation titles:
            //    e.g., "Chris Evans (actor)|Chris Evans (filmmaker)|Chris Evans"
            val candidateTitles = listOf(
                "$cleanName ($roleHint)",
                "$cleanName (actor)",
                "$cleanName (actress)",
                "$cleanName (director)",
                "$cleanName (filmmaker)",
                cleanName
            ).distinct().joinToString("|")

            val disambiguatedThumb = runCatching {
                val pages = wikiApi.queryPageImage(candidateTitles).query?.pages.orEmpty()
                // Prefer explicit role-disambiguated page first, then exact name page
                val bestPage = pages
                    .filter { page ->
                        val src = page.thumbnail?.source
                        !src.isNullOrBlank() &&
                            isValidPortraitThumbnailUrl(src) &&
                            isVerifiedPersonTitleMatch(
                                targetPersonName = cleanName,
                                candidateTitle = page.title,
                                shortDescription = page.pageprops?.shortDescription,
                                isDisambiguation = page.pageprops?.disambiguation != null
                            )
                    }
                    .sortedBy { page ->
                        val t = page.title.orEmpty().lowercase()
                        val desc = page.pageprops?.shortDescription.orEmpty().lowercase()
                        when {
                            t.contains("($roleHint)") || desc.contains(roleHint) -> 0
                            t.contains("(actor)") || t.contains("(actress)") || t.contains("(director)") ||
                                desc.contains("actor") || desc.contains("actress") || desc.contains("director") ||
                                desc.contains("filmmaker") -> 1
                            else -> 2
                        }
                    }
                    .firstOrNull()
                bestPage?.thumbnail?.source?.let(::upgradeHttps)
            }.getOrNull()
            if (!disambiguatedThumb.isNullOrBlank()) return@withTimeoutOrNull disambiguatedThumb

            // 3. MediaWiki full-text search with movie/series title + role hint, strictly verifying the page title matches the person's name
            val searchQueries = buildList {
                if (mediaTitle.isNotBlank()) add("\"$cleanName\" \"$mediaTitle\"")
                add("\"$cleanName\" $roleHint")
            }
            for (q in searchQueries) {
                val searchThumb = runCatching {
                    val pages = wikiApi.searchPageImage(q).query?.pages.orEmpty()
                    pages
                        .sortedBy { it.index ?: Int.MAX_VALUE }
                        .firstOrNull { page ->
                            val src = page.thumbnail?.source
                            !src.isNullOrBlank() &&
                                isValidPortraitThumbnailUrl(src) &&
                                isVerifiedPersonTitleMatch(
                                    targetPersonName = cleanName,
                                    candidateTitle = page.title,
                                    shortDescription = page.pageprops?.shortDescription,
                                    isDisambiguation = page.pageprops?.disambiguation != null
                                )
                        }
                        ?.thumbnail?.source?.let(::upgradeHttps)
                }.getOrNull()
                if (!searchThumb.isNullOrBlank()) return@withTimeoutOrNull searchThumb
            }

            // 4. Wikipedia REST Summary API with strict title & non-disambiguation check
            val encodedTitle = java.net.URLEncoder.encode(cleanName.replace(" ", "_"), "UTF-8")
            runCatching {
                val summary = wikiApi.getPageSummary(encodedTitle)
                val src = summary.thumbnail?.source?.let(::upgradeHttps)
                if (summary.type != "disambiguation" &&
                    !src.isNullOrBlank() &&
                    isValidPortraitThumbnailUrl(src) &&
                    isVerifiedPersonTitleMatch(
                        targetPersonName = cleanName,
                        candidateTitle = summary.title,
                        shortDescription = summary.description
                    )
                ) {
                    src
                } else {
                    null
                }
            }.getOrNull()
        }

        if (!resolved.isNullOrBlank()) {
            personPhotoCache[cacheKey] = resolved
        }
        return resolved
    }

    private suspend fun loadTvMazeDetails(media: MediaItem, watchmodeEnabled: Boolean = false): MediaDetails {
        val rawId = media.tvMazeId?.takeIf { it.isNotBlank() } ?: media.id.removePrefix("tvm_")
        val detail = runCatching { tvMazeApi.getShowDetails(rawId) }.getOrNull()
        val updated = if (detail != null) {
            val imdb = detail.externals?.imdb?.takeIf { it.startsWith("tt") } ?: media.imdbId
            media.copy(
                id = imdb ?: media.id,
                imdbId = imdb,
                tmdbId = media.tmdbId, // Strict isolation: never overwrite tmdbId with tvMazeId
                tvMazeId = rawId,
                title = detail.name ?: media.title,
                overview = stripHtml(detail.summary).ifBlank { media.overview },
                posterUrl = upgradeHttps(detail.image?.original ?: detail.image?.medium ?: media.posterUrl),
                backdropUrl = upgradeHttps(detail.image?.original ?: detail.image?.medium ?: media.backdropUrl),
                rating = detail.rating?.average ?: media.rating,
                releaseYear = detail.premiered?.take(4) ?: media.releaseYear,
                genres = detail.genres.ifEmpty { media.genres },
                runtimeMinutes = detail.averageRuntime ?: media.runtimeMinutes,
                attributionNote = MultiApiIntegrationService.TVMAZE_ATTRIBUTION
            )
        } else {
            media.copy(attributionNote = MultiApiIntegrationService.TVMAZE_ATTRIBUTION)
        }

        val offers = if (!updated.imdbId.isNullOrBlank()) {
            multiApi.fetchWatchmodeOffers(updated.imdbId, enabled = watchmodeEnabled)
        } else emptyList()

        val seasons = detail?.embedded?.episodes.orEmpty()
            .groupBy { it.season }
            .toSortedMap()
            .map { (seasonNum, eps) ->
                SeasonInfo(
                    seasonNumber = seasonNum,
                    name = "Season $seasonNum",
                    episodes = eps.mapIndexed { idx, ep ->
                        val epNum = ep.number ?: (idx + 1)
                        EpisodeItem(
                            id = "${updated.resolvedExternalId}_s${seasonNum}_e${epNum}",
                            seasonNumber = seasonNum,
                            episodeNumber = epNum,
                            title = ep.name ?: "Episode $epNum",
                            overview = stripHtml(ep.summary).ifBlank { "Season $seasonNum, Episode $epNum" },
                            stillUrl = upgradeHttps(ep.image?.original ?: ep.image?.medium ?: updated.backdropUrl),
                            runtimeMinutes = ep.runtime ?: updated.runtimeMinutes ?: 45,
                            airDate = ep.airdate.orEmpty()
                        )
                    }
                )
            }

        val rawCast = detail?.embedded?.cast.orEmpty().take(12).mapNotNull { entry ->
            val actor = entry.person?.name ?: return@mapNotNull null
            CastMember(
                name = actor,
                role = entry.character?.name.orEmpty().ifBlank { "Cast" },
                photoUrl = entry.person.image?.medium?.let(::upgradeHttps)
            )
        }
        val cast = enrichCastPhotos(rawCast)

        val similar = cachedItems.values
            .filter { it.mediaKey != updated.mediaKey && it.mediaType == MediaType.SERIES }
            .take(12)

        return MediaDetails(
            item = updated.copy(ottOffers = offers),
            cast = cast,
            seasons = seasons,
            similar = similar,
            ottOffers = offers,
            attributionNote = MultiApiIntegrationService.TVMAZE_ATTRIBUTION
        )
    }

    fun getCachedItem(mediaKey: String): MediaItem? = cachedItems[mediaKey]?.let(::hydrateWithNxshaSync)

    fun getAllCachedItems(): List<MediaItem> =
        cachedItems.values.map(::hydrateWithNxshaSync).distinctBy { it.mediaKey }

    /**
     * Synchronizes any [MediaItem]'s poster audio badge with [NxshaLiveTrackStore] live-observed
     * Nxsha tracks and enforces strict `Hindi > Eng > Default Audio` labels.
     */
    fun hydrateWithNxshaSync(item: MediaItem): MediaItem {
        val liveSnap = nxshaLiveTrackStore?.get(item.mediaKey)
        if (liveSnap != null && liveSnap.hasLiveData) {
            val tracks = liveSnap.audioTracks.filterNot { (_, label) ->
                com.example.data.playback.NxshaAudioPolicy.isSubtitleOrCaptionLabel(label)
            }
            val activeLabelClean = liveSnap.activeAudioLabel.takeUnless {
                com.example.data.playback.NxshaAudioPolicy.isSubtitleOrCaptionLabel(it)
            }.orEmpty()
            val hasHindi = tracks.any { (code, label) ->
                code.equals("hi", ignoreCase = true) ||
                    code.equals("hin", ignoreCase = true) ||
                    label.contains("hindi", ignoreCase = true)
            } || liveSnap.activeAudioCode.equals("hi", ignoreCase = true) ||
                activeLabelClean.contains("hindi", ignoreCase = true)
            val hasEng = tracks.any { (code, label) ->
                code.equals("en", ignoreCase = true) ||
                    code.equals("eng", ignoreCase = true) ||
                    label.contains("eng", ignoreCase = true)
            } || liveSnap.activeAudioCode.equals("en", ignoreCase = true) ||
                activeLabelClean.contains("eng", ignoreCase = true)

            val confirmedHindi = item.isHindiDubbed || hasHindi
            val syncedBadge = AudioLanguageResolver.resolveStrictAudioBadge(
                hasHindi = confirmedHindi,
                hasEnglish = hasEng
            )
            val updatedSpoken = buildList {
                addAll(item.spokenLanguages)
                if (hasHindi && none { it.equals("Hindi", ignoreCase = true) }) add("Hindi")
                if (hasEng && none { it.equals("English", ignoreCase = true) }) add("English")
            }
            return item.copy(
                isHindiDubbed = confirmedHindi,
                audioBadge = syncedBadge,
                spokenLanguages = updatedSpoken
            )
        }
        val normalizedBadge = AudioLanguageResolver.normalizeStrictAudioBadge(
            rawBadge = item.audioBadge,
            originalLanguage = item.originalLanguage,
            isHindiDubbed = item.isHindiDubbed
        )
        return if (normalizedBadge == item.audioBadge) item else item.copy(audioBadge = normalizedBadge)
    }

    fun rehydrateList(items: List<MediaItem>): List<MediaItem> =
        items.filter { it.hasNxshaPlayableId || it.isFromVegaProvider }
            .map { item -> if (item.isFromVegaProvider) item else hydrateWithNxshaSync(item) }

    fun rehydrateHomeFeed(feed: HomeFeedData): HomeFeedData = feed.copy(
        featured = rehydrateList(feed.featured),
        hindiIndianHits = rehydrateList(feed.hindiIndianHits),
        animeSpotlight = rehydrateList(feed.animeSpotlight),
        classicHits = rehydrateList(feed.classicHits),
        trendingNow = rehydrateList(feed.trendingNow),
        horrorUnexplained = rehydrateList(feed.horrorUnexplained),
        highAdrenaline = rehydrateList(feed.highAdrenaline),
        popularMovies = rehydrateList(feed.popularMovies),
        seriesSpotlight = rehydrateList(feed.seriesSpotlight),
        recentlyReleased = rehydrateList(feed.recentlyReleased),
        newReleaseMovies = rehydrateList(feed.newReleaseMovies),
        newReleaseSeries = rehydrateList(feed.newReleaseSeries)
    )

    private fun normalizeTitleKey(raw: String): String =
        raw.trim().lowercase().replace(Regex("[^a-z0-9]+"), "")

    private fun cacheAll(items: List<MediaItem>) {
        items.filter { it.hasNxshaPlayableId }.forEach { item ->
            val hydrated = hydrateWithNxshaSync(item)
            cachedItems[hydrated.mediaKey] = hydrated
        }
    }

    private fun mergeCatalogStreams(
        primary: List<MediaItem>,
        secondary: List<MediaItem>
    ): List<MediaItem> {
        val ordered = LinkedHashMap<String, MediaItem>()
        primary.filter { it.hasNxshaPlayableId }.forEach { item ->
            val hydrated = hydrateWithNxshaSync(item)
            val key = "${hydrated.mediaType.wireValue}|${normalizeTitleKey(hydrated.title).ifBlank { hydrated.mediaKey }}"
            ordered.putIfAbsent(key, hydrated)
        }
        secondary.filter { it.hasNxshaPlayableId }.forEach { incoming ->
            val hydrated = hydrateWithNxshaSync(incoming)
            val key = "${hydrated.mediaType.wireValue}|${normalizeTitleKey(hydrated.title).ifBlank { hydrated.mediaKey }}"
            if (!ordered.containsKey(key) && (hydrated.posterUrl.isNotBlank() || hydrated.backdropUrl.isNotBlank())) {
                ordered[key] = hydrated
            }
        }
        return ordered.values.toList()
    }

    private fun CinemetaMetaDto.toMediaItem(
        forcedType: MediaType,
        isHindiCatalogContext: Boolean = false,
        isAnimeCatalogContext: Boolean = false
    ): MediaItem? {
        val cleanId = (imdbId ?: id).trim()
        val displayTitle = name?.trim().orEmpty()
        if (cleanId.isBlank() || displayTitle.isBlank()) return null

        val posterUrl = poster?.takeIf { it.isNotBlank() }?.let(::upgradeHttps)
            ?: "https://images.metahub.space/poster/medium/$cleanId/img"
        val backdropUrl = background?.takeIf { it.isNotBlank() }?.let(::upgradeHttps)
            ?: "https://images.metahub.space/background/medium/$cleanId/img"

        val parsedRating = imdbRating?.toDoubleOrNull()?.coerceIn(0.0, 10.0) ?: 0.0
        val parsedYear = (releaseInfo ?: year).orEmpty().take(4)
        val parsedRuntime = runtime?.let { Regex("(\\d+)").find(it)?.groupValues?.getOrNull(1)?.toIntOrNull() }
        val resolvedGenres = (genres ?: genre).orEmpty().filter { it.isNotBlank() }
        val cleanOverview = description?.trim().orEmpty()
        val resolved = AudioLanguageResolver.resolve(
            rawLanguage = language,
            rawCountry = country,
            genres = resolvedGenres,
            hasImdbId = cleanId.startsWith("tt"),
            rating = parsedRating,
            title = displayTitle,
            description = cleanOverview,
            isHindiCatalogContext = isHindiCatalogContext,
            isAnimeCatalogContext = isAnimeCatalogContext
        )

        return MediaItem(
            id = cleanId,
            imdbId = cleanId.takeIf { it.startsWith("tt") },
            mediaType = forcedType,
            title = displayTitle,
            overview = cleanOverview.ifBlank { "Watch $displayTitle on LUMTV." },
            posterUrl = posterUrl,
            backdropUrl = backdropUrl,
            rating = parsedRating,
            releaseYear = parsedYear,
            genres = resolvedGenres,
            runtimeMinutes = parsedRuntime,
            isHindiDubbed = resolved.isHindiDubbed,
            audioBadge = resolved.audioBadge,
            originalLanguage = resolved.originalLanguage,
            spokenLanguages = resolved.spokenLanguages
        )
    }

    private fun TvMazeShowDto.toMediaItem(): MediaItem? {
        val title = name?.trim().orEmpty()
        val imageUrl = upgradeHttps(image?.original ?: image?.medium ?: return null)
        if (title.isBlank()) return null
        val imdb = externals?.imdb?.takeIf { it.startsWith("tt") }
        val avgRating = rating?.average?.takeIf { !it.isNaN() && it > 0.0 } ?: 0.0
        val resolvedCountry = network?.country?.name ?: webChannel?.country?.name
        val cleanSummary = stripHtml(summary)
        val resolved = AudioLanguageResolver.resolve(
            rawLanguage = language,
            rawCountry = resolvedCountry,
            genres = genres,
            hasImdbId = imdb != null,
            rating = avgRating,
            title = title,
            description = cleanSummary
        )
        return MediaItem(
            id = imdb ?: "tvm_$id",
            imdbId = imdb,
            tmdbId = null,
            tvMazeId = id.toString(),
            mediaType = MediaType.SERIES,
            title = title,
            overview = cleanSummary.ifBlank { "Watch $title on LUMTV." },
            posterUrl = imageUrl,
            backdropUrl = imageUrl,
            rating = avgRating,
            releaseYear = premiered?.take(4).orEmpty(),
            genres = genres.ifEmpty { listOf("Drama") },
            runtimeMinutes = averageRuntime ?: 45,
            networkOrStudio = network?.name ?: webChannel?.name,
            isHindiDubbed = resolved.isHindiDubbed,
            audioBadge = resolved.audioBadge,
            originalLanguage = resolved.originalLanguage,
            spokenLanguages = resolved.spokenLanguages,
            attributionNote = MultiApiIntegrationService.TVMAZE_ATTRIBUTION
        )
    }

    private fun stripHtml(html: String?): String =
        html.orEmpty()
            .replace(Regex("<[^>]*>"), " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun upgradeHttps(url: String): String =
        if (url.startsWith("http://")) url.replaceFirst("http://", "https://") else url
}
