package com.example.data.catalog

import android.content.Context
import com.example.data.contentapi.ContentApiMapper
import com.example.data.contentapi.ContentApiRepository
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
 * Free, zero-API-key-capable movie & TV catalog repository powered by TMDB (when key set) + Cinemeta
 * (with real IMDb IDs like tt0137523 / tt0944947 that map directly to Nxsha & OllyEmbed),
 * TVmaze strictly as secondary TV metadata fallback (CC BY-SA attribution), AniList GraphQL for anime
 * metadata, OpenSubtitles for Hindi-first subtitles, and Wikipedia REST for verified cast portraits.
 */
class CatalogRepository(
    private val contentApiRepository: ContentApiRepository = ContentApiRepository()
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
        val contentApiTrendingDeferred = async {
            withTimeoutOrNull(5000L) {
                (contentApiRepository.getTrending(page = 1, perPage = 28) +
                    contentApiRepository.getTrending(page = 2, perPage = 24) +
                    contentApiRepository.getHotSearchSubjects())
                    .distinctBy { it.mediaKey }
            }.orEmpty()
        }
        val contentApiHindiDeferred = async {
            withTimeoutOrNull(4500L) {
                contentApiRepository.searchSubjects("Hindi", perPage = 18)
            }.orEmpty()
        }
        val contentApiAnimeDeferred = async {
            withTimeoutOrNull(4500L) {
                contentApiRepository.searchSubjects("Anime", perPage = 16)
            }.orEmpty()
        }
        val contentApiHorrorDeferred = async {
            withTimeoutOrNull(4500L) {
                contentApiRepository.searchSubjects("Horror", perPage = 16)
            }.orEmpty()
        }
        val contentApiActionDeferred = async {
            withTimeoutOrNull(4500L) {
                contentApiRepository.searchSubjects("Action", perPage = 16)
            }.orEmpty()
        }
        val popularMoviesDeferred = async {
            withTimeoutOrNull(6500L) {
                runCatching { cinemetaApi.getTopMovies().metas.mapNotNull { it.toMediaItem(MediaType.MOVIE) } }
                    .getOrDefault(emptyList())
            }.orEmpty()
        }
        val hindiIndianDeferred = async {
            withTimeoutOrNull(5500L) {
                fetchHindiIndianCatalog(limit = 16)
            }.orEmpty()
        }
        val animeDeferred = async {
            withTimeoutOrNull(5500L) {
                fetchAnimeCatalog(limit = 16)
            }.orEmpty()
        }
        val classicsDeferred = async {
            withTimeoutOrNull(5500L) {
                fetchClassicsCatalog(limit = 16)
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
                runCatching { cinemetaApi.getRecentMovies().metas.mapNotNull { it.toMediaItem(MediaType.MOVIE) } }
                    .getOrDefault(emptyList())
            }.orEmpty()
        }
        val recentSeriesDeferred = async {
            withTimeoutOrNull(6500L) {
                runCatching { cinemetaApi.getRecentSeries().metas.mapNotNull { it.toMediaItem(MediaType.SERIES) } }
                    .getOrDefault(emptyList())
            }.orEmpty()
        }

        val contentApiTrending = contentApiTrendingDeferred.await().also(::cacheAll)
        val contentMovies = contentApiTrending.filter { it.mediaType == MediaType.MOVIE }
        val contentSeries = contentApiTrending.filter { it.mediaType == MediaType.SERIES }

        val popularMovies = mergeCatalogStreams(
            primary = contentMovies,
            secondary = popularMoviesDeferred.await()
        ).also(::cacheAll)
        val hindiIndianHits = mergeCatalogStreams(
            primary = contentApiHindiDeferred.await(),
            secondary = hindiIndianDeferred.await()
        ).also(::cacheAll)
        val animeSpotlight = mergeCatalogStreams(
            primary = contentApiAnimeDeferred.await(),
            secondary = animeDeferred.await()
        ).also(::cacheAll)
        val classicHits = classicsDeferred.await()
            .map { contentApiRepository.enrichMediaItem(it) }
            .also(::cacheAll)
        val horrorMovies = mergeCatalogStreams(
            primary = contentApiHorrorDeferred.await(),
            secondary = horrorDeferred.await()
        ).also(::cacheAll)
        val actionMovies = mergeCatalogStreams(
            primary = contentApiActionDeferred.await(),
            secondary = actionDeferred.await()
        ).also(::cacheAll)
        var topSeries = mergeCatalogStreams(
            primary = contentSeries,
            secondary = seriesDeferred.await()
        ).also(::cacheAll)
        val recentMovies = mergeCatalogStreams(
            primary = contentMovies,
            secondary = recentDeferred.await()
        ).also(::cacheAll)
        val recentSeries = mergeCatalogStreams(
            primary = contentSeries,
            secondary = recentSeriesDeferred.await()
        ).also(::cacheAll)

        if (topSeries.isEmpty()) {
            topSeries = mergeCatalogStreams(
                primary = runCatching {
                    tvMazeApi.getShows(0).mapNotNull { it.toMediaItem() }.sortedByDescending { it.rating }
                }.getOrDefault(emptyList()),
                secondary = contentSeries
            ).also(::cacheAll)
        }

        if (popularMovies.isEmpty() &&
            topSeries.isEmpty() &&
            actionMovies.isEmpty() &&
            hindiIndianHits.isEmpty() &&
            animeSpotlight.isEmpty() &&
            contentApiTrending.none { it.posterUrl.isNotBlank() }
        ) {
            throw IllegalStateException("Unable to reach catalog. Check your internet connection.")
        }

        val freshMoviesSorted = (recentMovies + popularMovies)
            .distinctBy { it.mediaKey }
            .sortedWith(
                compareByDescending<MediaItem> { parsePrimaryYear(it.releaseYear) }
                    .thenByDescending { it.rating }
            )
            .take(18)

        val freshSeriesSorted = (recentSeries + topSeries)
            .distinctBy { it.mediaKey }
            .sortedWith(
                compareByDescending<MediaItem> { parsePrimaryYear(it.releaseYear) }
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
            secondary = contentApiTrending.filter { it.posterUrl.isNotBlank() }
        ).distinctBy { it.mediaKey }

        // Dynamic Hero Spotlight: automatically leads with freshest New Releases + Top Web Series + Indian Hits
        val featuredPool = (
            freshMoviesSorted.filter { it.backdropUrl.isNotBlank() && it.overview.isNotBlank() }.take(2) +
                freshSeriesSorted.filter { it.backdropUrl.isNotBlank() && it.overview.isNotBlank() }.take(2) +
                hindiIndianHits.filter { it.backdropUrl.isNotBlank() && it.overview.isNotBlank() }.take(1) +
                popularMovies.filter { it.backdropUrl.isNotBlank() && it.overview.isNotBlank() }.take(1) +
                animeSpotlight.filter { it.backdropUrl.isNotBlank() }.take(1) +
                contentApiTrending.filter { it.backdropUrl.isNotBlank() }.take(2)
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
        val live = withTimeoutOrNull(3000L) { contentApiRepository.getEveryoneSearchTerms() }.orEmpty()
        return (live + popularSearchHints).distinct().take(12)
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

            fun scoreCandidate(item: MediaItem): Double {
                val year = parsePrimaryYear(item.releaseYear)
                val recencyBoost = when {
                    year >= 2025 -> 4.5
                    year >= 2023 -> 3.0
                    year >= 2020 -> 1.8
                    else -> 0.5
                }
                val genreAffinity = item.genres.sumOf { g -> genreWeights[g.trim().lowercase()] ?: 0.0 }
                val langAffinity = (languageWeights[item.originalLanguage.trim().lowercase()] ?: 0.0) +
                    if (item.isHindiDubbed) (languageWeights["hindi"] ?: 0.0) * 0.5 else 0.0
                val ratingScore = item.rating.coerceIn(0.0, 10.0) * 0.55
                return recencyBoost + genreAffinity + langAffinity + ratingScore
            }

            // "Because You Watched / Saved <Title>" anchor
            val anchorMedia: MediaItem? = watchHistory.firstOrNull()?.let { hist ->
                allPool.firstOrNull { it.mediaKey == hist.id || it.id == hist.mediaId } ?: hist.toMediaItem()
            } ?: watchlist.firstOrNull()?.toMediaItem()
                ?: recentSearched.firstOrNull()

            val becauseItems = if (anchorMedia != null) {
                val anchorGenres = anchorMedia.genres.map { it.lowercase() }.toSet()
                allPool
                    .filter { it.mediaKey != anchorMedia.mediaKey && it.mediaKey !in completedKeys }
                    .sortedByDescending { cand ->
                        val overlap = cand.genres.count { it.lowercase() in anchorGenres } * 4.0
                        val sameType = if (cand.mediaType == anchorMedia.mediaType) 2.5 else 0.5
                        val sameLang = if (cand.originalLanguage.equals(anchorMedia.originalLanguage, true)) 2.0 else 0.0
                        overlap + sameType + sameLang + scoreCandidate(cand)
                    }
                    .take(14)
            } else {
                emptyList()
            }

            val suggestedMovies = allPool
                .filter { it.mediaType == MediaType.MOVIE && it.mediaKey !in completedKeys }
                .sortedByDescending { scoreCandidate(it) }
                .take(16)

            val suggestedSeries = allPool
                .filter { it.mediaType == MediaType.SERIES && it.mediaKey !in completedKeys }
                .sortedByDescending { scoreCandidate(it) }
                .take(16)

            val freshReleases = (feed.newReleaseMovies.take(10) + feed.newReleaseSeries.take(10) + feed.recentlyReleased)
                .distinctBy { it.mediaKey }
                .sortedWith(
                    compareByDescending<MediaItem> { parsePrimaryYear(it.releaseYear) }
                        .thenByDescending { it.rating }
                )
                .take(18)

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

        val aniListDeferred = async {
            withTimeoutOrNull(3800L) {
                multiApi.fetchAniListPopularAnime(perPage = 16).filter { item ->
                    when {
                        moviesOnly -> item.mediaType == MediaType.MOVIE
                        seriesOnly -> item.mediaType == MediaType.SERIES
                        else -> true
                    }
                }
            }.orEmpty()
        }

        val cinemetaItems = (seriesDeferreds.awaitAll().flatten() + movieDeferreds.awaitAll().flatten())
            .filter { it.posterUrl.isNotBlank() && it.resolvedExternalId.startsWith("tt") }
        val aniListItems = aniListDeferred.await()

        (cinemetaItems + aniListItems)
            .filter { it.posterUrl.isNotBlank() }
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

        val contentApiFilmsDeferred = async {
            withTimeoutOrNull(4500L) {
                val base = if (isAll) {
                    (contentApiRepository.getTrending(page = 1, perPage = 28) +
                        contentApiRepository.getTrending(page = 2, perPage = 24))
                } else {
                    val searchTerm = when {
                        isHindiFilter -> "Hindi"
                        isAnimeFilter -> "Anime"
                        isClassicsFilter -> "Classic"
                        else -> rawGenre
                    }
                    contentApiRepository.searchSubjects(searchTerm, subjectType = 1, perPage = 28)
                }
                base.filter { it.mediaType == MediaType.MOVIE }
            }.orEmpty()
        }

        val primary = runCatching {
            when {
                isHindiFilter -> fetchHindiIndianCatalog(moviesOnly = true, limit = 36)
                isAnimeFilter -> fetchAnimeCatalog(moviesOnly = true, limit = 36)
                isClassicsFilter -> fetchClassicsCatalog(moviesOnly = true, limit = 36)
                isAll -> cinemetaApi.getTopMovies().metas.mapNotNull { it.toMediaItem(MediaType.MOVIE) }
                else -> cinemetaApi.getMoviesByGenre(rawGenre).metas.mapNotNull { it.toMediaItem(MediaType.MOVIE) }
            }
        }.getOrDefault(emptyList())

        val contentApiFilms = contentApiFilmsDeferred.await()
        val mergedPrimary = mergeCatalogStreams(primary = contentApiFilms, secondary = primary)

        val resolved = if (mergedPrimary.isNotEmpty() || isAll) {
            mergedPrimary
        } else {
            val topPool = runCatching {
                cinemetaApi.getTopMovies().metas.mapNotNull { it.toMediaItem(MediaType.MOVIE) }
            }.getOrDefault(emptyList()) + cachedItems.values.filter { it.mediaType == MediaType.MOVIE }
            when {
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

        val contentApiSeriesDeferred = async {
            withTimeoutOrNull(4500L) {
                val base = if (isAll) {
                    (contentApiRepository.getTrending(page = 1, perPage = 28) +
                        contentApiRepository.getTrending(page = 2, perPage = 24))
                } else {
                    val searchTerm = when {
                        isHindiFilter -> "Hindi"
                        isAnimeFilter -> "Anime"
                        isClassicsFilter -> "Classic"
                        else -> rawGenre
                    }
                    contentApiRepository.searchSubjects(searchTerm, subjectType = 2, perPage = 28)
                }
                base.filter { it.mediaType == MediaType.SERIES }
            }.orEmpty()
        }

        val list = runCatching {
            when {
                isHindiFilter -> fetchHindiIndianCatalog(seriesOnly = true, limit = 36)
                isAnimeFilter -> fetchAnimeCatalog(seriesOnly = true, limit = 36)
                isClassicsFilter -> fetchClassicsCatalog(seriesOnly = true, limit = 36)
                isAll -> cinemetaApi.getTopSeries().metas.mapNotNull { it.toMediaItem(MediaType.SERIES) }
                else -> cinemetaApi.getSeriesByGenre(rawGenre).metas.mapNotNull { it.toMediaItem(MediaType.SERIES) }
            }
        }.getOrDefault(emptyList())

        val contentApiSeries = contentApiSeriesDeferred.await()
        val mergedList = mergeCatalogStreams(primary = contentApiSeries, secondary = list)

        val finalList = mergedList.ifEmpty {
            val shows = runCatching {
                tvMazeApi.getShows(0).mapNotNull { it.toMediaItem() }
            }.getOrDefault(emptyList()) + cachedItems.values.filter { it.mediaType == MediaType.SERIES }
            when {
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
        }
        if (finalList.isEmpty()) {
            throw IllegalStateException("Unable to load series right now. Please retry.")
        }
        finalList.distinctBy { it.mediaKey }.take(48).also(::cacheAll)
    }

    /**
     * Instant zero-latency smart local search hints from already loaded catalog items.
     * Scores exact prefix, word-boundary prefix, title substring, and genre matches,
     * preferring entries with real poster artwork.
     */
    fun getLocalHints(query: String, limit: Int = 6): List<MediaItem> {
        val clean = query.trim()
        if (clean.isEmpty()) return emptyList()
        val tokens = clean.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }

        return cachedItems.values
            .mapNotNull { item ->
                val titleLower = item.title.lowercase()
                val genreHit = item.genres.any { it.contains(clean, ignoreCase = true) }
                val allTokensMatch = tokens.all { token ->
                    titleLower.contains(token) ||
                        item.genres.any { it.contains(token, ignoreCase = true) } ||
                        item.releaseYear.contains(token)
                }
                if (!titleLower.contains(clean, ignoreCase = true) && !genreHit && !allTokensMatch) {
                    return@mapNotNull null
                }

                var score = 0
                if (titleLower == clean.lowercase()) score += 120
                if (titleLower.startsWith(clean.lowercase())) score += 80
                if (titleLower.split(Regex("\\s+")).any { it.startsWith(clean.lowercase()) }) score += 45
                if (titleLower.contains(clean.lowercase())) score += 25
                if (allTokensMatch) score += 15
                if (item.posterUrl.isNotBlank()) score += 12
                if (item.isHindiDubbed) score += 4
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
     * Fast live Smart Search hint lookup with posters using short-timeout API clients.
     */
    suspend fun fetchSmartHints(query: String, limit: Int = 6): List<MediaItem> = coroutineScope {
        val trimmed = query.trim()
        if (trimmed.length < 2) return@coroutineScope getLocalHints(trimmed, limit)

        val local = getLocalHints(trimmed, limit)
        val remoteContentApi = async {
            contentApiRepository.searchSuggest(trimmed, perPage = limit)
        }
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

        val contentHints = remoteContentApi.await()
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
        val combined = mergeCatalogStreams(contentHints, baseCombined)
            .distinctBy { it.mediaKey }
            .sortedWith(
                compareByDescending<MediaItem> { it.hasContentApiPlayable }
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
            return@coroutineScope cached.value
        }

        // Direct TMDB ID lookup (e.g., "550" or "tmdb:550")
        MultiApiIntegrationService.parseExplicitTmdbId(trimmed)?.let { explicitTmdb ->
            val tmdbDirect = withTimeoutOrNull(3500L) { multiApi.fetchTmdbById(explicitTmdb) }?.item
            if (tmdbDirect != null) {
                val single = listOf(contentApiRepository.enrichMediaItem(tmdbDirect))
                cacheAll(single)
                searchCache[cacheKey] = TimedEntry(single, now)
                return@coroutineScope single
            }
        }

        val variants = normalizeSearchVariants(trimmed)
        var merged: List<MediaItem> = emptyList()

        for (variant in variants) {
            val contentSearchDeferred = async {
                contentApiRepository.searchSubjects(variant)
            }
            val contentSuggestDeferred = async {
                contentApiRepository.searchSuggest(variant, perPage = 10)
            }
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
            val aniListDeferred = async {
                withTimeoutOrNull(3000L) { multiApi.searchAniListAnime(variant, perPage = 6) }.orEmpty()
            }
            val tmdbResults = tmdbDeferred.await()
            val movies = moviesDeferred.await()
            var series = seriesDeferred.await()
            val aniListResults = aniListDeferred.await()
            val contentApiResults = (contentSearchDeferred.await() + contentSuggestDeferred.await())
                .distinctBy { it.mediaKey }

            // TVmaze only used as secondary TV fallback when primary TV results are absent
            if (series.isEmpty() &&
                tmdbResults.none { it.mediaType == MediaType.SERIES } &&
                contentApiResults.none { it.mediaType == MediaType.SERIES }
            ) {
                series = withTimeoutOrNull(3000L) {
                    multiApi.searchTvMazeShows(variant)
                }.orEmpty()
            }

            val primaryList = buildList {
                addAll(tmdbResults)
                val max = maxOf(movies.size, series.size)
                for (i in 0 until max) {
                    if (i < movies.size) add(movies[i])
                    if (i < series.size) add(series[i])
                }
                addAll(aniListResults)
            }
            val combined = mergeCatalogStreams(contentApiResults, primaryList)
                .distinctBy { "${it.mediaType}_${ContentApiRepository.normalizeTitleKey(it.title).ifBlank { it.mediaKey }}" }
                .sortedWith(
                    compareByDescending<MediaItem> { it.hasContentApiPlayable }
                        .thenByDescending { it.title.equals(variant, ignoreCase = true) }
                        .thenByDescending { it.title.startsWith(variant, ignoreCase = true) }
                        .thenByDescending { it.rating }
                )

            if (combined.isNotEmpty()) {
                merged = combined
                break
            }
        }

        if (merged.isEmpty()) {
            merged = getLocalHints(trimmed, limit = 16)
        }

        cacheAll(merged)
        if (merged.isNotEmpty()) {
            searchCache[cacheKey] = TimedEntry(merged, System.currentTimeMillis())
        }
        merged
    }

    /**
     * Loads full movie/series details IMMEDIATELY (synopsis, cast & crew names + any TMDB profile_path photos,
     * episodes, and similar titles) without blocking on slower Wikipedia portrait lookups.
     */
    suspend fun loadDetails(
        media: MediaItem,
        watchmodeEnabled: Boolean = false
    ): MediaDetails = coroutineScope {
        val now = System.currentTimeMillis()
        var enrichedInput = contentApiRepository.enrichMediaItem(media)
        if (enrichedInput.contentApiSubjectId.isNullOrBlank()) {
            val matchedIdentity = withTimeoutOrNull(4500L) {
                contentApiRepository.findBestSubjectByTitle(enrichedInput)
            }
            if (matchedIdentity != null) {
                enrichedInput = contentApiRepository.enrichMediaItem(enrichedInput)
            }
        }

        detailsCache[media.mediaKey]?.takeIf { now - it.savedAtMs <= DETAILS_CACHE_TTL_MS }?.let { cached ->
            val updatedItem = contentApiRepository.enrichMediaItem(cached.value.item)
            if (!updatedItem.contentApiSubjectId.isNullOrBlank() || enrichedInput.contentApiSubjectId.isNullOrBlank()) {
                return@coroutineScope cached.value.copy(item = updatedItem)
            }
        }

        val contentDetailDeferred = if (
            !enrichedInput.contentApiDetailPath.isNullOrBlank() ||
            !enrichedInput.contentApiSubjectId.isNullOrBlank()
        ) {
            async {
                withTimeoutOrNull(4500L) {
                    contentApiRepository.getSubjectDetail(
                        detailPath = enrichedInput.contentApiDetailPath,
                        subjectId = enrichedInput.contentApiSubjectId
                    )
                }
            }
        } else null

        val contentRecsDeferred = enrichedInput.contentApiSubjectId?.takeIf { it.isNotBlank() }?.let { sid ->
            async { contentApiRepository.getDetailRecommendations(sid) }
        }

        suspend fun finalizeWithContentApiDetail(baseDetails: MediaDetails): MediaDetails {
            val detailDto = contentDetailDeferred?.await()
            val mappedSubject = detailDto?.subject?.let { ContentApiMapper.subjectToMediaItem(it) }
            val mergedItem = when {
                mappedSubject != null -> ContentApiMapper.mergeWithContentApi(baseDetails.item, mappedSubject)
                !enrichedInput.contentApiSubjectId.isNullOrBlank() ->
                    ContentApiMapper.mergeWithContentApi(baseDetails.item, enrichedInput)
                else -> contentApiRepository.enrichMediaItem(baseDetails.item)
            }
            val detailCast = detailDto?.let {
                ContentApiMapper.mapDetailCast(
                    stars = it.stars,
                    staffList = it.subject?.staffList
                )
            }.orEmpty()
            val mergedCast = when {
                baseDetails.cast.isEmpty() -> detailCast
                detailCast.isEmpty() -> baseDetails.cast
                else -> mergeCastWithPhotos(baseDetails.cast, detailCast)
            }
            val detailSeasons = detailDto?.let {
                ContentApiMapper.mapDetailSeasons(
                    subjectId = mergedItem.contentApiSubjectId.orEmpty(),
                    media = mergedItem,
                    resource = it.resource
                )
            }.orEmpty()
            val mergedSeasons = when {
                baseDetails.seasons.isEmpty() -> detailSeasons
                detailSeasons.isEmpty() -> baseDetails.seasons
                else -> {
                    val bySeason = baseDetails.seasons.associateBy { it.seasonNumber }.toMutableMap()
                    detailSeasons.forEach { ds ->
                        val existing = bySeason[ds.seasonNumber]
                        if (existing == null || existing.episodes.size < ds.episodes.size) {
                            bySeason[ds.seasonNumber] = ds
                        }
                    }
                    bySeason.values.sortedBy { it.seasonNumber }
                }
            }
            return baseDetails.copy(
                item = mergedItem,
                cast = mergedCast,
                seasons = mergedSeasons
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
                var workingItem = tmdbDetails.item.copy(
                    youtubeId = enrichedInput.youtubeId ?: tmdbDetails.item.youtubeId,
                    vimeoId = enrichedInput.vimeoId ?: tmdbDetails.item.vimeoId,
                    archiveId = enrichedInput.archiveId ?: tmdbDetails.item.archiveId
                ).let { item ->
                    if (!enrichedInput.contentApiSubjectId.isNullOrBlank()) {
                        ContentApiMapper.mergeWithContentApi(item, enrichedInput)
                    } else {
                        contentApiRepository.enrichMediaItem(item)
                    }
                }
                var seasons = tmdbDetails.seasons
                var attr = MultiApiIntegrationService.TMDB_ATTRIBUTION
                // Secondary TV fallback via TVmaze if TMDB TV seasons/episodes are incomplete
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
                val contentRecs = contentRecsDeferred?.await().orEmpty()
                val combinedSimilar = (contentRecs + tmdbDetails.similar)
                    .filter { it.mediaKey != workingItem.mediaKey }
                    .distinctBy { it.mediaKey }
                    .take(14)
                val enriched = finalizeWithContentApiDetail(
                    tmdbDetails.copy(
                        item = workingItem.copy(ottOffers = offers, attributionNote = attr),
                        seasons = seasons,
                        similar = combinedSimilar,
                        ottOffers = offers,
                        attributionNote = attr
                    )
                )
                cacheAll(listOf(enriched.item) + contentRecs)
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
                val updated = baseUpdated.copy(
                    tmdbId = enrichedInput.tmdbId ?: baseUpdated.tmdbId,
                    tvMazeId = enrichedInput.tvMazeId ?: baseUpdated.tvMazeId,
                    aniListId = enrichedInput.aniListId ?: baseUpdated.aniListId
                ).let { item ->
                    if (!enrichedInput.contentApiSubjectId.isNullOrBlank()) {
                        ContentApiMapper.mergeWithContentApi(item, enrichedInput)
                    } else {
                        contentApiRepository.enrichMediaItem(item)
                    }
                }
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
                val cachedSimilar = cachedItems.values
                    .filter { it.mediaKey != updated.mediaKey && it.mediaType == updated.mediaType }
                    .sortedByDescending { candidate ->
                        if (primaryGenre != null && candidate.genres.any { it.equals(primaryGenre, true) }) 1 else 0
                    }
                val contentRecs = contentRecsDeferred?.await().orEmpty()
                cacheAll(contentRecs)
                val similar = (contentRecs + cachedSimilar)
                    .filter { it.mediaKey != updated.mediaKey }
                    .distinctBy { it.mediaKey }
                    .take(14)

                val finalItem = updated.copy(ottOffers = offers, attributionNote = attrNote)
                val details = finalizeWithContentApiDetail(
                    MediaDetails(
                        item = finalItem,
                        cast = extractedCast,
                        seasons = seasons,
                        similar = similar,
                        ottOffers = offers,
                        attributionNote = attrNote
                    )
                )
                cacheAll(listOf(details.item))
                detailsCache[media.mediaKey] = TimedEntry(details, System.currentTimeMillis())
                return@coroutineScope details
            }
        }

        // 3. AniList GraphQL anime details + accurate IMDb/TMDB cross-match (never passes aniListId as TMDB ID)
        val aniId = enrichedInput.aniListId ?: enrichedInput.id.takeIf { it.startsWith("anilist_") }?.removePrefix("anilist_")
        if (!aniId.isNullOrBlank()) {
            val (fetchedItem, extMeta) = withTimeoutOrNull(4000L) {
                multiApi.fetchAniListDetails(aniId)
            } ?: (null to null)
            var workingItem = (fetchedItem ?: enrichedInput).copy(
                aniListId = aniId,
                animeMetadata = extMeta
            ).let { item ->
                if (!enrichedInput.contentApiSubjectId.isNullOrBlank()) {
                    ContentApiMapper.mergeWithContentApi(item, enrichedInput)
                } else {
                    contentApiRepository.enrichMediaItem(item)
                }
            }
            // Resolve real IMDb/TMDB match by exact title so Nxsha/OllyEmbed plays the exact anime, never an ID collision
            val matchedPlayable = findPlayableMatchByTitle(workingItem.title, workingItem.mediaType)
            if (matchedPlayable != null) {
                workingItem = workingItem.copy(
                    imdbId = matchedPlayable.imdbId ?: workingItem.imdbId,
                    tmdbId = matchedPlayable.tmdbId ?: workingItem.tmdbId
                )
            }
            val aniCast = extMeta?.characters.orEmpty().map { c ->
                CastMember(name = c.name, role = c.role, photoUrl = c.imageUrl)
            }
            val similarAnime = extMeta?.recommendations.orEmpty().map { rec ->
                MediaItem(
                    id = "anilist_${rec.aniListId}",
                    aniListId = rec.aniListId,
                    mediaType = workingItem.mediaType,
                    title = rec.title,
                    overview = "${rec.title} · Anime Recommendation",
                    posterUrl = rec.posterUrl,
                    backdropUrl = rec.posterUrl,
                    rating = rec.averageScore.coerceIn(5.0, 9.9),
                    releaseYear = workingItem.releaseYear,
                    genres = listOf("Anime"),
                    attributionNote = "Anime metadata via AniList GraphQL"
                )
            }
            val contentRecs = contentRecsDeferred?.await().orEmpty()
            val details = finalizeWithContentApiDetail(
                MediaDetails(
                    item = workingItem,
                    cast = aniCast,
                    similar = (contentRecs + similarAnime).distinctBy { it.mediaKey }.take(14),
                    animeMetadata = extMeta,
                    attributionNote = "Anime metadata via AniList GraphQL"
                )
            )
            cacheAll(listOf(details.item) + similarAnime + contentRecs)
            detailsCache[media.mediaKey] = TimedEntry(details, System.currentTimeMillis())
            return@coroutineScope details
        }

        // 4. Internet Archive item -> resolve its own genuine direct MP4 URL
        val archiveIdentifier = enrichedInput.archiveId ?: enrichedInput.id.takeIf { it.startsWith("archive_") }?.removePrefix("archive_")
        if (!archiveIdentifier.isNullOrBlank()) {
            val directMp4 = withTimeoutOrNull(4500L) {
                multiApi.resolveInternetArchiveDirectMp4(archiveIdentifier)
            }
            val updated = enrichedInput.copy(
                archiveId = archiveIdentifier,
                previewStreamUrl = directMp4 ?: enrichedInput.previewStreamUrl
            )
            val details = MediaDetails(
                item = updated,
                similar = cachedItems.values.filter { it.mediaKey != updated.mediaKey && it.mediaType == updated.mediaType }.take(12)
            )
            detailsCache[media.mediaKey] = TimedEntry(details, System.currentTimeMillis())
            return@coroutineScope details
        }

        // 5. TVmaze secondary TV details path
        if (enrichedInput.mediaType == MediaType.SERIES && (!enrichedInput.tvMazeId.isNullOrBlank() || enrichedInput.id.startsWith("tvm_"))) {
            val tvDetails = loadTvMazeDetails(enrichedInput, watchmodeEnabled)
            val contentRecs = contentRecsDeferred?.await().orEmpty()
            val mergedItem = if (!enrichedInput.contentApiSubjectId.isNullOrBlank()) {
                ContentApiMapper.mergeWithContentApi(tvDetails.item, enrichedInput)
            } else {
                contentApiRepository.enrichMediaItem(tvDetails.item)
            }
            val enrichedTv = finalizeWithContentApiDetail(
                tvDetails.copy(
                    item = mergedItem,
                    similar = (contentRecs + tvDetails.similar).distinctBy { it.mediaKey }.take(14)
                )
            )
            cacheAll(listOf(enrichedTv.item) + contentRecs)
            detailsCache[media.mediaKey] = TimedEntry(enrichedTv, System.currentTimeMillis())
            return@coroutineScope enrichedTv
        }

        // 6. Standalone Content API details path (resolves /detail seasons/cast/dubs + recommendations + TVmaze enrichment if episodic)
        if (!enrichedInput.contentApiSubjectId.isNullOrBlank()) {
            val detailDto = contentDetailDeferred?.await()
            val detailSeasons = detailDto?.let {
                ContentApiMapper.mapDetailSeasons(
                    subjectId = enrichedInput.contentApiSubjectId.orEmpty(),
                    media = enrichedInput,
                    resource = it.resource
                )
            }.orEmpty()

            val matchedTvShow = if (enrichedInput.mediaType == MediaType.SERIES && detailSeasons.isEmpty()) {
                withTimeoutOrNull(3000L) {
                    multiApi.searchTvMazeShows(enrichedInput.title).firstOrNull {
                        ContentApiRepository.normalizeTitleKey(it.title) ==
                            ContentApiRepository.normalizeTitleKey(enrichedInput.title)
                    } ?: multiApi.searchTvMazeShows(enrichedInput.title).firstOrNull()
                }
            } else null

            val seasons = if (detailSeasons.isNotEmpty()) {
                detailSeasons
            } else if (matchedTvShow?.tvMazeId != null) {
                withTimeoutOrNull(3500L) {
                    multiApi.fetchTvMazeEpisodes(matchedTvShow.tvMazeId)
                }.orEmpty().groupBy { it.seasonNumber }.toSortedMap().map { (sNum, list) ->
                    SeasonInfo(
                        seasonNumber = sNum,
                        name = "Season $sNum",
                        episodes = list.map { ep ->
                            ep.copy(stillUrl = ep.stillUrl.ifBlank { enrichedInput.backdropUrl.ifBlank { enrichedInput.posterUrl } })
                        }
                    )
                }
            } else emptyList()

            val updatedItem = if (matchedTvShow != null) {
                enrichedInput.copy(
                    imdbId = enrichedInput.imdbId ?: matchedTvShow.imdbId,
                    tvMazeId = enrichedInput.tvMazeId ?: matchedTvShow.tvMazeId,
                    overview = enrichedInput.overview.ifBlank { matchedTvShow.overview }
                )
            } else enrichedInput

            val contentRecs = contentRecsDeferred?.await().orEmpty()
            val cachedSimilar = cachedItems.values
                .filter { it.mediaKey != updatedItem.mediaKey && it.mediaType == updatedItem.mediaType }
                .take(10)
            val similar = (contentRecs + cachedSimilar)
                .filter { it.mediaKey != updatedItem.mediaKey }
                .distinctBy { it.mediaKey }
                .take(14)
            val details = finalizeWithContentApiDetail(
                MediaDetails(
                    item = updatedItem,
                    seasons = seasons,
                    similar = similar
                )
            )
            cacheAll(listOf(details.item) + contentRecs)
            detailsCache[media.mediaKey] = TimedEntry(details, System.currentTimeMillis())
            return@coroutineScope details
        }

        val similar = cachedItems.values
            .filter { it.mediaKey != enrichedInput.mediaKey && it.mediaType == enrichedInput.mediaType }
            .take(12)
        finalizeWithContentApiDetail(MediaDetails(item = enrichedInput, similar = similar))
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

    fun getCachedItem(mediaKey: String): MediaItem? = cachedItems[mediaKey]

    private fun cacheAll(items: List<MediaItem>) {
        contentApiRepository.indexItems(items)
        items.forEach { cachedItems[it.mediaKey] = it }
    }

    private fun mergeCatalogStreams(
        primary: List<MediaItem>,
        secondary: List<MediaItem>
    ): List<MediaItem> {
        val ordered = LinkedHashMap<String, MediaItem>()
        primary.forEach { item ->
            val enriched = contentApiRepository.enrichMediaItem(item)
            val key = "${enriched.mediaType.wireValue}|${ContentApiRepository.normalizeTitleKey(enriched.title).ifBlank { enriched.mediaKey }}"
            ordered.putIfAbsent(key, enriched)
        }
        secondary.forEach { incoming ->
            val key = "${incoming.mediaType.wireValue}|${ContentApiRepository.normalizeTitleKey(incoming.title).ifBlank { incoming.mediaKey }}"
            val existing = ordered[key]
            if (existing != null) {
                if (!incoming.contentApiSubjectId.isNullOrBlank()) {
                    ordered[key] = ContentApiMapper.mergeWithContentApi(existing, incoming)
                } else if (!existing.contentApiSubjectId.isNullOrBlank()) {
                    ordered[key] = ContentApiMapper.mergeWithContentApi(incoming, existing).copy(
                        id = existing.id,
                        posterUrl = existing.posterUrl.ifBlank { incoming.posterUrl },
                        backdropUrl = existing.backdropUrl.ifBlank { incoming.backdropUrl }
                    )
                }
            } else if (incoming.posterUrl.isNotBlank() || incoming.backdropUrl.isNotBlank()) {
                ordered[key] = contentApiRepository.enrichMediaItem(incoming)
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

        val parsedRating = imdbRating?.toDoubleOrNull()?.coerceIn(0.0, 10.0) ?: 7.2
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
        val avgRating = rating?.average ?: 7.4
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
