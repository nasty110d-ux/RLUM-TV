package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class MediaType(val wireValue: String, val displayLabel: String) {
    MOVIE("movie", "Film"),
    SERIES("series", "Series");

    companion object {
        fun fromWire(value: String?): MediaType =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: MOVIE
    }
}

/**
 * Truthful audio-track status labels surfaced in the player and details UI.
 * Never claims Hindi audio is active or available without real verification.
 */
enum class AudioTrackStatus(val displayLabel: String) {
    HINDI_SELECTED("Hindi Audio"),
    HINDI_AVAILABLE("Hindi Track Available"),
    HINDI_DUBBED("Hindi Dubbed"),
    HINDI_UNAVAILABLE("Hindi Audio Unavailable"),
    ORIGINAL_AUDIO("Original Audio"),
    HINDI_PREFERRED("Hindi Preferred");

    val isHindiConfirmed: Boolean
        get() = this == HINDI_SELECTED || this == HINDI_AVAILABLE || this == HINDI_DUBBED
}

data class ResolvedAudioMetadata(
    val originalLanguage: String,
    val audioBadge: String,
    val isHindiDubbed: Boolean,
    val spokenLanguages: List<String> = emptyList()
)

/**
 * Resolves truthful poster and details audio/origin language labels strictly from verified
 * audio/spoken-language metadata.
 *
 * Never infers or fabricates a Hindi-dubbed badge from movie title, country, subtitles,
 * catalog section context, or assumed availability.
 */
object AudioLanguageResolver {

    fun normalizeLanguageToken(rawToken: String?): String? {
        val raw = rawToken.orEmpty().trim().lowercase()
        if (raw.isBlank() || raw == "und" || raw == "unknown" || raw == "null") return null
        // Never treat subtitle/caption descriptors as spoken audio languages
        if (raw.contains("subtitle") || raw.contains("caption") ||
            Regex("""\b(sub|subs|cc|sdh|srt|vtt)\b""").containsMatchIn(raw)
        ) {
            return null
        }
        val clean = raw
            .substringBefore(" ")
            .substringBefore("·")
            .substringBefore("-")
            .substringBefore("_")
            .trim()
        return when (clean) {
            "hi", "hin", "hindi", "हिन्दी", "हिंदी" -> "Hindi"
            "en", "eng", "english" -> "English"
            "ta", "tam", "tamil", "தமிழ்" -> "Tamil"
            "te", "tel", "telugu", "తెలుగు" -> "Telugu"
            "ml", "mal", "malayalam", "മലയാളം" -> "Malayalam"
            "kn", "kan", "kannada", "ಕನ್ನಡ" -> "Kannada"
            "pa", "pan", "punjabi", "ਪੰਜਾਬੀ" -> "Punjabi"
            "bn", "ben", "bengali", "bangla", "বাংলা" -> "Bengali"
            "mr", "mar", "marathi", "मराठी" -> "Marathi"
            "ko", "kor", "korean", "한국어" -> "Korean"
            "ja", "jpn", "jap", "japanese", "日本語" -> "Japanese"
            "es", "spa", "spanish", "español" -> "Spanish"
            "fr", "fre", "fra", "french", "français" -> "French"
            "de", "ger", "deu", "german", "deutsch" -> "German"
            "tr", "tur", "turkish", "türkçe" -> "Turkish"
            "it", "ita", "italian", "italiano" -> "Italian"
            "pt", "por", "portuguese", "português" -> "Portuguese"
            "zh", "chi", "zho", "chinese", "mandarin", "cantonese", "中文" -> "Chinese"
            "ru", "rus", "russian", "русский" -> "Russian"
            "ar", "ara", "arabic", "العربية" -> "Arabic"
            else -> null
        }
    }

    fun resolve(
        rawLanguage: String?,
        rawCountry: String?,
        genres: List<String> = emptyList(),
        @Suppress("UNUSED_PARAMETER") hasImdbId: Boolean = true,
        @Suppress("UNUSED_PARAMETER") rating: Double = 0.0,
        @Suppress("UNUSED_PARAMETER") title: String? = null,
        @Suppress("UNUSED_PARAMETER") description: String? = null,
        @Suppress("UNUSED_PARAMETER") isHindiCatalogContext: Boolean = false,
        isAnimeCatalogContext: Boolean = false,
        spokenLanguages: List<String> = emptyList(),
        originCountries: List<String> = emptyList()
    ): ResolvedAudioMetadata {
        val langTokens = rawLanguage.orEmpty()
            .split(',', '/', ';', '|')
            .mapNotNull { normalizeLanguageToken(it) }
            .distinct()
        val spokenTokens = spokenLanguages
            .flatMap { it.split(',', '/', ';', '|') }
            .mapNotNull { normalizeLanguageToken(it) }
            .distinct()
        val allVerifiedLangs = (langTokens + spokenTokens).distinct()

        val countryList = (listOfNotNull(rawCountry) + originCountries)
            .flatMap { it.split(',', '/', ';', '|') }
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }

        val isAnime = isAnimeCatalogContext ||
            genres.any { it.equals("Anime", ignoreCase = true) }

        val isKoreanCountry = countryList.any { it == "kr" || it == "kor" || it.contains("korea") }
        val isJapaneseCountry = countryList.any { it == "jp" || it == "jpn" || it.contains("japan") }
        val isSpanishCountry = countryList.any { it == "es" || it == "mx" || it.contains("spain") || it.contains("mexico") }
        val isFrenchCountry = countryList.any { it == "fr" || it.contains("france") }
        val isGermanCountry = countryList.any { it == "de" || it.contains("germany") }
        val isTurkishCountry = countryList.any { it == "tr" || it.contains("turkey") }
        val isItalianCountry = countryList.any { it == "it" || it.contains("italy") }
        val isPortugueseCountry = countryList.any { it == "br" || it == "pt" || it.contains("brazil") || it.contains("portugal") }
        val isChineseCountry = countryList.any { it == "cn" || it == "hk" || it == "tw" || it.contains("china") || it.contains("hong kong") }

        val firstLang = langTokens.firstOrNull()
        val detectedOrigin = when {
            firstLang != null -> firstLang
            isKoreanCountry -> "Korean"
            isJapaneseCountry || isAnime -> "Japanese"
            isSpanishCountry -> "Spanish"
            isFrenchCountry -> "French"
            isGermanCountry -> "German"
            isTurkishCountry -> "Turkish"
            isItalianCountry -> "Italian"
            isPortugueseCountry -> "Portuguese"
            isChineseCountry -> "Chinese"
            else -> ""
        }

        // Strict truthfulness rule: Hindi/English are ONLY confirmed when verified spoken/original
        // language metadata explicitly includes them. Never guess from title, country, or subtitles.
        val hasVerifiedHindi = "Hindi" in allVerifiedLangs
        val hasVerifiedEnglish = "English" in allVerifiedLangs || detectedOrigin == "English"

        val finalSpoken = buildList {
            allVerifiedLangs.forEach { add(it) }
            if (detectedOrigin.isNotBlank() && detectedOrigin !in allVerifiedLangs) add(detectedOrigin)
        }.distinct()

        val badge = resolveStrictAudioBadge(
            hasHindi = hasVerifiedHindi,
            hasEnglish = hasVerifiedEnglish
        )

        return ResolvedAudioMetadata(
            originalLanguage = detectedOrigin,
            audioBadge = badge,
            isHindiDubbed = hasVerifiedHindi,
            spokenLanguages = finalSpoken
        )
    }

    /**
     * Truthful card/hero audio badge:
     * - `"Hindi Dubbed"` ONLY when Hindi audio is confirmed.
     * - `"Original Audio"` otherwise (never guesses Hindi).
     */
    fun resolveStrictAudioBadge(hasHindi: Boolean, @Suppress("UNUSED_PARAMETER") hasEnglish: Boolean = false): String =
        if (hasHindi) AudioTrackStatus.HINDI_DUBBED.displayLabel else AudioTrackStatus.ORIGINAL_AUDIO.displayLabel

    fun normalizeStrictAudioBadge(rawBadge: String?, originalLanguage: String? = null, isHindiDubbed: Boolean = false): String {
        val raw = rawBadge.orEmpty().trim()
        val orig = originalLanguage.orEmpty().trim()
        val hasHindi = isHindiDubbed ||
            orig.equals("hindi", ignoreCase = true) ||
            raw.equals(AudioTrackStatus.HINDI_DUBBED.displayLabel, ignoreCase = true) ||
            raw.equals(AudioTrackStatus.HINDI_SELECTED.displayLabel, ignoreCase = true) ||
            raw.equals(AudioTrackStatus.HINDI_AVAILABLE.displayLabel, ignoreCase = true) ||
            raw.equals("Hindi", ignoreCase = true)
        return resolveStrictAudioBadge(hasHindi = hasHindi)
    }
}

data class OttOffer(
    val sourceId: String,
    val sourceName: String,
    val type: String, // "sub", "free", "rent", "buy"
    val region: String = "IN",
    val webUrl: String = ""
)

data class AnimeCharacter(
    val name: String,
    val role: String,
    val imageUrl: String? = null
)

data class AnimeRecommendation(
    val aniListId: String,
    val title: String,
    val posterUrl: String,
    val averageScore: Double = 0.0,
    val episodes: Int? = null
)

data class AnimeExtendedMetadata(
    val aniListId: String,
    val season: String? = null,
    val seasonYear: Int? = null,
    val episodesCount: Int? = null,
    val averageScore: Int? = null,
    val genres: List<String> = emptyList(),
    val characters: List<AnimeCharacter> = emptyList(),
    val recommendations: List<AnimeRecommendation> = emptyList(),
    val isMetadataOnly: Boolean = true
)

data class SubtitleCandidate(
    val fileId: String,
    val languageCode: String,
    val languageLabel: String,
    val releaseName: String,
    val format: String = "srt",
    val localFilePath: String? = null,
    val downloadCount: Int = 0,
    val isAudioTrack: Boolean = false,
    val remoteUrl: String? = null
)

data class PreStreamTrackSummary(
    val mediaKey: String = "",
    val isInspecting: Boolean = false,
    val availableAudioOptions: List<Pair<String, String>> = emptyList(),
    val availableQualityOptions: List<Pair<String, String>> = emptyList(),
    val directFileSizeBytes: Long = -1L,
    val sourceNote: String = "",
    val isVerifiedManifest: Boolean = false,
    val isLiveSynced: Boolean = false,
    val activeAudioLabel: String = "",
    val activeQualityLabel: String = "",
    val resolvedDirectServers: List<PlaybackServer> = emptyList(),
    val resolvedDownloadOptions: List<DownloadOption> = emptyList(),
    val resolvedSubtitles: List<SubtitleCandidate> = emptyList()
)

enum class DownloadStorageTarget(val label: String) {
    APP_PRIVATE("App Private"),
    PUBLIC_DOWNLOADS("Public Downloads");

    companion object {
        fun fromWire(value: String?): DownloadStorageTarget =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: APP_PRIVATE
    }
}

object MediaTitleSanitizer {
    fun cleanTitle(raw: String): String {
        val stripped = raw
            .replace(Regex("""\[[^\]]*\]"""), " ")
            .replace(Regex("""\([^\)]*\)"""), " ")
            .replace(Regex("""\{[^\}]*\}"""), " ")
            .replace(Regex("""\b(?:480p|720p|1080p|2160p|4k|uhd|hdrip|web[\s\-_]*dl|webrip|bluray|brrip|dvdrip|hdcam|x264|x265|hevc|10bit|esub|subtitles?|subs?|dubbed|dual[\s\-_]*audio|multi[\s\-_]*audio|hindi|english|season\s*\d+(?:\s*[-–to]+\s*\d+)?|s\d+(?:\s*-\s*s?\d+)?)\b""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return stripped.ifBlank { raw.trim() }
    }
}

data class MediaItem(
    val id: String,
    val mediaType: MediaType,
    val title: String,
    val overview: String,
    val posterUrl: String,
    val backdropUrl: String,
    val rating: Double,
    val releaseYear: String,
    val genres: List<String> = emptyList(),
    val runtimeMinutes: Int? = null,
    val previewStreamUrl: String? = null,
    val networkOrStudio: String? = null,
    val tagline: String? = null,
    val imdbId: String? = null,
    val tmdbId: String? = null,
    val tvMazeId: String? = null,
    val aniListId: String? = null,
    val youtubeId: String? = null,
    val vimeoId: String? = null,
    val archiveId: String? = null,
    val seasonCount: Int? = null,
    val ottOffers: List<OttOffer> = emptyList(),
    val attributionNote: String? = null,
    val animeMetadata: AnimeExtendedMetadata? = null,
    val isHindiDubbed: Boolean = false,
    val audioBadge: String = "Original Audio",
    val originalLanguage: String = "",
    val spokenLanguages: List<String> = emptyList(),
    val sourceProviderId: String = "",
    val sourceProviderName: String = "",
    val sourcePostUrl: String = "",
    val sourceRepoType: String = "",
    val detectedQualityTag: String = ""
) {
    val isFromVegaProvider: Boolean
        get() = sourceProviderId.isNotBlank() && sourcePostUrl.isNotBlank()
    /**
     * Strict Nxsha provider ID resolution:
     * Only TMDb numeric IDs or IMDb (`tt...`) IDs are valid for Nxsha Embed API:
     *   https://nxsha.space/embed/movie/{ID}
     *   https://nxsha.space/embed/tv/{ID}/{SEASON}/{EPISODE}
     * Never misinterpret aniListId or tvMazeId as a TMDb/IMDb ID.
     */
    val nxshaContentId: String?
        get() {
            val cleanTmdb = tmdbId?.trim()?.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
            if (cleanTmdb != null) return cleanTmdb
            val cleanImdb = imdbId?.trim()?.takeIf { it.startsWith("tt") && it.length > 3 }
            if (cleanImdb != null) return cleanImdb
            val idTrim = id.trim()
            return when {
                idTrim.startsWith("tt") && idTrim.length > 3 -> idTrim
                idTrim.startsWith("tmdb_") -> idTrim.removePrefix("tmdb_").takeIf { it.isNotBlank() && it.all(Char::isDigit) }
                idTrim.isNotBlank() && idTrim.all(Char::isDigit) -> idTrim
                else -> null
            }
        }

    val resolvedExternalId: String
        get() = nxshaContentId ?: id

    val hasNxshaPlayableId: Boolean
        get() = !nxshaContentId.isNullOrBlank()

    val mediaKey: String
        get() {
            val cleanId = resolvedExternalId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            return "${mediaType.wireValue}_$cleanId".take(120)
        }

    val formattedRating: String
        get() = String.format(java.util.Locale.US, "%.1f", rating.coerceIn(0.0, 10.0))

    val subtitleMeta: String
        get() = buildString {
            append(mediaType.displayLabel)
            if (releaseYear.isNotBlank()) {
                append(" · ")
                append(releaseYear)
            }
        }
}

data class EpisodeItem(
    val id: String,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val title: String,
    val overview: String,
    val stillUrl: String,
    val runtimeMinutes: Int?,
    val airDate: String,
    val streamUrl: String? = null
) {
    val codeLabel: String
        get() = "S${seasonNumber} E${episodeNumber}"
}

data class SeasonInfo(
    val seasonNumber: Int,
    val name: String,
    val episodes: List<EpisodeItem>
)

data class CastMember(
    val name: String,
    val role: String,
    val photoUrl: String?
)

data class MediaDetails(
    val item: MediaItem,
    val cast: List<CastMember> = emptyList(),
    val seasons: List<SeasonInfo> = emptyList(),
    val similar: List<MediaItem> = emptyList(),
    val trailerUrl: String? = null,
    val ottOffers: List<OttOffer> = item.ottOffers,
    val attributionNote: String? = item.attributionNote,
    val animeMetadata: AnimeExtendedMetadata? = item.animeMetadata
)

data class MediaCategory(
    val id: String,
    val title: String,
    val subtitle: String,
    val tmdbGenreId: Int,
    val searchTerm: String
)

enum class StreamProviderType {
    WEB_EMBED,
    ADAPTIVE_HLS,
    DIRECT_MP4
}

data class PlaybackServer(
    val id: String,
    val name: String,
    val qualityBadge: String,
    val providerType: StreamProviderType,
    val streamUrl: String,
    val providerGroup: String = "Auto",
    val upstreamGroup: String = "independent",
    val repoId: String = "nxsha",
    val audioPriorityLabel: String = "",
    val resolutionLabel: String = "",
    val supportedLanguages: List<String> = emptyList(),
    val supportedSubtitles: List<String> = emptyList(),
    val availableQualities: List<String> = emptyList(),
    val subtitleUrl: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val isAuthorized: Boolean = true,
    val statusNote: String? = null,
    val isPrimaryMirror: Boolean = true,
    val supportsDownload: Boolean = false
)

enum class ServerHealthStatus {
    PROBING,
    ONLINE,
    SLOW,
    OFFLINE
}

data class ServerProbeResult(
    val serverId: String,
    val repoId: String,
    val serverName: String,
    val status: ServerHealthStatus,
    val latencyMs: Long = -1L,
    val httpCode: Int = 0,
    val checkedAtMs: Long = System.currentTimeMillis()
)

data class StreamDiagnosticsSnapshot(
    val activeServerName: String,
    val activeRepoName: String,
    val activeServerLatencyMs: Long = -1L,
    val requestedAudioTrack: String = "Hindi",
    val detectedAudioTrack: String = "Hindi",
    val requestedResolution: String = "Auto",
    val detectedResolution: String = "Auto",
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val videoBitrateKbps: Int = 0,
    val onlineServersCount: Int = 0,
    val totalServersCount: Int = 0,
    val failoverCount: Int = 0,
    val statusLabel: String = "Optimizing stream..."
)

data class PlayerLaunchRequest(
    val media: MediaItem,
    val seasonNumber: Int = 0,
    val episodeNumber: Int = 0,
    val episodeTitle: String = "",
    val resumePositionMs: Long = 0L,
    val episodesInSeason: List<EpisodeItem> = emptyList(),
    val initialAudioLang: String? = null,
    val initialResolution: String? = null,
    val preferredRepoId: String? = null
)

enum class RepoSyncStatus {
    IDLE,
    SYNCING,
    SYNCED,
    ERROR
}

data class ProviderEntry(
    val name: String,
    val internalName: String,
    val language: String,
    val tvTypes: List<String>,
    val status: Int,
    val description: String = "",
    val version: Int = 1,
    val repoId: String = ""
) {
    val supportsHindi: Boolean
        get() {
            val l = language.lowercase()
            val n = "$name $internalName $description".lowercase()
            return l == "hi" || l == "in" || l == "multi" || l == "all" || l.isBlank() ||
                n.contains("hindi") || n.contains("bolly") || n.contains("desi") ||
                n.contains("ind") || n.contains("multi")
        }

    val supportsEnglish: Boolean
        get() {
            val l = language.lowercase()
            return l == "en" || l == "multi" || l == "all" || l.isBlank() || supportsHindi
        }
}

data class ProviderHubState(
    val id: String,
    val displayName: String,
    val repoUrl: String,
    val description: String = "",
    val enabled: Boolean = true,
    val syncStatus: RepoSyncStatus = RepoSyncStatus.IDLE,
    val totalProviders: Int = 0,
    val hindiProviders: Int = 0,
    val topProviderNames: List<String> = emptyList(),
    val providers: List<ProviderEntry> = emptyList(),
    val lastSyncedAtMs: Long = 0L,
    val latencyMs: Long = -1L,
    val errorMessage: String? = null
)

data class DownloadOption(
    val resolutionCode: String,
    val resolutionLabel: String,
    val estimatedSizeLabel: String,
    val audioLabel: String,
    val providerRepoId: String,
    val providerRepoName: String,
    val providerServerName: String,
    val downloadUrl: String,
    val isDirectFile: Boolean,
    val fallbackUrl: String = "",
    val mimeType: String = "video/mp4",
    val isAuthorizedDirect: Boolean = isDirectFile,
    val isNxshaInPlayerDownload: Boolean = false,
    val headers: Map<String, String> = emptyMap()
)

enum class DownloadState {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED,
    EXTERNAL_LINK;

    companion object {
        fun fromWire(value: String?): DownloadState =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: EXTERNAL_LINK
    }
}

data class DownloadRecord(
    val id: String,
    val mediaKey: String,
    val mediaId: String,
    val mediaType: String,
    val title: String,
    val posterUrl: String,
    val backdropUrl: String,
    val seasonNumber: Int = 0,
    val episodeNumber: Int = 0,
    val episodeTitle: String = "",
    val resolution: String = "480p",
    val audioLabel: String = "Original Audio",
    val providerName: String = "Nxsha",
    val downloadUrl: String = "",
    val fallbackUrl: String = "",
    val isDirectFile: Boolean = false,
    val downloadManagerId: Long = -1L,
    val state: DownloadState = DownloadState.EXTERNAL_LINK,
    val progressPercent: Int = 0,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long = -1L,
    val localFilePath: String = "",
    val estimatedSizeLabel: String = "",
    val errorMessage: String? = null,
    val statusLabel: String = "Ready",
    val createdAtMs: Long = System.currentTimeMillis(),
    val storageTarget: DownloadStorageTarget = DownloadStorageTarget.APP_PRIVATE,
    val isThrottledForPlayback: Boolean = false
) {
    val formattedFileSize: String
        get() = when {
            totalBytes > 0L && downloadedBytes > 0L && state != DownloadState.COMPLETED ->
                "${formatBytes(downloadedBytes)} / ${formatBytes(totalBytes)}"
            totalBytes > 0L -> formatBytes(totalBytes)
            downloadedBytes > 0L -> formatBytes(downloadedBytes)
            estimatedSizeLabel.isNotBlank() -> estimatedSizeLabel
            else -> ""
        }

    val formattedSpeed: String
        get() = when {
            speedBytesPerSec >= 1_048_576L ->
                String.format(java.util.Locale.US, "%.1f MB/s", speedBytesPerSec / 1_048_576.0)
            speedBytesPerSec >= 1_024L ->
                String.format(java.util.Locale.US, "%d KB/s", speedBytesPerSec / 1_024L)
            else -> ""
        }

    val formattedEta: String
        get() = when {
            etaSeconds <= 0L -> ""
            etaSeconds < 60L -> "${etaSeconds}s left"
            etaSeconds < 3600L -> "${etaSeconds / 60L}m ${etaSeconds % 60L}s left"
            else -> "${etaSeconds / 3600L}h ${(etaSeconds % 3600L) / 60L}m left"
        }

    companion object {
        fun formatBytes(bytes: Long): String {
            if (bytes <= 0L) return "0 MB"
            val gb = bytes / (1024.0 * 1024.0 * 1024.0)
            if (gb >= 1.0) return String.format(java.util.Locale.US, "%.2f GB", gb)
            val mb = bytes / (1024.0 * 1024.0)
            if (mb >= 1.0) return String.format(java.util.Locale.US, "%.1f MB", mb)
            return "${(bytes / 1024L).coerceAtLeast(1L)} KB"
        }
    }
}

@Keep
@IgnoreExtraProperties
data class WatchlistItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val mediaId: String = "",
    val mediaType: String = "movie",
    val title: String = "",
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val rating: Double = 0.0,
    val releaseYear: String = "",
    val genres: List<String> = emptyList(),
    val overview: String = "",
    val audioBadge: String = "",
    val originalLanguage: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toMediaItem(): MediaItem {
        val resolved = AudioLanguageResolver.resolve(
            rawLanguage = originalLanguage.ifBlank { null },
            rawCountry = null,
            genres = genres,
            hasImdbId = mediaId.startsWith("tt"),
            rating = rating,
            title = title,
            description = overview
        )
        return MediaItem(
            id = mediaId,
            imdbId = mediaId.takeIf { it.startsWith("tt") },
            mediaType = MediaType.fromWire(mediaType),
            title = title,
            overview = overview,
            posterUrl = posterUrl,
            backdropUrl = backdropUrl,
            rating = rating,
            releaseYear = releaseYear,
            genres = genres,
            isHindiDubbed = resolved.isHindiDubbed,
            audioBadge = audioBadge.ifBlank { resolved.audioBadge },
            originalLanguage = originalLanguage.ifBlank { resolved.originalLanguage }
        )
    }
}

@Keep
@IgnoreExtraProperties
data class WatchHistoryItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val mediaId: String = "",
    val mediaType: String = "movie",
    val title: String = "",
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val releaseYear: String = "",
    val rating: Double = 0.0,
    val seasonNumber: Int = 0,
    val episodeNumber: Int = 0,
    val episodeTitle: String = "",
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val completed: Boolean = false,
    val serverName: String = "",
    val audioBadge: String = "",
    val originalLanguage: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

    val remainingMinutes: Int
        get() = ((durationMs - positionMs).coerceAtLeast(0L) / 60_000L).toInt()

    fun toMediaItem(): MediaItem {
        val resolved = AudioLanguageResolver.resolve(
            rawLanguage = originalLanguage.ifBlank { null },
            rawCountry = null,
            hasImdbId = mediaId.startsWith("tt"),
            rating = rating,
            title = title
        )
        return MediaItem(
            id = mediaId,
            imdbId = mediaId.takeIf { it.startsWith("tt") },
            mediaType = MediaType.fromWire(mediaType),
            title = title,
            overview = "",
            posterUrl = posterUrl,
            backdropUrl = backdropUrl,
            rating = rating,
            releaseYear = releaseYear,
            isHindiDubbed = resolved.isHindiDubbed,
            audioBadge = audioBadge.ifBlank { resolved.audioBadge },
            originalLanguage = originalLanguage.ifBlank { resolved.originalLanguage }
        )
    }
}

@Keep
sealed interface AuthSession {
    @Keep
    data object Checking : AuthSession
    @Keep
    data object SignedOut : AuthSession
    @Keep
    data object Guest : AuthSession
    @Keep
    data class GoogleUser(
        val uid: String,
        val displayName: String,
        val email: String,
        val photoUrl: String?
    ) : AuthSession
}

data class UserPreferences(
    val autoPlayNextEpisode: Boolean = true,
    val autoAudioSelectionEnabled: Boolean = true,
    val preferredAudioLanguage: String = "hi",
    val fallbackAudioLanguage: String = "en",
    val preferredSubtitleLanguage: String = "en",
    val preferredStreamQuality: String = "480p",
    val dataSaverEnabled: Boolean = false,
    val preferredMaxQuality: String = "1080p",
    val autoSourceSelection: Boolean = true,
    val autoProviderFallback: Boolean = true,
    val preferredServerPriority: String = "auto_hindi_first",
    val pipEnabledByDefault: Boolean = true,
    val guestAvatarId: String = "cyber_fox",
    val guestModeEnabled: Boolean = false,
    val downloadStorageTarget: DownloadStorageTarget = DownloadStorageTarget.APP_PRIVATE,
    val watchmodeEnabled: Boolean = false,
    val preferredProvider: String = "nxsha",
    val preferredNxshaServer: String = "",
    val nxshaOneServerOnly: Boolean = false,
    val nxshaDisableDownloadButton: Boolean = true,
    val nxshaDisableAppAd: Boolean = true,
    val subtitlesDefaultEnabled: Boolean = true,
    val darkThemeMode: String = "dark",
    val preferredPlaybackSpeed: Float = 1.0f,
    val maxConcurrentDownloads: Int = 2,
    val recentSearches: List<String> = emptyList(),
    val recentSearchedItems: List<MediaItem> = emptyList()
)

@Keep
@IgnoreExtraProperties
data class CloudProviderSettings(
    @DocumentId val id: String = "",
    val userId: String = "",
    val vegaMasterEnabled: Boolean = false,
    val vegaExpandEnabled: Boolean = false,
    val enabledStreamingIds: List<String> = emptyList(),
    val enabledDownloadingIds: List<String> = emptyList(),
    val customBaseUrlsJson: String = "",
    val repositoriesJson: String = "",
    val preferredNxshaServer: String = "",
    val preferredAudioLanguage: String = "hi",
    val preferredStreamQuality: String = "480p",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
sealed interface UiState<out T> {
    @Keep
    data object Loading : UiState<Nothing>
    @Keep
    data class Success<T>(val data: T) : UiState<T>
    @Keep
    data class Error(val message: String) : UiState<Nothing>
}
