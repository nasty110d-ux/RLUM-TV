package com.example.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.DownloadStorageTarget
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.UserPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.lumTvPrefsStore by preferencesDataStore(name = "lumtv_preferences")

class UserPreferencesRepository(context: Context) {

    private val appContext = context.applicationContext

    private val autoPlayKey = booleanPreferencesKey("auto_play_next_episode")
    private val preferredAudioLangKey = stringPreferencesKey("preferred_audio_language")
    private val preferredStreamQualityKey = stringPreferencesKey("preferred_stream_quality")
    private val dataSaverEnabledKey = booleanPreferencesKey("data_saver_enabled")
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
    private val subtitlesDefaultEnabledKey = booleanPreferencesKey("subtitles_default_enabled")
    private val darkThemeModeKey = stringPreferencesKey("dark_theme_mode")
    private val recentSearchesKey = stringPreferencesKey("recent_searches_json")
    private val recentSearchedItemsKey = stringPreferencesKey("recent_searched_items_json")

    val preferences: Flow<UserPreferences> = appContext.lumTvPrefsStore.data.map { prefs ->
        val searches = decodeRecentSearches(prefs[recentSearchesKey])
        val recentItems = decodeRecentItems(prefs[recentSearchedItemsKey])

        val rawPriority = prefs[preferredServerPriorityKey]
        val normalizedPriority = when {
            rawPriority.isNullOrBlank() ||
                rawPriority == "nxsha_first" ||
                rawPriority == "movix_first" -> com.example.data.playback.PlaybackProvider.PRIORITY_AUTO_HINDI_FIRST
            else -> rawPriority
        }

        UserPreferences(
            autoPlayNextEpisode = prefs[autoPlayKey] ?: true,
            preferredAudioLanguage = prefs[preferredAudioLangKey] ?: "hi",
            fallbackAudioLanguage = "en",
            preferredStreamQuality = prefs[preferredStreamQualityKey] ?: "Auto",
            dataSaverEnabled = prefs[dataSaverEnabledKey] ?: true,
            preferredMaxQuality = prefs[preferredMaxQualityKey] ?: "480p",
            autoSourceSelection = prefs[autoSourceSelectionKey] ?: true,
            autoProviderFallback = prefs[autoProviderFallbackKey] ?: true,
            preferredServerPriority = normalizedPriority,
            pipEnabledByDefault = prefs[pipEnabledKey] ?: true,
            guestAvatarId = prefs[guestAvatarKey] ?: "cyber_fox",
            guestModeEnabled = prefs[guestModeKey] ?: false,
            downloadStorageTarget = DownloadStorageTarget.fromWire(prefs[downloadStorageTargetKey]),
            watchmodeEnabled = prefs[watchmodeEnabledKey] ?: false,
            preferredProvider = "nxsha",
            subtitlesDefaultEnabled = prefs[subtitlesDefaultEnabledKey] ?: false,
            darkThemeMode = prefs[darkThemeModeKey] ?: "dark",
            recentSearches = searches,
            recentSearchedItems = recentItems
        )
    }

    suspend fun setAutoPlayNextEpisode(enabled: Boolean) {
        appContext.lumTvPrefsStore.edit { it[autoPlayKey] = enabled }
    }

    suspend fun setPreferredAudioLanguage(langCode: String) {
        appContext.lumTvPrefsStore.edit { it[preferredAudioLangKey] = langCode }
    }

    suspend fun setPreferredStreamQuality(quality: String) {
        appContext.lumTvPrefsStore.edit { it[preferredStreamQualityKey] = quality }
    }

    suspend fun setDataSaverEnabled(enabled: Boolean) {
        appContext.lumTvPrefsStore.edit { it[dataSaverEnabledKey] = enabled }
    }

    suspend fun setPreferredMaxQuality(maxQuality: String) {
        appContext.lumTvPrefsStore.edit { it[preferredMaxQualityKey] = maxQuality }
    }

    suspend fun setAutoSourceSelection(enabled: Boolean) {
        appContext.lumTvPrefsStore.edit { it[autoSourceSelectionKey] = enabled }
    }

    suspend fun setAutoProviderFallback(enabled: Boolean) {
        appContext.lumTvPrefsStore.edit { it[autoProviderFallbackKey] = enabled }
    }

    suspend fun setPreferredServerPriority(priority: String) {
        appContext.lumTvPrefsStore.edit { it[preferredServerPriorityKey] = priority }
    }

    suspend fun setPipEnabledByDefault(enabled: Boolean) {
        appContext.lumTvPrefsStore.edit { it[pipEnabledKey] = enabled }
    }

    suspend fun setGuestAvatarId(avatarId: String) {
        appContext.lumTvPrefsStore.edit { it[guestAvatarKey] = avatarId }
    }

    suspend fun setGuestModeEnabled(enabled: Boolean) {
        appContext.lumTvPrefsStore.edit { it[guestModeKey] = enabled }
    }

    suspend fun setDownloadStorageTarget(target: DownloadStorageTarget) {
        appContext.lumTvPrefsStore.edit { it[downloadStorageTargetKey] = target.name }
    }

    suspend fun setWatchmodeEnabled(enabled: Boolean) {
        appContext.lumTvPrefsStore.edit { it[watchmodeEnabledKey] = enabled }
    }

    suspend fun setPreferredProvider(provider: String) {
        appContext.lumTvPrefsStore.edit { it[preferredProviderKey] = provider.lowercase() }
    }

    suspend fun setSubtitlesDefaultEnabled(enabled: Boolean) {
        appContext.lumTvPrefsStore.edit { it[subtitlesDefaultEnabledKey] = enabled }
    }

    suspend fun setDarkThemeMode(mode: String) {
        appContext.lumTvPrefsStore.edit { it[darkThemeModeKey] = mode.lowercase() }
    }

    suspend fun addRecentSearch(query: String) {
        val clean = query.trim()
        if (clean.length < 2) return
        appContext.lumTvPrefsStore.edit { prefs ->
            val current = decodeRecentSearches(prefs[recentSearchesKey])
            val updated = (listOf(clean) + current.filterNot { it.equals(clean, true) }).take(8)
            prefs[recentSearchesKey] = JSONArray(updated).toString()
        }
    }

    suspend fun removeRecentSearch(query: String) {
        appContext.lumTvPrefsStore.edit { prefs ->
            val current = decodeRecentSearches(prefs[recentSearchesKey])
            val updated = current.filterNot { it.equals(query, ignoreCase = true) }
            prefs[recentSearchesKey] = JSONArray(updated).toString()
        }
    }

    suspend fun clearRecentSearches() {
        appContext.lumTvPrefsStore.edit { it[recentSearchesKey] = "[]" }
    }

    suspend fun addRecentSearchedMedia(item: MediaItem) {
        if (item.id.isBlank() || item.title.isBlank()) return
        appContext.lumTvPrefsStore.edit { prefs ->
            val current = decodeRecentItems(prefs[recentSearchedItemsKey])
            val updated = (listOf(item) + current.filterNot { it.mediaKey == item.mediaKey }).take(12)
            prefs[recentSearchedItemsKey] = encodeRecentItems(updated)
        }
    }

    suspend fun removeRecentSearchedMedia(mediaKey: String) {
        appContext.lumTvPrefsStore.edit { prefs ->
            val current = decodeRecentItems(prefs[recentSearchedItemsKey])
            val updated = current.filterNot { it.mediaKey == mediaKey }
            prefs[recentSearchedItemsKey] = encodeRecentItems(updated)
        }
    }

    suspend fun clearRecentSearchedMedia() {
        appContext.lumTvPrefsStore.edit { it[recentSearchedItemsKey] = "[]" }
    }

    private fun decodeRecentSearches(raw: String?): List<String> = runCatching {
        if (raw.isNullOrBlank()) emptyList()
        else {
            val arr = JSONArray(raw)
            List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
        }
    }.getOrDefault(emptyList())

    private fun decodeRecentItems(raw: String?): List<MediaItem> = runCatching {
        if (raw.isNullOrBlank()) return@runCatching emptyList()
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                val title = obj.optString("title")
                if (id.isBlank() || title.isBlank()) continue
                add(
                    MediaItem(
                        id = id,
                        imdbId = obj.optString("imdbId").takeIf { it.isNotBlank() },
                        tmdbId = obj.optString("tmdbId").takeIf { it.isNotBlank() },
                        tvMazeId = obj.optString("tvMazeId").takeIf { it.isNotBlank() },
                        aniListId = obj.optString("aniListId").takeIf { it.isNotBlank() },
                        youtubeId = obj.optString("youtubeId").takeIf { it.isNotBlank() },
                        vimeoId = obj.optString("vimeoId").takeIf { it.isNotBlank() },
                        archiveId = obj.optString("archiveId").takeIf { it.isNotBlank() },
                        mediaType = MediaType.fromWire(obj.optString("mediaType")),
                        title = title,
                        overview = obj.optString("overview"),
                        posterUrl = obj.optString("posterUrl"),
                        backdropUrl = obj.optString("backdropUrl"),
                        rating = obj.optDouble("rating", 0.0),
                        releaseYear = obj.optString("releaseYear"),
                        isHindiDubbed = obj.optBoolean("isHindiDubbed", false),
                        audioBadge = obj.optString("audioBadge", "ENG").ifBlank { "ENG" },
                        originalLanguage = obj.optString("originalLanguage", "English").ifBlank { "English" },
                        contentApiSubjectId = obj.optString("contentApiSubjectId").takeIf { it.isNotBlank() },
                        contentApiDetailPath = obj.optString("contentApiDetailPath").takeIf { it.isNotBlank() }
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    private fun encodeRecentItems(items: List<MediaItem>): String {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("imdbId", item.imdbId.orEmpty())
                    put("tmdbId", item.tmdbId.orEmpty())
                    put("tvMazeId", item.tvMazeId.orEmpty())
                    put("aniListId", item.aniListId.orEmpty())
                    put("youtubeId", item.youtubeId.orEmpty())
                    put("vimeoId", item.vimeoId.orEmpty())
                    put("archiveId", item.archiveId.orEmpty())
                    put("mediaType", item.mediaType.wireValue)
                    put("title", item.title)
                    put("overview", item.overview.take(260))
                    put("posterUrl", item.posterUrl)
                    put("backdropUrl", item.backdropUrl)
                    put("rating", item.rating)
                    put("releaseYear", item.releaseYear)
                    put("isHindiDubbed", item.isHindiDubbed)
                    put("audioBadge", item.audioBadge)
                    put("originalLanguage", item.originalLanguage)
                    put("contentApiSubjectId", item.contentApiSubjectId.orEmpty())
                    put("contentApiDetailPath", item.contentApiDetailPath.orEmpty())
                }
            )
        }
        return arr.toString()
    }
}
