package com.example.data.playback

import com.example.model.DownloadOption
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.PlaybackServer
import com.example.model.ProviderHubState
import com.example.model.StreamProviderType

/**
 * Pure Nxsha stream & download resolver built exclusively around the Nxsha Embed API:
 * - Base URL: `https://nxsha.space`
 * - Movies:   `https://nxsha.space/embed/movie/{ID}`
 * - TV Shows: `https://nxsha.space/embed/tv/{ID}/{SEASON}/{EPISODE}`
 * - Optional params: `lang`, `sub`, `server`, `one_server=true`, `disable_dl_button=true`, `disable_app_ad=true`
 *
 * Enforces:
 * - Strict Audio Priority & Poster Labels: `Hindi` (`hi`) > `Eng` (`en`) > `Default Audio` (`default`, omits `lang`)
 * - Preferred Resolution: Near `480p` or more (`480p` -> `720p` -> `1080p` -> `2160p`), avoiding `< 480p` whenever `480p+` exists
 * - Zero MovieBox Web, Castle TV, OllyEmbed, ScreenScape, YouTube, Vimeo, Archive, or PeerTube providers
 */
class PlaybackProvider {

    fun isAutoQuality(qualityLabel: String?): Boolean {
        val clean = qualityLabel.orEmpty().trim().lowercase()
        return clean.isBlank() || clean == "auto" || clean.startsWith("auto ")
    }

    fun resolveResolutionCode(qualityLabel: String?): String {
        val clean = qualityLabel.orEmpty().trim().lowercase()
        return when {
            clean.isBlank() || clean == "auto" || clean.startsWith("auto ") -> "480p"
            clean.contains("2160") || clean.contains("4k") || clean.contains("ultra hd") -> "2160p"
            clean.contains("1080") || clean.contains("full hd") || clean.contains("high") -> "1080p"
            clean.contains("720") || clean.contains("medium") || (clean.contains("hd") && !clean.contains("ultra")) -> "720p"
            clean.contains("360") -> "360p"
            else -> "480p"
        }
    }

    fun resolveEffectiveResolutionCode(
        qualityLabel: String?,
        dataSaverEnabled: Boolean = false,
        preferredMaxQuality: String = "1080p",
        network: NetworkSnapshot = NetworkSnapshot()
    ): String {
        val decision = NetworkQualityAdvisor.resolveDecision(
            requestedQuality = qualityLabel ?: DEFAULT_QUALITY_CODE,
            dataSaverEnabled = dataSaverEnabled,
            preferredMaxQuality = preferredMaxQuality,
            network = network
        )
        return decision.effectiveResolutionCode
    }

    fun resolveResolutionDisplayLabel(qualityCodeOrLabel: String?): String {
        return when (resolveResolutionCode(qualityCodeOrLabel)) {
            "360p" -> "360p"
            "480p" -> "480p"
            "720p" -> "720p"
            "1080p" -> "1080p"
            "2160p" -> "4K"
            else -> "480p"
        }
    }

    fun resolveQualityShortTag(qualityCodeOrLabel: String?): String {
        return when (resolveResolutionCode(qualityCodeOrLabel)) {
            "360p" -> "360p"
            "480p" -> "480p"
            "720p" -> "720p"
            "1080p" -> "1080p"
            "2160p" -> "4K"
            else -> "480p"
        }
    }

    fun resolveAudioPriorityLabel(audioLangCode: String?): String {
        return resolveAudioTrackLabel(audioLangCode ?: DEFAULT_AUDIO_LANG)
    }

    /**
     * Resolves the strict audio code (`hi`, `en`, or `default`) for [media] following:
     *   Hindi > Eng > Default Audio
     */
    fun resolveAvailableAudioCodeForMedia(
        media: MediaItem,
        preferredLang: String? = DEFAULT_AUDIO_LANG
    ): String {
        val cleanPref = (preferredLang ?: DEFAULT_AUDIO_LANG).trim().lowercase()
        val hasHindi = media.isHindiDubbed ||
            NxshaAudioPolicy.normalizeCode(media.originalLanguage) == NxshaAudioPolicy.CODE_HINDI ||
            media.audioBadge.contains("Hindi", ignoreCase = true) ||
            media.spokenLanguages.any { NxshaAudioPolicy.normalizeCode(it) == NxshaAudioPolicy.CODE_HINDI }
        val hasEnglish = NxshaAudioPolicy.normalizeCode(media.originalLanguage) == NxshaAudioPolicy.CODE_ENG ||
            media.audioBadge.equals("Eng", ignoreCase = true) ||
            media.audioBadge.contains("Eng", ignoreCase = true) ||
            media.spokenLanguages.any { NxshaAudioPolicy.normalizeCode(it) == NxshaAudioPolicy.CODE_ENG }

        return when {
            cleanPref == "default" || cleanPref == "orig" -> NxshaAudioPolicy.CODE_DEFAULT
            cleanPref == "en" || cleanPref == "eng" -> {
                when {
                    hasEnglish -> NxshaAudioPolicy.CODE_ENG
                    hasHindi -> NxshaAudioPolicy.CODE_HINDI
                    else -> NxshaAudioPolicy.CODE_DEFAULT
                }
            }
            else -> {
                // Default preference is Hindi > Eng > Default Audio
                when {
                    hasHindi -> NxshaAudioPolicy.CODE_HINDI
                    hasEnglish -> NxshaAudioPolicy.CODE_ENG
                    else -> NxshaAudioPolicy.CODE_DEFAULT
                }
            }
        }
    }

    fun resolveTruthfulAudioLabelForMedia(
        media: MediaItem,
        preferredLang: String? = DEFAULT_AUDIO_LANG
    ): String {
        val effectiveCode = resolveAvailableAudioCodeForMedia(media, preferredLang)
        return resolveAudioTrackLabel(effectiveCode)
    }

    fun mapLanguageNameToCode(languageName: String?): String {
        return NxshaAudioPolicy.normalizeCode(languageName)
    }

    /**
     * Strict Nxsha provider ID isolation:
     * ONLY returns an IMDb (`tt...`) or verified TMDb numeric ID (`tmdbId` or `id="tmdb_550"`).
     * Never strips prefixes from `anilist_...` or `tvm_...` to fake a TMDb ID.
     */
    fun normalizeExternalId(media: MediaItem): String = media.nxshaContentId.orEmpty()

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
    ): String = NxshaProvider.buildEmbedUrl(
        mediaType = MediaType.MOVIE,
        contentId = id,
        lang = lang,
        sub = sub,
        server = server,
        oneServer = oneServer,
        disableDlButton = disableDlButton,
        disableAppAd = disableAppAd
    )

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
    ): String = NxshaProvider.buildEmbedUrl(
        mediaType = MediaType.SERIES,
        contentId = id,
        season = season,
        episode = episode,
        lang = lang,
        sub = sub,
        server = server,
        oneServer = oneServer,
        disableDlButton = disableDlButton,
        disableAppAd = disableAppAd
    )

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
        preferredSub: String? = DEFAULT_SUBTITLE_LANG,
        preferredQuality: String? = DEFAULT_QUALITY_CODE,
        serverPriority: String = PRIORITY_AUTO_HINDI_FIRST,
        syncedHubs: List<ProviderHubState> = ApiHubManager.defaultInitialHubs(),
        screenScapeHealthy: Boolean = false,
        dataSaverEnabled: Boolean = false,
        preferredMaxQuality: String = "1080p",
        network: NetworkSnapshot = NetworkSnapshot(),
        preferredNxshaServer: String = "",
        nxshaOneServerOnly: Boolean = false,
        nxshaDisableDownloadButton: Boolean = true,
        nxshaDisableAppAd: Boolean = true
    ): List<PlaybackServer> {
        val externalId = normalizeExternalId(media)
        val localDownloadedUrl = media.previewStreamUrl?.trim()?.takeIf { it.startsWith("file://") }

        val isSeries = media.mediaType == MediaType.SERIES
        val safeSeason = if (seasonNumber > 0) seasonNumber else 1
        val safeEpisode = if (episodeNumber > 0) episodeNumber else 1
        val rawCode = resolveResolutionCode(preferredQuality ?: DEFAULT_QUALITY_CODE)
        val resCode = if (isAutoQuality(preferredQuality)) {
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
        // Always honor the requested audio language preference (e.g., lang=hi) when building Nxsha embeds.
        // Do NOT downgrade Hindi to English based on incomplete catalog metadata.
        val requestedAudioCode = NxshaAudioPolicy.normalizeCode(preferredLang ?: DEFAULT_AUDIO_LANG)
        val audioLabel = resolveAudioTrackLabel(requestedAudioCode)
        val mediaHasKnownHindi = media.isHindiDubbed ||
            media.originalLanguage.equals("Hindi", ignoreCase = true) ||
            media.spokenLanguages.any { it.contains("Hindi", ignoreCase = true) }
        val displayAudioLabel = if (mediaHasKnownHindi || requestedAudioCode != NxshaAudioPolicy.CODE_HINDI) {
            audioLabel
        } else {
            media.originalLanguage.ifBlank { NxshaAudioPolicy.LABEL_DEFAULT }
        }
        val truthfulSupportedLangs = buildList {
            if (mediaHasKnownHindi) add(NxshaAudioPolicy.LABEL_HINDI)
            if (media.originalLanguage.isNotBlank() && !media.originalLanguage.equals("Hindi", ignoreCase = true)) {
                add(media.originalLanguage)
            }
            if (none { it.equals(NxshaAudioPolicy.LABEL_DEFAULT, ignoreCase = true) }) {
                add(NxshaAudioPolicy.LABEL_DEFAULT)
            }
        }.distinct()
        val langParam = NxshaAudioPolicy.toNxshaLangQueryValue(requestedAudioCode)
        val subParam = preferredSub?.trim()?.takeIf {
            it.isNotBlank() && !it.equals("off", true) && !it.equals("auto", true) && !it.equals("none", true)
        }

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

        if (externalId.isBlank()) return emptyList()

        val servers = mutableListOf<PlaybackServer>()
        val hubId = if (isSeries) ApiHubManager.HUB_NXSHA_TV else ApiHubManager.HUB_NXSHA_MOVIES

        // Build Nxsha server list from live synced Nxsha hubs + default Nxsha Multi-Lang routes
        val syncedServerNames = syncedHubs
            .filter { it.id == hubId || it.id == ApiHubManager.HUB_NXSHA_MOVIES || it.id == ApiHubManager.HUB_NXSHA_TV }
            .flatMap { it.providers }
            .map { it.name.trim() }
            .filter { it.isNotBlank() }
            .distinct()

        val pinnedServer = preferredNxshaServer.trim()
        val effectivePrimaryServer = pinnedServer.ifBlank { NxshaProvider.DEFAULT_MULTI_LANG_SERVER }
        val primaryOneServer = nxshaOneServerOnly && pinnedServer.isNotBlank()
        val primaryUrl = if (isSeries) {
            buildNxshaTvEmbedUrl(
                id = externalId,
                season = safeSeason,
                episode = safeEpisode,
                lang = langParam,
                sub = subParam,
                server = effectivePrimaryServer,
                oneServer = primaryOneServer,
                disableDlButton = nxshaDisableDownloadButton,
                disableAppAd = nxshaDisableAppAd
            )
        } else {
            buildNxshaMovieEmbedUrl(
                id = externalId,
                lang = langParam,
                sub = subParam,
                server = effectivePrimaryServer,
                oneServer = primaryOneServer,
                disableDlButton = nxshaDisableDownloadButton,
                disableAppAd = nxshaDisableAppAd
            )
        }

        servers.add(
            PlaybackServer(
                id = "nxsha_0_${sanitizeId(effectivePrimaryServer)}",
                name = "Nxsha · $effectivePrimaryServer",
                qualityBadge = "$qualityShort · $displayAudioLabel",
                providerType = StreamProviderType.WEB_EMBED,
                providerGroup = "Nxsha",
                upstreamGroup = "nxsha_${sanitizeId(effectivePrimaryServer)}",
                repoId = NxshaProvider.PROVIDER_ID,
                audioPriorityLabel = audioLabel,
                resolutionLabel = qualityShort,
                supportedLanguages = truthfulSupportedLangs,
                supportedSubtitles = listOf("en", "hi"),
                availableQualities = listOf("480p", "720p", "1080p"),
                streamUrl = primaryUrl,
                headers = NxshaNetworkConfig.defaultNxshaHeaders(),
                statusNote = "Nxsha Server · $effectivePrimaryServer",
                isPrimaryMirror = true,
                supportsDownload = !nxshaDisableDownloadButton
            )
        )

        if (!primaryOneServer) {
            val autoRouterUrl = if (isSeries) {
                buildNxshaTvEmbedUrl(
                    id = externalId,
                    season = safeSeason,
                    episode = safeEpisode,
                    lang = langParam,
                    sub = subParam,
                    server = null,
                    oneServer = false,
                    disableDlButton = nxshaDisableDownloadButton,
                    disableAppAd = nxshaDisableAppAd
                )
            } else {
                buildNxshaMovieEmbedUrl(
                    id = externalId,
                    lang = langParam,
                    sub = subParam,
                    server = null,
                    oneServer = false,
                    disableDlButton = nxshaDisableDownloadButton,
                    disableAppAd = nxshaDisableAppAd
                )
            }
            servers.add(
                PlaybackServer(
                    id = "nxsha_0_router_hi",
                    name = "Nxsha Auto ($displayAudioLabel)",
                    qualityBadge = "$qualityShort · $displayAudioLabel",
                    providerType = StreamProviderType.WEB_EMBED,
                    providerGroup = "Nxsha",
                    upstreamGroup = "nxsha_router_hi",
                    repoId = NxshaProvider.PROVIDER_ID,
                    audioPriorityLabel = audioLabel,
                    resolutionLabel = qualityShort,
                    supportedLanguages = truthfulSupportedLangs,
                    supportedSubtitles = listOf("en", "hi"),
                    availableQualities = listOf("480p", "720p", "1080p"),
                    streamUrl = autoRouterUrl,
                    headers = NxshaNetworkConfig.defaultNxshaHeaders(),
                    statusNote = "Nxsha Multi-Scraper Router",
                    isPrimaryMirror = true,
                    supportsDownload = !nxshaDisableDownloadButton
                )
            )

            val serverCandidates = (syncedServerNames + DEFAULT_NXSHA_SERVERS)
                .distinct()
                .filterNot { srv ->
                    srv.equals(effectivePrimaryServer, ignoreCase = true)
                }
                .take(7)

            serverCandidates.forEachIndexed { idx, srvName ->
                val url = if (isSeries) {
                    buildNxshaTvEmbedUrl(
                        id = externalId,
                        season = safeSeason,
                        episode = safeEpisode,
                        lang = langParam,
                        sub = subParam,
                        server = srvName,
                        oneServer = nxshaOneServerOnly,
                        disableDlButton = nxshaDisableDownloadButton,
                        disableAppAd = nxshaDisableAppAd
                    )
                } else {
                    buildNxshaMovieEmbedUrl(
                        id = externalId,
                        lang = langParam,
                        sub = subParam,
                        server = srvName,
                        oneServer = nxshaOneServerOnly,
                        disableDlButton = nxshaDisableDownloadButton,
                        disableAppAd = nxshaDisableAppAd
                    )
                }
                servers.add(
                    PlaybackServer(
                        id = "nxsha_${idx + 1}_${sanitizeId(srvName)}",
                        name = "Nxsha · $srvName",
                        qualityBadge = "$qualityShort · $displayAudioLabel",
                        providerType = StreamProviderType.WEB_EMBED,
                        providerGroup = "Nxsha",
                        upstreamGroup = "nxsha_${sanitizeId(srvName)}",
                        repoId = NxshaProvider.PROVIDER_ID,
                        audioPriorityLabel = audioLabel,
                        resolutionLabel = qualityShort,
                        supportedLanguages = truthfulSupportedLangs,
                        supportedSubtitles = listOf("en", "hi"),
                        availableQualities = listOf("480p", "720p", "1080p"),
                        streamUrl = url,
                        headers = NxshaNetworkConfig.defaultNxshaHeaders(),
                        statusNote = "Nxsha Server · $srvName",
                        isPrimaryMirror = idx < 2,
                        supportsDownload = !nxshaDisableDownloadButton
                    )
                )
            }

            if (requestedAudioCode == NxshaAudioPolicy.CODE_HINDI) {
                val engFallbackUrl = if (isSeries) {
                    buildNxshaTvEmbedUrl(
                        id = externalId,
                        season = safeSeason,
                        episode = safeEpisode,
                        lang = "en",
                        sub = subParam ?: "en",
                        server = null,
                        oneServer = false,
                        disableDlButton = nxshaDisableDownloadButton,
                        disableAppAd = nxshaDisableAppAd
                    )
                } else {
                    buildNxshaMovieEmbedUrl(
                        id = externalId,
                        lang = "en",
                        sub = subParam ?: "en",
                        server = null,
                        oneServer = false,
                        disableDlButton = nxshaDisableDownloadButton,
                        disableAppAd = nxshaDisableAppAd
                    )
                }
                servers.add(
                    PlaybackServer(
                        id = "nxsha_en_fallback",
                        name = "Nxsha Auto (English Fallback)",
                        qualityBadge = "$qualityShort · ${NxshaAudioPolicy.LABEL_ENG}",
                        providerType = StreamProviderType.WEB_EMBED,
                        providerGroup = "Nxsha",
                        upstreamGroup = "nxsha_en_fallback",
                        repoId = NxshaProvider.PROVIDER_ID,
                        audioPriorityLabel = NxshaAudioPolicy.LABEL_ENG,
                        resolutionLabel = qualityShort,
                        supportedLanguages = listOf(NxshaAudioPolicy.LABEL_ENG, NxshaAudioPolicy.LABEL_DEFAULT),
                        supportedSubtitles = listOf("en", "hi"),
                        availableQualities = listOf("480p", "720p", "1080p"),
                        streamUrl = engFallbackUrl,
                        headers = NxshaNetworkConfig.defaultNxshaHeaders(),
                        statusNote = "Nxsha English Fallback",
                        isPrimaryMirror = false,
                        supportsDownload = !nxshaDisableDownloadButton
                    )
                )
            }

            if (langParam != null) {
                val universalOrigUrl = if (isSeries) {
                    buildNxshaTvEmbedUrl(
                        id = externalId,
                        season = safeSeason,
                        episode = safeEpisode,
                        lang = null,
                        sub = subParam ?: "en",
                        server = null,
                        oneServer = false,
                        disableDlButton = nxshaDisableDownloadButton,
                        disableAppAd = nxshaDisableAppAd
                    )
                } else {
                    buildNxshaMovieEmbedUrl(
                        id = externalId,
                        lang = null,
                        sub = subParam ?: "en",
                        server = null,
                        oneServer = false,
                        disableDlButton = nxshaDisableDownloadButton,
                        disableAppAd = nxshaDisableAppAd
                    )
                }
                servers.add(
                    PlaybackServer(
                        id = "nxsha_universal_orig",
                        name = "Nxsha Auto (Original Audio)",
                        qualityBadge = "$qualityShort · ${NxshaAudioPolicy.LABEL_DEFAULT}",
                        providerType = StreamProviderType.WEB_EMBED,
                        providerGroup = "Nxsha",
                        upstreamGroup = "nxsha_universal_orig",
                        repoId = NxshaProvider.PROVIDER_ID,
                        audioPriorityLabel = NxshaAudioPolicy.LABEL_DEFAULT,
                        resolutionLabel = qualityShort,
                        supportedLanguages = listOf(NxshaAudioPolicy.LABEL_DEFAULT, NxshaAudioPolicy.LABEL_ENG),
                        supportedSubtitles = listOf("en", "hi"),
                        availableQualities = listOf("480p", "720p", "1080p"),
                        streamUrl = universalOrigUrl,
                        headers = NxshaNetworkConfig.defaultNxshaHeaders(),
                        statusNote = "Nxsha Universal Audio",
                        isPrimaryMirror = false,
                        supportsDownload = !nxshaDisableDownloadButton
                    )
                )
            }
        }

        return servers.distinctBy { it.streamUrl }
    }

    /**
     * Resolves strict `Hindi > Eng > Default Audio` track options for [media]
     * (plus any live-detected tracks from Nxsha playback).
     */
    fun resolveTruthfulAudioOptionsForMedia(
        media: MediaItem,
        detectedAudioLabels: List<String> = emptyList(),
        serverSupportedLanguages: List<String> = emptyList()
    ): List<Pair<String, String>> {
        val hasLiveHindi = detectedAudioLabels.any { mapLanguageNameToCode(it) == NxshaAudioPolicy.CODE_HINDI }
        val hasLiveEng = detectedAudioLabels.any { mapLanguageNameToCode(it) == NxshaAudioPolicy.CODE_ENG }

        if (detectedAudioLabels.isNotEmpty()) {
            return NxshaAudioPolicy.resolveStrictOptions(
                hasHindi = hasLiveHindi,
                hasEnglish = hasLiveEng
            )
        }

        val hindiAvailable = media.isHindiDubbed ||
            NxshaAudioPolicy.normalizeCode(media.originalLanguage) == NxshaAudioPolicy.CODE_HINDI ||
            media.audioBadge.contains("Hindi", ignoreCase = true) ||
            media.spokenLanguages.any { NxshaAudioPolicy.normalizeCode(it) == NxshaAudioPolicy.CODE_HINDI }

        val englishAvailable = NxshaAudioPolicy.normalizeCode(media.originalLanguage) == NxshaAudioPolicy.CODE_ENG ||
            media.audioBadge.equals("Eng", ignoreCase = true) ||
            media.audioBadge.contains("Eng", ignoreCase = true) ||
            media.spokenLanguages.any { NxshaAudioPolicy.normalizeCode(it) == NxshaAudioPolicy.CODE_ENG } ||
            serverSupportedLanguages.any { NxshaAudioPolicy.normalizeCode(it) == NxshaAudioPolicy.CODE_ENG }

        return NxshaAudioPolicy.resolveStrictOptions(
            hasHindi = hindiAvailable,
            hasEnglish = englishAvailable
        )
    }

    /**
     * Resolves download options:
     * - If a verified direct stream URL (`file://`, `.mp4`, `.m3u8`, `.mpd`) was captured from Nxsha
     *   or present on [media], returns direct downloadable options sorted near `480p+`.
     * - Otherwise returns Nxsha in-player download options (`isNxshaInPlayerDownload = true`)
     *   when the title has a valid TMDb/IMDb ID so the user can use Nxsha's own download capability.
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
        val effectiveLangCode = resolveAvailableAudioCodeForMedia(media, preferredLang)
        val audioLabel = resolveAudioTrackLabel(effectiveLangCode)
        val runtimeMins = media.runtimeMinutes
            ?: if (media.mediaType == MediaType.SERIES) 45 else 120

        // 1. Check if a verified direct stream was captured from Nxsha for this media/episode
        val cachedStream = ExtractedStreamCache.getFresh(
            ExtractedStreamCache.buildKey(media.mediaKey, seasonNumber, episodeNumber)
        ) ?: ExtractedStreamCache.getForMediaKey(media.mediaKey)

        val explicitDirectFileUrl: String? = media.previewStreamUrl?.trim()?.takeIf {
            isDirectPlayableMediaUrl(it)
        } ?: cachedStream?.mediaUrl?.takeIf { isDirectPlayableMediaUrl(it) }

        if (explicitDirectFileUrl != null) {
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

            val allResolutions = (detectedResolutions + cachedStream?.availableResolutions.orEmpty())
                .map { resolveResolutionCode(it) }
                .distinct()
                .sortedBy { NxshaResolutionPolicy.rankNear480pOrMore(it) }

            if ((lowerUrl.contains(".m3u8") || lowerUrl.contains(".mpd")) && allResolutions.isNotEmpty()) {
                return allResolutions.map { code ->
                    DownloadOption(
                        resolutionCode = code,
                        resolutionLabel = if (code == "2160p") "4K" else code,
                        estimatedSizeLabel = estimateMediaFileSizeLabel(code, runtimeMins),
                        audioLabel = audioLabel,
                        providerRepoId = NxshaProvider.PROVIDER_ID,
                        providerRepoName = "Nxsha",
                        providerServerName = "Nxsha Stream",
                        downloadUrl = explicitDirectFileUrl,
                        isDirectFile = true,
                        fallbackUrl = "",
                        mimeType = mime,
                        isAuthorizedDirect = true
                    )
                }
            }

            val matchedUrlRes = Regex("(2160p|1080p|720p|480p|360p)", RegexOption.IGNORE_CASE)
                .find(lowerUrl)?.value?.lowercase() ?: "480p"
            val displayLabel = if (matchedUrlRes == "2160p") "4K" else matchedUrlRes
            return listOf(
                DownloadOption(
                    resolutionCode = matchedUrlRes,
                    resolutionLabel = displayLabel,
                    estimatedSizeLabel = realSizeStr ?: estimateMediaFileSizeLabel(matchedUrlRes, runtimeMins),
                    audioLabel = audioLabel,
                    providerRepoId = NxshaProvider.PROVIDER_ID,
                    providerRepoName = "Nxsha",
                    providerServerName = "Nxsha Direct",
                    downloadUrl = explicitDirectFileUrl,
                    isDirectFile = true,
                    fallbackUrl = "",
                    mimeType = mime,
                    isAuthorizedDirect = true
                )
            )
        }

        return emptyList()
    }

    fun resolveAudioTrackLabel(audioLangCode: String): String {
        return NxshaAudioPolicy.labelForCode(audioLangCode)
    }

    private fun sanitizeId(raw: String): String =
        raw.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "srv" }

    companion object {
        const val NXSHA_BASE_URL = "https://nxsha.space"

        const val DEFAULT_AUDIO_LANG = "hi"
        const val DEFAULT_SUBTITLE_LANG = "en"
        const val DEFAULT_QUALITY_CODE = "480p"
        const val DEFAULT_QUALITY_PREF = "auto"
        const val PRIORITY_AUTO_HINDI_FIRST = "auto_hindi_first"

        val DEFAULT_NXSHA_SERVERS = listOf(
            "MbPly-[Multi-Lang]",
            "AwsPly-[Multi-Lang]",
            "Nitro - [Multi-Lang]",
            "VidHindi",
            "CastVid",
            "StremFx"
        )

        private val TRUSTED_EMBED_DOMAIN_TOKENS = listOf(
            "nxsha.space",
            "nxsha",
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
            NxshaAudioPolicy.CODE_HINDI to NxshaAudioPolicy.LABEL_HINDI,
            NxshaAudioPolicy.CODE_ENG to NxshaAudioPolicy.LABEL_ENG,
            NxshaAudioPolicy.CODE_DEFAULT to NxshaAudioPolicy.LABEL_DEFAULT
        )

        val SUPPORTED_SUBTITLES = listOf(
            "en" to "English",
            "hi" to "Hindi",
            "off" to "Off",
            "" to "Auto"
        )

        val SUPPORTED_QUALITIES = listOf(
            "auto" to "Auto",
            "480p" to "480p",
            "720p" to "720p",
            "1080p" to "1080p",
            "2160p" to "4K"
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
            Triple("480p", "480p", "480p"),
            Triple("720p", "720p", "720p"),
            Triple("1080p", "1080p", "1080p"),
            Triple("2160p", "4K", "4K")
        )

        val MAX_QUALITY_PILLS = listOf(
            "480p" to "480p",
            "720p" to "720p",
            "1080p" to "1080p",
            "2160p" to "4K"
        )
    }
}
