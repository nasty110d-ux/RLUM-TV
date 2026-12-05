package com.example.data.playback

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Real-time synchronized store of live-observed Nxsha (and direct player) audio tracks
 * and video resolution ladders, keyed by (mediaKey, seasonNumber, episodeNumber).
 *
 * Bridges PlayerScreen's live WebView/ExoPlayer telemetry with DetailsScreen's pre-play
 * selectors so users see the EXACT real available audio tracks, labels, and resolutions
 * both before playing and while switching tracks during playback — without ever fabricating
 * fake languages or fake resolutions.
 */
data class LiveNxshaTrackSnapshot(
    val mediaKey: String,
    val seasonNumber: Int = 1,
    val episodeNumber: Int = 1,
    /** Ordered list of (normalizedCode, exactObservedLabel) pairs, e.g., ("hi", "Hindi (Original)") */
    val audioTracks: List<Pair<String, String>> = emptyList(),
    /** Exact label of the active audio track reported by the player */
    val activeAudioLabel: String = "",
    /** Active normalized audio code */
    val activeAudioCode: String = "",
    /** Descending list of observed video heights, e.g. [1080, 720, 480, 360] */
    val availableHeights: List<Int> = emptyList(),
    /** Currently active observed video height in pixels (0 if adaptive/unreported) */
    val activeHeight: Int = 0,
    /** Optional observed bitrate in Kbps */
    val bitrateKbps: Int = 0,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val activeQualityLabel: String
        get() = when {
            activeHeight >= 2160 -> "4K (2160p)"
            activeHeight >= 1440 -> "1440p"
            activeHeight >= 1080 -> "1080p"
            activeHeight >= 720 -> "720p"
            activeHeight >= 480 -> "480p"
            activeHeight >= 360 -> "360p"
            activeHeight > 0 -> "${activeHeight}p"
            availableHeights.isNotEmpty() -> "${availableHeights.first()}p"
            else -> ""
        }

    val hasLiveData: Boolean
        get() = audioTracks.isNotEmpty() || availableHeights.isNotEmpty() || activeHeight > 0 || activeAudioLabel.isNotBlank()
}

class NxshaLiveTrackStore(context: Context? = null) {

    private val prefs: SharedPreferences? =
        context?.applicationContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val cache = ConcurrentHashMap<String, LiveNxshaTrackSnapshot>()

    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version.asStateFlow()

    init {
        loadPersistedSnapshots()
    }

    private fun buildKey(mediaKey: String, seasonNumber: Int, episodeNumber: Int): String {
        val cleanMedia = mediaKey.trim().lowercase()
        return "$cleanMedia|s${seasonNumber.coerceAtLeast(1)}e${episodeNumber.coerceAtLeast(1)}"
    }

    fun get(mediaKey: String, seasonNumber: Int = 1, episodeNumber: Int = 1): LiveNxshaTrackSnapshot? {
        val exact = cache[buildKey(mediaKey, seasonNumber, episodeNumber)]
        if (exact != null && !isExpired(exact)) return exact

        // Fallback to any episode snapshot of the same mediaKey if no exact episode snapshot exists yet
        val prefix = "${mediaKey.trim().lowercase()}|"
        return cache.entries
            .filter { it.key.startsWith(prefix) && !isExpired(it.value) }
            .maxByOrNull { it.value.updatedAtMs }
            ?.value
    }

    fun record(
        mediaKey: String,
        seasonNumber: Int = 1,
        episodeNumber: Int = 1,
        audioTracks: List<Pair<String, String>> = emptyList(),
        activeAudioLabel: String = "",
        activeAudioCode: String = "",
        availableHeights: List<Int> = emptyList(),
        activeHeight: Int = 0,
        bitrateKbps: Int = 0
    ): LiveNxshaTrackSnapshot {
        val key = buildKey(mediaKey, seasonNumber, episodeNumber)
        val existing = cache[key]

        // Merge with existing snapshot so partial telemetry updates (e.g. only quality changed
        // or only audio changed) never erase previously observed live tracks for the same episode.
        val cleanedAudio = audioTracks
            .mapNotNull { (code, label) ->
                val trimmedLabel = label.trim()
                val trimmedCode = code.trim().lowercase()
                if (trimmedLabel.isBlank()) null else (trimmedCode.ifBlank { "und" } to trimmedLabel)
            }
            .distinctBy { "${it.first}|${it.second.lowercase()}" }

        val mergedAudio = if (cleanedAudio.isNotEmpty()) {
            cleanedAudio
        } else {
            existing?.audioTracks.orEmpty()
        }

        val cleanedHeights = availableHeights
            .filter { it in 144..4320 }
            .distinct()
            .sortedDescending()

        val mergedHeights = when {
            cleanedHeights.isNotEmpty() -> {
                if (activeHeight in 144..4320 && activeHeight !in cleanedHeights) {
                    (cleanedHeights + activeHeight).distinct().sortedDescending()
                } else {
                    cleanedHeights
                }
            }
            activeHeight in 144..4320 -> {
                ((existing?.availableHeights.orEmpty()) + activeHeight).distinct().sortedDescending()
            }
            else -> existing?.availableHeights.orEmpty()
        }

        val resolvedActiveAudioLabel = activeAudioLabel.trim().ifBlank {
            existing?.activeAudioLabel.orEmpty()
        }
        val resolvedActiveAudioCode = activeAudioCode.trim().lowercase().ifBlank {
            existing?.activeAudioCode.orEmpty()
        }
        val resolvedActiveHeight = if (activeHeight in 144..4320) {
            activeHeight
        } else {
            existing?.activeHeight ?: 0
        }
        val resolvedBitrate = if (bitrateKbps > 0) bitrateKbps else (existing?.bitrateKbps ?: 0)

        val updated = LiveNxshaTrackSnapshot(
            mediaKey = mediaKey.trim(),
            seasonNumber = seasonNumber.coerceAtLeast(1),
            episodeNumber = episodeNumber.coerceAtLeast(1),
            audioTracks = mergedAudio,
            activeAudioLabel = resolvedActiveAudioLabel,
            activeAudioCode = resolvedActiveAudioCode,
            availableHeights = mergedHeights,
            activeHeight = resolvedActiveHeight,
            bitrateKbps = resolvedBitrate,
            updatedAtMs = System.currentTimeMillis()
        )

        cache[key] = updated
        persistSnapshots()
        _version.value = _version.value + 1L
        return updated
    }

    fun clearAll() {
        cache.clear()
        prefs?.edit { remove(KEY_SNAPSHOTS) }
        _version.value = _version.value + 1L
    }

    private fun isExpired(snapshot: LiveNxshaTrackSnapshot): Boolean {
        return System.currentTimeMillis() - snapshot.updatedAtMs > TTL_MS
    }

    private fun loadPersistedSnapshots() {
        val raw = prefs?.getString(KEY_SNAPSHOTS, null).orEmpty()
        if (raw.isBlank()) return
        runCatching {
            val arr = JSONArray(raw)
            val now = System.currentTimeMillis()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val updatedAt = obj.optLong("updatedAtMs", 0L)
                if (now - updatedAt > TTL_MS) continue
                val mediaKey = obj.optString("mediaKey", "").trim()
                if (mediaKey.isBlank()) continue
                val season = obj.optInt("seasonNumber", 1).coerceAtLeast(1)
                val episode = obj.optInt("episodeNumber", 1).coerceAtLeast(1)

                val audioList = mutableListOf<Pair<String, String>>()
                val audioArr = obj.optJSONArray("audioTracks")
                if (audioArr != null) {
                    for (j in 0 until audioArr.length()) {
                        val aObj = audioArr.optJSONObject(j) ?: continue
                        val c = aObj.optString("code", "").trim()
                        val l = aObj.optString("label", "").trim()
                        if (l.isNotBlank()) audioList += (c.ifBlank { "und" } to l)
                    }
                }

                val heights = mutableListOf<Int>()
                val heightsArr = obj.optJSONArray("availableHeights")
                if (heightsArr != null) {
                    for (j in 0 until heightsArr.length()) {
                        val h = heightsArr.optInt(j, 0)
                        if (h in 144..4320) heights += h
                    }
                }

                val snap = LiveNxshaTrackSnapshot(
                    mediaKey = mediaKey,
                    seasonNumber = season,
                    episodeNumber = episode,
                    audioTracks = audioList,
                    activeAudioLabel = obj.optString("activeAudioLabel", ""),
                    activeAudioCode = obj.optString("activeAudioCode", ""),
                    availableHeights = heights.distinct().sortedDescending(),
                    activeHeight = obj.optInt("activeHeight", 0),
                    bitrateKbps = obj.optInt("bitrateKbps", 0),
                    updatedAtMs = updatedAt
                )
                cache[buildKey(mediaKey, season, episode)] = snap
            }
        }
    }

    private fun persistSnapshots() {
        val sp = prefs ?: return
        runCatching {
            val recent = cache.values
                .filter { !isExpired(it) && it.hasLiveData }
                .sortedByDescending { it.updatedAtMs }
                .take(MAX_PERSISTED_ENTRIES)

            val arr = JSONArray()
            recent.forEach { snap ->
                val obj = JSONObject()
                obj.put("mediaKey", snap.mediaKey)
                obj.put("seasonNumber", snap.seasonNumber)
                obj.put("episodeNumber", snap.episodeNumber)
                obj.put("activeAudioLabel", snap.activeAudioLabel)
                obj.put("activeAudioCode", snap.activeAudioCode)
                obj.put("activeHeight", snap.activeHeight)
                obj.put("bitrateKbps", snap.bitrateKbps)
                obj.put("updatedAtMs", snap.updatedAtMs)

                val audioArr = JSONArray()
                snap.audioTracks.forEach { (code, label) ->
                    audioArr.put(JSONObject().put("code", code).put("label", label))
                }
                obj.put("audioTracks", audioArr)

                val heightsArr = JSONArray()
                snap.availableHeights.forEach { heightsArr.put(it) }
                obj.put("availableHeights", heightsArr)

                arr.put(obj)
            }
            sp.edit { putString(KEY_SNAPSHOTS, arr.toString()) }
        }
    }

    companion object {
        private const val PREFS_NAME = "lumtv_nxsha_live_tracks"
        private const val KEY_SNAPSHOTS = "snapshots_v1"
        private const val MAX_PERSISTED_ENTRIES = 80
        private const val TTL_MS = 7L * 24L * 60L * 60L * 1000L // 7 days
    }
}
