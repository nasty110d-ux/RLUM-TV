package com.example.data.playback

import android.content.Context
import com.example.domain.provider.ProviderHealthCheck
import com.example.domain.provider.ProviderHealthStatus
import com.example.model.ProviderHubState
import com.example.model.ServerHealthStatus
import com.example.model.ServerProbeResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class ProviderGroup(val label: String) {
    PLAYBACK_PROVIDERS("Nxsha Streaming & Download Engine"),
    METADATA_SERVICES("TMDb & IMDb Poster/Release Metadata (Synced to Nxsha)")
}

enum class ProviderCategory(val label: String) {
    MOVIES("Movies"),
    WEB_SERIES("Web Series"),
    ANIME("Anime")
}

enum class ProviderCompatibilityStatus(val label: String, val isStreamableInApp: Boolean) {
    BUILT_IN_VERIFIED("Exclusive Nxsha Engine", true),
    METADATA_ONLY("Poster & Release Metadata Only", false),
    REQUIRES_REPO_SYNC("Pending Check", false),
    NOT_FOUND_IN_MANIFEST("Unavailable", false)
}

enum class ProviderAvailabilityStatus(val label: String) {
    UNCHECKED("Not Checked"),
    HEALTHY("Online"),
    SLOW("Slow"),
    DEGRADED("Degraded"),
    OFFLINE("Unavailable")
}

data class ManagedProviderState(
    val id: String,
    val name: String,
    val matchTokens: List<String>,
    val group: ProviderGroup,
    val categories: Set<ProviderCategory>,
    val enabled: Boolean,
    val compatibilityStatus: ProviderCompatibilityStatus,
    val availabilityStatus: ProviderAvailabilityStatus = ProviderAvailabilityStatus.UNCHECKED,
    val lastSuccessMs: Long = 0L,
    val responseTimeMs: Long = -1L,
    val errorCount: Int = 0,
    val lastError: String? = null,
    val repoSourceName: String? = null,
    val manifestVersion: Int? = 2,
    val supportsHindiHint: Boolean = true,
    val linkedServerIdPrefix: String? = null,
    val supportsMovies: Boolean = ProviderCategory.MOVIES in categories,
    val supportsTv: Boolean = ProviderCategory.WEB_SERIES in categories,
    val supportedLanguages: List<String> = listOf("Hindi", "Eng", "Default Audio"),
    val supportedSubtitles: List<String> = listOf("Hindi", "English"),
    val availableQualities: List<String> = listOf("480p", "720p", "1080p", "4K"),
    val upstreamGroup: String = "nxsha",
    val sharedUpstreamNote: String? = null
)

/**
 * Exclusive Nxsha Provider Registry & Live Health Monitor.
 *
 * Playback & download provider is strictly limited to:
 * - Nxsha (`nxsha` · `https://nxsha.space`)
 *
 * Starts in [ProviderAvailabilityStatus.UNCHECKED] until a real live health check
 * against `https://nxsha.space/api/ItsNitroX/servers?type=movie` or playback request runs.
 */
class ProviderRegistry(
    @Suppress("UNUSED_PARAMETER") context: Context? = null
) {
    private val _providers = MutableStateFlow(defaultCatalog())
    val providers: StateFlow<List<ManagedProviderState>> = _providers.asStateFlow()

    suspend fun loadSavedPreferences() {
        // Nxsha is the sole active provider and is always enabled.
    }

    suspend fun setProviderEnabled(providerId: String, enabled: Boolean) {
        if (providerId.equals(NxshaProvider.PROVIDER_ID, ignoreCase = true)) {
            // Nxsha is the sole streaming/downloading provider and remains enabled.
            return
        }
        _providers.value = _providers.value.map { p ->
            if (p.id == providerId) p.copy(enabled = enabled) else p
        }
    }

    fun isBuiltInServerEnabled(serverId: String): Boolean {
        val lower = serverId.lowercase(Locale.US)
        return lower.startsWith("nxsha") || lower.startsWith("offline_") || lower.startsWith("local_")
    }

    fun isProviderHealthy(providerId: String): Boolean {
        val p = _providers.value.firstOrNull { it.id == providerId } ?: return false
        return p.enabled && p.availabilityStatus in setOf(
            ProviderAvailabilityStatus.HEALTHY,
            ProviderAvailabilityStatus.SLOW
        )
    }

    fun recordProviderHealthChecks(checks: Map<String, ProviderHealthCheck>) {
        if (checks.isEmpty()) return
        _providers.value = _providers.value.map { provider ->
            val check = checks[provider.id] ?: return@map provider
            val mappedStatus = when (check.status) {
                ProviderHealthStatus.HEALTHY -> ProviderAvailabilityStatus.HEALTHY
                ProviderHealthStatus.SLOW -> ProviderAvailabilityStatus.SLOW
                ProviderHealthStatus.DEGRADED -> ProviderAvailabilityStatus.DEGRADED
                ProviderHealthStatus.UNAVAILABLE -> ProviderAvailabilityStatus.OFFLINE
                ProviderHealthStatus.UNCHECKED -> ProviderAvailabilityStatus.UNCHECKED
            }
            val succeeded = mappedStatus == ProviderAvailabilityStatus.HEALTHY ||
                mappedStatus == ProviderAvailabilityStatus.SLOW
            provider.copy(
                availabilityStatus = mappedStatus,
                lastSuccessMs = if (succeeded) check.checkedAtMs else provider.lastSuccessMs,
                responseTimeMs = if (succeeded) check.latencyMs else -1L,
                errorCount = if (succeeded) 0 else provider.errorCount + 1,
                lastError = if (succeeded) null else check.message.ifBlank { "Nxsha unavailable" },
                sharedUpstreamNote = if (succeeded && check.message.isNotBlank()) check.message else provider.sharedUpstreamNote
            )
        }
    }

    fun reconcileWithSyncedHubs(hubs: List<ProviderHubState>) {
        val nxshaHubs = hubs.filter {
            it.id == ApiHubManager.HUB_NXSHA_MOVIES || it.id == ApiHubManager.HUB_NXSHA_TV
        }
        if (nxshaHubs.isEmpty()) return
        val totalServers = nxshaHubs.flatMap { it.providers }.distinctBy { it.name.lowercase() }.size
        val bestLatency = nxshaHubs.mapNotNull { it.latencyMs.takeIf { l -> l > 0L } }.minOrNull() ?: -1L
        if (totalServers > 0) {
            _providers.value = _providers.value.map { p ->
                if (p.id == NxshaProvider.PROVIDER_ID && p.availabilityStatus == ProviderAvailabilityStatus.UNCHECKED) {
                    p.copy(
                        availabilityStatus = ProviderAvailabilityStatus.HEALTHY,
                        responseTimeMs = bestLatency,
                        lastSuccessMs = System.currentTimeMillis(),
                        sharedUpstreamNote = "$totalServers Nxsha servers synced · Hindi > Eng > Default Audio · 480p+"
                    )
                } else p
            }
        }
    }

    fun recordLiveProbes(probes: List<ServerProbeResult>) {
        if (probes.isEmpty()) return
        val now = System.currentTimeMillis()
        _providers.value = _providers.value.map { provider ->
            if (!provider.compatibilityStatus.isStreamableInApp) return@map provider
            val matching = probes.filter { probe ->
                probe.repoId.equals(provider.id, ignoreCase = true) ||
                    probe.serverId.startsWith("nxsha", ignoreCase = true)
            }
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
        val lower = serverId.lowercase(Locale.US)
        if (!lower.startsWith("nxsha")) return
        _providers.value = _providers.value.map { provider ->
            if (provider.id != NxshaProvider.PROVIDER_ID) return@map provider
            if (succeeded) {
                provider.copy(
                    availabilityStatus = ProviderAvailabilityStatus.HEALTHY,
                    lastSuccessMs = now,
                    errorCount = 0,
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
                    lastError = if (httpCode > 0) "Playback error (HTTP $httpCode)" else "Nxsha stream unavailable"
                )
            }
        }
    }

    companion object {
        fun validateRepositoryUrl(rawUrl: String): String? {
            val trimmed = rawUrl.trim()
            if (trimmed.isBlank()) return "URL cannot be empty"
            if (!trimmed.startsWith("https://", ignoreCase = true)) {
                return "Only HTTPS URLs are allowed"
            }
            if (trimmed.endsWith(".cs3", ignoreCase = true) ||
                trimmed.endsWith(".dex", ignoreCase = true) ||
                trimmed.endsWith(".jar", ignoreCase = true) ||
                trimmed.endsWith(".apk", ignoreCase = true)
            ) {
                return "Executable binaries are blocked for security."
            }
            if (trimmed.contains("jikan.moe", ignoreCase = true)) {
                return "Discontinued Jikan API is not supported."
            }
            return null
        }

        fun defaultCatalog(): List<ManagedProviderState> {
            val allCats = setOf(ProviderCategory.MOVIES, ProviderCategory.WEB_SERIES, ProviderCategory.ANIME)
            val moviesSeries = setOf(ProviderCategory.MOVIES, ProviderCategory.WEB_SERIES)

            return listOf(
                ManagedProviderState(
                    id = NxshaProvider.PROVIDER_ID,
                    name = "Nxsha",
                    matchTokens = listOf("nxsha", "nxsha.space"),
                    group = ProviderGroup.PLAYBACK_PROVIDERS,
                    categories = allCats,
                    enabled = true,
                    compatibilityStatus = ProviderCompatibilityStatus.BUILT_IN_VERIFIED,
                    availabilityStatus = ProviderAvailabilityStatus.UNCHECKED,
                    lastSuccessMs = 0L,
                    responseTimeMs = -1L,
                    repoSourceName = "https://nxsha.space · Movie & TV Embed API · Hindi > Eng > Default Audio · 480p+",
                    linkedServerIdPrefix = "nxsha_",
                    upstreamGroup = NxshaProvider.PROVIDER_ID,
                    sharedUpstreamNote = "Tap Check Nxsha Status to verify live server sync"
                ),
                metadataService("meta_tmdb", "TMDb Metadata (IDs synced to Nxsha)", moviesSeries, "Posters, cast & TMDb IDs for https://nxsha.space/embed"),
                metadataService("meta_cinemeta", "IMDb Catalogue (IDs synced to Nxsha)", moviesSeries, "IMDb tt... IDs for https://nxsha.space/embed")
            )
        }

        private fun metadataService(
            id: String,
            name: String,
            categories: Set<ProviderCategory>,
            note: String
        ): ManagedProviderState = ManagedProviderState(
            id = id,
            name = name,
            matchTokens = listOf(id),
            group = ProviderGroup.METADATA_SERVICES,
            categories = categories,
            enabled = true,
            compatibilityStatus = ProviderCompatibilityStatus.METADATA_ONLY,
            availabilityStatus = ProviderAvailabilityStatus.UNCHECKED,
            lastSuccessMs = 0L,
            responseTimeMs = -1L,
            supportedLanguages = emptyList(),
            supportedSubtitles = emptyList(),
            availableQualities = emptyList(),
            repoSourceName = note,
            upstreamGroup = "metadata_only",
            sharedUpstreamNote = "Poster & release metadata · Synced with Nxsha"
        )
    }
}
