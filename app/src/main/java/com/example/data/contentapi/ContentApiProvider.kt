package com.example.data.contentapi

import com.example.core.AppError
import com.example.core.AppErrorException
import com.example.data.playback.PlaybackProvider
import com.example.domain.provider.ProviderStreamResult
import com.example.domain.provider.StreamProvider
import com.example.model.DownloadOption
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.PlaybackServer
import com.example.model.SubtitleCandidate
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.Locale

/**
 * [StreamProvider] implementation backed by `/detail`, `/subject/play`, and `/subject/caption`.
 *
 * Protocol rules strictly observed:
 * - Series pass `se >= 1` and `ep >= 1` (`se=0&ep=0` returns empty resources on series).
 * - Movies pass `se = 0` and `ep = 0` (with automatic `se=1&ep=1` fallback if a title is indexed as episodic).
 * - Each `dubs` entry has its own `subjectId` and `detailPath` from `/detail` and is queried cleanly for truthful multi-language streams.
 * - Captions require the real `id` (`streamId`) and `format` from `/subject/play`.
 * - All stream & download requests include `Referer: https://mzfi.me/movies/<detailPath>` headers via [ContentApiMapper].
 */
class ContentApiProvider(
    private val repository: ContentApiRepository,
    private val playbackProvider: PlaybackProvider = PlaybackProvider()
) : StreamProvider {

    override val providerId: String = ContentApiConfig.PROVIDER_ID
    override val displayName: String = ContentApiConfig.PROVIDER_DISPLAY_NAME
    override val supportsDirectDownload: Boolean = true

    fun invalidatePlayCache(subjectId: String? = null) {
        repository.invalidatePlayCache(subjectId)
    }

    override suspend fun resolveStreams(
        media: MediaItem,
        seasonNumber: Int,
        episodeNumber: Int,
        preferredAudioLang: String
    ): Result<ProviderStreamResult> = coroutineScope {
        val identity = repository.findBestSubjectByTitle(media)
            ?: return@coroutineScope Result.failure(
                AppErrorException(AppError.ContentNotFound(media.resolvedExternalId.ifBlank { media.id }))
            )

        val (querySeason, queryEpisode) = if (media.mediaType == MediaType.SERIES) {
            seasonNumber.coerceAtLeast(1) to episodeNumber.coerceAtLeast(1)
        } else {
            0 to 0
        }

        val selfDubLangCode = identity.dubs.firstOrNull { it.second == identity.subjectId }?.first
            ?: ContentApiRepository.extractExplicitTitleLanguageCode(media.title)
        val primaryCode = ContentApiMapper.mapDubLanguageToCode(
            rawNameOrCode = selfDubLangCode ?: media.originalLanguage,
            explicitCode = selfDubLangCode
        )
        val primaryLabel = playbackProvider.resolveAudioTrackLabel(primaryCode)
            .ifBlank { ContentApiMapper.normalizeDisplayLanguageLabel(media.originalLanguage) }

        // Build targets ordered by priority (Hindi > English > Default), including primary subject + up to 4 top dubs
        val targets = linkedMapOf<String, Triple<String, String, String?>>()
        val primaryDetailPath = identity.dubDetailPaths[identity.subjectId] ?: identity.detailPath
        targets[identity.subjectId] = Triple(primaryCode, primaryLabel, primaryDetailPath)

        val prioritizedDubs = identity.dubs
            .filter { (_, dubSid) -> dubSid.isNotBlank() && dubSid != identity.subjectId }
            .sortedBy { (dubCode, _) -> ContentApiMapper.audioPriorityRank(dubCode, preferredAudioLang) }
        prioritizedDubs.take(4).forEach { (dubCode, dubSid) ->
            if (!targets.containsKey(dubSid)) {
                val dubLabel = playbackProvider.resolveAudioTrackLabel(dubCode)
                val dubPath = identity.dubDetailPaths[dubSid] ?: identity.detailPath
                targets[dubSid] = Triple(dubCode, dubLabel, dubPath)
            }
        }

        suspend fun fetchPlayWithFallback(sid: String, se: Int, ep: Int, path: String?): PlayDataDto? {
            val first = repository.getPlayStreams(
                subjectId = sid,
                season = se,
                episode = ep,
                detailPath = path
            )
            val hasStreams = !first?.streams.isNullOrEmpty() ||
                !first?.hls.isNullOrEmpty() ||
                !first?.dash.isNullOrEmpty() ||
                !first?.downloads.isNullOrEmpty() ||
                !first?.streamUrl.isNullOrBlank()
            if (hasStreams) return first

            // Automatic movie/series se/ep fallback if subjectType differed on upstream
            val (altSe, altEp) = if (se == 0 && ep == 0) (1 to 1) else (0 to 0)
            return repository.getPlayStreams(
                subjectId = sid,
                season = altSe,
                episode = altEp,
                detailPath = path
            ) ?: first
        }

        val bundles = targets.entries.map { (sid, meta) ->
            async {
                val playDto = fetchPlayWithFallback(
                    sid = sid,
                    se = querySeason,
                    ep = queryEpisode,
                    path = meta.third
                ) ?: return@async null
                val mapped = ContentApiMapper.mapPlayStreams(
                    media = media,
                    playData = playDto,
                    langCode = meta.first,
                    langLabel = meta.second,
                    playbackProvider = playbackProvider,
                    detailPath = meta.third
                )
                Triple(sid, meta.first, mapped)
            }
        }.awaitAll().filterNotNull()

        val allServers = mutableListOf<PlaybackServer>()
        val allDownloads = mutableListOf<DownloadOption>()
        val audioMap = linkedMapOf<String, String>()
        val qualityMap = linkedMapOf<String, String>()
        var firstSizeBytes = -1L
        var captionSeed: Triple<String, String, String>? = null // subjectId, streamId, format

        // Order bundles by audio priority: requested/Hindi > English > Default
        val sortedBundles = bundles.sortedBy { (_, langCode, _) ->
            ContentApiMapper.audioPriorityRank(langCode, preferredAudioLang)
        }

        sortedBundles.forEach { (sid, _, mapped) ->
            if (mapped.servers.isNotEmpty() || mapped.downloadOptions.isNotEmpty()) {
                allServers.addAll(mapped.servers)
                allDownloads.addAll(mapped.downloadOptions)
                mapped.audioOptions.forEach { (c, l) -> audioMap.putIfAbsent(c, l) }
                mapped.qualityOptions.forEach { (c, l) -> qualityMap.putIfAbsent(c, l) }
                if (firstSizeBytes <= 0L && mapped.primaryFileSizeBytes > 0L) {
                    firstSizeBytes = mapped.primaryFileSizeBytes
                }
                if (captionSeed == null && !mapped.primaryStreamId.isNullOrBlank()) {
                    captionSeed = Triple(sid, mapped.primaryStreamId, mapped.primaryFormat ?: "MP4")
                }
            }
        }

        val orderedAudioOptions = audioMap.entries
            .map { it.key to it.value }
            .sortedBy { (code, _) -> ContentApiMapper.audioPriorityRank(code, preferredAudioLang) }

        val dedupServers = allServers
            .distinctBy { "${it.streamUrl}_${it.audioPriorityLabel}_${it.resolutionLabel}" }
            .sortedWith(
                compareBy<PlaybackServer> {
                    val code = ContentApiMapper.mapDubLanguageToCode(it.audioPriorityLabel)
                    ContentApiMapper.audioPriorityRank(code, preferredAudioLang)
                }.thenBy {
                    ContentApiMapper.proximityTo480p(it.resolutionLabel)
                }
            )
            .mapIndexed { idx, srv -> srv.copy(isPrimaryMirror = idx == 0) }

        val dedupDownloads = allDownloads
            .distinctBy { "${it.resolutionCode}_${it.audioLabel}_${it.downloadUrl}" }
            .sortedWith(
                compareBy<DownloadOption> {
                    val code = ContentApiMapper.mapDubLanguageToCode(it.audioLabel)
                    ContentApiMapper.audioPriorityRank(code, preferredAudioLang)
                }.thenBy {
                    ContentApiMapper.proximityTo480p(it.resolutionCode)
                }
            )

        if (dedupServers.isEmpty() && dedupDownloads.isEmpty()) {
            return@coroutineScope Result.failure(
                AppErrorException(AppError.Empty("No active stream returned for ${media.title}"))
            )
        }

        val captions: List<SubtitleCandidate> = captionSeed?.let { (sid, streamId, fmt) ->
            val rawCaps = repository.getCaptions(
                format = fmt,
                streamId = streamId,
                subjectId = sid,
                detailPath = identity.dubDetailPaths[sid] ?: identity.detailPath
            )
            ContentApiMapper.mapCaptions(rawCaps)
        }.orEmpty()

        val sortedQualities = qualityMap.entries
            .map { it.key to it.value }
            .sortedWith(
                compareBy<Pair<String, String>> { ContentApiMapper.proximityTo480p(it.first) }
                    .thenBy { ContentApiMapper.resolutionHeight(it.first) }
            )

        val qualityList = buildList {
            sortedQualities.forEach { (code, label) -> add(code to label) }
            if (sortedQualities.size > 1) {
                val ladder = sortedQualities
                    .sortedBy { ContentApiMapper.resolutionHeight(it.first) }
                    .joinToString("/") { if (it.first == "2160p") "4K" else it.first }
                add("auto" to "Auto ($ladder)")
            }
        }

        Result.success(
            ProviderStreamResult(
                providerId = providerId,
                providerName = displayName,
                servers = dedupServers,
                downloadOptions = dedupDownloads,
                subtitles = captions,
                availableAudioOptions = orderedAudioOptions,
                availableQualityOptions = qualityList,
                matchedTitle = media.title,
                subjectId = identity.subjectId,
                directFileSizeBytes = firstSizeBytes,
                sourceTier = "Direct Stream"
            )
        )
    }

    override suspend fun resolveDownloads(
        media: MediaItem,
        seasonNumber: Int,
        episodeNumber: Int,
        preferredAudioLang: String
    ): Result<List<DownloadOption>> {
        return resolveStreams(media, seasonNumber, episodeNumber, preferredAudioLang)
            .mapCatching { result ->
                if (result.downloadOptions.isEmpty()) {
                    throw AppErrorException(AppError.Empty("No direct download returned"))
                }
                val cleanPref = preferredAudioLang.trim().lowercase(Locale.US)
                val targetLabel = playbackProvider.resolveAudioTrackLabel(cleanPref)
                val matching = result.downloadOptions.filter {
                    it.audioLabel.equals(targetLabel, ignoreCase = true)
                }
                matching.ifEmpty { result.downloadOptions }
            }
    }
}
