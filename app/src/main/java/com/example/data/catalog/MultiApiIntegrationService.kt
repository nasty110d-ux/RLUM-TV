package com.example.data.catalog

import android.content.Context
import com.example.BuildConfig
import com.example.model.AnimeCharacter
import com.example.model.AnimeExtendedMetadata
import com.example.model.AnimeRecommendation
import com.example.model.AudioLanguageResolver
import com.example.model.CastMember
import com.example.model.EpisodeItem
import com.example.model.MediaDetails
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.OttOffer
import com.example.model.SeasonInfo
import com.example.model.SubtitleCandidate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class NxshaLiveServerSpec(
    val id: String,
    val name: String,
    val scraper: String,
    val quality: String,
    val dlSupport: Boolean,
    val webSupport: Boolean,
    val country: String,
    val status: String,
    val types: List<String>
)

data class OpenSubtitleSearchResult(
    val candidates: List<SubtitleCandidate> = emptyList(),
    val remainingDownloads: Int? = null,
    val statusMessage: String? = null,
    val httpCode: Int = 200
)

data class ArchiveMovieStream(
    val identifier: String,
    val title: String,
    val year: String,
    val description: String,
    val posterUrl: String,
    val directMp4Url: String?
)

/**
 * Unified ZERO-budget integration service for LUMTV's active APIs:
 * 1. TMDB API v3 (Primary movie/TV search, details, seasons/episodes, cast, IDs, attribution)
 * 2. TVmaze API (Secondary TV fallback only, CC BY-SA attribution, HTTP 429 handling)
 * 3. AniList GraphQL API (Anime metadata, characters, recommendations, HTTP 429 handling; metadata-only)
 * 4. OpenSubtitles API v1 (Hindi-first / English-fallback SRT/VTT search + local file caching + quota handling)
 * 5. Watchmode API v1 (Optional OTT availability, disabled by default until enabled)
 * 6. Nxsha Embed API live server discovery (https://nxsha.space)
 * 7. Internet Archive Advanced Search & Metadata APIs
 * 8. PeerTube REST API & direct file lookup
 * 9. OMDb API, YouTube Data API v3, Vimeo API & Embeds
 */
class MultiApiIntegrationService(
    private val httpClient: OkHttpClient = defaultHttpClient()
) {

    private data class CacheEntry<T>(val value: T, val expiresAtMs: Long)

    private val aniListCache = ConcurrentHashMap<String, CacheEntry<List<MediaItem>>>()
    private val aniListDetailsCache = ConcurrentHashMap<String, CacheEntry<Pair<MediaItem?, AnimeExtendedMetadata?>>>()
    private val tvMazeCache = ConcurrentHashMap<String, CacheEntry<List<MediaItem>>>()
    private val tvMazeEpisodesCache = ConcurrentHashMap<String, CacheEntry<List<EpisodeItem>>>()
    private val tmdbDetailsCache = ConcurrentHashMap<String, CacheEntry<MediaDetails>>()
    private val subtitleSearchCache = ConcurrentHashMap<String, CacheEntry<OpenSubtitleSearchResult>>()
    private val cooldownUntilMs = ConcurrentHashMap<String, Long>()

    @Volatile
    var lastOpenSubtitlesRemainingQuota: Int? = null
        private set

    fun isConfiguredKey(value: String?): Boolean {
        val clean = value?.trim().orEmpty()
        return clean.isNotBlank() &&
            !clean.endsWith("_DEFAULT_VALUE", ignoreCase = true) &&
            !clean.startsWith("YOUR_", ignoreCase = true)
    }

    val tmdbApiKey: String?
        get() = runCatching { BuildConfig.TMDB_API_KEY }.getOrNull()?.takeIf(::isConfiguredKey)

    val omdbApiKey: String?
        get() = runCatching { BuildConfig.OMDB_API_KEY }.getOrNull()?.takeIf(::isConfiguredKey)

    val watchmodeApiKey: String?
        get() = runCatching { BuildConfig.WATCHMODE_API_KEY }.getOrNull()?.takeIf(::isConfiguredKey)

    val openSubtitlesApiKey: String?
        get() = runCatching { BuildConfig.OPENSUBTITLES_API_KEY }.getOrNull()?.takeIf(::isConfiguredKey)

    val youtubeApiKey: String?
        get() = runCatching { BuildConfig.YOUTUBE_API_KEY }.getOrNull()?.takeIf(::isConfiguredKey)

    val vimeoAccessToken: String?
        get() = runCatching { BuildConfig.VIMEO_ACCESS_TOKEN }.getOrNull()?.takeIf(::isConfiguredKey)

    private fun isInCooldown(serviceKey: String): Boolean =
        (cooldownUntilMs[serviceKey] ?: 0L) > System.currentTimeMillis()

    private fun recordCooldown(serviceKey: String, retryAfterHeader: String?, fallbackSeconds: Long = 30L) {
        val waitSeconds = retryAfterHeader?.trim()?.toLongOrNull()?.coerceIn(5L, 300L) ?: fallbackSeconds
        cooldownUntilMs[serviceKey] = System.currentTimeMillis() + waitSeconds * 1000L
    }

    // -------------------------------------------------------------------------
    // 1. NXSHA LIVE SERVER LIST (https://nxsha.space)
    // -------------------------------------------------------------------------

    suspend fun fetchNxshaLiveServers(mediaType: String = "movie"): List<NxshaLiveServerSpec> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeType = if (mediaType.equals("tv", true) || mediaType.equals("series", true)) "tv" else "movie"
                val url = "$NXSHA_BASE_URL/api/ItsNitroX/servers?type=$safeType"
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", "$NXSHA_BASE_URL/embed")
                    .header("Accept", "application/json")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val body = resp.body?.string().orEmpty()
                    val arr = JSONObject(body).optJSONArray("servers") ?: JSONArray()
                    buildList {
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            if (obj.optBoolean("isDisable", false)) continue
                            val name = obj.optString("name").trim()
                            if (name.isBlank()) continue
                            val typesArr = obj.optJSONArray("types")
                            val types = buildList {
                                if (typesArr != null) {
                                    for (t in 0 until typesArr.length()) {
                                        val tv = typesArr.optString(t).trim()
                                        if (tv.isNotBlank()) add(tv)
                                    }
                                } else {
                                    add("movie")
                                    add("tv")
                                }
                            }
                            add(
                                NxshaLiveServerSpec(
                                    id = obj.opt("id")?.toString() ?: "${i + 1}",
                                    name = name,
                                    scraper = obj.optString("scraper", name),
                                    quality = obj.optString("quality", "HD/SD/FHD"),
                                    dlSupport = obj.optBoolean("dl_support", false),
                                    webSupport = obj.optBoolean("web_support", true),
                                    country = obj.optString("country", "in"),
                                    status = obj.optString("status", "online"),
                                    types = types
                                )
                            )
                        }
                    }
                }
            }.getOrDefault(emptyList())
        }

    // -------------------------------------------------------------------------
    // 2. TMDB API v3 (https://api.themoviedb.org/3) - Primary Movie/TV DB
    // -------------------------------------------------------------------------

    suspend fun searchTmdbMulti(query: String): List<MediaItem> = withContext(Dispatchers.IO) {
        val key = tmdbApiKey ?: return@withContext emptyList()
        if (isInCooldown("tmdb")) return@withContext emptyList()
        val clean = query.trim()
        if (clean.isBlank()) return@withContext emptyList()

        // Support direct TMDB numeric / tmdb:550 lookup
        parseExplicitTmdbId(clean)?.let { explicitId ->
            val movieOrTv = fetchTmdbById(explicitId)
            if (movieOrTv != null) return@withContext listOf(movieOrTv.item)
        }

        runCatching {
            val enc = URLEncoder.encode(clean, "UTF-8")
            val url = "$TMDB_BASE_URL/search/multi?api_key=$key&query=$enc&include_adult=false"
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.code == 429) {
                    recordCooldown("tmdb", resp.header("Retry-After"))
                    return@use emptyList()
                }
                if (!resp.isSuccessful) return@use emptyList()
                val results = JSONObject(resp.body?.string().orEmpty()).optJSONArray("results") ?: JSONArray()
                parseTmdbSearchResults(results)
            }
        }.getOrDefault(emptyList())
    }

    suspend fun findTmdbByImdbId(imdbId: String): Pair<String, MediaType>? = withContext(Dispatchers.IO) {
        val key = tmdbApiKey ?: return@withContext null
        val clean = imdbId.trim()
        if (!clean.startsWith("tt") || isInCooldown("tmdb")) return@withContext null
        runCatching {
            val url = "$TMDB_BASE_URL/find/$clean?api_key=$key&external_source=imdb_id"
            val req = Request.Builder().url(url).header("Accept", "application/json").build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.code == 429) {
                    recordCooldown("tmdb", resp.header("Retry-After"))
                    return@use null
                }
                if (!resp.isSuccessful) return@use null
                val json = JSONObject(resp.body?.string().orEmpty())
                val movieHit = json.optJSONArray("movie_results")?.optJSONObject(0)
                if (movieHit != null && movieHit.optInt("id", 0) > 0) {
                    return@use movieHit.optInt("id").toString() to MediaType.MOVIE
                }
                val tvHit = json.optJSONArray("tv_results")?.optJSONObject(0)
                if (tvHit != null && tvHit.optInt("id", 0) > 0) {
                    return@use tvHit.optInt("id").toString() to MediaType.SERIES
                }
                null
            }
        }.getOrNull()
    }

    suspend fun fetchTmdbById(
        tmdbId: String,
        preferredType: MediaType? = null
    ): MediaDetails? = withContext(Dispatchers.IO) {
        val cleanId = tmdbId.trim().removePrefix("tmdb:").removePrefix("tmdb_").filter { it.isDigit() }
        if (cleanId.isBlank()) return@withContext null
        val order = when (preferredType) {
            MediaType.SERIES -> listOf(MediaType.SERIES, MediaType.MOVIE)
            else -> listOf(MediaType.MOVIE, MediaType.SERIES)
        }
        for (type in order) {
            val details = if (type == MediaType.SERIES) fetchTmdbTvDetails(cleanId) else fetchTmdbMovieDetails(cleanId)
            if (details != null) return@withContext details
        }
        null
    }

    suspend fun fetchTmdbMovieDetails(tmdbId: String): MediaDetails? = withContext(Dispatchers.IO) {
        val cleanId = tmdbId.trim().removePrefix("tmdb:").removePrefix("tmdb_").filter { it.isDigit() }
        if (cleanId.isBlank() || isInCooldown("tmdb")) return@withContext null
        val cacheKey = "movie_$cleanId"
        val now = System.currentTimeMillis()
        tmdbDetailsCache[cacheKey]?.takeIf { it.expiresAtMs > now }?.let { return@withContext it.value }

        val key = tmdbApiKey ?: return@withContext null
        runCatching {
            val url = "$TMDB_BASE_URL/movie/$cleanId?api_key=$key&append_to_response=credits,external_ids,recommendations"
            val req = Request.Builder().url(url).header("Accept", "application/json").build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.code == 429) {
                    recordCooldown("tmdb", resp.header("Retry-After"))
                    return@use null
                }
                if (!resp.isSuccessful) return@use null
                val json = JSONObject(resp.body?.string().orEmpty())
                parseTmdbMovieDetailsJson(json)?.also { details ->
                    tmdbDetailsCache[cacheKey] = CacheEntry(details, now + CACHE_TTL_MS)
                }
            }
        }.getOrNull()
    }

    suspend fun fetchTmdbTvDetails(tmdbId: String): MediaDetails? = withContext(Dispatchers.IO) {
        val cleanId = tmdbId.trim().removePrefix("tmdb:").removePrefix("tmdb_").filter { it.isDigit() }
        if (cleanId.isBlank() || isInCooldown("tmdb")) return@withContext null
        val cacheKey = "tv_$cleanId"
        val now = System.currentTimeMillis()
        tmdbDetailsCache[cacheKey]?.takeIf { it.expiresAtMs > now }?.let { return@withContext it.value }

        val key = tmdbApiKey ?: return@withContext null
        runCatching {
            val url = "$TMDB_BASE_URL/tv/$cleanId?api_key=$key&append_to_response=credits,external_ids,recommendations"
            val req = Request.Builder().url(url).header("Accept", "application/json").build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.code == 429) {
                    recordCooldown("tmdb", resp.header("Retry-After"))
                    return@use null
                }
                if (!resp.isSuccessful) return@use null
                val json = JSONObject(resp.body?.string().orEmpty())
                val seasonNums = mutableListOf<Int>()
                val seasonsArr = json.optJSONArray("seasons") ?: JSONArray()
                for (i in 0 until seasonsArr.length()) {
                    val sNum = seasonsArr.optJSONObject(i)?.optInt("season_number", 0) ?: 0
                    if (sNum > 0) seasonNums.add(sNum)
                }
                val loadedSeasons = seasonNums.take(6).mapNotNull { sNum ->
                    val eps = fetchTmdbSeasonEpisodes(cleanId, sNum)
                    if (eps.isNotEmpty()) SeasonInfo(seasonNumber = sNum, name = "Season $sNum", episodes = eps) else null
                }
                parseTmdbTvDetailsJson(json, loadedSeasons)?.also { details ->
                    tmdbDetailsCache[cacheKey] = CacheEntry(details, now + CACHE_TTL_MS)
                }
            }
        }.getOrNull()
    }

    suspend fun fetchTmdbSeasonEpisodes(tmdbId: String, seasonNumber: Int): List<EpisodeItem> =
        withContext(Dispatchers.IO) {
            val key = tmdbApiKey ?: return@withContext emptyList()
            val cleanId = tmdbId.trim().filter { it.isDigit() }
            if (cleanId.isBlank() || seasonNumber <= 0 || isInCooldown("tmdb")) return@withContext emptyList()
            runCatching {
                val url = "$TMDB_BASE_URL/tv/$cleanId/season/$seasonNumber?api_key=$key"
                val req = Request.Builder().url(url).header("Accept", "application/json").build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.code == 429) {
                        recordCooldown("tmdb", resp.header("Retry-After"))
                        return@use emptyList()
                    }
                    if (!resp.isSuccessful) return@use emptyList()
                    val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("episodes") ?: JSONArray()
                    buildList {
                        for (i in 0 until arr.length()) {
                            val ep = arr.optJSONObject(i) ?: continue
                            val epNum = ep.optInt("episode_number", i + 1)
                            val stillPath = ep.optString("still_path").takeIf { it.isNotBlank() && it != "null" }
                            add(
                                EpisodeItem(
                                    id = "tmdb_${cleanId}_s${seasonNumber}_e${epNum}",
                                    seasonNumber = seasonNumber,
                                    episodeNumber = epNum,
                                    title = ep.optString("name").ifBlank { "Episode $epNum" },
                                    overview = ep.optString("overview").ifBlank { "Season $seasonNumber, Episode $epNum" },
                                    stillUrl = stillPath?.let { "https://image.tmdb.org/t/p/w780$it" }.orEmpty(),
                                    runtimeMinutes = ep.optInt("runtime", 0).takeIf { it > 0 },
                                    airDate = ep.optString("air_date").take(10)
                                )
                            )
                        }
                    }
                }
            }.getOrDefault(emptyList())
        }

    fun parseTmdbSearchResults(results: JSONArray): List<MediaItem> = buildList {
        for (i in 0 until results.length()) {
            val obj = results.optJSONObject(i) ?: continue
            val mediaTypeStr = obj.optString("media_type", "movie")
            if (mediaTypeStr != "movie" && mediaTypeStr != "tv") continue
            val tmdbNum = obj.optInt("id", 0)
            if (tmdbNum <= 0) continue
            val title = obj.optString("title").ifBlank { obj.optString("name") }.trim()
            if (title.isBlank()) continue
            val posterPath = obj.optString("poster_path").trim()
            if (posterPath.isBlank() || posterPath == "null") continue
            val backdropPath = obj.optString("backdrop_path").trim()
            val posterUrl = "https://image.tmdb.org/t/p/w500$posterPath"
            val backdropUrl = if (backdropPath.isNotBlank() && backdropPath != "null") {
                "https://image.tmdb.org/t/p/w1280$backdropPath"
            } else posterUrl
            val origLangCode = obj.optString("original_language", "en")
            val originCountries = parseStringArray(obj.optJSONArray("origin_country"))
            val year = (obj.optString("release_date").ifBlank { obj.optString("first_air_date") })
                .take(4).ifBlank { "2024" }
            val rating = ((obj.optDouble("vote_average", 7.5) * 10.0).toInt() / 10.0).coerceIn(0.0, 10.0)
            val audioProfile = AudioLanguageResolver.resolve(
                title = title,
                rawLanguage = origLangCode,
                rawCountry = originCountries.firstOrNull(),
                genres = emptyList(),
                originCountries = originCountries
            )
            add(
                MediaItem(
                    id = "tmdb_$tmdbNum",
                    tmdbId = tmdbNum.toString(),
                    title = title,
                    overview = obj.optString("overview").orEmpty(),
                    posterUrl = posterUrl,
                    backdropUrl = backdropUrl,
                    releaseYear = year,
                    rating = rating,
                    mediaType = if (mediaTypeStr == "tv") MediaType.SERIES else MediaType.MOVIE,
                    genres = listOf(if (mediaTypeStr == "tv") "Series" else "Movie"),
                    originalLanguage = audioProfile.originalLanguage,
                    isHindiDubbed = audioProfile.isHindiDubbed,
                    audioBadge = audioProfile.audioBadge,
                    spokenLanguages = audioProfile.spokenLanguages,
                    attributionNote = TMDB_ATTRIBUTION
                )
            )
        }
    }

    fun parseTmdbMovieDetailsJson(json: JSONObject): MediaDetails? {
        val tmdbNum = json.optInt("id", 0)
        val title = json.optString("title").trim()
        if (tmdbNum <= 0 || title.isBlank()) return null
        val posterPath = json.optString("poster_path").takeIf { it.isNotBlank() && it != "null" }
        val backdropPath = json.optString("backdrop_path").takeIf { it.isNotBlank() && it != "null" }
        val posterUrl = posterPath?.let { "https://image.tmdb.org/t/p/w500$it" }.orEmpty()
        val backdropUrl = backdropPath?.let { "https://image.tmdb.org/t/p/w1280$it" } ?: posterUrl
        val imdbId = json.optJSONObject("external_ids")?.optString("imdb_id")?.takeIf { it.startsWith("tt") }
            ?: json.optString("imdb_id").takeIf { it.startsWith("tt") }
        val genres = parseTmdbGenres(json.optJSONArray("genres"))
        val origLang = json.optString("original_language", "en")
        val spokenLangs = parseTmdbSpokenLanguages(json.optJSONArray("spoken_languages"))
        val prodCountries = parseTmdbCountries(json.optJSONArray("production_countries")) +
            parseStringArray(json.optJSONArray("origin_country"))
        val rating = ((json.optDouble("vote_average", 7.4) * 10.0).toInt() / 10.0).coerceIn(0.0, 10.0)
        val audioProfile = AudioLanguageResolver.resolve(
            rawLanguage = origLang,
            rawCountry = prodCountries.firstOrNull(),
            genres = genres,
            hasImdbId = imdbId != null,
            rating = rating,
            title = title,
            description = json.optString("overview"),
            spokenLanguages = spokenLangs,
            originCountries = prodCountries
        )
        val item = MediaItem(
            id = imdbId ?: "tmdb_$tmdbNum",
            imdbId = imdbId,
            tmdbId = tmdbNum.toString(),
            mediaType = MediaType.MOVIE,
            title = title,
            overview = json.optString("overview").orEmpty(),
            posterUrl = posterUrl,
            backdropUrl = backdropUrl,
            rating = rating,
            releaseYear = json.optString("release_date").take(4),
            genres = genres.ifEmpty { listOf("Movie") },
            runtimeMinutes = json.optInt("runtime", 0).takeIf { it > 0 },
            tagline = json.optString("tagline").takeIf { it.isNotBlank() },
            isHindiDubbed = audioProfile.isHindiDubbed,
            audioBadge = audioProfile.audioBadge,
            originalLanguage = audioProfile.originalLanguage,
            spokenLanguages = audioProfile.spokenLanguages,
            attributionNote = TMDB_ATTRIBUTION
        )
        val cast = parseTmdbCredits(json.optJSONObject("credits"))
        val recs = parseTmdbSearchResults(json.optJSONObject("recommendations")?.optJSONArray("results") ?: JSONArray())
        return MediaDetails(
            item = item,
            cast = cast,
            similar = recs.take(12),
            attributionNote = TMDB_ATTRIBUTION
        )
    }

    fun parseTmdbTvDetailsJson(json: JSONObject, seasons: List<SeasonInfo> = emptyList()): MediaDetails? {
        val tmdbNum = json.optInt("id", 0)
        val title = json.optString("name").trim()
        if (tmdbNum <= 0 || title.isBlank()) return null
        val posterPath = json.optString("poster_path").takeIf { it.isNotBlank() && it != "null" }
        val backdropPath = json.optString("backdrop_path").takeIf { it.isNotBlank() && it != "null" }
        val posterUrl = posterPath?.let { "https://image.tmdb.org/t/p/w500$it" }.orEmpty()
        val backdropUrl = backdropPath?.let { "https://image.tmdb.org/t/p/w1280$it" } ?: posterUrl
        val imdbId = json.optJSONObject("external_ids")?.optString("imdb_id")?.takeIf { it.startsWith("tt") }
        val genres = parseTmdbGenres(json.optJSONArray("genres"))
        val origLang = json.optString("original_language", "en")
        val spokenLangs = parseTmdbSpokenLanguages(json.optJSONArray("spoken_languages"))
        val prodCountries = parseTmdbCountries(json.optJSONArray("production_countries")) +
            parseStringArray(json.optJSONArray("origin_country"))
        val rating = ((json.optDouble("vote_average", 7.6) * 10.0).toInt() / 10.0).coerceIn(0.0, 10.0)
        val audioProfile = AudioLanguageResolver.resolve(
            rawLanguage = origLang,
            rawCountry = prodCountries.firstOrNull(),
            genres = genres,
            hasImdbId = imdbId != null,
            rating = rating,
            title = title,
            description = json.optString("overview"),
            spokenLanguages = spokenLangs,
            originCountries = prodCountries
        )
        val runtime = json.optJSONArray("episode_run_time")?.optInt(0, 0)?.takeIf { it > 0 }
        val item = MediaItem(
            id = imdbId ?: "tmdb_$tmdbNum",
            imdbId = imdbId,
            tmdbId = tmdbNum.toString(),
            mediaType = MediaType.SERIES,
            title = title,
            overview = json.optString("overview").orEmpty(),
            posterUrl = posterUrl,
            backdropUrl = backdropUrl,
            rating = rating,
            releaseYear = json.optString("first_air_date").take(4),
            genres = genres.ifEmpty { listOf("Series") },
            runtimeMinutes = runtime,
            seasonCount = json.optInt("number_of_seasons", seasons.size).takeIf { it > 0 },
            tagline = json.optString("tagline").takeIf { it.isNotBlank() },
            isHindiDubbed = audioProfile.isHindiDubbed,
            audioBadge = audioProfile.audioBadge,
            originalLanguage = audioProfile.originalLanguage,
            spokenLanguages = audioProfile.spokenLanguages,
            attributionNote = TMDB_ATTRIBUTION
        )
        val cast = parseTmdbCredits(json.optJSONObject("credits"))
        val recs = parseTmdbSearchResults(json.optJSONObject("recommendations")?.optJSONArray("results") ?: JSONArray())
        return MediaDetails(
            item = item,
            cast = cast,
            seasons = seasons,
            similar = recs.take(12),
            attributionNote = TMDB_ATTRIBUTION
        )
    }

    private fun parseTmdbGenres(arr: JSONArray?): List<String> = buildList {
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val n = arr.optJSONObject(i)?.optString("name").orEmpty().trim()
                if (n.isNotBlank()) add(n)
            }
        }
    }

    private fun parseTmdbSpokenLanguages(arr: JSONArray?): List<String> = buildList {
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val code = obj.optString("iso_639_1").trim()
                val engName = obj.optString("english_name").trim()
                val rawName = obj.optString("name").trim()
                val resolved = AudioLanguageResolver.normalizeLanguageToken(code)
                    ?: AudioLanguageResolver.normalizeLanguageToken(engName)
                    ?: AudioLanguageResolver.normalizeLanguageToken(rawName)
                if (!resolved.isNullOrBlank()) add(resolved)
            }
        }
    }.distinct()

    private fun parseTmdbCountries(arr: JSONArray?): List<String> = buildList {
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val iso = obj.optString("iso_3166_1").trim()
                val name = obj.optString("name").trim()
                if (iso.isNotBlank()) add(iso)
                if (name.isNotBlank()) add(name)
            }
        }
    }.distinct()

    private fun parseStringArray(arr: JSONArray?): List<String> = buildList {
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val v = arr.optString(i).trim()
                if (v.isNotBlank()) add(v)
            }
        }
    }

    private fun parseTmdbCredits(credits: JSONObject?): List<CastMember> {
        if (credits == null) return emptyList()
        val result = mutableListOf<CastMember>()
        val crewArr = credits.optJSONArray("crew") ?: JSONArray()
        for (i in 0 until crewArr.length()) {
            val c = crewArr.optJSONObject(i) ?: continue
            val job = c.optString("job")
            if (job == "Director" || job == "Creator") {
                val name = c.optString("name").trim()
                val profile = c.optString("profile_path").takeIf { it.isNotBlank() && it != "null" }
                if (name.isNotBlank()) {
                    result.add(CastMember(name, job, profile?.let { "https://image.tmdb.org/t/p/w185$it" }))
                }
            }
        }
        val castArr = credits.optJSONArray("cast") ?: JSONArray()
        for (i in 0 until minOf(castArr.length(), 14)) {
            val a = castArr.optJSONObject(i) ?: continue
            val name = a.optString("name").trim()
            val character = a.optString("character").ifBlank { "Cast" }
            val profile = a.optString("profile_path").takeIf { it.isNotBlank() && it != "null" }
            if (name.isNotBlank()) {
                result.add(CastMember(name, character, profile?.let { "https://image.tmdb.org/t/p/w185$it" }))
            }
        }
        return result.distinctBy { it.name.lowercase() }.take(16)
    }

    // -------------------------------------------------------------------------
    // 3. TVMAZE API (https://api.tvmaze.com) - Secondary TV Metadata Only
    //    CC BY-SA attribution required; separate tvMazeId (never treated as TMDB ID)
    // -------------------------------------------------------------------------

    suspend fun searchTvMazeShows(query: String): List<MediaItem> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isBlank()) return@withContext emptyList()
        val cacheKey = "search_${clean.lowercase()}"
        val now = System.currentTimeMillis()
        tvMazeCache[cacheKey]?.takeIf { it.expiresAtMs > now }?.let { return@withContext it.value }
        if (isInCooldown("tvmaze")) return@withContext emptyList()

        runCatching {
            val enc = URLEncoder.encode(clean, "UTF-8")
            val req = Request.Builder()
                .url("$TVMAZE_BASE_URL/search/shows?q=$enc")
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.code == 429) {
                    recordCooldown("tvmaze", resp.header("Retry-After"))
                    return@use emptyList()
                }
                if (!resp.isSuccessful) return@use emptyList()
                val arr = JSONArray(resp.body?.string().orEmpty())
                buildList {
                    for (i in 0 until arr.length()) {
                        val show = arr.optJSONObject(i)?.optJSONObject("show") ?: continue
                        parseTvMazeShowJson(show)?.let { add(it) }
                    }
                }.also { items ->
                    tvMazeCache[cacheKey] = CacheEntry(items, now + CACHE_TTL_MS)
                }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun lookupTvMazeByImdb(imdbId: String): MediaItem? = withContext(Dispatchers.IO) {
        val clean = imdbId.trim()
        if (!clean.startsWith("tt") || isInCooldown("tvmaze")) return@withContext null
        runCatching {
            val req = Request.Builder()
                .url("$TVMAZE_BASE_URL/lookup/shows?imdb=$clean")
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.code == 429) {
                    recordCooldown("tvmaze", resp.header("Retry-After"))
                    return@use null
                }
                if (!resp.isSuccessful) return@use null
                val json = JSONObject(resp.body?.string().orEmpty())
                parseTvMazeShowJson(json)
            }
        }.getOrNull()
    }

    suspend fun fetchTvMazeEpisodes(tvMazeId: String): List<EpisodeItem> = withContext(Dispatchers.IO) {
        val cleanId = tvMazeId.trim().removePrefix("tvm_")
        if (cleanId.isBlank()) return@withContext emptyList()
        val now = System.currentTimeMillis()
        tvMazeEpisodesCache[cleanId]?.takeIf { it.expiresAtMs > now }?.let { return@withContext it.value }
        if (isInCooldown("tvmaze")) return@withContext emptyList()

        runCatching {
            val req = Request.Builder()
                .url("$TVMAZE_BASE_URL/shows/$cleanId/episodes")
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.code == 429) {
                    recordCooldown("tvmaze", resp.header("Retry-After"))
                    return@use emptyList()
                }
                if (!resp.isSuccessful) return@use emptyList()
                val arr = JSONArray(resp.body?.string().orEmpty())
                parseTvMazeEpisodesJson(arr, cleanId).also { eps ->
                    tvMazeEpisodesCache[cleanId] = CacheEntry(eps, now + CACHE_TTL_MS)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun parseTvMazeShowJson(json: JSONObject): MediaItem? {
        val tvMazeNum = json.optInt("id", 0)
        val title = json.optString("name").trim()
        if (tvMazeNum <= 0 || title.isBlank()) return null
        val imageObj = json.optJSONObject("image")
        val imageUrl = upgradeHttps(
            imageObj?.optString("original").orEmpty().ifBlank { imageObj?.optString("medium").orEmpty() }
        )
        if (imageUrl.isBlank()) return null
        val imdbId = json.optJSONObject("externals")?.optString("imdb")?.takeIf { it.startsWith("tt") }
        val rating = json.optJSONObject("rating")?.optDouble("average", 7.4)?.takeIf { !it.isNaN() } ?: 7.4
        val genres = mutableListOf<String>()
        val gArr = json.optJSONArray("genres") ?: JSONArray()
        for (i in 0 until gArr.length()) {
            val g = gArr.optString(i).trim()
            if (g.isNotBlank()) genres.add(g)
        }
        val lang = json.optString("language", "English")
        val summary = json.optString("summary").replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim()
        val resolved = AudioLanguageResolver.resolve(
            rawLanguage = lang,
            rawCountry = json.optJSONObject("network")?.optJSONObject("country")?.optString("name"),
            genres = genres,
            hasImdbId = imdbId != null,
            rating = rating,
            title = title,
            description = summary
        )
        return MediaItem(
            id = imdbId ?: "tvm_$tvMazeNum",
            imdbId = imdbId,
            tmdbId = null, // Strict ID isolation: never copy tvMazeNum into tmdbId
            tvMazeId = tvMazeNum.toString(),
            mediaType = MediaType.SERIES,
            title = title,
            overview = summary.ifBlank { "Watch $title on LUMTV." },
            posterUrl = imageUrl,
            backdropUrl = imageUrl,
            rating = rating,
            releaseYear = json.optString("premiered").take(4),
            genres = genres.ifEmpty { listOf("Series") },
            runtimeMinutes = json.optInt("averageRuntime", 45).takeIf { it > 0 },
            isHindiDubbed = resolved.isHindiDubbed,
            audioBadge = resolved.audioBadge,
            originalLanguage = resolved.originalLanguage,
            attributionNote = TVMAZE_ATTRIBUTION
        )
    }

    fun parseTvMazeEpisodesJson(arr: JSONArray, tvMazeId: String): List<EpisodeItem> = buildList {
        for (i in 0 until arr.length()) {
            val ep = arr.optJSONObject(i) ?: continue
            val sNum = ep.optInt("season", 1)
            val eNum = ep.optInt("number", i + 1)
            val img = ep.optJSONObject("image")
            val still = upgradeHttps(img?.optString("original").orEmpty().ifBlank { img?.optString("medium").orEmpty() })
            val summary = ep.optString("summary").replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim()
            add(
                EpisodeItem(
                    id = "tvm_${tvMazeId}_s${sNum}_e${eNum}",
                    seasonNumber = sNum,
                    episodeNumber = eNum,
                    title = ep.optString("name").ifBlank { "Episode $eNum" },
                    overview = summary.ifBlank { "Season $sNum, Episode $eNum" },
                    stillUrl = still,
                    runtimeMinutes = ep.optInt("runtime", 45).takeIf { it > 0 },
                    airDate = ep.optString("airdate").take(10)
                )
            )
        }
    }

    // -------------------------------------------------------------------------
    // 4. ANILIST GRAPHQL API (https://graphql.anilist.co) - Anime Metadata Only
    // -------------------------------------------------------------------------

    suspend fun fetchAniListPopularAnime(perPage: Int = 18): List<MediaItem> =
        withContext(Dispatchers.IO) {
            val key = "popular_$perPage"
            val now = System.currentTimeMillis()
            aniListCache[key]?.takeIf { it.expiresAtMs > now }?.let { return@withContext it.value }
            val gql = """
                query (${'$'}perPage: Int) {
                  Page(page: 1, perPage: ${'$'}perPage) {
                    media(type: ANIME, sort: [TRENDING_DESC, POPULARITY_DESC], isAdult: false) {
                      id
                      idMal
                      format
                      season
                      seasonYear
                      episodes
                      duration
                      averageScore
                      genres
                      title {
                        english
                        romaji
                      }
                      coverImage {
                        extraLarge
                        large
                      }
                      bannerImage
                      description(asHtml: false)
                    }
                  }
                }
            """.trimIndent()
            val variables = JSONObject().put("perPage", perPage.coerceIn(1, 36))
            executeAniListQuery(gql, variables).also { items ->
                if (items.isNotEmpty()) aniListCache[key] = CacheEntry(items, now + CACHE_TTL_MS)
            }
        }

    suspend fun searchAniListAnime(query: String, perPage: Int = 12): List<MediaItem> =
        withContext(Dispatchers.IO) {
            val clean = query.trim()
            if (clean.isBlank()) return@withContext emptyList()
            val key = "search_${clean.lowercase()}_$perPage"
            val now = System.currentTimeMillis()
            aniListCache[key]?.takeIf { it.expiresAtMs > now }?.let { return@withContext it.value }
            val gql = """
                query (${'$'}search: String, ${'$'}perPage: Int) {
                  Page(page: 1, perPage: ${'$'}perPage) {
                    media(type: ANIME, search: ${'$'}search, sort: [POPULARITY_DESC], isAdult: false) {
                      id
                      idMal
                      format
                      season
                      seasonYear
                      episodes
                      duration
                      averageScore
                      genres
                      title {
                        english
                        romaji
                      }
                      coverImage {
                        extraLarge
                        large
                      }
                      bannerImage
                      description(asHtml: false)
                    }
                  }
                }
            """.trimIndent()
            val variables = JSONObject()
                .put("search", clean)
                .put("perPage", perPage.coerceIn(1, 24))
            executeAniListQuery(gql, variables).also { items ->
                if (items.isNotEmpty()) aniListCache[key] = CacheEntry(items, now + CACHE_TTL_MS)
            }
        }

    suspend fun fetchAniListDetails(aniListId: String): Pair<MediaItem?, AnimeExtendedMetadata?> =
        withContext(Dispatchers.IO) {
            val numericId = aniListId.trim().removePrefix("anilist_").toIntOrNull()
                ?: return@withContext (null to null)
            val cacheKey = numericId.toString()
            val now = System.currentTimeMillis()
            aniListDetailsCache[cacheKey]?.takeIf { it.expiresAtMs > now }?.let { return@withContext it.value }
            if (isInCooldown("anilist")) return@withContext (null to null)

            val gql = """
                query (${'$'}id: Int) {
                  Media(id: ${'$'}id, type: ANIME) {
                    id
                    format
                    season
                    seasonYear
                    episodes
                    duration
                    averageScore
                    genres
                    title { english romaji }
                    coverImage { extraLarge large }
                    bannerImage
                    description(asHtml: false)
                    characters(sort: [ROLE, RELEVANCE], perPage: 10) {
                      edges {
                        role
                        node {
                          name { full }
                          image { medium large }
                        }
                      }
                    }
                    recommendations(sort: [RATING_DESC], perPage: 8) {
                      nodes {
                        mediaRecommendation {
                          id
                          averageScore
                          episodes
                          title { english romaji }
                          coverImage { large }
                        }
                      }
                    }
                  }
                }
            """.trimIndent()
            runCatching {
                val payload = JSONObject()
                    .put("query", gql)
                    .put("variables", JSONObject().put("id", numericId))
                    .toString()
                val req = Request.Builder()
                    .url(ANILIST_GRAPHQL_URL)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("User-Agent", USER_AGENT)
                    .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.code == 429) {
                        recordCooldown("anilist", resp.header("Retry-After"))
                        return@use (null to null)
                    }
                    if (!resp.isSuccessful) return@use (null to null)
                    val mediaObj = JSONObject(resp.body?.string().orEmpty())
                        .optJSONObject("data")
                        ?.optJSONObject("Media") ?: return@use (null to null)
                    parseAniListMediaDetailJson(mediaObj).also { pair ->
                        aniListDetailsCache[cacheKey] = CacheEntry(pair, now + CACHE_TTL_MS)
                    }
                }
            }.getOrDefault(null to null)
        }

    fun parseAniListMediaDetailJson(obj: JSONObject): Pair<MediaItem?, AnimeExtendedMetadata?> {
        val baseItem = parseAniListMediaItem(obj)
        val idStr = obj.optInt("id", 0).takeIf { it > 0 }?.toString() ?: return (baseItem to null)
        val chars = buildList {
            val edges = obj.optJSONObject("characters")?.optJSONArray("edges") ?: JSONArray()
            for (i in 0 until edges.length()) {
                val edge = edges.optJSONObject(i) ?: continue
                val node = edge.optJSONObject("node") ?: continue
                val name = node.optJSONObject("name")?.optString("full")?.trim().orEmpty()
                if (name.isBlank()) continue
                val imgObj = node.optJSONObject("image")
                val img = imgObj?.optString("large").orEmpty().ifBlank { imgObj?.optString("medium").orEmpty() }
                    .takeIf { it.startsWith("http") }
                add(
                    AnimeCharacter(
                        name = name,
                        role = edge.optString("role", "CHARACTER"),
                        imageUrl = img
                    )
                )
            }
        }
        val recs = buildList {
            val nodes = obj.optJSONObject("recommendations")?.optJSONArray("nodes") ?: JSONArray()
            for (i in 0 until nodes.length()) {
                val recMedia = nodes.optJSONObject(i)?.optJSONObject("mediaRecommendation") ?: continue
                val recId = recMedia.optInt("id", 0)
                val tObj = recMedia.optJSONObject("title")
                val recTitle = tObj?.optString("english")?.takeIf { it.isNotBlank() && it != "null" }
                    ?: tObj?.optString("romaji")?.takeIf { it.isNotBlank() && it != "null" }
                    ?: continue
                val recPoster = recMedia.optJSONObject("coverImage")?.optString("large")
                    ?.takeIf { it.startsWith("http") }.orEmpty()
                if (recId > 0) {
                    add(
                        AnimeRecommendation(
                            aniListId = recId.toString(),
                            title = recTitle,
                            posterUrl = recPoster,
                            averageScore = (recMedia.optInt("averageScore", 75) / 10.0),
                            episodes = recMedia.optInt("episodes", 0).takeIf { it > 0 }
                        )
                    )
                }
            }
        }
        val ext = AnimeExtendedMetadata(
            aniListId = idStr,
            season = obj.optString("season").takeIf { it.isNotBlank() && it != "null" },
            seasonYear = obj.optInt("seasonYear", 0).takeIf { it > 1950 },
            episodesCount = obj.optInt("episodes", 0).takeIf { it > 0 },
            averageScore = obj.optInt("averageScore", 0).takeIf { it > 0 },
            genres = baseItem?.genres.orEmpty(),
            characters = chars,
            recommendations = recs,
            isMetadataOnly = true
        )
        return baseItem?.copy(animeMetadata = ext) to ext
    }

    private fun executeAniListQuery(query: String, variables: JSONObject): List<MediaItem> {
        if (isInCooldown("anilist")) return emptyList()
        return runCatching {
            val payload = JSONObject()
                .put("query", query)
                .put("variables", variables)
                .toString()
            val req = Request.Builder()
                .url(ANILIST_GRAPHQL_URL)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.code == 429) {
                    recordCooldown("anilist", resp.header("Retry-After"))
                    return@use emptyList()
                }
                if (!resp.isSuccessful) return@use emptyList()
                val body = resp.body?.string().orEmpty()
                val mediaArr = JSONObject(body)
                    .optJSONObject("data")
                    ?.optJSONObject("Page")
                    ?.optJSONArray("media")
                    ?: JSONArray()
                buildList {
                    for (i in 0 until mediaArr.length()) {
                        val obj = mediaArr.optJSONObject(i) ?: continue
                        parseAniListMediaItem(obj)?.let { add(it) }
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun parseAniListMediaItem(obj: JSONObject): MediaItem? {
        val id = obj.optInt("id", 0)
        if (id <= 0) return null
        val titleObj = obj.optJSONObject("title")
        val title = titleObj?.optString("english")?.takeIf { it.isNotBlank() && it != "null" }
            ?: titleObj?.optString("romaji")?.takeIf { it.isNotBlank() && it != "null" }
            ?: return null
        val coverObj = obj.optJSONObject("coverImage")
        val poster = coverObj?.optString("extraLarge")?.takeIf { it.startsWith("http") }
            ?: coverObj?.optString("large")?.takeIf { it.startsWith("http") }
            ?: return null
        val banner = obj.optString("bannerImage").takeIf { it.startsWith("http") } ?: poster
        val score100 = obj.optInt("averageScore", 80)
        val rating = ((score100 / 10.0).coerceIn(5.0, 9.9) * 10.0).toInt() / 10.0
        val year = obj.optInt("seasonYear", 0).takeIf { it > 1950 }?.toString() ?: "2024"
        val format = obj.optString("format", "TV")
        val mediaType = if (format.equals("MOVIE", true)) MediaType.MOVIE else MediaType.SERIES
        val rawDesc = obj.optString("description", "")
            .replace(Regex("<[^>]*>"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val genresArr = obj.optJSONArray("genres")
        val genres = buildList {
            add("Anime")
            if (genresArr != null) {
                for (g in 0 until genresArr.length()) {
                    val gStr = genresArr.optString(g).trim()
                    if (gStr.isNotBlank() && !gStr.equals("Anime", true)) add(gStr)
                }
            }
        }
        val audioProfile = AudioLanguageResolver.resolve(
            title = title,
            rawLanguage = "Japanese",
            rawCountry = "Japan",
            genres = genres,
            isAnimeCatalogContext = true
        )
        return MediaItem(
            id = "anilist_$id",
            imdbId = null,
            tmdbId = null, // Strict ID isolation: aniListId is metadata-only, never TMDB ID!
            aniListId = id.toString(),
            title = title,
            overview = rawDesc.ifBlank { "$title · Anime (${genres.joinToString(", ")})" },
            posterUrl = poster,
            backdropUrl = banner,
            releaseYear = year,
            rating = rating,
            mediaType = mediaType,
            genres = genres,
            runtimeMinutes = obj.optInt("duration", 24).takeIf { it > 0 } ?: 24,
            seasonCount = 1,
            originalLanguage = audioProfile.originalLanguage,
            isHindiDubbed = audioProfile.isHindiDubbed,
            audioBadge = audioProfile.audioBadge,
            attributionNote = "Anime metadata via AniList GraphQL"
        )
    }

    // -------------------------------------------------------------------------
    // 5. INTERNET ARCHIVE ADVANCED SEARCH & METADATA APIs
    // -------------------------------------------------------------------------

    suspend fun searchInternetArchiveFeatureFilms(
        query: String = "",
        rows: Int = 12
    ): List<ArchiveMovieStream> = withContext(Dispatchers.IO) {
        runCatching {
            val qClause = if (query.isBlank()) {
                "collection:feature_films AND mediatype:movies"
            } else {
                "collection:feature_films AND mediatype:movies AND title:(${query.trim()})"
            }
            val encQ = URLEncoder.encode(qClause, "UTF-8")
            val url = "$ARCHIVE_ADVANCED_SEARCH_URL?q=$encQ&fl[]=identifier,title,year,description&sort[]=downloads+desc&rows=${rows.coerceIn(1, 30)}&page=1&output=json"
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val docs = JSONObject(resp.body?.string().orEmpty())
                    .optJSONObject("response")
                    ?.optJSONArray("docs")
                    ?: JSONArray()
                buildList {
                    for (i in 0 until docs.length()) {
                        val doc = docs.optJSONObject(i) ?: continue
                        val identifier = doc.optString("identifier").trim()
                        val title = doc.optString("title").trim()
                        if (identifier.isBlank() || title.isBlank()) continue
                        val year = doc.optString("year").take(4).ifBlank { "Classic" }
                        val desc = doc.optString("description")
                            .replace(Regex("<[^>]*>"), " ")
                            .replace(Regex("\\s+"), " ")
                            .trim()
                        add(
                            ArchiveMovieStream(
                                identifier = identifier,
                                title = title,
                                year = year,
                                description = desc.ifBlank { "Classic feature film from Internet Archive ($year)" },
                                posterUrl = "https://archive.org/services/img/$identifier",
                                directMp4Url = null
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Calls https://archive.org/metadata/{identifier} to resolve a real, direct `.mp4`
     * stream URL for that EXACT Internet Archive item only.
     */
    suspend fun resolveInternetArchiveDirectMp4(identifier: String): String? =
        withContext(Dispatchers.IO) {
            val cleanId = identifier.trim().removePrefix("archive_")
            if (cleanId.isBlank()) return@withContext null
            runCatching {
                val url = "$ARCHIVE_METADATA_BASE_URL/$cleanId"
                val req = Request.Builder()
                    .url(url)
                    .header("Accept", "application/json")
                    .header("User-Agent", USER_AGENT)
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val root = JSONObject(resp.body?.string().orEmpty())
                    val files = root.optJSONArray("files") ?: return@use null
                    var bestMp4Name: String? = null
                    var bestSize = 0L
                    for (i in 0 until files.length()) {
                        val f = files.optJSONObject(i) ?: continue
                        val name = f.optString("name").trim()
                        val format = f.optString("format").lowercase()
                        if (name.endsWith(".mp4", ignoreCase = true) &&
                            !name.contains("sample", ignoreCase = true) &&
                            (format.contains("mpeg4") || format.contains("h.264") || format.contains("mp4"))
                        ) {
                            val size = f.optLong("size", 0L)
                            if (bestMp4Name == null || (size in 5_000_000L..1_800_000_000L && size > bestSize)) {
                                bestMp4Name = name
                                bestSize = size
                            }
                        }
                    }
                    bestMp4Name?.let { fileName ->
                        val encodedFile = URLEncoder.encode(fileName, "UTF-8").replace("+", "%20")
                        "https://archive.org/download/$cleanId/$encodedFile"
                    }
                }
            }.getOrNull()
        }

    // -------------------------------------------------------------------------
    // 6. PEERTUBE REST API (https://docs.joinpeertube.org/api-rest-reference.html)
    // -------------------------------------------------------------------------

    suspend fun searchPeerTubeVideos(query: String, count: Int = 8): List<MediaItem> =
        withContext(Dispatchers.IO) {
            val clean = query.trim()
            if (clean.isBlank()) return@withContext emptyList()
            runCatching {
                val enc = URLEncoder.encode(clean, "UTF-8")
                val url = "$PEERTUBE_SEARCH_API_URL?search=$enc&count=${count.coerceIn(1, 20)}&nsfw=false"
                val req = Request.Builder()
                    .url(url)
                    .header("Accept", "application/json")
                    .header("User-Agent", USER_AGENT)
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val data = JSONObject(resp.body?.string().orEmpty()).optJSONArray("data") ?: JSONArray()
                    buildList {
                        for (i in 0 until data.length()) {
                            val obj = data.optJSONObject(i) ?: continue
                            val uuid = obj.optString("uuid").ifBlank { obj.optString("shortUUID") }
                            val name = obj.optString("name").trim()
                            if (uuid.isBlank() || name.isBlank()) continue
                            val embedUrl = obj.optString("embedUrl").takeIf { it.startsWith("http") }
                            val thumb = obj.optString("thumbnailUrl").takeIf { it.startsWith("http") }
                                ?: obj.optString("previewUrl").takeIf { it.startsWith("http") }
                                ?: continue
                            val durationSec = obj.optInt("duration", 0)
                            val year = obj.optString("publishedAt").take(4).ifBlank { "2024" }
                            add(
                                MediaItem(
                                    id = "peertube_$uuid",
                                    title = name,
                                    overview = obj.optString("description").orEmpty().trim()
                                        .ifBlank { "$name · PeerTube Open Stream" },
                                    posterUrl = thumb,
                                    backdropUrl = thumb,
                                    releaseYear = year,
                                    rating = 7.8,
                                    mediaType = MediaType.MOVIE,
                                    genres = listOf("Open Video", "Indie"),
                                    runtimeMinutes = (durationSec / 60).coerceAtLeast(1),
                                    originalLanguage = "English",
                                    isHindiDubbed = false,
                                    audioBadge = "ORIGINAL",
                                    previewStreamUrl = embedUrl
                                )
                            )
                        }
                    }
                }
            }.getOrDefault(emptyList())
        }

    // -------------------------------------------------------------------------
    // 7. OMDB API (https://www.omdbapi.com/)
    // -------------------------------------------------------------------------

    suspend fun fetchOmdbMetadataByImdb(imdbId: String): JSONObject? = withContext(Dispatchers.IO) {
        val key = omdbApiKey ?: return@withContext null
        val clean = imdbId.trim()
        if (!clean.startsWith("tt")) return@withContext null
        runCatching {
            val url = "$OMDB_BASE_URL/?i=$clean&plot=full&apikey=$key"
            val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val json = JSONObject(resp.body?.string().orEmpty())
                if (json.optString("Response").equals("True", true)) json else null
            }
        }.getOrNull()
    }

    // -------------------------------------------------------------------------
    // 8. OPENSUBTITLES API v1 (https://api.opensubtitles.com/api/v1)
    //    Hindi subtitle priority -> English fallback, local caching, quota tracking
    // -------------------------------------------------------------------------

    suspend fun searchSubtitles(
        imdbId: String? = null,
        title: String? = null,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        languages: String = "hi,en"
    ): OpenSubtitleSearchResult = withContext(Dispatchers.IO) {
        val numericImdb = imdbId.orEmpty().trim().removePrefix("tt").filter { it.isDigit() }
        val cleanTitle = title.orEmpty().trim()
        if (numericImdb.isBlank() && cleanTitle.isBlank()) {
            return@withContext OpenSubtitleSearchResult(statusMessage = "No title or IMDb ID for subtitles")
        }

        val cacheKey = "${numericImdb}_${cleanTitle.lowercase()}_${seasonNumber}_${episodeNumber}_$languages"
        val now = System.currentTimeMillis()
        subtitleSearchCache[cacheKey]?.takeIf { it.expiresAtMs > now }?.let { return@withContext it.value }

        val key = openSubtitlesApiKey
            ?: return@withContext OpenSubtitleSearchResult(
                statusMessage = "Configure OPENSUBTITLES_API_KEY in Secrets for live subtitle downloads (free quota).",
                httpCode = 403
            )

        if (isInCooldown("opensubtitles")) {
            return@withContext OpenSubtitleSearchResult(
                statusMessage = "OpenSubtitles rate limit active. Retrying shortly.",
                httpCode = 429
            )
        }

        runCatching {
            val queryParams = buildList {
                if (numericImdb.isNotBlank()) add("imdb_id=$numericImdb")
                else add("query=${URLEncoder.encode(cleanTitle, "UTF-8")}")
                if (seasonNumber > 0) add("season_number=$seasonNumber")
                if (episodeNumber > 0) add("episode_number=$episodeNumber")
                add("languages=$languages")
            }.joinToString("&")

            val url = "$OPENSUBTITLES_BASE_URL/subtitles?$queryParams"
            val req = Request.Builder()
                .url(url)
                .header("Api-Key", key)
                .header("User-Agent", OPENSUBTITLES_USER_AGENT)
                .header("Accept", "application/json")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                when (resp.code) {
                    429 -> {
                        recordCooldown("opensubtitles", resp.header("Retry-After"), fallbackSeconds = 45L)
                        OpenSubtitleSearchResult(
                            statusMessage = "OpenSubtitles rate limit (429). Please wait before retrying.",
                            httpCode = 429
                        )
                    }
                    401, 403 -> OpenSubtitleSearchResult(
                        statusMessage = "OpenSubtitles API key missing or unauthorized (${resp.code}).",
                        httpCode = resp.code
                    )
                    406 -> OpenSubtitleSearchResult(
                        remainingDownloads = 0,
                        statusMessage = "OpenSubtitles free daily download quota reached (406).",
                        httpCode = 406
                    )
                    else -> {
                        if (!resp.isSuccessful) {
                            return@use OpenSubtitleSearchResult(
                                statusMessage = "OpenSubtitles HTTP ${resp.code}",
                                httpCode = resp.code
                            )
                        }
                        val parsed = parseOpenSubtitlesSearchJson(JSONObject(bodyStr))
                        val res = OpenSubtitleSearchResult(
                            candidates = parsed,
                            remainingDownloads = lastOpenSubtitlesRemainingQuota,
                            statusMessage = if (parsed.isEmpty()) "No Hindi/English subtitles found" else "Subtitles ready (Not Audio Dub)",
                            httpCode = resp.code
                        )
                        subtitleSearchCache[cacheKey] = CacheEntry(res, now + CACHE_TTL_MS)
                        res
                    }
                }
            }
        }.getOrElse { err ->
            OpenSubtitleSearchResult(statusMessage = err.message ?: "Subtitle lookup failed", httpCode = 0)
        }
    }

    fun parseOpenSubtitlesSearchJson(root: JSONObject): List<SubtitleCandidate> {
        val data = root.optJSONArray("data") ?: JSONArray()
        val parsed = buildList {
            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val attrs = item.optJSONObject("attributes") ?: continue
                val lang = attrs.optString("language", "en").lowercase()
                val release = attrs.optString("release").ifBlank { "OpenSubtitles Release" }
                val downloadCount = attrs.optInt("download_count", 0)
                val filesArr = attrs.optJSONArray("files") ?: JSONArray()
                val firstFile = filesArr.optJSONObject(0)
                val fileId = firstFile?.opt("file_id")?.toString()?.takeIf { it.isNotBlank() }
                    ?: item.optString("id", "$i")
                val fileName = firstFile?.optString("file_name").orEmpty()
                val fmt = when {
                    fileName.endsWith(".vtt", true) -> "vtt"
                    else -> "srt"
                }
                add(
                    SubtitleCandidate(
                        fileId = fileId,
                        languageCode = lang,
                        languageLabel = when (lang) {
                            "hi" -> "Hindi Subtitles"
                            "en" -> "English Subtitles"
                            else -> "${lang.uppercase()} Subtitles"
                        },
                        releaseName = release,
                        format = fmt,
                        downloadCount = downloadCount,
                        isAudioTrack = false // Explicit guard: never confuse subtitles with Hindi audio!
                    )
                )
            }
        }
        // Strict Hindi subtitle preference -> English fallback -> others by download count
        return parsed.sortedWith(
            compareBy<SubtitleCandidate> {
                when (it.languageCode.lowercase()) {
                    "hi" -> 0
                    "en" -> 1
                    else -> 2
                }
            }.thenByDescending { it.downloadCount }
        )
    }

    suspend fun downloadAndCacheSubtitle(
        context: Context,
        candidate: SubtitleCandidate
    ): SubtitleCandidate? = withContext(Dispatchers.IO) {
        val subtitlesDir = File(context.filesDir, "subtitles").apply { mkdirs() }
        val safeFileId = candidate.fileId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val ext = if (candidate.format.equals("vtt", true)) "vtt" else "srt"
        val cachedFile = File(subtitlesDir, "sub_${safeFileId}_${candidate.languageCode}.$ext")
        if (cachedFile.exists() && cachedFile.length() > 32L) {
            return@withContext candidate.copy(localFilePath = cachedFile.absolutePath, isAudioTrack = false)
        }

        val key = openSubtitlesApiKey ?: return@withContext null
        val numericFileId = candidate.fileId.toIntOrNull() ?: return@withContext null
        if (isInCooldown("opensubtitles")) return@withContext null

        runCatching {
            val payload = JSONObject().put("file_id", numericFileId).toString()
            val req = Request.Builder()
                .url("$OPENSUBTITLES_BASE_URL/download")
                .header("Api-Key", key)
                .header("User-Agent", OPENSUBTITLES_USER_AGENT)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            val downloadLink = httpClient.newCall(req).execute().use { resp ->
                if (resp.code == 429) {
                    recordCooldown("opensubtitles", resp.header("Retry-After"), fallbackSeconds = 60L)
                    return@use null
                }
                if (resp.code == 406) {
                    lastOpenSubtitlesRemainingQuota = 0
                    return@use null
                }
                if (!resp.isSuccessful) return@use null
                val json = JSONObject(resp.body?.string().orEmpty())
                if (json.has("remaining")) {
                    lastOpenSubtitlesRemainingQuota = json.optInt("remaining", 0)
                }
                json.optString("link").takeIf { it.startsWith("http") }
            } ?: return@withContext null

            val fileReq = Request.Builder().url(downloadLink).header("User-Agent", OPENSUBTITLES_USER_AGENT).build()
            httpClient.newCall(fileReq).execute().use { dlResp ->
                if (!dlResp.isSuccessful) return@use null
                val content = dlResp.body?.bytes() ?: return@use null
                cachedFile.writeBytes(content)
                candidate.copy(localFilePath = cachedFile.absolutePath, isAudioTrack = false)
            }
        }.getOrNull()
    }

    // -------------------------------------------------------------------------
    // 9. OPTIONAL WATCHMODE API (https://api.watchmode.com/v1)
    //    Disabled by default until user enables & free-plan India coverage verified
    // -------------------------------------------------------------------------

    suspend fun fetchWatchmodeOffers(
        imdbId: String,
        enabled: Boolean,
        region: String = "IN"
    ): List<OttOffer> = withContext(Dispatchers.IO) {
        if (!enabled) return@withContext emptyList()
        val wmKey = watchmodeApiKey ?: return@withContext emptyList()
        val clean = imdbId.trim()
        if (!clean.startsWith("tt") || isInCooldown("watchmode")) return@withContext emptyList()

        runCatching {
            val url = "$WATCHMODE_BASE_URL/title/$clean/sources/?apiKey=$wmKey&regions=${region.uppercase()}"
            val req = Request.Builder().url(url).header("Accept", "application/json").build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.code == 429) {
                    recordCooldown("watchmode", resp.header("Retry-After"))
                    return@use emptyList()
                }
                if (!resp.isSuccessful) return@use emptyList()
                val arr = JSONArray(resp.body?.string().orEmpty())
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val name = obj.optString("name").trim()
                        if (name.isBlank()) continue
                        add(
                            OttOffer(
                                sourceId = obj.opt("source_id")?.toString() ?: "$i",
                                sourceName = name,
                                type = obj.optString("type", "sub"),
                                region = obj.optString("region", region.uppercase()),
                                webUrl = obj.optString("web_url").takeIf { it.startsWith("http") }.orEmpty()
                            )
                        )
                    }
                }.distinctBy { "${it.sourceName.lowercase()}_${it.region}" }
            }
        }.getOrDefault(emptyList())
    }

    // -------------------------------------------------------------------------
    // 10. YOUTUBE DATA API v3 & VIMEO API
    // -------------------------------------------------------------------------

    suspend fun searchYouTubeTrailersOrMovies(query: String, maxResults: Int = 5): List<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            val key = youtubeApiKey ?: return@withContext emptyList()
            val clean = query.trim()
            if (clean.isBlank()) return@withContext emptyList()
            runCatching {
                val enc = URLEncoder.encode(clean, "UTF-8")
                val url = "$YOUTUBE_DATA_API_BASE_URL/search?part=snippet&type=video&videoEmbeddable=true&maxResults=${maxResults.coerceIn(1, 10)}&q=$enc&key=$key"
                val req = Request.Builder().url(url).header("Accept", "application/json").build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val items = JSONObject(resp.body?.string().orEmpty()).optJSONArray("items") ?: JSONArray()
                    buildList {
                        for (i in 0 until items.length()) {
                            val item = items.optJSONObject(i) ?: continue
                            val videoId = item.optJSONObject("id")?.optString("videoId").orEmpty().trim()
                            val title = item.optJSONObject("snippet")?.optString("title").orEmpty().trim()
                            if (videoId.isNotBlank()) {
                                add(videoId to title.ifBlank { "YouTube Stream" })
                            }
                        }
                    }
                }
            }.getOrDefault(emptyList())
        }

    suspend fun fetchVimeoVideoMetadata(videoId: String): JSONObject? =
        withContext(Dispatchers.IO) {
            val cleanId = extractVimeoVideoId(videoId)
            if (cleanId.isBlank()) return@withContext null
            val token = vimeoAccessToken
            runCatching {
                val url = if (token != null) {
                    "$VIMEO_API_BASE_URL/videos/$cleanId"
                } else {
                    "https://vimeo.com/api/oembed.json?url=https://vimeo.com/$cleanId"
                }
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("Accept", "application/json")
                    .header("User-Agent", USER_AGENT)
                if (token != null) {
                    reqBuilder.header("Authorization", "Bearer $token")
                }
                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    JSONObject(resp.body?.string().orEmpty())
                }
            }.getOrNull()
        }

    private fun upgradeHttps(url: String): String =
        if (url.startsWith("http://")) url.replaceFirst("http://", "https://") else url

    companion object {
        const val USER_AGENT = "LUMTV/1.0 (https://lumtv.app; Android)"
        const val OPENSUBTITLES_USER_AGENT = "LUMTV v1.0"
        const val TMDB_ATTRIBUTION = "This product uses the TMDB API but is not endorsed or certified by TMDB."
        const val TVMAZE_ATTRIBUTION = "Metadata © TVmaze (CC BY-SA)"
        private const val CACHE_TTL_MS = 5L * 60_000L

        const val NXSHA_BASE_URL = "https://nxsha.space"
        const val OLLYEMBED_BASE_URL = "https://ollyembed.pages.dev"
        const val SCREENSCAPE_EMBED_URL = "https://nxsha.screenscape.me/embed"
        const val TMDB_BASE_URL = "https://api.themoviedb.org/3"
        const val TVMAZE_BASE_URL = "https://api.tvmaze.com"
        const val OMDB_BASE_URL = "https://www.omdbapi.com"
        const val ANILIST_GRAPHQL_URL = "https://graphql.anilist.co"
        const val WATCHMODE_BASE_URL = "https://api.watchmode.com/v1"
        const val OPENSUBTITLES_BASE_URL = "https://api.opensubtitles.com/api/v1"
        const val YOUTUBE_DATA_API_BASE_URL = "https://www.googleapis.com/youtube/v3"
        const val YOUTUBE_EMBED_BASE_URL = "https://www.youtube.com/embed"
        const val ARCHIVE_METADATA_BASE_URL = "https://archive.org/metadata"
        const val ARCHIVE_ADVANCED_SEARCH_URL = "https://archive.org/advancedsearch.php"
        const val PEERTUBE_SEARCH_API_URL = "https://sepiasearch.org/api/v1/search/videos"
        const val VIMEO_API_BASE_URL = "https://api.vimeo.com"
        const val VIMEO_PLAYER_EMBED_BASE_URL = "https://player.vimeo.com/video"

        fun parseExplicitTmdbId(rawQuery: String): String? {
            val clean = rawQuery.trim()
            if (clean.startsWith("tmdb:", ignoreCase = true) || clean.startsWith("tmdb_", ignoreCase = true)) {
                return clean.substringAfter(":").substringAfter("_").filter { it.isDigit() }.takeIf { it.isNotBlank() }
            }
            if (clean.all { it.isDigit() } && clean.length in 2..9) {
                return clean
            }
            return null
        }

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        fun extractYouTubeVideoId(rawIdOrUrl: String?): String {
            val clean = rawIdOrUrl?.trim().orEmpty()
            if (clean.isBlank()) return ""
            if (clean.startsWith("yt_", ignoreCase = true)) {
                return clean.substringAfter("_").trim()
            }
            if (clean.contains("youtube.com/embed/", ignoreCase = true)) {
                return clean.substringAfter("youtube.com/embed/").substringBefore("?").substringBefore("&").substringBefore("/").trim()
            }
            if (clean.contains("youtube.com/watch", ignoreCase = true)) {
                val match = Regex("[?&]v=([a-zA-Z0-9_-]{6,})").find(clean)?.groupValues?.getOrNull(1)
                if (!match.isNullOrBlank()) return match
            }
            if (clean.contains("youtu.be/", ignoreCase = true)) {
                return clean.substringAfter("youtu.be/").substringBefore("?").substringBefore("&").substringBefore("/").trim()
            }
            return ""
        }

        fun extractVimeoVideoId(rawIdOrUrl: String?): String {
            val clean = rawIdOrUrl?.trim().orEmpty()
            if (clean.isBlank()) return ""
            if (clean.startsWith("vimeo_", ignoreCase = true)) {
                return clean.substringAfter("_").filter { it.isDigit() }
            }
            if (clean.contains("player.vimeo.com/video/", ignoreCase = true)) {
                return clean.substringAfter("player.vimeo.com/video/").substringBefore("?").substringBefore("/").filter { it.isDigit() }
            }
            if (clean.contains("vimeo.com/", ignoreCase = true)) {
                return clean.substringAfterLast("vimeo.com/").substringBefore("?").substringBefore("/").filter { it.isDigit() }
            }
            return ""
        }
    }
}
