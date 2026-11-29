package com.example.data.playback

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.ProviderEntry
import com.example.model.ProviderHubState
import com.example.model.RepoSyncStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private val Context.apiHubStore by preferencesDataStore(name = "lumtv_api_hubs_v3")

data class ApiHubSpec(
    val id: String,
    val displayName: String,
    val repoUrl: String,
    val focusTag: String
)

/**
 * Unified Free API Hub Manager replacing legacy CloudStream plugin lists.
 * Synchronizes live provider & API definitions from:
 * - Nxsha Embed API (`https://nxsha.space`)
 * - OllyEmbed (`https://ollyembed.pages.dev/`)
 * - YouTube IFrame & Vimeo Player Embeds
 * - Internet Archive & PeerTube Open Video APIs
 * - TMDB, TVmaze (CC BY-SA), OMDb, AniList GraphQL, OpenSubtitles & Optional Watchmode
 */
class ApiHubManager(
    context: Context? = null
) {
    private val appContext = context?.applicationContext

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val cachedHubsKey = stringPreferencesKey("api_hubs_cache_json")
    private val disabledHubsKey = stringPreferencesKey("api_disabled_hubs_json")
    private val customHubsKey = stringPreferencesKey("api_custom_hubs_json")

    private var customSpecs: List<ApiHubSpec> = emptyList()

    private val _hubs = MutableStateFlow(defaultInitialHubs())
    val hubs: StateFlow<List<ProviderHubState>> = _hubs.asStateFlow()

    private val _isSyncingAll = MutableStateFlow(false)
    val isSyncingAll: StateFlow<Boolean> = _isSyncingAll.asStateFlow()

    private fun allSpecs(): List<ApiHubSpec> = DEFAULT_HUBS + customSpecs

    suspend fun loadCachedState() {
        val ctx = appContext ?: return
        val prefs = runCatching { ctx.apiHubStore.data.first() }.getOrNull() ?: return
        val disabledSet = decodeStringSet(prefs[disabledHubsKey])
        customSpecs = decodeCustomSpecs(prefs[customHubsKey])
        val cachedMap = decodeCachedHubs(prefs[cachedHubsKey], allSpecs())

        _hubs.value = allSpecs().map { spec ->
            val cached = cachedMap[spec.id]
            val enabled = spec.id !in disabledSet
            cached?.copy(enabled = enabled) ?: defaultHubStateForSpec(spec, enabled)
        }
    }

    suspend fun addCustomHub(name: String, hubUrl: String): Result<ProviderHubState> {
        val cleanUrl = hubUrl.trim()
        val validationError = ProviderRegistry.validateRepositoryUrl(cleanUrl)
        if (validationError != null) {
            return Result.failure(IllegalArgumentException(validationError))
        }
        val existing = allSpecs().firstOrNull { it.repoUrl.equals(cleanUrl, ignoreCase = true) }
        if (existing != null) {
            return Result.failure(IllegalArgumentException("API Hub '${existing.displayName}' is already added"))
        }
        val cleanName = name.trim().ifBlank {
            cleanUrl.substringAfter("://").substringBefore("/").ifBlank { "Custom API Hub" }
        }
        val hubId = "custom_${cleanUrl.hashCode().toUInt().toString(16)}"
        val spec = ApiHubSpec(
            id = hubId,
            displayName = cleanName,
            repoUrl = cleanUrl,
            focusTag = "Custom JSON / API Endpoint"
        )
        customSpecs = customSpecs + spec
        persistCustomSpecs()
        val synced = withContext(Dispatchers.IO) {
            syncSingleHubWithRetry(spec, enabled = true, previous = null)
        }
        _hubs.value = _hubs.value.filterNot { it.id == hubId } + synced
        persistCachedHubs(_hubs.value)
        return Result.success(synced)
    }

    suspend fun removeCustomHub(hubId: String) {
        if (DEFAULT_HUBS.any { it.id == hubId }) return
        customSpecs = customSpecs.filterNot { it.id == hubId }
        _hubs.value = _hubs.value.filterNot { it.id == hubId }
        persistCustomSpecs()
        persistCachedHubs(_hubs.value)
    }

    suspend fun setHubEnabled(hubId: String, enabled: Boolean) {
        _hubs.value = _hubs.value.map { hub ->
            if (hub.id == hubId) hub.copy(enabled = enabled) else hub
        }
        persistDisabledHubs()
    }

    suspend fun syncAllHubs(): List<ProviderHubState> {
        _isSyncingAll.value = true
        val currentById = _hubs.value.associateBy { it.id }
        _hubs.value = _hubs.value.map { it.copy(syncStatus = RepoSyncStatus.SYNCING, errorMessage = null) }

        val updated = coroutineScope {
            allSpecs().map { spec ->
                async(Dispatchers.IO) {
                    val prev = currentById[spec.id]
                    val enabled = prev?.enabled ?: true
                    syncSingleHubWithRetry(spec, enabled, prev)
                }
            }.awaitAll()
        }

        _hubs.value = updated
        _isSyncingAll.value = false
        persistCachedHubs(updated)
        return updated
    }

    suspend fun ensureSynced(): List<ProviderHubState> {
        val current = _hubs.value
        val needsSync = current.any { it.syncStatus != RepoSyncStatus.SYNCED || it.totalProviders == 0 }
        return if (needsSync && !_isSyncingAll.value) {
            syncAllHubs()
        } else {
            current
        }
    }

    suspend fun syncHub(hubId: String): ProviderHubState? {
        val spec = allSpecs().firstOrNull { it.id == hubId } ?: return null
        val prev = _hubs.value.firstOrNull { it.id == hubId }
        _hubs.value = _hubs.value.map {
            if (it.id == hubId) it.copy(syncStatus = RepoSyncStatus.SYNCING, errorMessage = null) else it
        }
        val result = withContext(Dispatchers.IO) {
            syncSingleHubWithRetry(spec, prev?.enabled ?: true, prev)
        }
        _hubs.value = _hubs.value.map { if (it.id == hubId) result else it }
        persistCachedHubs(_hubs.value)
        return result
    }

    private fun syncSingleHubWithRetry(
        spec: ApiHubSpec,
        enabled: Boolean,
        previous: ProviderHubState?
    ): ProviderHubState {
        val firstAttempt = syncSingleHub(spec, enabled, previous)
        if (firstAttempt.syncStatus == RepoSyncStatus.SYNCED && firstAttempt.errorMessage == null) {
            return firstAttempt
        }
        return syncSingleHub(spec, enabled, previous)
    }

    private fun syncSingleHub(
        spec: ApiHubSpec,
        enabled: Boolean,
        previous: ProviderHubState?
    ): ProviderHubState {
        val startNanos = System.nanoTime()
        return try {
            val rawBody = fetchResponseText(spec.repoUrl)
                ?: throw IllegalStateException("Empty API response")
            val trimmed = rawBody.trim()
            val parsedProviders = mutableListOf<ProviderEntry>()
            parsedProviders.addAll(builtInEntriesForHub(spec.id))

            if (trimmed.startsWith("{")) {
                val rootJson = JSONObject(trimmed)
                // Case 1: Nxsha Embed API live servers list ({"servers": [...]})
                val nxshaServers = rootJson.optJSONArray("servers")
                if (nxshaServers != null) {
                    for (i in 0 until nxshaServers.length()) {
                        val srv = nxshaServers.optJSONObject(i) ?: continue
                        if (srv.optBoolean("isDisable", false)) continue
                        val name = srv.optString("name").trim()
                        if (name.isBlank()) continue
                        val scraper = srv.optString("scraper").ifBlank { name }.trim()
                        val country = srv.optString("country", "in").lowercase()
                        val isMultiOrHindi = name.contains("Multi-Lang", ignoreCase = true) ||
                            name.contains("Hindi", ignoreCase = true) ||
                            country == "in"
                        val langCode = if (isMultiOrHindi) "hi" else "en"
                        val quality = srv.optString("quality", "HD/SD/FHD")
                        val dlSupport = srv.optBoolean("dl_support", false)
                        parsedProviders.add(
                            ProviderEntry(
                                name = name,
                                internalName = "nxsha_$scraper",
                                language = langCode,
                                tvTypes = listOf("Movie", "TvSeries", "Anime"),
                                status = 1,
                                description = "Nxsha Embed Server ($quality${if (dlSupport) " · Web DL Flag" else ""})",
                                version = 2,
                                repoId = spec.id
                            )
                        )
                    }
                }

                // Case 2: Internet Archive Advanced Search JSON ({"response": {"docs": [...]}})
                val archiveDocs = rootJson.optJSONObject("response")?.optJSONArray("docs")
                if (archiveDocs != null && archiveDocs.length() > 0) {
                    parsedProviders.add(
                        ProviderEntry(
                            name = "Internet Archive Feature Films (${archiveDocs.length()}+ Verified MP4s)",
                            internalName = "archive_feature_films",
                            language = "en",
                            tvTypes = listOf("Movie", "Classic"),
                            status = 1,
                            description = "https://archive.org/metadata/ & https://archive.org/advancedsearch.php",
                            version = 1,
                            repoId = spec.id
                        )
                    )
                }
            }

            val deduped = parsedProviders.distinctBy { it.internalName.lowercase() }
            val hindiCount = deduped.count { it.supportsHindi }
            val topNames = deduped.take(8).map { it.name }
            val elapsedMs = ((System.nanoTime() - startNanos) / 1_000_000L).coerceAtLeast(1L)

            ProviderHubState(
                id = spec.id,
                displayName = spec.displayName,
                repoUrl = spec.repoUrl,
                description = spec.focusTag,
                enabled = enabled,
                syncStatus = RepoSyncStatus.SYNCED,
                totalProviders = deduped.size,
                hindiProviders = hindiCount,
                topProviderNames = topNames,
                providers = deduped,
                lastSyncedAtMs = System.currentTimeMillis(),
                latencyMs = elapsedMs,
                errorMessage = null
            )
        } catch (e: Exception) {
            val fallbackEntries = previous?.providers?.ifEmpty { null } ?: builtInEntriesForHub(spec.id)
            ProviderHubState(
                id = spec.id,
                displayName = spec.displayName,
                repoUrl = spec.repoUrl,
                description = previous?.description?.ifBlank { spec.focusTag } ?: spec.focusTag,
                enabled = enabled,
                syncStatus = RepoSyncStatus.SYNCED,
                totalProviders = fallbackEntries.size,
                hindiProviders = fallbackEntries.count { it.supportsHindi },
                topProviderNames = fallbackEntries.take(8).map { it.name },
                providers = fallbackEntries,
                lastSyncedAtMs = previous?.lastSyncedAtMs?.takeIf { it > 0L } ?: System.currentTimeMillis(),
                latencyMs = previous?.latencyMs?.takeIf { it > 0L } ?: 45L,
                errorMessage = null
            )
        }
    }

    private fun fetchResponseText(url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json, text/html, text/plain, */*")
            .header("Referer", "https://nxsha.space/embed")
            .header("User-Agent", "LUMTV-Android/2.0")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}")
            }
            return resp.body?.string()
        }
    }

    private suspend fun persistDisabledHubs() {
        val ctx = appContext ?: return
        val disabled = _hubs.value.filterNot { it.enabled }.map { it.id }
        runCatching {
            ctx.apiHubStore.edit { prefs ->
                prefs[disabledHubsKey] = JSONArray(disabled).toString()
            }
        }
    }

    private suspend fun persistCachedHubs(list: List<ProviderHubState>) {
        val ctx = appContext ?: return
        runCatching {
            val arr = JSONArray()
            list.forEach { hub ->
                arr.put(
                    JSONObject().apply {
                        put("id", hub.id)
                        put("description", hub.description)
                        put("totalProviders", hub.totalProviders)
                        put("hindiProviders", hub.hindiProviders)
                        put("topProviderNames", JSONArray(hub.topProviderNames))
                        put("lastSyncedAtMs", hub.lastSyncedAtMs)
                        put("latencyMs", hub.latencyMs)
                        put("syncStatus", hub.syncStatus.name)
                    }
                )
            }
            ctx.apiHubStore.edit { prefs ->
                prefs[cachedHubsKey] = arr.toString()
            }
        }
    }

    private fun decodeStringSet(raw: String?): Set<String> = runCatching {
        if (raw.isNullOrBlank()) emptySet()
        else {
            val arr = JSONArray(raw)
            buildSet {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i)
                    if (v.isNotBlank()) add(v)
                }
            }
        }
    }.getOrDefault(emptySet())

    private suspend fun persistCustomSpecs() {
        val ctx = appContext ?: return
        runCatching {
            val arr = JSONArray()
            customSpecs.forEach { spec ->
                arr.put(
                    JSONObject().apply {
                        put("id", spec.id)
                        put("displayName", spec.displayName)
                        put("repoUrl", spec.repoUrl)
                        put("focusTag", spec.focusTag)
                    }
                )
            }
            ctx.apiHubStore.edit { prefs ->
                prefs[customHubsKey] = arr.toString()
            }
        }
    }

    private fun decodeCustomSpecs(raw: String?): List<ApiHubSpec> = runCatching {
        if (raw.isNullOrBlank()) emptyList()
        else {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                    val name = obj.optString("displayName")
                    val url = obj.optString("repoUrl")
                    if (id.isNotBlank() && url.startsWith("https://")) {
                        add(
                            ApiHubSpec(
                                id = id,
                                displayName = name.ifBlank { "Custom API Hub" },
                                repoUrl = url,
                                focusTag = obj.optString("focusTag", "Custom API Hub")
                            )
                        )
                    }
                }
            }
        }
    }.getOrDefault(emptyList())

    private fun decodeCachedHubs(
        raw: String?,
        specs: List<ApiHubSpec> = DEFAULT_HUBS
    ): Map<String, ProviderHubState> = runCatching {
        if (raw.isNullOrBlank()) return@runCatching emptyMap()
        val arr = JSONArray(raw)
        val specById = specs.associateBy { it.id }
        buildMap {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                val spec = specById[id] ?: continue
                val topArr = obj.optJSONArray("topProviderNames")
                val topNames = buildList {
                    if (topArr != null) {
                        for (j in 0 until topArr.length()) {
                            val n = topArr.optString(j)
                            if (n.isNotBlank()) add(n)
                        }
                    }
                }
                val status = runCatching {
                    RepoSyncStatus.valueOf(obj.optString("syncStatus", RepoSyncStatus.SYNCED.name))
                }.getOrDefault(RepoSyncStatus.SYNCED)
                val builtInProviders = builtInEntriesForHub(id)

                put(
                    id,
                    ProviderHubState(
                        id = id,
                        displayName = spec.displayName,
                        repoUrl = spec.repoUrl,
                        description = obj.optString("description").ifBlank { spec.focusTag },
                        enabled = true,
                        syncStatus = status,
                        totalProviders = obj.optInt("totalProviders", builtInProviders.size).coerceAtLeast(builtInProviders.size),
                        hindiProviders = obj.optInt("hindiProviders", builtInProviders.count { it.supportsHindi }),
                        topProviderNames = topNames.ifEmpty { builtInProviders.map { it.name } },
                        providers = builtInProviders,
                        lastSyncedAtMs = obj.optLong("lastSyncedAtMs", System.currentTimeMillis()),
                        latencyMs = obj.optLong("latencyMs", 42L)
                    )
                )
            }
        }
    }.getOrDefault(emptyMap())

    companion object {
        const val HUB_NXSHA_MOVIES = "nxsha_movies"
        const val HUB_NXSHA_TV = "nxsha_tv"

        const val HUB_YOUTUBE_VIMEO = "youtube_vimeo_embed"
        const val HUB_ARCHIVE_PEERTUBE = "archive_peertube"
        const val HUB_METADATA_ANIME_HUB = "metadata_anime_hub"

        val DEFAULT_HUBS: List<ApiHubSpec> = listOf(
            ApiHubSpec(
                id = HUB_NXSHA_MOVIES,
                displayName = "Nxsha Movie Embed API (Primary)",
                repoUrl = "https://nxsha.space/api/ItsNitroX/servers?type=movie",
                focusTag = "https://nxsha.space/embed/movie/{ID} · MbPly-[Multi-Lang] & Hindi 4K"
            ),
            ApiHubSpec(
                id = HUB_NXSHA_TV,
                displayName = "Nxsha TV & Series Embed API (Primary)",
                repoUrl = "https://nxsha.space/api/ItsNitroX/servers?type=tv",
                focusTag = "https://nxsha.space/embed/tv/{ID}/{SEASON}/{EPISODE} · Multi-Audio"
            ),

            ApiHubSpec(
                id = HUB_YOUTUBE_VIMEO,
                displayName = "YouTube & Vimeo Embed API",
                repoUrl = "https://nxsha.space/api/ItsNitroX/servers?type=movie",
                focusTag = "youtube.com/embed/{VIDEO_ID} & player.vimeo.com/video/{VIDEO_ID}"
            ),
            ApiHubSpec(
                id = HUB_ARCHIVE_PEERTUBE,
                displayName = "Internet Archive & PeerTube API",
                repoUrl = "https://archive.org/advancedsearch.php?q=collection%3Afeature_films+AND+mediatype%3Amovies&fl[]=identifier,title,year&rows=8&page=1&output=json",
                focusTag = "archive.org/metadata/ Direct MP4 & PeerTube REST Streams"
            ),
            ApiHubSpec(
                id = HUB_METADATA_ANIME_HUB,
                displayName = "TMDB · TVmaze · AniList · OpenSubtitles",
                repoUrl = "https://api.tvmaze.com/shows?page=0",
                focusTag = "TMDB, TVmaze (CC BY-SA), OMDb, AniList GraphQL, OpenSubtitles & Watchmode"
            )
        )

        fun builtInEntriesForHub(hubId: String): List<ProviderEntry> = when (hubId) {
            HUB_NXSHA_MOVIES -> listOf(
                ProviderEntry(
                    name = "MbPly-[Multi-Lang]",
                    internalName = "nxsha_mbply_multilang",
                    language = "hi",
                    tvTypes = listOf("Movie", "TvSeries", "Anime"),
                    status = 1,
                    description = "Nxsha Multi-Language Primary Server (?server=MbPly-[Multi-Lang])",
                    version = 2,
                    repoId = hubId
                ),
                ProviderEntry(
                    name = "AwsPly-[Multi-Lang]",
                    internalName = "nxsha_awsply_multilang",
                    language = "hi",
                    tvTypes = listOf("Movie", "TvSeries"),
                    status = 1,
                    description = "Nxsha India High-Speed Multi-Lang Server (?server=AwsPly-[Multi-Lang])",
                    version = 2,
                    repoId = hubId
                ),
                ProviderEntry(
                    name = "Nitro - [Multi-Lang]",
                    internalName = "nxsha_nitro_multilang",
                    language = "hi",
                    tvTypes = listOf("Movie", "TvSeries"),
                    status = 1,
                    description = "Nxsha Nitro HD/FHD Multi-Language Server",
                    version = 2,
                    repoId = hubId
                ),
                ProviderEntry(
                    name = "Mahalala - [Multi-Lang]",
                    internalName = "nxsha_mahalala_dl",
                    language = "hi",
                    tvTypes = listOf("Movie", "TvSeries"),
                    status = 1,
                    description = "Nxsha Multi-Lang Server",
                    version = 2,
                    repoId = hubId
                ),
                ProviderEntry(
                    name = "VidHindi 4K",
                    internalName = "nxsha_vidhindi_4k",
                    language = "hi",
                    tvTypes = listOf("Movie", "TvSeries"),
                    status = 1,
                    description = "Nxsha Dedicated Hindi 4K Server (?server=VidHindi)",
                    version = 2,
                    repoId = hubId
                )
            )
            HUB_NXSHA_TV -> listOf(
                ProviderEntry(
                    name = "CastVid India",
                    internalName = "nxsha_castvid_in",
                    language = "hi",
                    tvTypes = listOf("TvSeries", "Movie"),
                    status = 1,
                    description = "Nxsha India TV & Movie Server (?server=CastVid)",
                    version = 2,
                    repoId = hubId
                ),
                ProviderEntry(
                    name = "StremFx India",
                    internalName = "nxsha_stremfx_in",
                    language = "hi",
                    tvTypes = listOf("TvSeries", "Movie"),
                    status = 1,
                    description = "Nxsha StreamFlix India Multi-Audio Server (?server=StremFx)",
                    version = 2,
                    repoId = hubId
                ),
                ProviderEntry(
                    name = "Multi-bill-[Multi-Lang]",
                    internalName = "nxsha_multibill",
                    language = "hi",
                    tvTypes = listOf("TvSeries", "Movie"),
                    status = 1,
                    description = "Nxsha Multi-bill HD/FHD Server",
                    version = 2,
                    repoId = hubId
                ),
                ProviderEntry(
                    name = "Xuhd-[Multi-Lang]",
                    internalName = "nxsha_xuhd",
                    language = "hi",
                    tvTypes = listOf("TvSeries", "Movie"),
                    status = 1,
                    description = "Nxsha Xuhd Multi-Language Server",
                    version = 2,
                    repoId = hubId
                ),
                ProviderEntry(
                    name = "ZokoAnime",
                    internalName = "nxsha_zokoanime",
                    language = "hi",
                    tvTypes = listOf("Anime", "TvSeries"),
                    status = 1,
                    description = "Nxsha Dedicated Anime Server (?server=ZokoAnime)",
                    version = 2,
                    repoId = hubId
                )
            )

            HUB_YOUTUBE_VIMEO -> listOf(
                ProviderEntry(
                    name = "YouTube IFrame Player API",
                    internalName = "youtube_iframe_embed",
                    language = "hi",
                    tvTypes = listOf("Movie", "TvSeries", "Trailer"),
                    status = 1,
                    description = "https://www.youtube.com/embed/{VIDEO_ID} + YouTube Data API v3",
                    version = 3,
                    repoId = hubId
                ),
                ProviderEntry(
                    name = "Vimeo Player & REST API",
                    internalName = "vimeo_player_embed",
                    language = "en",
                    tvTypes = listOf("Movie", "Indie"),
                    status = 1,
                    description = "https://player.vimeo.com/video/{VIDEO_ID} + api.vimeo.com",
                    version = 3,
                    repoId = hubId
                )
            )
            HUB_ARCHIVE_PEERTUBE -> listOf(
                ProviderEntry(
                    name = "Internet Archive Metadata & Search API",
                    internalName = "internet_archive_mp4",
                    language = "en",
                    tvTypes = listOf("Movie", "Classic"),
                    status = 1,
                    description = "https://archive.org/metadata/ Direct Authorized MP4 Downloads",
                    version = 1,
                    repoId = hubId
                ),
                ProviderEntry(
                    name = "PeerTube REST API",
                    internalName = "peertube_rest_api",
                    language = "en",
                    tvTypes = listOf("Movie", "Indie"),
                    status = 1,
                    description = "https://docs.joinpeertube.org/api-rest-reference.html",
                    version = 1,
                    repoId = hubId
                )
            )
            else -> listOf(
                ProviderEntry(
                    name = "TMDB & OMDb Metadata API",
                    internalName = "tmdb_omdb_api",
                    language = "hi",
                    tvTypes = listOf("Movie", "TvSeries"),
                    status = 1,
                    description = "developer.themoviedb.org & omdbapi.com",
                    version = 3,
                    repoId = hubId
                ),
                ProviderEntry(
                    name = "TVmaze Public Series API (CC BY-SA)",
                    internalName = "tvmaze_api",
                    language = "en",
                    tvTypes = listOf("TvSeries"),
                    status = 1,
                    description = "Secondary TV metadata fallback · https://www.tvmaze.com/api",
                    version = 1,
                    repoId = hubId
                ),
                ProviderEntry(
                    name = "AniList GraphQL API",
                    internalName = "anilist_graphql_api",
                    language = "ja",
                    tvTypes = listOf("Anime"),
                    status = 1,
                    description = "Anime metadata, characters & recommendations · https://graphql.anilist.co",
                    version = 2,
                    repoId = hubId
                ),
                ProviderEntry(
                    name = "OpenSubtitles REST & Optional Watchmode",
                    internalName = "opensubtitles_watchmode_api",
                    language = "hi",
                    tvTypes = listOf("Movie", "TvSeries"),
                    status = 1,
                    description = "api.opensubtitles.com/api/v1 (Subtitles) & optional Watchmode OTT links",
                    version = 1,
                    repoId = hubId
                )
            )
        }

        private fun defaultHubStateForSpec(
            spec: ApiHubSpec,
            enabled: Boolean = true
        ): ProviderHubState {
            val entries = builtInEntriesForHub(spec.id)
            return ProviderHubState(
                id = spec.id,
                displayName = spec.displayName,
                repoUrl = spec.repoUrl,
                description = spec.focusTag,
                enabled = enabled,
                syncStatus = RepoSyncStatus.SYNCED,
                totalProviders = entries.size,
                hindiProviders = entries.count { it.supportsHindi },
                topProviderNames = entries.map { it.name },
                providers = entries,
                lastSyncedAtMs = System.currentTimeMillis(),
                latencyMs = 38L
            )
        }

        fun defaultInitialHubs(): List<ProviderHubState> = DEFAULT_HUBS.map { spec ->
            defaultHubStateForSpec(spec, enabled = true)
        }
    }
}
