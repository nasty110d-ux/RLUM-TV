package com.example.core

import com.example.model.DownloadStorageTarget
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.UserPreferences
import com.example.model.WatchHistoryItem
import com.example.model.WatchlistItem
import org.json.JSONArray
import org.json.JSONObject

data class LumTvLibraryBackupPayload(
    val version: Int = 1,
    val exportedAtEpochMs: Long = System.currentTimeMillis(),
    val preferences: UserPreferences,
    val watchlist: List<WatchlistItem>,
    val watchHistory: List<WatchHistoryItem>
)

/**
 * Self-contained, privacy-safe local JSON backup and restore manager for LUMTV.
 * Exports and imports Watchlist, Watch History / Continue Watching, and playback/download preferences
 * without touching or deleting any downloaded offline video files.
 */
object LumTvBackupManager {

    const val BACKUP_SCHEMA_VERSION = 1

    fun encodeBackupJson(
        preferences: UserPreferences,
        watchlist: List<WatchlistItem>,
        watchHistory: List<WatchHistoryItem>
    ): String {
        val root = JSONObject()
        root.put("app", "LUMTV")
        root.put("version", BACKUP_SCHEMA_VERSION)
        root.put("exportedAtEpochMs", System.currentTimeMillis())

        val prefsObj = JSONObject().apply {
            put("autoPlayNextEpisode", preferences.autoPlayNextEpisode)
            put("autoAudioSelectionEnabled", preferences.autoAudioSelectionEnabled)
            put("preferredAudioLanguage", preferences.preferredAudioLanguage)
            put("fallbackAudioLanguage", preferences.fallbackAudioLanguage)
            put("preferredSubtitleLanguage", preferences.preferredSubtitleLanguage)
            put("preferredStreamQuality", preferences.preferredStreamQuality)
            put("dataSaverEnabled", preferences.dataSaverEnabled)
            put("preferredMaxQuality", preferences.preferredMaxQuality)
            put("autoSourceSelection", preferences.autoSourceSelection)
            put("autoProviderFallback", preferences.autoProviderFallback)
            put("preferredServerPriority", preferences.preferredServerPriority)
            put("pipEnabledByDefault", preferences.pipEnabledByDefault)
            put("guestAvatarId", preferences.guestAvatarId)
            put("downloadStorageTarget", preferences.downloadStorageTarget.name)
            put("preferredPlaybackSpeed", preferences.preferredPlaybackSpeed.toDouble())
            put("maxConcurrentDownloads", preferences.maxConcurrentDownloads.coerceIn(1, 3))
        }
        root.put("preferences", prefsObj)

        val watchlistArr = JSONArray()
        watchlist.forEach { item ->
            if (item.id.isBlank() || item.title.isBlank()) return@forEach
            watchlistArr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("mediaId", item.mediaId.ifBlank { item.id })
                    put("mediaType", item.mediaType)
                    put("title", item.title)
                    put("posterUrl", item.posterUrl)
                    put("backdropUrl", item.backdropUrl)
                    put("rating", item.rating)
                    put("releaseYear", item.releaseYear)
                    put("genres", JSONArray(item.genres))
                    put("overview", item.overview)
                }
            )
        }
        root.put("watchlist", watchlistArr)

        val historyArr = JSONArray()
        watchHistory.forEach { item ->
            if (item.id.isBlank() || item.title.isBlank()) return@forEach
            historyArr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("mediaId", item.mediaId.ifBlank { item.id })
                    put("mediaType", item.mediaType)
                    put("title", item.title)
                    put("posterUrl", item.posterUrl)
                    put("backdropUrl", item.backdropUrl)
                    put("releaseYear", item.releaseYear)
                    put("rating", item.rating)
                    put("seasonNumber", item.seasonNumber)
                    put("episodeNumber", item.episodeNumber)
                    put("episodeTitle", item.episodeTitle)
                    put("positionMs", item.positionMs)
                    put("durationMs", item.durationMs)
                    put("completed", item.completed)
                    put("serverName", item.serverName)
                }
            )
        }
        root.put("watchHistory", historyArr)

        return root.toString(2)
    }

    fun decodeBackupJson(rawJson: String): Result<LumTvLibraryBackupPayload> = runCatching {
        val trimmed = rawJson.trim()
        require(trimmed.startsWith("{") && trimmed.endsWith("}")) {
            "Invalid backup format: expected a LUMTV JSON object."
        }
        val root = JSONObject(trimmed)
        val appName = root.optString("app", "LUMTV")
        require(appName.equals("LUMTV", ignoreCase = true)) {
            "Unrecognized backup file (expected LUMTV backup)."
        }
        val version = root.optInt("version", 1)
        val exportedAt = root.optLong("exportedAtEpochMs", System.currentTimeMillis())

        val prefsObj = root.optJSONObject("preferences") ?: JSONObject()
        val parsedPrefs = UserPreferences(
            autoPlayNextEpisode = prefsObj.optBoolean("autoPlayNextEpisode", true),
            autoAudioSelectionEnabled = prefsObj.optBoolean("autoAudioSelectionEnabled", true),
            preferredAudioLanguage = prefsObj.optString("preferredAudioLanguage", "hi").ifBlank { "hi" },
            fallbackAudioLanguage = prefsObj.optString("fallbackAudioLanguage", "en").ifBlank { "en" },
            preferredSubtitleLanguage = prefsObj.optString("preferredSubtitleLanguage", "en").ifBlank { "en" },
            preferredStreamQuality = prefsObj.optString("preferredStreamQuality", "480p").ifBlank { "480p" },
            dataSaverEnabled = prefsObj.optBoolean("dataSaverEnabled", false),
            preferredMaxQuality = prefsObj.optString("preferredMaxQuality", "1080p").ifBlank { "1080p" },
            autoSourceSelection = prefsObj.optBoolean("autoSourceSelection", true),
            autoProviderFallback = prefsObj.optBoolean("autoProviderFallback", true),
            preferredServerPriority = prefsObj.optString("preferredServerPriority", "auto_hindi_first").ifBlank { "auto_hindi_first" },
            pipEnabledByDefault = prefsObj.optBoolean("pipEnabledByDefault", true),
            guestAvatarId = prefsObj.optString("guestAvatarId", "cyber_fox").ifBlank { "cyber_fox" },
            downloadStorageTarget = DownloadStorageTarget.fromWire(prefsObj.optString("downloadStorageTarget")),
            preferredPlaybackSpeed = prefsObj.optDouble("preferredPlaybackSpeed", 1.0).toFloat().coerceIn(0.5f, 2.0f),
            maxConcurrentDownloads = prefsObj.optInt("maxConcurrentDownloads", 2).coerceIn(1, 3)
        )

        val watchlistArr = root.optJSONArray("watchlist") ?: JSONArray()
        val parsedWatchlist = buildList {
            for (i in 0 until watchlistArr.length()) {
                val obj = watchlistArr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                val title = obj.optString("title").trim()
                if (id.isBlank() || title.isBlank()) continue
                val genresJson = obj.optJSONArray("genres")
                val genres = buildList {
                    if (genresJson != null) {
                        for (g in 0 until genresJson.length()) {
                            val genre = genresJson.optString(g).trim()
                            if (genre.isNotEmpty()) add(genre)
                        }
                    }
                }
                add(
                    WatchlistItem(
                        id = id,
                        mediaId = obj.optString("mediaId", id).ifBlank { id },
                        mediaType = obj.optString("mediaType", MediaType.MOVIE.wireValue),
                        title = title,
                        posterUrl = obj.optString("posterUrl"),
                        backdropUrl = obj.optString("backdropUrl"),
                        rating = obj.optDouble("rating", 0.0).coerceIn(0.0, 10.0),
                        releaseYear = obj.optString("releaseYear"),
                        genres = genres,
                        overview = obj.optString("overview")
                    )
                )
            }
        }

        val historyArr = root.optJSONArray("watchHistory") ?: JSONArray()
        val parsedHistory = buildList {
            for (i in 0 until historyArr.length()) {
                val obj = historyArr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                val title = obj.optString("title").trim()
                if (id.isBlank() || title.isBlank()) continue
                add(
                    WatchHistoryItem(
                        id = id,
                        mediaId = obj.optString("mediaId", id).ifBlank { id },
                        mediaType = obj.optString("mediaType", MediaType.MOVIE.wireValue),
                        title = title,
                        posterUrl = obj.optString("posterUrl"),
                        backdropUrl = obj.optString("backdropUrl"),
                        releaseYear = obj.optString("releaseYear"),
                        rating = obj.optDouble("rating", 0.0).coerceIn(0.0, 10.0),
                        seasonNumber = obj.optInt("seasonNumber", 0).coerceAtLeast(0),
                        episodeNumber = obj.optInt("episodeNumber", 0).coerceAtLeast(0),
                        episodeTitle = obj.optString("episodeTitle"),
                        positionMs = obj.optLong("positionMs", 0L).coerceAtLeast(0L),
                        durationMs = obj.optLong("durationMs", 0L).coerceAtLeast(0L),
                        completed = obj.optBoolean("completed", false),
                        serverName = obj.optString("serverName")
                    )
                )
            }
        }

        LumTvLibraryBackupPayload(
            version = version,
            exportedAtEpochMs = exportedAt,
            preferences = parsedPrefs,
            watchlist = parsedWatchlist,
            watchHistory = parsedHistory
        )
    }

    fun watchlistItemToMediaItem(item: WatchlistItem): MediaItem = MediaItem(
        id = item.mediaId.ifBlank { item.id },
        imdbId = item.mediaId.takeIf { it.startsWith("tt") },
        mediaType = MediaType.fromWire(item.mediaType),
        title = item.title,
        overview = item.overview,
        posterUrl = item.posterUrl,
        backdropUrl = item.backdropUrl,
        rating = item.rating,
        releaseYear = item.releaseYear,
        genres = item.genres
    )
}
