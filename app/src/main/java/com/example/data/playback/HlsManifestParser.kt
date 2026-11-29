package com.example.data.playback

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class HlsAudioTrack(
    val groupId: String,
    val name: String,
    val language: String,
    val uri: String?,
    val isDefault: Boolean,
    val isAutoSelect: Boolean
) {
    val displayLabel: String
        get() = normalizeAudioDisplayLabel(language, name)
}

data class HlsVideoVariant(
    val width: Int,
    val height: Int,
    val bandwidth: Int,
    val uri: String,
    val audioGroupId: String?,
    val codecs: String? = null
) {
    val resolutionCode: String
        get() = when {
            height >= 1800 -> "2160p"
            height >= 900 -> "1080p"
            height >= 600 -> "720p"
            height >= 400 -> "480p"
            height > 0 -> "360p"
            bandwidth >= 10_000_000 -> "2160p"
            bandwidth >= 3_800_000 -> "1080p"
            bandwidth >= 1_800_000 -> "720p"
            bandwidth >= 700_000 -> "480p"
            else -> "360p"
        }
}

data class ParsedHlsMaster(
    val masterUrl: String,
    val isMaster: Boolean,
    val variants: List<HlsVideoVariant>,
    val audioTracks: List<HlsAudioTrack>
) {
    val availableResolutions: List<String>
        get() = variants
            .map { it.resolutionCode }
            .distinct()
            .sortedBy { HlsManifestParser.resolutionRank(it) }

    val availableAudioLabels: List<String>
        get() = audioTracks
            .map { it.displayLabel }
            .filter { it.isNotBlank() }
            .distinct()

    val hasHindiAudio: Boolean
        get() = audioTracks.any { matchesLanguageCode(it, "hi") }
}

data class HlsMediaSegment(
    val index: Int,
    val uri: String,
    val durationLine: String,
    val keyMethod: String? = null,
    val keyUri: String? = null,
    val keyIv: String? = null,
    val mapUri: String? = null
)

data class ParsedHlsMediaPlaylist(
    val playlistUrl: String,
    val targetDuration: Int,
    val mediaSequence: Int,
    val segments: List<HlsMediaSegment>,
    val hasEndList: Boolean
)

/**
 * Pure-Kotlin HLS (.m3u8) Master & Media playlist parser for:
 * - Discovering real available resolutions & multi-audio tracks (Hindi, English, Japanese, etc.).
 * - Selecting exact user-requested audio tracks (Hindi -> English -> Default) & resolutions.
 * - Rewriting downloaded HLS segments into local offline playlists playable natively by Media3 ExoPlayer.
 */
object HlsManifestParser {

    fun parseMasterPlaylist(playlistUrl: String, content: String): ParsedHlsMaster {
        val lines = content.lineSequence().map { it.trim() }.toList()
        val audioTracks = mutableListOf<HlsAudioTrack>()
        val variants = mutableListOf<HlsVideoVariant>()

        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            when {
                line.startsWith("#EXT-X-MEDIA:") -> {
                    val attrs = parseAttributeList(line.substringAfter("#EXT-X-MEDIA:"))
                    if (attrs["TYPE"].equals("AUDIO", ignoreCase = true)) {
                        val rawUri = attrs["URI"]?.takeIf { it.isNotBlank() }
                        audioTracks.add(
                            HlsAudioTrack(
                                groupId = attrs["GROUP-ID"].orEmpty(),
                                name = attrs["NAME"].orEmpty(),
                                language = attrs["LANGUAGE"].orEmpty(),
                                uri = rawUri?.let { resolveUrl(playlistUrl, it) },
                                isDefault = attrs["DEFAULT"].equals("YES", ignoreCase = true),
                                isAutoSelect = attrs["AUTOSELECT"].equals("YES", ignoreCase = true)
                            )
                        )
                    }
                }

                line.startsWith("#EXT-X-STREAM-INF:") -> {
                    val attrs = parseAttributeList(line.substringAfter("#EXT-X-STREAM-INF:"))
                    val nextUri = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                    if (!nextUri.isNullOrBlank()) {
                        val resParts = attrs["RESOLUTION"].orEmpty().split("x", "X")
                        val w = resParts.getOrNull(0)?.toIntOrNull() ?: 0
                        val h = resParts.getOrNull(1)?.toIntOrNull() ?: 0
                        val bw = attrs["BANDWIDTH"]?.toIntOrNull()
                            ?: attrs["AVERAGE-BANDWIDTH"]?.toIntOrNull()
                            ?: 0
                        variants.add(
                            HlsVideoVariant(
                                width = w,
                                height = h,
                                bandwidth = bw,
                                uri = resolveUrl(playlistUrl, nextUri),
                                audioGroupId = attrs["AUDIO"],
                                codecs = attrs["CODECS"]
                            )
                        )
                    }
                }
            }
            i++
        }

        return ParsedHlsMaster(
            masterUrl = playlistUrl,
            isMaster = variants.isNotEmpty(),
            variants = variants.sortedBy { if (it.height > 0) it.height else it.bandwidth },
            audioTracks = audioTracks
        )
    }

    fun parseMediaPlaylist(playlistUrl: String, content: String): ParsedHlsMediaPlaylist {
        val lines = content.lineSequence().map { it.trim() }.toList()
        var targetDuration = 10
        var mediaSequence = 0
        var currentKeyMethod: String? = null
        var currentKeyUri: String? = null
        var currentKeyIv: String? = null
        var currentMapUri: String? = null
        var hasEndList = false
        val segments = mutableListOf<HlsMediaSegment>()

        var pendingExtInf: String? = null
        for (line in lines) {
            if (line.isBlank()) continue
            when {
                line.startsWith("#EXT-X-TARGETDURATION:") -> {
                    targetDuration = line.substringAfter(":").trim().toIntOrNull()?.coerceAtLeast(1) ?: 10
                }
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    mediaSequence = line.substringAfter(":").trim().toIntOrNull() ?: 0
                }
                line.startsWith("#EXT-X-KEY:") -> {
                    val attrs = parseAttributeList(line.substringAfter("#EXT-X-KEY:"))
                    currentKeyMethod = attrs["METHOD"]
                    currentKeyUri = attrs["URI"]?.takeIf { it.isNotBlank() }?.let { resolveUrl(playlistUrl, it) }
                    currentKeyIv = attrs["IV"]
                    if (currentKeyMethod.equals("NONE", ignoreCase = true)) {
                        currentKeyMethod = null
                        currentKeyUri = null
                        currentKeyIv = null
                    }
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    val attrs = parseAttributeList(line.substringAfter("#EXT-X-MAP:"))
                    currentMapUri = attrs["URI"]?.takeIf { it.isNotBlank() }?.let { resolveUrl(playlistUrl, it) }
                }
                line.startsWith("#EXTINF:") -> {
                    pendingExtInf = line
                }
                line.startsWith("#EXT-X-ENDLIST") -> {
                    hasEndList = true
                }
                !line.startsWith("#") -> {
                    val extInf = pendingExtInf ?: "#EXTINF:6.0,"
                    segments.add(
                        HlsMediaSegment(
                            index = segments.size,
                            uri = resolveUrl(playlistUrl, line),
                            durationLine = extInf,
                            keyMethod = currentKeyMethod,
                            keyUri = currentKeyUri,
                            keyIv = currentKeyIv,
                            mapUri = currentMapUri
                        )
                    )
                    pendingExtInf = null
                }
            }
        }

        return ParsedHlsMediaPlaylist(
            playlistUrl = playlistUrl,
            targetDuration = targetDuration,
            mediaSequence = mediaSequence,
            segments = segments,
            hasEndList = hasEndList
        )
    }

    fun selectBestVideoVariant(
        variants: List<HlsVideoVariant>,
        requestedResolutionCode: String
    ): HlsVideoVariant? {
        if (variants.isEmpty()) return null
        val targetHeight = when (requestedResolutionCode.trim().lowercase()) {
            "2160p", "4k" -> 2160
            "1080p" -> 1080
            "720p" -> 720
            "360p" -> 360
            else -> 480
        }
        // Prefer exact match or closest variant without dramatically overshooting data budget
        val exact = variants.firstOrNull { it.resolutionCode.equals(requestedResolutionCode, ignoreCase = true) }
        if (exact != null) return exact

        val atOrBelow = variants.filter { it.height in 1..targetHeight }
        if (atOrBelow.isNotEmpty()) {
            return atOrBelow.maxByOrNull { it.height }
        }
        return variants.minByOrNull { variant ->
            val h = if (variant.height > 0) variant.height else resolutionHeightFallback(variant.resolutionCode)
            kotlin.math.abs(h - targetHeight)
        }
    }

    fun selectBestAudioTrack(
        tracks: List<HlsAudioTrack>,
        preferredLangCode: String,
        groupIdFilter: String? = null
    ): HlsAudioTrack? {
        if (tracks.isEmpty()) return null
        val pool = if (!groupIdFilter.isNullOrBlank()) {
            tracks.filter { it.groupId == groupIdFilter }.ifEmpty { tracks }
        } else {
            tracks
        }
        val cleanPref = preferredLangCode.trim().lowercase().ifBlank { "hi" }
        // Priority 1: Exact requested language (Hindi by default)
        pool.firstOrNull { matchesLanguageCode(it, cleanPref) }?.let { return it }
        // Priority 2: English fallback if Hindi or another language unavailable
        if (cleanPref != "en") {
            pool.firstOrNull { matchesLanguageCode(it, "en") }?.let { return it }
        }
        // Priority 3: Marked DEFAULT or first available track
        return pool.firstOrNull { it.isDefault } ?: pool.firstOrNull()
    }

    fun buildOfflineMediaPlaylist(
        targetDuration: Int,
        mediaSequence: Int,
        segmentFileNames: List<String>,
        segmentDurations: List<String>,
        localMapFileName: String? = null,
        localKeyFileName: String? = null,
        keyMethod: String? = null,
        keyIv: String? = null
    ): String = buildString {
        appendLine("#EXTM3U")
        appendLine("#EXT-X-VERSION:3")
        appendLine("#EXT-X-TARGETDURATION:${targetDuration.coerceAtLeast(1)}")
        appendLine("#EXT-X-MEDIA-SEQUENCE:$mediaSequence")
        if (!localKeyFileName.isNullOrBlank() && !keyMethod.isNullOrBlank()) {
            val ivPart = if (!keyIv.isNullOrBlank()) ",IV=$keyIv" else ""
            appendLine("#EXT-X-KEY:METHOD=$keyMethod,URI=\"$localKeyFileName\"$ivPart")
        }
        if (!localMapFileName.isNullOrBlank()) {
            appendLine("#EXT-X-MAP:URI=\"$localMapFileName\"")
        }
        segmentFileNames.forEachIndexed { idx, fileName ->
            val dur = segmentDurations.getOrNull(idx) ?: "#EXTINF:6.0,"
            appendLine(dur)
            appendLine(fileName)
        }
        appendLine("#EXT-X-ENDLIST")
    }

    fun buildOfflineMasterPlaylist(
        videoPlaylistFileName: String,
        videoWidth: Int,
        videoHeight: Int,
        videoBandwidth: Int,
        audioPlaylistFileName: String,
        audioLanguageCode: String,
        audioLabel: String
    ): String = buildString {
        val safeLang = audioLanguageCode.ifBlank { "hi" }
        val safeLabel = audioLabel.replace("\"", "").ifBlank { "Hindi" }
        val bw = videoBandwidth.coerceAtLeast(1_200_000)
        val resAttr = if (videoWidth > 0 && videoHeight > 0) ",RESOLUTION=${videoWidth}x${videoHeight}" else ""
        appendLine("#EXTM3U")
        appendLine("#EXT-X-VERSION:3")
        appendLine(
            "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"audio\",NAME=\"$safeLabel\",LANGUAGE=\"$safeLang\",DEFAULT=YES,AUTOSELECT=YES,URI=\"$audioPlaylistFileName\""
        )
        appendLine("#EXT-X-STREAM-INF:BANDWIDTH=$bw$resAttr,AUDIO=\"audio\"")
        appendLine(videoPlaylistFileName)
    }

    fun resolveUrl(baseUrl: String, relativeOrAbsolute: String): String {
        val clean = relativeOrAbsolute.trim()
        if (clean.startsWith("http://") || clean.startsWith("https://")) return clean
        val base = baseUrl.toHttpUrlOrNull() ?: return clean
        return base.resolve(clean)?.toString() ?: clean
    }

    fun parseAttributeList(raw: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        val regex = Regex("""([A-Z0-9\-]+)=("([^"]*)"|[^,]*)""")
        regex.findAll(raw).forEach { match ->
            val key = match.groupValues[1].trim().uppercase()
            val value = if (match.groupValues[3].isNotEmpty() || match.groupValues[2].startsWith("\"")) {
                match.groupValues[3]
            } else {
                match.groupValues[2].trim()
            }
            result[key] = value
        }
        return result
    }

    internal fun resolutionRank(code: String): Int = when (code.lowercase()) {
        "360p" -> 360
        "480p" -> 480
        "720p" -> 720
        "1080p" -> 1080
        "2160p", "4k" -> 2160
        else -> 500
    }

    private fun resolutionHeightFallback(code: String): Int = resolutionRank(code)
}

internal fun matchesLanguageCode(track: HlsAudioTrack, langCode: String): Boolean {
    val hay = "${track.language} ${track.name}".lowercase()
    return when (langCode.lowercase()) {
        "hi", "hin", "hindi" -> hay.contains("hi") && (hay.contains("hindi") || track.language.equals("hi", true) || track.language.equals("hin", true) || Regex("\\bhi\\b|\\bhin\\b").containsMatchIn(hay))
        "en", "eng", "english" -> hay.contains("english") || track.language.equals("en", true) || track.language.equals("eng", true) || Regex("\\ben\\b|\\beng\\b").containsMatchIn(hay)
        "ta", "tam", "tamil" -> hay.contains("tamil") || track.language.equals("ta", true) || track.language.equals("tam", true)
        "te", "tel", "telugu" -> hay.contains("telugu") || track.language.equals("te", true) || track.language.equals("tel", true)
        "ml", "mal", "malayalam" -> hay.contains("malayalam") || track.language.equals("ml", true) || track.language.equals("mal", true)
        "kn", "kan", "kannada" -> hay.contains("kannada") || track.language.equals("kn", true) || track.language.equals("kan", true)
        "bn", "ben", "bengali" -> hay.contains("bengali") || hay.contains("bangla") || track.language.equals("bn", true)
        "mr", "mar", "marathi" -> hay.contains("marathi") || track.language.equals("mr", true)
        "pa", "pan", "punjabi" -> hay.contains("punjabi") || track.language.equals("pa", true)
        "ja", "jpn", "jap", "japanese" -> hay.contains("japanese") || hay.contains("jpn") || track.language.equals("ja", true)
        "ko", "kor", "korean" -> hay.contains("korean") || hay.contains("kor") || track.language.equals("ko", true)
        else -> hay.contains(langCode.lowercase())
    }
}

internal fun normalizeAudioDisplayLabel(language: String, name: String): String {
    val combined = "$language $name".lowercase()
    return when {
        combined.contains("hindi") || language.equals("hi", true) || language.equals("hin", true) -> "Hindi"
        combined.contains("english") || language.equals("en", true) || language.equals("eng", true) -> "English"
        combined.contains("tamil") || language.equals("ta", true) || language.equals("tam", true) -> "Tamil"
        combined.contains("telugu") || language.equals("te", true) || language.equals("tel", true) -> "Telugu"
        combined.contains("malayalam") || language.equals("ml", true) || language.equals("mal", true) -> "Malayalam"
        combined.contains("kannada") || language.equals("kn", true) || language.equals("kan", true) -> "Kannada"
        combined.contains("bengali") || combined.contains("bangla") || language.equals("bn", true) -> "Bengali"
        combined.contains("marathi") || language.equals("mr", true) -> "Marathi"
        combined.contains("punjabi") || language.equals("pa", true) -> "Punjabi"
        combined.contains("japanese") || language.equals("ja", true) || language.equals("jpn", true) -> "Japanese"
        combined.contains("korean") || language.equals("ko", true) || language.equals("kor", true) -> "Korean"
        name.isNotBlank() -> name.trim().replaceFirstChar { it.uppercase() }
        language.isNotBlank() -> language.trim().uppercase()
        else -> "Original"
    }
}
