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

data class ResolvedAudioMetadata(
    val originalLanguage: String,
    val audioBadge: String,
    val isHindiDubbed: Boolean,
    val spokenLanguages: List<String> = emptyList()
)

/**
 * Resolves truthful poster audio/origin language labels from verified metadata.
 * Never fabricates a Hindi track label for non-Hindi titles based on rating.
 */
object AudioLanguageResolver {

    private val VERIFIED_HINDI_NATIVE_TITLES = setOf(
        "jawan", "pathaan", "sholay", "3 idiots", "mirzapur", "panchayat",
        "sacred games", "the family man", "farzi", "gullak", "kota factory",
        "asur", "paatal lok", "scam 1992", "special ops", "criminal justice",
        "bandish bandits", "aspirants", "delhi crime", "ashram", "aashram",
        "dangal", "pk", "bajrangi bhaijaan", "sultan", "war", "tiger 3",
        "ek tha tiger", "tiger zinda hai", "stree", "stree 2", "bhediya",
        "munjya", "animal", "kabir singh", "gadar", "gadar 2", "drishyam",
        "drishyam 2", "andhadhun", "gangs of wasseypur", "lagaan", "swades",
        "chak de! india", "chak de india", "dilwale dulhania le jayenge",
        "kabhi khushi kabhie gham", "kuch kuch hota hai", "kal ho naa ho",
        "my name is khan", "don", "don 2", "zindagi na milegi dobara",
        "dil chahta hai", "rang de basanti", "taare zameen par", "barfi!",
        "barfi", "queen", "kahaani", "tumbbad", "uri: the surgical strike",
        "uri the surgical strike", "shershaah", "sardar udham", "12th fail",
        "laapataa ladies", "rockstar", "tamasha", "yeh jawaani hai deewani",
        "sanju", "padmaavat", "bajirao mastani", "ram-leela", "gangubai kathiawadi",
        "heeramandi", "brahmastra", "bhool bhulaiyaa", "bhool bhulaiyaa 2",
        "bhool bhulaiyaa 3", "hera pheri", "phir hera pheri", "welcome",
        "singham", "simmba", "sooryavanshi", "golmaal", "dhoom", "dhoom 2",
        "dhoom 3", "krish", "krrish", "krrish 3", "koi... mil gaya",
        "bhaag milkha bhaag", "mary kom", "ms dhoni", "m.s. dhoni: the untold story",
        "chhichhore", "super 30", "kesari", "toilet: ek prem katha", "pad man",
        "airlift", "special 26", "baby", "omg", "omg 2", "pk", "raazi",
        "gully boy", "article 15", "badhaai ho", "bala", "dream girl",
        "ludo", "mimi", " Sardar Udham", "kill", "fighter", "dunki", "salaar",
        "omg", "made in heaven", "bambai meri jaan", "guns & gulabs",
        "the railway men", "kohrra", "cat", "jubilee", "Dahaad", "farzi",
        "taaza khabar", "campus diaries", "flames", "hostel daze", "pitchers",
        "tvf pitchers", "permanent roommates", "tripling", " Yeh Meri Family",
        "breathe", "inside edge", "four more shots please", "bandaa",
        "hai jawani toh ishq hona hai"
    )

    private val VERIFIED_PAN_INDIA_HINDI_DUB_ORIGINS = mapOf(
        "rrr" to "Telugu",
        "baahubali" to "Telugu",
        "baahubali: the beginning" to "Telugu",
        "baahubali 2: the conclusion" to "Telugu",
        "baahubali 2" to "Telugu",
        "pushpa: the rise" to "Telugu",
        "pushpa" to "Telugu",
        "pushpa 2" to "Telugu",
        "pushpa: the rule" to "Telugu",
        "kalki 2898 ad" to "Telugu",
        "salaar: part 1 - ceasefire" to "Telugu",
        "hanu-man" to "Telugu",
        "hanuman" to "Telugu",
        "karthikeya 2" to "Telugu",
        "sita ramam" to "Telugu",
        "major" to "Telugu",
        "eega" to "Telugu",
        "magadheera" to "Telugu",
        "saaho" to "Telugu",
        "radhe shyam" to "Telugu",
        "adipurush" to "Hindi",
        "devara" to "Telugu",
        "kgf" to "Kannada",
        "k.g.f: chapter 1" to "Kannada",
        "k.g.f: chapter 2" to "Kannada",
        "kgf chapter 1" to "Kannada",
        "kgf chapter 2" to "Kannada",
        "kantara" to "Kannada",
        "777 charlie" to "Kannada",
        "vikrant rona" to "Kannada",
        "vikram" to "Tamil",
        "leo" to "Tamil",
        "jailer" to "Tamil",
        "master" to "Tamil",
        "kaithi" to "Tamil",
        "ponniyin selvan" to "Tamil",
        "ponniyin selvan: part i" to "Tamil",
        "ponniyin selvan: part ii" to "Tamil",
        "2.0" to "Tamil",
        "enthiran" to "Tamil",
        "sivaji" to "Tamil",
        "indian 2" to "Tamil",
        "goat" to "Tamil",
        "the greatest of all time" to "Tamil",
        "mersal" to "Tamil",
        "bigil" to "Tamil",
        "thuppakki" to "Tamil",
        "ghajini" to "Hindi",
        "manjummel boys" to "Malayalam",
        "2018" to "Malayalam",
        "premam" to "Malayalam",
        "bangalore days" to "Malayalam",
        "lucifer" to "Malayalam",
        "kurup" to "Malayalam",
        "minnal murali" to "Malayalam",
        "aavesham" to "Malayalam",
        "bramayugam" to "Malayalam"
    )

    private val VERIFIED_ANIME_TITLES = setOf(
        "attack on titan", "shingeki no kyojin", "naruto", "naruto: shippuden",
        "naruto shippuden", "one piece", "demon slayer", "kimetsu no yaiba",
        "demon slayer: kimetsu no yaiba", "jujutsu kaisen", "death note",
        "dragon ball", "dragon ball z", "dragon ball super", "bleach",
        "hunter x hunter", "fullmetal alchemist", "fullmetal alchemist: brotherhood",
        "my hero academia", "boku no hero academia", "chainsaw man",
        "solo leveling", "tokyo ghoul", "tokyo revengers", "vinland saga",
        "cowboy bebop", "neon genesis evangelion", "steins;gate", "code geass",
        "one punch man", "one-punch man", "mob psycho 100", "spy x family",
        "frieren", "frieren: beyond journey's end", "black clover", "fairy tail",
        "blue lock", "haikyu!!", "haikyuu", "kuroko's basketball", "Slam Dunk",
        "monster", "berserk", "parasyte", "erased", "your lie in april",
        "violet evergarden", "cyberpunk: edgerunners", "devilman crybaby",
        "Lookism", "baki", "kengan ashura", "record of ragnarok",
        "spirited away", "your name", "your name.", "kimi no na wa",
        "princess mononoke", "howl's moving castle", "my neighbor totoro",
        "grave of the fireflies", "akira", "weathering with you", "suzume",
        "a silent voice", "koe no katachi", "ghost in the shell", "paprika",
        "perfect blue", "the boy and the heron", "ponyo", "kikis delivery service",
        "kiki's delivery service", "castle in the sky", "nausicaa", "boruto",
        "pokemon", "pokémon", "digimon", "sailor moon", "inuyasha", "yu yu hakusho",
        "gintama", "jojo's bizarre adventure", "dr. stone", "fire force",
        "the promised neverland", "assassination classroom", "overlord",
        "re:zero", "sword art online", "no game no life", "Made in Abyss",
        "mushoku tensei", "dandadan", "kaiju no. 8", "hell's paradise"
    )

    private val VERIFIED_HINDI_DUB_HOLLYWOOD_KEYWORDS = listOf(
        "avengers", "spider-man", "spider man", "iron man", "captain america",
        "thor", "black panther", "doctor strange", "guardians of the galaxy",
        "deadpool", "logan", "x-men", "venom", "batman", "the dark knight",
        "joker", "aquaman", "justice league", "man of steel", "wonder woman",
        "inception", "interstellar", "tenet", "dunkirk", "avatar",
        "titanic", "jurassic", "fast & furious", "furious 7", "fast x",
        "hobbs & shaw", "mission: impossible", "john wick", "the matrix",
        "harry potter", "lord of the rings", "the hobbit", "pirates of the caribbean",
        "transformers", "godzilla", "kong", "dune", "mad max", "gladiator",
        "jumanji", "uncharted", "extraction", "red notice", "the gray man",
        "stranger things", "money heist", "la casa de papel", "squid game",
        "wednesday", "the witcher", "the boys", "house of the dragon",
        "game of thrones", "THE LORD OF THE RINGS: THE RINGS OF POWER",
        "loki", "wandavision", "moon knight", "daredevil", "peaky blinders",
        "breaking bad", "narcos", "dark", "all of us are dead", "alice in borderland"
    )

    fun normalizeLanguageToken(rawToken: String?): String? {
        val clean = rawToken.orEmpty().trim().lowercase()
            .substringBefore("-")
            .substringBefore("_")
            .trim()
        if (clean.isBlank() || clean == "und" || clean == "unknown" || clean == "null") return null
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
        hasImdbId: Boolean = true,
        rating: Double = 0.0,
        title: String? = null,
        description: String? = null,
        isHindiCatalogContext: Boolean = false,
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

        val titleClean = title.orEmpty().trim().lowercase()
        val titleBase = titleClean.substringBefore(" (").substringBefore(" -").trim()
        val descLower = description.orEmpty().lowercase()

        val isKnownAnimeTitle = titleClean in VERIFIED_ANIME_TITLES ||
            titleBase in VERIFIED_ANIME_TITLES ||
            VERIFIED_ANIME_TITLES.any { anime ->
                anime.length >= 6 && (titleClean.startsWith("$anime:") || titleClean.startsWith("$anime "))
            }
        val isAnime = isAnimeCatalogContext ||
            genres.any { it.equals("Anime", ignoreCase = true) } ||
            isKnownAnimeTitle

        val panIndiaOrigin = VERIFIED_PAN_INDIA_HINDI_DUB_ORIGINS[titleClean]
            ?: VERIFIED_PAN_INDIA_HINDI_DUB_ORIGINS[titleBase]
            ?: VERIFIED_PAN_INDIA_HINDI_DUB_ORIGINS.entries.firstOrNull { (k, _) ->
                k.length >= 5 && (titleClean.startsWith("$k:") || titleClean.startsWith("$k "))
            }?.value

        val isKnownHindiNative = titleClean in VERIFIED_HINDI_NATIVE_TITLES ||
            titleBase in VERIFIED_HINDI_NATIVE_TITLES ||
            VERIFIED_HINDI_NATIVE_TITLES.any { h ->
                h.length >= 6 && (titleClean.startsWith("$h:") || titleClean.startsWith("$h "))
            }

        val hasIndianScriptOrKeyword = descLower.contains("bollywood") ||
            descLower.contains("hindi") ||
            descLower.contains("mumbai") ||
            titleClean.contains("(hindi)") ||
            titleClean.contains("[hindi]") ||
            titleClean.contains("hindi dubbed")

        val isIndianCountry = countryList.any { it == "in" || it == "ind" || it.contains("india") }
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
            "Hindi" in langTokens -> "Hindi"
            panIndiaOrigin != null -> panIndiaOrigin
            isKnownHindiNative -> "Hindi"
            firstLang != null && firstLang != "English" -> firstLang
            isKoreanCountry -> "Korean"
            isJapaneseCountry || isAnime -> "Japanese"
            isSpanishCountry -> "Spanish"
            isFrenchCountry -> "French"
            isGermanCountry -> "German"
            isTurkishCountry -> "Turkish"
            isItalianCountry -> "Italian"
            isPortugueseCountry -> "Portuguese"
            isChineseCountry -> "Chinese"
            isIndianCountry || isHindiCatalogContext || hasIndianScriptOrKeyword -> "Hindi"
            firstLang != null -> firstLang
            else -> "English"
        }

        val isMajorHindiDubBlockbuster = titleClean.isNotBlank() &&
            VERIFIED_HINDI_DUB_HOLLYWOOD_KEYWORDS.any { kw ->
                titleClean.contains(kw, ignoreCase = true)
            }

        val hasVerifiedHindi = detectedOrigin == "Hindi" ||
            "Hindi" in allVerifiedLangs ||
            panIndiaOrigin != null ||
            isKnownHindiNative ||
            isHindiCatalogContext ||
            hasIndianScriptOrKeyword ||
            isMajorHindiDubBlockbuster

        val finalSpoken = buildList {
            if (hasVerifiedHindi) add("Hindi")
            add(detectedOrigin)
            allVerifiedLangs.forEach { add(it) }
        }.distinct()

        val badge = when {
            detectedOrigin == "Hindi" -> "HINDI"
            hasVerifiedHindi && detectedOrigin == "English" -> "HINDI · ENG"
            hasVerifiedHindi -> "HINDI · ${detectedOrigin.take(3).uppercase()}"
            detectedOrigin == "English" -> "ENG"
            else -> detectedOrigin.uppercase()
        }

        return ResolvedAudioMetadata(
            originalLanguage = detectedOrigin,
            audioBadge = badge,
            isHindiDubbed = hasVerifiedHindi,
            spokenLanguages = finalSpoken
        )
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
    val audioBadge: String = "ENG",
    val originalLanguage: String = "English",
    val spokenLanguages: List<String> = emptyList(),
    val contentApiSubjectId: String? = null,
    val contentApiDetailPath: String? = null,
    val contentApiDubs: List<Pair<String, String>> = emptyList(),
    val contentApiHasResource: Boolean? = null
) {
    /**
     * Strict provider ID isolation:
     * Only IMDb (tt...) or verified TMDB numeric IDs can represent cross-provider TMDB/Nxsha IDs.
     * Never misinterpret aniListId or tvMazeId as a TMDB ID.
     */
    val resolvedExternalId: String
        get() = imdbId?.takeIf { it.isNotBlank() }
            ?: tmdbId?.takeIf { it.isNotBlank() }
            ?: id

    val hasNxshaPlayableId: Boolean
        get() = !imdbId.isNullOrBlank() || !tmdbId.isNullOrBlank()

    val hasContentApiPlayable: Boolean
        get() = !contentApiSubjectId.isNullOrBlank() && contentApiHasResource != false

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
    val audioPriorityLabel: String = "Hindi",
    val resolutionLabel: String = "480p",
    val supportedLanguages: List<String> = listOf("Hindi", "English"),
    val supportedSubtitles: List<String> = listOf("hi", "en"),
    val availableQualities: List<String> = listOf("480p", "720p", "1080p"),
    val subtitleUrl: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val isAuthorized: Boolean = true,
    val statusNote: String? = null,
    val isPrimaryMirror: Boolean = true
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
    val isAuthorizedDirect: Boolean = isDirectFile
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
    val audioLabel: String = "Hindi",
    val providerName: String = "LUMTV",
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
    val preferredAudioLanguage: String = "hi",
    val fallbackAudioLanguage: String = "en",
    val preferredStreamQuality: String = "Auto",
    val dataSaverEnabled: Boolean = true,
    val preferredMaxQuality: String = "480p",
    val autoSourceSelection: Boolean = true,
    val autoProviderFallback: Boolean = true,
    val preferredServerPriority: String = "auto_hindi_first",
    val pipEnabledByDefault: Boolean = true,
    val guestAvatarId: String = "cyber_fox",
    val guestModeEnabled: Boolean = false,
    val downloadStorageTarget: DownloadStorageTarget = DownloadStorageTarget.APP_PRIVATE,
    val watchmodeEnabled: Boolean = false,
    val preferredProvider: String = "nxsha",
    val subtitlesDefaultEnabled: Boolean = false,
    val darkThemeMode: String = "dark",
    val recentSearches: List<String> = emptyList(),
    val recentSearchedItems: List<MediaItem> = emptyList()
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
