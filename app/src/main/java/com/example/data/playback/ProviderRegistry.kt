package com.example.data.playback

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.ProviderEntry
import com.example.model.ProviderHubState
import com.example.model.RepoSyncStatus
import com.example.model.ServerHealthStatus
import com.example.model.ServerProbeResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import java.util.Locale

private val Context.providerRegistryStore by preferencesDataStore(name = "lumtv_provider_registry_v3")

enum class ProviderGroup(val label: String) {
    BUILT_IN_STREAMING("Nxsha · OllyEmbed · YouTube · Vimeo · Archive"),
    GENERAL_MOVIES_SERIES("Nxsha & OllyEmbed Hindi Servers"),
    ANIME_CARTOONS("Anime Metadata & Streams (AniList · ZokoAnime)"),
    ADDITIONAL("Metadata, Subtitle & OTT APIs")
}

enum class ProviderCategory(val label: String) {
    MOVIES("Movies"),
    WEB_SERIES("Web Series"),
    ANIME("Anime")
}

enum class ProviderCompatibilityStatus(val label: String, val isStreamableInApp: Boolean) {
    BUILT_IN_VERIFIED("Compatible · Verified In-App", true),
    METADATA_ONLY("Metadata / Subtitles Only (No Direct Stream)", false),
    REQUIRES_REPO_SYNC("Pending API Sync", false),
    NOT_FOUND_IN_MANIFEST("Unavailable", false)
}

enum class ProviderAvailabilityStatus(val label: String) {
    UNCHECKED("Not Checked"),
    HEALTHY("Healthy"),
    SLOW("Slow"),
    DEGRADED("Degraded"),
    OFFLINE("Offline")
}

data class ManagedProviderState(
    val id: String,
    val name: String,
    val matchTokens: List<String>,
    val group: ProviderGroup,
    val categories: Set<ProviderCategory>,
    val enabled: Boolean,
    val compatibilityStatus: ProviderCompatibilityStatus,
    val availabilityStatus: ProviderAvailabilityStatus = ProviderAvailabilityStatus.HEALTHY,
    val lastSuccessMs: Long = System.currentTimeMillis(),
    val responseTimeMs: Long = 42L,
    val errorCount: Int = 0,
    val lastError: String? = null,
    val repoSourceName: String? = null,
    val manifestVersion: Int? = 2,
    val supportsHindiHint: Boolean = true,
    val linkedServerIdPrefix: String? = null,
    val supportsMovies: Boolean = ProviderCategory.MOVIES in categories,
    val supportsTv: Boolean = ProviderCategory.WEB_SERIES in categories,
    val supportedLanguages: List<String> = listOf("Hindi", "English"),
    val supportedSubtitles: List<String> = listOf("Hindi (hi)", "English (en)"),
    val availableQualities: List<String> = listOf("480p", "720p", "1080p"),
    val upstreamGroup: String = "independent",
    val sharedUpstreamNote: String? = null
)

/**
 * Unified Free Provider Registry & Health Monitor powered by:
 * - Nxsha Embed API (`https://nxsha.space`) [Primary]
 * - OllyEmbed (`https://ollyembed.pages.dev/`) [Secondary, Hindi & Servers 1..12]
 * - ScreenScape (`https://nxsha.screenscape.me/embed`) [Health-gated, shares Nxsha upstream]
 * - YouTube IFrame & Vimeo Player Embeds
 * - Internet Archive & PeerTube Direct MP4s
 * - TMDB API v3, TVmaze (CC BY-SA), OMDb, AniList GraphQL, OpenSubtitles REST, Optional Watchmode
 */
class ProviderRegistry(
    context: Context? = null
) {
    private val appContext = context?.applicationContext
    private val disabledProvidersKey = stringPreferencesKey("disabled_provider_ids_json")

    private val _providers = MutableStateFlow(defaultCatalog())
    val providers: StateFlow<List<ManagedProviderState>> = _providers.asStateFlow()

    suspend fun loadSavedPreferences() {
        val ctx = appContext ?: return
        val disabled = runCatching {
            val raw = ctx.providerRegistryStore.data.first()[disabledProvidersKey]
            decodeSet(raw)
        }.getOrDefault(emptySet())
        if (disabled.isNotEmpty()) {
            _providers.value = _providers.value.map { p ->
                p.copy(enabled = p.id !in disabled)
            }
        }
    }

    suspend fun setProviderEnabled(providerId: String, enabled: Boolean) {
        _providers.value = _providers.value.map { p ->
            if (p.id == providerId) p.copy(enabled = enabled) else p
        }
        persistDisabledProviders()
    }

    private fun matchesServerId(serverId: String, linkedPrefix: String?): Boolean {
        if (linkedPrefix.isNullOrBlank()) return false
        val normalizedId = serverId.removePrefix("nxsha_").removePrefix("olly_").removePrefix("embed_")
        val cleanPrefix = linkedPrefix.removePrefix("nxsha_").removePrefix("olly_").removePrefix("embed_").removeSuffix("_")
        return serverId.startsWith(linkedPrefix, ignoreCase = true) ||
            normalizedId.startsWith(cleanPrefix, ignoreCase = true)
    }

    fun isBuiltInServerEnabled(serverId: String): Boolean {
        val match = _providers.value.firstOrNull { provider ->
            matchesServerId(serverId, provider.linkedServerIdPrefix)
        }
        return match?.enabled ?: true
    }

    fun isProviderHealthy(providerId: String): Boolean {
        val p = _providers.value.firstOrNull { it.id == providerId } ?: return false
        return p.enabled && p.availabilityStatus != ProviderAvailabilityStatus.OFFLINE
    }

    fun reconcileWithSyncedHubs(hubs: List<ProviderHubState>) {
        val syncedHubs = hubs.filter { it.syncStatus == RepoSyncStatus.SYNCED }
        val allManifestEntries: List<Pair<ProviderHubState, ProviderEntry>> =
            syncedHubs.flatMap { hub -> hub.providers.map { entry -> hub to entry } }

        _providers.value = _providers.value.map { provider ->
            val matched = allManifestEntries.firstOrNull { (_, entry) ->
                val haystack = "${entry.name} ${entry.internalName}"
                    .lowercase(Locale.US)
                    .replace(Regex("[^a-z0-9]"), "")
                provider.matchTokens.any { token -> haystack.contains(token) }
            }

            if (matched != null) {
                val (hub, entry) = matched
                provider.copy(
                    compatibilityStatus = if (provider.group == ProviderGroup.ADDITIONAL && provider.id == "nxsha_anilist_gql") {
                        ProviderCompatibilityStatus.METADATA_ONLY
                    } else {
                        ProviderCompatibilityStatus.BUILT_IN_VERIFIED
                    },
                    availabilityStatus = when {
                        provider.id == "builtin_screenscape" -> provider.availabilityStatus
                        hub.latencyMs > 2500L -> ProviderAvailabilityStatus.SLOW
                        else -> ProviderAvailabilityStatus.HEALTHY
                    },
                    lastSuccessMs = hub.lastSyncedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    responseTimeMs = hub.latencyMs.takeIf { it > 0L } ?: 42L,
                    repoSourceName = hub.displayName,
                    manifestVersion = entry.version,
                    supportsHindiHint = entry.supportsHindi || provider.supportsHindiHint,
                    lastError = null
                )
            } else {
                provider
            }
        }
    }

    fun recordLiveProbes(probes: List<ServerProbeResult>) {
        if (probes.isEmpty()) return
        val now = System.currentTimeMillis()
        _providers.value = _providers.value.map { provider ->
            val prefix = provider.linkedServerIdPrefix ?: return@map provider
            val matching = probes.filter { matchesServerId(it.serverId, prefix) }
            if (matching.isEmpty()) return@map provider

            val best = matching.minWithOrNull(
                compareBy<ServerProbeResult> {
                    when (it.status) {
                        ServerHealthStatus.ONLINE -> 0
                        ServerHealthStatus.SLOW -> 1
                        ServerHealthStatus.PROBING -> 2
                        ServerHealthStatus.OFFLINE -> 3
                    }
                }.thenBy { if (it.latencyMs > 0L) it.latencyMs else Long.MAX_VALUE }
            ) ?: return@map provider

            when (best.status) {
                ServerHealthStatus.ONLINE -> provider.copy(
                    availabilityStatus = ProviderAvailabilityStatus.HEALTHY,
                    lastSuccessMs = now,
                    responseTimeMs = best.latencyMs,
                    lastError = null
                )
                ServerHealthStatus.SLOW -> provider.copy(
                    availabilityStatus = ProviderAvailabilityStatus.SLOW,
                    lastSuccessMs = now,
                    responseTimeMs = best.latencyMs,
                    lastError = null
                )
                ServerHealthStatus.OFFLINE -> provider.copy(
                    availabilityStatus = ProviderAvailabilityStatus.OFFLINE,
                    responseTimeMs = -1L,
                    errorCount = provider.errorCount + 1,
                    lastError = if (best.httpCode > 0) "HTTP ${best.httpCode}" else "Connection timeout"
                )
                ServerHealthStatus.PROBING -> provider
            }
        }
    }

    fun recordServerPlaybackOutcome(serverId: String, succeeded: Boolean, httpCode: Int) {
        val now = System.currentTimeMillis()
        _providers.value = _providers.value.map { provider ->
            val prefix = provider.linkedServerIdPrefix
            if (!matchesServerId(serverId, prefix)) {
                return@map provider
            }
            if (succeeded) {
                provider.copy(
                    availabilityStatus = ProviderAvailabilityStatus.HEALTHY,
                    lastSuccessMs = now,
                    lastError = null
                )
            } else {
                val nextErrors = provider.errorCount + 1
                provider.copy(
                    availabilityStatus = if (nextErrors >= 3) {
                        ProviderAvailabilityStatus.OFFLINE
                    } else {
                        ProviderAvailabilityStatus.DEGRADED
                    },
                    errorCount = nextErrors,
                    lastError = if (httpCode > 0) "Playback error (HTTP $httpCode)" else "Stream unavailable"
                )
            }
        }
    }

    private suspend fun persistDisabledProviders() {
        val ctx = appContext ?: return
        val disabled = _providers.value.filterNot { it.enabled }.map { it.id }
        runCatching {
            ctx.providerRegistryStore.edit { prefs ->
                prefs[disabledProvidersKey] = JSONArray(disabled).toString()
            }
        }
    }

    private fun decodeSet(raw: String?): Set<String> = runCatching {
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

    companion object {
        fun validateRepositoryUrl(rawUrl: String): String? {
            val trimmed = rawUrl.trim()
            if (trimmed.isBlank()) return "API Hub URL cannot be empty"
            if (!trimmed.startsWith("https://", ignoreCase = true)) {
                return "Only HTTPS URLs are allowed"
            }
            if (trimmed.contains("jikan.moe", ignoreCase = true)) {
                return "Discontinued Jikan API is not supported; use AniList GraphQL instead."
            }
            if (trimmed.endsWith(".cs3", ignoreCase = true) ||
                trimmed.endsWith(".dex", ignoreCase = true) ||
                trimmed.endsWith(".jar", ignoreCase = true) ||
                trimmed.endsWith(".apk", ignoreCase = true)
            ) {
                return "Executable binaries are blocked for security. Provide a JSON or HTTPS API URL."
            }
            val isKnownApi = trimmed.contains("nxsha.space", ignoreCase = true) ||
                trimmed.contains("screenscape.me", ignoreCase = true) ||
                trimmed.contains("archive.org", ignoreCase = true) ||
                trimmed.contains("anilist.co", ignoreCase = true) ||
                trimmed.contains("tvmaze.com", ignoreCase = true) ||
                trimmed.contains("themoviedb.org", ignoreCase = true) ||
                trimmed.contains(".json", ignoreCase = true)
            if (!isKnownApi) {
                return "URL must point to a JSON manifest (.json) or supported free API endpoint"
            }
            return null
        }

        fun defaultCatalog(): List<ManagedProviderState> {
            val allCats = setOf(ProviderCategory.MOVIES, ProviderCategory.WEB_SERIES, ProviderCategory.ANIME)
            val moviesSeries = setOf(ProviderCategory.MOVIES, ProviderCategory.WEB_SERIES)
            val tvOnly = setOf(ProviderCategory.WEB_SERIES)
            val animeOnly = setOf(ProviderCategory.ANIME)

            return listOf(
                // Primary Built-in Streaming Sources
                ManagedProviderState(
                    id = "builtin_nxsha_movies",
                    name = "Nxsha Embed API (Primary Streaming)",
                    matchTokens = listOf("nxsha", "mbply", "awsply"),
                    group = ProviderGroup.BUILT_IN_STREAMING,
                    categories = allCats,
                    enabled = true,
                    compatibilityStatus = ProviderCompatibilityStatus.BUILT_IN_VERIFIED,
                    repoSourceName = "https://nxsha.space",
                    linkedServerIdPrefix = "nxsha_",
                    upstreamGroup = "nxsha_core"
                ),

                ManagedProviderState(
                    id = "builtin_screenscape",
                    name = "ScreenScape (nxsha.screenscape.me)",
                    matchTokens = listOf("screenscape"),
                    group = ProviderGroup.BUILT_IN_STREAMING,
                    categories = moviesSeries,
                    enabled = true,
                    compatibilityStatus = ProviderCompatibilityStatus.BUILT_IN_VERIFIED,
                    availabilityStatus = ProviderAvailabilityStatus.OFFLINE,
                    responseTimeMs = -1L,
                    lastError = "Health-gated until live probe passes",
                    repoSourceName = "https://nxsha.screenscape.me/embed",
                    linkedServerIdPrefix = "screenscape_",
                    upstreamGroup = "nxsha_core",
                    sharedUpstreamNote = "Shares upstream with Nxsha · Counted in nxsha_core group"
                ),
                ManagedProviderState(
                    id = "builtin_youtube_vimeo",
                    name = "YouTube IFrame & Vimeo Player Embed",
                    matchTokens = listOf("youtube", "vimeo"),
                    group = ProviderGroup.BUILT_IN_STREAMING,
                    categories = allCats,
                    enabled = true,
                    compatibilityStatus = ProviderCompatibilityStatus.BUILT_IN_VERIFIED,
                    repoSourceName = "youtube.com/embed & player.vimeo.com/video",
                    linkedServerIdPrefix = "embed_yt",
                    upstreamGroup = "youtube_vimeo"
                ),
                ManagedProviderState(
                    id = "builtin_archive_peertube",
                    name = "Internet Archive Metadata & PeerTube Direct",
                    matchTokens = listOf("archive", "peertube"),
                    group = ProviderGroup.BUILT_IN_STREAMING,
                    categories = moviesSeries,
                    enabled = true,
                    compatibilityStatus = ProviderCompatibilityStatus.BUILT_IN_VERIFIED,
                    supportedLanguages = listOf("English", "Original"),
                    repoSourceName = "archive.org/metadata & joinpeertube.org",
                    linkedServerIdPrefix = "direct_archive",
                    upstreamGroup = "archive_peertube"
                ),

                // GROUP 1: NXSHA MULTI-LANGUAGE SERVERS
                verifiedServer("mbply", "MbPly-[Multi-Lang]", listOf("mbply"), ProviderGroup.GENERAL_MOVIES_SERIES, allCats, "https://nxsha.space", "nxsha_core"),
                verifiedServer("awsply", "AwsPly-[Multi-Lang] (IN)", listOf("awsply", "awsind"), ProviderGroup.GENERAL_MOVIES_SERIES, allCats, "https://nxsha.space", "nxsha_core"),
                verifiedServer("nitro", "Nitro - [Multi-Lang] (IN)", listOf("nitro"), ProviderGroup.GENERAL_MOVIES_SERIES, allCats, "https://nxsha.space", "nxsha_core"),
                verifiedServer("mahalala", "Mahalala - [Multi-Lang]", listOf("mahalala"), ProviderGroup.GENERAL_MOVIES_SERIES, allCats, "https://nxsha.space", "nxsha_core"),
                verifiedServer("vidhindi", "VidHindi (4K)", listOf("vidhindi", "em8"), ProviderGroup.GENERAL_MOVIES_SERIES, moviesSeries, "https://nxsha.space", "nxsha_core"),
                verifiedServer("castvid", "CastVid (IN)", listOf("castvid", "castle"), ProviderGroup.GENERAL_MOVIES_SERIES, moviesSeries, "https://nxsha.space", "nxsha_core"),
                verifiedServer("stremfx", "StremFx (IN)", listOf("stremfx", "streamflix"), ProviderGroup.GENERAL_MOVIES_SERIES, moviesSeries, "https://nxsha.space", "nxsha_core"),
                verifiedServer("multibill", "Multi-bill-[Multi-Lang]", listOf("multibill", "watchout"), ProviderGroup.GENERAL_MOVIES_SERIES, moviesSeries, "https://nxsha.space", "nxsha_core"),

                // GROUP 2: ANIME (Nxsha ZokoAnime + AniList GraphQL metadata)
                verifiedServer("zokoanime", "Nxsha ZokoAnime", listOf("zokoanime", "zoko"), ProviderGroup.ANIME_CARTOONS, animeOnly, "https://nxsha.space", "nxsha_core"),
                ManagedProviderState(
                    id = "nxsha_anilist_gql",
                    name = "AniList GraphQL API (Metadata Only)",
                    matchTokens = listOf("anilist"),
                    group = ProviderGroup.ANIME_CARTOONS,
                    categories = animeOnly,
                    enabled = true,
                    compatibilityStatus = ProviderCompatibilityStatus.METADATA_ONLY,
                    availabilityStatus = ProviderAvailabilityStatus.HEALTHY,
                    supportsMovies = true,
                    supportsTv = true,
                    supportedLanguages = listOf("Japanese"),
                    availableQualities = emptyList(),
                    repoSourceName = "https://graphql.anilist.co",
                    upstreamGroup = "metadata_only"
                ),

                // GROUP 3: FREE METADATA, SUBTITLES & OPTIONAL OTT APIS
                verifiedServer("tmdb_api", "TMDB API v3 (Primary Metadata)", listOf("tmdb"), ProviderGroup.ADDITIONAL, moviesSeries, "https://developer.themoviedb.org/docs", "metadata_only"),
                verifiedServer("tvmaze_api", "TVmaze Public API (CC BY-SA)", listOf("tvmaze"), ProviderGroup.ADDITIONAL, tvOnly, "https://www.tvmaze.com/api", "metadata_only"),
                verifiedServer("omdb_api", "OMDb API", listOf("omdb"), ProviderGroup.ADDITIONAL, moviesSeries, "https://www.omdbapi.com/", "metadata_only"),
                verifiedServer("opensubtitles_api", "OpenSubtitles REST API (Subtitles)", listOf("opensubtitles"), ProviderGroup.ADDITIONAL, allCats, "https://api.opensubtitles.com/api/v1", "metadata_only"),
                ManagedProviderState(
                    id = "watchmode_ott",
                    name = "Watchmode OTT Availability (India · Optional)",
                    matchTokens = listOf("watchmode"),
                    group = ProviderGroup.ADDITIONAL,
                    categories = moviesSeries,
                    enabled = false, // Disabled by default until free-plan India coverage is enabled by user
                    compatibilityStatus = ProviderCompatibilityStatus.METADATA_ONLY,
                    availabilityStatus = ProviderAvailabilityStatus.UNCHECKED,
                    supportsMovies = true,
                    supportsTv = true,
                    supportedLanguages = listOf("Hindi", "English"),
                    availableQualities = emptyList(),
                    repoSourceName = "https://api.watchmode.com/v1",
                    upstreamGroup = "metadata_only",
                    sharedUpstreamNote = "Official OTT links only · Disabled by default"
                )
            )
        }

        private fun verifiedServer(
            id: String,
            name: String,
            tokens: List<String>,
            group: ProviderGroup,
            categories: Set<ProviderCategory>,
            sourceName: String,
            upstreamGroup: String
        ): ManagedProviderState = ManagedProviderState(
            id = "nxsha_$id",
            name = name,
            matchTokens = tokens,
            group = group,
            categories = categories,
            enabled = true,
            compatibilityStatus = ProviderCompatibilityStatus.BUILT_IN_VERIFIED,
            availabilityStatus = ProviderAvailabilityStatus.HEALTHY,
            repoSourceName = sourceName,
            upstreamGroup = upstreamGroup
        )
    }
}
