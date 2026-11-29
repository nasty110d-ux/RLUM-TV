package com.example.data.playback

import com.example.model.SubtitleCandidate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Dedicated PlaybackManager decoupled from DownloadManager/DownloadRepository.
 * Tracks active playback state, real-time buffering status (so background downloads can
 * automatically yield bandwidth during live streaming), actual decoded audio tracks,
 * manual audio overrides, and selected OpenSubtitles captions (strictly separated from audio tracks).
 */
class PlaybackManager {

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isBuffering = MutableStateFlow(false)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    private val _activeMediaKey = MutableStateFlow<String?>(null)
    val activeMediaKey: StateFlow<String?> = _activeMediaKey.asStateFlow()

    private val _activeServerName = MutableStateFlow("Stream 1")
    val activeServerName: StateFlow<String> = _activeServerName.asStateFlow()

    private val _decodedAudioTracks = MutableStateFlow<List<String>>(emptyList())
    val decodedAudioTracks: StateFlow<List<String>> = _decodedAudioTracks.asStateFlow()

    private val _selectedAudioLanguage = MutableStateFlow("Hindi")
    val selectedAudioLanguage: StateFlow<String> = _selectedAudioLanguage.asStateFlow()

    private val _selectedSubtitle = MutableStateFlow<SubtitleCandidate?>(null)
    val selectedSubtitle: StateFlow<SubtitleCandidate?> = _selectedSubtitle.asStateFlow()

    fun updatePlaybackSession(
        mediaKey: String?,
        serverName: String,
        playing: Boolean,
        buffering: Boolean
    ) {
        _activeMediaKey.value = mediaKey
        if (serverName.isNotBlank()) _activeServerName.value = serverName
        _isPlaying.value = playing
        _isBuffering.value = buffering
    }

    fun updateBufferingState(buffering: Boolean) {
        _isBuffering.value = buffering
    }

    fun updateDecodedAudioTracks(tracks: List<String>, activeLanguageLabel: String) {
        _decodedAudioTracks.value = tracks.distinct()
        if (activeLanguageLabel.isNotBlank()) {
            _selectedAudioLanguage.value = activeLanguageLabel
        }
    }

    fun updateSelectedSubtitle(subtitle: SubtitleCandidate?) {
        // Explicit safeguard: never allow subtitle metadata to claim audio dub status
        _selectedSubtitle.value = subtitle?.copy(isAudioTrack = false)
    }

    fun clearSession() {
        _isPlaying.value = false
        _isBuffering.value = false
        _activeMediaKey.value = null
        _decodedAudioTracks.value = emptyList()
    }

    companion object {
        /**
         * Pure audio-track selection cascade:
         * 1. Explicit user preference (default Hindi -> English -> Original)
         * 2. Hindi audio track (`hi`, `hin`, `hindi`)
         * 3. English audio track (`en`, `eng`, `english`)
         * 4. Original audio language track (`originalLang`) or first valid track
         *
         * Strictly ignores entries marked as subtitle tracks so Hindi subtitles
         * are never confused with Hindi audio!
         */
        fun selectBestAudioTrackCascade(
            availableTrackLangs: List<String>,
            preferredLang: String = "hi",
            originalLang: String = "en"
        ): Int {
            if (availableTrackLangs.isEmpty()) return -1
            val validIndices = availableTrackLangs.indices.filterNot { idx ->
                val lower = availableTrackLangs[idx].lowercase()
                lower.contains("subtitle") || lower.contains("caption")
            }
            if (validIndices.isEmpty()) return -1

            fun matches(trackRaw: String, target: String): Boolean {
                val t = trackRaw.trim().lowercase()
                val tgt = target.trim().lowercase()
                if (t.isBlank() || tgt.isBlank()) return false
                return when (tgt) {
                    "hi", "hin", "hindi" -> t == "hi" || t == "hin" || t.contains("hindi")
                    "en", "eng", "english" -> t == "en" || t == "eng" || t.contains("english")
                    "orig", "original" -> matches(trackRaw, originalLang)
                    else -> t == tgt || t.startsWith(tgt) || tgt.startsWith(t)
                }
            }

            // Tier 1: Requested preferred language (resolving "orig"/"original" to originalLang first)
            val prefClean = preferredLang.trim().lowercase()
            val explicitTarget = if (prefClean == "orig" || prefClean == "original") originalLang else prefClean
            if (explicitTarget.isNotBlank()) {
                validIndices.firstOrNull { matches(availableTrackLangs[it], explicitTarget) }?.let { return it }
            }

            // Tier 2: Hindi-first priority
            validIndices.firstOrNull { matches(availableTrackLangs[it], "hi") }?.let { return it }

            // Tier 3: English fallback
            validIndices.firstOrNull { matches(availableTrackLangs[it], "en") }?.let { return it }

            // Tier 4: Original audio track
            validIndices.firstOrNull { matches(availableTrackLangs[it], originalLang) }?.let { return it }

            // Fallback: First real audio track
            return validIndices.first()
        }
    }
}
