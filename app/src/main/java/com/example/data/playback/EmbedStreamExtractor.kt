package com.example.data.playback

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.model.PlaybackServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class CapturedStream(
    val mediaUrl: String,
    val isHls: Boolean,
    val headers: Map<String, String>,
    val sourceEmbedUrl: String,
    val sourceServerId: String,
    val availableResolutions: List<String> = emptyList(),
    val availableAudioTracks: List<String> = emptyList(),
    val hasHindiTrack: Boolean = false,
    val isMasterPlaylist: Boolean = false,
    val capturedAtMs: Long = System.currentTimeMillis()
)

/**
 * In-memory cache of verified real media streams (.m3u8 / .mp4) captured from player or extractor,
 * keyed by mediaKey + season + episode. Enables instant native playback, real available
 * audio/resolution display on Details & Player, and fast in-app downloading.
 */
object ExtractedStreamCache {
    private const val CACHE_TTL_MS = 18L * 60_000L
    private val cache = ConcurrentHashMap<String, CapturedStream>()

    fun buildKey(mediaKey: String, seasonNumber: Int = 0, episodeNumber: Int = 0): String =
        "${mediaKey}_s${seasonNumber}_e${episodeNumber}"

    fun put(key: String, stream: CapturedStream) {
        val existing = cache[key]
        val shouldReplace = existing == null ||
            (System.currentTimeMillis() - existing.capturedAtMs) > CACHE_TTL_MS ||
            (stream.hasHindiTrack && !existing.hasHindiTrack) ||
            (stream.isMasterPlaylist && !existing.isMasterPlaylist) ||
            (stream.availableResolutions.size > existing.availableResolutions.size) ||
            (stream.availableAudioTracks.size > existing.availableAudioTracks.size) ||
            (stream.mediaUrl == existing.mediaUrl)
        if (shouldReplace) {
            cache[key] = stream
        }
    }

    fun getFresh(key: String): CapturedStream? {
        val entry = cache[key] ?: return null
        return if ((System.currentTimeMillis() - entry.capturedAtMs) <= CACHE_TTL_MS) {
            entry
        } else {
            cache.remove(key)
            null
        }
    }

    fun getForMediaKey(mediaKey: String): CapturedStream? {
        return getFresh(buildKey(mediaKey, 0, 0))
            ?: cache.entries.firstOrNull { (k, v) ->
                k.startsWith("${mediaKey}_") && (System.currentTimeMillis() - v.capturedAtMs) <= CACHE_TTL_MS
            }?.value
    }

    fun invalidate(key: String) {
        cache.remove(key)
    }
}

/**
 * Headless in-app WebView stream extractor.
 *
 * Uses Chromium's network-level [WebViewClient.shouldInterceptRequest] (which operates below
 * cross-origin iframe CORS boundaries) to capture real `.m3u8` master/media playlists and direct
 * `.mp4`/`.mkv` stream URLs + required HTTP headers (`Referer`, `Origin`, `User-Agent`, `Cookie`).
 *
 * Never launches an external browser and destroys every headless WebView immediately after use.
 */
class EmbedStreamExtractor(private val context: Context) {

    private val verifyClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    suspend fun extractFromMirrors(
        servers: List<PlaybackServer>,
        preferredAudioLang: String = "hi",
        perMirrorTimeoutMs: Long = 10_000L,
        onStatusUpdate: (String) -> Unit = {}
    ): CapturedStream? {
        val candidates = servers.filter { it.streamUrl.startsWith("http") }
        if (candidates.isEmpty()) return null

        var bestFallback: CapturedStream? = null
        val wantHindi = preferredAudioLang.equals("hi", ignoreCase = true)

        candidates.forEachIndexed { idx, server ->
            onStatusUpdate("Scanning stream ${idx + 1}/${candidates.size}...")
            val captured = extractFromSingleMirror(
                embedUrl = server.streamUrl,
                serverId = server.id,
                timeoutMs = perMirrorTimeoutMs
            )
            if (captured != null) {
                // If user wants Hindi and this stream explicitly contains Hindi, return immediately!
                if (!wantHindi || captured.hasHindiTrack) {
                    return captured
                }
                // Keep best fallback while checking up to 2 more mirrors for an explicit Hindi track
                val currentFallback = bestFallback
                if (currentFallback == null ||
                    (captured.isMasterPlaylist && !currentFallback.isMasterPlaylist) ||
                    captured.availableResolutions.size > currentFallback.availableResolutions.size
                ) {
                    bestFallback = captured
                }
                if (idx >= 2) {
                    return bestFallback
                }
            }
        }
        return bestFallback
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun extractFromSingleMirror(
        embedUrl: String,
        serverId: String,
        timeoutMs: Long
    ): CapturedStream? {
        val deferred = CompletableDeferred<CapturedStream?>()
        val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val checkedUrls = ConcurrentHashMap.newKeySet<String>()
        val destroyed = AtomicBoolean(false)
        var webView: WebView? = null

        try {
            withContext(Dispatchers.Main) {
                val wv = WebView(context.applicationContext).apply {
                    layout(0, 0, 1280, 720)
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        mediaPlaybackRequiresUserGesture = false
                        javaScriptCanOpenWindowsAutomatically = false
                        setSupportMultipleWindows(false)
                        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        userAgentString = DEFAULT_MOBILE_USER_AGENT
                    }
                    webViewClient = object : WebViewClient() {
                        override fun onRenderProcessGone(
                            view: WebView?,
                            detail: android.webkit.RenderProcessGoneDetail?
                        ): Boolean {
                            runCatching { view?.destroy() }
                            return true
                        }

                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): WebResourceResponse? {
                            if (destroyed.get() || deferred.isCompleted) return null
                            val reqUrl = request?.url?.toString().orEmpty()
                            if (reqUrl.isBlank() || !isLikelyMediaUrl(reqUrl)) return null
                            if (!checkedUrls.add(reqUrl)) return null

                            val hdrs = buildCaptureHeaders(reqUrl, embedUrl, request?.requestHeaders.orEmpty())
                            ioScope.launch {
                                if (destroyed.get() || deferred.isCompleted) return@launch
                                val verified = verifyStreamCandidate(
                                    client = verifyClient,
                                    url = reqUrl,
                                    headers = hdrs,
                                    sourceEmbedUrl = embedUrl,
                                    sourceServerId = serverId
                                )
                                if (verified != null && !deferred.isCompleted) {
                                    deferred.complete(verified)
                                }
                            }
                            return null
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (destroyed.get() || deferred.isCompleted) return
                            // Detect soft-404 pages ("We Couldn't Find This Content") to skip fast,
                            // and gently trigger play buttons so lazy players request their .m3u8 manifest.
                            view?.evaluateJavascript(
                                """
                                (function(){
                                  try {
                                    var bodyTxt = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
                                    var softErrors = [
                                      "couldn't find this content",
                                      "could not find this content",
                                      "we couldn't find",
                                      "content not found",
                                      "media not found",
                                      "video not found",
                                      "check back another time",
                                      "this media is unavailable",
                                      "no sources found",
                                      "error 404",
                                      "404 not found",
                                      "sorry, you have been blocked",
                                      "you have been blocked",
                                      "unable to access",
                                      "attention required! | cloudflare",
                                      "cloudflare ray id",
                                      "access denied",
                                      "403 forbidden"
                                    ];
                                    for (var i = 0; i < softErrors.length; i++) {
                                      if (bodyTxt.indexOf(softErrors[i]) !== -1 && document.querySelectorAll('video').length === 0) {
                                        return 'SOFT_ERROR';
                                      }
                                    }
                                    var vids = document.querySelectorAll('video');
                                    for (var v = 0; v < vids.length; v++) {
                                      try { vids[v].muted = true; vids[v].play().catch(function(){}); } catch(e) {}
                                    }
                                    var playSelectors = 'button[aria-label*="Play"],button[title*="Play"],.jw-display-icon-container,.vjs-big-play-button,.plyr__control--overlaid,.play-btn,#play';
                                    var btns = document.querySelectorAll(playSelectors);
                                    for (var b = 0; b < Math.min(btns.length, 3); b++) {
                                      try { btns[b].click(); } catch(e) {}
                                    }
                                  } catch(e) {}
                                  return 'OK';
                                })();
                                """.trimIndent()
                            ) { result ->
                                if (result?.contains("SOFT_ERROR") == true && !deferred.isCompleted) {
                                    deferred.complete(null)
                                }
                            }
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?
                        ) {
                            if (request?.isForMainFrame == true && !deferred.isCompleted) {
                                deferred.complete(null)
                            }
                        }

                        override fun onReceivedHttpError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            errorResponse: WebResourceResponse?
                        ) {
                            val code = errorResponse?.statusCode ?: 0
                            if (request?.isForMainFrame == true && code >= 400 && !deferred.isCompleted) {
                                deferred.complete(null)
                            }
                        }
                    }
                }
                webView = wv
                wv.loadUrl(embedUrl)
            }

            return withTimeoutOrNull(timeoutMs) { deferred.await() }
        } catch (_: Exception) {
            return null
        } finally {
            destroyed.set(true)
            withContext(Dispatchers.Main) {
                runCatching {
                    webView?.apply {
                        stopLoading()
                        loadUrl("about:blank")
                        onPause()
                        removeAllViews()
                        destroy()
                    }
                    webView = null
                }
            }
        }
    }

    companion object {
        const val DEFAULT_MOBILE_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

        private val BLOCKED_DOMAIN_TOKENS = listOf(
            "doubleclick",
            "googlesyndication",
            "google-analytics",
            "googletagmanager",
            "histats",
            "popads",
            "adsterra",
            "exoclick",
            "propellerads",
            "mc.yandex",
            "cloudflareinsights",
            "sentry.io",
            "facebook.com",
            "connect.facebook",
            "platform.twitter",
            "adservice",
            "adnxs"
        )

        private val NON_MEDIA_EXTENSIONS = listOf(
            ".js", ".css", ".png", ".jpg", ".jpeg", ".gif", ".webp", ".svg", ".ico",
            ".woff", ".woff2", ".ttf", ".otf", ".vtt", ".srt", ".ass", ".html",
            ".htm", ".ts", ".m4s", ".aac", ".key", ".xml"
        )

        private val SOFT_ERROR_PHRASES = listOf(
            "couldn't find this content",
            "could not find this content",
            "we couldn't find",
            "content not found",
            "media not found",
            "video not found",
            "file not found",
            "no video found",
            "check back another time",
            "this media is unavailable",
            "content is unavailable",
            "no sources found",
            "no stream found",
            "error 404",
            "404 not found",
            "file was deleted",
            "sorry, we couldn't",
            "sorry, you have been blocked",
            "you have been blocked",
            "unable to access",
            "attention required! | cloudflare",
            "cloudflare ray id",
            "access denied",
            "403 forbidden"
        )

        fun isSoftErrorPageText(pageText: String): Boolean {
            val clean = pageText.trim().lowercase()
            if (clean.isEmpty()) return false
            return SOFT_ERROR_PHRASES.any { clean.contains(it) }
        }

        fun isLikelyMediaUrl(url: String): Boolean {
            val lower = url.trim().lowercase()
            if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
            if (BLOCKED_DOMAIN_TOKENS.any { lower.contains(it) }) return false

            val pathOnly = lower.substringBefore("?").substringBefore("#")
            if (NON_MEDIA_EXTENSIONS.any { pathOnly.endsWith(it) }) return false

            // Direct HLS playlist or manifest proxy URL
            if (pathOnly.endsWith(".m3u8") ||
                lower.contains(".m3u8?") ||
                lower.contains(".m3u8&") ||
                lower.contains("/m3u8/") ||
                pathOnly.endsWith("/master.txt") ||
                pathOnly.endsWith("/index.txt") ||
                (lower.contains("/hls/") && (lower.contains("master") || lower.contains("index") || lower.contains("playlist")))
            ) {
                return true
            }

            // Direct MP4 / MKV / WebM media file
            if (pathOnly.endsWith(".mp4") || pathOnly.endsWith(".mkv") || pathOnly.endsWith(".webm")) {
                return !lower.contains("trailer") && !lower.contains("preview_thumb")
            }

            return false
        }

        fun buildCaptureHeaders(
            mediaUrl: String,
            embedUrl: String,
            requestHeaders: Map<String, String>
        ): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            requestHeaders.forEach { (k, v) ->
                if (k.equals("Referer", true) ||
                    k.equals("Origin", true) ||
                    k.equals("User-Agent", true) ||
                    k.equals("Accept", true)
                ) {
                    out[k] = v
                }
            }
            if (out.keys.none { it.equals("User-Agent", true) }) {
                out["User-Agent"] = DEFAULT_MOBILE_USER_AGENT
            }
            if (out.keys.none { it.equals("Referer", true) } && embedUrl.startsWith("http")) {
                out["Referer"] = embedUrl
            }
            val cookie = runCatching { CookieManager.getInstance().getCookie(mediaUrl) }.getOrNull()
            if (!cookie.isNullOrBlank()) {
                out["Cookie"] = cookie
            }
            return out
        }

        fun verifyStreamCandidate(
            client: OkHttpClient,
            url: String,
            headers: Map<String, String>,
            sourceEmbedUrl: String,
            sourceServerId: String
        ): CapturedStream? {
            return runCatching {
                val lower = url.lowercase()
                val looksDirectVideo = lower.substringBefore("?").let {
                    it.endsWith(".mp4") || it.endsWith(".mkv") || it.endsWith(".webm")
                }

                val reqBuilder = Request.Builder().url(url)
                headers.forEach { (k, v) -> reqBuilder.header(k, v) }
                if (looksDirectVideo) {
                    reqBuilder.header("Range", "bytes=0-65535")
                }

                client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 206) return@runCatching null
                    val contentType = resp.header("Content-Type").orEmpty().lowercase()

                    if (!looksDirectVideo) {
                        val bodyStr = resp.body?.string().orEmpty()
                        val isHls = bodyStr.trimStart().startsWith("#EXTM3U") ||
                            contentType.contains("mpegurl")
                        if (!isHls || bodyStr.length < 24) return@runCatching null

                        val parsed = HlsManifestParser.parseMasterPlaylist(url, bodyStr)
                        // Reject empty playlists with neither variants nor segments
                        val hasSegments = bodyStr.contains("#EXTINF:")
                        if (!parsed.isMaster && !hasSegments) return@runCatching null

                        return@runCatching CapturedStream(
                            mediaUrl = url,
                            isHls = true,
                            headers = headers,
                            sourceEmbedUrl = sourceEmbedUrl,
                            sourceServerId = sourceServerId,
                            availableResolutions = parsed.availableResolutions,
                            availableAudioTracks = parsed.availableAudioLabels,
                            hasHindiTrack = parsed.hasHindiAudio,
                            isMasterPlaylist = parsed.isMaster
                        )
                    } else {
                        val isVideo = contentType.startsWith("video/") ||
                            contentType.contains("octet-stream")
                        if (!isVideo) return@runCatching null
                        val contentRangeTotal = resp.header("Content-Range")
                            ?.substringAfter("/")
                            ?.toLongOrNull()
                        val contentLen = contentRangeTotal ?: resp.body?.contentLength() ?: -1L
                        // Ignore tiny < 512 KB logo bumpers or ad clips
                        if (contentLen in 0L until 512_000L) return@runCatching null

                        return@runCatching CapturedStream(
                            mediaUrl = url,
                            isHls = false,
                            headers = headers,
                            sourceEmbedUrl = sourceEmbedUrl,
                            sourceServerId = sourceServerId,
                            isMasterPlaylist = false
                        )
                    }
                }
            }.getOrNull()
        }
    }
}
