package com.example.vega

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

private val Context.vegaPocDataStore by preferencesDataStore(name = "lumtv_vega_poc_prefs")

/**
 * Isolated per-provider Key-Value storage interface matching `providerContext.kvStore`.
 */
interface VegaKvStorage {
    suspend fun getString(providerId: String, key: String): String?
    suspend fun setString(providerId: String, key: String, value: String)
    suspend fun deleteKey(providerId: String, key: String)
}

class InMemoryVegaKvStorage : VegaKvStorage {
    private val map = ConcurrentHashMap<String, String>()

    override suspend fun getString(providerId: String, key: String): String? =
        map["${providerId}::$key"]

    override suspend fun setString(providerId: String, key: String, value: String) {
        map["${providerId}::$key"] = value
    }

    override suspend fun deleteKey(providerId: String, key: String) {
        map.remove("${providerId}::$key")
    }
}

/**
 * Isolated DataStore for Vega master switch (defaults OFF), per-provider dual switches
 * (`streamingEnabled` and `downloadingEnabled`, both defaulting OFF), cached manifest,
 * base URL overrides, compatibility statuses, and `kvStore` values.
 *
 * Completely separate from `lumtv_preferences` and Nxsha state.
 */
class VegaProviderPreferences(private val context: Context) : VegaKvStorage {

    private val masterEnabledKey = booleanPreferencesKey("vega_poc_enabled")
    private val expandEnabledKey = booleanPreferencesKey("vega_expand_search_enabled")
    private val switchesJsonKey = stringPreferencesKey("vega_provider_switches_json")
    private val kvStoreJsonKey = stringPreferencesKey("vega_provider_kv_json")
    private val manifestCacheJsonKey = stringPreferencesKey("vega_manifest_cache_json")
    private val baseUrlsJsonKey = stringPreferencesKey("vega_base_urls_json")
    private val compatibilityJsonKey = stringPreferencesKey("vega_compatibility_json")
    private val userRepositoriesJsonKey = stringPreferencesKey("vega_user_repositories_json")

    /**
     * Global Vega Master Switch. Safe default: `false` (OFF).
     */
    val vegaMasterEnabled: Flow<Boolean> = context.vegaPocDataStore.data.map { prefs ->
        prefs[masterEnabledKey] ?: false
    }

    /**
     * Vega Expand Smart Search Toggle (synchronized across Search screen and Manage Providers).
     * When ON, displays separate sections per enabled Vega provider with smart matching.
     */
    val vegaExpandEnabled: Flow<Boolean> = context.vegaPocDataStore.data.map { prefs ->
        prefs[expandEnabledKey] ?: false
    }

    /** Backwards-compatible alias used by POC verification tests. */
    val vegaPocEnabled: Flow<Boolean> get() = vegaMasterEnabled

    val providerSwitches: Flow<Map<String, VegaProviderSwitchState>> =
        context.vegaPocDataStore.data.map { prefs ->
            decodeSwitches(prefs[switchesJsonKey].orEmpty())
        }

    val cachedManifest: Flow<List<VegaProviderManifestEntry>> =
        context.vegaPocDataStore.data.map { prefs ->
            decodeManifestJson(prefs[manifestCacheJsonKey].orEmpty())
        }

    val baseUrls: Flow<Map<String, String>> =
        context.vegaPocDataStore.data.map { prefs ->
            decodeStringMap(prefs[baseUrlsJsonKey].orEmpty())
        }

    val compatibilityMap: Flow<Map<String, VegaProviderCompatibility>> =
        context.vegaPocDataStore.data.map { prefs ->
            decodeCompatibilityMap(prefs[compatibilityJsonKey].orEmpty())
        }

    val installedRepositories: Flow<List<UserRepositoryConfig>> =
        context.vegaPocDataStore.data.map { prefs ->
            decodeRepositoriesJson(prefs[userRepositoriesJsonKey].orEmpty())
        }

    suspend fun isVegaMasterEnabledOnce(): Boolean {
        val prefs = runCatching { context.vegaPocDataStore.data.first() }.getOrNull()
        return prefs?.get(masterEnabledKey) ?: false
    }

    suspend fun isVegaExpandEnabledOnce(): Boolean {
        val prefs = runCatching { context.vegaPocDataStore.data.first() }.getOrNull()
        return prefs?.get(expandEnabledKey) ?: false
    }

    suspend fun setVegaMasterEnabled(enabled: Boolean) {
        context.vegaPocDataStore.edit { it[masterEnabledKey] = enabled }
    }

    suspend fun setVegaExpandEnabled(enabled: Boolean) {
        context.vegaPocDataStore.edit { it[expandEnabledKey] = enabled }
    }

    suspend fun setVegaPocEnabled(enabled: Boolean) = setVegaMasterEnabled(enabled)

    suspend fun setProviderSwitches(
        providerId: String,
        streamingEnabled: Boolean,
        downloadingEnabled: Boolean
    ) {
        val cleanId = VegaProviderIds.extractVegaValue(providerId)
        context.vegaPocDataStore.edit { prefs ->
            val current = decodeSwitches(prefs[switchesJsonKey].orEmpty()).toMutableMap()
            current[cleanId] = VegaProviderSwitchState(
                providerId = cleanId,
                streamingEnabled = streamingEnabled,
                downloadingEnabled = downloadingEnabled
            )
            prefs[switchesJsonKey] = encodeSwitches(current)
        }
    }

    suspend fun setBatchProviderSwitches(updates: Map<String, VegaProviderSwitchState>) {
        if (updates.isEmpty()) return
        context.vegaPocDataStore.edit { prefs ->
            val current = decodeSwitches(prefs[switchesJsonKey].orEmpty()).toMutableMap()
            updates.forEach { (rawId, state) ->
                val cleanId = VegaProviderIds.extractVegaValue(rawId)
                if (cleanId.isNotBlank()) {
                    current[cleanId] = state.copy(providerId = cleanId)
                }
            }
            prefs[switchesJsonKey] = encodeSwitches(current)
        }
    }

    suspend fun setStreamingEnabled(providerId: String, enabled: Boolean) {
        val cleanId = VegaProviderIds.extractVegaValue(providerId)
        context.vegaPocDataStore.edit { prefs ->
            val current = decodeSwitches(prefs[switchesJsonKey].orEmpty()).toMutableMap()
            val prev = current[cleanId] ?: VegaProviderSwitchState(providerId = cleanId)
            current[cleanId] = prev.copy(streamingEnabled = enabled)
            prefs[switchesJsonKey] = encodeSwitches(current)
        }
    }

    suspend fun setDownloadingEnabled(providerId: String, enabled: Boolean) {
        val cleanId = VegaProviderIds.extractVegaValue(providerId)
        context.vegaPocDataStore.edit { prefs ->
            val current = decodeSwitches(prefs[switchesJsonKey].orEmpty()).toMutableMap()
            val prev = current[cleanId] ?: VegaProviderSwitchState(providerId = cleanId)
            current[cleanId] = prev.copy(downloadingEnabled = enabled)
            prefs[switchesJsonKey] = encodeSwitches(current)
        }
    }

    suspend fun getSwitchState(providerId: String): VegaProviderSwitchState {
        val cleanId = VegaProviderIds.extractVegaValue(providerId)
        val prefs = runCatching { context.vegaPocDataStore.data.first() }.getOrNull()
        val map = decodeSwitches(prefs?.get(switchesJsonKey).orEmpty())
        return map[cleanId] ?: VegaProviderSwitchState(providerId = cleanId)
    }

    suspend fun saveCachedManifest(entries: List<VegaProviderManifestEntry>) {
        context.vegaPocDataStore.edit { prefs ->
            prefs[manifestCacheJsonKey] = encodeManifestJson(entries)
        }
    }

    suspend fun getRepositoriesOnce(): List<UserRepositoryConfig> {
        val prefs = runCatching { context.vegaPocDataStore.data.first() }.getOrNull() ?: return emptyList()
        return decodeRepositoriesJson(prefs[userRepositoriesJsonKey].orEmpty())
    }

    suspend fun saveRepositories(repos: List<UserRepositoryConfig>) {
        context.vegaPocDataStore.edit { prefs ->
            prefs[userRepositoriesJsonKey] = encodeRepositoriesJson(repos)
        }
    }

    suspend fun upsertRepository(repo: UserRepositoryConfig) {
        context.vegaPocDataStore.edit { prefs ->
            val current = decodeRepositoriesJson(prefs[userRepositoriesJsonKey].orEmpty())
                .filterNot { it.id == repo.id || it.url.equals(repo.url, ignoreCase = true) }
            prefs[userRepositoriesJsonKey] = encodeRepositoriesJson(listOf(repo) + current)
        }
    }

    suspend fun removeRepository(repoId: String) {
        context.vegaPocDataStore.edit { prefs ->
            val updatedRepos = decodeRepositoriesJson(prefs[userRepositoriesJsonKey].orEmpty())
                .filterNot { it.id == repoId }
            prefs[userRepositoriesJsonKey] = encodeRepositoriesJson(updatedRepos)

            val currentManifest = decodeManifestJson(prefs[manifestCacheJsonKey].orEmpty())
            val removedProviderIds = currentManifest
                .filter { it.repositoryId == repoId }
                .map { it.value }
                .toSet()
            val remainingManifest = currentManifest.filterNot { it.repositoryId == repoId }
            prefs[manifestCacheJsonKey] = encodeManifestJson(remainingManifest)

            if (removedProviderIds.isNotEmpty()) {
                val updatedSwitches = decodeSwitches(prefs[switchesJsonKey].orEmpty())
                    .filterKeys { it !in removedProviderIds }
                prefs[switchesJsonKey] = encodeSwitches(updatedSwitches)
            }
        }
    }

    suspend fun saveBaseUrls(urls: Map<String, String>) {
        if (urls.isEmpty()) return
        context.vegaPocDataStore.edit { prefs ->
            val current = decodeStringMap(prefs[baseUrlsJsonKey].orEmpty()).toMutableMap()
            urls.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank()) current[k.trim()] = v.trim()
            }
            prefs[baseUrlsJsonKey] = encodeStringMap(current)
        }
    }

    suspend fun setCustomBaseUrl(providerId: String, baseUrl: String) {
        val cleanId = VegaProviderIds.extractVegaValue(providerId)
        context.vegaPocDataStore.edit { prefs ->
            val current = decodeStringMap(prefs[baseUrlsJsonKey].orEmpty()).toMutableMap()
            if (baseUrl.isBlank()) current.remove(cleanId) else current[cleanId] = baseUrl.trim()
            prefs[baseUrlsJsonKey] = encodeStringMap(current)
        }
    }

    suspend fun getBaseUrl(providerId: String): String {
        val cleanId = VegaProviderIds.extractVegaValue(providerId)
        val prefs = runCatching { context.vegaPocDataStore.data.first() }.getOrNull() ?: return ""
        return decodeStringMap(prefs[baseUrlsJsonKey].orEmpty())[cleanId].orEmpty()
    }

    suspend fun saveCompatibility(providerId: String, compatibility: VegaProviderCompatibility) {
        val cleanId = VegaProviderIds.extractVegaValue(providerId)
        context.vegaPocDataStore.edit { prefs ->
            val current = decodeCompatibilityMap(prefs[compatibilityJsonKey].orEmpty()).toMutableMap()
            current[cleanId] = compatibility
            prefs[compatibilityJsonKey] = encodeCompatibilityMap(current)
        }
    }

    suspend fun saveBatchCompatibility(updates: Map<String, VegaProviderCompatibility>) {
        if (updates.isEmpty()) return
        context.vegaPocDataStore.edit { prefs ->
            val current = decodeCompatibilityMap(prefs[compatibilityJsonKey].orEmpty()).toMutableMap()
            updates.forEach { (rawId, comp) ->
                val cleanId = VegaProviderIds.extractVegaValue(rawId)
                if (cleanId.isNotBlank()) {
                    current[cleanId] = comp
                }
            }
            prefs[compatibilityJsonKey] = encodeCompatibilityMap(current)
        }
    }

    suspend fun exportCloudSnapshot(): CloudVegaSettingsSnapshot {
        val prefs = runCatching { context.vegaPocDataStore.data.first() }.getOrNull()
        val switches = decodeSwitches(prefs?.get(switchesJsonKey).orEmpty())
        val baseUrlsMap = decodeStringMap(prefs?.get(baseUrlsJsonKey).orEmpty())
        val repos = decodeRepositoriesJson(prefs?.get(userRepositoriesJsonKey).orEmpty())
        return CloudVegaSettingsSnapshot(
            vegaMasterEnabled = prefs?.get(masterEnabledKey) ?: false,
            vegaExpandEnabled = prefs?.get(expandEnabledKey) ?: false,
            enabledStreamingIds = switches.values
                .filter { it.streamingEnabled }
                .map { it.providerId }
                .distinct()
                .take(100),
            enabledDownloadingIds = switches.values
                .filter { it.downloadingEnabled }
                .map { it.providerId }
                .distinct()
                .take(100),
            customBaseUrlsJson = encodeStringMap(baseUrlsMap).take(8000),
            repositoriesJson = encodeRepositoriesJson(repos).take(8000)
        )
    }

    suspend fun hasAnyConfiguredProviders(): Boolean {
        val prefs = runCatching { context.vegaPocDataStore.data.first() }.getOrNull() ?: return false
        val masterOn = prefs[masterEnabledKey] ?: false
        val switches = decodeSwitches(prefs[switchesJsonKey].orEmpty())
        val repos = decodeRepositoriesJson(prefs[userRepositoriesJsonKey].orEmpty())
        return masterOn ||
            repos.isNotEmpty() ||
            switches.values.any { it.streamingEnabled || it.downloadingEnabled }
    }

    suspend fun restoreCloudSnapshot(
        vegaMasterEnabled: Boolean,
        vegaExpandEnabled: Boolean,
        enabledStreamingIds: List<String>,
        enabledDownloadingIds: List<String>,
        customBaseUrlsJson: String,
        repositoriesJson: String = ""
    ) {
        val streamSet = enabledStreamingIds.mapNotNull { VegaProviderIds.extractVegaValue(it).takeIf(String::isNotBlank) }.toSet()
        val dlSet = enabledDownloadingIds.mapNotNull { VegaProviderIds.extractVegaValue(it).takeIf(String::isNotBlank) }.toSet()
        val allIds = (streamSet + dlSet)
        val restoredSwitches = allIds.associateWith { id ->
            VegaProviderSwitchState(
                providerId = id,
                streamingEnabled = id in streamSet,
                downloadingEnabled = id in dlSet
            )
        }
        val restoredBaseUrls = decodeStringMap(customBaseUrlsJson)
        val restoredRepos = decodeRepositoriesJson(repositoriesJson)
        context.vegaPocDataStore.edit { prefs ->
            prefs[masterEnabledKey] = vegaMasterEnabled && allIds.isNotEmpty()
            prefs[expandEnabledKey] = vegaExpandEnabled
            prefs[switchesJsonKey] = encodeSwitches(restoredSwitches)
            if (restoredBaseUrls.isNotEmpty()) {
                val mergedUrls = decodeStringMap(prefs[baseUrlsJsonKey].orEmpty()).toMutableMap()
                mergedUrls.putAll(restoredBaseUrls)
                prefs[baseUrlsJsonKey] = encodeStringMap(mergedUrls)
            }
            if (restoredRepos.isNotEmpty()) {
                prefs[userRepositoriesJsonKey] = encodeRepositoriesJson(restoredRepos)
            }
        }
    }

    override suspend fun getString(providerId: String, key: String): String? {
        val cleanId = VegaProviderIds.extractVegaValue(providerId)
        val prefs = runCatching { context.vegaPocDataStore.data.first() }.getOrNull() ?: return null
        val root = runCatching { JSONObject(prefs[kvStoreJsonKey].orEmpty().ifBlank { "{}" }) }
            .getOrNull() ?: return null
        val providerObj = root.optJSONObject(cleanId) ?: return null
        return if (providerObj.has(key) && !providerObj.isNull(key)) providerObj.optString(key) else null
    }

    override suspend fun setString(providerId: String, key: String, value: String) {
        val cleanId = VegaProviderIds.extractVegaValue(providerId)
        context.vegaPocDataStore.edit { prefs ->
            val root = runCatching { JSONObject(prefs[kvStoreJsonKey].orEmpty().ifBlank { "{}" }) }
                .getOrElse { JSONObject() }
            val providerObj = root.optJSONObject(cleanId) ?: JSONObject()
            providerObj.put(key, value)
            root.put(cleanId, providerObj)
            prefs[kvStoreJsonKey] = root.toString()
        }
    }

    override suspend fun deleteKey(providerId: String, key: String) {
        val cleanId = VegaProviderIds.extractVegaValue(providerId)
        context.vegaPocDataStore.edit { prefs ->
            val root = runCatching { JSONObject(prefs[kvStoreJsonKey].orEmpty().ifBlank { "{}" }) }
                .getOrElse { JSONObject() }
            val providerObj = root.optJSONObject(cleanId) ?: return@edit
            providerObj.remove(key)
            root.put(cleanId, providerObj)
            prefs[kvStoreJsonKey] = root.toString()
        }
    }

    companion object {
        internal fun encodeSwitches(map: Map<String, VegaProviderSwitchState>): String {
            val obj = JSONObject()
            map.values.forEach { state ->
                val item = JSONObject()
                item.put("streamingEnabled", state.streamingEnabled)
                item.put("downloadingEnabled", state.downloadingEnabled)
                obj.put(state.providerId, item)
            }
            return obj.toString()
        }

        internal fun decodeSwitches(raw: String): Map<String, VegaProviderSwitchState> {
            if (raw.isBlank()) return emptyMap()
            return runCatching {
                val obj = JSONObject(raw)
                val out = linkedMapOf<String, VegaProviderSwitchState>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val id = keys.next()
                    val item = obj.optJSONObject(id) ?: continue
                    out[id] = VegaProviderSwitchState(
                        providerId = id,
                        streamingEnabled = item.optBoolean("streamingEnabled", false),
                        downloadingEnabled = item.optBoolean("downloadingEnabled", false)
                    )
                }
                out
            }.getOrDefault(emptyMap())
        }

        private fun encodeManifestJson(entries: List<VegaProviderManifestEntry>): String {
            val arr = JSONArray()
            entries.forEach { e ->
                arr.put(
                    JSONObject()
                        .put("display_name", e.displayName)
                        .put("value", e.value)
                        .put("version", e.version)
                        .put("icon", e.icon)
                        .put("type", e.type)
                        .put("disabled", e.disabled)
                        .put("hasSettings", e.hasSettings)
                        .put("repositoryId", e.repositoryId)
                        .put("repositoryName", e.repositoryName)
                        .put("sourceType", e.sourceType.name)
                        .put("scriptBaseUrl", e.scriptBaseUrl)
                        .put("adapterKey", e.adapterKey)
                        .put("languages", JSONArray(e.languages))
                        .put("tvTypes", JSONArray(e.tvTypes))
                        .put("pluginUrl", e.pluginUrl)
                )
            }
            return arr.toString()
        }

        private fun decodeManifestJson(raw: String): List<VegaProviderManifestEntry> {
            if (raw.isBlank()) return emptyList()
            return runCatching { VegaEngineService.parseManifestJson(raw) }.getOrDefault(emptyList())
        }

        internal fun encodeRepositoriesJson(repos: List<UserRepositoryConfig>): String {
            val arr = JSONArray()
            repos.forEach { repo ->
                arr.put(
                    JSONObject()
                        .put("id", repo.id)
                        .put("name", repo.name)
                        .put("url", repo.url)
                        .put("type", repo.type.name)
                        .put("iconUrl", repo.iconUrl)
                        .put("description", repo.description)
                        .put("providerCount", repo.providerCount)
                        .put("lastSyncedAtMs", repo.lastSyncedAtMs)
                        .put("enabled", repo.enabled)
                )
            }
            return arr.toString()
        }

        internal fun decodeRepositoriesJson(raw: String): List<UserRepositoryConfig> {
            if (raw.isBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val id = obj.optString("id", "").trim()
                        val url = obj.optString("url", "").trim()
                        if (id.isBlank() || url.isBlank()) continue
                        val type = ProviderRepositoryType.entries.firstOrNull {
                            it.name.equals(obj.optString("type", ""), ignoreCase = true)
                        } ?: ProviderRepositoryType.VEGA
                        add(
                            UserRepositoryConfig(
                                id = id,
                                name = obj.optString("name", "Repository").trim(),
                                url = url,
                                type = type,
                                iconUrl = obj.optString("iconUrl", "").trim(),
                                description = obj.optString("description", "").trim(),
                                providerCount = obj.optInt("providerCount", 0),
                                lastSyncedAtMs = obj.optLong("lastSyncedAtMs", 0L),
                                enabled = obj.optBoolean("enabled", true)
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }

        private fun encodeStringMap(map: Map<String, String>): String {
            val obj = JSONObject()
            map.forEach { (k, v) -> obj.put(k, v) }
            return obj.toString()
        }

        private fun decodeStringMap(raw: String): Map<String, String> {
            if (raw.isBlank()) return emptyMap()
            return runCatching {
                val obj = JSONObject(raw)
                val out = linkedMapOf<String, String>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optString(k, "").trim()
                    if (v.isNotBlank()) out[k] = v
                }
                out
            }.getOrDefault(emptyMap())
        }

        private fun encodeCompatibilityMap(map: Map<String, VegaProviderCompatibility>): String {
            val obj = JSONObject()
            map.forEach { (id, comp) ->
                obj.put(
                    id,
                    JSONObject()
                        .put("level", comp.level.name)
                        .put("note", comp.note)
                        .put("lastCheckedAtMs", comp.lastCheckedAtMs)
                        .put("latencyMs", comp.latencyMs)
                        .put("supportsHindi", comp.supportsHindi)
                        .put("supportsMultiRes", comp.supportsMultiRes)
                        .put("supportsDownloads", comp.supportsDownloads)
                        .put("probeResultCount", comp.probeResultCount)
                        .put("compositeScore", comp.compositeScore)
                )
            }
            return obj.toString()
        }

        private fun decodeCompatibilityMap(raw: String): Map<String, VegaProviderCompatibility> {
            if (raw.isBlank()) return emptyMap()
            return runCatching {
                val obj = JSONObject(raw)
                val out = linkedMapOf<String, VegaProviderCompatibility>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val id = keys.next()
                    val item = obj.optJSONObject(id) ?: continue
                    val level = VegaCompatibilityLevel.entries.firstOrNull {
                        it.name == item.optString("level")
                    } ?: VegaCompatibilityLevel.UNCHECKED
                    val profile = VegaProviderProfileRegistry.profileFor(id)
                    val base = VegaProviderCompatibility(
                        level = level,
                        note = item.optString("note", ""),
                        lastCheckedAtMs = item.optLong("lastCheckedAtMs", 0L),
                        latencyMs = item.optLong("latencyMs", 0L),
                        supportsHindi = item.optBoolean("supportsHindi", profile.supportsHindi),
                        supportsMultiRes = item.optBoolean("supportsMultiRes", profile.supportsMultiRes),
                        supportsDownloads = item.optBoolean("supportsDownloads", profile.supportsDownloads),
                        probeResultCount = item.optInt("probeResultCount", 0),
                        compositeScore = item.optInt("compositeScore", 0)
                    )
                    out[id] = if (base.compositeScore > 0) {
                        base
                    } else {
                        base.copy(compositeScore = VegaProviderProfileRegistry.computeCompositeScore(id, base))
                    }
                }
                out
            }.getOrDefault(emptyMap())
        }
    }
}
