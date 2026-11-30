package com.example.vega

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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
 * Isolated DataStore for Vega POC master switch, per-provider dual switches
 * (`streamingEnabled` and `downloadingEnabled`), and `kvStore` values.
 * Completely separate from `lumtv_preferences` and Nxsha state.
 */
class VegaProviderPreferences(private val context: Context) : VegaKvStorage {

    private val masterEnabledKey = booleanPreferencesKey("vega_poc_enabled")
    private val switchesJsonKey = stringPreferencesKey("vega_provider_switches_json")
    private val kvStoreJsonKey = stringPreferencesKey("vega_provider_kv_json")

    val vegaPocEnabled: Flow<Boolean> = context.vegaPocDataStore.data.map { prefs ->
        prefs[masterEnabledKey] ?: true
    }

    val providerSwitches: Flow<Map<String, VegaProviderSwitchState>> =
        context.vegaPocDataStore.data.map { prefs ->
            decodeSwitches(prefs[switchesJsonKey].orEmpty())
        }

    suspend fun setVegaPocEnabled(enabled: Boolean) {
        context.vegaPocDataStore.edit { it[masterEnabledKey] = enabled }
    }

    suspend fun setProviderSwitches(
        providerId: String,
        streamingEnabled: Boolean,
        downloadingEnabled: Boolean
    ) {
        context.vegaPocDataStore.edit { prefs ->
            val current = decodeSwitches(prefs[switchesJsonKey].orEmpty()).toMutableMap()
            current[providerId] = VegaProviderSwitchState(
                providerId = providerId,
                streamingEnabled = streamingEnabled,
                downloadingEnabled = downloadingEnabled
            )
            prefs[switchesJsonKey] = encodeSwitches(current)
        }
    }

    suspend fun getSwitchState(providerId: String): VegaProviderSwitchState {
        val prefs = runCatching { context.vegaPocDataStore.data.first() }.getOrNull()
        val map = decodeSwitches(prefs?.get(switchesJsonKey).orEmpty())
        return map[providerId] ?: VegaProviderSwitchState(providerId = providerId)
    }

    override suspend fun getString(providerId: String, key: String): String? {
        val prefs = runCatching { context.vegaPocDataStore.data.first() }.getOrNull() ?: return null
        val root = runCatching { JSONObject(prefs[kvStoreJsonKey].orEmpty().ifBlank { "{}" }) }
            .getOrNull() ?: return null
        val providerObj = root.optJSONObject(providerId) ?: return null
        return if (providerObj.has(key) && !providerObj.isNull(key)) providerObj.optString(key) else null
    }

    override suspend fun setString(providerId: String, key: String, value: String) {
        context.vegaPocDataStore.edit { prefs ->
            val root = runCatching { JSONObject(prefs[kvStoreJsonKey].orEmpty().ifBlank { "{}" }) }
                .getOrElse { JSONObject() }
            val providerObj = root.optJSONObject(providerId) ?: JSONObject()
            providerObj.put(key, value)
            root.put(providerId, providerObj)
            prefs[kvStoreJsonKey] = root.toString()
        }
    }

    override suspend fun deleteKey(providerId: String, key: String) {
        context.vegaPocDataStore.edit { prefs ->
            val root = runCatching { JSONObject(prefs[kvStoreJsonKey].orEmpty().ifBlank { "{}" }) }
                .getOrElse { JSONObject() }
            val providerObj = root.optJSONObject(providerId) ?: return@edit
            providerObj.remove(key)
            root.put(providerId, providerObj)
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
                        streamingEnabled = item.optBoolean("streamingEnabled", true),
                        downloadingEnabled = item.optBoolean("downloadingEnabled", true)
                    )
                }
                out
            }.getOrDefault(emptyMap())
        }
    }
}
