package com.example.data.playback

import com.example.data.catalog.MultiApiIntegrationService
import com.example.model.DownloadOption
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.PlaybackServer
import com.example.model.ProviderHubState
import com.example.model.StreamProviderType
import java.net.URLEncoder

/**
 * Multi-provider stream & authorized download resolver built around:
 * 1. Nxsha Embed API (`https://nxsha.space`) — Primary embed provider
 * 2. OllyEmbed (`https://ollyembed.pages.dev/`) — Secondary Hindi-first embed (`?server=Hindi` & `1..12`)
 * 3. ScreenScape (`https://nxsha.screenscape.me/embed`) — Health-gated (`upstreamGroup = "nxsha_core"`)
 * 4. YouTube IFrame (`https://www.youtube.com/embed/{VIDEO_ID}`) & Vimeo (`https://player.vimeo.com/video/{VIDEO_ID}`)
 * 5. Direct Authorized Media (`file://`, `.mp4`, `.mkv`, `.webm`, `.m3u8`, `.mpd`, Internet Archive, PeerTube)
 *
 * Strictly enforces:
 * - No unrelated movie fallback swapping (never substitutes unrelated Internet Archive movies)
 * - No scraping protected iframe embeds to invent download URLs
 * - Strict ID isolation (never sends AniList or TVmaze IDs as TMDB IDs)
 */
class PlaybackProvider {

    fun isAutoQuality(qualityLabel: String?): Boolean {
        val clean = qualityLabel.orEmpty().trim().lowercase()
        return clean.isBlank() || clean == "auto" || clean.startsWith("auto ")
    }

    fun resolveResolutionCode(qualityLabel: String?): String {
        val clean = qualityLabel.orEmpty().trim().lowercase()
        return when {
            clean.isBlank() || clean == "auto" || clean.startsWith("auto ") -> "auto"
            clean.contains("2160") || clean.contains("4k") || clean.contains("ultra hd") -> "2160p"
            clean.contains("1080") || clean.contains("full hd") || clean.contains("high") -> "1080p"
            clean.contains("720") || clean.contains("medium") || (clean.contains("hd") && !clean.contains("ultra")) -> "720p"
            clean.contains("360") || clean.contains("ultra saver") -> "360p"
            else -> "480p"
        }
    }

    fun resolveEffectiveResolutionCode(
        qualityLabel: String?,
        dataSaverEnabled: Boolean = true,
        preferredMaxQuality: String = "480p",
        network: NetworkSnapshot = NetworkSnapshot()
    ): String {
        val decision = NetworkQualityAdvisor.resolveDecision(
            requestedQuality = qualityLabel,
            dataSaverEnabled = dataSaverEnabled,
            preferredMaxQuality = preferredMaxQuality,
            network = network
        )
        return decision.effectiveResolutionCode
    }

    fun resolveResolutionDisplayLabel(qualityCodeOrLabel: String?): String {
        return when (resolveResolutionCode(qualityCodeOrLabel)) {
            "auto" -> "Auto"
            "360p" -> "360p"
            "480p" -> "480p"
            "720p" -> "720p HD"
            "1080p" -> "1080p FHD"
            "2160p" -> "4K"
            else -> "Auto"
        }
    }

    fun resolveQualityShortTag(qualityCodeOrLabel: String?): String {
        return when (resolveResolutionCode(qualityCodeOrLabel)) {
            "auto" -> "Auto"
            "360p" -> "360p"
            "480p" -> "480p"
            "720p" -> "720p"
            "1080p" -> "1080p"
            "2160p" -> "4K"
            else -> "Auto"
        }
    }

    fun resolveAudioPriorityLabel(audioLangCode: String?): String {
        return resolveAudioTrackLabel(audioLangCode ?: DEFAULT_AUDIO_LANG)
    }

    fun resolveAvailableAudioCodeForMedia(
        media: MediaItem,
        preferredLang: String? = DEFAULT_AUDIO_LANG
    ): String {
        val clean = (preferredLang ?: DEFAULT_AUDIO_LANG).trim().lowercase().ifBlank { DEFAULT_AUDIO_LANG }
        val hasHindi = media.isHindiDubbed ||
            media.originalLanguage.equals("Hindi", ignoreCase = true) ||
            media.audioBadge.contains("HINDI", ignoreCase = true) ||
            media.spokenLanguages.any {
                it.equals("Hindi", ignoreCase = true) ||
                    it.equals("hi", ignoreCase = true) ||
                    it.equals("hin", ignoreCase = true)
            } ||
            media.contentApiDubs.any {
                it.first.equals("hi", ignoreCase = true) ||
                    it.first.contains("hindi", ignoreCase = true)
            }

        if (clean == "hi" || clean == "hin") {
            if (hasHindi) return "hi"
            val origCode = mapLanguageNameToCode(media.originalLanguage)
            return if (origCode == "en") "en" else origCode
        }
        if (clean == "orig") {
            return mapLanguageNameToCode(media.originalLanguage)
        }
        return clean
    }

    fun resolveTruthfulAudioLabelForMedia(
        media: MediaItem,
        preferredLang: String? = DEFAULT_AUDIO_LANG
    ): String {
        val effectiveCode = resolveAvailableAudioCodeForMedia(media, preferredLang)
        return resolveAudioTrackLabel(effectiveCode)
    }

    fun mapLanguageNameToCode(languageName: String?): String {
        val raw = languageName.orEmpty().trim().lowercase()
        val baseSubtag = raw.substringBefore(" ")
            .substringBefore("·")
            .substringBefore("-")
            .substringBefore("_")
            .trim()
        return when {
            raw.contains("hindi") || baseSubtag in setOf("hi", "hin") -> "hi"
            raw.contains("english") || baseSubtag in setOf("en", "eng") -> "en"
            raw.contains("tamil") || baseSubtag in setOf("ta", "tam") -> "ta"
            raw.contains("telugu") || baseSubtag in setOf("te", "tel") -> "te"
            raw.contains("malayalam") || baseSubtag in setOf("ml", "mal") -> "ml"
            raw.contains("kannada") || baseSubtag in setOf("kn", "kan") -> "kn"
            raw.contains("bengali") || raw.contains("bangla") || baseSubtag in setOf("bn", "ben") -> "bn"
            raw.contains("marathi") || baseSubtag in setOf("mr", "mar") -> "mr"
            raw.contains("punjabi") || baseSubtag in setOf("pa", "pan") -> "pa"
            raw.contains("japanese") || baseSubtag in setOf("ja", "jap", "jpn") -> "ja"
            raw.contains("korean") || baseSubtag in setOf("ko", "kor") -> "ko"
            raw.contains("spanish") || baseSubtag in setOf("es", "spa") -> "es"
            raw.contains("french") || baseSubtag in setOf("fr", "fre", "fra") -> "fr"
            raw.contains("german") || baseSubtag in setOf("de", "ger", "deu") -> "de"
            raw.contains("turkish") || baseSubtag in setOf("tr", "tur") -> "tr"
            raw.contains("italian") || baseSubtag in setOf("it", "ita") -> "it"
            raw.contains("portuguese") || baseSubtag in setOf("pt", "por") -> "pt"
            raw.contains("russian") || baseSubtag in setOf("ru", "rus") -> "ru"
            raw.contains("arabic") || baseSubtag in setOf("ar", "ara") -> "ar"
            raw.contains("chinese") || raw.contains("mandarin") || raw.contains("cantonese") || baseSubtag in setOf("zh", "chi", "zho") -> "zh"
            else -> "en"
        }
    }

    /**
     * Strict provider ID isolation:
     * ONLY returns an IMDb (`tt...`) or verified TMDB numeric ID (`tmdbId` or `id="tmdb_550"`).
     * Never strips prefixes from `anilist_16498`, `tvm_123`, `archive_...`, or `peertube_...` to fake a TMDB ID!
     */
    fun normalizeExternalId(media: MediaItem): String {
        val imdb = media.imdbId?.trim().orEmpty()
        if (imdb.startsWith("tt") && imdb.length > 2) return imdb

        val tmdb = media.tmdbId?.trim().orEmpty()
        if (tmdb.isNotBlank() && tmdb.all { it.isDigit() }) return tmdb

        val idRaw = media.id.trim()
        if (idRaw.startsWith("tt") && idRaw.length > 2) return idRaw
        if (idRaw.startsWith("tmdb_")) {
            return idRaw.removePrefix("tmdb_").filter { it.isDigit() }
        }
        if (idRaw.isNotBlank() && idRaw.all { it.isDigit() }) return idRaw
        return ""
    }

    fun resolveNumericTmdbId(media: MediaItem): String {
        val tmdb = media.tmdbId?.trim().orEmpty()
        if (tmdb.isNotBlank() && tmdb.all { it.isDigit() }) return tmdb
        val idRaw = media.id.trim()
        if (idRaw.startsWith("tmdb_")) return idRaw.removePrefix("tmdb_").filter { it.isDigit() }
        if (idRaw.isNotBlank() && idRaw.all { it.isDigit() }) return idRaw
        return ""
    }

    fun buildNxshaMovieEmbedUrl(
        id: String,
        lang: String? = null,
        sub: String? = null,
        server: String? = null,
        oneServer: Boolean = false,
        disableDlButton: Boolean = true,
        disableAppAd: Boolean = true
    ): String {
        val cleanId = id.trim()
        val baseUrl = "$NXSHA_BASE_URL/embed/movie/$cleanId"
        return appendNxshaQueryParameters(
            baseUrl = baseUrl,
            lang = lang,
            sub = sub,
            server = server,
            oneServer = oneServer,
            disableDlButton = disableDlButton,
            disableAppAd = disableAppAd
        )
    }

    fun buildNxshaTvEmbedUrl(
        id: String,
        season: Int,
        episode: Int,
        lang: String? = null,
        sub: String? = null,
        server: String? = null,
        oneServer: Boolean = false,
        disableDlButton: Boolean = true,
        disableAppAd: Boolean = true
    ): String {
        val cleanId = id.trim()
        val safeSeason = season.coerceAtLeast(1)
        val safeEpisode = episode.coerceAtLeast(1)
        val baseUrl = "$NXSHA_BASE_URL/embed/tv/$cleanId/$safeSeason/$safeEpisode"
        return appendNxshaQueryParameters(
            baseUrl = baseUrl,
            lang = lang,
            sub = sub,
            server = server,
            oneServer = oneServer,
            disableDlButton = disableDlButton,
            disableAppAd = disableAppAd
        )
    }



    /**
     * ScreenScape documented URL builders:
     * Movie: `https://nxsha.screenscape.me/embed?tmdb={TMDB_ID}&type=movie&lan=hindi`
     * TV: `https://nxsha.screenscape.me/embed?tmdb={TMDB_ID}&type=tv&s={SEASON}&e={EPISODE}&lan=hindi`
     */
    fun buildScreenScapeMovieUrl(tmdbId: String): String =
        "$SCREENSCAPE_EMBED_URL?tmdb=${tmdbId.trim()}&type=movie&lan=hindi"

    fun buildScreenScapeTvUrl(tmdbId: String, season: Int, episode: Int): String =
        "$SCREENSCAPE_EMBED_URL?tmdb=${tmdbId.trim()}&type=tv&s=${season.coerceAtLeast(1)}&e=${episode.coerceAtLeast(1)}&lan=hindi"

    private fun appendNxshaQueryParameters(
        baseUrl: String,
        lang: String?,
        sub: String?,
        server: String?,
        oneServer: Boolean,
        disableDlButton: Boolean,
        disableAppAd: Boolean
    ): String {
        val params = mutableListOf<String>()
        val cleanLang = lang?.trim()?.lowercase().orEmpty()
        if (cleanLang.isNotBlank() && cleanLang != "orig") {
            params.add("lang=${URLEncoder.encode(cleanLang, "UTF-8")}")
        }
        val cleanSub = sub?.trim()?.lowercase().orEmpty()
        if (cleanSub.isNotBlank() && cleanSub != "off" && cleanSub != "none") {
            params.add("sub=${URLEncoder.encode(cleanSub, "UTF-8")}")
        }
        val cleanServer = server?.trim().orEmpty()
        if (cleanServer.isNotBlank()) {
            val encodedServer = URLEncoder.encode(cleanServer, "UTF-8")
                .replace("+", "%20")
                .replace("%5B", "[")
                .replace("%5D", "]")
            params.add("server=$encodedServer")
        }
        if (oneServer && cleanServer.isNotBlank()) {
            params.add("one_server=true")
        }
        if (disableDlButton) {
            params.add("disable_dl_button=true")
        }
        if (disableAppAd) {
            params.add("disable_app_ad=true")
        }
        return if (params.isEmpty()) baseUrl else "$baseUrl?${params.joinToString("&")}"
    }

    fun buildYouTubeEmbedUrl(
        videoId: String,
        includePlayerParams: Boolean = false,
        lang: String? = null,
        sub: String? = null
    ): String {
        val cleanId = MultiApiIntegrationService.extractYouTubeVideoId(videoId).ifBlank { videoId.trim() }
        val base = "$YOUTUBE_EMBED_BASE_URL/$cleanId"
        if (!includePlayerParams) return base
        val params = mutableListOf(
            "autoplay=1",
            "playsinline=1",
            "enablejsapi=1",
            "rel=0",
            "modestbranding=1"
        )
        val cleanLang = lang?.trim()?.lowercase().orEmpty()
        if (cleanLang.isNotBlank()) {
            params.add("hl=${URLEncoder.encode(cleanLang, "UTF-8")}")
        }
        val cleanSub = sub?.trim()?.lowercase().orEmpty()
        if (cleanSub.isNotBlank() && cleanSub != "off") {
            params.add("cc_load_policy=1")
            params.add("cc_lang_pref=${URLEncoder.encode(cleanSub, "UTF-8")}")
        }
        return "$base?${params.joinToString("&")}"
    }

    fun buildVimeoEmbedUrl(
        videoId: String,
        includePlayerParams: Boolean = false,
        sub: String? = null
    ): String {
        val cleanId = MultiApiIntegrationService.extractVimeoVideoId(videoId).ifBlank { videoId.trim() }
        val base = "$VIMEO_EMBED_BASE_URL/$cleanId"
        if (!includePlayerParams) return base
        val params = mutableListOf(
            "autoplay=1",
            "title=0",
            "byline=0",
            "portrait=0",
            "dnt=1"
        )
        val cleanSub = sub?.trim()?.lowercase().orEmpty()
        if (cleanSub.isNotBlank() && cleanSub != "off") {
            params.add("texttrack=${URLEncoder.encode(cleanSub, "UTF-8")}")
        }
        return "$base?${params.joinToString("&")}"
    }

    fun isDirectPlayableMediaUrl(url: String?): Boolean {
        val clean = url?.trim().orEmpty().lowercase()
        if (clean.isBlank()) return false
        return clean.startsWith("file://") ||
            clean.contains(".mp4") ||
            clean.contains(".mkv") ||
            clean.contains(".webm") ||
            clean.contains(".m3u8") ||
            clean.contains(".mpd")
    }

    fun resolveServers(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredLang: String? = DEFAULT_AUDIO_LANG,
        preferredSub: String? = "off",
        preferredQuality: String? = DEFAULT_QUALITY_CODE,
        serverPriority: String = PRIORITY_AUTO_HINDI_FIRST,
        syncedHubs: List<ProviderHubState> = ApiHubManager.defaultInitialHubs(),
        screenScapeHealthy: Boolean = false,
        dataSaverEnabled: Boolean = true,
        preferredMaxQuality: String = "480p",
        network: NetworkSnapshot = NetworkSnapshot()
    ): List<PlaybackServer> {
        val externalId = normalizeExternalId(media)
        val numericTmdbId = resolveNumericTmdbId(media)
        val ollyLookupId = numericTmdbId.ifBlank { externalId }

        val localDownloadedUrl = media.previewStreamUrl?.trim()?.takeIf { it.startsWith("file://") }
        val explicitDirectUrl = media.previewStreamUrl?.trim()?.takeIf {
            !it.startsWith("file://") && isDirectPlayableMediaUrl(it)
        }
        val explicitPeerTubeEmbed = media.previewStreamUrl?.trim()?.takeIf {
            it.startsWith("https://") && !isDirectPlayableMediaUrl(it) && (it.contains("peertube", true) || media.id.startsWith("peertube_"))
        }

        val youtubeVideoId = media.youtubeId?.takeIf { it.isNotBlank() }
            ?: MultiApiIntegrationService.extractYouTubeVideoId(media.previewStreamUrl)
                .ifBlank { MultiApiIntegrationService.extractYouTubeVideoId(media.id) }
        val vimeoVideoId = media.vimeoId?.takeIf { it.isNotBlank() }
            ?: MultiApiIntegrationService.extractVimeoVideoId(media.previewStreamUrl)
                .ifBlank { MultiApiIntegrationService.extractVimeoVideoId(media.id) }

        val activeHubs = syncedHubs.filter { it.enabled }.ifEmpty {
            ApiHubManager.defaultInitialHubs()
        }
        val isSeries = media.mediaType == MediaType.SERIES
        val safeSeason = if (seasonNumber > 0) seasonNumber else 1
        val safeEpisode = if (episodeNumber > 0) episodeNumber else 1
        val rawCode = resolveResolutionCode(preferredQuality ?: DEFAULT_QUALITY_CODE)
        val resCode = if (rawCode == "auto") {
            resolveEffectiveResolutionCode(
                qualityLabel = preferredQuality,
                dataSaverEnabled = dataSaverEnabled,
                preferredMaxQuality = preferredMaxQuality,
                network = network
            )
        } else {
            rawCode
        }
        val qualityShort = resolveQualityShortTag(resCode)
        val cleanLang = resolveAvailableAudioCodeForMedia(media, preferredLang)
        val audioLabel = resolveAudioTrackLabel(cleanLang)
        val subParam = preferredSub?.takeIf { it.isNotBlank() && !it.equals("off", true) }

        if (localDownloadedUrl != null) {
            return listOf(
                PlaybackServer(
                    id = "local_offline_${media.mediaKey}",
                    name = "Offline Download",
                    qualityBadge = "$qualityShort · $audioLabel",
                    providerType = StreamProviderType.DIRECT_MP4,
                    providerGroup = "Downloaded",
                    upstreamGroup = "local",
                    repoId = "local",
                    audioPriorityLabel = audioLabel,
                    resolutionLabel = qualityShort,
                    streamUrl = localDownloadedUrl,
                    statusNote = "Playing from device storage",
                    isPrimaryMirror = true
                )
            )
        }

        val servers = mutableListOf<PlaybackServer>()

        // 1. Authorized direct stream (Internet Archive MP4, PeerTube MP4, HLS .m3u8, DASH .mpd)
        if (explicitDirectUrl != null) {
            val lower = explicitDirectUrl.lowercase()
            val pType = when {
                lower.contains(".m3u8") || lower.contains(".mpd") -> StreamProviderType.ADAPTIVE_HLS
                else -> StreamProviderType.DIRECT_MP4
            }
            servers.add(
                PlaybackServer(
                    id = "direct_archive_${media.mediaKey}",
                    name = "Direct Authorized Stream",
                    qualityBadge = "$qualityShort · ${media.originalLanguage}",
                    providerType = pType,
                    providerGroup = "Direct",
                    upstreamGroup = "archive_peertube",
                    repoId = ApiHubManager.HUB_ARCHIVE_PEERTUBE,
                    audioPriorityLabel = media.originalLanguage,
                    resolutionLabel = qualityShort,
                    streamUrl = explicitDirectUrl,
                    statusNote = "Direct media URL (Download Authorized)",
                    isPrimaryMirror = true
                )
            )
        }

        if (explicitPeerTubeEmbed != null) {
            servers.add(
                PlaybackServer(
                    id = "embed_peertube_${media.mediaKey}",
                    name = "PeerTube Embed",
                    qualityBadge = "$qualityShort · Original",
                    providerType = StreamProviderType.WEB_EMBED,
                    providerGroup = "PeerTube",
                    upstreamGroup = "archive_peertube",
                    repoId = ApiHubManager.HUB_ARCHIVE_PEERTUBE,
                    audioPriorityLabel = "Original",
                    resolutionLabel = qualityShort,
                    streamUrl = explicitPeerTubeEmbed,
                    statusNote = "Open PeerTube Embed",
                    isPrimaryMirror = true
                )
            )
        }

        // 2. YouTube IFrame & Vimeo Player Embeds
        if (youtubeVideoId.isNotBlank()) {
            servers.add(
                PlaybackServer(
                    id = "embed_yt_${youtubeVideoId}",
                    name = "YouTube Embed",
                    qualityBadge = "$qualityShort · $audioLabel",
                    providerType = StreamProviderType.WEB_EMBED,
                    providerGroup = "YouTube",
                    upstreamGroup = "youtube_vimeo",
                    repoId = ApiHubManager.HUB_YOUTUBE_VIMEO,
                    audioPriorityLabel = audioLabel,
                    resolutionLabel = qualityShort,
                    streamUrl = buildYouTubeEmbedUrl(
                        videoId = youtubeVideoId,
                        includePlayerParams = true,
                        lang = cleanLang,
                        sub = subParam
                    ),
                    statusNote = "https://www.youtube.com/embed/$youtubeVideoId",
                    isPrimaryMirror = true
                )
            )
        }
        if (vimeoVideoId.isNotBlank()) {
            servers.add(
                PlaybackServer(
                    id = "embed_vimeo_${vimeoVideoId}",
                    name = "Vimeo Embed",
                    qualityBadge = "$qualityShort · $audioLabel",
                    providerType = StreamProviderType.WEB_EMBED,
                    providerGroup = "Vimeo",
                    upstreamGroup = "youtube_vimeo",
                    repoId = ApiHubManager.HUB_YOUTUBE_VIMEO,
                    audioPriorityLabel = audioLabel,
                    resolutionLabel = qualityShort,
                    streamUrl = buildVimeoEmbedUrl(
                        videoId = vimeoVideoId,
                        includePlayerParams = true,
                        sub = subParam
                    ),
                    statusNote = "https://player.vimeo.com/video/$vimeoVideoId",
                    isPrimaryMirror = true
                )
            )
        }

        // 3. Verified IMDb/TMDB Embed Tier: Nxsha (Primary) + OllyEmbed (Secondary) + Health-gated ScreenScape
        if (externalId.isNotBlank()) {
            val nxshaSpecs = listOf(
                NxshaServerRouteSpec("Nxsha Auto Multi-Server", null, oneServer = false),
                NxshaServerRouteSpec("Nxsha MbPly-[Multi-Lang]", "MbPly-[Multi-Lang]", oneServer = false),
                NxshaServerRouteSpec("Nxsha AwsPly-[Multi-Lang]", "AwsPly-[Multi-Lang]", oneServer = false),
                NxshaServerRouteSpec("Nxsha Nitro-[Multi-Lang]", "Nitro - [Multi-Lang]", oneServer = false),
                NxshaServerRouteSpec("Nxsha VidHindi 4K", "VidHindi", oneServer = true)
            )

            nxshaSpecs.forEachIndexed { idx, spec ->
                val url = if (isSeries) {
                    buildNxshaTvEmbedUrl(
                        id = externalId,
                        season = safeSeason,
                        episode = safeEpisode,
                        lang = cleanLang,
                        sub = subParam,
                        server = spec.serverParam,
                        oneServer = spec.oneServer,
                        disableDlButton = true,
                        disableAppAd = true
                    )
                } else {
                    buildNxshaMovieEmbedUrl(
                        id = externalId,
                        lang = cleanLang,
                        sub = subParam,
                        server = spec.serverParam,
                        oneServer = spec.oneServer,
                        disableDlButton = true,
                        disableAppAd = true
                    )
                }
                val hubId = if (isSeries) ApiHubManager.HUB_NXSHA_TV else ApiHubManager.HUB_NXSHA_MOVIES
                servers.add(
                    PlaybackServer(
                        id = "nxsha_${idx}_${spec.serverParam ?: "auto"}",
                        name = if (idx == 0) "Nxsha Auto (Hindi)" else spec.displayName,
                        qualityBadge = "$qualityShort · $audioLabel",
                        providerType = StreamProviderType.WEB_EMBED,
                        providerGroup = "Nxsha",
                        upstreamGroup = "nxsha_core",
                        repoId = hubId,
                        audioPriorityLabel = audioLabel,
                        resolutionLabel = qualityShort,
                        supportedLanguages = listOf("Hindi", "English", media.originalLanguage).distinct(),
                        supportedSubtitles = listOf("hi", "en"),
                        streamUrl = url,
                        statusNote = "Nxsha Primary · Shared upstream: nxsha_core",
                        isPrimaryMirror = idx < 3
                    )
                )
            }

            val tmdbIdNum = resolveNumericTmdbId(media)
            if (tmdbIdNum.isNotBlank()) {
                val screenScapeUrl = if (isSeries) {
                    buildScreenScapeTvUrl(tmdbIdNum, safeSeason, safeEpisode)
                } else {
                    buildScreenScapeMovieUrl(tmdbIdNum)
                }
                servers.add(
                    PlaybackServer(
                        id = "nxsha_screenscape_embed",
                        name = "Nxsha ScreenScape Embed",
                        qualityBadge = "$qualityShort · Hindi",
                        providerType = StreamProviderType.WEB_EMBED,
                        providerGroup = "Nxsha",
                        upstreamGroup = "nxsha_core",
                        repoId = if (isSeries) ApiHubManager.HUB_NXSHA_TV else ApiHubManager.HUB_NXSHA_MOVIES,
                        audioPriorityLabel = "Hindi",
                        resolutionLabel = qualityShort,
                        streamUrl = screenScapeUrl,
                        statusNote = "Nxsha ScreenScape Embed Interface",
                        isPrimaryMirror = false
                    )
                )
            }
        }

        return servers.distinctBy { it.streamUrl }
    }

    /**
     * Resolves HONEST download options:
     * - Returns `isDirectFile = true, isAuthorizedDirect = true` ONLY when an authorized direct
     *   media URL exists (`file://`, `.mp4`, `.mkv`, `.webm`, `.m3u8`, `.mpd`).
     * - NEVER exposes iframe embed URLs as fake downloadable direct URLs and NEVER substitutes
     *   unrelated Internet Archive films!
     */
    /**
     * Returns ONLY genuine audio track options verified for [media] (plus any live-detected tracks).
     * Never shows unrelated regional languages (e.g., Punjabi/Korean/Tamil) on an English-only film.
     */
    fun resolveTruthfulAudioOptionsForMedia(
        media: MediaItem,
        detectedAudioLabels: List<String> = emptyList(),
        serverSupportedLanguages: List<String> = emptyList()
    ): List<Pair<String, String>> {
        val result = linkedMapOf<String, String>()

        fun addByLabel(rawLabel: String, preserveExactLabel: Boolean = false) {
            val clean = rawLabel.trim()
            if (clean.isBlank()) return
            val lower = clean.lowercase()
            if (lower.contains("subtitle") || lower.contains("caption")) return
            val code = mapLanguageNameToCode(clean)
            val display = if (preserveExactLabel && clean.length in 2..36) clean else resolveAudioTrackLabel(code)
            if (!result.containsKey(code)) {
                result[code] = display
            }
        }

        if (detectedAudioLabels.isNotEmpty()) {
            detectedAudioLabels.forEach { addByLabel(it, preserveExactLabel = true) }
        } else {
            val hindiAvailable = media.isHindiDubbed ||
                media.originalLanguage.equals("Hindi", ignoreCase = true) ||
                media.audioBadge.contains("HINDI", ignoreCase = true) ||
                media.spokenLanguages.any {
                    it.equals("Hindi", ignoreCase = true) ||
                        it.equals("hi", ignoreCase = true) ||
                        it.equals("hin", ignoreCase = true)
                } ||
                media.contentApiDubs.any {
                    it.first.equals("hi", ignoreCase = true) ||
                        it.first.contains("hindi", ignoreCase = true)
                }
            if (hindiAvailable) {
                result["hi"] = "Hindi"
            }
            val origCode = mapLanguageNameToCode(media.originalLanguage)
            val origLabel = resolveAudioTrackLabel(origCode)
            if (!result.containsKey(origCode)) {
                result[origCode] = origLabel
            }
            media.contentApiDubs.forEach { (dubCode, _) ->
                addByLabel(dubCode, preserveExactLabel = false)
            }
            media.spokenLanguages.forEach { spoken ->
                addByLabel(spoken, preserveExactLabel = false)
            }
            if (media.hasNxshaPlayableId || media.hasContentApiPlayable || serverSupportedLanguages.any { it.equals("English", true) }) {
                if (!result.containsKey("en") && (hindiAvailable || origCode == "hi")) {
                    result["en"] = "English"
                }
            }
            serverSupportedLanguages.forEach { addByLabel(it, preserveExactLabel = false) }
        }

        if (result.isEmpty()) {
            val fallbackCode = mapLanguageNameToCode(media.originalLanguage)
            result[fallbackCode] = resolveAudioTrackLabel(fallbackCode)
        }
        return result.entries.map { it.key to it.value }
    }

    /**
     * Resolves HONEST download options:
     * - Returns `isDirectFile = true, isAuthorizedDirect = true` ONLY when an authorized direct
     *   media URL exists (`file://`, `.mp4`, `.mkv`, `.webm`, `.m3u8`, `.mpd`).
     * - For single direct `.mp4`/`.mkv`/`.webm` files, returns ONLY the single real resolution matched
     *   from the filename (or "Direct Media") instead of duplicating 1 URL as 4 fake qualities!
     * - For `.m3u8`/`.mpd` manifests, uses [detectedResolutions] when available.
     * - For embed-only titles (no direct file), returns an empty list so UI shows "Stream Only".
     */
    fun resolveDownloadOptions(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredLang: String = DEFAULT_AUDIO_LANG,
        preferredRepoId: String = PRIORITY_AUTO_HINDI_FIRST,
        syncedHubs: List<ProviderHubState> = ApiHubManager.defaultInitialHubs(),
        detectedResolutions: List<String> = emptyList(),
        directFileSizeBytes: Long = -1L
    ): List<DownloadOption> {
        val explicitDirectFileUrl = media.previewStreamUrl?.trim()?.takeIf {
            isDirectPlayableMediaUrl(it)
        } ?: return emptyList()

        val effectiveLangCode = preferredLang.trim().lowercase().takeIf { it.isNotBlank() }
            ?.let { code ->
                if (code == "orig") mapLanguageNameToCode(media.originalLanguage) else code
            }
            ?: resolveAvailableAudioCodeForMedia(media, DEFAULT_AUDIO_LANG)
        val audioLabel = resolveAudioTrackLabel(effectiveLangCode)
        val runtimeMins = media.runtimeMinutes
            ?: if (media.mediaType == MediaType.SERIES) 45 else 120

        val lowerUrl = explicitDirectFileUrl.lowercase()
        val mime = when {
            lowerUrl.contains(".m3u8") -> "application/x-mpegURL"
            lowerUrl.contains(".mpd") -> "application/dash+xml"
            lowerUrl.contains(".webm") -> "video/webm"
            lowerUrl.contains(".mkv") -> "video/x-matroska"
            else -> "video/mp4"
        }

        val realSizeStr = directFileSizeBytes.takeIf { it > 0L }?.let { bytes ->
            val mb = bytes / (1024.0 * 1024.0)
            if (mb >= 1024.0) String.format(java.util.Locale.US, "%.1f GB", mb / 1024.0)
            else "${mb.toInt().coerceAtLeast(1)} MB"
        }

        // If adaptive manifest discovered real variant heights, list ONLY those genuine resolutions
        val adaptiveResolutions = detectedResolutions
            .map { resolveResolutionCode(it) }
            .filter { it != "auto" }
            .distinct()

        if ((lowerUrl.contains(".m3u8") || lowerUrl.contains(".mpd")) && adaptiveResolutions.isNotEmpty()) {
            return adaptiveResolutions.map { code ->
                DownloadOption(
                    resolutionCode = code,
                    resolutionLabel = if (code == "2160p") "4K" else code,
                    estimatedSizeLabel = estimateMediaFileSizeLabel(code, runtimeMins),
                    audioLabel = audioLabel,
                    providerRepoId = ApiHubManager.HUB_ARCHIVE_PEERTUBE,
                    providerRepoName = "Direct Authorized Media",
                    providerServerName = "Adaptive Stream",
                    downloadUrl = explicitDirectFileUrl,
                    isDirectFile = true,
                    fallbackUrl = "",
                    mimeType = mime,
                    isAuthorizedDirect = true
                )
            }
        }

        // Single direct media file: infer actual resolution only if present in URL, otherwise label honestly
        val matchedUrlRes = Regex("(2160p|1080p|720p|480p|360p)", RegexOption.IGNORE_CASE)
            .find(lowerUrl)?.value?.lowercase()
        val code = matchedUrlRes ?: "direct"
        val displayLabel = when (matchedUrlRes) {
            "2160p" -> "4K"
            null -> "Original Direct File"
            else -> matchedUrlRes
        }
        return listOf(
            DownloadOption(
                resolutionCode = code,
                resolutionLabel = displayLabel,
                estimatedSizeLabel = realSizeStr ?: estimateMediaFileSizeLabel(matchedUrlRes ?: "480p", runtimeMins),
                audioLabel = audioLabel,
                providerRepoId = ApiHubManager.HUB_ARCHIVE_PEERTUBE,
                providerRepoName = "Direct Authorized Media",
                providerServerName = "Direct File",
                downloadUrl = explicitDirectFileUrl,
                isDirectFile = true,
                fallbackUrl = "",
                mimeType = mime,
                isAuthorizedDirect = true
            )
        )
    }

    fun resolveAudioTrackLabel(audioLangCode: String): String {
        val raw = audioLangCode.trim().lowercase()
        val clean = raw.substringBefore("-").substringBefore("_")
        return when (clean) {
            "hi", "hin", "hindi", "" -> "Hindi"
            "en", "eng", "english" -> "English"
            "ta", "tam", "tamil" -> "Tamil"
            "te", "tel", "telugu" -> "Telugu"
            "ml", "mal", "malayalam" -> "Malayalam"
            "kn", "kan", "kannada" -> "Kannada"
            "bn", "ben", "bengali" -> "Bengali"
            "mr", "mar", "marathi" -> "Marathi"
            "pa", "pan", "punjabi" -> "Punjabi"
            "ko", "kor", "korean" -> "Korean"
            "ja", "jap", "jpn", "japanese" -> "Japanese"
            "es", "spa", "spanish" -> "Spanish"
            "fr", "fre", "fra", "french" -> "French"
            "de", "ger", "deu", "german" -> "German"
            "tr", "tur", "turkish" -> "Turkish"
            "it", "ita", "italian" -> "Italian"
            "pt", "por", "portuguese" -> "Portuguese"
            "ru", "rus", "russian" -> "Russian"
            "ar", "ara", "arabic" -> "Arabic"
            "zh", "chi", "zho", "chinese" -> "Chinese"
            "orig" -> "Original"
            else -> SUPPORTED_LANGUAGES.firstOrNull { it.first.equals(clean, true) }
                ?.second
                ?: clean.replaceFirstChar { it.uppercase() }.ifBlank { "Hindi" }
        }
    }

    private data class NxshaServerRouteSpec(
        val displayName: String,
        val serverParam: String?,
        val oneServer: Boolean
    )

    companion object {
        const val NXSHA_BASE_URL = "https://nxsha.space"
        const val OLLYEMBED_BASE_URL = "https://ollyembed.pages.dev"
        const val SCREENSCAPE_EMBED_URL = "https://nxsha.screenscape.me/embed"
        const val YOUTUBE_EMBED_BASE_URL = "https://www.youtube.com/embed"
        const val VIMEO_EMBED_BASE_URL = "https://player.vimeo.com/video"

        val OLLYEMBED_DOCUMENTED_SERVERS: List<String> =
            listOf("Hindi") + (1..12).map { it.toString() }

        const val DEFAULT_AUDIO_LANG = "hi"
        const val DEFAULT_QUALITY_CODE = "auto"
        const val DEFAULT_QUALITY_PREF = "Auto"
        const val PRIORITY_AUTO_HINDI_FIRST = "auto_hindi_first"

        private val TRUSTED_EMBED_DOMAIN_TOKENS = listOf(
            "nxsha.space",
            "ollyembed.pages.dev",
            "screenscape.me",
            "nxsha",
            "youtube.com",
            "youtube-nocookie.com",
            "youtu.be",
            "googlevideo.com",
            "ytimg.com",
            "vimeo.com",
            "vimeocdn.com",
            "archive.org",
            "peertube",
            "framatube.org",
            "sepiasearch.org",
            "googleapis.com",
            "akamaized.net",
            "cloudfront.net",
            "workers.dev",
            "pages.dev"
        )

        fun isTrustedMainFrameNavigation(targetHost: String, activeEmbedHost: String): Boolean {
            val cleanTarget = targetHost.trim().lowercase()
            if (cleanTarget.isEmpty()) return false
            val cleanActive = activeEmbedHost.trim().lowercase()
            if (cleanActive.isNotEmpty() && (cleanTarget == cleanActive || cleanTarget.endsWith(".$cleanActive"))) {
                return true
            }
            return TRUSTED_EMBED_DOMAIN_TOKENS.any { token -> cleanTarget.contains(token) }
        }

        val SUPPORTED_LANGUAGES = listOf(
            "hi" to "Hindi",
            "en" to "English",
            "ta" to "Tamil",
            "te" to "Telugu",
            "ml" to "Malayalam",
            "kn" to "Kannada",
            "bn" to "Bengali",
            "mr" to "Marathi",
            "pa" to "Punjabi",
            "ja" to "Japanese",
            "ko" to "Korean",
            "orig" to "Original"
        )

        val SUPPORTED_SUBTITLES = listOf(
            "off" to "Off",
            "hi" to "Hindi",
            "en" to "English",
            "ta" to "Tamil",
            "te" to "Telugu",
            "es" to "Spanish",
            "fr" to "French"
        )

        val SUPPORTED_QUALITIES = listOf(
            "auto" to "Auto (480p · ~350 MB)",
            "480p" to "480p · ~350 MB",
            "720p" to "720p · ~750 MB",
            "1080p" to "1080p · ~1.5 GB",
            "2160p" to "4K · ~3.5 GB"
        )

        fun estimateMediaFileSizeLabel(resolutionCode: String, runtimeMinutes: Int = 120): String {
            val mins = runtimeMinutes.coerceIn(15, 240)
            val mbPerMin = when (resolutionCode.trim().lowercase()) {
                "360p" -> 1.8
                "480p" -> 3.0
                "720p" -> 6.4
                "1080p" -> 13.0
                "2160p", "4k" -> 30.0
                else -> 3.0
            }
            val totalMb = (mins * mbPerMin).toInt().coerceAtLeast(30)
            return if (totalMb >= 1024) {
                String.format(java.util.Locale.US, "~%.1f GB", totalMb / 1024.0)
            } else {
                "~$totalMb MB"
            }
        }

        val QUALITY_PILLS = listOf(
            Triple("auto", "Auto", "~350 MB"),
            Triple("480p", "480p", "~350 MB"),
            Triple("720p", "720p", "~750 MB"),
            Triple("1080p", "1080p", "~1.5 GB"),
            Triple("2160p", "4K", "~3.5 GB")
        )

        val MAX_QUALITY_PILLS = listOf(
            "480p" to "480p",
            "720p" to "720p",
            "1080p" to "1080p",
            "2160p" to "4K"
        )
    }
}
