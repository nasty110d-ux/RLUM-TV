package com.example.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.playback.NxshaProvider
import com.example.model.AudioLanguageResolver
import com.example.model.DownloadStorageTarget
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.UserPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.dataStore by preferencesDataStore(name = "lumtv_preferences")

class UserPreferencesRepository(private val context: Context) {

    private val autoPlayNextKey = booleanPreferencesKey("auto_play_next_episode")
    private val autoAudioSelectionKey = booleanPreferencesKey("auto_audio_selection_enabled")
    private val preferredAudioKey = stringPreferencesKey("preferred_audio_language")
    private val fallbackAudioKey = stringPreferencesKey("fallback_audio_language")
    private val preferredSubtitleKey = stringPreferencesKey("preferred_subtitle_language")
    private val preferredQualityKey = stringPreferencesKey("preferred_stream_quality")
    private val dataSaverKey = booleanPreferencesKey("data_saver_enabled")
    private val preferredMaxQualityKey = stringPreferencesKey("preferred_max_quality")
    private val autoSourceSelectionKey = booleanPreferencesKey("auto_source_selection")
    private val autoProviderFallbackKey = booleanPreferencesKey("auto_provider_fallback")
    private val preferredServerPriorityKey = stringPreferencesKey("preferred_server_priority")
    private val pipEnabledKey = booleanPreferencesKey("pip_enabled_by_default")
    private val guestAvatarKey = stringPreferencesKey("guest_avatar_id")
    private val guestModeKey = booleanPreferencesKey("guest_mode_enabled")
    private val downloadStorageTargetKey = stringPreferencesKey("download_storage_target")
    private val watchmodeEnabledKey = booleanPreferencesKey("watchmode_enabled")
    private val preferredProviderKey = stringPreferencesKey("preferred_provider")
    private val preferredNxshaServerKey = stringPreferencesKey("preferred_nxsha_server")
    private val nxshaOneServerOnlyKey = booleanPreferencesKey("nxsha_one_server_only")
    private val nxshaDisableDownloadButtonKey = booleanPreferencesKey("nxsha_disable_dl_button")
    private val nxshaDisableAppAdKey = booleanPreferencesKey("nxsha_disable_app_ad")
    private val subtitlesDefaultKey = booleanPreferencesKey("subtitles_default_enabled")
    private val darkThemeModeKey = stringPreferencesKey("dark_theme_mode")
    private val preferredPlaybackSpeedKey = floatPreferencesKey("preferred_playback_speed")
    private val maxConcurrentDownloadsKey = intPreferencesKey("max_concurrent_downloads")
    private val recentSearchesKey = stringPreferencesKey("recent_searches_delimited")
    private val recentSearchedItemsJsonKey = stringPreferencesKey("recent_searched_items_json")

    val preferences: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        val rawSearches = prefs[recentSearchesKey].orEmpty()
        val searches = if (rawSearches.isBlank()) {
            emptyList()
        } else {
            rawSearches.split("||").map { it.trim() }.filter { it.isNotEmpty() }
        }
        val rawItemsJson = prefs[recentSearchedItemsJsonKey].orEmpty()
        val recentItems = decodeRecentMediaItems(rawItemsJson)

        UserPreferences(
            autoPlayNextEpisode = prefs[autoPlayNextKey] ?: true,
            autoAudioSelectionEnabled = prefs[autoAudioSelectionKey] ?: true,
            preferredAudioLanguage = prefs[preferredAudioKey] ?: "hi",
            fallbackAudioLanguage = prefs[fallbackAudioKey] ?: "en",
            preferredSubtitleLanguage = prefs[preferredSubtitleKey] ?: "en",
            preferredStreamQuality = prefs[preferredQualityKey] ?: "480p",
            dataSaverEnabled = prefs[dataSaverKey] ?: false,
            preferredMaxQuality = prefs[preferredMaxQualityKey] ?: "1080p",
            autoSourceSelection = prefs[autoSourceSelectionKey] ?: true,
            autoProviderFallback = prefs[autoProviderFallbackKey] ?: true,
            preferredServerPriority = prefs[preferredServerPriorityKey] ?: "auto_hindi_first",
            pipEnabledByDefault = prefs[pipEnabledKey] ?: true,
            guestAvatarId = prefs[guestAvatarKey] ?: "cyber_fox",
            guestModeEnabled = prefs[guestModeKey] ?: false,
            downloadStorageTarget = DownloadStorageTarget.fromWire(prefs[downloadStorageTargetKey]),
            watchmodeEnabled = prefs[watchmodeEnabledKey] ?: false,
            preferredProvider = NxshaProvider.PROVIDER_ID,
            preferredNxshaServer = prefs[preferredNxshaServerKey] ?: "",
            nxshaOneServerOnly = prefs[nxshaOneServerOnlyKey] ?: false,
            nxshaDisableDownloadButton = prefs[nxshaDisableDownloadButtonKey] ?: true,
            nxshaDisableAppAd = prefs[nxshaDisableAppAdKey] ?: true,
            subtitlesDefaultEnabled = prefs[subtitlesDefaultKey] ?: true,
            darkThemeMode = prefs[darkThemeModeKey] ?: "dark",
            preferredPlaybackSpeed = (prefs[preferredPlaybackSpeedKey] ?: 1.0f).coerceIn(0.5f, 2.0f),
            maxConcurrentDownloads = (prefs[maxConcurrentDownloadsKey] ?: 2).coerceIn(1, 3),
            recentSearches = searches,
            recentSearchedItems = recentItems
        )
    }

    suspend fun setPreferredPlaybackSpeed(speed: Float) {
        context.dataStore.edit { it[preferredPlaybackSpeedKey] = speed.coerceIn(0.5f, 2.0f) }
    }

    suspend fun setMaxConcurrentDownloads(limit: Int) {
        context.dataStore.edit { it[maxConcurrentDownloadsKey] = limit.coerceIn(1, 3) }
    }

    suspend fun setAutoPlayNextEpisode(enabled: Boolean) {
        context.dataStore.edit { it[autoPlayNextKey] = enabled }
    }

    suspend fun setAutoAudioSelectionEnabled(enabled: Boolean) {
        context.dataStore.edit { it[autoAudioSelectionKey] = enabled }
    }

    suspend fun setPreferredAudioLanguage(langCode: String) {
        context.dataStore.edit { it[preferredAudioKey] = langCode }
    }

    suspend fun setPreferredSubtitleLanguage(langCode: String) {
        context.dataStore.edit { it[preferredSubtitleKey] = langCode }
    }

    suspend fun setPreferredStreamQuality(quality: String) {
        context.dataStore.edit { it[preferredQualityKey] = quality }
    }

    suspend fun setDataSaverEnabled(enabled: Boolean) {
        context.dataStore.edit { it[dataSaverKey] = enabled }
    }

    suspend fun setPreferredMaxQuality(maxQuality: String) {
        context.dataStore.edit { it[preferredMaxQualityKey] = maxQuality }
    }

    suspend fun setAutoSourceSelection(enabled: Boolean) {
        context.dataStore.edit { it[autoSourceSelectionKey] = enabled }
    }

    suspend fun setAutoProviderFallback(enabled: Boolean) {
        context.dataStore.edit { it[autoProviderFallbackKey] = enabled }
    }

    suspend fun setPreferredServerPriority(priority: String) {
        context.dataStore.edit { it[preferredServerPriorityKey] = priority }
    }

    suspend fun setPipEnabledByDefault(enabled: Boolean) {
        context.dataStore.edit { it[pipEnabledKey] = enabled }
    }

    suspend fun setGuestAvatarId(avatarId: String) {
        context.dataStore.edit { it[guestAvatarKey] = avatarId }
    }

    suspend fun setGuestModeEnabled(enabled: Boolean) {
        context.dataStore.edit { it[guestModeKey] = enabled }
    }

    suspend fun setDownloadStorageTarget(target: DownloadStorageTarget) {
        context.dataStore.edit { it[downloadStorageTargetKey] = target.name }
    }

    suspend fun setWatchmodeEnabled(enabled: Boolean) {
        context.dataStore.edit { it[watchmodeEnabledKey] = enabled }
    }

    suspend fun setPreferredProvider(@Suppress("UNUSED_PARAMETER") providerId: String) {
        context.dataStore.edit { it[preferredProviderKey] = NxshaProvider.PROVIDER_ID }
    }

    suspend fun setPreferredNxshaServer(server: String) {
        context.dataStore.edit { it[preferredNxshaServerKey] = server.trim() }
    }

    suspend fun setNxshaOneServerOnly(enabled: Boolean) {
        context.dataStore.edit { it[nxshaOneServerOnlyKey] = enabled }
    }

    suspend fun setNxshaDisableDownloadButton(disabled: Boolean) {
        context.dataStore.edit { it[nxshaDisableDownloadButtonKey] = disabled }
    }

    suspend fun setNxshaDisableAppAd(disabled: Boolean) {
        context.dataStore.edit { it[nxshaDisableAppAdKey] = disabled }
    }

    suspend fun addRecentSearch(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = prefs[recentSearchesKey].orEmpty()
                .split("||")
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.equals(clean, ignoreCase = true) }
            val updated = (listOf(clean) + current).take(12)
            prefs[recentSearchesKey] = updated.joinToString("||")
        }
    }

    suspend fun removeRecentSearch(query: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[recentSearchesKey].orEmpty()
                .split("||")
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.equals(query.trim(), ignoreCase = true) }
            prefs[recentSearchesKey] = current.joinToString("||")
        }
    }

    suspend fun clearRecentSearches() {
        context.dataStore.edit { prefs ->
            prefs.remove(recentSearchesKey)
        }
    }

    suspend fun addRecentSearchedMedia(item: MediaItem) {
        if (item.id.isBlank() || item.title.isBlank()) return
        context.dataStore.edit { prefs ->
            val existing = decodeRecentMediaItems(prefs[recentSearchedItemsJsonKey].orEmpty())
                .filterNot { it.mediaKey == item.mediaKey }
            val updated = (listOf(item) + existing).take(16)
            prefs[recentSearchedItemsJsonKey] = encodeRecentMediaItems(updated)
        }
    }

    suspend fun removeRecentSearchedMedia(mediaKey: String) {
        context.dataStore.edit { prefs ->
            val existing = decodeRecentMediaItems(prefs[recentSearchedItemsJsonKey].orEmpty())
                .filterNot { it.mediaKey == mediaKey }
            prefs[recentSearchedItemsJsonKey] = encodeRecentMediaItems(existing)
        }
    }

    suspend fun clearRecentSearchedMedia() {
        context.dataStore.edit { prefs ->
            prefs.remove(recentSearchedItemsJsonKey)
        }
    }

    private fun encodeRecentMediaItems(items: List<MediaItem>): String {
        val arr = JSONArray()
        items.forEach { item ->
            val obj = JSONObject()
            obj.put("id", item.id)
            obj.put("imdbId", item.imdbId.orEmpty())
            obj.put("tmdbId", item.tmdbId.orEmpty())
            obj.put("mediaType", item.mediaType.wireValue)
            obj.put("title", item.title)
            obj.put("overview", item.overview)
            obj.put("posterUrl", item.posterUrl)
            obj.put("backdropUrl", item.backdropUrl)
            obj.put("rating", item.rating)
            obj.put("releaseYear", item.releaseYear)
            obj.put("isHindiDubbed", item.isHindiDubbed)
            obj.put(
                "audioBadge",
                AudioLanguageResolver.normalizeStrictAudioBadge(
                    rawBadge = item.audioBadge,
                    originalLanguage = item.originalLanguage,
                    isHindiDubbed = item.isHindiDubbed
                )
            )
            obj.put("originalLanguage", item.originalLanguage)
            obj.put("sourceProviderId", item.sourceProviderId)
            obj.put("sourceProviderName", item.sourceProviderName)
            obj.put("sourcePostUrl", item.sourcePostUrl)
            arr.put(obj)
        }
        return arr.toString()
    }

    private fun decodeRecentMediaItems(rawJson: String): List<MediaItem> {
        if (rawJson.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(rawJson)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val title = obj.optString("title").trim()
                    if (id.isBlank() || title.isBlank()) continue
                    val origLang = obj.optString("originalLanguage", "")
                    val isHindi = obj.optBoolean("isHindiDubbed", false)
                    val rawBadge = obj.optString("audioBadge", "")
                    add(
                        MediaItem(
                            id = id,
                            imdbId = obj.optString("imdbId").takeIf { it.isNotBlank() },
                            tmdbId = obj.optString("tmdbId").takeIf { it.isNotBlank() },
                            mediaType = MediaType.fromWire(obj.optString("mediaType")),
                            title = title,
                            overview = obj.optString("overview"),
                            posterUrl = obj.optString("posterUrl"),
                            backdropUrl = obj.optString("backdropUrl"),
                            rating = obj.optDouble("rating", 0.0),
                            releaseYear = obj.optString("releaseYear"),
                            isHindiDubbed = isHindi,
                            audioBadge = AudioLanguageResolver.normalizeStrictAudioBadge(
                                rawBadge = rawBadge,
                                originalLanguage = origLang,
                                isHindiDubbed = isHindi
                            ),
                            originalLanguage = origLang,
                            sourceProviderId = obj.optString("sourceProviderId", ""),
                            sourceProviderName = obj.optString("sourceProviderName", ""),
                            sourcePostUrl = obj.optString("sourcePostUrl", "")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
