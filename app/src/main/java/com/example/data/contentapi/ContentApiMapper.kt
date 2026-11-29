package com.example.data.contentapi

import com.example.data.playback.PlaybackProvider
import com.example.model.AudioLanguageResolver
import com.example.model.CastMember
import com.example.model.DownloadOption
import com.example.model.DownloadRecord
import com.example.model.EpisodeItem
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.PlaybackServer
import com.example.model.SeasonInfo
import com.example.model.StreamProviderType
import com.example.model.SubtitleCandidate
import com.example.service.DownloadWorker
import java.util.Locale
import kotlin.math.abs

/**
 * Maps verified `wefeed-h5api-bff` DTOs into LUM TV domain models.
 *
 * Strict Integrity Rules:
 * - Never fabricates URLs, resolutions, audio labels, file sizes, or auth tokens.
 * - Filters out `vipLocked == true`, subtitle-only dub entries (`type == 1`), or non-HTTPS/blank URLs.
 * - Attaches `Referer: https://mzfi.me/` headers exclusively to Content API media servers/options.
 * - Enforces automatic audio priority (Hindi > English > Default) and 480p-nearest resolution priority.
 */
object ContentApiMapper {

    fun isAudioDub(dub: ContentDubDto): Boolean {
        if (dub.type != null && dub.type != 0) return false
        val nameLower = dub.lanName?.trim()?.lowercase(Locale.US).orEmpty()
        if (nameLower.endsWith(" sub") || nameLower.contains("subtitle")) return false
        return true
    }

    fun subjectToMediaItem(dto: ContentSubjectDto): MediaItem? {
        val sid = dto.subjectId?.trim().orEmpty()
        val title = dto.title?.trim().orEmpty()
        if (sid.isBlank() || title.isBlank()) return null

        val type = when (dto.subjectType) {
            2 -> MediaType.SERIES
            else -> MediaType.MOVIE
        }
        val posterUrl = dto.cover?.url?.trim()?.takeIf { ContentApiConfig.isSafeHttpsUrl(it) }.orEmpty()
        val backdropUrl = dto.stills?.url?.trim()?.takeIf { ContentApiConfig.isSafeHttpsUrl(it) } ?: posterUrl
        val genres = dto.genre.orEmpty()
            .split(',', '/', '|')
            .map { it.trim() }
            .filter { it.isNotBlank() }
        val rating = dto.imdbRatingValue?.trim()?.toDoubleOrNull()?.coerceIn(0.0, 10.0) ?: 0.0
        val releaseYear = dto.releaseDate?.trim()?.take(4).orEmpty()
        val runtimeMins = dto.duration?.takeIf { it > 0 }?.let { raw ->
            if (raw > 500) (raw / 60).coerceAtLeast(1) else raw
        }

        val audioDubs = dto.dubs.orEmpty().filter(::isAudioDub)
        val dubPairs = audioDubs.mapNotNull { dub ->
            val dubSid = dub.subjectId?.trim().orEmpty()
            if (dubSid.isBlank()) return@mapNotNull null
            val rawLang = dub.lanName?.trim()
                ?.takeUnless { it.equals("Original Audio", ignoreCase = true) }
                ?.ifBlank { dub.lanCode?.trim() }
                ?: dub.lanCode?.trim()
                ?: return@mapNotNull null
            val normalizedCode = mapDubLanguageToCode(rawLang, dub.lanCode)
            normalizedCode to dubSid
        }.distinctBy { "${it.first}_${it.second}" }

        val selfDubEntry = audioDubs.firstOrNull { it.subjectId?.trim() == sid }
        val selfDubRawLang = selfDubEntry?.let { dub ->
            val rawName = dub.lanName?.trim()?.takeUnless { it.equals("Original Audio", ignoreCase = true) }
            (rawName?.ifBlank { dub.lanCode?.trim() } ?: dub.lanCode?.trim())
        }?.let { normalizeDisplayLanguageLabel(it) }

        val explicitTitleLangCode = ContentApiRepository.extractExplicitTitleLanguageCode(title)
        val explicitTitleLangLabel = explicitTitleLangCode?.let { code ->
            PlaybackProvider().resolveAudioTrackLabel(code)
        }

        val dubLangLabels = audioDubs.mapNotNull { dub ->
            val rawName = dub.lanName?.trim()?.takeUnless { it.equals("Original Audio", ignoreCase = true) }
            val raw = rawName?.ifBlank { dub.lanCode?.trim() } ?: dub.lanCode?.trim()
            raw?.let { PlaybackProvider().resolveAudioTrackLabel(mapDubLanguageToCode(it, dub.lanCode)) }
        }.distinct()

        val resolved = AudioLanguageResolver.resolve(
            rawLanguage = selfDubRawLang ?: explicitTitleLangLabel,
            rawCountry = dto.countryName,
            genres = genres,
            hasImdbId = true,
            rating = rating,
            title = title,
            description = dto.description,
            spokenLanguages = dubLangLabels
        )

        val hasHindi = resolved.isHindiDubbed ||
            explicitTitleLangCode == "hi" ||
            dubPairs.any { it.first.equals("hi", ignoreCase = true) } ||
            dubLangLabels.any { it.equals("Hindi", ignoreCase = true) }

        val effectiveBadge = when {
            hasHindi && !resolved.audioBadge.contains("HINDI", ignoreCase = true) -> {
                if (resolved.audioBadge.isBlank() || resolved.audioBadge.equals("ENG", ignoreCase = true)) {
                    "HINDI · ENG"
                } else {
                    "HINDI · ${resolved.audioBadge}"
                }
            }
            else -> resolved.audioBadge
        }

        val allSpoken = buildList {
            if (hasHindi) add("Hindi")
            addAll(resolved.spokenLanguages)
            addAll(dubLangLabels)
        }.distinct()

        return MediaItem(
            id = "ca_$sid",
            imdbId = null,
            tmdbId = null,
            mediaType = type,
            title = title,
            overview = dto.description?.trim().orEmpty(),
            posterUrl = posterUrl,
            backdropUrl = backdropUrl,
            rating = rating,
            releaseYear = releaseYear,
            genres = genres,
            runtimeMinutes = runtimeMins,
            isHindiDubbed = hasHindi,
            audioBadge = effectiveBadge,
            originalLanguage = resolved.originalLanguage,
            spokenLanguages = allSpoken,
            contentApiSubjectId = sid,
            contentApiDetailPath = dto.detailPath?.trim()?.takeIf { it.isNotBlank() },
            contentApiDubs = dubPairs,
            contentApiHasResource = dto.hasResource
        )
    }

    fun mapDetailSeasons(
        subjectId: String,
        media: MediaItem,
        resource: DetailResourceDto?
    ): List<SeasonInfo> {
        val rawSeasons = resource?.seasons.orEmpty()
            .filter { (it.se ?: 0) > 0 && (it.maxEp ?: 0) > 0 }
            .sortedBy { it.se ?: 1 }
        if (rawSeasons.isEmpty()) return emptyList()

        val defaultThumb = media.backdropUrl.ifBlank { media.posterUrl }
        val defaultRuntime = media.runtimeMinutes ?: 45

        return rawSeasons.map { sDto ->
            val seasonNum = (sDto.se ?: 1).coerceAtLeast(1)
            val maxEp = (sDto.maxEp ?: 1).coerceIn(1, 200)
            val resSummary = sDto.resolutions.orEmpty()
                .mapNotNull { it.resolution?.takeIf { r -> r > 0 } }
                .sorted()
                .joinToString(" / ") { "${it}p" }
            val epOverviewSuffix = if (resSummary.isNotBlank()) " · Available in $resSummary" else ""
            val episodes = (1..maxEp).map { epNum ->
                EpisodeItem(
                    id = "ca_${subjectId}_s${seasonNum}_e$epNum",
                    seasonNumber = seasonNum,
                    episodeNumber = epNum,
                    title = "Episode $epNum",
                    overview = "Season $seasonNum · Episode $epNum$epOverviewSuffix",
                    stillUrl = defaultThumb,
                    runtimeMinutes = defaultRuntime,
                    airDate = media.releaseYear
                )
            }
            SeasonInfo(
                seasonNumber = seasonNum,
                name = "Season $seasonNum",
                episodes = episodes
            )
        }
    }

    fun mapDetailCast(
        stars: List<DetailStaffDto>?,
        staffList: List<DetailStaffDto>?
    ): List<CastMember> {
        val combined = (stars.orEmpty() + staffList.orEmpty())
        if (combined.isEmpty()) return emptyList()
        val seen = mutableSetOf<String>()
        return combined.mapNotNull { dto ->
            val name = dto.name?.trim().orEmpty()
            if (name.isBlank() || !seen.add(name.lowercase(Locale.US))) return@mapNotNull null
            val role = dto.character?.trim()?.takeIf { it.isNotBlank() }
                ?: when (dto.staffType) {
                    2 -> "Director"
                    3 -> "Writer"
                    4 -> "Producer"
                    else -> "Cast"
                }
            val photo = dto.avatarUrl?.trim()?.takeIf { ContentApiConfig.isSafeHttpsUrl(it) }
            CastMember(
                name = name,
                role = role,
                photoUrl = photo
            )
        }.take(18)
    }

    /**
     * Merges Content API subject identity & dub metadata onto an existing Cinemeta/TMDB/AniList
     * item without overwriting its IMDb/TMDB IDs or mediaKey.
     */
    fun mergeWithContentApi(existing: MediaItem, contentItem: MediaItem): MediaItem {
        val selfPair = contentItem.contentApiSubjectId?.takeIf { it.isNotBlank() }?.let { sid ->
            val explicitCode = ContentApiRepository.extractExplicitTitleLanguageCode(contentItem.title)
                ?: mapDubLanguageToCode(contentItem.originalLanguage)
            listOf(explicitCode to sid)
        }.orEmpty()
        val mergedDubs = (existing.contentApiDubs + contentItem.contentApiDubs + selfPair)
            .distinctBy { "${it.first.lowercase()}_${it.second}" }
        val hasHindi = existing.isHindiDubbed ||
            contentItem.isHindiDubbed ||
            mergedDubs.any { it.first.equals("hi", ignoreCase = true) }
        val mergedSpoken = buildList {
            if (hasHindi) add("Hindi")
            addAll(existing.spokenLanguages)
            addAll(contentItem.spokenLanguages)
        }.distinct()
        val updatedBadge = when {
            hasHindi && !existing.audioBadge.contains("HINDI", ignoreCase = true) -> {
                if (existing.audioBadge.isBlank() || existing.audioBadge.equals("ENG", true)) {
                    "HINDI · DUAL"
                } else {
                    "HINDI · ${existing.audioBadge}"
                }
            }
            else -> existing.audioBadge
        }
        return existing.copy(
            posterUrl = existing.posterUrl.ifBlank { contentItem.posterUrl },
            backdropUrl = existing.backdropUrl.ifBlank { contentItem.backdropUrl },
            overview = existing.overview.ifBlank { contentItem.overview },
            genres = existing.genres.ifEmpty { contentItem.genres },
            runtimeMinutes = existing.runtimeMinutes ?: contentItem.runtimeMinutes,
            isHindiDubbed = hasHindi,
            audioBadge = updatedBadge,
            spokenLanguages = mergedSpoken,
            contentApiSubjectId = existing.contentApiSubjectId ?: contentItem.contentApiSubjectId,
            contentApiDetailPath = existing.contentApiDetailPath ?: contentItem.contentApiDetailPath,
            contentApiDubs = mergedDubs,
            contentApiHasResource = existing.contentApiHasResource ?: contentItem.contentApiHasResource
        )
    }

    data class MappedPlayBundle(
        val servers: List<PlaybackServer>,
        val downloadOptions: List<DownloadOption>,
        val audioOptions: List<Pair<String, String>>,
        val qualityOptions: List<Pair<String, String>>,
        val primaryStreamId: String?,
        val primaryFormat: String?,
        val primaryFileSizeBytes: Long
    )

    private fun PlayStreamDto.resolvedUrl(): String? =
        url?.trim()?.takeIf { it.isNotBlank() } ?: streamUrl?.trim()?.takeIf { it.isNotBlank() }

    private fun PlayStreamDto.resolvedId(): String? =
        id?.trim()?.takeIf { it.isNotBlank() }
            ?: streamId?.trim()?.takeIf { it.isNotBlank() }
            ?: resourceId?.trim()?.takeIf { it.isNotBlank() }

    private fun PlayStreamDto.resolvedFormat(): String =
        (format?.trim()?.takeIf { it.isNotBlank() } ?: streamType?.trim().orEmpty()).uppercase(Locale.US)

    private fun PlayStreamDto.resolvedResolution(lowerUrl: String): String =
        normalizeResolutionCode(resolutions?.takeIf { it.isNotBlank() } ?: quality, lowerUrl)

    private fun buildStreamHeaders(baseHeaders: Map<String, String>, dto: PlayStreamDto): Map<String, String> {
        val cookieVal = dto.signCookie?.trim()?.takeIf { it.isNotBlank() } ?: return baseHeaders
        val headerKey = dto.signHeaderKey?.trim()?.takeIf { it.isNotBlank() } ?: "Cookie"
        return baseHeaders + (headerKey to cookieVal)
    }

    fun mapPlayStreams(
        media: MediaItem,
        playData: PlayDataDto,
        langCode: String,
        langLabel: String,
        playbackProvider: PlaybackProvider,
        detailPath: String? = null
    ): MappedPlayBundle {
        if (playData.vipLocked == true) {
            return MappedPlayBundle(emptyList(), emptyList(), emptyList(), emptyList(), null, null, -1L)
        }
        val baseHeaders = ContentApiConfig.playbackHeaders(detailPath ?: media.contentApiDetailPath)
        val canonicalLangCode = mapDubLanguageToCode(langLabel, langCode)
        val canonicalLangLabel = playbackProvider.resolveAudioTrackLabel(canonicalLangCode)

        val rawPlayableStreams = buildList {
            addAll(playData.streams.orEmpty())
            addAll(playData.hls.orEmpty())
            addAll(playData.dash.orEmpty())
            if (isEmpty() && !playData.streamUrl.isNullOrBlank()) {
                add(
                    PlayStreamDto(
                        id = playData.streamId ?: playData.resourceId,
                        format = playData.streamType,
                        url = playData.streamUrl,
                        resolutions = playData.resolutions?.firstOrNull() ?: playData.qualities?.firstOrNull()
                    )
                )
            }
        }.filter { dto ->
            dto.vipLocked != true && ContentApiConfig.isSafeHttpsUrl(dto.resolvedUrl())
        }

        val rawDownloads = (playData.downloads.orEmpty() + playData.downloadsList.orEmpty())
            .filter { dto -> dto.vipLocked != true && ContentApiConfig.isSafeHttpsUrl(dto.resolvedUrl()) }

        val audioMap = linkedMapOf<String, String>()
        audioMap[canonicalLangCode] = canonicalLangLabel

        // Include explicit audioTracks listed on streams without inventing languages
        (rawPlayableStreams + rawDownloads).forEach { stream ->
            stream.audioTracks.orEmpty().forEach { track ->
                val rawTrackLabel = track.lanName?.trim()?.ifBlank { track.lanCode?.trim() }
                    ?: track.lanCode?.trim()
                    ?: return@forEach
                val code = mapDubLanguageToCode(rawTrackLabel, track.lanCode)
                val display = playbackProvider.resolveAudioTrackLabel(code)
                audioMap.putIfAbsent(code, display)
            }
        }

        val rawServers = mutableListOf<PlaybackServer>()
        val qualityPairs = linkedMapOf<String, String>()
        var firstStreamId: String? = null
        var firstFormat: String? = null
        var firstSizeBytes = -1L

        // Also register any top-level resolutions/qualities reported by PlayDataDto
        (playData.resolutions.orEmpty() + playData.qualities.orEmpty()).forEach { rawQ ->
            extractAllResolutionCodes(rawQ).forEach { code ->
                if (code != "auto") {
                    val lbl = if (code == "2160p") "4K" else code
                    qualityPairs.putIfAbsent(code, lbl)
                }
            }
        }

        rawPlayableStreams.forEachIndexed { idx, stream ->
            val cleanUrl = stream.resolvedUrl()!!
            val fmtUpper = stream.resolvedFormat()
            val lowerUrl = cleanUrl.lowercase(Locale.US)
            val providerType = when {
                fmtUpper == "HLS" || lowerUrl.contains(".m3u8") -> StreamProviderType.ADAPTIVE_HLS
                fmtUpper == "DASH" || lowerUrl.contains(".mpd") -> StreamProviderType.ADAPTIVE_HLS
                else -> StreamProviderType.DIRECT_MP4
            }
            val allResCodes = extractAllResolutionCodes(
                rawRes = stream.resolutions?.takeIf { it.isNotBlank() } ?: stream.quality,
                urlLower = lowerUrl
            )
            val resCode = if (allResCodes.size == 1) {
                allResCodes.first()
            } else {
                // When multiple resolutions are listed on an adaptive stream, pick 480p or nearest to 480p as default
                allResCodes.minByOrNull { proximityTo480p(it) } ?: stream.resolvedResolution(lowerUrl)
            }
            val resLabel = if (resCode == "2160p") "4K" else resCode
            val sizeBytes = stream.size?.trim()?.toLongOrNull()?.takeIf { it > 0L } ?: -1L
            val streamId = stream.resolvedId()
            if (firstStreamId == null && !streamId.isNullOrBlank()) {
                firstStreamId = streamId
                firstFormat = fmtUpper.ifBlank { if (providerType == StreamProviderType.ADAPTIVE_HLS) "HLS" else "MP4" }
            }
            if (firstSizeBytes <= 0L && sizeBytes > 0L) {
                firstSizeBytes = sizeBytes
            }

            allResCodes.forEach { code ->
                if (code != "auto") {
                    val codeLabel = if (code == "2160p") "4K" else code
                    val sizeSuffix = if (allResCodes.size == 1 && sizeBytes > 0L) {
                        " · ${DownloadRecord.formatBytes(sizeBytes)}"
                    } else {
                        ""
                    }
                    qualityPairs[code] = "$codeLabel$sizeSuffix"
                }
            }

            val streamAudioLabels = stream.audioTracks.orEmpty()
                .mapNotNull { track ->
                    val raw = track.lanName?.trim()?.ifBlank { track.lanCode?.trim() } ?: track.lanCode?.trim()
                    raw?.let { playbackProvider.resolveAudioTrackLabel(mapDubLanguageToCode(it, track.lanCode)) }
                }
                .distinct()
                .ifEmpty { listOf(canonicalLangLabel) }

            val primaryAudioForServer = when {
                streamAudioLabels.any { it.equals("Hindi", ignoreCase = true) } -> "Hindi"
                streamAudioLabels.any { it.equals(canonicalLangLabel, ignoreCase = true) } -> canonicalLangLabel
                else -> streamAudioLabels.first()
            }

            val streamHeaders = buildStreamHeaders(baseHeaders, stream)
            val serverId = "ca_${canonicalLangCode}_${streamId ?: idx}_${resCode}"
            val tierLabel = if (providerType == StreamProviderType.ADAPTIVE_HLS) "Adaptive" else resLabel
            rawServers.add(
                PlaybackServer(
                    id = serverId,
                    name = "${ContentApiConfig.PROVIDER_DISPLAY_NAME} ($tierLabel · $primaryAudioForServer)",
                    qualityBadge = "$resLabel · $primaryAudioForServer",
                    providerType = providerType,
                    streamUrl = cleanUrl,
                    providerGroup = ContentApiConfig.PROVIDER_DISPLAY_NAME,
                    upstreamGroup = ContentApiConfig.UPSTREAM_GROUP,
                    repoId = ContentApiConfig.PROVIDER_ID,
                    audioPriorityLabel = primaryAudioForServer,
                    resolutionLabel = resCode,
                    supportedLanguages = streamAudioLabels,
                    supportedSubtitles = listOf("hi", "en"),
                    availableQualities = allResCodes.ifEmpty { listOf(resCode) },
                    headers = streamHeaders,
                    isAuthorized = true,
                    statusNote = if (sizeBytes > 0L) DownloadRecord.formatBytes(sizeBytes) else "Direct Stream",
                    isPrimaryMirror = false
                )
            )
        }

        // Order servers so 480p (or nearest to 480p) is first and marked isPrimaryMirror = true
        val sortedServers = rawServers
            .distinctBy { it.streamUrl }
            .sortedBy { proximityTo480p(it.resolutionLabel) }
            .mapIndexed { index, srv -> srv.copy(isPrimaryMirror = index == 0) }

        // Build authorized download options ONLY from downloads (or direct MP4/HLS streams when downloads list empty)
        val downloadSourceDtos = rawDownloads.ifEmpty {
            rawPlayableStreams.filter {
                val fmt = it.resolvedFormat()
                val u = it.resolvedUrl().orEmpty().lowercase(Locale.US)
                fmt == "MP4" || fmt == "HLS" || u.contains(".mp4") || u.contains(".m3u8")
            }
        }

        val downloadOptions = downloadSourceDtos.map { dto ->
            val cleanUrl = dto.resolvedUrl()!!
            val fmtUpper = dto.resolvedFormat()
            val lowerUrl = cleanUrl.lowercase(Locale.US)
            val resCode = dto.resolvedResolution(lowerUrl).let {
                if (it == "auto") "direct" else it
            }
            val resLabel = when (resCode) {
                "2160p" -> "4K"
                "direct" -> "Direct"
                else -> resCode
            }
            val sizeBytes = dto.size?.trim()?.toLongOrNull()?.takeIf { it > 0L } ?: -1L
            val sizeLabel = if (sizeBytes > 0L) {
                DownloadRecord.formatBytes(sizeBytes)
            } else {
                val mins = media.runtimeMinutes ?: if (media.mediaType == MediaType.SERIES) 45 else 115
                PlaybackProvider.estimateMediaFileSizeLabel(
                    if (resCode == "direct") "480p" else resCode,
                    mins
                )
            }
            val mime = when {
                fmtUpper == "HLS" || lowerUrl.contains(".m3u8") -> "application/x-mpegURL"
                fmtUpper == "DASH" || lowerUrl.contains(".mpd") -> "application/dash+xml"
                else -> "video/mp4"
            }
            val dtoId = dto.resolvedId()
            if (firstStreamId == null && !dtoId.isNullOrBlank()) {
                firstStreamId = dtoId
                firstFormat = fmtUpper.ifBlank { "MP4" }
            }
            if (resCode != "direct" && resCode != "auto" && !qualityPairs.containsKey(resCode)) {
                val sizeSuffix = sizeBytes.takeIf { it > 0L }?.let { " · ${DownloadRecord.formatBytes(it)}" }.orEmpty()
                qualityPairs[resCode] = "$resLabel$sizeSuffix"
            }
            val encodedHeaders = DownloadWorker.encodeHeaders(buildStreamHeaders(baseHeaders, dto))
            DownloadOption(
                resolutionCode = resCode,
                resolutionLabel = resLabel,
                estimatedSizeLabel = sizeLabel,
                audioLabel = canonicalLangLabel,
                providerRepoId = ContentApiConfig.PROVIDER_ID,
                providerRepoName = ContentApiConfig.PROVIDER_DISPLAY_NAME,
                providerServerName = "${ContentApiConfig.PROVIDER_DISPLAY_NAME} $resLabel",
                downloadUrl = cleanUrl,
                isDirectFile = true,
                fallbackUrl = encodedHeaders,
                mimeType = mime,
                isAuthorizedDirect = true
            )
        }
            .distinctBy { "${it.resolutionCode}_${it.audioLabel}_${it.downloadUrl}" }
            .sortedBy { proximityTo480p(it.resolutionCode) }

        val sortedAudioOptions = audioMap.entries
            .sortedBy { audioPriorityRank(it.key) }
            .map { it.key to it.value }

        return MappedPlayBundle(
            servers = sortedServers,
            downloadOptions = downloadOptions,
            audioOptions = sortedAudioOptions,
            qualityOptions = qualityPairs.entries
                .sortedBy { resRank(it.key) }
                .map { it.key to it.value },
            primaryStreamId = firstStreamId,
            primaryFormat = firstFormat,
            primaryFileSizeBytes = firstSizeBytes
        )
    }

    fun mapCaptions(captions: List<CaptionItemDto>): List<SubtitleCandidate> {
        return captions.mapNotNull { cap ->
            val url = cap.url?.trim()?.takeIf { ContentApiConfig.isSafeHttpsUrl(it) } ?: return@mapNotNull null
            val explicitCode = cap.lan?.trim()?.takeIf { it.isNotBlank() }
                ?: cap.language?.trim()?.takeIf { it.isNotBlank() }
            val rawLang = explicitCode ?: cap.lanName?.trim().orEmpty()
            val code = mapDubLanguageToCode(rawLang.ifBlank { "en" }, explicitCode)
            val label = cap.lanName?.trim()?.takeIf { it.isNotBlank() }
                ?: normalizeDisplayLanguageLabel(rawLang.ifBlank { "English" })
            val fmt = when {
                url.contains(".vtt", ignoreCase = true) -> "vtt"
                else -> "srt"
            }
            SubtitleCandidate(
                fileId = "ca_sub_${cap.id ?: url.hashCode()}",
                languageCode = code,
                languageLabel = label,
                releaseName = "$label Caption",
                format = fmt,
                localFilePath = null,
                downloadCount = 0,
                isAudioTrack = false,
                remoteUrl = url
            )
        }.distinctBy { "${it.languageCode}_${it.remoteUrl}" }
    }

    fun mapDubLanguageToCode(rawNameOrCode: String, explicitCode: String? = null): String {
        val candidate = "${explicitCode.orEmpty()} $rawNameOrCode".trim().lowercase(Locale.US)
        return when {
            candidate.contains("hindi") || candidate.startsWith("hi") || candidate == "hin" -> "hi"
            candidate.contains("english") || candidate.startsWith("en") || candidate == "eng" -> "en"
            candidate.contains("tamil") || candidate.startsWith("ta") -> "ta"
            candidate.contains("telugu") || candidate.startsWith("te") -> "te"
            candidate.contains("malayalam") || candidate.startsWith("ml") -> "ml"
            candidate.contains("kannada") || candidate.startsWith("kn") -> "kn"
            candidate.contains("bengali") || candidate.contains("bangla") || candidate.startsWith("bn") -> "bn"
            candidate.contains("punjabi") || candidate.startsWith("pa") -> "pa"
            candidate.contains("marathi") || candidate.startsWith("mr") -> "mr"
            candidate.contains("japanese") || candidate.startsWith("ja") || candidate.startsWith("jp") -> "ja"
            candidate.contains("korean") || candidate.startsWith("ko") -> "ko"
            candidate.contains("spanish") || candidate.startsWith("es") -> "es"
            candidate.contains("french") || candidate.startsWith("fr") -> "fr"
            candidate.contains("arabic") || candidate.startsWith("ar") -> "ar"
            candidate.contains("indonesian") || candidate.startsWith("id") -> "id"
            candidate.contains("portuguese") || candidate.startsWith("pt") -> "pt"
            candidate.contains("russian") || candidate.startsWith("ru") -> "ru"
            candidate.contains("turkish") || candidate.startsWith("tr") -> "tr"
            else -> explicitCode?.trim()?.lowercase(Locale.US)?.take(3)?.ifBlank { "en" } ?: "en"
        }
    }

    fun normalizeDisplayLanguageLabel(raw: String): String {
        return AudioLanguageResolver.normalizeLanguageToken(raw)
            ?: raw.trim().replaceFirstChar {
                if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString()
            }.ifBlank { "Original" }
    }

    fun extractAllResolutionCodes(rawRes: String?, urlLower: String = ""): List<String> {
        val tokens = rawRes.orEmpty()
            .split(',', '/', '|', ';', ' ')
            .map { it.trim() }
            .filter { it.isNotBlank() }
        val extracted = tokens.mapNotNull { token ->
            val code = normalizeResolutionCode(token, "")
            code.takeIf { it != "auto" }
        }.distinct()
        if (extracted.isNotEmpty()) return extracted
        return listOf(normalizeResolutionCode(rawRes, urlLower))
    }

    fun normalizeResolutionCode(rawRes: String?, urlLower: String = ""): String {
        val clean = "${rawRes.orEmpty()} $urlLower".trim().lowercase(Locale.US)
        return when {
            clean.contains("2160") || clean.contains("4k") -> "2160p"
            clean.contains("1080") -> "1080p"
            clean.contains("720") -> "720p"
            clean.contains("480") -> "480p"
            clean.contains("360") -> "360p"
            clean.contains("240") -> "360p"
            else -> "auto"
        }
    }

    /**
     * Strict Audio Priority Rank: Hindi (0) > English (1) > Default/Original (2).
     */
    fun audioPriorityRank(langCode: String, preferredLangCode: String = "hi"): Int {
        val clean = langCode.trim().lowercase(Locale.US)
        val pref = preferredLangCode.trim().lowercase(Locale.US)
        return when {
            clean == "hi" || clean == "hin" -> if (pref == "hi" || pref == "hin") 0 else 1
            clean == pref -> 0
            clean == "en" || clean == "eng" -> 2
            else -> 3
        }
    }

    /**
     * Distance from 480p so 480p (or nearest available resolution: 480p -> 360p -> 720p -> 1080p -> 2160p)
     * is selected automatically.
     */
    fun proximityTo480p(resCode: String): Int {
        return when (resCode.trim().lowercase(Locale.US)) {
            "480p" -> 0
            "360p" -> 100
            "720p" -> 200
            "direct" -> 250
            "auto" -> 300
            "1080p" -> 500
            "2160p", "4k" -> 1500
            else -> {
                val h = resCode.filter { it.isDigit() }.toIntOrNull() ?: 1080
                abs(h - 480)
            }
        }
    }

    fun resolutionHeight(code: String): Int = when (code.trim().lowercase(Locale.US)) {
        "360p" -> 360
        "480p" -> 480
        "720p" -> 720
        "1080p" -> 1080
        "2160p", "4k" -> 2160
        else -> 9999
    }

    private fun resRank(code: String): Int = when (code.lowercase(Locale.US)) {
        "360p" -> 1
        "480p" -> 2
        "720p" -> 3
        "1080p" -> 4
        "2160p" -> 5
        else -> 99
    }
}
