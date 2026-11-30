package com.example.vega

import com.example.data.playback.NxshaAudioPolicy
import com.example.model.DownloadOption
import com.example.model.PlaybackServer
import com.example.model.StreamProviderType
import com.example.model.SubtitleCandidate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.Locale

/**
 * Isolated Vega Proof-of-Concept orchestration engine.
 *
 * Enforces:
 * 1. Strict dual-switch isolation: streaming uses ONLY providers where `streamingEnabled == true`,
 *    downloading uses ONLY providers where `downloadingEnabled == true` (zero cross-fallback).
 * 2. Audio priority (`Hindi > English > Original/Source`) for separate dubbed releases
 *    without confusing subtitles with spoken audio.
 * 3. Resolution targeting (`>= 480p` preferred first, stepping up or falling back to `360p` only when needed).
 * 4. Safe format routing into LUMTV's existing Media3 ExoPlayer and DownloadWorker.
 */
class VegaEngineService(
    private val jsRuntime: VegaJsRuntime = VegaJsRuntime(),
    private val httpClient: OkHttpClient = VegaJsRuntime.defaultVegaOkHttpClient()
) {

    suspend fun fetchLiveManifest(
        manifestUrl: String = OFFICIAL_VEGA_MANIFEST_URL
    ): Result<List<VegaProviderManifestEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(manifestUrl)
                .header("Accept", "application/json")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("HTTP ${resp.code} fetching Vega manifest")
                }
                val body = resp.body?.string().orEmpty()
                parseManifestJson(body)
            }
        }
    }

    fun filterEnabledProviders(
        providers: List<VegaProviderManifestEntry>,
        switches: Map<String, VegaProviderSwitchState>,
        mode: VegaUsageMode
    ): List<VegaProviderManifestEntry> {
        return providers.filter { entry ->
            if (entry.disabled) return@filter false
            val state = switches[entry.value] ?: VegaProviderSwitchState(entry.value)
            when (mode) {
                VegaUsageMode.STREAMING -> state.streamingEnabled
                VegaUsageMode.DOWNLOADING -> state.downloadingEnabled
            }
        }
    }

    /**
     * Resolves playable Media3 streams from [providerEntry] ONLY when its Streaming switch is ON.
     * Never falls back to a provider whose streaming switch is OFF.
     */
    suspend fun resolveForStreaming(
        providerEntry: VegaProviderManifestEntry,
        switchState: VegaProviderSwitchState,
        scriptSource: String,
        meta: VegaMeta,
        preferredAudioLang: String = "hi",
        preferredQuality: String = "480p",
        manualReleaseIndex: Int? = null
    ): Result<VegaResolvedBundle> {
        if (providerEntry.disabled) {
            return Result.failure(IllegalStateException("${providerEntry.displayName} is disabled in manifest"))
        }
        if (!switchState.streamingEnabled) {
            return Result.failure(
                IllegalStateException("${providerEntry.displayName} streaming switch is OFF (no fallback allowed)")
            )
        }
        return resolveForMode(
            providerEntry = providerEntry,
            mode = VegaUsageMode.STREAMING,
            scriptSource = scriptSource,
            meta = meta,
            preferredAudioLang = preferredAudioLang,
            preferredQuality = preferredQuality,
            manualReleaseIndex = manualReleaseIndex
        )
    }

    /**
     * Resolves downloadable files from [providerEntry] ONLY when its Downloading switch is ON.
     * Never falls back to a provider whose downloading switch is OFF.
     */
    suspend fun resolveForDownloading(
        providerEntry: VegaProviderManifestEntry,
        switchState: VegaProviderSwitchState,
        scriptSource: String,
        meta: VegaMeta,
        preferredAudioLang: String = "hi",
        preferredQuality: String = "480p",
        manualReleaseIndex: Int? = null
    ): Result<VegaResolvedBundle> {
        if (providerEntry.disabled) {
            return Result.failure(IllegalStateException("${providerEntry.displayName} is disabled in manifest"))
        }
        if (!switchState.downloadingEnabled) {
            return Result.failure(
                IllegalStateException("${providerEntry.displayName} downloading switch is OFF (no fallback allowed)")
            )
        }
        return resolveForMode(
            providerEntry = providerEntry,
            mode = VegaUsageMode.DOWNLOADING,
            scriptSource = scriptSource,
            meta = meta,
            preferredAudioLang = preferredAudioLang,
            preferredQuality = preferredQuality,
            manualReleaseIndex = manualReleaseIndex
        )
    }

    private suspend fun resolveForMode(
        providerEntry: VegaProviderManifestEntry,
        mode: VegaUsageMode,
        scriptSource: String,
        meta: VegaMeta,
        preferredAudioLang: String,
        preferredQuality: String,
        manualReleaseIndex: Int?
    ): Result<VegaResolvedBundle> {
        val rankedGroups = rankReleaseGroups(meta.linkList, preferredAudioLang)
        if (rankedGroups.isEmpty()) {
            return Result.failure(IllegalStateException("No playable release groups returned by ${providerEntry.displayName}"))
        }
        val selectedGroup = if (manualReleaseIndex != null && manualReleaseIndex in meta.linkList.indices) {
            meta.linkList[manualReleaseIndex]
        } else {
            rankedGroups.first().first
        }
        val releaseAudio = classifyReleaseAudio(
            title = selectedGroup.title,
            fallbackOriginalLang = "Original Audio"
        )

        val targetLink = selectedGroup.directLinks.firstOrNull()?.link
            ?.takeIf { it.isNotBlank() }
            ?: selectedGroup.episodesLink.takeIf { it.isNotBlank() }
            ?: return Result.failure(IllegalStateException("Selected release has no resolvable link"))

        val extracted = jsRuntime.executeGetStream(
            providerId = providerEntry.value,
            scriptSource = scriptSource,
            link = targetLink,
            type = meta.type,
            isDownload = (mode == VegaUsageMode.DOWNLOADING),
            releaseTitle = selectedGroup.title
        ).getOrElse { return Result.failure(it) }

        val rejected = mutableListOf<String>()
        val sortedStreams = rankStreamsByResolution(extracted, preferredQuality)

        val servers = mutableListOf<PlaybackServer>()
        val downloadOptions = mutableListOf<DownloadOption>()
        val subtitles = mutableListOf<SubtitleCandidate>()

        sortedStreams.forEachIndexed { idx, stream ->
            stream.subtitles.forEachIndexed { subIdx, sub ->
                subtitles.add(
                    SubtitleCandidate(
                        fileId = "vega_${providerEntry.value}_${idx}_$subIdx",
                        languageCode = sub.language.ifBlank { "en" },
                        languageLabel = sub.title.ifBlank { sub.language.ifBlank { "Subtitle" } },
                        releaseName = "${providerEntry.displayName} · ${stream.server}",
                        format = sub.format.ifBlank { "srt" },
                        isAudioTrack = false,
                        remoteUrl = sub.uri
                    )
                )
            }

            if (!stream.isDirectPlayableInMedia3) {
                rejected.add("${stream.server}: unsupported non-direct link (${stream.type})")
                return@forEachIndexed
            }

            val resCode = normalizeResolutionCode(stream.quality.ifBlank { preferredQuality })
            val resLabel = if (resCode == "2160p") "4K" else resCode
            val providerType = when {
                stream.normalizedType in setOf("m3u8", "hls") || stream.link.lowercase().contains(".m3u8") ->
                    StreamProviderType.ADAPTIVE_HLS
                else -> StreamProviderType.DIRECT_MP4
            }

            if (mode == VegaUsageMode.STREAMING) {
                servers.add(
                    PlaybackServer(
                        id = "vega_${providerEntry.value}_${idx}_${stream.server.lowercase().replace(Regex("[^a-z0-9]+"), "_")}",
                        name = "${providerEntry.displayName} · ${stream.server}",
                        qualityBadge = "$resLabel · ${releaseAudio.label}",
                        providerType = providerType,
                        streamUrl = stream.link,
                        providerGroup = "Vega (${providerEntry.displayName})",
                        upstreamGroup = "vega_${providerEntry.value}",
                        repoId = "vega_${providerEntry.value}",
                        audioPriorityLabel = releaseAudio.label,
                        resolutionLabel = resLabel,
                        supportedLanguages = listOf(releaseAudio.label),
                        supportedSubtitles = stream.subtitles.map { it.language }.distinct(),
                        availableQualities = listOf(resCode),
                        subtitleUrl = stream.subtitles.firstOrNull()?.uri,
                        headers = stream.headers,
                        statusNote = "Vega POC · ${stream.normalizedType.uppercase(Locale.US)}",
                        isPrimaryMirror = idx == 0,
                        supportsDownload = stream.isDownloadableByWorkManager
                    )
                )
            } else {
                if (!stream.isDownloadableByWorkManager) {
                    rejected.add("${stream.server}: DASH/non-downloadable stream rejected for WorkManager")
                    return@forEachIndexed
                }
                val mime = when {
                    stream.normalizedType in setOf("m3u8", "hls") || stream.link.lowercase().contains(".m3u8") ->
                        "application/x-mpegURL"
                    stream.normalizedType == "mkv" || stream.link.lowercase().contains(".mkv") ->
                        "video/x-matroska"
                    stream.normalizedType == "webm" || stream.link.lowercase().contains(".webm") ->
                        "video/webm"
                    else -> "video/mp4"
                }
                downloadOptions.add(
                    DownloadOption(
                        resolutionCode = resCode,
                        resolutionLabel = resLabel,
                        estimatedSizeLabel = "Direct · $resLabel",
                        audioLabel = releaseAudio.label,
                        providerRepoId = "vega_${providerEntry.value}",
                        providerRepoName = providerEntry.displayName,
                        providerServerName = stream.server,
                        downloadUrl = stream.link,
                        isDirectFile = true,
                        fallbackUrl = "",
                        mimeType = mime,
                        isAuthorizedDirect = true,
                        isNxshaInPlayerDownload = false
                    )
                )
            }
        }

        return Result.success(
            VegaResolvedBundle(
                providerId = providerEntry.value,
                providerName = providerEntry.displayName,
                mode = mode,
                streams = sortedStreams,
                playbackServers = servers,
                downloadOptions = downloadOptions,
                subtitles = subtitles.distinctBy { it.remoteUrl },
                rejectedNotes = rejected
            )
        )
    }

    companion object {
        const val OFFICIAL_VEGA_MANIFEST_URL =
            "https://raw.githubusercontent.com/Zenda-Cross/vega-providers/main/manifest.json"

        fun parseManifestJson(rawJson: String): List<VegaProviderManifestEntry> {
            val trimmed = rawJson.trim()
            if (trimmed.isBlank()) return emptyList()
            val arr = JSONArray(trimmed)
            return buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val value = obj.optString("value", "").trim()
                    if (value.isBlank()) continue
                    add(
                        VegaProviderManifestEntry(
                            displayName = obj.optString("display_name", value).trim(),
                            value = value,
                            version = obj.optString("version", "1.0").trim(),
                            icon = obj.optString("icon", "").trim(),
                            type = obj.optString("type", "global").trim(),
                            disabled = obj.optBoolean("disabled", false),
                            hasSettings = obj.optBoolean("hasSettings", false)
                        )
                    )
                }
            }
        }

        /**
         * Classifies a separate dubbed release title strictly for spoken audio:
         * `Hindi > English > Original/Source audio`.
         * Never mistakes Hindi subtitles (`Hindi Sub`, `ESub`, `Subtitles`) for Hindi audio.
         */
        fun classifyReleaseAudio(
            title: String,
            fallbackOriginalLang: String = "Original Audio"
        ): VegaAudioClassification {
            val cleanedWithoutSubtitles = title
                .replace(Regex("""\b(hindi|english|eng|hi)\s*(sub|subs|subtitle|subtitles|cc)\b""", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("""\b(e-?sub|esub|hc\s*sub|hardsub)\b""", RegexOption.IGNORE_CASE), " ")
                .lowercase(Locale.US)

            val hasHindi = Regex("""\b(hindi|hin|dual[\s\-_]*audio|multi[\s\-_]*audio)\b""")
                .containsMatchIn(cleanedWithoutSubtitles)
            val hasEnglish = Regex("""\b(english|eng)\b""")
                .containsMatchIn(cleanedWithoutSubtitles)

            return when {
                hasHindi -> VegaAudioClassification(
                    priorityRank = 0,
                    label = NxshaAudioPolicy.LABEL_HINDI,
                    code = NxshaAudioPolicy.CODE_HINDI,
                    isSeparateDubbedRelease = true
                )
                hasEnglish -> VegaAudioClassification(
                    priorityRank = 1,
                    label = NxshaAudioPolicy.LABEL_ENG,
                    code = NxshaAudioPolicy.CODE_ENG,
                    isSeparateDubbedRelease = true
                )
                else -> VegaAudioClassification(
                    priorityRank = 2,
                    label = fallbackOriginalLang.ifBlank { NxshaAudioPolicy.LABEL_DEFAULT },
                    code = NxshaAudioPolicy.CODE_DEFAULT,
                    isSeparateDubbedRelease = false
                )
            }
        }

        fun rankReleaseGroups(
            groups: List<VegaLinkGroup>,
            preferredAudioLang: String = "hi"
        ): List<Pair<VegaLinkGroup, VegaAudioClassification>> {
            val pref = preferredAudioLang.trim().lowercase(Locale.US)
            return groups.map { grp ->
                val cls = classifyReleaseAudio(grp.title)
                grp to cls
            }.sortedWith(compareBy { (_, cls) ->
                when (pref) {
                    "en", "eng", "english" -> when (cls.priorityRank) {
                        1 -> 0
                        0 -> 1
                        else -> 2
                    }
                    "orig", "original", "default" -> when (cls.priorityRank) {
                        2 -> 0
                        0 -> 1
                        else -> 2
                    }
                    else -> cls.priorityRank // Default: Hindi (0) > English (1) > Original (2)
                }
            })
        }

        fun normalizeResolutionCode(raw: String?): String {
            val clean = raw.orEmpty().trim().lowercase(Locale.US)
            return when {
                clean.contains("2160") || clean.contains("4k") -> "2160p"
                clean.contains("1080") -> "1080p"
                clean.contains("720") -> "720p"
                clean.contains("360") -> "360p"
                clean.contains("480") -> "480p"
                else -> "480p"
            }
        }

        fun rankStreamsByResolution(
            streams: List<VegaStream>,
            preferredQuality: String = "480p"
        ): List<VegaStream> {
            val target = normalizeResolutionCode(preferredQuality)
            fun score(stream: VegaStream): Int {
                val res = normalizeResolutionCode(stream.quality)
                if (res == target) return 0
                return when (res) {
                    "480p" -> 1
                    "720p" -> 2
                    "1080p" -> 3
                    "2160p" -> 4
                    "360p" -> 10 // Avoid sub-480p whenever >= 480p exists
                    else -> 5
                }
            }
            return streams.sortedBy { score(it) }
        }
    }
}
