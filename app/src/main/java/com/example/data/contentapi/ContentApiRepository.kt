package com.example.data.contentapi

import android.util.Log
import com.example.core.AppError
import com.example.core.AppErrorException
import com.example.core.toAppError
import com.example.model.MediaItem
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Response
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Thread-safe repository in `com.example.data.contentapi` that orchestrates all verified
 * `wefeed-h5api-bff` Content API routes, enforces per-route timeouts, manages primary-to-secondary
 * playback/caption failover, captures & replays session JWT cookies/tokens for `/subject/search`
 * and `/subject/play`, caches responses with controlled TTL, and maps transport/HTTP/envelope
 * errors into typed [AppError] instances completely separated from the UI layer.
 *
 * Orchestrated routes:
 * - `/app/get-latest-app-pkgs`
 * - `/subject/trending`
 * - `/subject/everyone-search`
 * - `/subject/search-suggest`
 * - `/subject/search`
 * - `/detail`
 * - `/subject/detail-rec`
 * - `/subject/play` (primary host with automatic secondary failover on network/timeout/5xx)
 * - `/subject/caption` (primary host with automatic secondary failover on network/timeout/5xx)
 */
class ContentApiRepository(
    private val customService: ContentApiService? = null,
    private val customSecondaryService: ContentApiService? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val routeTimeoutOverridesMs: Map<String, Long> = emptyMap()
) {
    data class ContentIdentity(
        val subjectId: String,
        val detailPath: String?,
        val dubs: List<Pair<String, String>>,
        val dubDetailPaths: Map<String, String> = emptyMap(),
        val detailHydrated: Boolean = false
    )

    private data class TimedEntry<T>(val value: T, val savedAtMs: Long)

    @Volatile
    private var sessionToken: String? = null

    private val moshi: Moshi by lazy {
        Moshi.Builder()
            .add(KotlinJsonAdapterFactory())
            .build()
    }

    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(ContentApiConfig.IPV4_FIRST_DNS)
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor { chain ->
                val original = chain.request()
                val reqBuilder = original.newBuilder()
                ContentApiConfig.requestHeaders().forEach { (k, v) ->
                    reqBuilder.header(k, v)
                }
                // Attach exact Referer for /subject/play and /subject/caption when detailPath is present
                val detailPathParam = original.url.queryParameter("detailPath")
                if (!detailPathParam.isNullOrBlank()) {
                    reqBuilder.header("Referer", ContentApiConfig.refererForDetailPath(detailPathParam))
                }
                val activeToken = sessionToken
                if (!activeToken.isNullOrBlank()) {
                    reqBuilder.header("Cookie", "token=$activeToken")
                    reqBuilder.header("Authorization", "Bearer $activeToken")
                    reqBuilder.header("token", activeToken)
                }
                val response = chain.proceed(reqBuilder.build())
                captureSessionTokenFromResponse(response)
                response
            }
            .build()
    }

    private fun captureSessionTokenFromResponse(response: Response) {
        val setCookies = response.headers("Set-Cookie")
        for (cookie in setCookies) {
            val match = COOKIE_TOKEN_REGEX.find(cookie)
            val candidate = match?.groupValues?.getOrNull(1)?.trim()
            if (!candidate.isNullOrBlank()) {
                sessionToken = candidate
                return
            }
        }
        val xUser = response.header("x-user")
        if (!xUser.isNullOrBlank()) {
            val match = X_USER_TOKEN_REGEX.find(xUser)
            val candidate = match?.groupValues?.getOrNull(1)?.trim()
            if (!candidate.isNullOrBlank()) {
                sessionToken = candidate
            }
        }
    }

    private suspend fun ensureSessionTokenIfLiveClient() {
        if (customService != null || !sessionToken.isNullOrBlank() || isRateLimited()) return
        for (api in listOf(primaryApi) + fallbackApis) {
            if (!sessionToken.isNullOrBlank()) break
            runCatching {
                withTimeout(3_000L) {
                    api.getLatestAppPackages(appName = "moviebox")
                }
            }
            if (sessionToken.isNullOrBlank()) {
                runCatching {
                    withTimeout(3_500L) {
                        api.getTrending(page = 1, perPage = 2)
                    }
                }
            }
        }
    }

    private val primaryApi: ContentApiService by lazy {
        customService ?: Retrofit.Builder()
            .baseUrl(ContentApiConfig.PRIMARY_BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(ContentApiService::class.java)
    }

    private val fallbackApis: List<ContentApiService> by lazy {
        when {
            customSecondaryService != null -> listOf(customSecondaryService)
            customService != null -> emptyList()
            else -> ContentApiConfig.FALLBACK_BASE_URLS.map { url ->
                Retrofit.Builder()
                    .baseUrl(url)
                    .client(okHttpClient)
                    .addConverterFactory(MoshiConverterFactory.create(moshi))
                    .build()
                    .create(ContentApiService::class.java)
            }
        }
    }

    private val secondaryApi: ContentApiService? by lazy {
        fallbackApis.firstOrNull()
    }

    @Volatile
    private var rateLimitedUntilMs: Long = 0L

    @Volatile
    private var trendingCache: TimedEntry<List<MediaItem>>? = null

    @Volatile
    private var popularTermsCache: TimedEntry<List<String>>? = null

    @Volatile
    private var hotSubjectsCache: TimedEntry<List<MediaItem>>? = null

    private val detailCache = ConcurrentHashMap<String, TimedEntry<SubjectDetailDataDto>>()
    private val recCache = ConcurrentHashMap<String, TimedEntry<List<MediaItem>>>()
    private val playCache = ConcurrentHashMap<String, TimedEntry<PlayDataDto>>()
    private val captionCache = ConcurrentHashMap<String, TimedEntry<List<CaptionItemDto>>>()
    private val titleIndex = ConcurrentHashMap<String, ContentIdentity>()
    private val subjectIdIndex = ConcurrentHashMap<String, ContentIdentity>()
    private val routeErrors = ConcurrentHashMap<String, AppError>()

    fun lastErrorForRoute(routeTag: String): AppError? = routeErrors[routeTag]

    fun invalidatePlayCache(subjectId: String? = null) {
        if (subjectId.isNullOrBlank()) {
            playCache.clear()
        } else {
            val clean = subjectId.trim()
            val keysToRemove = playCache.keys().toList().filter { it.startsWith("${clean}_") }
            keysToRemove.forEach { playCache.remove(it) }
        }
    }

    fun clearCaches() {
        trendingCache = null
        popularTermsCache = null
        hotSubjectsCache = null
        detailCache.clear()
        recCache.clear()
        playCache.clear()
        captionCache.clear()
        routeErrors.clear()
    }

    fun lookupIdentity(media: MediaItem): ContentIdentity? {
        val explicitSid = media.contentApiSubjectId?.takeIf { it.isNotBlank() }
        val bySid = explicitSid?.let { subjectIdIndex[it] }
        val typedKey = "${media.mediaType.wireValue}|${normalizeTitleKey(media.title)}"
        val baseTypedKey = "${media.mediaType.wireValue}|${normalizeBaseTitleKey(media.title)}"
        val byTyped = titleIndex[typedKey]
        val byBaseTyped = titleIndex[baseTypedKey]
        val byAny = titleIndex["any|${normalizeTitleKey(media.title)}"]
        val byAnyBase = titleIndex["any|${normalizeBaseTitleKey(media.title)}"]

        val candidates = listOfNotNull(bySid, byTyped, byBaseTyped, byAny, byAnyBase)
        val indexed = candidates.firstOrNull()

        if (explicitSid != null || indexed != null) {
            val primarySid = explicitSid ?: indexed!!.subjectId
            val mergedDubs = buildList {
                addAll(media.contentApiDubs)
                candidates.forEach { cand ->
                    cand.dubs.forEach { pair ->
                        if (none { it.second == pair.second }) {
                            add(pair)
                        }
                    }
                }
            }
            val resolvedDetailPath = media.contentApiDetailPath
                ?: bySid?.detailPath
                ?: indexed?.dubDetailPaths?.get(primarySid)
                ?: indexed?.detailPath
            val mergedPaths = buildMap {
                candidates.forEach { cand -> putAll(cand.dubDetailPaths) }
                if (!resolvedDetailPath.isNullOrBlank()) {
                    put(primarySid, resolvedDetailPath)
                }
            }
            return ContentIdentity(
                subjectId = primarySid,
                detailPath = resolvedDetailPath,
                dubs = mergedDubs,
                dubDetailPaths = mergedPaths,
                detailHydrated = candidates.any { it.detailHydrated }
            )
        }
        return null
    }

    fun enrichMediaItem(media: MediaItem): MediaItem {
        val identity = lookupIdentity(media) ?: return media
        val mergedDubs = buildList {
            addAll(media.contentApiDubs)
            identity.dubs.forEach { pair ->
                if (none { it.second == pair.second }) add(pair)
            }
        }
        val hasHindi = media.isHindiDubbed ||
            mergedDubs.any { it.first.equals("hi", ignoreCase = true) } ||
            extractExplicitTitleLanguageCode(media.title) == "hi"
        val updatedSpoken = buildList {
            addAll(media.spokenLanguages)
            if (hasHindi && none { it.equals("Hindi", ignoreCase = true) }) add("Hindi")
        }
        val updatedBadge = when {
            hasHindi && !media.audioBadge.contains("HINDI", ignoreCase = true) -> {
                if (media.audioBadge.isBlank() || media.audioBadge.equals("ORIGINAL", ignoreCase = true)) {
                    "HINDI"
                } else {
                    "HINDI / ${media.audioBadge}"
                }
            }
            else -> media.audioBadge
        }
        return media.copy(
            contentApiSubjectId = media.contentApiSubjectId?.takeIf { it.isNotBlank() } ?: identity.subjectId,
            contentApiDetailPath = media.contentApiDetailPath ?: identity.detailPath,
            contentApiDubs = mergedDubs,
            isHindiDubbed = hasHindi,
            spokenLanguages = updatedSpoken,
            audioBadge = updatedBadge
        )
    }

    fun indexItems(items: List<MediaItem>) {
        items.forEach { item ->
            if (isNonFeatureClipTitle(item.title)) return@forEach
            val sid = item.contentApiSubjectId?.takeIf { it.isNotBlank() } ?: return@forEach
            val keyTitle = normalizeTitleKey(item.title)
            val baseKeyTitle = normalizeBaseTitleKey(item.title)
            val explicitLang = extractExplicitTitleLanguageCode(item.title)
                ?: ContentApiMapper.mapDubLanguageToCode(item.originalLanguage, null).takeIf { it.isNotBlank() }

            val keysToUpdate = buildList {
                if (keyTitle.isNotBlank()) {
                    add("${item.mediaType.wireValue}|$keyTitle")
                    add("any|$keyTitle")
                }
                if (baseKeyTitle.isNotBlank() && baseKeyTitle != keyTitle) {
                    add("${item.mediaType.wireValue}|$baseKeyTitle")
                    add("any|$baseKeyTitle")
                }
            }

            val itemDetailPath = item.contentApiDetailPath?.takeIf { it.isNotBlank() }
            keysToUpdate.forEach { key ->
                val existing = titleIndex[key]
                if (existing == null) {
                    val initialDubs = buildList {
                        addAll(item.contentApiDubs)
                        if (!explicitLang.isNullOrBlank() && none { it.second == sid }) {
                            add(explicitLang to sid)
                        }
                    }
                    val paths = if (itemDetailPath != null) mapOf(sid to itemDetailPath) else emptyMap()
                    val created = ContentIdentity(
                        subjectId = sid,
                        detailPath = itemDetailPath,
                        dubs = initialDubs,
                        dubDetailPaths = paths
                    )
                    titleIndex[key] = created
                    subjectIdIndex.putIfAbsent(sid, created)
                } else {
                    val combinedDubs = buildList {
                        addAll(existing.dubs)
                        item.contentApiDubs.forEach { pair ->
                            if (none { it.second == pair.second }) add(pair)
                        }
                        if (!explicitLang.isNullOrBlank() && none { it.second == sid }) {
                            add(explicitLang to sid)
                        }
                    }
                    val combinedPaths = buildMap {
                        putAll(existing.dubDetailPaths)
                        if (itemDetailPath != null) put(sid, itemDetailPath)
                    }
                    val updated = existing.copy(
                        detailPath = existing.detailPath ?: itemDetailPath,
                        dubs = combinedDubs,
                        dubDetailPaths = combinedPaths
                    )
                    titleIndex[key] = updated
                    subjectIdIndex[existing.subjectId] = updated
                    subjectIdIndex[sid] = updated.copy(
                        subjectId = sid,
                        detailPath = itemDetailPath ?: updated.detailPath
                    )
                }
            }
        }
    }

    // =========================================================================
    // Typed Result Orchestration Methods (with timeout & AppError mapping)
    // =========================================================================

    suspend fun fetchTrendingResult(
        page: Int = 1,
        perPage: Int = 20
    ): Result<List<MediaItem>> = withContext(ioDispatcher) {
        val now = System.currentTimeMillis()
        if (page == 1) {
            trendingCache?.takeIf { now - it.savedAtMs <= ContentApiConfig.CATALOGUE_CACHE_TTL_MS }?.let {
                return@withContext Result.success(it.value)
            }
        }
        if (isRateLimited(now)) {
            val cached = trendingCache?.value
            return@withContext if (!cached.isNullOrEmpty()) {
                Result.success(cached)
            } else {
                Result.failure(AppErrorException(AppError.Http(429, "Rate limited")))
            }
        }

        val result = orchestrateEnvelopeRequest(
            routeTag = ROUTE_TRENDING,
            timeoutMs = resolveTimeoutMs(ROUTE_TRENDING, TRENDING_TIMEOUT_MS),
            primaryCall = { primaryApi.getTrending(page = page, perPage = perPage) },
            fallbackCalls = fallbackApis.map { backup ->
                suspend { backup.getTrending(page = page, perPage = perPage) }
            },
            transform = { dto ->
                val raw = dto?.subjectList ?: dto?.subjects.orEmpty()
                raw.mapNotNull(ContentApiMapper::subjectToMediaItem)
            }
        )

        result.onSuccess { items ->
            if (items.isNotEmpty()) {
                indexItems(items)
                if (page == 1) {
                    trendingCache = TimedEntry(items, System.currentTimeMillis())
                }
            }
        }
        result
    }

    suspend fun fetchEveryoneSearchResult(): Result<List<String>> = withContext(ioDispatcher) {
        val now = System.currentTimeMillis()
        popularTermsCache?.takeIf { now - it.savedAtMs <= ContentApiConfig.CATALOGUE_CACHE_TTL_MS }?.let {
            return@withContext Result.success(it.value)
        }
        if (isRateLimited(now)) {
            val cached = popularTermsCache?.value
            return@withContext if (!cached.isNullOrEmpty()) {
                Result.success(cached)
            } else {
                Result.failure(AppErrorException(AppError.Http(429, "Rate limited")))
            }
        }

        val result = orchestrateEnvelopeRequest(
            routeTag = ROUTE_EVERYONE_SEARCH,
            timeoutMs = resolveTimeoutMs(ROUTE_EVERYONE_SEARCH, EVERYONE_SEARCH_TIMEOUT_MS),
            primaryCall = { primaryApi.getEveryoneSearch() },
            fallbackCalls = fallbackApis.map { backup ->
                suspend { backup.getEveryoneSearch() }
            },
            transform = { data ->
                val hotItems = data?.hot.orEmpty().flatMap { it.items.orEmpty() }
                    .mapNotNull(ContentApiMapper::subjectToMediaItem)
                if (hotItems.isNotEmpty()) {
                    indexItems(hotItems)
                    hotSubjectsCache = TimedEntry(hotItems, System.currentTimeMillis())
                }

                data?.everyoneSearch.orEmpty()
                    .mapNotNull { it.title?.trim()?.takeIf { t -> t.isNotBlank() } }
                    .distinct()
            }
        )

        result.onSuccess { terms ->
            if (terms.isNotEmpty()) {
                popularTermsCache = TimedEntry(terms, System.currentTimeMillis())
            }
        }
        result
    }

    suspend fun getHotSearchSubjects(): List<MediaItem> = withContext(ioDispatcher) {
        val now = System.currentTimeMillis()
        hotSubjectsCache?.takeIf { now - it.savedAtMs <= ContentApiConfig.CATALOGUE_CACHE_TTL_MS }?.let {
            return@withContext it.value
        }
        fetchEveryoneSearchResult()
        hotSubjectsCache?.value.orEmpty()
    }

    suspend fun fetchSearchSuggestResult(
        keyword: String,
        perPage: Int = 8
    ): Result<List<MediaItem>> = withContext(ioDispatcher) {
        val clean = keyword.trim()
        if (clean.length < 2) return@withContext Result.success(emptyList())
        if (isRateLimited()) {
            return@withContext Result.failure(AppErrorException(AppError.Http(429, "Rate limited")))
        }

        ensureSessionTokenIfLiveClient()
        val result = orchestrateEnvelopeRequest(
            routeTag = ROUTE_SEARCH_SUGGEST,
            timeoutMs = resolveTimeoutMs(ROUTE_SEARCH_SUGGEST, SEARCH_SUGGEST_TIMEOUT_MS),
            primaryCall = { primaryApi.searchSuggest(SearchSuggestRequestDto(keyword = clean, perPage = perPage)) },
            fallbackCalls = fallbackApis.map { backup ->
                suspend { backup.searchSuggest(SearchSuggestRequestDto(keyword = clean, perPage = perPage)) }
            },
            transform = { dto ->
                dto?.items.orEmpty().mapNotNull { suggest ->
                    suggest.subject?.let(ContentApiMapper::subjectToMediaItem)
                }
            }
        )

        result.onSuccess { items ->
            if (items.isNotEmpty()) indexItems(items)
        }
        result
    }

    suspend fun fetchSearchSubjectsResult(
        keyword: String,
        page: Int = 1,
        perPage: Int = 20,
        subjectType: Int = 0
    ): Result<List<MediaItem>> = withContext(ioDispatcher) {
        val clean = keyword.trim()
        if (clean.isBlank()) return@withContext Result.success(emptyList())
        if (isRateLimited()) {
            return@withContext Result.failure(AppErrorException(AppError.Http(429, "Rate limited")))
        }

        ensureSessionTokenIfLiveClient()
        val searchBody = SubjectSearchRequestDto(
            keyword = clean,
            page = page,
            perPage = perPage,
            subjectType = subjectType
        )
        var result = orchestrateEnvelopeRequest(
            routeTag = ROUTE_SEARCH,
            timeoutMs = resolveTimeoutMs(ROUTE_SEARCH, SEARCH_TIMEOUT_MS),
            primaryCall = { primaryApi.searchSubjects(searchBody) },
            fallbackCalls = fallbackApis.map { backup ->
                suspend { backup.searchSubjects(searchBody) }
            },
            transform = { dto ->
                val raw = dto?.items ?: dto?.subjectList ?: dto?.subjects.orEmpty()
                raw.mapNotNull(ContentApiMapper::subjectToMediaItem)
            }
        )

        // If live network token expired and returned Auth(400 invalid token), refresh token once and retry
        val err = (result.exceptionOrNull() as? AppErrorException)?.appError
        if (customService == null && err is AppError.Auth) {
            sessionToken = null
            ensureSessionTokenIfLiveClient()
            if (!sessionToken.isNullOrBlank()) {
                result = orchestrateEnvelopeRequest(
                    routeTag = ROUTE_SEARCH,
                    timeoutMs = resolveTimeoutMs(ROUTE_SEARCH, SEARCH_TIMEOUT_MS),
                    primaryCall = { primaryApi.searchSubjects(searchBody) },
                    fallbackCalls = fallbackApis.map { backup ->
                        suspend { backup.searchSubjects(searchBody) }
                    },
                    transform = { dto ->
                        val raw = dto?.items ?: dto?.subjectList ?: dto?.subjects.orEmpty()
                        raw.mapNotNull(ContentApiMapper::subjectToMediaItem)
                    }
                )
            }
        }

        result.onSuccess { items ->
            if (items.isNotEmpty()) indexItems(items)
        }
        result
    }

    suspend fun fetchSubjectDetailResult(
        detailPath: String?,
        subjectId: String? = null
    ): Result<SubjectDetailDataDto> = withContext(ioDispatcher) {
        val cleanPath = detailPath?.trim()?.takeIf { it.isNotBlank() }
        val cleanSid = subjectId?.trim()?.takeIf { it.isNotBlank() }
        if (cleanPath == null && cleanSid == null) {
            return@withContext Result.failure(AppErrorException(AppError.ContentNotFound("blank_detail_key")))
        }
        val cacheKey = cleanPath ?: cleanSid!!
        val now = System.currentTimeMillis()
        detailCache[cacheKey]?.takeIf { now - it.savedAtMs <= ContentApiConfig.CATALOGUE_CACHE_TTL_MS }?.let {
            return@withContext Result.success(it.value)
        }
        if (isRateLimited(now)) {
            return@withContext Result.failure(AppErrorException(AppError.Http(429, "Rate limited")))
        }

        ensureSessionTokenIfLiveClient()
        val result = orchestrateEnvelopeRequest(
            routeTag = ROUTE_DETAIL,
            timeoutMs = resolveTimeoutMs(ROUTE_DETAIL, DETAIL_REC_TIMEOUT_MS),
            primaryCall = {
                primaryApi.getSubjectDetail(detailPath = cleanPath, subjectId = cleanSid)
            },
            fallbackCalls = fallbackApis.map { backup ->
                suspend { backup.getSubjectDetail(detailPath = cleanPath, subjectId = cleanSid) }
            },
            transform = { dto ->
                dto ?: throw AppErrorException(AppError.Empty("Empty detail payload for $cacheKey"))
            }
        )

        result.onSuccess { data ->
            detailCache[cacheKey] = TimedEntry(data, System.currentTimeMillis())
            data.subject?.let { subj ->
                ContentApiMapper.subjectToMediaItem(subj)?.let { item ->
                    indexItems(listOf(item))
                }
                indexDetailSubjectDubs(subj)
            }
        }
        result
    }

    private fun indexDetailSubjectDubs(subject: ContentSubjectDto) {
        val primarySid = subject.subjectId?.trim()?.takeIf { it.isNotBlank() } ?: return
        val primaryPath = subject.detailPath?.trim()?.takeIf { it.isNotBlank() }
        val audioDubs = subject.dubs.orEmpty().filter(ContentApiMapper::isAudioDub)
        if (audioDubs.isEmpty() && primaryPath == null) return

        val dubPairs = mutableListOf<Pair<String, String>>()
        val dubPaths = mutableMapOf<String, String>()
        if (primaryPath != null) {
            dubPaths[primarySid] = primaryPath
        }

        audioDubs.forEach { dub ->
            val dSid = dub.subjectId?.trim()?.takeIf { it.isNotBlank() } ?: return@forEach
            val dPath = dub.detailPath?.trim()?.takeIf { it.isNotBlank() }
            if (dPath != null) {
                dubPaths[dSid] = dPath
            }
            val rawName = dub.lanName?.trim()?.takeUnless { it.equals("Original Audio", ignoreCase = true) }
            val raw = rawName?.ifBlank { dub.lanCode?.trim() } ?: dub.lanCode?.trim().orEmpty()
            val code = ContentApiMapper.mapDubLanguageToCode(raw, dub.lanCode)
            if (dubPairs.none { it.second == dSid }) {
                dubPairs.add(code to dSid)
            }
        }

        val existing = subjectIdIndex[primarySid]
        val mergedDubs = buildList {
            addAll(dubPairs)
            existing?.dubs?.forEach { pair ->
                if (none { it.second == pair.second }) add(pair)
            }
        }
        val mergedPaths = buildMap {
            existing?.dubDetailPaths?.let { putAll(it) }
            putAll(dubPaths)
        }
        val updatedIdentity = ContentIdentity(
            subjectId = primarySid,
            detailPath = primaryPath ?: existing?.detailPath,
            dubs = mergedDubs,
            dubDetailPaths = mergedPaths,
            detailHydrated = true
        )
        subjectIdIndex[primarySid] = updatedIdentity
        dubPaths.keys.forEach { dSid ->
            subjectIdIndex[dSid] = updatedIdentity.copy(
                subjectId = dSid,
                detailPath = dubPaths[dSid] ?: updatedIdentity.detailPath
            )
        }

        val title = subject.title?.trim().orEmpty()
        if (title.isNotBlank()) {
            val typeWire = if (subject.subjectType == 2) "series" else "movie"
            val norm = normalizeTitleKey(title)
            val baseNorm = normalizeBaseTitleKey(title)
            listOf("$typeWire|$norm", "any|$norm", "$typeWire|$baseNorm", "any|$baseNorm")
                .distinct()
                .forEach { key ->
                    if (norm.isNotBlank()) {
                        titleIndex[key] = updatedIdentity
                    }
                }
        }
    }

    suspend fun getSubjectDetail(
        detailPath: String?,
        subjectId: String? = null
    ): SubjectDetailDataDto? =
        fetchSubjectDetailResult(detailPath = detailPath, subjectId = subjectId).getOrNull()

    suspend fun fetchDetailRecommendationsResult(
        subjectId: String,
        page: Int = 1,
        perPage: Int = 12
    ): Result<List<MediaItem>> = withContext(ioDispatcher) {
        val cleanSid = subjectId.trim()
        if (cleanSid.isBlank()) {
            return@withContext Result.failure(AppErrorException(AppError.ContentNotFound("blank_subject_id")))
        }

        val cacheKey = "${cleanSid}_$page"
        val now = System.currentTimeMillis()
        recCache[cacheKey]?.takeIf { now - it.savedAtMs <= ContentApiConfig.REC_CACHE_TTL_MS }?.let {
            return@withContext Result.success(it.value)
        }
        if (isRateLimited(now)) {
            return@withContext Result.failure(AppErrorException(AppError.Http(429, "Rate limited")))
        }

        val result = orchestrateEnvelopeRequest(
            routeTag = ROUTE_DETAIL_REC,
            timeoutMs = resolveTimeoutMs(ROUTE_DETAIL_REC, DETAIL_REC_TIMEOUT_MS),
            primaryCall = { primaryApi.getDetailRecommendations(subjectId = cleanSid, page = page, perPage = perPage) },
            fallbackCalls = fallbackApis.map { backup ->
                suspend { backup.getDetailRecommendations(subjectId = cleanSid, page = page, perPage = perPage) }
            },
            transform = { dto ->
                val raw = dto?.items ?: dto?.subjects.orEmpty()
                raw.mapNotNull(ContentApiMapper::subjectToMediaItem)
            }
        )

        result.onSuccess { items ->
            if (items.isNotEmpty()) {
                indexItems(items)
                recCache[cacheKey] = TimedEntry(items, System.currentTimeMillis())
            }
        }
        result
    }

    suspend fun fetchPlayStreamsResult(
        subjectId: String,
        season: Int,
        episode: Int,
        detailPath: String? = null,
        forceRefresh: Boolean = false
    ): Result<PlayDataDto> = withContext(ioDispatcher) {
        val cleanSid = subjectId.trim()
        if (cleanSid.isBlank()) {
            return@withContext Result.failure(AppErrorException(AppError.ContentNotFound("blank_subject_id")))
        }

        val cacheKey = "${cleanSid}_s${season}_e$episode"
        val now = System.currentTimeMillis()
        if (forceRefresh) {
            playCache.remove(cacheKey)
        } else {
            playCache[cacheKey]?.takeIf { now - it.savedAtMs <= PLAY_CACHE_TTL_MS }?.let {
                return@withContext Result.success(it.value)
            }
        }
        if (isRateLimited(now)) {
            return@withContext Result.failure(AppErrorException(AppError.Http(429, "Rate limited")))
        }

        ensureSessionTokenIfLiveClient()
        val cleanPath = detailPath?.takeIf { it.isNotBlank() }
            ?: subjectIdIndex[cleanSid]?.dubDetailPaths?.get(cleanSid)
            ?: subjectIdIndex[cleanSid]?.detailPath
        val result = orchestrateEnvelopeRequest(
            routeTag = ROUTE_PLAY,
            timeoutMs = resolveTimeoutMs(ROUTE_PLAY, PLAY_TIMEOUT_MS),
            primaryCall = {
                primaryApi.getPlayStreams(
                    subjectId = cleanSid,
                    season = season,
                    episode = episode,
                    detailPath = cleanPath
                )
            },
            fallbackCalls = fallbackApis.map { backup ->
                suspend {
                    backup.getPlayStreams(
                        subjectId = cleanSid,
                        season = season,
                        episode = episode,
                        detailPath = cleanPath
                    )
                }
            },
            transform = { dto ->
                dto ?: throw AppErrorException(AppError.Empty("Empty play payload for $cleanSid"))
            }
        )

        result.onSuccess { data ->
            playCache[cacheKey] = TimedEntry(data, System.currentTimeMillis())
        }
        result
    }

    suspend fun fetchCaptionsResult(
        format: String,
        streamId: String,
        subjectId: String,
        detailPath: String? = null
    ): Result<List<CaptionItemDto>> = withContext(ioDispatcher) {
        val cleanSid = subjectId.trim()
        val cleanStreamId = streamId.trim()
        if (cleanSid.isBlank() || cleanStreamId.isBlank()) {
            return@withContext Result.success(emptyList())
        }

        val cacheKey = "${cleanSid}_$cleanStreamId"
        val now = System.currentTimeMillis()
        captionCache[cacheKey]?.takeIf { now - it.savedAtMs <= ContentApiConfig.REC_CACHE_TTL_MS }?.let {
            return@withContext Result.success(it.value)
        }
        if (isRateLimited(now)) {
            return@withContext Result.failure(AppErrorException(AppError.Http(429, "Rate limited")))
        }

        ensureSessionTokenIfLiveClient()
        val cleanFormat = format.ifBlank { "MP4" }
        val cleanPath = detailPath?.takeIf { it.isNotBlank() }
            ?: subjectIdIndex[cleanSid]?.dubDetailPaths?.get(cleanSid)
            ?: subjectIdIndex[cleanSid]?.detailPath
        val result = orchestrateEnvelopeRequest(
            routeTag = ROUTE_CAPTION,
            timeoutMs = resolveTimeoutMs(ROUTE_CAPTION, CAPTION_TIMEOUT_MS),
            primaryCall = {
                primaryApi.getCaptions(
                    format = cleanFormat,
                    streamId = cleanStreamId,
                    subjectId = cleanSid,
                    detailPath = cleanPath
                )
            },
            fallbackCalls = fallbackApis.map { backup ->
                suspend {
                    backup.getCaptions(
                        format = cleanFormat,
                        streamId = cleanStreamId,
                        subjectId = cleanSid,
                        detailPath = cleanPath
                    )
                }
            },
            transform = { dto ->
                buildList {
                    addAll(dto?.captions.orEmpty())
                    addAll(dto?.extCaptions.orEmpty())
                    addAll(dto?.subtitles.orEmpty())
                    addAll(dto?.subs.orEmpty())
                }
            }
        )

        result.onSuccess { list ->
            if (list.isNotEmpty()) {
                captionCache[cacheKey] = TimedEntry(list, System.currentTimeMillis())
            }
        }
        result
    }

    suspend fun fetchAppPackageConfigResult(
        appName: String
    ): Result<AppPackageConfigDataDto> = withContext(ioDispatcher) {
        val cleanApp = appName.trim()
        if (cleanApp.isBlank()) {
            return@withContext Result.failure(AppErrorException(AppError.Empty("blank_app_name")))
        }
        if (isRateLimited()) {
            return@withContext Result.failure(AppErrorException(AppError.Http(429, "Rate limited")))
        }
        orchestrateEnvelopeRequest(
            routeTag = ROUTE_APP_PKGS,
            timeoutMs = resolveTimeoutMs(ROUTE_APP_PKGS, EVERYONE_SEARCH_TIMEOUT_MS),
            primaryCall = { primaryApi.getLatestAppPackages(appName = cleanApp) },
            transform = { dto -> dto ?: AppPackageConfigDataDto(appName = cleanApp) }
        )
    }

    // =========================================================================
    // Convenience Methods (Null/Empty-Safe for Catalog & Provider Callers)
    // =========================================================================

    suspend fun getTrending(page: Int = 1, perPage: Int = 20): List<MediaItem> =
        fetchTrendingResult(page = page, perPage = perPage)
            .getOrElse { trendingCache?.value.orEmpty() }

    suspend fun getEveryoneSearchTerms(): List<String> =
        fetchEveryoneSearchResult()
            .getOrElse { popularTermsCache?.value.orEmpty() }

    suspend fun searchSuggest(keyword: String, perPage: Int = 8): List<MediaItem> =
        fetchSearchSuggestResult(keyword = keyword, perPage = perPage)
            .getOrDefault(emptyList())

    /**
     * Queries `/subject/search` with automatic session token capture/replay.
     */
    suspend fun searchSubjects(
        keyword: String,
        page: Int = 1,
        perPage: Int = 20,
        subjectType: Int = 0
    ): List<MediaItem> =
        fetchSearchSubjectsResult(
            keyword = keyword,
            page = page,
            perPage = perPage,
            subjectType = subjectType
        ).getOrDefault(emptyList())

    suspend fun getDetailRecommendations(
        subjectId: String,
        page: Int = 1,
        perPage: Int = 12
    ): List<MediaItem> =
        fetchDetailRecommendationsResult(subjectId = subjectId, page = page, perPage = perPage)
            .getOrDefault(emptyList())

    suspend fun getPlayStreams(
        subjectId: String,
        season: Int,
        episode: Int,
        detailPath: String? = null,
        forceRefresh: Boolean = false
    ): PlayDataDto? =
        fetchPlayStreamsResult(
            subjectId = subjectId,
            season = season,
            episode = episode,
            detailPath = detailPath,
            forceRefresh = forceRefresh
        ).getOrNull()

    suspend fun getCaptions(
        format: String,
        streamId: String,
        subjectId: String,
        detailPath: String? = null
    ): List<CaptionItemDto> =
        fetchCaptionsResult(
            format = format,
            streamId = streamId,
            subjectId = subjectId,
            detailPath = detailPath
        ).getOrDefault(emptyList())

    private suspend fun hydrateIdentityWithDetail(identity: ContentIdentity): ContentIdentity {
        if (customService != null || identity.detailHydrated || (identity.detailPath.isNullOrBlank() && identity.subjectId.isBlank())) {
            return identity
        }
        val detailDto = getSubjectDetail(detailPath = identity.detailPath, subjectId = identity.subjectId)
        val refreshed = subjectIdIndex[identity.subjectId]
        return if (refreshed != null) {
            val mergedDubs = buildList {
                addAll(refreshed.dubs)
                identity.dubs.forEach { pair ->
                    if (none { it.second == pair.second }) add(pair)
                }
            }
            refreshed.copy(dubs = mergedDubs, detailHydrated = true)
        } else if (detailDto?.subject != null) {
            indexDetailSubjectDubs(detailDto.subject)
            subjectIdIndex[identity.subjectId] ?: identity.copy(detailHydrated = true)
        } else {
            identity.copy(detailHydrated = true)
        }
    }

    /**
     * Resolves a Content API subject ID via index or live `/subject/search` + `/subject/search-suggest`,
     * and hydrates its `/detail` record so all multi-language dubs (`Hindi dub`, `Original Audio`, etc.)
     * and their respective `detailPath` values are available for `/subject/play`.
     *
     * Strictly filters out non-feature clips (`"TITLE TRACK"`, `"(Audio)"`, `"Lyric"`, `"Trailer"`)
     * and prevents sequel number collisions (`"Jawan"` vs `"Jawan 2"`).
     */
    suspend fun findBestSubjectByTitle(media: MediaItem): ContentIdentity? = coroutineScope {
        lookupIdentity(media)?.let { cachedIdentity ->
            return@coroutineScope hydrateIdentityWithDetail(cachedIdentity)
        }
        if (media.title.isBlank()) return@coroutineScope null

        val searchDeferred = async {
            if (customService != null) {
                emptyList()
            } else {
                searchSubjects(media.title, perPage = 12)
            }
        }
        val suggestDeferred = async {
            searchSuggest(media.title, perPage = 10)
        }
        val targetIsClip = isNonFeatureClipTitle(media.title)
        val allHits = (searchDeferred.await() + suggestDeferred.await())
            .distinctBy { it.contentApiSubjectId ?: it.mediaKey }
            .filter { cand -> targetIsClip || !isNonFeatureClipTitle(cand.title) }

        val normalizedTarget = normalizeTitleKey(media.title)
        val baseTarget = normalizeBaseTitleKey(media.title)

        val exactCandidates = allHits.filter { cand ->
            val candNorm = normalizeTitleKey(cand.title)
            val candBase = normalizeBaseTitleKey(cand.title)
            candNorm == normalizedTarget || (baseTarget.isNotBlank() && candBase == baseTarget)
        }

        val matchingCandidates = exactCandidates.ifEmpty {
            allHits.filter { cand ->
                val candBase = normalizeBaseTitleKey(cand.title)
                baseTarget.length >= 4 &&
                    (candBase.startsWith(baseTarget) || baseTarget.startsWith(candBase)) &&
                    !isSequelMismatch(baseTarget, candBase)
            }
        }

        val matched = matchingCandidates.firstOrNull { cand ->
            cand.mediaType == media.mediaType && normalizeTitleKey(cand.title) == normalizedTarget
        } ?: matchingCandidates.firstOrNull { cand ->
            cand.mediaType == media.mediaType && normalizeBaseTitleKey(cand.title) == baseTarget
        } ?: matchingCandidates.firstOrNull { cand ->
            cand.mediaType == media.mediaType
        } ?: matchingCandidates.firstOrNull()

        if (matched?.contentApiSubjectId != null) {
            val matchedBaseKey = normalizeBaseTitleKey(matched.title)
            val sameBaseCandidates = matchingCandidates.filter { cand ->
                normalizeBaseTitleKey(cand.title) == matchedBaseKey
            }
            val mergedDubs = buildList {
                addAll(matched.contentApiDubs)
                sameBaseCandidates.forEach { cand ->
                    val cSid = cand.contentApiSubjectId?.takeIf { it.isNotBlank() } ?: return@forEach
                    val cLang = extractExplicitTitleLanguageCode(cand.title)
                        ?: ContentApiMapper.mapDubLanguageToCode(cand.originalLanguage, null).takeIf { it.isNotBlank() }
                    if (!cLang.isNullOrBlank() && cSid != matched.contentApiSubjectId && none { it.second == cSid }) {
                        add(cLang to cSid)
                    }
                    cand.contentApiDubs.forEach { pair ->
                        if (pair.second != matched.contentApiSubjectId && none { it.second == pair.second }) {
                            add(pair)
                        }
                    }
                }
            }
            val dubPaths = buildMap {
                matched.contentApiDetailPath?.takeIf { it.isNotBlank() }?.let {
                    put(matched.contentApiSubjectId, it)
                }
                sameBaseCandidates.forEach { cand ->
                    val cSid = cand.contentApiSubjectId?.takeIf { it.isNotBlank() }
                    val cPath = cand.contentApiDetailPath?.takeIf { it.isNotBlank() }
                    if (cSid != null && cPath != null) put(cSid, cPath)
                }
            }
            val initialIdentity = ContentIdentity(
                subjectId = matched.contentApiSubjectId,
                detailPath = matched.contentApiDetailPath,
                dubs = mergedDubs,
                dubDetailPaths = dubPaths
            )
            return@coroutineScope hydrateIdentityWithDetail(initialIdentity)
        }
        null
    }

    // =========================================================================
    // Request Orchestration, Timeouts, Failover & Error Mapping
    // =========================================================================

    private suspend fun <D, R> orchestrateEnvelopeRequest(
        routeTag: String,
        timeoutMs: Long,
        primaryCall: suspend () -> ContentApiEnvelope<D>,
        secondaryCall: (suspend () -> ContentApiEnvelope<D>)? = null,
        fallbackCalls: List<suspend () -> ContentApiEnvelope<D>> = emptyList(),
        transform: (D?) -> R
    ): Result<R> {
        val primaryResult = executeSingleAttempt(routeTag, timeoutMs, primaryCall, transform)
        val allFallbacks = buildList {
            if (secondaryCall != null) add(secondaryCall)
            addAll(fallbackCalls)
        }
        if (primaryResult.isSuccess || allFallbacks.isEmpty()) {
            return primaryResult
        }

        val primaryErr = (primaryResult.exceptionOrNull() as? AppErrorException)?.appError
        val shouldFailover = when (primaryErr) {
            is AppError.Network -> true
            is AppError.Http -> primaryErr.isServerError
            is AppError.Empty -> true
            else -> false
        }

        if (!shouldFailover || isRateLimited()) {
            return primaryResult
        }

        var lastResult = primaryResult
        for ((index, fallbackCall) in allFallbacks.withIndex()) {
            if (isRateLimited()) break
            Log.d(TAG, "$routeTag attempt failed (${primaryErr?.technicalMessage}); trying failover host #${index + 1}")
            val attemptResult = executeSingleAttempt(routeTag, timeoutMs, fallbackCall, transform)
            lastResult = attemptResult
            if (attemptResult.isSuccess) {
                return attemptResult
            }
        }
        return lastResult
    }

    private suspend fun <D, R> executeSingleAttempt(
        routeTag: String,
        timeoutMs: Long,
        call: suspend () -> ContentApiEnvelope<D>,
        transform: (D?) -> R
    ): Result<R> {
        return try {
            val envelope = withTimeout(timeoutMs) {
                call()
            }
            val envError = mapEnvelopeError(routeTag, envelope)
            if (envError != null) {
                routeErrors[routeTag] = envError
                return Result.failure(AppErrorException(envError))
            }
            val value = transform(envelope.data)
            routeErrors.remove(routeTag)
            Result.success(value)
        } catch (timeout: TimeoutCancellationException) {
            val err = mapThrowableToAppError(routeTag, timeout)
            routeErrors[routeTag] = err
            Log.d(TAG, "$routeTag timed out after ${timeoutMs}ms")
            Result.failure(AppErrorException(err, timeout))
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val err = mapThrowableToAppError(routeTag, t)
            routeErrors[routeTag] = err
            Result.failure(AppErrorException(err, t))
        }
    }

    fun <D> mapEnvelopeError(routeTag: String, envelope: ContentApiEnvelope<D>): AppError? {
        val code = envelope.code
        if (code == null || code == 0) return null
        val msg = envelope.message?.trim().orEmpty()
        return when (code) {
            400 -> if (routeTag == ROUTE_SEARCH || msg.contains("token", ignoreCase = true)) {
                AppError.Auth("HTTP 400 on $routeTag: ${msg.ifBlank { "invalid token" }}")
            } else {
                AppError.Http(400, msg)
            }
            401, 403 -> AppError.Auth("API auth error ($code) on $routeTag")
            404 -> AppError.ContentNotFound(msg.ifBlank { routeTag })
            429 -> {
                rateLimitedUntilMs = System.currentTimeMillis() + ContentApiConfig.DEFAULT_RATE_LIMIT_COOLDOWN_MS
                AppError.Http(429, msg.ifBlank { "Too many requests" })
            }
            in 500..599 -> AppError.Http(code, msg.ifBlank { "Upstream error" })
            else -> AppError.Empty("API code $code${if (msg.isNotBlank()) ": $msg" else ""}")
        }
    }

    fun mapThrowableToAppError(routeTag: String, throwable: Throwable): AppError {
        return when (throwable) {
            is AppErrorException -> throwable.appError
            is TimeoutCancellationException, is SocketTimeoutException -> AppError.Network(
                reason = "Request timed out on $routeTag",
                isOffline = false
            )
            is UnknownHostException -> AppError.Network(
                reason = "Unable to reach service host for $routeTag",
                isOffline = false
            )
            is ConnectException -> AppError.Network(
                reason = "Connection refused on $routeTag",
                isOffline = false
            )
            is HttpException -> {
                val code = throwable.code()
                if (code == 429) {
                    val retryAfterSec = throwable.response()?.headers()?.get("Retry-After")?.toLongOrNull()
                    val cooldownMs = retryAfterSec?.let { (it * 1000L).coerceIn(5_000L, 180_000L) }
                        ?: ContentApiConfig.DEFAULT_RATE_LIMIT_COOLDOWN_MS
                    rateLimitedUntilMs = System.currentTimeMillis() + cooldownMs
                    Log.w(TAG, "$routeTag rate limited (HTTP 429)")
                    AppError.Http(429, "Rate limited")
                } else if (code == 400 && routeTag == ROUTE_SEARCH) {
                    Log.d(TAG, "$routeTag returned HTTP 400 (token required)")
                    AppError.Auth("Search endpoint requires session token (HTTP 400)")
                } else {
                    Log.d(TAG, "$routeTag returned HTTP $code")
                    throwable.toAppError()
                }
            }
            is JsonDataException -> AppError.Empty("Malformed response on $routeTag")
            is IOException -> AppError.Network(
                reason = throwable.message ?: "Network I/O error on $routeTag",
                isOffline = false
            )
            else -> {
                Log.d(TAG, "$routeTag failed: ${throwable.javaClass.simpleName}")
                throwable.toAppError()
            }
        }
    }

    private fun resolveTimeoutMs(routeTag: String, defaultMs: Long): Long =
        routeTimeoutOverridesMs[routeTag]?.takeIf { it > 0L } ?: defaultMs

    fun isRateLimited(nowMs: Long = System.currentTimeMillis()): Boolean =
        rateLimitedUntilMs > nowMs

    companion object {
        private const val TAG = "ContentApiRepository"
        private const val CONNECT_TIMEOUT_SECONDS = 7L
        private const val READ_TIMEOUT_SECONDS = 10L
        private const val WRITE_TIMEOUT_SECONDS = 10L

        private val COOKIE_TOKEN_REGEX = Regex("(?:^|;\\s*)token=([^;,\\s]+)")
        private val X_USER_TOKEN_REGEX = Regex("\"token\"\\s*:\\s*\"([^\"]+)\"")
        private val NON_FEATURE_CLIP_REGEX = Regex(
            "\\b(title\\s+track|lyric\\s+video|lyrics|full\\s+audio|audio\\s+song|video\\s+song|making\\s+of|official\\s+trailer|official\\s+teaser|behind\\s+the\\s+scenes|jukebox)\\b|[\\[\\(]\\s*audio\\s*[\\]\\)]",
            RegexOption.IGNORE_CASE
        )
        private val SEQUEL_TOKEN_REGEX = Regex("^(2|3|4|5|6|7|8|9|10|ii|iii|iv|v|part|chapter)\\b", RegexOption.IGNORE_CASE)

        const val ROUTE_APP_PKGS = "app-pkgs"
        const val ROUTE_TRENDING = "trending"
        const val ROUTE_EVERYONE_SEARCH = "everyone-search"
        const val ROUTE_SEARCH_SUGGEST = "search-suggest"
        const val ROUTE_SEARCH = "subject-search"
        const val ROUTE_DETAIL = "detail"
        const val ROUTE_DETAIL_REC = "detail-rec"
        const val ROUTE_PLAY = "play"
        const val ROUTE_CAPTION = "caption"

        const val TRENDING_TIMEOUT_MS = 6_500L
        const val EVERYONE_SEARCH_TIMEOUT_MS = 5_000L
        const val SEARCH_SUGGEST_TIMEOUT_MS = 4_500L
        const val SEARCH_TIMEOUT_MS = 6_500L
        const val DETAIL_REC_TIMEOUT_MS = 6_000L
        const val PLAY_TIMEOUT_MS = 7_500L
        const val CAPTION_TIMEOUT_MS = 4_500L
        private const val PLAY_CACHE_TTL_MS = 2L * 60L * 1000L

        fun isNonFeatureClipTitle(title: String?): Boolean {
            if (title.isNullOrBlank()) return false
            return NON_FEATURE_CLIP_REGEX.containsMatchIn(title)
        }

        fun isSequelMismatch(targetBase: String, candidateBase: String): Boolean {
            if (targetBase == candidateBase) return false
            val longer = if (candidateBase.length > targetBase.length) candidateBase else targetBase
            val shorter = if (candidateBase.length > targetBase.length) targetBase else candidateBase
            if (!longer.startsWith(shorter)) return false
            val remainder = longer.removePrefix(shorter).trim()
            return SEQUEL_TOKEN_REGEX.containsMatchIn(remainder)
        }

        fun normalizeTitleKey(title: String?): String =
            title.orEmpty()
                .lowercase(Locale.US)
                .replace(Regex("[^a-z0-9\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()

        /**
         * Strips bracketed/parenthesized language tags (e.g. `[Hindi]`, `(Hindi Dubbed)`, `Dual Audio`, trailing year,
         * or season ranges like `S1-S3`) so `"Movie"` and `"Movie [Hindi]"` map to the same base title key.
         */
        fun normalizeBaseTitleKey(title: String?): String {
            if (title.isNullOrBlank()) return ""
            val stripped = title
                .replace(
                    Regex(
                        "[\\[\\(]\\s*(hindi|tamil|telugu|malayalam|kannada|english|bengali|marathi|punjabi|korean|japanese|chinese|spanish|french|dual\\s*audio|multi\\s*audio|dubbed|hin|eng|tam|tel)[^\\]\\)]*[\\]\\)]",
                        RegexOption.IGNORE_CASE
                    ),
                    " "
                )
                .replace(
                    Regex(
                        "\\b(hindi\\s+dubbed|hindi\\s+dub|dual\\s+audio|multi\\s+audio|s\\d+\\s*-\\s*s\\d+)\\b",
                        RegexOption.IGNORE_CASE
                    ),
                    " "
                )
                .replace(Regex("[\\[\\(]\\s*(19|20)\\d{2}\\s*[\\]\\)]"), " ")
            return normalizeTitleKey(stripped).ifBlank { normalizeTitleKey(title) }
        }

        /**
         * Detects explicit language tags embedded in a Content API subject title such as
         * `"Title [Hindi]"`, `"Title (Hindi)"`, `"Title - Hindi Dubbed"`, `"Title [Tamil]"`, etc.
         */
        fun extractExplicitTitleLanguageCode(title: String?): String? {
            if (title.isNullOrBlank()) return null
            val lower = title.lowercase(Locale.US)
            return when {
                Regex("(\\[\\s*hindi[^\\]]*\\]|\\(\\s*hindi[^\\)]*\\)|\\bhindi\\s+dub(bed)?\\b|-\\s*hindi\\b)").containsMatchIn(lower) -> "hi"
                Regex("(\\[\\s*tamil[^\\]]*\\]|\\(\\s*tamil[^\\)]*\\)|\\btamil\\s+dub(bed)?\\b)").containsMatchIn(lower) -> "ta"
                Regex("(\\[\\s*telugu[^\\]]*\\]|\\(\\s*telugu[^\\)]*\\)|\\btelugu\\s+dub(bed)?\\b)").containsMatchIn(lower) -> "te"
                Regex("(\\[\\s*malayalam[^\\]]*\\]|\\(\\s*malayalam[^\\)]*\\)|\\bmalayalam\\s+dub(bed)?\\b)").containsMatchIn(lower) -> "ml"
                Regex("(\\[\\s*kannada[^\\]]*\\]|\\(\\s*kannada[^\\)]*\\)|\\bkannada\\s+dub(bed)?\\b)").containsMatchIn(lower) -> "kn"
                Regex("(\\[\\s*english[^\\]]*\\]|\\(\\s*english[^\\)]*\\)|\\benglish\\s+dub(bed)?\\b)").containsMatchIn(lower) -> "en"
                else -> null
            }
        }
    }
}
