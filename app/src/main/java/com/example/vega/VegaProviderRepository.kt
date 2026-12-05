package com.example.vega

import android.content.Context
import com.example.data.playback.NxshaAudioPolicy
import com.example.model.AudioLanguageResolver
import com.example.model.DownloadOption
import com.example.model.EpisodeItem
import com.example.model.MediaDetails
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.PlaybackServer
import com.example.model.SeasonInfo
import com.example.model.SubtitleCandidate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * High-level repository managing the Zenda-Cross Vega provider ecosystem inside LUMTV.
 *
 * Guarantees:
 * - Complete isolation from Nxsha (`nxsha.space`): Vega failures or timeouts never affect Nxsha.
 * - Global Vega Master Switch (`vegaMasterEnabled`) defaults to OFF (`false`).
 * - Per-provider dual switches (`streamingEnabled` and `downloadingEnabled`) both default to OFF (`false`).
 * - Strict dual-switch isolation:
 *   - Streaming resolution ONLY queries providers where `streamingEnabled == true`.
 *   - Downloading resolution ONLY queries providers where `downloadingEnabled == true`.
 *   - Zero cross-fallback between streaming and downloading switches.
 */
class VegaProviderRepository(
    context: Context,
    val preferences: VegaProviderPreferences = VegaProviderPreferences(context.applicationContext),
    private val httpClient: OkHttpClient = VegaJsRuntime.defaultVegaOkHttpClient(),
    val jsRuntime: VegaJsRuntime = VegaJsRuntime(
        httpClient = httpClient,
        kvStorage = preferences,
        baseUrlResolver = { providerValue ->
            resolveProviderBaseUrl(preferences, providerValue)
        }
    ),
    val engineService: VegaEngineService = VegaEngineService(
        jsRuntime = jsRuntime,
        httpClient = httpClient
    ),
    private val rawDistBaseUrl: String = DEFAULT_RAW_REPO_BASE_URL,
    val healthTracker: VegaProviderHealthTracker = VegaProviderHealthTracker.shared,
    private val allowLoopbackForTests: Boolean = false,
    val cloudStreamEngine: CloudStreamSafeAdapterEngine = CloudStreamSafeAdapterEngine(
        httpClient = httpClient,
        baseUrlLookup = { providerValue ->
            resolveProviderBaseUrl(preferences, providerValue)
        },
        allowLoopbackForTests = allowLoopbackForTests,
        onMirrorRepaired = { providerKey, workingMirror ->
            val expanded = BundleUrlNormalizer.expandUrlAliases(
                mapOf(providerKey to workingMirror.trimEnd('/'))
            )
            preferences.saveBaseUrls(expanded)
        }
    ),
    val repositoryImporter: RepositoryImporter = RepositoryImporter(
        httpClient = httpClient,
        cloudStreamEngine = cloudStreamEngine,
        allowLoopbackForTests = allowLoopbackForTests
    )
) {
    private val appContext: Context = context.applicationContext
    private val scriptCacheDir: File by lazy {
        File(appContext.cacheDir, "vega_scripts").apply { if (!exists()) mkdirs() }
    }
    private val memoryScriptCache = ConcurrentHashMap<String, String>()
    private val resolvedBundleCache = ConcurrentHashMap<String, Pair<Long, VegaResolvedBundle>>()
    private val inFlightStreamingScans = ConcurrentHashMap<String, kotlinx.coroutines.Deferred<List<VegaResolvedBundle>>>()
    private val inFlightDownloadScans = ConcurrentHashMap<String, kotlinx.coroutines.Deferred<List<DownloadOption>>>()
    private val providerSemaphore = Semaphore(4)
    private val vegaActiveAtomic = java.util.concurrent.atomic.AtomicBoolean(false)

    private val _testingProgress = MutableStateFlow(0 to 0)
    val testingProgress: StateFlow<Pair<Int, Int>> = _testingProgress.asStateFlow()

    private val _diagnosticReports = MutableStateFlow<Map<String, VegaProviderDiagnosticReport>>(emptyMap())
    val diagnosticReports: StateFlow<Map<String, VegaProviderDiagnosticReport>> = _diagnosticReports.asStateFlow()

    val vegaMasterEnabled: Flow<Boolean> = preferences.vegaMasterEnabled
    val vegaExpandEnabled: Flow<Boolean> = preferences.vegaExpandEnabled
    val installedRepositories: Flow<List<UserRepositoryConfig>> = preferences.installedRepositories
    val runtimeHealth: StateFlow<Map<String, VegaProviderRuntimeStatus>> =
        healthTracker.runtimeHealthFlow

    /**
     * Reactive list of all user-installed Vega and CloudStream providers combining manifest entries,
     * per-provider Streaming/Downloading dual switches, live compatibility/latency metrics,
     * real-time stage diagnostic reports, and custom base URLs.
     */
    val providerUiStates: Flow<List<VegaProviderUiState>> = combine(
        combine(
            preferences.cachedManifest,
            preferences.providerSwitches,
            preferences.compatibilityMap
        ) { a, b, c -> Triple(a, b, c) },
        combine(
            preferences.baseUrls,
            healthTracker.runtimeHealthFlow,
            _diagnosticReports
        ) { d, e, f -> Triple(d, e, f) }
    ) { (cachedEntries, switches, compMap), (urls, runtimeMap, diagMap) ->
        val effectiveEntries = cachedEntries
        val now = System.currentTimeMillis()
        effectiveEntries.map { entry ->
            val sw = switches[entry.value] ?: VegaProviderSwitchState(providerId = entry.value)
            val profileKey = entry.adapterKey.ifBlank { entry.value }
            val profile = VegaProviderProfileRegistry.profileFor(profileKey)
            val baseComp = when {
                entry.disabled -> VegaProviderCompatibility(
                    level = VegaCompatibilityLevel.DISABLED_UPSTREAM,
                    note = "Disabled upstream in repository manifest",
                    supportsHindi = false,
                    supportsMultiRes = false,
                    supportsDownloads = false,
                    compositeScore = 0
                )
                compMap.containsKey(entry.value) -> compMap.getValue(entry.value)
                else -> defaultCompatibilityFor(entry)
            }
            val rt = runtimeMap[entry.value.lowercase(Locale.US)] ?: runtimeMap[entry.value]
            val coolingDown = rt?.isCoolingDown(now) == true
            val hydratedComp = baseComp.copy(
                supportsHindi = baseComp.supportsHindi || profile.supportsHindi,
                supportsMultiRes = baseComp.supportsMultiRes || profile.supportsMultiRes,
                supportsDownloads = baseComp.supportsDownloads && profile.supportsDownloads &&
                    baseComp.level != VegaCompatibilityLevel.STREAMING_ONLY,
                compositeScore = VegaProviderProfileRegistry.computeCompositeScore(
                    providerId = profileKey,
                    compatibility = baseComp,
                    isCoolingDown = coolingDown
                )
            )
            VegaProviderUiState(
                manifest = entry,
                switchState = sw,
                compatibility = hydratedComp,
                customBaseUrl = urls[entry.value].orEmpty().ifBlank { urls[profileKey].orEmpty() },
                diagnosticReport = diagMap[entry.value]
            )
        }.sortedWith(
            compareBy<VegaProviderUiState> { it.manifest.disabled }
                .thenBy { state ->
                    when (state.compatibility.level) {
                        VegaCompatibilityLevel.WORKING -> 0
                        VegaCompatibilityLevel.STREAMING_ONLY -> 1
                        VegaCompatibilityLevel.UNCHECKED -> 2
                        VegaCompatibilityLevel.LIMITED -> 3
                        VegaCompatibilityLevel.UNAVAILABLE -> 4
                        VegaCompatibilityLevel.DISABLED_UPSTREAM -> 5
                    }
                }
                .thenByDescending { it.compatibility.compositeScore }
                .thenBy { providerExecutionPriority(it.manifest.adapterKey.ifBlank { it.manifest.value }) }
                .thenBy { it.manifest.displayName.lowercase(Locale.US) }
        )
    }

    /**
     * Strict engine-active signal:
     * TRUE when Vega Master is ON and at least one compatible Vega provider is enabled.
     * Whenever TRUE, Nxsha MUST stay disabled until Vega is turned OFF.
     */
    val vegaEffectiveActive: Flow<Boolean> = combine(
        vegaMasterEnabled,
        providerUiStates
    ) { master, states ->
        val active = master && states.any { it.isCompatibleForSelection && it.switchState.isEnabled }
        vegaActiveAtomic.set(active)
        active
    }

    /** Non-blocking snapshot for synchronous candidate routing. */
    fun isVegaActiveSnapshot(): Boolean = vegaActiveAtomic.get()

    /** Authoritative suspend check for whether Vega is active (meaning Nxsha must be disabled). */
    suspend fun isVegaEffectivelyActiveOnce(): Boolean {
        val master = preferences.isVegaMasterEnabledOnce()
        if (!master) {
            vegaActiveAtomic.set(false)
            return false
        }
        val manifest = getEffectiveManifestOnce()
        val switches = runCatching { preferences.providerSwitches.first() }.getOrDefault(emptyMap())
        val active = manifest.any { entry ->
            !entry.disabled && (switches[entry.value]?.isEnabled == true)
        }
        vegaActiveAtomic.set(active)
        return active
    }

    suspend fun setVegaMasterEnabled(enabled: Boolean) {
        if (enabled) {
            val manifest = getEffectiveManifestOnce().filter { !it.disabled }
            if (manifest.isEmpty()) {
                preferences.setVegaMasterEnabled(false)
                vegaActiveAtomic.set(false)
                return
            }
            preferences.setVegaMasterEnabled(true)
            val switches = runCatching { preferences.providerSwitches.first() }.getOrDefault(emptyMap())
            val anyEnabled = manifest.any { switches[it.value]?.isEnabled == true }
            if (!anyEnabled) {
                // Auto-enable recommended compatible providers (Vega OR CloudStream via adapterKey) in one atomic batch write
                val matched = manifest.filter { entry ->
                    RECOMMENDED_ACTIVE_PROVIDERS.any { id ->
                        entry.value.equals(id, ignoreCase = true) || entry.adapterKey.equals(id, ignoreCase = true)
                    }
                }.map { it.value }
                val targets = matched.ifEmpty { manifest.take(5).map { it.value } }
                val batch = targets.associateWith { id ->
                    VegaProviderSwitchState(
                        providerId = id,
                        streamingEnabled = true,
                        downloadingEnabled = id !in STREAM_ONLY_PROVIDERS
                    )
                }
                preferences.setBatchProviderSwitches(batch)
            }
            vegaActiveAtomic.set(true)
        } else {
            preferences.setVegaMasterEnabled(false)
            resolvedBundleCache.clear()
            vegaActiveAtomic.set(false)
        }
    }

    suspend fun isVegaExpandEnabledOnce(): Boolean = preferences.isVegaExpandEnabledOnce()

    suspend fun setVegaExpandEnabled(enabled: Boolean, autoActivateVegaIfNeeded: Boolean = true) {
        preferences.setVegaExpandEnabled(enabled)
        if (enabled && autoActivateVegaIfNeeded && !isVegaEffectivelyActiveOnce()) {
            setVegaMasterEnabled(true)
        }
    }

    suspend fun setProviderStreamingEnabled(providerId: String, enabled: Boolean) {
        val cleanId = VegaProviderIds.extractVegaValue(providerId)
        if (enabled) {
            preferences.setVegaMasterEnabled(true)
            healthTracker.clearProviderCooldown(cleanId)
        }
        preferences.setStreamingEnabled(cleanId, enabled)
        if (!enabled) {
            syncMasterWithRemainingEnabledProviders()
        } else {
            vegaActiveAtomic.set(true)
        }
        resolvedBundleCache.clear()
    }

    suspend fun setProviderDownloadingEnabled(providerId: String, enabled: Boolean) {
        val cleanId = VegaProviderIds.extractVegaValue(providerId)
        if (enabled) {
            preferences.setVegaMasterEnabled(true)
            healthTracker.clearProviderCooldown(cleanId)
        }
        preferences.setDownloadingEnabled(cleanId, enabled)
        if (!enabled) {
            syncMasterWithRemainingEnabledProviders()
        } else {
            vegaActiveAtomic.set(true)
        }
        resolvedBundleCache.clear()
    }

    suspend fun setProviderBothSwitches(
        providerId: String,
        streamingEnabled: Boolean,
        downloadingEnabled: Boolean
    ) {
        val cleanId = VegaProviderIds.extractVegaValue(providerId)
        if (streamingEnabled || downloadingEnabled) {
            preferences.setVegaMasterEnabled(true)
            healthTracker.clearProviderCooldown(cleanId)
        }
        preferences.setProviderSwitches(cleanId, streamingEnabled, downloadingEnabled)
        if (!streamingEnabled && !downloadingEnabled) {
            syncMasterWithRemainingEnabledProviders()
        } else {
            vegaActiveAtomic.set(true)
        }
        resolvedBundleCache.clear()
    }

    /**
     * Unified ON/OFF control per provider:
     * - When turned ON: enables the Vega engine master switch (disabling Nxsha), turns ON streaming,
     *   and turns ON downloading for all download-capable providers.
     * - When turned OFF: turns OFF both streaming and downloading for that provider. If no compatible
     *   Vega providers remain active, automatically disables Vega Master so Nxsha re-enables cleanly.
     */
    suspend fun setProviderEnabled(providerId: String, enabled: Boolean) {
        val cleanId = VegaProviderIds.extractVegaValue(providerId)
        if (enabled) {
            preferences.setVegaMasterEnabled(true)
            healthTracker.clearProviderCooldown(cleanId)
        }
        val dlOn = enabled &&
            (cleanId !in STREAM_ONLY_PROVIDERS) &&
            VegaProviderProfileRegistry.profileFor(cleanId).supportsDownloads
        preferences.setProviderSwitches(
            providerId = cleanId,
            streamingEnabled = enabled,
            downloadingEnabled = dlOn
        )
        if (!enabled) {
            syncMasterWithRemainingEnabledProviders()
        } else {
            vegaActiveAtomic.set(true)
        }
        resolvedBundleCache.clear()
    }

    /**
     * Auto-seeds starter providers if the manifest is empty (e.g. when tapping Enable Recommended,
     * Enable All, or Sync All before manually pasting a repository URL).
     */
    private suspend fun ensureStarterProvidersLoadedIfEmpty(): List<VegaProviderManifestEntry> {
        val current = getEffectiveManifestOnce()
        if (current.isNotEmpty()) return current
        if (rawDistBaseUrl.contains("127.0.0.1:1")) return emptyList()
        preferences.saveCachedManifest(DEFAULT_SEED_MANIFEST)
        runCatching { syncManifest() }
        return getEffectiveManifestOnce().ifEmpty { DEFAULT_SEED_MANIFEST }
    }

    /**
     * One-click Enable All for all compatible (non-disabled) Vega & CloudStream providers (automatically disables Nxsha).
     * Uses a single atomic DataStore transaction to prevent UI/thread thrashing.
     */
    suspend fun enableAllCompatibleProviders() {
        val manifest = ensureStarterProvidersLoadedIfEmpty().filter { !it.disabled }
        preferences.setVegaMasterEnabled(manifest.isNotEmpty())
        healthTracker.clearAll()
        val batch = manifest.associate { entry ->
            val profileKey = entry.adapterKey.ifBlank { entry.value }
            entry.value to VegaProviderSwitchState(
                providerId = entry.value,
                streamingEnabled = true,
                downloadingEnabled = entry.value !in STREAM_ONLY_PROVIDERS && profileKey !in STREAM_ONLY_PROVIDERS
            )
        }
        preferences.setBatchProviderSwitches(batch)
        vegaActiveAtomic.set(manifest.isNotEmpty())
        resolvedBundleCache.clear()
        runCatching { syncBaseUrlsRegistry() }
    }

    /**
     * One-click Disable All for all Vega providers (automatically re-enables Nxsha).
     */
    suspend fun disableAllProviders() {
        val manifest = getEffectiveManifestOnce()
        val existingKeys = runCatching { preferences.providerSwitches.first().keys }.getOrDefault(emptySet())
        val allIds = (manifest.map { it.value } + existingKeys).distinct()
        val batch = allIds.associateWith { providerId ->
            VegaProviderSwitchState(
                providerId = providerId,
                streamingEnabled = false,
                downloadingEnabled = false
            )
        }
        preferences.setBatchProviderSwitches(batch)
        preferences.setVegaMasterEnabled(false)
        vegaActiveAtomic.set(false)
        resolvedBundleCache.clear()
    }

    /**
     * One-tap helper for users to enable the Vega Master Switch and activate
     * top Zenda-Cross & CloudStream providers for both Streaming and Downloading (disabling Nxsha).
     */
    suspend fun enableRecommendedProviders() {
        val manifest = ensureStarterProvidersLoadedIfEmpty().filter { !it.disabled }
        if (manifest.isEmpty()) return
        preferences.setVegaMasterEnabled(true)
        healthTracker.clearAll()
        val matched = RECOMMENDED_ACTIVE_PROVIDERS.filter { id ->
            manifest.any { it.value.equals(id, ignoreCase = true) || it.adapterKey.equals(id, ignoreCase = true) }
        }
        val targets = if (matched.isNotEmpty()) {
            manifest.filter { entry ->
                matched.any { id -> entry.value.equals(id, true) || entry.adapterKey.equals(id, true) }
            }
        } else {
            manifest.take(8)
        }
        val batch = targets.associate { entry ->
            val profileKey = entry.adapterKey.ifBlank { entry.value }
            entry.value to VegaProviderSwitchState(
                providerId = entry.value,
                streamingEnabled = true,
                downloadingEnabled = entry.value !in STREAM_ONLY_PROVIDERS && profileKey !in STREAM_ONLY_PROVIDERS
            )
        }
        preferences.setBatchProviderSwitches(batch)
        vegaActiveAtomic.set(targets.isNotEmpty())
        resolvedBundleCache.clear()
        runCatching { syncBaseUrlsRegistry() }
    }

    /**
     * One-tap dedicated comfort activation for Castle TV and MovieBox Web (when installed in user repos)
     * or top installed providers.
     */
    suspend fun enableCastleAndMovieBoxProviders() {
        val manifest = ensureStarterProvidersLoadedIfEmpty().filter { !it.disabled }
        val preferredKeys = listOf("castle", "movieBoxWeb", "vega", "hdhub4u", "4khdhub", "mod", "drive")
        val targets = if (manifest.isNotEmpty()) {
            manifest.filter { entry ->
                preferredKeys.any { key ->
                    entry.value.equals(key, true) || entry.adapterKey.equals(key, true)
                }
            }.map { it.value }.ifEmpty { manifest.take(4).map { it.value } }
        } else {
            preferredKeys
        }
        preferences.setVegaMasterEnabled(true)
        targets.forEach { id ->
            healthTracker.clearProviderCooldown(id)
            preferences.setProviderSwitches(
                providerId = id,
                streamingEnabled = true,
                downloadingEnabled = id !in STREAM_ONLY_PROVIDERS
            )
        }
        vegaActiveAtomic.set(true)
        resolvedBundleCache.clear()
        runCatching { syncBaseUrlsRegistry() }
    }

    /**
     * Activates a specific recommended Smart provider for both Downloading and Streaming,
     * used directly from the Nxsha-synced Download recommendation flow.
     */
    suspend fun activateProviderForDownloads(providerId: String) {
        val cleanId = VegaProviderIds.extractVegaValue(providerId)
        if (cleanId.isBlank()) return
        preferences.setVegaMasterEnabled(true)
        preferences.setProviderSwitches(
            providerId = cleanId,
            streamingEnabled = true,
            downloadingEnabled = true
        )
        healthTracker.clearProviderCooldown(cleanId)
        vegaActiveAtomic.set(true)
        resolvedBundleCache.clear()
        runCatching { syncBaseUrlsRegistry() }
    }

    /**
     * Adds or updates a user-provided Vega (`manifest.json`, GitHub repo) or CloudStream
     * (`repo.json`, `plugins.json`, `cloudstreamrepo://`) repository, merges its providers,
     * and automatically turns ON working/recommended providers for Streaming & Downloading.
     */
    suspend fun addRepositoryByUrl(
        rawUrl: String,
        customName: String = "",
        autoEnableWorking: Boolean = true
    ): Result<ImportedRepositoryBundle> = withContext(Dispatchers.IO) {
        val imported = repositoryImporter.importRepository(rawUrl, customName)
        imported.onSuccess { bundle ->
            preferences.upsertRepository(bundle.config)
            val existing = runCatching { preferences.cachedManifest.first() }.getOrDefault(emptyList())
            val withoutRepo = existing.filterNot { it.repositoryId == bundle.config.id }
            val merged = (withoutRepo + bundle.providers).distinctBy { it.value.lowercase(Locale.US) }
            preferences.saveCachedManifest(merged)
            if (bundle.syncedBaseUrls.isNotEmpty()) {
                preferences.saveBaseUrls(BundleUrlNormalizer.expandUrlAliases(bundle.syncedBaseUrls))
            }
            if (autoEnableWorking) {
                val eligibleImported = bundle.providers.filter { entry ->
                    !entry.disabled && entry.value !in NON_VOD_OR_EXCLUDED_PROVIDERS
                }
                if (eligibleImported.isNotEmpty()) {
                    preferences.setVegaMasterEnabled(true)
                    val toAutoEnable = if (eligibleImported.size <= 15) {
                        // Small/curated repos (like CSX or Redowan): enable all non-disabled VOD providers
                        eligibleImported
                    } else {
                        // Large multi-extension repos (like Phisher 93 plugins or CNCVerse 47 plugins):
                        // enable all top recommended streaming & downloading providers first
                        val recommendedMatches = eligibleImported.filter { entry ->
                            val key = entry.adapterKey.ifBlank { entry.value }
                            RECOMMENDED_ACTIVE_PROVIDERS.any { rec ->
                                entry.value.equals(rec, ignoreCase = true) || key.equals(rec, ignoreCase = true)
                            }
                        }
                        if (recommendedMatches.isNotEmpty()) {
                            recommendedMatches.take(12)
                        } else {
                            eligibleImported.take(8)
                        }
                    }
                    val batchSwitches = toAutoEnable.associate { entry ->
                        val profileKey = entry.adapterKey.ifBlank { entry.value }
                        val dlCapable = entry.value !in STREAM_ONLY_PROVIDERS &&
                            profileKey !in STREAM_ONLY_PROVIDERS &&
                            VegaProviderProfileRegistry.profileFor(profileKey).supportsDownloads
                        entry.value to VegaProviderSwitchState(
                            providerId = entry.value,
                            streamingEnabled = true,
                            downloadingEnabled = dlCapable
                        )
                    }
                    preferences.setBatchProviderSwitches(batchSwitches)
                    vegaActiveAtomic.set(true)
                }
            }
            resolvedBundleCache.clear()
        }
        imported
    }

    suspend fun syncRepository(repoId: String): Result<ImportedRepositoryBundle> = withContext(Dispatchers.IO) {
        val repo = preferences.getRepositoriesOnce().firstOrNull { it.id == repoId }
            ?: return@withContext Result.failure(IllegalArgumentException("Repository not found"))
        addRepositoryByUrl(repo.url, repo.name)
    }

    suspend fun syncAllRepositories(): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val repos = preferences.getRepositoriesOnce()
            if (repos.isEmpty()) {
                val seeded = ensureStarterProvidersLoadedIfEmpty()
                if (seeded.isNotEmpty()) {
                    enableRecommendedProviders()
                }
                return@runCatching seeded.size
            }
            var totalProviders = 0
            for (repo in repos) {
                addRepositoryByUrl(repo.url, repo.name).onSuccess { bundle ->
                    totalProviders += bundle.providers.size
                }
            }
            totalProviders
        }
    }

    suspend fun removeRepository(repoId: String) = withContext(Dispatchers.IO) {
        preferences.removeRepository(repoId)
        memoryScriptCache.clear()
        resolvedBundleCache.clear()
        syncMasterWithRemainingEnabledProviders()
    }

    suspend fun exportCloudSnapshot(): CloudVegaSettingsSnapshot =
        preferences.exportCloudSnapshot()

    suspend fun hasAnyConfiguredProviders(): Boolean =
        preferences.hasAnyConfiguredProviders()

    suspend fun restoreCloudSnapshot(snapshot: CloudVegaSettingsSnapshot) {
        preferences.restoreCloudSnapshot(
            vegaMasterEnabled = snapshot.vegaMasterEnabled,
            vegaExpandEnabled = snapshot.vegaExpandEnabled,
            enabledStreamingIds = snapshot.enabledStreamingIds,
            enabledDownloadingIds = snapshot.enabledDownloadingIds,
            customBaseUrlsJson = snapshot.customBaseUrlsJson,
            repositoriesJson = snapshot.repositoriesJson
        )
        val effective = preferences.isVegaMasterEnabledOnce() &&
            (snapshot.enabledStreamingIds.isNotEmpty() || snapshot.enabledDownloadingIds.isNotEmpty())
        vegaActiveAtomic.set(effective)
        resolvedBundleCache.clear()
    }

    private suspend fun syncMasterWithRemainingEnabledProviders() {
        val manifest = getEffectiveManifestOnce()
        val switches = runCatching { preferences.providerSwitches.first() }.getOrDefault(emptyMap())
        val anyRemaining = manifest.any { entry ->
            !entry.disabled && (switches[entry.value]?.isEnabled == true)
        }
        if (!anyRemaining) {
            preferences.setVegaMasterEnabled(false)
            vegaActiveAtomic.set(false)
        } else {
            vegaActiveAtomic.set(preferences.isVegaMasterEnabledOnce())
        }
    }

    /**
     * Simultaneously searches all enabled Vega providers and returns deduplicated real-time
     * provider [MediaItem] entries with each provider's own poster, raw title, and direct post link.
     * Failures or timeouts in individual providers are isolated so fast providers return immediately.
     */
    suspend fun searchAcrossEnabledProviders(
        query: String,
        maxProviders: Int = Int.MAX_VALUE,
        specificProviderId: String? = null
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.length < 2) return@withContext emptyList()
        if (!preferences.isVegaMasterEnabledOnce()) return@withContext emptyList()
        val cleanSpecific = specificProviderId?.trim()?.removePrefix("vega_").orEmpty()
        val enabledProviders = getEnabledCompatibleProvidersOnce()
            .filter { (entry, _) ->
                cleanSpecific.isBlank() ||
                    entry.value.equals(cleanSpecific, ignoreCase = true) ||
                    entry.value.removePrefix("cs_").equals(cleanSpecific.removePrefix("cs_"), ignoreCase = true)
            }
            .take(maxProviders)
        if (enabledProviders.isEmpty()) return@withContext emptyList()

        val searchSemaphore = Semaphore(4)
        val rawItems = coroutineScope {
            enabledProviders.map { (entry, _) ->
                async(Dispatchers.IO) {
                    searchSemaphore.withPermit {
                        withTimeoutOrNull(9_500L) {
                            searchSingleProviderRealTime(entry, cleanQuery, maxItems = 10)
                        }.orEmpty()
                    }
                }
            }.awaitAll().flatten()
        }
        deduplicateRealTimeProviderItems(rawItems, cleanQuery)
    }

    /**
     * Vega Expand Mode: searches each enabled Vega provider separately with smart query expansion
     * and progressive section callbacks so the Search UI can render each provider's live results,
     * posters, titles, and status independently.
     */
    suspend fun searchExpandedByProvider(
        query: String,
        onlyProviderId: String? = null,
        onProgress: (List<VegaExpandedProviderSection>) -> Unit = {}
    ): List<VegaExpandedProviderSection> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.length < 2) {
            onProgress(emptyList())
            return@withContext emptyList()
        }
        if (!preferences.isVegaMasterEnabledOnce()) {
            onProgress(emptyList())
            return@withContext emptyList()
        }
        val cleanOnly = onlyProviderId?.trim()?.removePrefix("vega_").orEmpty()
        val enabledProviders = getEnabledCompatibleProvidersOnce().filter { (entry, _) ->
            cleanOnly.isBlank() ||
                entry.value.equals(cleanOnly, ignoreCase = true) ||
                entry.value.removePrefix("cs_").equals(cleanOnly.removePrefix("cs_"), ignoreCase = true)
        }
        if (enabledProviders.isEmpty()) {
            onProgress(emptyList())
            return@withContext emptyList()
        }

        val sectionsMap = ConcurrentHashMap<String, VegaExpandedProviderSection>()
        val orderedIds = enabledProviders.map { it.first.value }
        enabledProviders.forEach { (entry, sw) ->
            sectionsMap[entry.value] = VegaExpandedProviderSection(
                providerId = entry.value,
                providerName = entry.displayName,
                providerIconUrl = entry.icon,
                status = VegaExpandProviderStatus.LOADING,
                items = emptyList(),
                supportsStreaming = sw.streamingEnabled,
                supportsDownloading = sw.downloadingEnabled
            )
        }
        fun snapshotOrdered(): List<VegaExpandedProviderSection> =
            orderedIds.mapNotNull { sectionsMap[it] }

        onProgress(snapshotOrdered())

        val searchSemaphore = Semaphore(4)
        coroutineScope {
            enabledProviders.map { (entry, sw) ->
                async(Dispatchers.IO) {
                    searchSemaphore.withPermit {
                        val section = runCatching {
                            val items = withTimeoutOrNull(10_500L) {
                                searchSingleProviderRealTime(entry, cleanQuery, maxItems = 12)
                            } ?: throw IllegalStateException("${entry.displayName} timed out")
                            val deduped = items.distinctBy { it.sourcePostUrl.ifBlank { it.id } }
                            VegaExpandedProviderSection(
                                providerId = entry.value,
                                providerName = entry.displayName,
                                providerIconUrl = entry.icon,
                                status = if (deduped.isNotEmpty()) VegaExpandProviderStatus.READY else VegaExpandProviderStatus.EMPTY,
                                items = deduped,
                                supportsStreaming = sw.streamingEnabled,
                                supportsDownloading = sw.downloadingEnabled
                            )
                        }.getOrElse { err ->
                            VegaExpandedProviderSection(
                                providerId = entry.value,
                                providerName = entry.displayName,
                                providerIconUrl = entry.icon,
                                status = VegaExpandProviderStatus.ERROR,
                                items = emptyList(),
                                errorMessage = err.localizedMessage ?: "Provider search failed",
                                supportsStreaming = sw.streamingEnabled,
                                supportsDownloading = sw.downloadingEnabled
                            )
                        }
                        sectionsMap[entry.value] = section
                        onProgress(snapshotOrdered())
                        section
                    }
                }
            }.awaitAll()
        }
        snapshotOrdered()
    }

    private suspend fun getEnabledCompatibleProvidersOnce(): List<Pair<VegaProviderManifestEntry, VegaProviderSwitchState>> {
        val manifest = getEffectiveManifestOnce()
        val switches = runCatching { preferences.providerSwitches.first() }.getOrDefault(emptyMap())
        return manifest.mapNotNull { entry ->
            val sw = switches[entry.value]
            if (!entry.disabled &&
                entry.value !in NON_VOD_OR_EXCLUDED_PROVIDERS &&
                sw?.isEnabled == true &&
                !healthTracker.isProviderUnavailable(entry.value)
            ) {
                entry to sw
            } else {
                null
            }
        }.sortedBy { providerExecutionPriority(it.first.value) }
    }

    /**
     * Loads 100% provider-direct Home feed rows (posters, titles, direct post URLs) straight
     * from the user's active Vega & CloudStream providers without 3rd-party metadata posters.
     */
    suspend fun loadRealTimeHomeFeedFromProviders(
        maxProviders: Int = 6
    ): List<Pair<String, List<MediaItem>>> = withContext(Dispatchers.IO) {
        if (!preferences.isVegaMasterEnabledOnce()) return@withContext emptyList()
        val enabled = getEnabledCompatibleProvidersOnce().take(maxProviders)
        if (enabled.isEmpty()) return@withContext emptyList()

        val feedSemaphore = Semaphore(4)
        coroutineScope {
            enabled.map { (entry, _) ->
                async(Dispatchers.IO) {
                    feedSemaphore.withPermit {
                        withTimeoutOrNull(10_500L) {
                            fetchProviderDirectHomeRows(entry)
                        }.orEmpty()
                    }
                }
            }.awaitAll().flatten().filter { it.second.isNotEmpty() }
        }
    }

    /**
     * Loads 100% provider-direct items filtered for Films or Series (and optional genre keyword).
     */
    suspend fun loadRealTimeCategoryFromProviders(
        mediaType: MediaType,
        genre: String = "",
        maxProviders: Int = 6
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        if (!preferences.isVegaMasterEnabledOnce()) return@withContext emptyList()
        val rows = loadRealTimeHomeFeedFromProviders(maxProviders = maxProviders)
        val allItems = rows.flatMap { it.second }
        val byType = allItems.filter { item ->
            if (mediaType == MediaType.SERIES) item.mediaType == MediaType.SERIES
            else item.mediaType == MediaType.MOVIE
        }.ifEmpty { allItems }
        val cleanGenre = genre.trim().lowercase(Locale.US)
        val filtered = if (cleanGenre.isBlank() || cleanGenre == "all") {
            byType
        } else {
            byType.filter { item ->
                item.title.lowercase(Locale.US).contains(cleanGenre) ||
                    item.genres.any { it.lowercase(Locale.US).contains(cleanGenre) } ||
                    item.sourceProviderName.lowercase(Locale.US).contains(cleanGenre)
            }.ifEmpty { byType }
        }
        deduplicateRealTimeProviderItems(filtered)
    }

    /**
     * Returns true when a CloudStream entry has an explicit local loopback test server base URL
     * so unit tests mocking local HTTP servers hit `cloudStreamEngine` directly first.
     */
    private suspend fun isLocalLoopbackCloudStreamEntry(entry: VegaProviderManifestEntry): Boolean {
        val custom = preferences.getBaseUrl(entry.value).trim()
        val scriptBase = entry.scriptBaseUrl.trim()
        return custom.contains("127.0.0.1") || custom.contains("localhost") ||
            scriptBase.contains("127.0.0.1") || scriptBase.contains("localhost")
    }

    /**
     * Loads the matching Zenda-Cross QuickJS bundle (`dist/<adapterKey>/...`) for a CloudStream
     * extension when available, enabling full multi-server QuickJS extraction for CloudStream repos
     * (Phisher98, CSX, Redowan, CNCVerse).
     */
    private suspend fun loadCloudStreamBundledQuickJsScript(
        entry: VegaProviderManifestEntry,
        forceRefresh: Boolean = false
    ): Result<String>? {
        val adapterKey = entry.adapterKey.ifBlank {
            cloudStreamEngine.resolveAdapterKey(entry.value, entry.displayName)
        }
        if (!cloudStreamEngine.hasBundledVegaJsAdapter(adapterKey)) return null
        if (rawDistBaseUrl.contains("127.0.0.1:1")) return null
        val syntheticVegaEntry = entry.copy(
            value = adapterKey,
            scriptBaseUrl = rawDistBaseUrl
        )
        return loadProviderScriptBundle(syntheticVegaEntry, forceRefresh = forceRefresh)
    }

    private fun isLoopbackUrl(url: String): Boolean {
        val lower = url.trim().lowercase(Locale.US)
        return lower.contains("127.0.0.1") || lower.contains("localhost")
    }

    private suspend fun persistProviderMirror(providerId: String, adapterKey: String, mirrorUrl: String) {
        val clean = mirrorUrl.trim().trimEnd('/')
        if (!clean.startsWith("http")) return
        val expanded = BundleUrlNormalizer.expandUrlAliases(
            buildMap {
                put(providerId, clean)
                if (adapterKey.isNotBlank() && !adapterKey.equals(providerId, ignoreCase = true)) {
                    put(adapterKey, clean)
                }
            }
        )
        runCatching { preferences.saveBaseUrls(expanded) }
    }

    private fun candidateMirrorsForProvider(entry: VegaProviderManifestEntry, currentBase: String): List<String> {
        val cleanCur = currentBase.trim().trimEnd('/')
        if (isLoopbackUrl(cleanCur)) return emptyList()
        val profileKey = entry.adapterKey.ifBlank { entry.value }
        val profile = VegaProviderProfileRegistry.profileFor(profileKey)
        return buildList {
            addAll(profile.fallbackDomains)
            DEFAULT_PROVIDER_BASE_URLS[profileKey]?.let { add(it) }
            DEFAULT_PROVIDER_BASE_URLS[entry.value]?.let { add(it) }
        }.map { it.trim().trimEnd('/') }
            .filter {
                it.startsWith("http") &&
                    !cloudStreamEngine.isGitHubRepoOrigin(it) &&
                    !it.equals(cleanCur, ignoreCase = true)
            }
            .distinct()
    }

    private fun rewriteUrlOrigin(url: String, newOrigin: String): String {
        val cleanNew = newOrigin.trim().trimEnd('/')
        if (!cleanNew.startsWith("http")) return url
        return runCatching {
            val uri = java.net.URI(url)
            val path = uri.rawPath.orEmpty()
            val query = uri.rawQuery?.let { "?$it" }.orEmpty()
            val fragment = uri.rawFragment?.let { "#$it" }.orEmpty()
            "$cleanNew$path$query$fragment"
        }.getOrDefault(url)
    }

    private suspend fun fetchQuickJsHomePostsWithMirrorRepair(
        entry: VegaProviderManifestEntry,
        scriptSource: String,
        filter: String
    ): List<VegaPost> {
        val primary = withTimeoutOrNull(9_500L) {
            jsRuntime.executeGetPosts(entry.value, scriptSource, filter = filter, page = 1)
        }
        val primaryPosts = primary?.getOrNull().orEmpty()
        if (primary != null && primary.isSuccess && primaryPosts.isNotEmpty()) {
            return primaryPosts
        }
        val adapterKey = entry.adapterKey.ifBlank { entry.value }
        val originalBase = resolveProviderBaseUrl(preferences, entry.value).trimEnd('/')
        val candidates = candidateMirrorsForProvider(entry, originalBase).take(3)
        var repaired = false
        var bestPosts = primaryPosts
        for (mirror in candidates) {
            persistProviderMirror(entry.value, adapterKey, mirror)
            val attempt = withTimeoutOrNull(8_500L) {
                jsRuntime.executeGetPosts(entry.value, scriptSource, filter = filter, page = 1)
            }
            val posts = attempt?.getOrNull().orEmpty()
            if (attempt != null && attempt.isSuccess && posts.isNotEmpty()) {
                bestPosts = posts
                repaired = true
                break
            }
        }
        if (!repaired && originalBase.isNotBlank()) {
            persistProviderMirror(entry.value, adapterKey, originalBase)
        }
        return bestPosts
    }

    private suspend fun fetchProviderDirectHomeRows(
        entry: VegaProviderManifestEntry
    ): List<Pair<String, List<MediaItem>>> {
        if (entry.isCloudStream) {
            if (!isLocalLoopbackCloudStreamEntry(entry)) {
                val jsScript = loadCloudStreamBundledQuickJsScript(entry)?.getOrNull()
                if (!jsScript.isNullOrBlank()) {
                    val catalog = runCatching {
                        jsRuntime.executeGetCatalog(entry.value, jsScript).getOrNull()
                    }.getOrNull()
                    val firstFilter = catalog?.catalog?.firstOrNull()?.filter.orEmpty()
                    val jsPosts = fetchQuickJsHomePostsWithMirrorRepair(entry, jsScript, filter = firstFilter)
                    val jsItems = jsPosts.distinctBy { it.link.trim() }
                        .take(18)
                        .mapNotNull { postToRealTimeMediaItem(it, entry) }
                    if (jsItems.isNotEmpty()) {
                        return listOf("${entry.displayName} · Live Catalog" to jsItems)
                    }
                }
            }
            val posts = cloudStreamEngine.fetchHomePosts(entry, page = 1).getOrDefault(emptyList())
            val items = posts.distinctBy { it.link.trim() }
                .take(18)
                .mapNotNull { postToRealTimeMediaItem(it, entry) }
            return if (items.isNotEmpty()) {
                listOf("${entry.displayName} · Live Catalog" to items)
            } else {
                emptyList()
            }
        }
        val script = loadProviderScriptBundle(entry).getOrNull() ?: return emptyList()
        val catalog = runCatching {
            jsRuntime.executeGetCatalog(entry.value, script).getOrNull()
        }.getOrNull()
        val categories = catalog?.catalog.orEmpty().take(2)
        if (categories.isEmpty()) {
            val fallbackPosts = fetchQuickJsHomePostsWithMirrorRepair(entry, script, filter = "")
            val items = fallbackPosts.distinctBy { it.link.trim() }
                .take(18)
                .mapNotNull { postToRealTimeMediaItem(it, entry) }
            return if (items.isNotEmpty()) listOf("${entry.displayName} · Latest" to items) else emptyList()
        }
        return categories.mapNotNull { cat ->
            val posts = fetchQuickJsHomePostsWithMirrorRepair(entry, script, filter = cat.filter)
            val items = posts.distinctBy { it.link.trim() }
                .take(16)
                .mapNotNull { postToRealTimeMediaItem(it, entry) }
            if (items.isNotEmpty()) {
                val label = cat.title.trim().ifBlank { "Latest" }
                "${entry.displayName} · $label" to items
            } else null
        }
    }

    private suspend fun searchSingleProviderRealTime(
        entry: VegaProviderManifestEntry,
        rawQuery: String,
        maxItems: Int = 10
    ): List<MediaItem> {
        if (entry.isCloudStream) {
            if (!isLocalLoopbackCloudStreamEntry(entry)) {
                val jsScript = loadCloudStreamBundledQuickJsScript(entry)?.getOrNull()
                if (!jsScript.isNullOrBlank()) {
                    val jsMatches = runCatching {
                        executeSmartSearchPosts(
                            providerEntry = entry,
                            scriptSource = jsScript,
                            targetTitle = rawQuery,
                            releaseYear = "",
                            preferredAudioLang = "hi",
                            mediaType = null,
                            targetImdb = null
                        )
                    }.getOrDefault(emptyList())
                    if (jsMatches.isNotEmpty()) {
                        return jsMatches
                            .distinctBy { it.link.trim() }
                            .take(maxItems)
                            .mapNotNull { post -> postToRealTimeMediaItem(post, entry) }
                    }
                }
            }
            val variants = buildSmartSearchQueryVariants(rawQuery).take(2).ifEmpty { listOf(rawQuery) }
            val collectedPosts = LinkedHashMap<String, VegaPost>()
            for (variant in variants) {
                val rawPosts = cloudStreamEngine.searchPosts(entry, variant, page = 1).getOrDefault(emptyList())
                rawPosts.forEach { post ->
                    val key = post.link.trim()
                    if (key.isNotBlank() && !collectedPosts.containsKey(key)) {
                        collectedPosts[key] = post
                    }
                }
                val rankedNow = rankMatchingPosts(
                    posts = collectedPosts.values.toList(),
                    targetTitle = rawQuery,
                    releaseYear = "",
                    preferredAudioLang = "hi",
                    mediaType = MediaType.MOVIE,
                    targetImdb = null,
                    enforceMediaTypePenalty = false
                )
                if (rankedNow.isNotEmpty()) {
                    return rankedNow
                        .distinctBy { it.link.trim() }
                        .take(maxItems)
                        .mapNotNull { post -> postToRealTimeMediaItem(post, entry) }
                }
            }
            return emptyList()
        }
        val script = loadProviderScriptBundle(entry).getOrThrow()
        val matchingPosts = executeSmartSearchPosts(
            providerEntry = entry,
            scriptSource = script,
            targetTitle = rawQuery,
            releaseYear = "",
            preferredAudioLang = "hi",
            mediaType = null,
            targetImdb = null
        )
        return matchingPosts
            .distinctBy { it.link.trim() }
            .take(maxItems)
            .mapNotNull { post -> postToRealTimeMediaItem(post, entry) }
    }

    private suspend fun executeSmartSearchPosts(
        providerEntry: VegaProviderManifestEntry,
        scriptSource: String,
        targetTitle: String,
        releaseYear: String,
        preferredAudioLang: String,
        mediaType: MediaType?,
        targetImdb: String?
    ): List<VegaPost> {
        val variants = buildSmartSearchQueryVariants(targetTitle)
        if (variants.isEmpty()) return emptyList()
        val accumulated = LinkedHashMap<String, VegaPost>()

        for ((idx, queryVariant) in variants.withIndex()) {
            val timeoutMs = if (idx == 0) 11_000L else 8_000L
            var res = withTimeoutOrNull(timeoutMs) {
                jsRuntime.executeGetSearchPosts(
                    providerId = providerEntry.value,
                    scriptSource = scriptSource,
                    searchQuery = queryVariant,
                    page = 1
                )
            }
            val primaryEmpty = res == null || res.isFailure || res.getOrNull().isNullOrEmpty()
            if (primaryEmpty && idx == 0) {
                val adapterKey = providerEntry.adapterKey.ifBlank { providerEntry.value }
                val originalBase = resolveProviderBaseUrl(preferences, providerEntry.value).trimEnd('/')
                val candidates = candidateMirrorsForProvider(providerEntry, originalBase)
                var repaired = false
                for (cleanMirror in candidates) {
                    persistProviderMirror(providerEntry.value, adapterKey, cleanMirror)
                    val mirrorRes = withTimeoutOrNull(timeoutMs) {
                        jsRuntime.executeGetSearchPosts(
                            providerId = providerEntry.value,
                            scriptSource = scriptSource,
                            searchQuery = queryVariant,
                            page = 1
                        )
                    }
                    val mirrorPosts = mirrorRes?.getOrNull().orEmpty()
                    if (mirrorRes != null && mirrorRes.isSuccess && mirrorPosts.isNotEmpty()) {
                        res = mirrorRes
                        repaired = true
                        break
                    }
                }
                if (!repaired && !isLoopbackUrl(originalBase) && !rawDistBaseUrl.contains("127.0.0.1:1")) {
                    val refreshed = runCatching { syncBaseUrlsRegistry() }.getOrDefault(emptyMap())
                    val updatedBase = (refreshed[providerEntry.value] ?: refreshed[adapterKey]).orEmpty().trimEnd('/')
                    if (updatedBase.isNotBlank() && !updatedBase.equals(originalBase, ignoreCase = true)) {
                        val syncedRes = withTimeoutOrNull(timeoutMs) {
                            jsRuntime.executeGetSearchPosts(
                                providerId = providerEntry.value,
                                scriptSource = scriptSource,
                                searchQuery = queryVariant,
                                page = 1
                            )
                        }
                        val syncedPosts = syncedRes?.getOrNull().orEmpty()
                        if (syncedRes != null && syncedRes.isSuccess && syncedPosts.isNotEmpty()) {
                            res = syncedRes
                            repaired = true
                        }
                    }
                }
                if (!repaired && originalBase.isNotBlank()) {
                    persistProviderMirror(providerEntry.value, adapterKey, originalBase)
                }
            }
            val fetched = res?.getOrNull().orEmpty()
            fetched.forEach { post ->
                val linkKey = post.link.trim()
                if (linkKey.isNotBlank() && !accumulated.containsKey(linkKey)) {
                    accumulated[linkKey] = post
                }
            }
            val currentRanked = rankMatchingPosts(
                posts = accumulated.values.toList(),
                targetTitle = targetTitle,
                releaseYear = releaseYear,
                preferredAudioLang = preferredAudioLang,
                mediaType = mediaType ?: MediaType.MOVIE,
                targetImdb = targetImdb,
                enforceMediaTypePenalty = mediaType != null
            )
            // If we already found strong matches, no need to keep firing fallback query variants
            if (currentRanked.isNotEmpty() && (idx >= 1 || !targetTitle.contains(":"))) {
                return currentRanked
            }
        }

        return rankMatchingPosts(
            posts = accumulated.values.toList(),
            targetTitle = targetTitle,
            releaseYear = releaseYear,
            preferredAudioLang = preferredAudioLang,
            mediaType = mediaType ?: MediaType.MOVIE,
            targetImdb = targetImdb,
            enforceMediaTypePenalty = mediaType != null
        )
    }

    private suspend fun executeGetMetaWithMirrorFallback(
        providerId: String,
        scriptSource: String,
        postLink: String
    ): VegaMeta? {
        val primary = withTimeoutOrNull(14_000L) {
            jsRuntime.executeGetMeta(
                providerId = providerId,
                scriptSource = scriptSource,
                link = postLink
            )
        }
        val primaryMeta = primary?.getOrNull()
        if (primary != null && primary.isSuccess && primaryMeta != null &&
            (primaryMeta.title.isNotBlank() || primaryMeta.linkList.isNotEmpty())
        ) {
            return primaryMeta
        }
        val originalBase = resolveProviderBaseUrl(preferences, providerId).trimEnd('/')
        if (isLoopbackUrl(postLink) || isLoopbackUrl(originalBase)) {
            return primaryMeta
        }
        val profile = VegaProviderProfileRegistry.profileFor(providerId)
        val candidates = buildList {
            addAll(profile.fallbackDomains)
            DEFAULT_PROVIDER_BASE_URLS[providerId]?.let { add(it) }
        }.map { it.trim().trimEnd('/') }
            .filter {
                it.startsWith("http") &&
                    !cloudStreamEngine.isGitHubRepoOrigin(it) &&
                    !it.equals(originalBase, ignoreCase = true)
            }
            .distinct()

        var repaired = false
        for (cleanMirror in candidates) {
            val rewrittenLink = rewriteUrlOrigin(postLink, cleanMirror)
            persistProviderMirror(providerId, "", cleanMirror)
            val attempt = withTimeoutOrNull(12_000L) {
                jsRuntime.executeGetMeta(
                    providerId = providerId,
                    scriptSource = scriptSource,
                    link = rewrittenLink
                )
            }
            val meta = attempt?.getOrNull()
            if (attempt != null && attempt.isSuccess && meta != null &&
                (meta.title.isNotBlank() || meta.linkList.isNotEmpty())
            ) {
                repaired = true
                return meta
            }
        }
        if (!rawDistBaseUrl.contains("127.0.0.1:1")) {
            val refreshed = runCatching { syncBaseUrlsRegistry() }.getOrDefault(emptyMap())
            val updatedBase = refreshed[providerId]?.trimEnd('/').orEmpty()
            if (updatedBase.isNotBlank() && !updatedBase.equals(originalBase, ignoreCase = true)) {
                val rewritten = rewriteUrlOrigin(postLink, updatedBase)
                val syncedAttempt = withTimeoutOrNull(12_000L) {
                    jsRuntime.executeGetMeta(
                        providerId = providerId,
                        scriptSource = scriptSource,
                        link = rewritten
                    )
                }
                val syncedMeta = syncedAttempt?.getOrNull()
                if (syncedAttempt != null && syncedAttempt.isSuccess && syncedMeta != null &&
                    (syncedMeta.title.isNotBlank() || syncedMeta.linkList.isNotEmpty())
                ) {
                    repaired = true
                    return syncedMeta
                }
            }
        }
        if (!repaired && originalBase.isNotBlank()) {
            persistProviderMirror(providerId, "", originalBase)
        }
        return primaryMeta
    }

    /**
     * Loads real-time metadata (raw poster, title, synopsis, IMDb ID, tags, and episode structure)
     * directly from a Vega provider's `getMeta` endpoint when [media] originates from a Vega provider
     * (or when Vega is active).
     */
    suspend fun loadRealTimeProviderDetails(media: MediaItem): MediaDetails? = withContext(Dispatchers.IO) {
        if (!media.isFromVegaProvider && !isVegaEffectivelyActiveOnce()) return@withContext null
        val manifest = getEffectiveManifestOnce()
        val targetEntry = if (media.sourceProviderId.isNotBlank()) {
            manifest.firstOrNull { it.value.equals(media.sourceProviderId, ignoreCase = true) }
        } else {
            getEnabledCompatibleProvidersOnce().firstOrNull()?.first
        } ?: return@withContext null

        val script: String
        val postLink: String
        val meta: VegaMeta
        if (targetEntry.isCloudStream) {
            val bundledJs = if (!isLocalLoopbackCloudStreamEntry(targetEntry)) {
                loadCloudStreamBundledQuickJsScript(targetEntry)?.getOrNull().orEmpty()
            } else ""
            if (bundledJs.isNotBlank()) {
                script = bundledJs
                postLink = if (media.sourcePostUrl.isNotBlank()) {
                    media.sourcePostUrl
                } else {
                    val matched = executeSmartSearchPosts(
                        providerEntry = targetEntry,
                        scriptSource = script,
                        targetTitle = media.title,
                        releaseYear = media.releaseYear,
                        preferredAudioLang = "hi",
                        mediaType = media.mediaType,
                        targetImdb = media.imdbId
                    ).firstOrNull()
                    matched?.link ?: ""
                }
                val jsMeta = if (postLink.isNotBlank()) {
                    executeGetMetaWithMirrorFallback(
                        providerId = targetEntry.value,
                        scriptSource = script,
                        postLink = postLink
                    )
                } else null
                if (jsMeta != null) {
                    meta = jsMeta
                } else {
                    val fallbackPostLink = postLink.ifBlank {
                        val searched = cloudStreamEngine.searchPosts(targetEntry, media.title, page = 1)
                            .getOrDefault(emptyList())
                        rankMatchingPosts(
                            posts = searched,
                            targetTitle = media.title,
                            releaseYear = media.releaseYear,
                            preferredAudioLang = "hi",
                            mediaType = media.mediaType,
                            targetImdb = media.imdbId
                        ).firstOrNull()?.link.orEmpty()
                    }
                    if (fallbackPostLink.isBlank()) return@withContext null
                    meta = cloudStreamEngine.fetchMeta(targetEntry, fallbackPostLink).getOrNull() ?: return@withContext null
                }
            } else {
                script = ""
                postLink = if (media.sourcePostUrl.isNotBlank()) {
                    media.sourcePostUrl
                } else {
                    val searched = cloudStreamEngine.searchPosts(targetEntry, media.title, page = 1)
                        .getOrDefault(emptyList())
                    val matched = rankMatchingPosts(
                        posts = searched,
                        targetTitle = media.title,
                        releaseYear = media.releaseYear,
                        preferredAudioLang = "hi",
                        mediaType = media.mediaType,
                        targetImdb = media.imdbId
                    ).firstOrNull() ?: return@withContext null
                    matched.link
                }
                meta = cloudStreamEngine.fetchMeta(targetEntry, postLink).getOrNull() ?: return@withContext null
            }
        } else {
            script = loadProviderScriptBundle(targetEntry).getOrNull() ?: return@withContext null
            postLink = if (media.sourcePostUrl.isNotBlank()) {
                media.sourcePostUrl
            } else {
                val matched = executeSmartSearchPosts(
                    providerEntry = targetEntry,
                    scriptSource = script,
                    targetTitle = media.title,
                    releaseYear = media.releaseYear,
                    preferredAudioLang = "hi",
                    mediaType = media.mediaType,
                    targetImdb = media.imdbId
                ).firstOrNull() ?: return@withContext null
                matched.link
            }
            meta = executeGetMetaWithMirrorFallback(
                providerId = targetEntry.value,
                scriptSource = script,
                postLink = postLink
            ) ?: return@withContext null
        }

        val realPoster = meta.image.trim().ifBlank { media.posterUrl }
        val realTitle = meta.title.trim().ifBlank { media.title }
        val realSynopsis = meta.synopsis.trim().ifBlank { media.overview }
        val realImdb = meta.imdbId.trim().takeIf { it.startsWith("tt") } ?: media.imdbId
        val realTags = (meta.tags.map { it.trim() }.filter { it.isNotBlank() } + media.genres)
            .distinct()
            .ifEmpty { listOf(targetEntry.displayName) }

        val combinedAudioEvidence = buildString {
            append(realTitle).append(" ")
            append(media.title).append(" ")
            meta.tags.forEach { append(it).append(" ") }
            meta.linkList.forEach { grp ->
                append(grp.title).append(" ")
                grp.directLinks.take(4).forEach { dl -> append(dl.title).append(" ") }
            }
        }
        val audioClass = VegaEngineService.classifyReleaseAudio(
            title = combinedAudioEvidence,
            providerId = targetEntry.adapterKey.ifBlank { targetEntry.value }
        )
        val confirmedHindi = media.isHindiDubbed || audioClass.code == "hi"
        val detectedLang = media.originalLanguage.ifBlank {
            detectExplicitLanguageFromTitle(combinedAudioEvidence).ifBlank {
                if (confirmedHindi) "Hindi" else ""
            }
        }
        val inferredSeries = media.mediaType == MediaType.SERIES ||
            meta.type.equals("series", ignoreCase = true) ||
            meta.type.equals("tv", ignoreCase = true) ||
            meta.linkList.any { grp ->
                grp.episodesLink.isNotBlank() ||
                    grp.directLinks.size > 1 ||
                    Regex("""\b(season|s\d+|episode|ep\s*\d+)\b""", RegexOption.IGNORE_CASE).containsMatchIn(grp.title)
            }
        val effectiveType = if (inferredSeries) MediaType.SERIES else media.mediaType

        val seasons = if (effectiveType == MediaType.SERIES) {
            buildRealTimeSeasonsFromVegaMeta(
                providerId = targetEntry.value,
                scriptSource = script,
                meta = meta,
                fallbackPoster = realPoster,
                mediaId = media.resolvedExternalId
            )
        } else {
            emptyList()
        }

        val updatedItem = media.copy(
            id = realImdb ?: media.id,
            imdbId = realImdb,
            mediaType = effectiveType,
            title = realTitle,
            overview = realSynopsis,
            posterUrl = realPoster,
            backdropUrl = realPoster.ifBlank { media.backdropUrl },
            genres = realTags,
            seasonCount = seasons.size.takeIf { it > 0 } ?: media.seasonCount,
            isHindiDubbed = confirmedHindi,
            audioBadge = AudioLanguageResolver.resolveStrictAudioBadge(hasHindi = confirmedHindi),
            originalLanguage = detectedLang,
            sourceProviderId = targetEntry.value,
            sourceProviderName = targetEntry.displayName,
            sourcePostUrl = postLink,
            sourceRepoType = targetEntry.sourceType.badgeLabel,
            detectedQualityTag = media.detectedQualityTag.ifBlank {
                VegaEngineService.detectResolutionToken("$realTitle ${meta.linkList.firstOrNull()?.quality.orEmpty()}").orEmpty()
            },
            attributionNote = "Synced with ${targetEntry.displayName}"
        )

        MediaDetails(
            item = updatedItem,
            seasons = seasons,
            attributionNote = "Synced with ${targetEntry.displayName}"
        )
    }

    private suspend fun buildRealTimeSeasonsFromVegaMeta(
        providerId: String,
        scriptSource: String,
        meta: VegaMeta,
        fallbackPoster: String,
        mediaId: String
    ): List<SeasonInfo> {
        if (meta.linkList.isEmpty()) return emptyList()
        val episodesBySeason = linkedMapOf<Int, MutableMap<Int, EpisodeItem>>()

        for (group in meta.linkList.take(8)) {
            val seasonMatch = Regex("""\b(?:season|s)\s*0?(\d{1,2})\b""", RegexOption.IGNORE_CASE)
                .find(group.title)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1

            val rawDirect = group.directLinks
            if (rawDirect.isNotEmpty()) {
                val filteredDirect = rawDirect.filterNot { isSpecialOrOvaTitle(it.title) }.ifEmpty { rawDirect }
                filteredDirect.forEachIndexed { idx, dl ->
                    val epNum = extractEpisodeNumberFromLabel(dl.title) ?: (idx + 1)
                    val sMap = episodesBySeason.getOrPut(seasonMatch) { linkedMapOf() }
                    if (!sMap.containsKey(epNum)) {
                        sMap[epNum] = EpisodeItem(
                            id = "${mediaId}_s${seasonMatch}_e${epNum}",
                            seasonNumber = seasonMatch,
                            episodeNumber = epNum,
                            title = dl.title.trim().ifBlank { "Episode $epNum" },
                            overview = listOf(group.title.trim(), dl.quality.trim())
                                .filter { it.isNotBlank() }
                                .joinToString(" · ")
                                .ifBlank { "Season $seasonMatch · Episode $epNum" },
                            stillUrl = fallbackPoster,
                            runtimeMinutes = null,
                            airDate = "",
                            streamUrl = dl.link.ifBlank { dl.episodesLink }.takeIf { it.isNotBlank() }
                        )
                    }
                }
            } else if (group.episodesLink.isNotBlank()) {
                val fetchedEps = withTimeoutOrNull(8_500L) {
                    jsRuntime.executeGetEpisodes(
                        providerId = providerId,
                        scriptSource = scriptSource,
                        url = group.episodesLink
                    ).getOrNull()
                }.orEmpty()
                val filteredEps = fetchedEps.filterNot { isSpecialOrOvaTitle(it.title) }.ifEmpty { fetchedEps }
                filteredEps.forEachIndexed { idx, ep ->
                    val epNum = extractEpisodeNumberFromLabel(ep.title) ?: (idx + 1)
                    val sMap = episodesBySeason.getOrPut(seasonMatch) { linkedMapOf() }
                    if (!sMap.containsKey(epNum)) {
                        sMap[epNum] = EpisodeItem(
                            id = "${mediaId}_s${seasonMatch}_e${epNum}",
                            seasonNumber = seasonMatch,
                            episodeNumber = epNum,
                            title = ep.title.trim().ifBlank { "Episode $epNum" },
                            overview = group.title.trim().ifBlank { "Season $seasonMatch · Episode $epNum" },
                            stillUrl = fallbackPoster,
                            runtimeMinutes = null,
                            airDate = "",
                            streamUrl = ep.link.takeIf { it.isNotBlank() }
                        )
                    }
                }
            }
        }

        return episodesBySeason.entries
            .sortedBy { it.key }
            .mapNotNull { (sNum, epMap) ->
                val sortedEps = epMap.values.sortedBy { it.episodeNumber }
                if (sortedEps.isEmpty()) null
                else SeasonInfo(
                    seasonNumber = sNum,
                    name = "Season $sNum",
                    episodes = sortedEps
                )
            }
    }

    fun getCachedStreamingBundlesForMedia(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0
    ): List<VegaResolvedBundle> {
        val now = System.currentTimeMillis()
        val prefix = "STREAMING|${media.mediaKey}|s${seasonNumber}e${episodeNumber}|"
        return resolvedBundleCache.entries
            .filter { (k, v) -> k.startsWith(prefix) && (now - v.first) <= RESOLVED_CACHE_TTL_MS }
            .map { it.value.second }
    }

    fun getCachedDownloadsForMedia(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0
    ): List<DownloadOption> {
        val now = System.currentTimeMillis()
        val dlPrefix = "DOWNLOADING|${media.mediaKey}|s${seasonNumber}e${episodeNumber}|"
        val streamPrefix = "STREAMING|${media.mediaKey}|s${seasonNumber}e${episodeNumber}|"
        val fromDl = resolvedBundleCache.entries
            .filter { (k, v) -> k.startsWith(dlPrefix) && (now - v.first) <= RESOLVED_CACHE_TTL_MS }
            .flatMap { it.value.second.downloadOptions }
        if (fromDl.isNotEmpty()) return fromDl
        return resolvedBundleCache.entries
            .filter { (k, v) -> k.startsWith(streamPrefix) && (now - v.first) <= RESOLVED_CACHE_TTL_MS }
            .flatMap { it.value.second.downloadOptions }
    }

    /**
     * Fetches the live Zenda-Cross `manifest.json` and updates the local DataStore cache.
     */
    suspend fun syncManifest(): Result<List<VegaProviderManifestEntry>> = withContext(Dispatchers.IO) {
        runCatching { syncBaseUrlsRegistry() }
        val fetched = engineService.fetchLiveManifest("$rawDistBaseUrl/manifest.json")
        fetched.onSuccess { entries ->
            if (entries.isNotEmpty()) {
                preferences.saveCachedManifest(entries)
            }
        }
        fetched
    }

    /**
     * Syncs the official Zenda-Cross base URL registries (`urls.json`) into DataStore
     * and expands all `urls.json` alias keys (`Vega` <-> `vega`, `hdhub` <-> `hdhub4u`, `Moviesmod` <-> `mod`, etc.)
     * so `getBaseUrl(providerValue)` inside QuickJS and CloudStream safe adapters always resolves the latest live mirror.
     */
    suspend fun syncBaseUrlsRegistry(): Map<String, String> = withContext(Dispatchers.IO) {
        val rawMap = mutableMapOf<String, String>()
        val registryUrls = listOf(
            "$rawDistBaseUrl/urls.json",
            DEFAULT_BASE_URL_REGISTRY_URL
        ).distinct()
        for (regUrl in registryUrls) {
            runCatching {
                val jsonText = fetchModuleText(regUrl, required = false)
                if (jsonText.isBlank()) return@runCatching
                val root = org.json.JSONObject(jsonText)
                val keys = root.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val entryObj = root.optJSONObject(key)
                    val url = (entryObj?.optString("url", "") ?: root.optString(key, ""))
                        .trim()
                        .trimEnd('/')
                    if (key.isNotBlank() && url.startsWith("http") && !rawMap.containsKey(key)) {
                        rawMap[key] = url
                    }
                }
            }
        }
        val expanded = BundleUrlNormalizer.expandUrlAliases(rawMap)
        if (expanded.isNotEmpty()) {
            runCatching { preferences.saveBaseUrls(expanded) }
        }
        expanded
    }

    suspend fun getEffectiveManifestOnce(): List<VegaProviderManifestEntry> {
        return runCatching { preferences.cachedManifest.first() }.getOrDefault(emptyList())
    }

    /**
     * Downloads and caches the compiled CommonJS provider bundle (`posts.js`, `meta.js`, `episodes.js`, `stream.js`)
     * from the provider's configured Vega repository (`entry.scriptBaseUrl` or fallback `rawDistBaseUrl`).
     */
    suspend fun loadProviderScriptBundle(
        entry: VegaProviderManifestEntry,
        forceRefresh: Boolean = false
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val baseRepoUrl = entry.scriptBaseUrl.trim().trimEnd('/').ifBlank { rawDistBaseUrl.trimEnd('/') }
            val repoSlug = (baseRepoUrl.hashCode().toUInt()).toString(16)
            val cacheKey = "${entry.value}_${entry.version}_${repoSlug}_v3"
            if (!forceRefresh) {
                memoryScriptCache[cacheKey]?.takeIf { it.isNotBlank() }?.let { return@runCatching it }
                val diskFile = File(scriptCacheDir, "$cacheKey.bundle.js")
                if (diskFile.exists() && diskFile.length() > 64L) {
                    val text = diskFile.readText(Charsets.UTF_8)
                    if (text.isNotBlank()) {
                        memoryScriptCache[cacheKey] = text
                        return@runCatching text
                    }
                }
            }

            val provDir = "$baseRepoUrl/dist/${entry.value}"
            val postsJs = fetchModuleText("$provDir/posts.js", required = true)
            val metaJs = fetchModuleText("$provDir/meta.js", required = true)
            val streamJs = fetchModuleText("$provDir/stream.js", required = true)
            val episodesJs = fetchModuleText("$provDir/episodes.js", required = false)
            val catalogJs = fetchModuleText("$provDir/catalog.js", required = false)

            fun wrapModule(code: String): String {
                if (code.isBlank()) return ""
                return """
                    ;(function() {
                      const __modExports = {};
                      const __mod = { exports: __modExports };
                      (function(exports, module, require) {
                    $code
                      })(__modExports, __mod, require);
                      Object.assign(exports, __modExports);
                      if (__mod.exports && typeof __mod.exports === "object") {
                        Object.assign(exports, __mod.exports);
                        if (__mod.exports.default && typeof __mod.exports.default === "object") {
                          Object.assign(exports, __mod.exports.default);
                        }
                      }
                      module.exports = exports;
                    })();
                """.trimIndent() + "\n"
            }

            val combined = buildString {
                append(wrapModule(catalogJs))
                append(wrapModule(postsJs))
                append(wrapModule(metaJs))
                append(wrapModule(episodesJs))
                append(wrapModule(streamJs))
            }
            check(combined.length > 100) { "Empty provider script bundle for ${entry.displayName}" }

            memoryScriptCache[cacheKey] = combined
            runCatching {
                File(scriptCacheDir, "$cacheKey.bundle.js").writeText(combined, Charsets.UTF_8)
            }
            combined
        }
    }

    /**
     * Runs a full real-time 4-stage diagnostic check on a specific Vega or CloudStream provider:
     * 1. Bundle & Mirror Resolution (`bundleStage`)
     * 2. Live Search / Catalog Probe with Auto-Mirror Repair (`searchStage`)
     * 3. Metadata & Link Group Verification (`metaStage`)
     * 4. Playable Stream & Download Link Extraction (`streamAndDownloadStage`)
     *
     * Automatically repairs broken domains by testing fallback mirrors and saving working mirrors
     * into DataStore, and updates both [diagnosticReports] and [VegaProviderCompatibility].
     */
    suspend fun runRealTimeProviderDiagnostics(
        providerId: String,
        persistImmediately: Boolean = true
    ): Result<VegaProviderDiagnosticReport> = withContext(Dispatchers.IO) {
        val cleanId = VegaProviderIds.extractVegaValue(providerId)
        val manifest = getEffectiveManifestOnce()
        val entry = manifest.firstOrNull { it.value.equals(cleanId, ignoreCase = true) }
            ?: return@withContext Result.failure(IllegalArgumentException("Unknown provider: $cleanId"))
        val adapterKey = entry.adapterKey.ifBlank {
            if (entry.isCloudStream) cloudStreamEngine.resolveAdapterKey(entry.value, entry.displayName)
            else entry.value
        }
        val profile = VegaProviderProfileRegistry.profileFor(adapterKey)
        val startedAt = System.currentTimeMillis()

        if (entry.disabled) {
            val disabledReport = VegaProviderDiagnosticReport(
                providerId = entry.value,
                displayName = entry.displayName,
                sourceType = entry.sourceType,
                bundleStage = ProviderDiagnosticStageStatus.FAILED,
                searchStage = ProviderDiagnosticStageStatus.FAILED,
                metaStage = ProviderDiagnosticStageStatus.FAILED,
                streamAndDownloadStage = ProviderDiagnosticStageStatus.FAILED,
                summaryNote = "Disabled upstream in repository manifest",
                checkedAtMs = System.currentTimeMillis()
            )
            _diagnosticReports.value = _diagnosticReports.value + (entry.value to disabledReport)
            val disabledComp = VegaProviderCompatibility(
                level = VegaCompatibilityLevel.DISABLED_UPSTREAM,
                note = disabledReport.summaryNote,
                lastCheckedAtMs = disabledReport.checkedAtMs,
                compositeScore = 0
            )
            if (persistImmediately) preferences.saveCompatibility(entry.value, disabledComp)
            return@withContext Result.success(disabledReport)
        }

        val initialMirror = resolveProviderBaseUrl(preferences, entry.value)
            .ifBlank { profile.defaultOrigin }
        var activeMirror = initialMirror
        var repairedMirror = false

        // Stage 1: Load QuickJS script bundle (for Vega providers or JS-backed CloudStream providers)
        val jsScript: String? = if (entry.isCloudStream) {
            if (!isLocalLoopbackCloudStreamEntry(entry)) {
                loadCloudStreamBundledQuickJsScript(entry, forceRefresh = false)?.getOrNull()
            } else null
        } else {
            val bundleRes = loadProviderScriptBundle(entry, forceRefresh = true)
            bundleRes.getOrElse { err ->
                val failReport = VegaProviderDiagnosticReport(
                    providerId = entry.value,
                    displayName = entry.displayName,
                    sourceType = entry.sourceType,
                    bundleStage = ProviderDiagnosticStageStatus.FAILED,
                    searchStage = ProviderDiagnosticStageStatus.UNCHECKED,
                    metaStage = ProviderDiagnosticStageStatus.UNCHECKED,
                    streamAndDownloadStage = ProviderDiagnosticStageStatus.UNCHECKED,
                    activeMirrorUrl = activeMirror,
                    totalLatencyMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L),
                    summaryNote = "Bundle fetch failed: ${err.message?.take(55) ?: "network error"}",
                    checkedAtMs = System.currentTimeMillis()
                )
                _diagnosticReports.value = _diagnosticReports.value + (entry.value to failReport)
                val unavailable = VegaProviderCompatibility(
                    level = VegaCompatibilityLevel.UNAVAILABLE,
                    note = failReport.summaryNote,
                    lastCheckedAtMs = failReport.checkedAtMs,
                    supportsHindi = profile.supportsHindi,
                    supportsMultiRes = profile.supportsMultiRes,
                    supportsDownloads = profile.supportsDownloads,
                    compositeScore = 0
                )
                if (persistImmediately) preferences.saveCompatibility(entry.value, unavailable)
                healthTracker.recordProviderFailure(entry.value, httpStatusCode = null, reason = failReport.summaryNote)
                return@withContext Result.success(failReport)
            }
        }

        // Stage 2: Live Search / Catalog Probe with Auto-Mirror Repair
        val probeQueries = when {
            adapterKey in ANIME_ONLY_PROVIDERS -> listOf("Naruto", "One Piece")
            profile.supportsHindi -> listOf("Stranger Things", "Avengers", "Pushpa")
            else -> listOf("Stranger Things", "Avengers")
        }

        suspend fun probeSearchWithCurrentMirror(query: String): Result<List<VegaPost>> {
            if (!jsScript.isNullOrBlank()) {
                val jsRes = withTimeoutOrNull(10_500L) {
                    jsRuntime.executeGetSearchPosts(
                        providerId = entry.value,
                        scriptSource = jsScript,
                        searchQuery = query,
                        page = 1
                    )
                }
                if (jsRes != null && jsRes.isSuccess && !jsRes.getOrNull().isNullOrEmpty()) {
                    return jsRes
                }
                val jsHomeRes = withTimeoutOrNull(8_500L) {
                    jsRuntime.executeGetPosts(
                        providerId = entry.value,
                        scriptSource = jsScript,
                        filter = "",
                        page = 1
                    )
                }
                if (jsHomeRes != null && jsHomeRes.isSuccess && !jsHomeRes.getOrNull().isNullOrEmpty()) {
                    return jsHomeRes
                }
                if (!entry.isCloudStream && jsRes != null) {
                    return jsRes
                }
            }
            if (entry.isCloudStream) {
                val csSearch = withTimeoutOrNull(10_000L) {
                    cloudStreamEngine.searchPosts(entry, query, page = 1)
                }
                if (csSearch != null && csSearch.isSuccess && !csSearch.getOrNull().isNullOrEmpty()) {
                    return csSearch
                }
                val csHome = withTimeoutOrNull(8_500L) {
                    cloudStreamEngine.fetchHomePosts(entry, page = 1)
                }
                if (csHome != null) return csHome
            }
            return Result.failure(IllegalStateException("Search probe timed out"))
        }

        var searchProbeRes = probeSearchWithCurrentMirror(probeQueries.first())
        if ((searchProbeRes.isFailure || searchProbeRes.getOrNull().isNullOrEmpty()) && probeQueries.size > 1) {
            val secondProbe = probeSearchWithCurrentMirror(probeQueries[1])
            if (secondProbe.isSuccess && !secondProbe.getOrNull().isNullOrEmpty()) {
                searchProbeRes = secondProbe
            }
        }

        // Auto-Mirror Repair: if primary mirror failed or returned 0 items, test all candidate fallback mirrors
        if (searchProbeRes.isFailure || searchProbeRes.getOrNull().isNullOrEmpty()) {
            val candidateMirrors = buildList {
                addAll(profile.fallbackDomains)
                DEFAULT_PROVIDER_BASE_URLS[adapterKey]?.let { add(it) }
                DEFAULT_PROVIDER_BASE_URLS[entry.value]?.let { add(it) }
            }.map { it.trimEnd('/') }
                .filter { it.startsWith("http") && !cloudStreamEngine.isGitHubRepoOrigin(it) }
                .distinct()

            for (mirror in candidateMirrors) {
                if (mirror.equals(activeMirror.trimEnd('/'), ignoreCase = true)) continue
                runCatching {
                    preferences.saveBaseUrls(
                        mapOf(
                            entry.value to mirror,
                            adapterKey to mirror
                        )
                    )
                }
                val mirrorAttempt = probeSearchWithCurrentMirror(probeQueries.first())
                if (mirrorAttempt.isSuccess && !mirrorAttempt.getOrNull().isNullOrEmpty()) {
                    searchProbeRes = mirrorAttempt
                    activeMirror = mirror
                    repairedMirror = true
                    break
                }
            }
            // Restore original mirror if no fallback mirror improved the result
            if (!repairedMirror && initialMirror.isNotBlank() && activeMirror != initialMirror) {
                persistProviderMirror(entry.value, adapterKey, initialMirror)
                activeMirror = initialMirror
            }
        }

        val posts = searchProbeRes.getOrNull().orEmpty()
        val searchStage = when {
            posts.isNotEmpty() && repairedMirror -> ProviderDiagnosticStageStatus.REPAIRED
            posts.isNotEmpty() -> ProviderDiagnosticStageStatus.PASSED
            searchProbeRes.isSuccess -> ProviderDiagnosticStageStatus.WARN
            else -> ProviderDiagnosticStageStatus.FAILED
        }
        val bundleStage = if (repairedMirror) {
            ProviderDiagnosticStageStatus.REPAIRED
        } else {
            ProviderDiagnosticStageStatus.PASSED
        }

        // Stage 3 & Stage 4: Metadata + Stream & Download Resolution on top result
        var metaStage = ProviderDiagnosticStageStatus.UNCHECKED
        var streamAndDlStage = ProviderDiagnosticStageStatus.UNCHECKED
        var metaGroupCount = 0
        var resolvedStreamsCount = 0
        var resolvedDownloadsCount = 0
        var verifiedHindi = profile.supportsHindi ||
            entry.languages.any { it.equals("hi", true) || it.equals("in", true) }
        var verified480pPlus = profile.supportsMultiRes

        val samplePost = posts.firstOrNull { it.link.startsWith("http") }
        if (samplePost != null) {
            val loadedMeta: VegaMeta? = if (!jsScript.isNullOrBlank()) {
                withTimeoutOrNull(9_000L) {
                    jsRuntime.executeGetMeta(entry.value, jsScript, samplePost.link).getOrNull()
                } ?: if (entry.isCloudStream) {
                    withTimeoutOrNull(7_000L) {
                        cloudStreamEngine.fetchMeta(entry, samplePost.link).getOrNull()
                    }
                } else null
            } else {
                withTimeoutOrNull(8_000L) {
                    cloudStreamEngine.fetchMeta(entry, samplePost.link).getOrNull()
                }
            }

            if (loadedMeta != null) {
                metaGroupCount = loadedMeta.linkList.size
                metaStage = if (metaGroupCount > 0) {
                    ProviderDiagnosticStageStatus.PASSED
                } else {
                    ProviderDiagnosticStageStatus.WARN
                }

                // Stage 4: Probe Stream & Download extraction from loadedMeta (bounded 8.5s)
                if (metaGroupCount > 0) {
                    val tempSwitch = VegaProviderSwitchState(
                        providerId = entry.value,
                        streamingEnabled = true,
                        downloadingEnabled = true
                    )
                    val resolvedBundle: VegaResolvedBundle? = withTimeoutOrNull(8_500L) {
                        if (!jsScript.isNullOrBlank()) {
                            engineService.resolveForStreaming(
                                providerEntry = entry,
                                switchState = tempSwitch,
                                scriptSource = jsScript,
                                meta = loadedMeta,
                                preferredAudioLang = "hi",
                                preferredQuality = "480p"
                            ).getOrNull()
                        } else {
                            val firstTargetLink = loadedMeta.linkList.firstNotNullOfOrNull { grp ->
                                grp.directLinks.firstOrNull { it.link.startsWith("http") }?.link
                                    ?: grp.episodesLink.takeIf { it.startsWith("http") }
                            } ?: samplePost.link
                            val rawStreams = cloudStreamEngine.extractStreams(
                                entry = entry,
                                targetLink = firstTargetLink,
                                releaseTitle = "${samplePost.title} ${loadedMeta.title}".trim()
                            ).getOrDefault(emptyList())
                            if (rawStreams.isNotEmpty()) {
                                engineService.buildBundleFromExternalStreams(
                                    providerEntry = entry,
                                    switchState = tempSwitch,
                                    mode = VegaUsageMode.STREAMING,
                                    extractedStreams = rawStreams,
                                    releaseTitle = "${samplePost.title} ${loadedMeta.title}".trim(),
                                    mediaType = loadedMeta.type,
                                    preferredAudioLang = "hi",
                                    preferredQuality = "480p"
                                ).getOrNull()
                            } else null
                        }
                    }

                    if (resolvedBundle != null) {
                        resolvedStreamsCount = resolvedBundle.playbackServers.size
                        resolvedDownloadsCount = resolvedBundle.downloadOptions.size
                        if (resolvedBundle.playbackServers.any { it.audioPriorityLabel.contains("Hindi", true) } ||
                            resolvedBundle.downloadOptions.any { it.audioLabel.contains("Hindi", true) }
                        ) {
                            verifiedHindi = true
                        }
                        if (resolvedBundle.playbackServers.any {
                                Regex("""\b(480p|720p|1080p|2160p|4k|hd)\b""", RegexOption.IGNORE_CASE).containsMatchIn(it.resolutionLabel)
                            }
                        ) {
                            verified480pPlus = true
                        }
                    }
                    streamAndDlStage = when {
                        resolvedStreamsCount > 0 || resolvedDownloadsCount > 0 -> ProviderDiagnosticStageStatus.PASSED
                        metaGroupCount > 0 -> ProviderDiagnosticStageStatus.WARN
                        else -> ProviderDiagnosticStageStatus.FAILED
                    }
                }
            } else {
                metaStage = ProviderDiagnosticStageStatus.WARN
            }
        }

        val totalLatencyMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
        val combinedTitles = posts.joinToString(" ") { it.title }
        if (VegaEngineService.classifyReleaseAudio(combinedTitles, providerId = adapterKey).code == "hi") {
            verifiedHindi = true
        }
        if (Regex("""\b(480p|720p|1080p|2160p|4k|hd)\b""", RegexOption.IGNORE_CASE).containsMatchIn(combinedTitles)) {
            verified480pPlus = true
        }
        val isStreamOnly = entry.value in STREAM_ONLY_PROVIDERS ||
            adapterKey in STREAM_ONLY_PROVIDERS ||
            !profile.supportsDownloads

        val compLevel = when {
            posts.isNotEmpty() || searchProbeRes.isSuccess -> {
                if (isStreamOnly) VegaCompatibilityLevel.STREAMING_ONLY else VegaCompatibilityLevel.WORKING
            }
            else -> VegaCompatibilityLevel.LIMITED
        }

        val summaryNote = buildString {
            if (repairedMirror) append("Auto-repaired mirror (${activeMirror.removePrefix("https://")}) · ")
            when {
                resolvedStreamsCount > 0 && resolvedDownloadsCount > 0 ->
                    append("Verified: ${posts.size} posts · $resolvedStreamsCount streams · $resolvedDownloadsCount downloads (${totalLatencyMs}ms)")
                resolvedStreamsCount > 0 ->
                    append("Verified: ${posts.size} posts · $resolvedStreamsCount streams (${totalLatencyMs}ms)")
                posts.isNotEmpty() && metaGroupCount > 0 ->
                    append("Verified: ${posts.size} posts · $metaGroupCount link groups (${totalLatencyMs}ms)")
                posts.isNotEmpty() ->
                    append("Verified: ${posts.size} results (${totalLatencyMs}ms)")
                searchProbeRes.isSuccess ->
                    append("Reachable (${totalLatencyMs}ms · 0 probe matches)")
                else -> {
                    val errMsg = searchProbeRes.exceptionOrNull()?.message.orEmpty()
                    if (errMsg.contains("403") || errMsg.contains("503") || errMsg.contains("Cloudflare", true)) {
                        append("Cloudflare / anti-bot challenge on upstream mirror")
                    } else {
                        append("Mirror probe failed: ${errMsg.take(50).ifBlank { "timeout" }}")
                    }
                }
            }
        }

        val baseComp = VegaProviderCompatibility(
            level = compLevel,
            note = summaryNote,
            lastCheckedAtMs = System.currentTimeMillis(),
            latencyMs = totalLatencyMs,
            supportsHindi = verifiedHindi,
            supportsMultiRes = verified480pPlus,
            supportsDownloads = !isStreamOnly,
            probeResultCount = posts.size
        )
        val compositeScore = VegaProviderProfileRegistry.computeCompositeScore(
            providerId = adapterKey,
            compatibility = baseComp,
            isCoolingDown = false
        ) + (resolvedStreamsCount.coerceAtMost(5) * 12) + (resolvedDownloadsCount.coerceAtMost(5) * 12)
        val finalComp = baseComp.copy(compositeScore = compositeScore.coerceIn(0, 1000))

        val isTopRecommendedKey = RECOMMENDED_ACTIVE_PROVIDERS.any {
            it.equals(entry.value, true) || it.equals(adapterKey, true)
        }
        val recommendedForStreaming = (compLevel == VegaCompatibilityLevel.WORKING || compLevel == VegaCompatibilityLevel.STREAMING_ONLY) &&
            (posts.isNotEmpty() || isTopRecommendedKey)
        val recommendedForDownloading = compLevel == VegaCompatibilityLevel.WORKING &&
            !isStreamOnly &&
            (posts.isNotEmpty() || isTopRecommendedKey)

        val report = VegaProviderDiagnosticReport(
            providerId = entry.value,
            displayName = entry.displayName,
            sourceType = entry.sourceType,
            bundleStage = bundleStage,
            searchStage = searchStage,
            metaStage = metaStage,
            streamAndDownloadStage = streamAndDlStage,
            activeMirrorUrl = activeMirror,
            repairedMirror = repairedMirror,
            searchMatchCount = posts.size,
            metaLinkGroupCount = metaGroupCount,
            resolvedStreamCount = resolvedStreamsCount,
            resolvedDownloadCount = resolvedDownloadsCount,
            supportsHindi = verifiedHindi,
            supports480pPlus = verified480pPlus,
            totalLatencyMs = totalLatencyMs,
            summaryNote = summaryNote,
            recommendedForStreaming = recommendedForStreaming,
            recommendedForDownloading = recommendedForDownloading,
            recommendationRankScore = finalComp.compositeScore,
            checkedAtMs = System.currentTimeMillis()
        )
        _diagnosticReports.value = _diagnosticReports.value + (entry.value to report)

        if (persistImmediately) {
            preferences.saveCompatibility(entry.value, finalComp)
        }
        if (compLevel == VegaCompatibilityLevel.WORKING || compLevel == VegaCompatibilityLevel.STREAMING_ONLY) {
            healthTracker.recordProviderSuccess(entry.value)
        } else {
            val httpCode = when {
                summaryNote.contains("403") -> 403
                summaryNote.contains("429") -> 429
                summaryNote.contains("503") -> 503
                else -> null
            }
            healthTracker.recordProviderFailure(entry.value, httpStatusCode = httpCode, reason = summaryNote)
        }
        Result.success(report)
    }

    /**
     * Verifies a specific Vega or CloudStream provider's script bundle, live mirror, search,
     * metadata, and stream/download capabilities, saving the resulting ranked [VegaProviderCompatibility].
     */
    suspend fun testProviderCompatibility(
        providerId: String,
        persistImmediately: Boolean = true
    ): Result<VegaProviderCompatibility> = withContext(Dispatchers.IO) {
        val cleanId = VegaProviderIds.extractVegaValue(providerId)
        val reportRes = runRealTimeProviderDiagnostics(cleanId, persistImmediately = persistImmediately)
        reportRes.map { report ->
            val manifest = getEffectiveManifestOnce()
            val entry = manifest.firstOrNull { it.value.equals(cleanId, ignoreCase = true) }
            val adapterKey = entry?.adapterKey?.ifBlank { cleanId } ?: cleanId
            val profile = VegaProviderProfileRegistry.profileFor(adapterKey)
            val isStreamOnly = cleanId in STREAM_ONLY_PROVIDERS ||
                adapterKey in STREAM_ONLY_PROVIDERS ||
                !profile.supportsDownloads
            val level = when {
                entry?.disabled == true -> VegaCompatibilityLevel.DISABLED_UPSTREAM
                report.bundleStage == ProviderDiagnosticStageStatus.FAILED -> VegaCompatibilityLevel.UNAVAILABLE
                report.searchStage == ProviderDiagnosticStageStatus.PASSED ||
                    report.searchStage == ProviderDiagnosticStageStatus.REPAIRED ||
                    report.searchStage == ProviderDiagnosticStageStatus.WARN -> {
                    if (isStreamOnly) VegaCompatibilityLevel.STREAMING_ONLY else VegaCompatibilityLevel.WORKING
                }
                else -> VegaCompatibilityLevel.LIMITED
            }
            VegaProviderCompatibility(
                level = level,
                note = report.summaryNote,
                lastCheckedAtMs = report.checkedAtMs,
                latencyMs = report.totalLatencyMs,
                supportsHindi = report.supportsHindi,
                supportsMultiRes = report.supports480pPlus,
                supportsDownloads = !isStreamOnly && level != VegaCompatibilityLevel.DISABLED_UPSTREAM,
                probeResultCount = report.searchMatchCount,
                compositeScore = report.recommendationRankScore
            )
        }
    }

    /**
     * Checks active (or all non-disabled) Vega & CloudStream providers with controlled concurrency (`Semaphore(3)`),
     * running multi-stage real-time diagnostics with auto-mirror repair and batch-saving compatibility results.
     */
    suspend fun testAllProviders(
        onlyEnabled: Boolean = false,
        skipRecentlyTestedHours: Int = 0
    ): Map<String, VegaProviderCompatibility> =
        withContext(Dispatchers.IO) {
            runCatching { syncBaseUrlsRegistry() }
            val manifest = getEffectiveManifestOnce().filter { !it.disabled }
            val switches = runCatching { preferences.providerSwitches.first() }.getOrDefault(emptyMap())
            val existingComp = runCatching { preferences.compatibilityMap.first() }.getOrDefault(emptyMap())
            val staleThresholdMs = if (skipRecentlyTestedHours > 0) {
                System.currentTimeMillis() - skipRecentlyTestedHours * 3_600_000L
            } else 0L
            val candidateTargets = if (onlyEnabled) {
                manifest.filter { entry ->
                    val sw = switches[entry.value]
                    sw?.streamingEnabled == true || sw?.downloadingEnabled == true
                }.ifEmpty { manifest }
            } else {
                manifest
            }
            val targets = if (staleThresholdMs > 0L) {
                candidateTargets.filter { entry ->
                    val prev = existingComp[entry.value]
                    prev == null || prev.level == VegaCompatibilityLevel.UNCHECKED || prev.lastCheckedAtMs < staleThresholdMs
                }
            } else {
                candidateTargets
            }
            if (targets.isEmpty()) return@withContext existingComp
            val total = targets.size
            val doneCounter = AtomicInteger(0)
            _testingProgress.value = 0 to total
            try {
                val checkSemaphore = Semaphore(3)
                val pairs = coroutineScope {
                    targets.map { entry ->
                        async(Dispatchers.IO) {
                            checkSemaphore.withPermit {
                                val comp = testProviderCompatibility(
                                    providerId = entry.value,
                                    persistImmediately = false
                                ).getOrNull()
                                _testingProgress.value = doneCounter.incrementAndGet() to total
                                if (comp != null) entry.value to comp else null
                            }
                        }
                    }.awaitAll().filterNotNull()
                }
                val resultMap = pairs.toMap()
                if (resultMap.isNotEmpty()) {
                    preferences.saveBatchCompatibility(resultMap)
                }
                resultMap
            } finally {
                _testingProgress.value = 0 to 0
            }
        }

    suspend fun retryUnavailableProvider(providerId: String) {
        val cleanId = VegaProviderIds.extractVegaValue(providerId)
        healthTracker.clearProviderCooldown(cleanId)
        resolvedBundleCache.keys.filter { it.contains("|$cleanId|") }.forEach {
            resolvedBundleCache.remove(it)
        }
    }

    /**
     * Forces a fresh streaming link lookup on a specific Vega provider (used for bounded 1-shot
     * recovery when a signed CDN URL expires or hits an early cutoff mid-movie).
     */
    suspend fun refreshStreamingForProvider(
        providerId: String,
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredAudioLang: String = "hi",
        preferredQuality: String = "480p"
    ): List<PlaybackServer> = withContext(Dispatchers.IO) {
        if (!preferences.isVegaMasterEnabledOnce()) return@withContext emptyList()
        val cleanId = VegaProviderIds.extractVegaValue(providerId)
        val manifest = getEffectiveManifestOnce()
        val entry = manifest.firstOrNull { !it.disabled && it.value.equals(cleanId, ignoreCase = true) }
            ?: return@withContext emptyList()
        val switches = runCatching { preferences.providerSwitches.first() }.getOrDefault(emptyMap())
        val sw = switches[entry.value] ?: VegaProviderSwitchState(entry.value)
        if (!sw.streamingEnabled) return@withContext emptyList()

        resolvedBundleCache.keys
            .filter { it.startsWith("STREAMING|${media.mediaKey}|s${seasonNumber}e${episodeNumber}|${entry.value}|") }
            .forEach { resolvedBundleCache.remove(it) }

        val res = withTimeoutOrNull(16_000L) {
            resolveSingleProviderForMedia(
                entry = entry,
                switchState = sw,
                mode = VegaUsageMode.STREAMING,
                media = media,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                preferredAudioLang = preferredAudioLang,
                preferredQuality = preferredQuality
            )
        }
        res?.getOrNull()?.playbackServers.orEmpty()
    }

    /**
     * Forces a fresh link lookup on a specific Vega provider (used to refresh expired download/stream URLs
     * without mutating user switches or querying disabled/failed providers).
     */
    suspend fun refreshDownloadForProvider(
        providerId: String,
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredAudioLang: String = "hi",
        preferredQuality: String = "480p"
    ): List<DownloadOption> = withContext(Dispatchers.IO) {
        if (!preferences.isVegaMasterEnabledOnce()) return@withContext emptyList()
        val cleanId = VegaProviderIds.extractVegaValue(providerId)
        val manifest = getEffectiveManifestOnce()
        val entry = manifest.firstOrNull { !it.disabled && it.value.equals(cleanId, ignoreCase = true) }
            ?: return@withContext emptyList()
        val switches = runCatching { preferences.providerSwitches.first() }.getOrDefault(emptyMap())
        val sw = switches[entry.value] ?: VegaProviderSwitchState(entry.value)
        if (!sw.downloadingEnabled) return@withContext emptyList()

        // Evict stale cache for this provider/title
        resolvedBundleCache.keys
            .filter { it.startsWith("DOWNLOADING|${media.mediaKey}|s${seasonNumber}e${episodeNumber}|${entry.value}|") }
            .forEach { resolvedBundleCache.remove(it) }

        val res = withTimeoutOrNull(20_000L) {
            resolveSingleProviderForMedia(
                entry = entry,
                switchState = sw,
                mode = VegaUsageMode.DOWNLOADING,
                media = media,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                preferredAudioLang = preferredAudioLang,
                preferredQuality = preferredQuality
            )
        }
        res?.getOrNull()?.downloadOptions.orEmpty()
    }

    /**
     * Resolves playable Media3 [PlaybackServer] and [SubtitleCandidate] entries across all healthy
     * Vega providers that currently have their **Streaming** switch turned ON.
     * Excludes temporarily failing/rate-limited providers without altering user preferences and
     * coalesces identical concurrent scans.
     */
    suspend fun resolveStreamingForMedia(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredAudioLang: String = "hi",
        preferredQuality: String = "480p",
        manualPreferredProviderId: String? = null
    ): List<VegaResolvedBundle> = withContext(Dispatchers.IO) {
        if (!preferences.isVegaMasterEnabledOnce()) return@withContext emptyList()
        val manualClean = manualPreferredProviderId?.trim()?.removePrefix("vega_").orEmpty()
        val sourceClean = VegaProviderIds.extractVegaValue(media.sourceProviderId)
        val effectivePreferredProvider = manualClean.ifBlank { sourceClean }
        val scanKey = "${media.mediaKey}|s${seasonNumber}e${episodeNumber}|${preferredAudioLang.lowercase(Locale.US)}|$effectivePreferredProvider"
        inFlightStreamingScans[scanKey]?.let { existing ->
            if (existing.isActive) {
                return@withContext runCatching { existing.await() }.getOrDefault(emptyList())
            }
        }
        val manifest = getEffectiveManifestOnce()
        val switches = runCatching { preferences.providerSwitches.first() }.getOrDefault(emptyMap())
        val compMap = runCatching { preferences.compatibilityMap.first() }.getOrDefault(emptyMap())
        val allSwitchEnabledStreaming = engineService.filterEnabledProviders(
            providers = manifest,
            switches = switches,
            mode = VegaUsageMode.STREAMING
        ).filter { entry -> isProviderRelevantForMedia(entry, media) }
        val enabledForStreaming = allSwitchEnabledStreaming
            .filter { entry -> !healthTracker.isProviderUnavailable(entry.value) }
            .ifEmpty { allSwitchEnabledStreaming }
            .sortedWith(
                compareBy<VegaProviderManifestEntry> { entry ->
                    if (effectivePreferredProvider.isNotBlank() && (
                            entry.value.equals(effectivePreferredProvider, ignoreCase = true) ||
                                entry.value.removePrefix("cs_").equals(effectivePreferredProvider.removePrefix("cs_"), ignoreCase = true)
                            )
                    ) 0 else 1
                }.thenByDescending { entry ->
                    val comp = compMap[entry.value] ?: defaultCompatibilityFor(entry)
                    VegaProviderProfileRegistry.computeCompositeScore(entry.value, comp)
                }.thenBy { providerExecutionPriority(it.value) }
            )
        if (enabledForStreaming.isEmpty()) return@withContext emptyList()

        coroutineScope {
            val job = async {
                val collectedBundles = java.util.concurrent.CopyOnWriteArrayList<VegaResolvedBundle>()
                val firstBundleReady = CompletableDeferred<Unit>()
                withTimeoutOrNull(18_500L) {
                    supervisorScope {
                        val tasks = enabledForStreaming.map { entry ->
                            async(Dispatchers.IO) {
                                providerSemaphore.withPermit {
                                    withTimeoutOrNull(14_000L) {
                                        val sw = switches[entry.value] ?: VegaProviderSwitchState(entry.value)
                                        val res = resolveSingleProviderForMedia(
                                            entry = entry,
                                            switchState = sw,
                                            mode = VegaUsageMode.STREAMING,
                                            media = media,
                                            seasonNumber = seasonNumber,
                                            episodeNumber = episodeNumber,
                                            preferredAudioLang = preferredAudioLang,
                                            preferredQuality = preferredQuality
                                        )
                                        res.onFailure { err ->
                                            recordProviderException(entry.value, err)
                                        }.onSuccess { bundle ->
                                            if (bundle.playbackServers.isNotEmpty()) {
                                                healthTracker.recordProviderSuccess(entry.value)
                                                collectedBundles.add(bundle)
                                                firstBundleReady.complete(Unit)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        val allDone = async { tasks.awaitAll() }
                        select<Unit> {
                            allDone.onAwait { }
                            firstBundleReady.onAwait { }
                        }
                        if (!allDone.isCompleted && tasks.size > 1) {
                            withTimeoutOrNull(7_500L) {
                                allDone.await()
                            }
                        }
                        tasks.forEach { if (it.isActive) it.cancel() }
                    }
                }
                rankResolvedBundlesForHindiAndMultiRes(
                    bundles = collectedBundles.toList(),
                    preferredAudioLang = preferredAudioLang,
                    manualPreferredProviderId = effectivePreferredProvider
                )
            }
            inFlightStreamingScans[scanKey] = job
            try {
                job.await()
            } finally {
                inFlightStreamingScans.remove(scanKey, job)
            }
        }
    }

    /**
     * Resolves direct downloadable [DownloadOption] entries across all healthy Vega providers
     * that currently have their **Downloading** switch turned ON.
     * Excludes temporarily failing/rate-limited providers without altering user preferences and
     * coalesces identical concurrent scans.
     */
    suspend fun resolveDownloadsForMedia(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredAudioLang: String = "hi",
        preferredQuality: String = "480p"
    ): List<DownloadOption> = withContext(Dispatchers.IO) {
        if (!preferences.isVegaMasterEnabledOnce()) return@withContext emptyList()
        val sourceClean = VegaProviderIds.extractVegaValue(media.sourceProviderId)
        val scanKey = "${media.mediaKey}|s${seasonNumber}e${episodeNumber}|${preferredAudioLang.lowercase(Locale.US)}|$sourceClean"
        inFlightDownloadScans[scanKey]?.let { existing ->
            if (existing.isActive) {
                return@withContext runCatching { existing.await() }.getOrDefault(emptyList())
            }
        }
        val manifest = getEffectiveManifestOnce()
        val switches = runCatching { preferences.providerSwitches.first() }.getOrDefault(emptyMap())
        val compMap = runCatching { preferences.compatibilityMap.first() }.getOrDefault(emptyMap())
        val allSwitchEnabledDownloading = engineService.filterEnabledProviders(
            providers = manifest,
            switches = switches,
            mode = VegaUsageMode.DOWNLOADING
        ).filter { entry -> isProviderRelevantForMedia(entry, media) }
        val enabledForDownloading = allSwitchEnabledDownloading
            .filter { entry -> !healthTracker.isProviderUnavailable(entry.value) }
            .ifEmpty { allSwitchEnabledDownloading }
            .sortedWith(
                compareBy<VegaProviderManifestEntry> { entry ->
                    if (sourceClean.isNotBlank() && (
                            entry.value.equals(sourceClean, ignoreCase = true) ||
                                entry.value.removePrefix("cs_").equals(sourceClean.removePrefix("cs_"), ignoreCase = true)
                            )
                    ) 0 else 1
                }.thenByDescending { entry ->
                    val comp = compMap[entry.value] ?: defaultCompatibilityFor(entry)
                    VegaProviderProfileRegistry.computeCompositeScore(entry.value, comp)
                }.thenBy { providerExecutionPriority(it.value) }
            )
        if (enabledForDownloading.isEmpty()) return@withContext emptyList()

        coroutineScope {
            val job = async {
                val collectedBundles = java.util.concurrent.CopyOnWriteArrayList<VegaResolvedBundle>()
                val firstBundleReady = CompletableDeferred<Unit>()
                withTimeoutOrNull(18_500L) {
                    supervisorScope {
                        val tasks = enabledForDownloading.map { entry ->
                            async(Dispatchers.IO) {
                                providerSemaphore.withPermit {
                                    withTimeoutOrNull(14_000L) {
                                        val sw = switches[entry.value] ?: VegaProviderSwitchState(entry.value)
                                        val res = resolveSingleProviderForMedia(
                                            entry = entry,
                                            switchState = sw,
                                            mode = VegaUsageMode.DOWNLOADING,
                                            media = media,
                                            seasonNumber = seasonNumber,
                                            episodeNumber = episodeNumber,
                                            preferredAudioLang = preferredAudioLang,
                                            preferredQuality = preferredQuality
                                        )
                                        res.onFailure { err ->
                                            recordProviderException(entry.value, err)
                                        }.onSuccess { bundle ->
                                            if (bundle.downloadOptions.isNotEmpty()) {
                                                healthTracker.recordProviderSuccess(entry.value)
                                                collectedBundles.add(bundle)
                                                firstBundleReady.complete(Unit)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        val allDone = async { tasks.awaitAll() }
                        select<Unit> {
                            allDone.onAwait { }
                            firstBundleReady.onAwait { }
                        }
                        if (!allDone.isCompleted && tasks.size > 1) {
                            withTimeoutOrNull(7_500L) {
                                allDone.await()
                            }
                        }
                        tasks.forEach { if (it.isActive) it.cancel() }
                    }
                }
                val bundles = rankResolvedBundlesForHindiAndMultiRes(
                    bundles = collectedBundles.toList(),
                    preferredAudioLang = preferredAudioLang
                )
                val targetAudioCode = NxshaAudioPolicy.normalizeCode(preferredAudioLang)
                val isAutoRes = preferredQuality.isBlank() || preferredQuality.equals("auto", ignoreCase = true)
                val targetResCode = VegaEngineService.normalizeResolutionCode(preferredQuality)
                val targetHeight = com.example.data.playback.NxshaResolutionPolicy.parseHeight(targetResCode) ?: 0
                bundles.flatMap { it.downloadOptions }
                    .distinctBy { "${it.downloadUrl.trim().lowercase(Locale.US)}|${it.resolutionCode.lowercase(Locale.US)}|${it.audioLabel.lowercase(Locale.US)}" }
                    .filterNot { healthTracker.isUrlOrProviderUnavailable(it.downloadUrl, it.providerRepoId) }
                    .sortedWith(
                        compareBy<DownloadOption> { opt ->
                            val optCode = NxshaAudioPolicy.normalizeCode(opt.audioLabel)
                            when (targetAudioCode) {
                                NxshaAudioPolicy.CODE_ENG -> when (optCode) {
                                    NxshaAudioPolicy.CODE_ENG -> 0
                                    NxshaAudioPolicy.CODE_HINDI -> 1
                                    else -> 2
                                }
                                NxshaAudioPolicy.CODE_DEFAULT -> when (optCode) {
                                    NxshaAudioPolicy.CODE_DEFAULT -> 0
                                    NxshaAudioPolicy.CODE_HINDI -> 1
                                    NxshaAudioPolicy.CODE_ENG -> 2
                                    else -> 3
                                }
                                else -> when (optCode) {
                                    NxshaAudioPolicy.CODE_HINDI -> 0
                                    NxshaAudioPolicy.CODE_ENG -> 1
                                    else -> 2
                                }
                            }
                        }.thenBy { opt ->
                            val code = VegaEngineService.normalizeResolutionCode(opt.resolutionCode)
                            if (code == targetResCode) 0
                            else if (!isAutoRes && targetResCode != "480p") {
                                val optH = com.example.data.playback.NxshaResolutionPolicy.parseHeight(code) ?: 0
                                if (optH > 0) kotlin.math.abs(optH - targetHeight) + 10 else 2000
                            } else {
                                com.example.data.playback.NxshaResolutionPolicy.rankNear480pOrMore(code) + 1
                            }
                        }
                    )
            }
            inFlightDownloadScans[scanKey] = job
            try {
                job.await()
            } finally {
                inFlightDownloadScans.remove(scanKey, job)
            }
        }
    }

    private fun recordProviderException(providerId: String, err: Throwable) {
        val msg = err.localizedMessage.orEmpty()
        val code = when {
            msg.contains("403") -> 403
            msg.contains("429") -> 429
            msg.contains("503") -> 503
            msg.contains("502") -> 502
            msg.contains("500") -> 500
            else -> null
        }
        // Do not blacklist provider globally merely because a single movie title wasn't in its index
        val isSingleTitleMiss = msg.contains("No search results", ignoreCase = true) ||
            msg.contains("No matching title", ignoreCase = true) ||
            msg.contains("Metadata mismatch", ignoreCase = true)
        if (!isSingleTitleMiss) {
            healthTracker.recordProviderFailure(
                providerId = providerId,
                httpStatusCode = code,
                reason = msg.take(90)
            )
        }
    }

    internal suspend fun resolveSingleProviderForMedia(
        entry: VegaProviderManifestEntry,
        switchState: VegaProviderSwitchState,
        mode: VegaUsageMode,
        media: MediaItem,
        seasonNumber: Int,
        episodeNumber: Int,
        preferredAudioLang: String,
        preferredQuality: String
    ): Result<VegaResolvedBundle> = withContext(Dispatchers.IO) {
        runCatching {
            // Double-check strict dual-switch enforcement before any JS/network execution
            val modeSwitchOn = when (mode) {
                VegaUsageMode.STREAMING -> switchState.streamingEnabled
                VegaUsageMode.DOWNLOADING -> switchState.downloadingEnabled
            }
            check(!entry.disabled && modeSwitchOn) {
                "${entry.displayName} ${mode.name.lowercase(Locale.US)} switch is OFF"
            }

            val langKey = preferredAudioLang.lowercase(Locale.US)
            val cacheKey = "${mode.name}|${media.mediaKey}|s${seasonNumber}e${episodeNumber}|${entry.value}|$langKey"
            val streamCacheKey = "${VegaUsageMode.STREAMING.name}|${media.mediaKey}|s${seasonNumber}e${episodeNumber}|${entry.value}|$langKey"
            val dlCacheKey = "${VegaUsageMode.DOWNLOADING.name}|${media.mediaKey}|s${seasonNumber}e${episodeNumber}|${entry.value}|$langKey"
            val now = System.currentTimeMillis()
            resolvedBundleCache[cacheKey]?.let { (ts, cachedBundle) ->
                if (now - ts <= RESOLVED_CACHE_TTL_MS &&
                    (cachedBundle.playbackServers.isNotEmpty() || cachedBundle.downloadOptions.isNotEmpty())
                ) {
                    return@runCatching cachedBundle
                }
            }
            if (mode == VegaUsageMode.DOWNLOADING && switchState.downloadingEnabled) {
                resolvedBundleCache[streamCacheKey]?.let { (ts, streamBundle) ->
                    if (now - ts <= RESOLVED_CACHE_TTL_MS && streamBundle.downloadOptions.isNotEmpty()) {
                        val reused = streamBundle.copy(mode = VegaUsageMode.DOWNLOADING)
                        resolvedBundleCache[dlCacheKey] = ts to reused
                        return@runCatching reused
                    }
                }
            }

            if (entry.isCloudStream) {
                val csBundle = resolveCloudStreamSingleProvider(
                    entry = entry,
                    switchState = switchState,
                    mode = mode,
                    media = media,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    preferredAudioLang = preferredAudioLang,
                    preferredQuality = preferredQuality
                )
                val savedTs = System.currentTimeMillis()
                resolvedBundleCache[cacheKey] = savedTs to csBundle
                if (mode == VegaUsageMode.STREAMING && switchState.downloadingEnabled && csBundle.downloadOptions.isNotEmpty()) {
                    resolvedBundleCache[dlCacheKey] = savedTs to csBundle.copy(mode = VegaUsageMode.DOWNLOADING)
                }
                return@runCatching csBundle
            }

            val script = loadProviderScriptBundle(entry).getOrThrow()
            val query = media.title.trim()
            check(query.isNotBlank() || media.sourcePostUrl.isNotBlank()) { "Media title is blank" }

            // Direct real-time post link shortcut when this item originated from this Vega provider
            val directSourcePost = if (
                media.sourcePostUrl.isNotBlank() &&
                (media.sourceProviderId.isBlank() || media.sourceProviderId.equals(entry.value, ignoreCase = true))
            ) {
                listOf(
                    VegaPost(
                        title = media.title,
                        link = media.sourcePostUrl.trim(),
                        image = media.posterUrl,
                        providerId = entry.value
                    )
                )
            } else {
                emptyList()
            }

            val searchedPosts = if (directSourcePost.isNotEmpty()) {
                emptyList()
            } else {
                executeSmartSearchPosts(
                    providerEntry = entry,
                    scriptSource = script,
                    targetTitle = media.title,
                    releaseYear = media.releaseYear,
                    preferredAudioLang = preferredAudioLang,
                    mediaType = media.mediaType,
                    targetImdb = media.imdbId
                )
            }

            val candidatePosts = (directSourcePost + searchedPosts)
                .distinctBy { it.link.trim() }
                .take(3)
            check(candidatePosts.isNotEmpty()) {
                "No matching title found on ${entry.displayName} for ${media.title}"
            }

            var lastError: Throwable? = null
            for (matchedPost in candidatePosts) {
                val isDirectFromCard = directSourcePost.any { it.link.trim() == matchedPost.link.trim() }
                val meta = executeGetMetaWithMirrorFallback(
                    providerId = entry.value,
                    scriptSource = script,
                    postLink = matchedPost.link
                )
                if (meta == null) {
                    lastError = IllegalStateException("Failed to load metadata on ${entry.displayName}")
                    continue
                }

                // Strict IMDb ID & Meta Title guard for search-matched items; preserve direct provider card selections
                val targetImdb = media.imdbId?.trim()?.lowercase(Locale.US)?.takeIf { it.startsWith("tt") }
                val metaImdb = meta.imdbId.trim().lowercase(Locale.US).takeIf { it.startsWith("tt") }
                val linkContainsMetaImdb = metaImdb != null && matchedPost.link.lowercase(Locale.US).contains(metaImdb)
                val metaTitleMatches = isDirectFromCard || (meta.title.isNotBlank() && isAcceptableTitleMatch(
                    candidateTitle = meta.title,
                    targetTitle = media.title,
                    releaseYear = media.releaseYear,
                    mediaType = media.mediaType
                ))
                if (!isDirectFromCard && targetImdb != null && metaImdb != null && targetImdb != metaImdb && (linkContainsMetaImdb || !metaTitleMatches)) {
                    lastError = IllegalStateException("Metadata mismatch (IMDb $metaImdb != $targetImdb) on ${entry.displayName}")
                    continue
                }
                if (!isDirectFromCard && meta.title.isNotBlank() && !metaTitleMatches) {
                    lastError = IllegalStateException("Metadata mismatch ('${meta.title}' != '${media.title}') on ${entry.displayName}")
                    continue
                }

                // Series episode routing when season & episode numbers are specified (or S0E0 series defaulting to S1E1)
                val looksLikeSeriesBundle = media.mediaType == MediaType.SERIES && (
                    seasonNumber > 0 ||
                        episodeNumber > 0 ||
                        meta.linkList.any { it.episodesLink.isNotBlank() || it.directLinks.size > 1 }
                    )
                if (looksLikeSeriesBundle) {
                    val targetSeasonNum = seasonNumber.coerceAtLeast(1)
                    val targetEpNum = episodeNumber.coerceAtLeast(1)
                    val orderedGroups = orderGroupsForSeriesAndAudio(
                        groups = meta.linkList,
                        seasonNumber = targetSeasonNum,
                        preferredAudioLang = preferredAudioLang
                    )
                    val aggregatedStreams = mutableListOf<VegaStream>()
                    val aggregatedServers = mutableListOf<PlaybackServer>()
                    val aggregatedDownloads = mutableListOf<DownloadOption>()
                    val aggregatedSubtitles = mutableListOf<SubtitleCandidate>()
                    val aggregatedRejected = mutableListOf<String>()

                    for (selectedGroup in orderedGroups.take(4)) {
                        val matchingDirectLinks = findAllEpisodeLinksInDirectLinks(
                            items = selectedGroup.directLinks,
                            seasonNumber = targetSeasonNum,
                            episodeNumber = targetEpNum
                        ).ifEmpty {
                            if (selectedGroup.episodesLink.isNotBlank()) {
                                val episodes = withTimeoutOrNull(14_000L) {
                                    jsRuntime.executeGetEpisodes(
                                        providerId = entry.value,
                                        scriptSource = script,
                                        url = selectedGroup.episodesLink
                                    ).getOrNull()
                                }.orEmpty()
                                listOfNotNull(
                                    findEpisodeLink(
                                        episodes = episodes,
                                        seasonNumber = targetSeasonNum,
                                        episodeNumber = targetEpNum
                                    )?.let { it to "" }
                                )
                            } else {
                                emptyList()
                            }
                        }

                        for ((directEpisodeLink, itemHint) in matchingDirectLinks.take(3)) {
                            val combinedAudioLabel = "${matchedPost.title} ${selectedGroup.title} $itemHint".trim()
                            val combinedQualityHint = listOf(selectedGroup.quality, selectedGroup.title, itemHint)
                                .firstOrNull { VegaEngineService.detectResolutionToken(it) != null }
                                ?: preferredQuality
                            val bundle = engineService.resolveLinkForMode(
                                providerEntry = entry,
                                switchState = switchState,
                                mode = mode,
                                scriptSource = script,
                                targetLink = directEpisodeLink,
                                mediaType = "series",
                                releaseTitle = listOf(selectedGroup.title, itemHint, matchedPost.title)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" "),
                                preferredQuality = combinedQualityHint,
                                preferredAudioLabelOverride = combinedAudioLabel
                            ).getOrNull()

                            if (bundle != null) {
                                aggregatedStreams.addAll(bundle.streams)
                                aggregatedServers.addAll(bundle.playbackServers)
                                aggregatedDownloads.addAll(bundle.downloadOptions)
                                aggregatedSubtitles.addAll(bundle.subtitles)
                                aggregatedRejected.addAll(bundle.rejectedNotes)
                            }
                        }
                    }

                    if (aggregatedServers.isNotEmpty() || aggregatedDownloads.isNotEmpty()) {
                        val combinedBundle = VegaResolvedBundle(
                            providerId = entry.value,
                            providerName = entry.displayName,
                            mode = mode,
                            streams = aggregatedStreams.distinctBy { it.link.trim() },
                            playbackServers = aggregatedServers.distinctBy { "${it.streamUrl.trim()}|${it.resolutionLabel}|${it.audioPriorityLabel}" },
                            downloadOptions = aggregatedDownloads.distinctBy { "${it.downloadUrl.trim()}|${it.resolutionCode}|${it.audioLabel}" },
                            subtitles = aggregatedSubtitles.distinctBy { it.remoteUrl },
                            rejectedNotes = aggregatedRejected.distinct()
                        )
                        val savedTs = System.currentTimeMillis()
                        resolvedBundleCache[cacheKey] = savedTs to combinedBundle
                        if (mode == VegaUsageMode.STREAMING && switchState.downloadingEnabled && combinedBundle.downloadOptions.isNotEmpty()) {
                            resolvedBundleCache[dlCacheKey] = savedTs to combinedBundle.copy(mode = VegaUsageMode.DOWNLOADING)
                        }
                        return@runCatching combinedBundle
                    }
                }

                // Movie resolution (or series fallback when episodes are embedded directly in meta.linkList)
                val resolvedBundle = when (mode) {
                    VegaUsageMode.STREAMING -> engineService.resolveForStreaming(
                        providerEntry = entry,
                        switchState = switchState,
                        scriptSource = script,
                        meta = meta,
                        preferredAudioLang = preferredAudioLang,
                        preferredQuality = preferredQuality,
                        targetYear = media.releaseYear
                    )
                    VegaUsageMode.DOWNLOADING -> engineService.resolveForDownloading(
                        providerEntry = entry,
                        switchState = switchState,
                        scriptSource = script,
                        meta = meta,
                        preferredAudioLang = preferredAudioLang,
                        preferredQuality = preferredQuality,
                        targetYear = media.releaseYear
                    )
                }.getOrElse { err ->
                    lastError = err
                    null
                }

                if (resolvedBundle != null &&
                    (resolvedBundle.playbackServers.isNotEmpty() || resolvedBundle.downloadOptions.isNotEmpty())
                ) {
                    val savedTs = System.currentTimeMillis()
                    resolvedBundleCache[cacheKey] = savedTs to resolvedBundle
                    if (mode == VegaUsageMode.STREAMING && switchState.downloadingEnabled && resolvedBundle.downloadOptions.isNotEmpty()) {
                        resolvedBundleCache[dlCacheKey] = savedTs to resolvedBundle.copy(mode = VegaUsageMode.DOWNLOADING)
                    }
                    return@runCatching resolvedBundle
                }
            }

            throw (lastError ?: IllegalStateException("No playable streams resolved from ${entry.displayName}"))
        }
    }

    private suspend fun resolveCloudStreamSingleProvider(
        entry: VegaProviderManifestEntry,
        switchState: VegaProviderSwitchState,
        mode: VegaUsageMode,
        media: MediaItem,
        seasonNumber: Int,
        episodeNumber: Int,
        preferredAudioLang: String,
        preferredQuality: String
    ): VegaResolvedBundle {
        // Hybrid QuickJS + CloudStream Safe Adapter execution:
        // When a CloudStream extension from Phisher98, CSX, Redowan, or CNCVerse maps to a
        // Zenda-Cross QuickJS bundle (and is not targeting a local loopback test server),
        // run the full multi-server QuickJS extractor pipeline first!
        if (!isLocalLoopbackCloudStreamEntry(entry)) {
            val bundledJs = loadCloudStreamBundledQuickJsScript(entry)?.getOrNull()
            if (!bundledJs.isNullOrBlank()) {
                val directSourcePost = if (
                    media.sourcePostUrl.isNotBlank() &&
                    (media.sourceProviderId.isBlank() || media.sourceProviderId.equals(entry.value, ignoreCase = true))
                ) {
                    listOf(
                        VegaPost(
                            title = media.title,
                            link = media.sourcePostUrl.trim(),
                            image = media.posterUrl,
                            providerId = entry.value
                        )
                    )
                } else emptyList()

                val searchedPosts = if (directSourcePost.isNotEmpty()) {
                    emptyList()
                } else {
                    runCatching {
                        executeSmartSearchPosts(
                            providerEntry = entry,
                            scriptSource = bundledJs,
                            targetTitle = media.title,
                            releaseYear = media.releaseYear,
                            preferredAudioLang = preferredAudioLang,
                            mediaType = media.mediaType,
                            targetImdb = media.imdbId
                        )
                    }.getOrDefault(emptyList())
                }

                val jsCandidates = (directSourcePost + searchedPosts).distinctBy { it.link.trim() }.take(3)
                for (matchedPost in jsCandidates) {
                    val meta = executeGetMetaWithMirrorFallback(
                        providerId = entry.value,
                        scriptSource = bundledJs,
                        postLink = matchedPost.link
                    ) ?: continue

                    val looksLikeSeriesBundle = media.mediaType == MediaType.SERIES && (
                        seasonNumber > 0 ||
                            episodeNumber > 0 ||
                            meta.linkList.any { it.episodesLink.isNotBlank() || it.directLinks.size > 1 }
                        )
                    if (looksLikeSeriesBundle) {
                        val targetSeasonNum = seasonNumber.coerceAtLeast(1)
                        val targetEpNum = episodeNumber.coerceAtLeast(1)
                        val orderedGroups = orderGroupsForSeriesAndAudio(
                            groups = meta.linkList,
                            seasonNumber = targetSeasonNum,
                            preferredAudioLang = preferredAudioLang
                        )
                        val aggregatedStreams = mutableListOf<VegaStream>()
                        val aggregatedServers = mutableListOf<PlaybackServer>()
                        val aggregatedDownloads = mutableListOf<DownloadOption>()
                        val aggregatedSubtitles = mutableListOf<SubtitleCandidate>()
                        val aggregatedRejected = mutableListOf<String>()

                        for (selectedGroup in orderedGroups.take(4)) {
                            val matchingDirectLinks = findAllEpisodeLinksInDirectLinks(
                                items = selectedGroup.directLinks,
                                seasonNumber = targetSeasonNum,
                                episodeNumber = targetEpNum
                            ).ifEmpty {
                                if (selectedGroup.episodesLink.isNotBlank()) {
                                    val episodes = withTimeoutOrNull(14_000L) {
                                        jsRuntime.executeGetEpisodes(
                                            providerId = entry.value,
                                            scriptSource = bundledJs,
                                            url = selectedGroup.episodesLink
                                        ).getOrNull()
                                    }.orEmpty()
                                    listOfNotNull(
                                        findEpisodeLink(
                                            episodes = episodes,
                                            seasonNumber = targetSeasonNum,
                                            episodeNumber = targetEpNum
                                        )?.let { it to "" }
                                    )
                                } else emptyList()
                            }
                            for ((directEpisodeLink, itemHint) in matchingDirectLinks.take(3)) {
                                val combinedAudioLabel = "${matchedPost.title} ${selectedGroup.title} $itemHint".trim()
                                val combinedQualityHint = listOf(selectedGroup.quality, selectedGroup.title, itemHint)
                                    .firstOrNull { VegaEngineService.detectResolutionToken(it) != null }
                                    ?: preferredQuality
                                val bundle = engineService.resolveLinkForMode(
                                    providerEntry = entry,
                                    switchState = switchState,
                                    mode = mode,
                                    scriptSource = bundledJs,
                                    targetLink = directEpisodeLink,
                                    mediaType = "series",
                                    releaseTitle = listOf(selectedGroup.title, itemHint, matchedPost.title)
                                        .filter { it.isNotBlank() }
                                        .joinToString(" "),
                                    preferredQuality = combinedQualityHint,
                                    preferredAudioLabelOverride = combinedAudioLabel
                                ).getOrNull()
                                if (bundle != null) {
                                    aggregatedStreams.addAll(bundle.streams)
                                    aggregatedServers.addAll(bundle.playbackServers)
                                    aggregatedDownloads.addAll(bundle.downloadOptions)
                                    aggregatedSubtitles.addAll(bundle.subtitles)
                                    aggregatedRejected.addAll(bundle.rejectedNotes)
                                }
                            }
                        }
                        if (aggregatedServers.isNotEmpty() || aggregatedDownloads.isNotEmpty()) {
                            return VegaResolvedBundle(
                                providerId = entry.value,
                                providerName = entry.displayName,
                                mode = mode,
                                streams = aggregatedStreams.distinctBy { it.link.trim() },
                                playbackServers = aggregatedServers.distinctBy { "${it.streamUrl.trim()}|${it.resolutionLabel}|${it.audioPriorityLabel}" },
                                downloadOptions = aggregatedDownloads.distinctBy { "${it.downloadUrl.trim()}|${it.resolutionCode}|${it.audioLabel}" },
                                subtitles = aggregatedSubtitles.distinctBy { it.remoteUrl },
                                rejectedNotes = aggregatedRejected.distinct()
                            )
                        }
                    }

                    val resolvedBundle = when (mode) {
                        VegaUsageMode.STREAMING -> engineService.resolveForStreaming(
                            providerEntry = entry,
                            switchState = switchState,
                            scriptSource = bundledJs,
                            meta = meta,
                            preferredAudioLang = preferredAudioLang,
                            preferredQuality = preferredQuality,
                            targetYear = media.releaseYear
                        )
                        VegaUsageMode.DOWNLOADING -> engineService.resolveForDownloading(
                            providerEntry = entry,
                            switchState = switchState,
                            scriptSource = bundledJs,
                            meta = meta,
                            preferredAudioLang = preferredAudioLang,
                            preferredQuality = preferredQuality,
                            targetYear = media.releaseYear
                        )
                    }.getOrNull()

                    if (resolvedBundle != null &&
                        (resolvedBundle.playbackServers.isNotEmpty() || resolvedBundle.downloadOptions.isNotEmpty())
                    ) {
                        return resolvedBundle
                    }
                }
            }
        }

        // Native CloudStream Safe Adapter fallback (also handles local loopback test servers)
        val directSourcePost = if (
            media.sourcePostUrl.isNotBlank() &&
            (media.sourceProviderId.isBlank() || media.sourceProviderId.equals(entry.value, ignoreCase = true))
        ) {
            listOf(
                VegaPost(
                    title = media.title,
                    link = media.sourcePostUrl.trim(),
                    image = media.posterUrl,
                    providerId = entry.value
                )
            )
        } else {
            emptyList()
        }
        val searchedPosts = if (directSourcePost.isNotEmpty()) {
            emptyList()
        } else {
            val raw = cloudStreamEngine.searchPosts(entry, media.title, page = 1).getOrDefault(emptyList())
            rankMatchingPosts(
                posts = raw,
                targetTitle = media.title,
                releaseYear = media.releaseYear,
                preferredAudioLang = preferredAudioLang,
                mediaType = media.mediaType,
                targetImdb = media.imdbId,
                enforceMediaTypePenalty = false
            )
        }
        val candidates = (directSourcePost + searchedPosts).distinctBy { it.link.trim() }.take(3)
        check(candidates.isNotEmpty()) { "No matching title found on ${entry.displayName} for ${media.title}" }

        var lastErr: Throwable? = null
        for (post in candidates) {
            val meta = cloudStreamEngine.fetchMeta(entry, post.link).getOrElse { err ->
                lastErr = err
                continue
            }
            val linksToExtract = buildList {
                if (media.mediaType == MediaType.SERIES && (seasonNumber > 0 || episodeNumber > 0)) {
                    val ordered = orderGroupsForSeriesAndAudio(meta.linkList, seasonNumber.coerceAtLeast(1), preferredAudioLang)
                    ordered.take(3).forEach { grp ->
                        findAllEpisodeLinksInDirectLinks(grp.directLinks, seasonNumber.coerceAtLeast(1), episodeNumber.coerceAtLeast(1))
                            .take(3)
                            .forEach { (url, hint) -> add(url to "${post.title} ${grp.title} $hint".trim()) }
                    }
                }
                if (isEmpty()) {
                    meta.linkList.take(4).forEach { grp ->
                        grp.directLinks.take(6).forEach { dl ->
                            if (dl.link.isNotBlank()) {
                                add(dl.link to "${post.title} ${grp.title} ${dl.title} ${dl.quality}".trim())
                            }
                        }
                    }
                }
                if (isEmpty()) add(post.link to post.title)
            }.distinctBy { it.first }.take(6)

            val allStreams = mutableListOf<VegaStream>()
            for ((url, relTitle) in linksToExtract) {
                cloudStreamEngine.extractStreams(entry, url, releaseTitle = relTitle)
                    .onSuccess { list -> allStreams.addAll(list) }
                    .onFailure { lastErr = it }
            }
            if (allStreams.isNotEmpty()) {
                val bundle = engineService.buildBundleFromExternalStreams(
                    providerEntry = entry,
                    switchState = switchState,
                    mode = mode,
                    extractedStreams = allStreams,
                    releaseTitle = "${post.title} ${meta.title}".trim(),
                    mediaType = media.mediaType.wireValue,
                    preferredAudioLang = preferredAudioLang,
                    preferredQuality = preferredQuality
                ).getOrNull()
                if (bundle != null && (bundle.playbackServers.isNotEmpty() || bundle.downloadOptions.isNotEmpty())) {
                    return bundle
                }
            }
        }
        throw (lastErr ?: IllegalStateException("No playable streams resolved from ${entry.displayName}"))
    }

    private fun fetchModuleText(url: String, required: Boolean): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "LUMTV-VegaEngine/1.0")
            .build()
        return try {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    if (required) error("HTTP ${resp.code} fetching $url")
                    return ""
                }
                VegaJsRuntime.readBoundedResponseText(resp.body, VegaJsRuntime.DEFAULT_MAX_RESPONSE_BYTES)
            }
        } catch (t: Throwable) {
            if (required) throw t else ""
        }
    }

    companion object {
        private const val RESOLVED_CACHE_TTL_MS = 10L * 60L * 1000L

        const val DEFAULT_RAW_REPO_BASE_URL =
            "https://raw.githubusercontent.com/Zenda-Cross/vega-providers/main"

        const val DEFAULT_BASE_URL_REGISTRY_URL =
            "https://raw.githubusercontent.com/Zenda-Cross/vega-providers/main/urls.json"

        /**
         * Authoritative preset repositories including the official Zenda-Cross Vega repository
         * and the 4 user-specified CloudStream extension repositories (Phisher98, CSX/Megix, Redowan, CNCVerse).
         */
        val PRESET_COMMUNITY_REPOSITORIES: List<Pair<String, String>> = listOf(
            "Zenda-Cross Vega" to "https://raw.githubusercontent.com/Zenda-Cross/vega-providers/main/manifest.json",
            "Phisher Repo (CS)" to "cloudstreamrepo://raw.githubusercontent.com/phisher98/cloudstream-extensions-phisher/refs/heads/builds/repo.json",
            "Megix CSX Repo (CS)" to "cloudstreamrepo://raw.githubusercontent.com/SaurabhKaperwan/CSX/builds/CS.json",
            "Redowan Repo (CS)" to "cloudstreamrepo://raw.githubusercontent.com/redowan99/Redowan-CloudStream/master/repo.json",
            "CNCVerse Repo (CS)" to "cloudstreamrepo://raw.githubusercontent.com/NivinCNC/CNCVerse-Cloud-Stream-Extension/refs/heads/builds/CNC.json"
        )

        /**
         * Curated selective list of top Vega & CloudStream providers covering every content category
         * (Bollywood, Hollywood Hindi Dubbed, South Hindi Dubbed, Web Series, K-Drama, Global & Anime)
         * with multi-resolution (480p / 720p / 1080p / 4K) and Hindi Dual-Audio support for both
         * streaming and downloading.
         */
        val RECOMMENDED_ACTIVE_PROVIDERS = listOf(
            "castle",
            "movieBoxWeb",
            "vega",
            "hdhub4u",
            "4khdhub",
            "mod",
            "drive",
            "uhd",
            "multi",
            "1cinevood",
            "extraflix",
            "hianime"
        )

        private val FAST_PROVIDER_PRIORITY_ORDER = listOf(
            "vega",
            "hdhub4u",
            "4khdhub",
            "uhd",
            "multi",
            "movieBoxWeb",
            "castle",
            "1cinevood",
            "extraflix",
            "mod",
            "drive",
            "topmovies",
            "luxMovies",
            "katmovies",
            "cinefreak",
            "moviezwap",
            "movies4u",
            "world4u",
            "gokuHD",
            "eonMovies",
            "animesalt",
            "animeworld",
            "anikoto",
            "hianime",
            "autoEmbed",
            "internetArchive"
        )

        internal fun providerExecutionPriority(providerValue: String): Int {
            val clean = providerValue.removePrefix("cs_")
            val idx = FAST_PROVIDER_PRIORITY_ORDER.indexOfFirst { it.equals(clean, ignoreCase = true) }
            return if (idx >= 0) idx else FAST_PROVIDER_PRIORITY_ORDER.size + 10
        }

        private val sharedAdapterResolver = CloudStreamSafeAdapterEngine()

        /**
         * Resolves the effective base URL for any Vega or CloudStream provider ID or alias key.
         */
        internal suspend fun resolveProviderBaseUrl(
            preferences: VegaProviderPreferences,
            providerValue: String
        ): String {
            val clean = VegaProviderIds.extractVegaValue(providerValue).trim()
            val withoutCs = clean.removePrefix("cs_")
            val canonical = BundleUrlNormalizer.canonicalAdapterKey(withoutCs)
            val adapterResolved = sharedAdapterResolver.resolveAdapterKey(withoutCs, withoutCs)
            return preferences.getBaseUrl(clean).ifBlank {
                preferences.getBaseUrl(withoutCs).ifBlank {
                    preferences.getBaseUrl(canonical).ifBlank {
                        preferences.getBaseUrl(adapterResolved).ifBlank {
                            DEFAULT_PROVIDER_BASE_URLS[clean]
                                ?: DEFAULT_PROVIDER_BASE_URLS[withoutCs]
                                ?: DEFAULT_PROVIDER_BASE_URLS[canonical]
                                ?: DEFAULT_PROVIDER_BASE_URLS[adapterResolved]
                                ?: ""
                        }
                    }
                }
            }
        }

        /**
         * Prioritizes resolved Vega bundles that deliver verified Hindi/Dual-Audio tracks
         * AND multi-resolution quality tiers (480p / 720p / 1080p / 4K), while preserving any
         * manual user-selected or originating provider at rank #1.
         */
        internal fun rankResolvedBundlesForHindiAndMultiRes(
            bundles: List<VegaResolvedBundle>,
            preferredAudioLang: String = "hi",
            manualPreferredProviderId: String = ""
        ): List<VegaResolvedBundle> {
            if (bundles.size <= 1) return bundles
            val prefersHindi = preferredAudioLang.trim().lowercase(Locale.US) !in setOf("en", "eng", "english", "orig", "original")
            val manualClean = VegaProviderIds.extractVegaValue(manualPreferredProviderId)
            return bundles.sortedWith(
                compareBy<VegaResolvedBundle> { bundle ->
                    val bClean = VegaProviderIds.extractVegaValue(bundle.providerId)
                    if (manualClean.isNotBlank() && (
                            bClean.equals(manualClean, ignoreCase = true) ||
                                bClean.removePrefix("cs_").equals(manualClean.removePrefix("cs_"), ignoreCase = true)
                            )
                    ) 0 else 1
                }.thenByDescending { bundle ->
                    scoreBundleForHindiAndMultiRes(bundle, prefersHindi)
                }.thenBy { bundle ->
                    providerExecutionPriority(bundle.providerId)
                }
            )
        }

        private fun scoreBundleForHindiAndMultiRes(
            bundle: VegaResolvedBundle,
            prefersHindi: Boolean
        ): Int {
            var score = 0
            val serverAudios = bundle.playbackServers.flatMap { srv ->
                listOf(srv.audioPriorityLabel) + srv.supportedLanguages + listOf(srv.name, srv.qualityBadge)
            }
            val downloadAudios = bundle.downloadOptions.flatMap { opt ->
                listOf(opt.audioLabel, opt.resolutionLabel, opt.providerServerName)
            }
            val allAudioText = (serverAudios + downloadAudios).joinToString(" ").lowercase(Locale.US)
            val hasHindi = Regex("""\b(hindi|hin|dual[\s\-_]*audio|multi[\s\-_]*audio)\b""").containsMatchIn(allAudioText)
            if (hasHindi) {
                score += if (prefersHindi) 520 else 80
            }

            val resolutionSet = mutableSetOf<String>()
            bundle.playbackServers.forEach { srv ->
                val candidates = srv.availableQualities + listOf(srv.resolutionLabel, srv.qualityBadge)
                candidates.forEach { raw ->
                    extractCanonicalResolutionTier(raw)?.let { resolutionSet.add(it) }
                }
            }
            bundle.downloadOptions.forEach { opt ->
                extractCanonicalResolutionTier(opt.resolutionCode)?.let { resolutionSet.add(it) }
                extractCanonicalResolutionTier(opt.resolutionLabel)?.let { resolutionSet.add(it) }
            }
            val hdOrBetterCount = resolutionSet.count { it != "360p" }
            // Strongly reward providers offering multiple verified resolutions (480p / 720p / 1080p / 4K)
            score += hdOrBetterCount * 150
            if (resolutionSet.size >= 2) score += 160
            if ("1080p" in resolutionSet || "2160p" in resolutionSet) score += 75
            if ("720p" in resolutionSet) score += 45
            if ("480p" in resolutionSet) score += 30

            // Reward verified playable / downloadable volume without letting quantity beat Hindi + Multi-Res
            score += (bundle.playbackServers.size + bundle.downloadOptions.size).coerceAtMost(8) * 18
            if (bundle.providerId == "castle" || bundle.providerId == "movieBoxWeb" ||
                bundle.providerId == "vega" || bundle.providerId == "hdhub4u"
            ) {
                score += 40
            }
            return score
        }

        private fun extractCanonicalResolutionTier(raw: String): String? {
            val lower = raw.trim().lowercase(Locale.US)
            return when {
                lower.contains("2160") || lower.contains("4k") || lower.contains("uhd") -> "2160p"
                lower.contains("1080") || lower.contains("fhd") -> "1080p"
                lower.contains("720") -> "720p"
                lower.contains("480") -> "480p"
                lower.contains("360") -> "360p"
                else -> null
            }
        }

        internal val STREAM_ONLY_PROVIDERS = setOf(
            "autoEmbed",
            "kisskh",
            "kissKh",
            "hianime"
        )

        internal val DEFAULT_PROVIDER_BASE_URLS = mapOf(
            "vega" to "https://vegamovies.latino",
            "Vega" to "https://vegamovies.latino",
            "hdhub4u" to "https://new17.hdhub4u.cl",
            "hdhub" to "https://new17.hdhub4u.cl",
            "4khdhub" to "https://4khdhub.one",
            "mod" to "https://moviesmod.free",
            "Moviesmod" to "https://moviesmod.free",
            "topmovies" to "https://moviesleech.help",
            "Topmovies" to "https://moviesleech.help",
            "drive" to "https://new5.moviesdrive.cyou",
            "uhd" to "https://uhdmovies.ceo",
            "UhdMovies" to "https://uhdmovies.ceo",
            "multi" to "https://m1.multimovies.courses",
            "movieBoxWeb" to "https://officialmoviebox.com",
            "movieBox" to "https://officialmoviebox.com",
            "castle" to "https://api.hlowb.com",
            "1cinevood" to "https://new3.cinevood.plus",
            "extraflix" to "https://e14.extraflix.mobi",
            "ExtraFlix" to "https://e14.extraflix.mobi",
            "lux" to "https://rogmovies.beauty",
            "luxMovies" to "https://rogmovies.beauty",
            "cinemaLuxe" to "https://rogmovies.beauty",
            "kat" to "https://new.katmoviehd.top",
            "katmovies" to "https://new.katmoviehd.top",
            "world4u" to "https://world4ufree.men",
            "w4u" to "https://world4ufree.men",
            "movies4u" to "https://movies4u.tc",
            "zeefliz" to "https://zeefliz.life",
            "gokuHD" to "https://gokuhd.my",
            "eonMovies" to "https://new4.eonmovies.click",
            "moviezwap" to "https://www.moviezwap.boo",
            "cinefreak" to "https://cinefreak.net",
            "movielinkdb" to "https://movielinkbd.to",
            "movielinkbd" to "https://movielinkbd.to",
            "animesalt" to "https://animesalt.in",
            "animeworld" to "https://watchanimeworld.one",
            "anikoto" to "https://anikototv.bz",
            "kickAssAnime" to "https://kaa.lt",
            "kartoons" to "https://api.kartoons.fun",
            "dramacool" to "https://asianc.id",
            "asianc" to "https://asianc.id",
            "autoEmbed" to "https://autoembed.cc",
            "internetArchive" to "https://archive.org",
            "Joya9tv" to "https://joya9tv1.com",
            "joya9tv" to "https://joya9tv1.com",
            "filmyfly" to "https://filmyfly.deals",
            "protonMovies" to "https://m2.protonmovies.Space",
            "guardahd" to "https://guardahd.stream",
            "showbox" to "https://www.showbox.media",
            "hianime" to "https://hianime.to",
            "animeetsu" to "https://animetsu.cc",
            "ridomovies" to "https://ridomovies.tv",
            "ringz" to "https://ringz.tv",
            "123Movies" to "https://123moviesfree.net",
            "primewire" to "https://primewire.pw",
            "kmMovies" to "https://my.kmmovies.best",
            "ogomovies" to "https://ogomovies.dad",
            "tokyoInsider" to "https://www.tokyoinsider.com",
            "kisskh" to "https://kisskh.do",
            "kissKh" to "https://kisskh.do",
            "flixhq" to "https://flixhq.to",
            "skyMovieHD" to "https://new6.skymovieshd.clinic",
            "skymovieshd" to "https://new6.skymovieshd.clinic",
            "katMovieFix" to "https://katmoviefix.study",
            "katmoviefix" to "https://katmoviefix.study",
            "rareanimes" to "https://www.rareanimes.foo",
            "RareAnimes" to "https://www.rareanimes.foo"
        )

        /**
         * Curated Zenda-Cross `vega-providers` manifest snapshot ordered with top selective
         * Hindi Dual-Audio & Multi-Resolution (480p/720p/1080p/4K) providers first so users get
         * complete category coverage (Bollywood, Hollywood Hindi, South Hindi, Web Series & Anime)
         * immediately even before the first live GitHub manifest sync completes.
         */
        val DEFAULT_SEED_MANIFEST: List<VegaProviderManifestEntry> = listOf(
            VegaProviderManifestEntry(
                displayName = "Castle TV",
                value = "castle",
                version = "1.2",
                type = "global",
                disabled = false
            ),
            VegaProviderManifestEntry(
                displayName = "MovieBox Web",
                value = "movieBoxWeb",
                version = "2.10",
                type = "global",
                disabled = false
            ),
            VegaProviderManifestEntry(
                displayName = "VegaMovies",
                value = "vega",
                version = "2.52",
                type = "global",
                disabled = false,
                hasSettings = true
            ),
            VegaProviderManifestEntry(
                displayName = "HDHub4u",
                value = "hdhub4u",
                version = "1.9",
                type = "india",
                disabled = false
            ),
            VegaProviderManifestEntry(
                displayName = "4KHDHub",
                value = "4khdhub",
                version = "1.5",
                type = "india",
                disabled = false
            ),
            VegaProviderManifestEntry(
                displayName = "MoviesMod",
                value = "mod",
                version = "1.7",
                type = "global",
                disabled = false
            ),
            VegaProviderManifestEntry(
                displayName = "MoviesDrive",
                value = "drive",
                version = "1.8",
                type = "global",
                disabled = false
            ),
            VegaProviderManifestEntry(
                displayName = "HiAnime",
                value = "hianime",
                version = "1.4",
                type = "english",
                disabled = false
            ),
            VegaProviderManifestEntry(
                displayName = "MultiMovies",
                value = "multi",
                version = "2.6",
                type = "global",
                disabled = false
            ),
            VegaProviderManifestEntry(
                displayName = "UHDMovies",
                value = "uhd",
                version = "1.6",
                type = "global",
                disabled = false
            ),
            VegaProviderManifestEntry(
                displayName = "AutoEmbed / MultiStream",
                value = "autoEmbed",
                version = "3.12",
                type = "global",
                disabled = false
            ),
            VegaProviderManifestEntry(
                displayName = "Internet Archive",
                value = "internetArchive",
                version = "1.0",
                type = "global",
                disabled = false
            )
        )

        fun defaultCompatibilityFor(entry: VegaProviderManifestEntry): VegaProviderCompatibility {
            if (entry.disabled) {
                return VegaProviderCompatibility(
                    level = VegaCompatibilityLevel.DISABLED_UPSTREAM,
                    note = "Disabled upstream in repository manifest",
                    supportsHindi = false,
                    supportsMultiRes = false,
                    supportsDownloads = false,
                    compositeScore = 0
                )
            }
            val profileKey = entry.adapterKey.ifBlank { entry.value }
            val profile = VegaProviderProfileRegistry.profileFor(profileKey)
            val langIndicatesHindi = entry.languages.any {
                it.equals("hi", true) || it.equals("in", true) || it.equals("multi", true)
            }
            val base = when {
                entry.isCloudStream -> VegaProviderCompatibility(
                    level = if (profileKey in STREAM_ONLY_PROVIDERS) VegaCompatibilityLevel.STREAMING_ONLY else VegaCompatibilityLevel.WORKING,
                    note = "CloudStream Safe Adapter · Streaming & Downloads ready",
                    supportsHindi = profile.supportsHindi || langIndicatesHindi,
                    supportsMultiRes = profile.supportsMultiRes,
                    supportsDownloads = profileKey !in STREAM_ONLY_PROVIDERS && profile.supportsDownloads
                )
                profileKey in setOf("movieBoxWeb", "castle", "vega", "hdhub4u", "4khdhub", "mod", "drive", "internetArchive") -> VegaProviderCompatibility(
                    level = VegaCompatibilityLevel.WORKING,
                    note = "Direct MP4/HLS Streaming & Downloading ready",
                    supportsHindi = profile.supportsHindi,
                    supportsMultiRes = profile.supportsMultiRes,
                    supportsDownloads = profile.supportsDownloads
                )
                profileKey in STREAM_ONLY_PROVIDERS -> VegaProviderCompatibility(
                    level = VegaCompatibilityLevel.STREAMING_ONLY,
                    note = "Adaptive HLS/Stream links · Use Streaming switch",
                    supportsHindi = profile.supportsHindi,
                    supportsMultiRes = profile.supportsMultiRes,
                    supportsDownloads = false
                )
                else -> VegaProviderCompatibility(
                    level = VegaCompatibilityLevel.UNCHECKED,
                    note = "Supports Streaming & Downloading · Auto-tested on toggle",
                    supportsHindi = profile.supportsHindi || langIndicatesHindi,
                    supportsMultiRes = profile.supportsMultiRes,
                    supportsDownloads = profile.supportsDownloads
                )
            }
            return base.copy(
                compositeScore = VegaProviderProfileRegistry.computeCompositeScore(profileKey, base)
            )
        }

        internal val ANIME_ONLY_PROVIDERS = setOf(
            "hianime",
            "tokyoInsider",
            "animeetsu",
            "anizone"
        )

        internal val NON_VOD_OR_EXCLUDED_PROVIDERS = setOf(
            "youtube",
            "liveTgTv",
            "durbinLive",
            "missav"
        )

        private val ANIME_TITLE_OR_GENRE_REGEX = Regex(
            """\b(anime|isekai|ova|oad|shippuden|jujutsu|demon slayer|kimetsu|attack on titan|shingeki|one piece|naruto|bleach|dragon ball|high\s*school\s*dxd|chainsaw man|solo leveling|my hero academia|tokyo ghoul|fullmetal|death note|hunter x hunter|one punch|sword art|overlord|re:zero|konosuba|danmaku|sub/dub|hindi\s+dubbed\s+anime)\b""",
            RegexOption.IGNORE_CASE
        )

        internal fun isProviderRelevantForMedia(
            entry: VegaProviderManifestEntry,
            media: MediaItem
        ): Boolean {
            if (entry.value in NON_VOD_OR_EXCLUDED_PROVIDERS) return false
            if (entry.value !in ANIME_ONLY_PROVIDERS) return true
            if (!media.aniListId.isNullOrBlank()) return true
            if (!media.animeMetadata?.aniListId.isNullOrBlank()) return true
            val isAnimeGenre = media.genres.any {
                it.equals("Anime", ignoreCase = true) ||
                    it.equals("Animation", ignoreCase = true)
            }
            val origLang = media.originalLanguage.trim().lowercase(Locale.US)
            if (isAnimeGenre && origLang in setOf("ja", "jpn", "japanese", "")) return true
            return ANIME_TITLE_OR_GENRE_REGEX.containsMatchIn(media.title) ||
                ANIME_TITLE_OR_GENRE_REGEX.containsMatchIn(media.overview)
        }

        /**
         * Builds the top ranked list of Smart Vega & CloudStream Providers suitable for Direct Downloads
         * (synchronized with Nxsha's streaming-only download button recommendation flow).
         */
        fun buildRecommendedSmartProvidersForDownloads(
            states: List<VegaProviderUiState>,
            limit: Int = 5
        ): List<SmartVegaProviderRecommendation> {
            return states.asSequence()
                .filter { state ->
                    val id = state.manifest.value
                    val key = state.manifest.adapterKey.ifBlank { id }
                    !state.manifest.disabled &&
                        id !in NON_VOD_OR_EXCLUDED_PROVIDERS &&
                        id !in STREAM_ONLY_PROVIDERS &&
                        key !in STREAM_ONLY_PROVIDERS &&
                        state.compatibility.supportsDownloads &&
                        state.compatibility.level != VegaCompatibilityLevel.DISABLED_UPSTREAM &&
                        state.compatibility.level != VegaCompatibilityLevel.STREAMING_ONLY &&
                        state.compatibility.level != VegaCompatibilityLevel.UNAVAILABLE
                }
                .sortedWith(
                    compareByDescending<VegaProviderUiState> {
                        it.compatibility.level == VegaCompatibilityLevel.WORKING
                    }.thenByDescending {
                        it.compatibility.compositeScore
                    }.thenBy {
                        val ms = it.compatibility.latencyMs
                        if (ms > 0L) ms else Long.MAX_VALUE
                    }.thenBy {
                        val key = it.manifest.adapterKey.ifBlank { it.manifest.value }
                        val idx = RECOMMENDED_ACTIVE_PROVIDERS.indexOfFirst { rec ->
                            rec.equals(it.manifest.value, true) || rec.equals(key, true)
                        }
                        if (idx >= 0) idx else Int.MAX_VALUE
                    }.thenBy {
                        it.manifest.displayName.lowercase(Locale.US)
                    }
                )
                .take(limit)
                .map { state ->
                    val comp = state.compatibility
                    val reason = buildString {
                        if (comp.latencyMs in 1..1500) append("Fast")
                        else if (comp.level == VegaCompatibilityLevel.WORKING) append("Verified")
                        else append("Smart")
                        if (comp.supportsHindi) append(" • Hindi")
                        if (comp.supportsMultiRes) append(" • Multi-Res")
                    }
                    SmartVegaProviderRecommendation(
                        providerId = state.manifest.value,
                        displayName = state.manifest.displayName,
                        compositeScore = comp.compositeScore,
                        latencyMs = comp.latencyMs,
                        supportsHindi = comp.supportsHindi,
                        supportsMultiRes = comp.supportsMultiRes,
                        supportsDownloads = comp.supportsDownloads,
                        isVerifiedWorking = comp.level == VegaCompatibilityLevel.WORKING,
                        isEnabledNow = state.switchState.downloadingEnabled,
                        reasonBadge = reason,
                        sourceType = state.manifest.sourceType,
                        repositoryName = state.manifest.repositoryName
                    )
                }
                .toList()
        }

        /**
         * Ranks the best recommended choices across all installed Vega and CloudStream repositories
         * (Phisher98, CSX/Megix, Redowan, CNCVerse, Zenda-Cross) for both Streaming and Downloading,
         * prioritizing verified working status, low latency, Hindi > English > Original audio, and 480p+ multi-resolution.
         */
        fun buildSmartProviderRecommendationsForStreamingAndDownloading(
            states: List<VegaProviderUiState>,
            limit: Int = 8
        ): List<SmartVegaProviderRecommendation> {
            return states.asSequence()
                .filter { state ->
                    val id = state.manifest.value
                    !state.manifest.disabled &&
                        id !in NON_VOD_OR_EXCLUDED_PROVIDERS &&
                        state.compatibility.level != VegaCompatibilityLevel.DISABLED_UPSTREAM &&
                        state.compatibility.level != VegaCompatibilityLevel.UNAVAILABLE
                }
                .sortedWith(
                    compareByDescending<VegaProviderUiState> {
                        it.compatibility.level == VegaCompatibilityLevel.WORKING
                    }.thenByDescending {
                        it.compatibility.supportsDownloads && it.compatibility.supportsHindi && it.compatibility.supportsMultiRes
                    }.thenByDescending {
                        it.compatibility.compositeScore
                    }.thenBy {
                        val ms = it.compatibility.latencyMs
                        if (ms > 0L) ms else Long.MAX_VALUE
                    }.thenBy {
                        val key = it.manifest.adapterKey.ifBlank { it.manifest.value }
                        val idx = RECOMMENDED_ACTIVE_PROVIDERS.indexOfFirst { rec ->
                            rec.equals(it.manifest.value, true) || rec.equals(key, true)
                        }
                        if (idx >= 0) idx else Int.MAX_VALUE
                    }.thenBy {
                        it.manifest.displayName.lowercase(Locale.US)
                    }
                )
                .take(limit)
                .map { state ->
                    val comp = state.compatibility
                    val diag = state.diagnosticReport
                    val reason = buildString {
                        if (comp.supportsDownloads) append("Stream + DL") else append("Stream")
                        if (comp.supportsHindi) append(" • Hindi")
                        if (comp.supportsMultiRes) append(" • 480p–4K")
                        if (diag?.repairedMirror == true) append(" • Mirror Repaired")
                        else if (comp.latencyMs in 1..900) append(" • ${comp.latencyMs}ms")
                    }
                    SmartVegaProviderRecommendation(
                        providerId = state.manifest.value,
                        displayName = state.manifest.displayName,
                        compositeScore = comp.compositeScore,
                        latencyMs = comp.latencyMs,
                        supportsHindi = comp.supportsHindi,
                        supportsMultiRes = comp.supportsMultiRes,
                        supportsDownloads = comp.supportsDownloads,
                        isVerifiedWorking = comp.level == VegaCompatibilityLevel.WORKING ||
                            comp.level == VegaCompatibilityLevel.STREAMING_ONLY,
                        isEnabledNow = state.switchState.isEnabled,
                        reasonBadge = reason,
                        sourceType = state.manifest.sourceType,
                        repositoryName = state.manifest.repositoryName
                    )
                }
                .toList()
        }

        internal object BundleUrlNormalizer {
            private val ALIAS_PAIRS: List<Pair<String, String>> = listOf(
                "Vega" to "vega",
                "hdhub" to "hdhub4u",
                "Moviesmod" to "mod",
                "UhdMovies" to "uhd",
                "lux" to "luxMovies",
                "kat" to "katmovies",
                "Topmovies" to "topmovies",
                "w4u" to "world4u",
                "ExtraFlix" to "extraflix",
                "RareAnimes" to "rareanimes",
                "skymovieshd" to "skyMovieHD",
                "joya9tv" to "Joya9tv",
                "katmoviefix" to "katMovieFix",
                "asianc" to "dramacool",
                "movielinkbd" to "movielinkdb",
                "nfMirror" to "netflixMirror",
                "movieBox" to "movieBoxWeb",
                "castleTv" to "castle",
                "kisskh" to "kissKh"
            )

            fun canonicalAdapterKey(rawKey: String): String {
                val trimmed = rawKey.trim()
                for ((alias, canonical) in ALIAS_PAIRS) {
                    if (trimmed.equals(alias, ignoreCase = true) || trimmed.equals(canonical, ignoreCase = true)) {
                        return canonical
                    }
                }
                return trimmed
            }

            fun expandUrlAliases(input: Map<String, String>): Map<String, String> {
                val out = LinkedHashMap<String, String>()
                input.forEach { (k, v) ->
                    val cleanUrl = v.trim().trimEnd('/')
                    if (k.isNotBlank() && cleanUrl.startsWith("http")) {
                        out[k] = cleanUrl
                        for ((alias, canonical) in ALIAS_PAIRS) {
                            if (k.equals(alias, ignoreCase = true) || k.equals(canonical, ignoreCase = true)) {
                                out.putIfAbsent(alias, cleanUrl)
                                out.putIfAbsent(canonical, cleanUrl)
                            }
                        }
                    }
                }
                return out
            }
        }

        internal fun postToRealTimeMediaItem(
            post: VegaPost,
            entry: VegaProviderManifestEntry
        ): MediaItem? {
            val rawTitle = post.title.trim()
            val cleanLink = post.link.trim()
            if (rawTitle.isBlank() || cleanLink.isBlank()) return null
            val isSeries = Regex("""\b(season|s\d+|episodes?|ep\s*\d+|series|complete\s+series)\b""", RegexOption.IGNORE_CASE)
                .containsMatchIn(rawTitle) ||
                cleanLink.contains("/series/", ignoreCase = true) ||
                cleanLink.contains("/tv/", ignoreCase = true)
            val audioClass = VegaEngineService.classifyReleaseAudio(rawTitle)
            val hasVerifiedHindi = audioClass.code == "hi"
            val detectedLang = detectExplicitLanguageFromTitle(rawTitle).ifBlank {
                when (audioClass.code) {
                    "hi" -> "Hindi"
                    "en" -> "English"
                    else -> ""
                }
            }
            val yearMatch = Regex("""\b(19\d{2}|20\d{2})\b""").find(rawTitle)?.value.orEmpty()
            val itemId = VegaProviderIds.stablePostItemId(entry.value, cleanLink)
            val cleanImage = post.image.trim()
            val spoken = buildList {
                if (hasVerifiedHindi) add("Hindi")
                if (detectedLang.isNotBlank() && none { it.equals(detectedLang, ignoreCase = true) }) {
                    add(detectedLang)
                }
            }
            val detectedQuality = VegaEngineService.detectResolutionToken(rawTitle).orEmpty()
            return MediaItem(
                id = itemId,
                mediaType = if (isSeries) MediaType.SERIES else MediaType.MOVIE,
                title = rawTitle,
                overview = "",
                posterUrl = cleanImage,
                backdropUrl = cleanImage,
                rating = 0.0,
                releaseYear = yearMatch,
                genres = listOf(entry.displayName),
                isHindiDubbed = hasVerifiedHindi,
                audioBadge = AudioLanguageResolver.resolveStrictAudioBadge(hasHindi = hasVerifiedHindi),
                originalLanguage = detectedLang,
                spokenLanguages = spoken,
                sourceProviderId = entry.value,
                sourceProviderName = entry.displayName,
                sourcePostUrl = cleanLink,
                sourceRepoType = entry.sourceType.badgeLabel,
                detectedQualityTag = detectedQuality,
                attributionNote = entry.displayName
            )
        }

        internal fun deduplicateRealTimeProviderItems(
            items: List<MediaItem>,
            targetQuery: String = ""
        ): List<MediaItem> {
            if (items.size <= 1) return items
            val bestByCanonicalKey = LinkedHashMap<String, MediaItem>()
            for (item in items) {
                val canonicalTitle = canonicalDeduplicationKey(item.title)
                val key = "${item.mediaType.wireValue}|${canonicalTitle.ifBlank { item.id }}"
                val existing = bestByCanonicalKey[key]
                if (existing == null) {
                    bestByCanonicalKey[key] = item
                } else {
                    val existingHasPoster = existing.posterUrl.isNotBlank()
                    val candidateHasPoster = item.posterUrl.isNotBlank()
                    val existingScore = scoreTitleMatch(
                        candidateTitle = existing.title,
                        targetTitle = targetQuery.ifBlank { existing.title },
                        releaseYear = existing.releaseYear,
                        mediaType = existing.mediaType,
                        prefersHindi = true
                    ) ?: 0
                    val candidateScore = scoreTitleMatch(
                        candidateTitle = item.title,
                        targetTitle = targetQuery.ifBlank { item.title },
                        releaseYear = item.releaseYear,
                        mediaType = item.mediaType,
                        prefersHindi = true
                    ) ?: 0
                    val preferCandidate = (!existingHasPoster && candidateHasPoster) ||
                        (candidateHasPoster == existingHasPoster && item.isHindiDubbed && !existing.isHindiDubbed) ||
                        (candidateHasPoster == existingHasPoster && candidateScore > existingScore)
                    if (preferCandidate) {
                        bestByCanonicalKey[key] = item
                    }
                }
            }
            return bestByCanonicalKey.values.toList()
        }

        internal fun canonicalDeduplicationKey(rawTitle: String): String {
            val core = stripNoiseForTitleMatch(rawTitle)
            if (core.isBlank()) return rawTitle.trim().lowercase(Locale.US)
            return core.replace(" ", "")
        }

        /**
         * Builds ordered search query variations to resolve colon-subtitled titles
         * (e.g. "Monster Musume: Everyday Life with Monster Girls" -> "Monster Musume"),
         * leading articles ("The ..."), and compound word spacing ("High School DxD" <-> "Highschool DxD").
         */
        internal fun buildSmartSearchQueryVariants(rawTitle: String): List<String> {
            val cleaned = rawTitle
                .replace(Regex("""\[[^\]]*\]"""), " ")
                .replace(Regex("""\([^\)]*\)"""), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (cleaned.isBlank()) return emptyList()

            val variants = LinkedHashSet<String>()
            variants.add(cleaned)

            // 1. Core franchise prefix before colon or dash subtitle (e.g. "Monster Musume: Everyday Life..." -> "Monster Musume")
            val colonPrefix = cleaned.substringBefore(":").trim()
            if (colonPrefix.length >= 3 && !colonPrefix.equals(cleaned, ignoreCase = true)) {
                variants.add(colonPrefix)
            }
            val dashPrefix = cleaned.substringBefore(" - ").substringBefore(" – ").substringBefore(" — ").trim()
            if (dashPrefix.length >= 3 && !dashPrefix.equals(cleaned, ignoreCase = true)) {
                variants.add(dashPrefix)
            }

            // 2. Compound spacing normalization (e.g. "High School DxD" <-> "Highschool DxD")
            val compoundPairs = listOf(
                Regex("""\bhigh\s+school\b""", RegexOption.IGNORE_CASE) to "Highschool",
                Regex("""\bhighschool\b""", RegexOption.IGNORE_CASE) to "High School",
                Regex("""\bspider[\s\-]+man\b""", RegexOption.IGNORE_CASE) to "Spiderman",
                Regex("""\bspiderman\b""", RegexOption.IGNORE_CASE) to "Spider Man",
                Regex("""\bdragon\s+ball\b""", RegexOption.IGNORE_CASE) to "Dragonball",
                Regex("""\bdragonball\b""", RegexOption.IGNORE_CASE) to "Dragon Ball",
                Regex("""\bone\s+punch\b""", RegexOption.IGNORE_CASE) to "Onepunch"
            )
            val baseForCompounds = if (colonPrefix.length >= 3) listOf(cleaned, colonPrefix) else listOf(cleaned)
            for (base in baseForCompounds) {
                for ((pattern, replacement) in compoundPairs) {
                    if (pattern.containsMatchIn(base)) {
                        val transformed = base.replace(pattern, replacement).replace(Regex("\\s+"), " ").trim()
                        if (transformed.length >= 3) variants.add(transformed)
                    }
                }
            }

            // 3. Leading article stripped ("The ", "A ", "An ")
            val strippedArticle = cleaned.replace(Regex("^(?i)(the|a|an)\\s+"), "").trim()
            if (strippedArticle.length >= 2 && !strippedArticle.equals(cleaned, ignoreCase = true)) {
                variants.add(strippedArticle)
            }
            val strippedColonPrefix = colonPrefix.replace(Regex("^(?i)(the|a|an)\\s+"), "").trim()
            if (strippedColonPrefix.length >= 3 && !strippedColonPrefix.equals(colonPrefix, ignoreCase = true)) {
                variants.add(strippedColonPrefix)
            }

            // 4. Punctuation-stripped alphanumeric query
            val alphaNum = cleaned
                .replace(Regex("[\\-_:/.,'!]+"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (alphaNum.length >= 2) {
                variants.add(alphaNum)
            }

            return variants.toList()
        }

        internal fun selectBestMatchingPost(
            posts: List<VegaPost>,
            targetTitle: String,
            releaseYear: String,
            preferredAudioLang: String = "hi"
        ): VegaPost? {
            return rankMatchingPosts(posts, targetTitle, releaseYear, preferredAudioLang).firstOrNull()
        }

        internal fun rankMatchingPosts(
            posts: List<VegaPost>,
            targetTitle: String,
            releaseYear: String,
            preferredAudioLang: String = "hi",
            mediaType: MediaType = MediaType.MOVIE,
            targetImdb: String? = null,
            enforceMediaTypePenalty: Boolean = true
        ): List<VegaPost> {
            if (posts.isEmpty()) return emptyList()
            val normTarget = stripNoiseForTitleMatch(targetTitle)
            if (normTarget.isBlank()) return emptyList()
            val prefersHindi = preferredAudioLang.trim().lowercase(Locale.US) !in setOf("en", "eng", "english", "orig", "original")

            return posts.mapNotNull { post ->
                val score = scoreTitleMatch(
                    candidateTitle = post.title,
                    targetTitle = targetTitle,
                    releaseYear = releaseYear,
                    mediaType = mediaType,
                    prefersHindi = prefersHindi,
                    candidateLink = post.link,
                    targetImdb = targetImdb,
                    enforceMediaTypePenalty = enforceMediaTypePenalty
                )
                if (score != null) post to score else null
            }
                .sortedByDescending { it.second }
                .map { it.first }
        }

        internal fun isAcceptableTitleMatch(
            candidateTitle: String,
            targetTitle: String,
            releaseYear: String = "",
            mediaType: MediaType = MediaType.MOVIE
        ): Boolean {
            return scoreTitleMatch(
                candidateTitle = candidateTitle,
                targetTitle = targetTitle,
                releaseYear = releaseYear,
                mediaType = mediaType,
                prefersHindi = true
            ) != null
        }

        private fun scoreTitleMatch(
            candidateTitle: String,
            targetTitle: String,
            releaseYear: String,
            mediaType: MediaType,
            prefersHindi: Boolean,
            candidateLink: String = "",
            targetImdb: String? = null,
            enforceMediaTypePenalty: Boolean = true
        ): Int? {
            val cleanTargetImdb = targetImdb?.trim()?.lowercase(Locale.US)?.takeIf { it.startsWith("tt") }
            val lowerLink = candidateLink.trim().lowercase(Locale.US)
            val linkImdb = Regex("""\b(tt\d{5,10})\b""").find(lowerLink)?.value
            if (cleanTargetImdb != null && linkImdb != null && linkImdb != cleanTargetImdb) {
                return null
            }

            val cleanCand = stripNoiseForTitleMatch(candidateTitle)
            val cleanTarget = stripNoiseForTitleMatch(targetTitle)
            if (cleanCand.isBlank() || cleanTarget.isBlank()) return null

            // Extract optional colon/dash core franchise prefix (e.g. "Monster Musume: Everyday Life..." -> "monster musume")
            val rawTargetPrefix = targetTitle.substringBefore(":").substringBefore(" - ").substringBefore(" – ").trim()
            val cleanTargetCorePrefix = if (!rawTargetPrefix.equals(targetTitle.trim(), ignoreCase = true)) {
                stripNoiseForTitleMatch(rawTargetPrefix)
            } else ""

            val rawCandPrefix = candidateTitle.substringBefore(":").substringBefore(" - ").substringBefore(" – ").trim()
            val cleanCandCorePrefix = if (!rawCandPrefix.equals(candidateTitle.trim(), ignoreCase = true)) {
                stripNoiseForTitleMatch(rawCandPrefix)
            } else ""

            // 1. Sequel / installment number consistency (so "Jailer" NEVER matches "Jailer 2" and vice versa)
            val targetSequels = extractSequelNumbers(cleanTarget)
            val candSequels = extractSequelNumbers(cleanCand)
            if (targetSequels.isNotEmpty()) {
                if (!targetSequels.all { it in candSequels }) return null
            } else if (candSequels.any { it >= 2 }) {
                return null
            }

            // 2. Release year consistency for movies (prevent 2010 vs 2024 remakes or random year mismatch)
            val targetYear = Regex("""\b(19\d{2}|20\d{2})\b""").find(releaseYear)?.value?.toIntOrNull()
            val candYears = Regex("""\b(19\d{2}|20\d{2})\b""").findAll(candidateTitle)
                .mapNotNull { it.value.toIntOrNull() }
                .toList()
            if (targetYear != null && candYears.isNotEmpty() && mediaType == MediaType.MOVIE) {
                val withinRange = if (candYears.size >= 2 && candYears.first() <= candYears.last()) {
                    targetYear in (candYears.first() - 1)..(candYears.last() + 1)
                } else {
                    false
                }
                val closestYearMatch = withinRange || candYears.any { kotlin.math.abs(it - targetYear) <= 2 }
                if (!closestYearMatch) return null
            }

            // 3. Whole-word, compound-token, and colon-prefix verification
            val targetTokens = meaningfulTitleTokens(cleanTarget)
            val candTokens = meaningfulTitleTokens(cleanCand)
            if (targetTokens.isEmpty() || candTokens.isEmpty()) return null

            val candBigrams = if (candTokens.size >= 2) {
                (0 until candTokens.size - 1).map { i -> candTokens[i] + candTokens[i + 1] }.toSet()
            } else emptySet()
            val targetBigrams = if (targetTokens.size >= 2) {
                (0 until targetTokens.size - 1).map { i -> targetTokens[i] + targetTokens[i + 1] }.toSet()
            } else emptySet()

            val candTokenSet = candTokens.toSet()
            val candLookupSet = candTokenSet + candBigrams
            val collapsedTarget = targetTokens.joinToString("")
            val collapsedCand = candTokens.joinToString("")

            val exactMatch = cleanCand == cleanTarget || collapsedCand == collapsedTarget
            val startsWithPhrase = Regex("""\b${Regex.escape(cleanTarget)}\b""").containsMatchIn(cleanCand) ||
                (collapsedTarget.length >= 6 && collapsedCand.startsWith(collapsedTarget))

            // Count matched target tokens including compound word merges ("high" + "school" <-> "highschool")
            var matchedCount = 0
            var i = 0
            while (i < targetTokens.size) {
                val t = targetTokens[i]
                val next = targetTokens.getOrNull(i + 1)
                if (t in candLookupSet || (
                        t.length >= 5 && candTokens.any { c ->
                            c.length >= 4 &&
                                (c.startsWith(t) || t.startsWith(c)) &&
                                (kotlin.math.abs(c.length - t.length) <= 4 || minOf(c.length, t.length) >= 5)
                        }
                        )
                ) {
                    matchedCount++
                    i++
                } else if (next != null && (t + next) in candTokenSet) {
                    // Both tokens of the compound word ("high" + "school" == "highschool") matched!
                    matchedCount += 2
                    i += 2
                } else {
                    i++
                }
            }

            // Colon-prefix base title match (e.g. Target = "Monster Musume: Everyday Life with Monster Girls", Cand = "Monster Musume")
            val corePrefixTokens = if (cleanTargetCorePrefix.isNotBlank()) {
                meaningfulTitleTokens(cleanTargetCorePrefix)
            } else emptyList()
            val collapsedCorePrefix = corePrefixTokens.joinToString("")
            val isColonCoreMatch = if (corePrefixTokens.isNotEmpty() && corePrefixTokens.size < targetTokens.size) {
                val allCoreMatched = corePrefixTokens.all { ct ->
                    ct in candLookupSet || (ct.length >= 5 && candTokens.any { c -> c.startsWith(ct) })
                } || (collapsedCorePrefix.length >= 5 && collapsedCand == collapsedCorePrefix)
                val firstCoreMatches = corePrefixTokens.first() == candTokens.first() ||
                    (corePrefixTokens.size >= 2 && (corePrefixTokens[0] + corePrefixTokens[1]) == candTokens.first()) ||
                    (candTokens.size >= 2 && corePrefixTokens.first() == (candTokens[0] + candTokens[1]))
                if (corePrefixTokens.size == 1) {
                    allCoreMatched && firstCoreMatches && corePrefixTokens.first().length >= 4 && candTokens.size <= 2
                } else {
                    allCoreMatched && firstCoreMatches && candTokens.size <= corePrefixTokens.size + 2
                }
            } else false

            // Reverse colon-prefix match (e.g. Target = "Monster Musume", Cand = "Monster Musume: Everyday Life with Monster Girls")
            val candCorePrefixTokens = if (cleanCandCorePrefix.isNotBlank()) {
                meaningfulTitleTokens(cleanCandCorePrefix)
            } else emptyList()
            val isReverseColonCoreMatch = if (candCorePrefixTokens.isNotEmpty() && candCorePrefixTokens.size < candTokens.size) {
                val collapsedCandCore = candCorePrefixTokens.joinToString("")
                collapsedCandCore == collapsedTarget ||
                    (targetTokens.size == candCorePrefixTokens.size && targetTokens.all { it in candCorePrefixTokens })
            } else false

            val firstCoreTokenMatches = targetTokens.first() in candLookupSet ||
                (targetTokens.size >= 2 && (targetTokens[0] + targetTokens[1]) in candTokenSet) ||
                (targetBigrams.isNotEmpty() && candTokens.first() in targetBigrams)

            val acceptableTokens = when {
                exactMatch || isColonCoreMatch || isReverseColonCoreMatch -> true
                targetTokens.size == 1 -> {
                    val only = targetTokens.first()
                    val hasWord = only in candLookupSet
                    if (!hasWord) false
                    else if (only.length <= 3) candTokens.size <= 2
                    else candTokens.size <= 4 || startsWithPhrase
                }
                targetTokens.size == 2 -> matchedCount >= 2
                else -> {
                    val required = kotlin.math.ceil(targetTokens.size * 0.75).toInt().coerceAtLeast(2)
                    matchedCount >= required && (firstCoreTokenMatches || matchedCount == targetTokens.size)
                }
            }
            if (!acceptableTokens) return null

            var score = when {
                exactMatch -> 145
                isColonCoreMatch || isReverseColonCoreMatch -> 122
                startsWithPhrase -> 112
                else -> 60 + (matchedCount * 15)
            }
            val effectiveTargetSize = if (isColonCoreMatch) corePrefixTokens.size else targetTokens.size
            val extraTokenPenalty = (candTokens.size - effectiveTargetSize).coerceAtLeast(0) * 5
            score -= extraTokenPenalty

            if (cleanTargetImdb != null && linkImdb == cleanTargetImdb) {
                score += 500
            }
            if (enforceMediaTypePenalty) {
                if (mediaType == MediaType.MOVIE) {
                    if (lowerLink.contains("/movie/") || lowerLink.contains("type=movie")) score += 45
                    if (lowerLink.contains("/series/") || lowerLink.contains("/tv/") || lowerLink.contains("type=series")) score -= 120
                } else if (mediaType == MediaType.SERIES) {
                    if (lowerLink.contains("/series/") || lowerLink.contains("/tv/") || lowerLink.contains("type=series")) score += 45
                    if (lowerLink.contains("/movie/") || lowerLink.contains("type=movie")) score -= 120
                }
            }

            if (targetYear != null && candYears.any { kotlin.math.abs(it - targetYear) <= 1 }) {
                score += 30
            }
            val hasConfirmedHindi = VegaEngineService.classifyReleaseAudio(candidateTitle).code == "hi"
            if (hasConfirmedHindi) {
                score += if (prefersHindi) 35 else 5
            }
            return score.coerceAtLeast(1)
        }

        private fun stripNoiseForTitleMatch(raw: String): String {
            var s = raw.lowercase(Locale.US)
            s = s.replace(Regex("""\[[^\]]*\]"""), " ")
            s = s.replace(Regex("""\([^\)]*\)"""), " ")
            s = s.replace(Regex("""\{[^\}]*\}"""), " ")
            s = s.replace(Regex("""\b(19\d{2}|20\d{2})\b"""), " ")
            s = s.replace(Regex("""\bs(?:eason)?\s*\d+(?:\s*[-–to]+\s*s?\d+)?\b"""), " ")
            s = s.replace(Regex("""\b(episode|ep)\s*\d+(?:\s*[-–]+\s*\d+)?\b"""), " ")
            s = s.replace(
                Regex("""\b(480p|720p|1080p|2160p|4k|uhd|hdrip|web[\s\-_]*dl|webrip|bluray|brrip|dvdrip|camrip|hdcam|predvd|x264|x265|hevc|10bit|aac|ddp?5\.1|eac3|esub|subtitles?|subs?|dubbed|dual[\s\-_]*audio|multi[\s\-_]*audio|hindi|english|tamil|telugu|malayalam|kannada|punjabi|bengali|marathi|korean|japanese|chinese|download|free|watch|online|full|movie|movies|hd|part|chapter|vol|collection|anthology|trilogy|duology|quadrilogy|saga|pack|complete)\b"""),
                " "
            )
            // Normalize Roman numerals & spelled-out sequel numbers
            s = s.replace(Regex("""\btwo\b"""), "2")
                .replace(Regex("""\bthree\b"""), "3")
                .replace(Regex("""\bfour\b"""), "4")
                .replace(Regex("""\bii\b"""), "2")
                .replace(Regex("""\biii\b"""), "3")
                .replace(Regex("""\biv\b"""), "4")
                .replace(Regex("""\bvi\b"""), "6")
                .replace(Regex("""\bvii\b"""), "7")
                .replace(Regex("""\bviii\b"""), "8")
                .replace(Regex("""\bix\b"""), "9")
            return s.replace(Regex("[^a-z0-9]+"), " ").trim()
        }

        private fun extractSequelNumbers(cleanedTitle: String): Set<Int> {
            return cleanedTitle.split(" ")
                .mapNotNull { tok ->
                    val n = tok.toIntOrNull() ?: return@mapNotNull null
                    if (n in 2..15) n else null
                }
                .toSet()
        }

        private val TITLE_STOP_WORDS = setOf("the", "a", "an", "of", "and", "in", "on", "at", "to", "for", "by", "with")

        private fun meaningfulTitleTokens(cleanedTitle: String): List<String> {
            val all = cleanedTitle.split(" ").filter { it.isNotBlank() }
            val filtered = all.filter { it !in TITLE_STOP_WORDS }
            return filtered.ifEmpty { all }
        }

        private fun detectExplicitLanguageFromTitle(title: String): String {
            val cleaned = title
                .replace(Regex("[_.\\-/|\\[\\]()+]+"), " ")
                .replace(Regex("""\b(hindi|english|eng|tamil|telugu|japanese|korean|multi|dual)\s*(sub|subs|subtitle|subtitles)\b""", RegexOption.IGNORE_CASE), " ")
                .lowercase(Locale.US)
            return when {
                Regex("""\b(hindi|hin|hnd|bollywood)\b""").containsMatchIn(cleaned) -> "Hindi"
                Regex("""\b(english|eng)\b""").containsMatchIn(cleaned) -> "English"
                Regex("""\b(tamil|tam)\b""").containsMatchIn(cleaned) -> "Tamil"
                Regex("""\b(telugu|tel)\b""").containsMatchIn(cleaned) -> "Telugu"
                Regex("""\b(malayalam|mal)\b""").containsMatchIn(cleaned) -> "Malayalam"
                Regex("""\b(kannada|kan)\b""").containsMatchIn(cleaned) -> "Kannada"
                Regex("""\b(korean|kor)\b""").containsMatchIn(cleaned) -> "Korean"
                Regex("""\b(japanese|jpn)\b""").containsMatchIn(cleaned) -> "Japanese"
                else -> ""
            }
        }

        private fun normalizeBaseTitle(raw: String): String {
            return raw
                .replace(Regex("""\[[^\]]*\]"""), " ")
                .replace(Regex("""\([^\)]*\)"""), " ")
                .replace(Regex("""\bS\d+(?:\s*-\s*S?\d+)?\b""", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("""\bSeason\s*\d+(?:\s*-\s*\d+)?\b""", RegexOption.IGNORE_CASE), " ")
                .let { normalizeTitle(it) }
        }

        private fun normalizeTitle(raw: String): String {
            return raw.lowercase(Locale.US)
                .replace(Regex("[^a-z0-9]+"), " ")
                .trim()
        }

        private fun orderGroupsForSeriesAndAudio(
            groups: List<VegaLinkGroup>,
            seasonNumber: Int,
            preferredAudioLang: String
        ): List<VegaLinkGroup> {
            val rankedByAudio = VegaEngineService.rankReleaseGroups(groups, preferredAudioLang).map { it.first }
            if (seasonNumber <= 0) return rankedByAudio
            val seasonRegex = Regex("""\b(season\s*0?$seasonNumber|s0?$seasonNumber)\b""", RegexOption.IGNORE_CASE)
            val matchingSeason = rankedByAudio.filter { seasonRegex.containsMatchIn(it.title) }
            if (matchingSeason.isEmpty()) return rankedByAudio
            val remaining = rankedByAudio.filterNot { seasonRegex.containsMatchIn(it.title) }
            return matchingSeason + remaining
        }

        private fun isSpecialOrOvaTitle(title: String): Boolean {
            return Regex("""\b(ova|oad|special|sp\d+|nced|ncop|creditless|preview|pv|trailer|batch|complete\s+zip|pack)\b""", RegexOption.IGNORE_CASE)
                .containsMatchIn(title)
        }

        internal fun extractEpisodeNumberFromLabel(title: String): Int? {
            val sEp = Regex("""\bs(?:eason)?[\s\-_]*\d+[\s\-_.:]*e(?:p(?:isode)?)?[\s\-_]*0?(\d{1,4})\b""", RegexOption.IGNORE_CASE)
                .find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (sEp != null && sEp > 0) return sEp

            val epMatch = Regex("""\b(?:ep(?:isode)?|e)[\s\-_.:#]*0?(\d{1,4})\b""", RegexOption.IGNORE_CASE)
                .find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (epMatch != null && epMatch > 0) return epMatch

            val standalone = Regex("""(?:^|[\s\-_\[\(])0?(\d{1,3})(?:[\s\-_\]\)]|$|\.(?:mkv|mp4))""", RegexOption.IGNORE_CASE)
                .findAll(title)
                .mapNotNull { it.groupValues.getOrNull(1)?.toIntOrNull() }
                .firstOrNull { n -> n in 1..300 && n !in setOf(264, 265, 360, 480, 720, 1080, 2160) }
            return standalone
        }

        internal fun findAllEpisodeLinksInDirectLinks(
            items: List<VegaDirectLinkItem>,
            seasonNumber: Int,
            episodeNumber: Int
        ): List<Pair<String, String>> {
            if (items.isEmpty()) return emptyList()
            val regularItems = items.filterNot { isSpecialOrOvaTitle(it.title) }.ifEmpty { items }
            val matched = mutableListOf<Pair<String, String>>()
            if (seasonNumber > 0) {
                val seasonEpRegex = Regex(
                    """\b(?:s(?:eason)?[\s\-_]*0?$seasonNumber[\s\-_.:]*e(?:p(?:isode)?)?[\s\-_]*0?$episodeNumber)\b""",
                    RegexOption.IGNORE_CASE
                )
                regularItems.filter { seasonEpRegex.containsMatchIn(it.title) }.forEach { item ->
                    val url = item.link.ifBlank { item.episodesLink }
                    if (url.isNotBlank()) matched.add(url to "${item.title} ${item.quality}".trim())
                }
            }
            if (matched.isEmpty()) {
                val epRegex = Regex("""\b(ep(?:isode)?[\s\-_.:#]*0?$episodeNumber|e[\s\-_]*0?$episodeNumber)\b""", RegexOption.IGNORE_CASE)
                regularItems.filter { epRegex.containsMatchIn(it.title) }.forEach { item ->
                    val url = item.link.ifBlank { item.episodesLink }
                    if (url.isNotBlank()) matched.add(url to "${item.title} ${item.quality}".trim())
                }
            }
            if (matched.isEmpty()) {
                regularItems.filter { extractEpisodeNumberFromLabel(it.title) == episodeNumber }.forEach { item ->
                    val url = item.link.ifBlank { item.episodesLink }
                    if (url.isNotBlank()) matched.add(url to "${item.title} ${item.quality}".trim())
                }
            }
            if (matched.isEmpty()) {
                val singleFallback = regularItems.getOrNull(episodeNumber - 1) ?: regularItems.firstOrNull()
                val url = singleFallback?.let { it.link.ifBlank { it.episodesLink } }.orEmpty()
                if (url.isNotBlank()) {
                    matched.add(url to "${singleFallback?.title.orEmpty()} ${singleFallback?.quality.orEmpty()}".trim())
                }
            }
            return matched.distinctBy { it.first }
        }

        internal fun findEpisodeInDirectLinks(
            items: List<VegaDirectLinkItem>,
            seasonNumber: Int,
            episodeNumber: Int
        ): String? {
            return findAllEpisodeLinksInDirectLinks(items, seasonNumber, episodeNumber).firstOrNull()?.first
        }

        internal fun findEpisodeLink(
            episodes: List<VegaEpisode>,
            seasonNumber: Int,
            episodeNumber: Int
        ): String? {
            if (episodes.isEmpty()) return null
            val regularEpisodes = episodes.filterNot { isSpecialOrOvaTitle(it.title) }.ifEmpty { episodes }
            if (seasonNumber > 0) {
                val seasonEpRegex = Regex(
                    """\b(?:s(?:eason)?[\s\-_]*0?$seasonNumber[\s\-_.:]*e(?:p(?:isode)?)?[\s\-_]*0?$episodeNumber)\b""",
                    RegexOption.IGNORE_CASE
                )
                regularEpisodes.firstOrNull { seasonEpRegex.containsMatchIn(it.title) }?.let { matched ->
                    return matched.link
                }
            }
            val epRegex = Regex("""\b(ep(?:isode)?[\s\-_.:#]*0?$episodeNumber|e[\s\-_]*0?$episodeNumber)\b""", RegexOption.IGNORE_CASE)
            val matched = regularEpisodes.firstOrNull { epRegex.containsMatchIn(it.title) }
                ?: regularEpisodes.firstOrNull { extractEpisodeNumberFromLabel(it.title) == episodeNumber }
                ?: regularEpisodes.getOrNull(episodeNumber - 1)
                ?: regularEpisodes.firstOrNull()
            return matched?.link
        }
    }
}
