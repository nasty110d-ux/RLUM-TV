package com.example.data.playback

import com.example.core.AppError
import com.example.core.AppErrorException
import com.example.domain.provider.ProviderHealthCheck
import com.example.domain.provider.ProviderHealthStatus
import com.example.domain.provider.ProviderStreamResult
import com.example.domain.provider.StreamProvider
import com.example.model.AudioTrackStatus
import com.example.model.DownloadOption
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.PlaybackServer
import com.example.model.StreamProviderType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Shared network configuration for Nxsha streaming & download recovery.
 * Enforces IPv4-first DNS resolution, safe URL redaction for logs, and HTTP/1.1 426 recovery headers.
 */
object NxshaNetworkConfig {
    const val BASE_URL = "https://nxsha.space"
    const val EMBED_MOVIE_BASE = "$BASE_URL/embed/movie"
    const val EMBED_TV_BASE = "$BASE_URL/embed/tv"
    const val SERVERS_API_URL = "$BASE_URL/api/ItsNitroX/servers"
    const val EMBED_DOCS_URL = "$BASE_URL/embed"

    const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    val IPV4_FIRST_DNS: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val all = Dns.SYSTEM.lookup(hostname)
            val v4 = all.filterIsInstance<Inet4Address>()
            return if (v4.isNotEmpty()) v4 + all.filterNot { it is Inet4Address } else all
        }
    }

    fun isNxshaHost(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return url.lowercase().contains("nxsha.space")
    }

    fun defaultNxshaHeaders(): Map<String, String> = mapOf(
        "User-Agent" to DEFAULT_USER_AGENT,
        "Accept" to "*/*",
        "Referer" to "$BASE_URL/",
        "Origin" to BASE_URL
    )

    fun fallbackPlaybackHeaderProfiles(baseHeaders: Map<String, String>): List<Map<String, String>> {
        val cleanBase = baseHeaders.filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
        val profile1 = linkedMapOf<String, String>().apply {
            put("User-Agent", DEFAULT_USER_AGENT)
            put("Accept", "*/*")
            put("Connection", "keep-alive")
            putAll(cleanBase)
        }
        val profile2 = linkedMapOf<String, String>().apply {
            put("User-Agent", DEFAULT_USER_AGENT)
            put("Accept", "*/*")
            put("Referer", "$BASE_URL/")
            put("Origin", BASE_URL)
        }
        val profile3 = linkedMapOf<String, String>().apply {
            put("User-Agent", "Dalvik/2.1.0 (Linux; U; Android 14)")
            put("Accept", "*/*")
        }
        return listOf(profile1, profile2, profile3)
    }

    fun redactUrlForLog(url: String?): String {
        if (url.isNullOrBlank()) return ""
        val qIdx = url.indexOf('?')
        return if (qIdx > 0) "${url.substring(0, qIdx)}?…" else url
    }
}

/**
 * Centralized Nxsha Audio Priority & Truthful Status Policy:
 *   1. Hindi (`hi`, label `"Hindi"`)
 *   2. English (`en`, label `"English"`)
 *   3. Original Audio (`default`, label `"Original Audio"` — omits `?lang=` query param)
 *
 * Strictly separates audio tracks from subtitle/caption tracks and never claims Hindi is active
 * unless player/manifest telemetry confirms it.
 */
object NxshaAudioPolicy {
    const val CODE_HINDI = "hi"
    const val CODE_ENG = "en"
    const val CODE_DEFAULT = "default"

    const val LABEL_HINDI = "Hindi"
    const val LABEL_ENG = "English"
    const val LABEL_DEFAULT = "Original Audio"

    private val SUBTITLE_TOKENS = listOf(
        "subtitle", "subtitles", "caption", "captions", "sdh", "vtt", "srt", "closed caption"
    )

    fun isSubtitleOrCaptionLabel(raw: String?): Boolean {
        val clean = raw.orEmpty().trim().lowercase()
        if (clean.isBlank()) return false
        if (SUBTITLE_TOKENS.any { clean.contains(it) }) return true
        return Regex("""\b(sub|subs|cc)\b""").containsMatchIn(clean)
    }

    fun normalizeCode(raw: String?): String {
        val clean = raw.orEmpty().trim().lowercase()
        if (clean.isBlank() || isSubtitleOrCaptionLabel(clean)) return CODE_DEFAULT
        val baseSubtag = clean.substringBefore(" ")
            .substringBefore("·")
            .substringBefore("-")
            .substringBefore("_")
            .trim()
        return when {
            baseSubtag in setOf("hi", "hin", "hnd") ||
                clean.contains("hindi") ||
                clean.contains("हिन्दी") ||
                clean.contains("हिंदी") ||
                Regex("""\b(hi|hin|hnd)\b""").containsMatchIn(clean) -> CODE_HINDI
            baseSubtag in setOf("en", "eng") ||
                clean.contains("english") ||
                Regex("""\b(en|eng)\b""").containsMatchIn(clean) -> CODE_ENG
            else -> CODE_DEFAULT
        }
    }

    fun labelForCode(raw: String?): String = when (normalizeCode(raw)) {
        CODE_HINDI -> LABEL_HINDI
        CODE_ENG -> LABEL_ENG
        else -> LABEL_DEFAULT
    }

    /**
     * Returns the query parameter value for Nxsha's `?lang=` parameter, or null for Original Audio.
     */
    fun toNxshaLangQueryValue(raw: String?): String? = when (normalizeCode(raw)) {
        CODE_HINDI -> CODE_HINDI
        CODE_ENG -> CODE_ENG
        else -> null
    }

    fun priorityRank(raw: String?): Int = when (normalizeCode(raw)) {
        CODE_HINDI -> 0
        CODE_ENG -> 1
        else -> 2
    }

    fun resolveStrictPrimary(hasHindi: Boolean, hasEnglish: Boolean): Pair<String, String> = when {
        hasHindi -> CODE_HINDI to LABEL_HINDI
        hasEnglish -> CODE_ENG to LABEL_ENG
        else -> CODE_DEFAULT to LABEL_DEFAULT
    }

    fun resolveStrictOptions(hasHindi: Boolean, hasEnglish: Boolean): List<Pair<String, String>> {
        val list = mutableListOf<Pair<String, String>>()
        if (hasHindi) list.add(CODE_HINDI to LABEL_HINDI)
        if (hasEnglish) list.add(CODE_ENG to LABEL_ENG)
        list.add(CODE_DEFAULT to LABEL_DEFAULT)
        return list.distinctBy { it.first }
    }

    /**
     * Filters out any subtitle/caption entries and returns the index of the best matching audio
     * track using the automatic 3-tier cascade sequence:
     * 1. Primary: Hindi (`hi` / `hin` / `Hindi`)
     * 2. Secondary: English (`en` / `eng` / `English`)
     * 3. Tertiary: Original source language (if provided) or first valid audio track
     */
    fun findPreferredAudioTrackIndex(
        detectedAudioTracks: List<Pair<Int, String>>,
        preferredLangCode: String,
        originalLangCode: String = ""
    ): Int? {
        val cleanTracks = detectedAudioTracks.filterNot { (_, label) -> isSubtitleOrCaptionLabel(label) }
        if (cleanTracks.isEmpty()) return null
        val rawPref = preferredLangCode.trim().lowercase()
        val isExplicitOriginal = rawPref == "default" || rawPref == "orig" || rawPref == "original"
        val targetCode = normalizeCode(preferredLangCode)
        val cleanOrig = originalLangCode.trim().lowercase()
        val normOrig = if (cleanOrig.isNotBlank() && cleanOrig != "und" && cleanOrig != "default") {
            normalizeCode(cleanOrig).takeIf { it != CODE_DEFAULT } ?: cleanOrig
        } else {
            ""
        }

        fun findOriginalTrack(): Pair<Int, String>? {
            if (cleanOrig.isNotBlank() && cleanOrig != "und" && cleanOrig != "default") {
                cleanTracks.firstOrNull { (_, label) ->
                    val lower = label.trim().lowercase()
                    val code = normalizeCode(label)
                    (normOrig.isNotBlank() && code == normOrig) ||
                        lower == cleanOrig ||
                        lower.startsWith("$cleanOrig-") ||
                        lower.contains(cleanOrig)
                }?.let { return it }
            }
            return cleanTracks.firstOrNull { (_, label) ->
                val code = normalizeCode(label)
                code != CODE_HINDI && code != CODE_ENG
            }
        }

        if (isExplicitOriginal) {
            findOriginalTrack()?.let { return it.first }
            for (code in listOf(CODE_HINDI, CODE_ENG)) {
                cleanTracks.firstOrNull { (_, label) -> normalizeCode(label) == code }?.let { return it.first }
            }
            return cleanTracks.first().first
        }

        val cascadeCodes = when (targetCode) {
            CODE_ENG -> listOf(CODE_ENG, CODE_HINDI)
            else -> listOf(CODE_HINDI, CODE_ENG)
        }
        for (code in cascadeCodes) {
            val match = cleanTracks.firstOrNull { (_, label) -> normalizeCode(label) == code }
            if (match != null) return match.first
        }
        findOriginalTrack()?.let { return it.first }
        return cleanTracks.first().first
    }

    /**
     * Computes the truthful [AudioTrackStatus] for the player UI from real player telemetry
     * and verified metadata — never falsely claiming Hindi is active when track info is absent.
     */
    fun resolveTrackStatus(
        detectedAudioTracks: List<Pair<Int, String>>,
        activeAudioIndex: Int,
        preferredLangCode: String,
        autoSelectionEnabled: Boolean,
        hasConfirmedHindiMetadata: Boolean
    ): AudioTrackStatus {
        val audioOnly = detectedAudioTracks.filterNot { (_, label) -> isSubtitleOrCaptionLabel(label) }
        val normalizedPref = normalizeCode(preferredLangCode)

        if (audioOnly.isNotEmpty()) {
            val activeLabel = audioOnly.firstOrNull { it.first == activeAudioIndex }?.second
            val activeIsHindi = activeLabel != null && normalizeCode(activeLabel) == CODE_HINDI
            val hasHindiTrack = audioOnly.any { (_, label) -> normalizeCode(label) == CODE_HINDI }
            return when {
                activeIsHindi -> AudioTrackStatus.HINDI_SELECTED
                hasHindiTrack -> AudioTrackStatus.HINDI_AVAILABLE
                normalizedPref == CODE_HINDI -> AudioTrackStatus.HINDI_UNAVAILABLE
                else -> AudioTrackStatus.ORIGINAL_AUDIO
            }
        }

        return when {
            hasConfirmedHindiMetadata -> AudioTrackStatus.HINDI_DUBBED
            autoSelectionEnabled && normalizedPref == CODE_HINDI -> AudioTrackStatus.HINDI_PREFERRED
            else -> AudioTrackStatus.ORIGINAL_AUDIO
        }
    }
}

/**
 * Clean Nxsha Resolution Policy:
 * Preferred resolution is near 480p or more (`480p` -> `540p` -> `720p` -> `1080p` -> `2160p`),
 * avoiding sub-480p (`360p`/`240p`) whenever any 480p+ variant is available.
 */
object NxshaResolutionPolicy {
    const val MIN_PREFERRED_HEIGHT = 480

    fun parseHeight(raw: String?): Int? {
        val clean = raw.orEmpty().trim().lowercase()
        if (clean.isBlank() || clean == "auto") return null
        if (clean.contains("4k") || clean.contains("2160")) return 2160
        if (clean.contains("1440") || clean.contains("2k")) return 1440
        if (clean.contains("1080") || clean.contains("fhd")) return 1080
        if (clean.contains("720") || clean == "hd") return 720
        if (clean.contains("540")) return 540
        if (clean.contains("480") || clean == "sd") return 480
        if (clean.contains("360")) return 360
        if (clean.contains("240")) return 240
        return Regex("(\\d{3,4})").find(clean)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    fun rankNear480pOrMore(resolutionLabel: String?): Int {
        val h = parseHeight(resolutionLabel) ?: return 500
        return rankHeightNear480pOrMore(h)
    }

    fun rankHeightNear480pOrMore(height: Int): Int {
        if (height <= 0) return 500
        return if (height >= MIN_PREFERRED_HEIGHT) {
            height - MIN_PREFERRED_HEIGHT
        } else {
            10_000 + (MIN_PREFERRED_HEIGHT - height)
        }
    }

    fun selectBestHeight(availableHeights: Collection<Int>, preferredCode: String = "480p"): Int? {
        val valid = availableHeights.filter { it > 0 }.distinct()
        if (valid.isEmpty()) return null
        val target = parseHeight(preferredCode) ?: MIN_PREFERRED_HEIGHT
        val atOrAbove480 = valid.filter { it >= MIN_PREFERRED_HEIGHT }
        if (atOrAbove480.isEmpty()) {
            return valid.maxOrNull()
        }
        return if (target <= MIN_PREFERRED_HEIGHT) {
            atOrAbove480.minByOrNull { it - MIN_PREFERRED_HEIGHT }
        } else {
            atOrAbove480.minWithOrNull(
                compareBy<Int> { kotlin.math.abs(it - target) }.thenBy { it }
            )
        }
    }

    fun formatQualityCode(height: Int): String = when {
        height >= 2160 -> "2160p"
        height >= 1440 -> "1440p"
        height >= 1080 -> "1080p"
        height >= 720 -> "720p"
        height >= 540 -> "540p"
        height >= 480 -> "480p"
        height > 0 -> "${height}p"
        else -> "480p"
    }

    fun defaultQualityOptions(): List<Pair<String, String>> = listOf(
        "480p" to "480p",
        "720p" to "720p",
        "1080p" to "1080p",
        "2160p" to "4K"
    )
}

data class NxshaLiveServerInfo(
    val name: String,
    val scraper: String = "",
    val quality: String = "HD",
    val dlSupport: Boolean = false,
    val country: String = "",
    val isDisable: Boolean = false,
    val isMultiLang: Boolean = false
)

/**
 * Exclusive Nxsha streaming & downloading provider synced with https://nxsha.space.
 * Discovers live servers via `https://nxsha.space/api/ItsNitroX/servers?type=movie|tv`,
 * builds exact documented Movie/TV embed URLs with optional query params, and enforces
 * `Hindi > Eng > Default Audio` and `near 480p or more` resolution selection.
 */
class NxshaProvider(
    private val httpClient: OkHttpClient = defaultClient()
) : StreamProvider {

    override val providerId: String = PROVIDER_ID
    override val displayName: String = "Nxsha"
    override val supportsDirectDownload: Boolean = true

    private data class CachedServers(
        val items: List<NxshaLiveServerInfo>,
        val fetchedAtMs: Long
    )

    private val serverListCache = ConcurrentHashMap<String, CachedServers>()

    @Volatile
    private var lastSyncedServerCount: Int = 0

    fun getCachedServers(mediaType: MediaType): List<NxshaLiveServerInfo> {
        val typeKey = if (mediaType == MediaType.SERIES) "tv" else "movie"
        return serverListCache[typeKey]?.items.orEmpty()
    }

    fun getAllCachedServers(): List<NxshaLiveServerInfo> {
        val movies = serverListCache["movie"]?.items.orEmpty()
        val tv = serverListCache["tv"]?.items.orEmpty()
        return (movies + tv).distinctBy { it.name.lowercase() }
    }

    fun getLastSyncedServerCount(): Int = lastSyncedServerCount

    override fun invalidateCache(subjectId: String?) {
        serverListCache.clear()
    }

    /**
     * Fetches live server catalog from `https://nxsha.space/api/ItsNitroX/servers?type=movie|tv`.
     */
    suspend fun fetchLiveServers(
        mediaType: MediaType,
        forceRefresh: Boolean = false
    ): List<NxshaLiveServerInfo> = withContext(Dispatchers.IO) {
        val typeKey = if (mediaType == MediaType.SERIES) "tv" else "movie"
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            serverListCache[typeKey]?.takeIf { now - it.fetchedAtMs <= SERVER_CACHE_TTL_MS }?.let {
                return@withContext it.items
            }
        }
        val url = "${NxshaNetworkConfig.SERVERS_API_URL}?type=$typeKey"
        val parsed = runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", NxshaNetworkConfig.DEFAULT_USER_AGENT)
                .header("Accept", "application/json, text/plain, */*")
                .header("Referer", "${NxshaNetworkConfig.BASE_URL}/")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val body = resp.body?.string().orEmpty()
                parseServersPayload(body)
            }
        }.getOrDefault(emptyList())

        if (parsed.isNotEmpty()) {
            serverListCache[typeKey] = CachedServers(parsed, now)
            lastSyncedServerCount = parsed.size
        }
        parsed.ifEmpty { serverListCache[typeKey]?.items.orEmpty() }
    }

    override suspend fun checkHealth(): ProviderHealthCheck = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val url = "${NxshaNetworkConfig.SERVERS_API_URL}?type=movie"
        runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", NxshaNetworkConfig.DEFAULT_USER_AGENT)
                .header("Accept", "application/json, */*")
                .header("Referer", "${NxshaNetworkConfig.BASE_URL}/")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val latency = (System.currentTimeMillis() - started).coerceAtLeast(1L)
                val body = if (resp.isSuccessful) resp.body?.string().orEmpty() else ""
                val servers = if (body.isNotBlank()) parseServersPayload(body) else emptyList()
                if (servers.isNotEmpty()) {
                    serverListCache["movie"] = CachedServers(servers, System.currentTimeMillis())
                    lastSyncedServerCount = servers.size
                }
                val activeCount = servers.count { !it.isDisable }
                val status = when {
                    resp.code in 200..399 && latency <= 1800L -> ProviderHealthStatus.HEALTHY
                    resp.code in 200..399 -> ProviderHealthStatus.SLOW
                    resp.code in 400..499 -> ProviderHealthStatus.DEGRADED
                    else -> ProviderHealthStatus.UNAVAILABLE
                }
                val msg = when {
                    resp.code in 200..399 && activeCount > 0 ->
                        "$activeCount live Nxsha server${if (activeCount == 1) "" else "s"} synced · ${latency}ms"
                    resp.code in 200..399 ->
                        "Nxsha online · ${latency}ms"
                    else ->
                        "HTTP ${resp.code}"
                }
                ProviderHealthCheck(
                    providerId = providerId,
                    displayName = displayName,
                    status = status,
                    latencyMs = latency,
                    httpCode = resp.code,
                    message = msg
                )
            }
        }.getOrElse { err ->
            val latency = (System.currentTimeMillis() - started).coerceAtLeast(1L)
            ProviderHealthCheck(
                providerId = providerId,
                displayName = displayName,
                status = ProviderHealthStatus.UNAVAILABLE,
                latencyMs = latency,
                httpCode = -1,
                message = err.localizedMessage?.take(80) ?: "Nxsha unreachable"
            )
        }
    }

    override suspend fun resolveStreams(
        media: MediaItem,
        seasonNumber: Int,
        episodeNumber: Int,
        preferredAudioLang: String,
        preferredSubtitleLang: String,
        preferredQuality: String,
        preferredServer: String,
        oneServerOnly: Boolean,
        disableDownloadButton: Boolean,
        disableAppAd: Boolean
    ): Result<ProviderStreamResult> {
        val contentId = media.nxshaContentId
            ?: return Result.failure(
                AppErrorException(AppError.Empty("Title is missing a TMDb or IMDb ID for Nxsha."))
            )

        val liveServers = fetchLiveServers(media.mediaType).filterNot { it.isDisable }
        val normalizedAudio = NxshaAudioPolicy.normalizeCode(preferredAudioLang)
        val audioLabel = NxshaAudioPolicy.labelForCode(normalizedAudio)
        val langQuery = NxshaAudioPolicy.toNxshaLangQueryValue(normalizedAudio)
        val subQuery = preferredSubtitleLang.trim().lowercase().takeIf {
            it.isNotBlank() && it != "off" && it != "auto" && it != "none"
        }

        val targetResLabel = preferredQuality.takeIf {
            it.isNotBlank() && !it.equals("auto", ignoreCase = true)
        } ?: "480p"

        val builtServers = mutableListOf<PlaybackServer>()
        val cleanPreferredServer = preferredServer.trim()
        // When no custom server is pinned, keep server=null on the primary embed URL so Nxsha's
        // multi-scraper router prioritizes lang=hi across ALL working scrapers without getting stuck
        // if a title (e.g. "Guarding Stars") is not hosted on a single scraper like MbPly-[Multi-Lang].
        val effectivePrimaryServer = cleanPreferredServer.takeIf { it.isNotBlank() }
        val primaryOneServer = oneServerOnly && cleanPreferredServer.isNotBlank()
        val autoEmbedUrl = buildEmbedUrl(
            mediaType = media.mediaType,
            contentId = contentId,
            season = seasonNumber,
            episode = episodeNumber,
            lang = langQuery,
            sub = subQuery,
            server = effectivePrimaryServer,
            oneServer = primaryOneServer,
            disableDlButton = disableDownloadButton,
            disableAppAd = disableAppAd
        )
        val matchedPinned = liveServers.firstOrNull {
            effectivePrimaryServer != null && it.name.equals(effectivePrimaryServer, ignoreCase = true)
        }
        val autoDlSupported = matchedPinned?.dlSupport ?: liveServers.any { it.dlSupport }

        val mediaHasKnownHindi = media.isHindiDubbed ||
            media.originalLanguage.equals("Hindi", ignoreCase = true) ||
            media.spokenLanguages.any { it.contains("Hindi", ignoreCase = true) }
        val truthfulSupportedLangs = buildList {
            if (mediaHasKnownHindi) add(NxshaAudioPolicy.LABEL_HINDI)
            if (media.originalLanguage.isNotBlank() && !media.originalLanguage.equals("Hindi", ignoreCase = true)) {
                add(media.originalLanguage)
            }
            if (none { it.equals(NxshaAudioPolicy.LABEL_DEFAULT, ignoreCase = true) }) {
                add(NxshaAudioPolicy.LABEL_DEFAULT)
            }
        }.distinct()
        val displayAudioLabel = if (mediaHasKnownHindi || normalizedAudio != NxshaAudioPolicy.CODE_HINDI) {
            audioLabel
        } else {
            media.originalLanguage.ifBlank { NxshaAudioPolicy.LABEL_DEFAULT }
        }

        builtServers.add(
            PlaybackServer(
                id = if (cleanPreferredServer.isNotBlank()) "nxsha_${sanitizeId(cleanPreferredServer)}" else "nxsha_auto_router_hi",
                name = effectivePrimaryServer?.let { "Nxsha · $it" } ?: "Nxsha Auto ($displayAudioLabel)",
                qualityBadge = "${matchedPinned?.quality?.ifBlank { targetResLabel } ?: targetResLabel} · $displayAudioLabel",
                providerType = StreamProviderType.WEB_EMBED,
                streamUrl = autoEmbedUrl,
                providerGroup = "Nxsha",
                upstreamGroup = "nxsha_auto",
                repoId = PROVIDER_ID,
                audioPriorityLabel = audioLabel,
                resolutionLabel = matchedPinned?.quality?.ifBlank { targetResLabel } ?: targetResLabel,
                supportedLanguages = truthfulSupportedLangs,
                supportedSubtitles = listOf("en", "hi"),
                availableQualities = listOf("480p", "720p", "1080p"),
                headers = NxshaNetworkConfig.defaultNxshaHeaders(),
                isAuthorized = true,
                isPrimaryMirror = true,
                supportsDownload = autoDlSupported
            )
        )

        if (!primaryOneServer) {
            val orderedLive = liveServers
                .filterNot { srv ->
                    effectivePrimaryServer != null && srv.name.equals(effectivePrimaryServer, ignoreCase = true)
                }
                .sortedWith(
                    compareByDescending<NxshaLiveServerInfo> { it.isMultiLang || it.name.contains("Multi", ignoreCase = true) || it.name.contains("Hindi", ignoreCase = true) }
                        .thenByDescending { it.dlSupport }
                        .thenBy { NxshaResolutionPolicy.rankNear480pOrMore(it.quality) }
                )
                .ifEmpty {
                    listOf(
                        NxshaLiveServerInfo(name = DEFAULT_MULTI_LANG_SERVER, quality = targetResLabel, isMultiLang = true),
                        NxshaLiveServerInfo(name = "AwsPly-[Multi-Lang]", quality = targetResLabel, isMultiLang = true),
                        NxshaLiveServerInfo(name = "Nitro - [Multi-Lang]", quality = targetResLabel, isMultiLang = true),
                        NxshaLiveServerInfo(name = "VidHindi", quality = targetResLabel, isMultiLang = true),
                        NxshaLiveServerInfo(name = "CastVid", quality = targetResLabel, isMultiLang = false),
                        NxshaLiveServerInfo(name = "StremFx", quality = targetResLabel, isMultiLang = false)
                    )
                }
                .take(8)

            orderedLive.forEach { srv ->
                val srvRes = srv.quality.ifBlank { targetResLabel }
                val srvUrl = buildEmbedUrl(
                    mediaType = media.mediaType,
                    contentId = contentId,
                    season = seasonNumber,
                    episode = episodeNumber,
                    lang = langQuery,
                    sub = subQuery,
                    server = srv.name,
                    oneServer = oneServerOnly,
                    disableDlButton = disableDownloadButton,
                    disableAppAd = disableAppAd
                )
                builtServers.add(
                    PlaybackServer(
                        id = "nxsha_${sanitizeId(srv.name)}",
                        name = "Nxsha · ${srv.name}",
                        qualityBadge = "$srvRes · $displayAudioLabel",
                        providerType = StreamProviderType.WEB_EMBED,
                        streamUrl = srvUrl,
                        providerGroup = "Nxsha",
                        upstreamGroup = "nxsha_${sanitizeId(srv.scraper.ifBlank { srv.name })}",
                        repoId = PROVIDER_ID,
                        audioPriorityLabel = audioLabel,
                        resolutionLabel = srvRes,
                        supportedLanguages = truthfulSupportedLangs,
                        supportedSubtitles = listOf("en", "hi"),
                        availableQualities = listOf("480p", "720p", "1080p"),
                        headers = NxshaNetworkConfig.defaultNxshaHeaders(),
                        isAuthorized = true,
                        isPrimaryMirror = srv.isMultiLang,
                        supportsDownload = srv.dlSupport
                    )
                )
            }

            // Explicit English fallback route when Hindi is preferred so titles without a Hindi dub
            // seamlessly cascade to English on Nxsha.
            if (normalizedAudio == NxshaAudioPolicy.CODE_HINDI) {
                val engFallbackUrl = buildEmbedUrl(
                    mediaType = media.mediaType,
                    contentId = contentId,
                    season = seasonNumber,
                    episode = episodeNumber,
                    lang = "en",
                    sub = subQuery ?: "en",
                    server = null,
                    oneServer = false,
                    disableDlButton = disableDownloadButton,
                    disableAppAd = disableAppAd
                )
                builtServers.add(
                    PlaybackServer(
                        id = "nxsha_en_fallback",
                        name = "Nxsha Auto (English Fallback)",
                        qualityBadge = "$targetResLabel · ${NxshaAudioPolicy.LABEL_ENG}",
                        providerType = StreamProviderType.WEB_EMBED,
                        streamUrl = engFallbackUrl,
                        providerGroup = "Nxsha",
                        upstreamGroup = "nxsha_en_fallback",
                        repoId = PROVIDER_ID,
                        audioPriorityLabel = NxshaAudioPolicy.LABEL_ENG,
                        resolutionLabel = targetResLabel,
                        supportedLanguages = listOf(NxshaAudioPolicy.LABEL_ENG, NxshaAudioPolicy.LABEL_DEFAULT),
                        supportedSubtitles = listOf("en", "hi"),
                        availableQualities = listOf("480p", "720p", "1080p"),
                        headers = NxshaNetworkConfig.defaultNxshaHeaders(),
                        isAuthorized = true,
                        isPrimaryMirror = false,
                        supportsDownload = autoDlSupported
                    )
                )
            }

            // Universal Original Audio fallback (omits ?lang= filter so international/single-track titles always resolve)
            if (langQuery != null) {
                val universalOrigUrl = buildEmbedUrl(
                    mediaType = media.mediaType,
                    contentId = contentId,
                    season = seasonNumber,
                    episode = episodeNumber,
                    lang = null,
                    sub = subQuery ?: "en",
                    server = null,
                    oneServer = false,
                    disableDlButton = disableDownloadButton,
                    disableAppAd = disableAppAd
                )
                builtServers.add(
                    PlaybackServer(
                        id = "nxsha_universal_orig",
                        name = "Nxsha Auto (Original Audio)",
                        qualityBadge = "$targetResLabel · ${NxshaAudioPolicy.LABEL_DEFAULT}",
                        providerType = StreamProviderType.WEB_EMBED,
                        streamUrl = universalOrigUrl,
                        providerGroup = "Nxsha",
                        upstreamGroup = "nxsha_universal_orig",
                        repoId = PROVIDER_ID,
                        audioPriorityLabel = NxshaAudioPolicy.LABEL_DEFAULT,
                        resolutionLabel = targetResLabel,
                        supportedLanguages = listOf(NxshaAudioPolicy.LABEL_DEFAULT, NxshaAudioPolicy.LABEL_ENG),
                        supportedSubtitles = listOf("en", "hi"),
                        availableQualities = listOf("480p", "720p", "1080p"),
                        headers = NxshaNetworkConfig.defaultNxshaHeaders(),
                        isAuthorized = true,
                        isPrimaryMirror = false,
                        supportsDownload = autoDlSupported
                    )
                )
            }
        }

        // Truthful audio availability: NEVER claim Hindi just because user's preference is Hindi.
        val hasHindi = mediaHasKnownHindi
        val hasEnglish = media.originalLanguage.equals("English", ignoreCase = true) ||
            media.spokenLanguages.any { it.equals("English", ignoreCase = true) }
        val audioOptions = NxshaAudioPolicy.resolveStrictOptions(hasHindi = hasHindi, hasEnglish = hasEnglish)
        val qualityOptions = listOf(
            "auto" to "Auto",
            "480p" to "480p",
            "720p" to "720p",
            "1080p" to "1080p"
        )
        val downloadOptions = resolveDownloads(
            media = media,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            preferredAudioLang = normalizedAudio,
            preferredSubtitleLang = preferredSubtitleLang,
            preferredServer = preferredServer
        ).getOrDefault(emptyList())

        return Result.success(
            ProviderStreamResult(
                providerId = providerId,
                providerName = displayName,
                servers = builtServers.distinctBy { it.streamUrl },
                downloadOptions = downloadOptions,
                availableAudioOptions = audioOptions,
                availableQualityOptions = qualityOptions,
                matchedTitle = media.title,
                subjectId = contentId,
                sourceTier = if (liveServers.isNotEmpty()) "Nxsha (${liveServers.size} live servers)" else "Nxsha Auto"
            )
        )
    }

    override suspend fun resolveDownloads(
        media: MediaItem,
        seasonNumber: Int,
        episodeNumber: Int,
        preferredAudioLang: String,
        preferredSubtitleLang: String,
        preferredServer: String
    ): Result<List<DownloadOption>> {
        val contentId = media.nxshaContentId
            ?: return Result.failure(
                AppErrorException(AppError.Empty("No TMDb or IMDb ID available for Nxsha download."))
            )

        val liveServers = fetchLiveServers(media.mediaType).filterNot { it.isDisable }
        val normalizedAudio = NxshaAudioPolicy.normalizeCode(preferredAudioLang)
        val audioLabel = NxshaAudioPolicy.labelForCode(normalizedAudio)
        val langQuery = NxshaAudioPolicy.toNxshaLangQueryValue(normalizedAudio)
        val subQuery = preferredSubtitleLang.trim().lowercase().takeIf {
            it.isNotBlank() && it != "off" && it != "auto" && it != "none"
        }

        val dlServers = liveServers.filter { it.dlSupport }
            .sortedWith(
                compareByDescending<NxshaLiveServerInfo> { it.isMultiLang || it.name.contains("Multi", ignoreCase = true) }
                    .thenBy { NxshaResolutionPolicy.rankNear480pOrMore(it.quality) }
            )

        val options = mutableListOf<DownloadOption>()
        if (dlServers.isNotEmpty()) {
            dlServers.take(4).forEach { srv ->
                val embedUrl = buildEmbedUrl(
                    mediaType = media.mediaType,
                    contentId = contentId,
                    season = seasonNumber,
                    episode = episodeNumber,
                    lang = langQuery,
                    sub = subQuery,
                    server = srv.name,
                    oneServer = false,
                    disableDlButton = false,
                    disableAppAd = true
                )
                val resCode = NxshaResolutionPolicy.parseHeight(srv.quality)
                    ?.let { NxshaResolutionPolicy.formatQualityCode(it) }
                    ?: "480p"
                options.add(
                    DownloadOption(
                        resolutionCode = resCode,
                        resolutionLabel = "${srv.name} · ${srv.quality.ifBlank { "480p+" }}",
                        estimatedSizeLabel = "Nxsha Player Download",
                        audioLabel = audioLabel,
                        providerRepoId = PROVIDER_ID,
                        providerRepoName = displayName,
                        providerServerName = srv.name,
                        downloadUrl = embedUrl,
                        isDirectFile = false,
                        fallbackUrl = embedUrl,
                        isAuthorizedDirect = false,
                        isNxshaInPlayerDownload = true
                    )
                )
            }
        } else {
            val embedUrl = buildEmbedUrl(
                mediaType = media.mediaType,
                contentId = contentId,
                season = seasonNumber,
                episode = episodeNumber,
                lang = langQuery,
                sub = subQuery,
                server = preferredServer.trim().takeIf { it.isNotBlank() },
                oneServer = false,
                disableDlButton = false,
                disableAppAd = true
            )
            options.add(
                DownloadOption(
                    resolutionCode = "480p",
                    resolutionLabel = "Nxsha Auto · 480p+",
                    estimatedSizeLabel = "Nxsha Player Download",
                    audioLabel = audioLabel,
                    providerRepoId = PROVIDER_ID,
                    providerRepoName = displayName,
                    providerServerName = preferredServer.ifBlank { "Nxsha Auto" },
                    downloadUrl = embedUrl,
                    isDirectFile = false,
                    fallbackUrl = embedUrl,
                    isAuthorizedDirect = false,
                    isNxshaInPlayerDownload = true
                )
            )
        }
        return Result.success(options)
    }

    companion object {
        const val PROVIDER_ID = "nxsha"
        const val DEFAULT_MULTI_LANG_SERVER = "MbPly-[Multi-Lang]"
        private const val SERVER_CACHE_TTL_MS = 10L * 60_000L

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .dns(NxshaNetworkConfig.IPV4_FIRST_DNS)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        /**
         * Builds the exact documented Nxsha Movie or TV Embed URL:
         * - Movie: `https://nxsha.space/embed/movie/{ID}`
         * - TV:    `https://nxsha.space/embed/tv/{ID}/{SEASON}/{EPISODE}`
         * Optional parameters combined with `&`:
         * - `lang`, `sub`, `server`, `one_server=true`, `disable_dl_button=true`, `disable_app_ad=true`
         */
        fun buildEmbedUrl(
            mediaType: MediaType,
            contentId: String,
            season: Int = 1,
            episode: Int = 1,
            lang: String? = null,
            sub: String? = null,
            server: String? = null,
            oneServer: Boolean = false,
            disableDlButton: Boolean = false,
            disableAppAd: Boolean = true
        ): String {
            val cleanId = contentId.trim()
            val base = if (mediaType == MediaType.SERIES) {
                val safeSeason = if (season > 0) season else 1
                val safeEpisode = if (episode > 0) episode else 1
                "${NxshaNetworkConfig.EMBED_TV_BASE}/$cleanId/$safeSeason/$safeEpisode"
            } else {
                "${NxshaNetworkConfig.EMBED_MOVIE_BASE}/$cleanId"
            }

            val params = mutableListOf<String>()
            val cleanLang = lang?.trim()?.lowercase()?.takeIf {
                it.isNotBlank() && it != "default" && it != "auto" && it != "orig"
            }
            if (!cleanLang.isNullOrBlank()) {
                params.add("lang=${encodeQueryParam(cleanLang)}")
            }
            val cleanSub = sub?.trim()?.lowercase()?.takeIf {
                it.isNotBlank() && it != "off" && it != "auto" && it != "none"
            }
            if (!cleanSub.isNullOrBlank()) {
                params.add("sub=${encodeQueryParam(cleanSub)}")
            }
            val cleanServer = server?.trim()?.takeIf { it.isNotBlank() }
            if (!cleanServer.isNullOrBlank()) {
                params.add("server=${encodeQueryParam(cleanServer)}")
                if (oneServer) {
                    params.add("one_server=true")
                }
            }
            if (disableDlButton) {
                params.add("disable_dl_button=true")
            }
            if (disableAppAd) {
                params.add("disable_app_ad=true")
            }
            return if (params.isEmpty()) base else "$base?${params.joinToString("&")}"
        }

        internal fun parseServersPayload(rawJson: String): List<NxshaLiveServerInfo> {
            val trimmed = rawJson.trim()
            if (trimmed.isBlank()) return emptyList()
            val array = runCatching {
                when {
                    trimmed.startsWith("[") -> JSONArray(trimmed)
                    trimmed.startsWith("{") -> {
                        val obj = JSONObject(trimmed)
                        obj.optJSONArray("servers")
                            ?: obj.optJSONArray("data")
                            ?: obj.optJSONArray("items")
                            ?: JSONArray()
                    }
                    else -> JSONArray()
                }
            }.getOrNull() ?: return emptyList()

            val results = mutableListOf<NxshaLiveServerInfo>()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val name = item.optString("name").trim()
                if (name.isBlank()) continue
                val scraper = item.optString("scraper").trim()
                val quality = item.optString("quality").trim().ifBlank { "HD" }
                val dlSupport = item.optBoolean("dl_support", false) ||
                    item.optBoolean("dlSupport", false)
                val country = item.optString("country").trim()
                val isDisable = item.optBoolean("isDisable", false) ||
                    item.optBoolean("disabled", false)
                val isMultiLang = name.contains("Multi", ignoreCase = true) ||
                    name.contains("Hindi", ignoreCase = true) ||
                    country.equals("IN", ignoreCase = true) ||
                    item.optBoolean("multi_lang", false)
                results.add(
                    NxshaLiveServerInfo(
                        name = name,
                        scraper = scraper,
                        quality = quality,
                        dlSupport = dlSupport,
                        country = country,
                        isDisable = isDisable,
                        isMultiLang = isMultiLang
                    )
                )
            }
            return results
        }

        private fun encodeQueryParam(value: String): String =
            URLEncoder.encode(value, "UTF-8").replace("+", "%20")

        private fun sanitizeId(raw: String): String =
            raw.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "srv" }
    }
}
