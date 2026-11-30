package com.example.vega

import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.asyncFunction
import com.dokar.quickjs.binding.define
import com.dokar.quickjs.binding.function
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.select.Elements
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext

/**
 * Sandboxed QuickJS runtime for executing Vega provider JavaScript modules
 * (`posts`, `meta`, `episodes`, `stream`) using Kotlin's OkHttp + Jsoup bridges.
 *
 * Security boundaries:
 * - No access to Android Context, Room, Firebase, filesystem, or BuildConfig secrets.
 * - Strict `http://` and `https://` URL validation on all outbound network calls.
 * - Per-session CookieJar supporting redirects and `Set-Cookie` headers.
 */
class VegaJsRuntime(
    private val httpClient: OkHttpClient = defaultVegaOkHttpClient(),
    private val kvStorage: VegaKvStorage = InMemoryVegaKvStorage(),
    private val baseUrlResolver: suspend (String) -> String = { "" }
) {

    suspend fun executeGetPosts(
        providerId: String,
        scriptSource: String,
        filter: String,
        page: Int = 1
    ): Result<List<VegaPost>> = runCatching {
        val argsJson = JSONObject()
            .put("filter", filter)
            .put("page", page)
            .toString()
        val raw = evaluateProviderFunction(
            providerId = providerId,
            scriptSource = scriptSource,
            functionName = "getPosts",
            argsJson = argsJson
        )
        parsePostsJson(raw, providerId)
    }

    suspend fun executeGetSearchPosts(
        providerId: String,
        scriptSource: String,
        searchQuery: String,
        page: Int = 1
    ): Result<List<VegaPost>> = runCatching {
        val argsJson = JSONObject()
            .put("searchQuery", searchQuery)
            .put("page", page)
            .toString()
        val raw = evaluateProviderFunction(
            providerId = providerId,
            scriptSource = scriptSource,
            functionName = "getSearchPosts",
            argsJson = argsJson
        )
        parsePostsJson(raw, providerId)
    }

    suspend fun executeGetMeta(
        providerId: String,
        scriptSource: String,
        link: String
    ): Result<VegaMeta> = runCatching {
        val argsJson = JSONObject()
            .put("link", link)
            .toString()
        val raw = evaluateProviderFunction(
            providerId = providerId,
            scriptSource = scriptSource,
            functionName = "getMeta",
            argsJson = argsJson
        )
        parseMetaJson(raw)
    }

    suspend fun executeGetEpisodes(
        providerId: String,
        scriptSource: String,
        url: String
    ): Result<List<VegaEpisode>> = runCatching {
        val argsJson = JSONObject()
            .put("url", url)
            .toString()
        val raw = evaluateProviderFunction(
            providerId = providerId,
            scriptSource = scriptSource,
            functionName = "getEpisodes",
            argsJson = argsJson
        )
        parseEpisodesJson(raw)
    }

    suspend fun executeGetStream(
        providerId: String,
        scriptSource: String,
        link: String,
        type: String,
        isDownload: Boolean = false,
        releaseTitle: String = ""
    ): Result<List<VegaStream>> = runCatching {
        val argsJson = JSONObject()
            .put("link", link)
            .put("type", type)
            .put("isDownload", isDownload)
            .toString()
        val raw = evaluateProviderFunction(
            providerId = providerId,
            scriptSource = scriptSource,
            functionName = "getStream",
            argsJson = argsJson
        )
        parseStreamsJson(raw, providerId = providerId, releaseTitle = releaseTitle)
    }

    private suspend fun evaluateProviderFunction(
        providerId: String,
        scriptSource: String,
        functionName: String,
        argsJson: String
    ): String = withContext(Dispatchers.IO) {
        val domSession = JsoupDomRegistry()
        val quickJs = QuickJs.create(Dispatchers.IO)
        try {
            val activeCalls = ConcurrentHashMap<String, okhttp3.Call>()
            quickJs.define("__lumtvBridge") {
                asyncFunction("httpRequest") { args ->
                    coroutineContext.ensureActive()
                    val reqJson = args.getOrNull(0)?.toString().orEmpty()
                    performHttpRequest(reqJson, activeCalls)
                }
                function("cancelHttp") { args ->
                    val callId = args.getOrNull(0)?.toString().orEmpty()
                    activeCalls.remove(callId)?.cancel()
                    Unit
                }
                asyncFunction("kvGet") { args ->
                    val key = args.getOrNull(0)?.toString().orEmpty()
                    kvStorage.getString(providerId, key)
                }
                asyncFunction("kvSet") { args ->
                    val key = args.getOrNull(0)?.toString().orEmpty()
                    val value = args.getOrNull(1)?.toString().orEmpty()
                    kvStorage.setString(providerId, key, value)
                    true
                }
                asyncFunction("kvDelete") { args ->
                    val key = args.getOrNull(0)?.toString().orEmpty()
                    kvStorage.deleteKey(providerId, key)
                    true
                }
                asyncFunction("getBaseUrl") { args ->
                    val targetId = args.getOrNull(0)?.toString()?.takeIf { it.isNotBlank() } ?: providerId
                    baseUrlResolver(targetId)
                }
                function("domLoad") { args ->
                    val html = args.getOrNull(0)?.toString().orEmpty()
                    domSession.load(html)
                }
                function("domQuery") { args ->
                    val docId = (args.getOrNull(0) as? Number)?.toInt() ?: 0
                    val scopeIdsJson = args.getOrNull(1)?.toString().orEmpty()
                    val selector = args.getOrNull(2)?.toString().orEmpty()
                    val mode = args.getOrNull(3)?.toString().orEmpty()
                    domSession.query(docId, scopeIdsJson, selector, mode)
                }
                function("domAttr") { args ->
                    val docId = (args.getOrNull(0) as? Number)?.toInt() ?: 0
                    val elemIdsJson = args.getOrNull(1)?.toString().orEmpty()
                    val attrName = args.getOrNull(2)?.toString().orEmpty()
                    domSession.attr(docId, elemIdsJson, attrName)
                }
                function("domText") { args ->
                    val docId = (args.getOrNull(0) as? Number)?.toInt() ?: 0
                    val elemIdsJson = args.getOrNull(1)?.toString().orEmpty()
                    domSession.text(docId, elemIdsJson)
                }
                function("domHtml") { args ->
                    val docId = (args.getOrNull(0) as? Number)?.toInt() ?: 0
                    val elemIdsJson = args.getOrNull(1)?.toString().orEmpty()
                    domSession.html(docId, elemIdsJson)
                }
                function("base64Encode") { args ->
                    val input = args.getOrNull(0)?.toString().orEmpty()
                    Base64.getEncoder().encodeToString(input.toByteArray(StandardCharsets.UTF_8))
                }
                function("base64Decode") { args ->
                    val input = args.getOrNull(0)?.toString().orEmpty().trim()
                    runCatching {
                        String(Base64.getDecoder().decode(input), StandardCharsets.UTF_8)
                    }.getOrDefault("")
                }
            }

            val bootstrapScript = buildBootstrapJs(
                providerId = providerId,
                scriptSource = scriptSource,
                functionName = functionName,
                argsJson = argsJson
            )
            val result = quickJs.evaluate<String>(bootstrapScript)
            coroutineContext.ensureActive()
            result
        } finally {
            domSession.clear()
            quickJs.close()
        }
    }

    private fun performHttpRequest(
        reqJson: String,
        activeCalls: ConcurrentHashMap<String, okhttp3.Call>
    ): String {
        val reqObj = JSONObject(reqJson)
        val callId = reqObj.optString("callId", "")
        val url = reqObj.optString("url", "").trim()
        val parsed = url.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Blocked non-HTTP URL in Vega sandbox: $url")
        if (parsed.scheme != "http" && parsed.scheme != "https") {
            throw IllegalArgumentException("Unsupported scheme: ${parsed.scheme}")
        }

        val method = reqObj.optString("method", "GET").trim().uppercase()
        val headersObj = reqObj.optJSONObject("headers")
        val builder = Request.Builder().url(parsed)
        if (headersObj != null) {
            val keys = headersObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = headersObj.optString(k, "")
                if (k.isNotBlank() && v.isNotBlank()) {
                    builder.header(k, v)
                }
            }
        }
        val bodyStr = if (reqObj.has("data") && !reqObj.isNull("data")) reqObj.optString("data") else null
        val contentType = headersObj?.optString("Content-Type")
            ?.takeIf { it.isNotBlank() }
            ?: "application/x-www-form-urlencoded; charset=UTF-8"

        when (method) {
            "HEAD" -> builder.head()
            "POST" -> builder.post((bodyStr ?: "").toRequestBody(contentType.toMediaTypeOrNull()))
            "PUT" -> builder.put((bodyStr ?: "").toRequestBody(contentType.toMediaTypeOrNull()))
            "DELETE" -> {
                if (bodyStr != null) builder.delete(bodyStr.toRequestBody(contentType.toMediaTypeOrNull()))
                else builder.delete()
            }
            else -> builder.get()
        }

        val timeoutMs = reqObj.optLong("timeout", 15_000L).coerceIn(1_000L, 45_000L)
        val callClient = if (timeoutMs != 15_000L) {
            httpClient.newBuilder()
                .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .build()
        } else {
            httpClient
        }
        val call = callClient.newCall(builder.build())
        if (callId.isNotBlank()) activeCalls[callId] = call
        return try {
            call.execute().use { resp ->
                val respBody = resp.body?.string().orEmpty()
                val respHeaders = JSONObject()
                resp.headers.names().forEach { name ->
                    respHeaders.put(name.lowercase(), resp.headers[name].orEmpty())
                }
                JSONObject()
                    .put("status", resp.code)
                    .put("ok", resp.isSuccessful)
                    .put("url", resp.request.url.toString())
                    .put("headers", respHeaders)
                    .put("dataText", respBody)
                    .toString()
            }
        } finally {
            if (callId.isNotBlank()) activeCalls.remove(callId)
        }
    }

    private fun buildBootstrapJs(
        providerId: String,
        scriptSource: String,
        functionName: String,
        argsJson: String
    ): String {
        val quotedArgs = JSONObject.quote(argsJson)
        val quotedFn = JSONObject.quote(functionName)
        val quotedProviderId = JSONObject.quote(providerId)

        return """
            await (async () => {
              const globalScope = globalThis;
              globalScope.atob = (s) => __lumtvBridge.base64Decode(String(s ?? ""));
              globalScope.btoa = (s) => __lumtvBridge.base64Encode(String(s ?? ""));
              globalScope.console = {
                log: () => {},
                warn: () => {},
                error: () => {}
              };

              class LumAbortSignal {
                constructor() {
                  this.aborted = false;
                  this.listeners = [];
                }
                addEventListener(type, cb) {
                  if (type === "abort" && typeof cb === "function") {
                    if (this.aborted) cb();
                    else this.listeners.push(cb);
                  }
                }
              }
              class LumAbortController {
                constructor() {
                  this.signal = new LumAbortSignal();
                }
                abort() {
                  if (this.signal.aborted) return;
                  this.signal.aborted = true;
                  for (const cb of this.signal.listeners) {
                    try { cb(); } catch (_) {}
                  }
                }
              }
              globalScope.AbortController = LumAbortController;
              globalScope.AbortSignal = LumAbortSignal;

              const commonHeaders = {
                "User-Agent": "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36",
                "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                "Accept-Language": "en-US,en;q=0.9"
              };

              function normalizeAxiosBody(data) {
                if (data === undefined || data === null) return null;
                if (typeof data === "string") return data;
                if (typeof data === "object") {
                  if (typeof data.toString === "function" && data._isFormEncoded) {
                    return data.toString();
                  }
                  return JSON.stringify(data);
                }
                return String(data);
              }

              async function axiosRequest(configOrUrl, maybeConfig) {
                let cfg = typeof configOrUrl === "string"
                  ? Object.assign({ url: configOrUrl }, maybeConfig || {})
                  : Object.assign({}, configOrUrl || {});
                const method = (cfg.method || "GET").toUpperCase();
                let finalUrl = String(cfg.url || "");
                if (cfg.params && typeof cfg.params === "object") {
                  const pairs = Object.entries(cfg.params)
                    .filter(([, v]) => v !== undefined && v !== null)
                    .map(([k, v]) => encodeURIComponent(k) + "=" + encodeURIComponent(String(v)));
                  if (pairs.length > 0) {
                    finalUrl += (finalUrl.includes("?") ? "&" : "?") + pairs.join("&");
                  }
                }
                const callId = "call_" + Math.random().toString(36).slice(2);
                if (cfg.signal && typeof cfg.signal.addEventListener === "function") {
                  if (cfg.signal.aborted) {
                    throw new Error("Request aborted");
                  }
                  cfg.signal.addEventListener("abort", () => {
                    __lumtvBridge.cancelHttp(callId);
                  });
                }
                const mergedHeaders = Object.assign({}, commonHeaders, cfg.headers || {});
                const rawPayload = JSON.stringify({
                  callId,
                  url: finalUrl,
                  method,
                  headers: mergedHeaders,
                  data: normalizeAxiosBody(cfg.data),
                  timeout: Number(cfg.timeout || 15000)
                });
                const rawResp = await __lumtvBridge.httpRequest(rawPayload);
                const parsed = JSON.parse(rawResp);
                let dataValue = parsed.dataText;
                const ct = (parsed.headers && parsed.headers["content-type"]) || "";
                if (ct.includes("application/json") || (dataValue && (dataValue.trim().startsWith("{") || dataValue.trim().startsWith("[")))) {
                  try {
                    dataValue = JSON.parse(dataValue);
                  } catch (_) {}
                }
                if (parsed.status >= 400 && !(cfg.validateStatus && cfg.validateStatus(parsed.status))) {
                  const err = new Error("Request failed with status code " + parsed.status);
                  err.response = { status: parsed.status, headers: parsed.headers, data: dataValue };
                  throw err;
                }
                return {
                  data: dataValue,
                  status: parsed.status,
                  headers: parsed.headers,
                  request: { res: { responseUrl: parsed.url } }
                };
              }

              const axios = (cfg, extra) => axiosRequest(cfg, extra);
              axios.get = (url, cfg) => axiosRequest(Object.assign({}, cfg || {}, { url, method: "GET" }));
              axios.post = (url, data, cfg) => axiosRequest(Object.assign({}, cfg || {}, { url, data, method: "POST" }));
              axios.head = (url, cfg) => axiosRequest(Object.assign({}, cfg || {}, { url, method: "HEAD" }));
              axios.request = (cfg) => axiosRequest(cfg);

              function createCheerioInstance(html) {
                const docId = __lumtvBridge.domLoad(String(html || ""));
                function wrap(ids) {
                  const list = Array.isArray(ids) ? ids : [];
                  const wrapper = {
                    length: list.length,
                    _ids: list,
                    find(sel) {
                      const next = JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify(list), String(sel || ""), "find"));
                      return wrap(next);
                    },
                    children(sel) {
                      const next = JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify(list), String(sel || "*"), "children"));
                      return wrap(next);
                    },
                    parent() {
                      const next = JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify(list), "", "parent"));
                      return wrap(next);
                    },
                    closest(sel) {
                      const next = JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify(list), String(sel || ""), "closest"));
                      return wrap(next);
                    },
                    first() {
                      return wrap(list.length > 0 ? [list[0]] : []);
                    },
                    last() {
                      return wrap(list.length > 0 ? [list[list.length - 1]] : []);
                    },
                    eq(idx) {
                      const i = idx < 0 ? list.length + idx : idx;
                      return wrap(i >= 0 && i < list.length ? [list[i]] : []);
                    },
                    attr(name) {
                      const val = __lumtvBridge.domAttr(docId, JSON.stringify(list), String(name || ""));
                      return val === "__LUMTV_NULL__" ? undefined : val;
                    },
                    text() {
                      return __lumtvBridge.domText(docId, JSON.stringify(list));
                    },
                    html() {
                      const val = __lumtvBridge.domHtml(docId, JSON.stringify(list));
                      return val === "__LUMTV_NULL__" ? null : val;
                    },
                    each(cb) {
                      list.forEach((id, idx) => cb.call(wrap([id]), idx, wrap([id])));
                      return wrapper;
                    },
                    map(cb) {
                      const mapped = list.map((id, idx) => cb.call(wrap([id]), idx, wrap([id])));
                      return { get: () => mapped };
                    },
                    toArray() {
                      return list.map((id) => wrap([id]));
                    }
                  };
                  return wrapper;
                }
                return function $(selectorOrWrapper, context) {
                  if (selectorOrWrapper && selectorOrWrapper._ids) {
                    return selectorOrWrapper;
                  }
                  const scopeIds = context && context._ids ? context._ids : [-1];
                  const next = JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify(scopeIds), String(selectorOrWrapper || ""), "select"));
                  return wrap(next);
                };
              }

              const cheerio = {
                load: (html) => createCheerioInstance(html)
              };

              const providerContext = {
                axios,
                cheerio,
                commonHeaders,
                kvStore: {
                  get: (k) => __lumtvBridge.kvGet(String(k)),
                  set: (k, v) => __lumtvBridge.kvSet(String(k), String(v ?? "")),
                  delete: (k) => __lumtvBridge.kvDelete(String(k))
                },
                getBaseUrl: (id) => __lumtvBridge.getBaseUrl(String(id || $quotedProviderId)),
                extractors: {}
              };

              const module = { exports: {} };
              const exports = module.exports;
              const runner = new Function("module", "exports", "require", __LUMTV_PROVIDER_SCRIPT_SOURCE__);
              runner(module, exports, (modName) => {
                if (modName === "axios") return axios;
                if (modName === "cheerio") return cheerio;
                throw new Error("Unsupported Node module in Vega Android sandbox: " + modName);
              });

              const exported = module.exports || exports;
              const fnName = $quotedFn;
              const fn = exported[fnName];
              if (typeof fn !== "function") {
                throw new Error("Provider function '" + fnName + "' is not exported");
              }
              const parsedArgs = JSON.parse($quotedArgs);
              parsedArgs.providerContext = providerContext;
              const controller = new LumAbortController();
              parsedArgs.signal = controller.signal;
              const output = await fn(parsedArgs);
              return JSON.stringify(output ?? null);
            })()
        """.trimIndent().replace("__LUMTV_PROVIDER_SCRIPT_SOURCE__", JSONObject.quote(scriptSource))
    }

    companion object {
        fun defaultVegaOkHttpClient(): OkHttpClient {
            return OkHttpClient.Builder()
                .cookieJar(InMemoryVegaCookieJar())
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
        }

        internal fun parsePostsJson(raw: String, providerId: String): List<VegaPost> {
            if (raw.isBlank() || raw == "null") return emptyList()
            val arr = JSONArray(raw)
            return buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val title = obj.optString("title", "").trim()
                    val link = obj.optString("link", "").trim()
                    if (title.isNotBlank() && link.isNotBlank()) {
                        add(
                            VegaPost(
                                title = title,
                                link = link,
                                image = obj.optString("image", "").trim(),
                                providerId = providerId
                            )
                        )
                    }
                }
            }
        }

        internal fun parseMetaJson(raw: String): VegaMeta {
            val obj = JSONObject(raw)
            val tagsArr = obj.optJSONArray("tags")
            val tags = buildList {
                if (tagsArr != null) {
                    for (i in 0 until tagsArr.length()) {
                        val t = tagsArr.optString(i, "").trim()
                        if (t.isNotBlank()) add(t)
                    }
                }
            }
            val linkListArr = obj.optJSONArray("linkList")
            val groups = buildList {
                if (linkListArr != null) {
                    for (i in 0 until linkListArr.length()) {
                        val grp = linkListArr.optJSONObject(i) ?: continue
                        val directArr = grp.optJSONArray("directLinks")
                        val directLinks = buildList {
                            if (directArr != null) {
                                for (j in 0 until directArr.length()) {
                                    val dl = directArr.optJSONObject(j) ?: continue
                                    val link = dl.optString("link", "").trim()
                                    if (link.isNotBlank()) {
                                        add(
                                            VegaDirectLinkItem(
                                                title = dl.optString("title", "").trim(),
                                                link = link,
                                                quality = dl.optString("quality", "").trim(),
                                                episodesLink = dl.optString("episodesLink", "").trim()
                                            )
                                        )
                                    }
                                }
                            }
                        }
                        add(
                            VegaLinkGroup(
                                title = grp.optString("title", "").trim(),
                                quality = grp.optString("quality", "").trim(),
                                episodesLink = grp.optString("episodesLink", "").trim(),
                                directLinks = directLinks
                            )
                        )
                    }
                }
            }
            return VegaMeta(
                title = obj.optString("title", "").trim(),
                synopsis = obj.optString("synopsis", "").trim(),
                image = obj.optString("image", "").trim(),
                imdbId = obj.optString("imdbId", "").trim(),
                type = obj.optString("type", "movie").trim(),
                tags = tags,
                linkList = groups
            )
        }

        internal fun parseEpisodesJson(raw: String): List<VegaEpisode> {
            if (raw.isBlank() || raw == "null") return emptyList()
            val arr = JSONArray(raw)
            return buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val link = obj.optString("link", "").trim()
                    if (link.isNotBlank()) {
                        add(
                            VegaEpisode(
                                title = obj.optString("title", "Episode ${i + 1}").trim(),
                                link = link
                            )
                        )
                    }
                }
            }
        }

        internal fun parseStreamsJson(
            raw: String,
            providerId: String,
            releaseTitle: String
        ): List<VegaStream> {
            if (raw.isBlank() || raw == "null") return emptyList()
            val arr = JSONArray(raw)
            return buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val link = obj.optString("link", "").trim()
                    if (link.isBlank()) continue
                    val headers = linkedMapOf<String, String>()
                    obj.optJSONObject("headers")?.let { hdr ->
                        val keys = hdr.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val v = hdr.optString(k, "")
                            if (k.isNotBlank() && v.isNotBlank()) headers[k] = v
                        }
                    }
                    val subs = buildList {
                        val subsArr = obj.optJSONArray("subtitles")
                        if (subsArr != null) {
                            for (j in 0 until subsArr.length()) {
                                val s = subsArr.optJSONObject(j) ?: continue
                                val uri = s.optString("uri", s.optString("url", "")).trim()
                                if (uri.isNotBlank()) {
                                    add(
                                        VegaSubtitle(
                                            title = s.optString("title", s.optString("language", "Subtitles")).trim(),
                                            language = s.optString("language", s.optString("lang", "en")).trim(),
                                            uri = uri,
                                            format = s.optString("type", s.optString("format", "srt")).trim()
                                        )
                                    )
                                }
                            }
                        }
                    }
                    val drmObj = obj.optJSONObject("drm")
                    val drm = drmObj?.let {
                        VegaDrmConfig(
                            licenseServer = it.optString("licenseServer", "").trim(),
                            clearKeysJson = it.optJSONObject("clearKeys")?.toString().orEmpty()
                        )
                    }
                    add(
                        VegaStream(
                            server = obj.optString("server", "Vega Server ${i + 1}").trim(),
                            link = link,
                            type = obj.optString("type", inferTypeFromUrl(link)).trim(),
                            quality = obj.optString("quality", "").trim(),
                            headers = headers,
                            subtitles = subs,
                            drm = drm,
                            providerId = providerId,
                            releaseTitle = releaseTitle
                        )
                    )
                }
            }
        }

        private fun inferTypeFromUrl(url: String): String {
            val lower = url.lowercase()
            return when {
                lower.contains(".m3u8") -> "m3u8"
                lower.contains(".mpd") -> "dash"
                lower.contains(".mkv") -> "mkv"
                lower.contains(".webm") -> "webm"
                lower.contains(".mp4") -> "mp4"
                else -> "mp4"
            }
        }
    }
}

private class InMemoryVegaCookieJar : CookieJar {
    private val cookieStore = ConcurrentHashMap<String, MutableList<Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val existing = cookieStore.getOrPut(url.host) { mutableListOf() }
        synchronized(existing) {
            cookies.forEach { incoming ->
                existing.removeAll { it.name == incoming.name && it.path == incoming.path }
                existing.add(incoming)
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        val stored = cookieStore[url.host] ?: return emptyList()
        return synchronized(stored) {
            stored.removeAll { it.expiresAt < now }
            stored.filter { it.matches(url) }
        }
    }
}

/**
 * Lightweight Jsoup-backed element registry exposing Cheerio-compatible selectors
 * to QuickJS without allocating Node DOM libraries inside JS.
 */
private class JsoupDomRegistry {
    private val docSeq = AtomicInteger(1)
    private val docs = ConcurrentHashMap<Int, Document>()
    private val nodesByDoc = ConcurrentHashMap<Int, MutableList<Element>>()

    fun load(html: String): Int {
        val docId = docSeq.getAndIncrement()
        val doc = Jsoup.parse(html)
        docs[docId] = doc
        nodesByDoc[docId] = mutableListOf(doc)
        return docId
    }

    fun query(docId: Int, scopeIdsJson: String, selector: String, mode: String): String {
        val doc = docs[docId] ?: return "[]"
        val nodePool = nodesByDoc[docId] ?: return "[]"
        val scopeIds = parseIdArray(scopeIdsJson)
        val scopes = if (scopeIds.isEmpty() || (scopeIds.size == 1 && scopeIds[0] == -1)) {
            listOf<Element>(doc)
        } else {
            scopeIds.mapNotNull { id -> nodePool.getOrNull(id) }
        }

        val cleanSelector = normalizeCheerioSelector(selector)
        val matched = linkedSetOf<Element>()
        for (scope in scopes) {
            when (mode) {
                "children" -> {
                    val kids = scope.children()
                    if (cleanSelector == "*" || cleanSelector.isBlank()) {
                        matched.addAll(kids)
                    } else {
                        matched.addAll(kids.select(cleanSelector))
                    }
                }
                "parent" -> scope.parent()?.let { matched.add(it) }
                "closest" -> {
                    if (cleanSelector.isNotBlank()) {
                        scope.closest(cleanSelector)?.let { matched.add(it) }
                    }
                }
                else -> {
                    if (cleanSelector.isNotBlank()) {
                        val result: Elements = scope.select(cleanSelector)
                        matched.addAll(result)
                    }
                }
            }
        }

        val outIds = JSONArray()
        matched.forEach { el ->
            var idx = nodePool.indexOfFirst { it === el }
            if (idx == -1) {
                idx = nodePool.size
                nodePool.add(el)
            }
            outIds.put(idx)
        }
        return outIds.toString()
    }

    fun attr(docId: Int, elemIdsJson: String, attrName: String): String {
        val first = firstElement(docId, elemIdsJson) ?: return "__LUMTV_NULL__"
        if (!first.hasAttr(attrName)) return "__LUMTV_NULL__"
        return first.attr(attrName)
    }

    fun text(docId: Int, elemIdsJson: String): String {
        val elements = resolveElements(docId, elemIdsJson)
        return elements.joinToString("") { it.text() }
    }

    fun html(docId: Int, elemIdsJson: String): String {
        val first = firstElement(docId, elemIdsJson) ?: return "__LUMTV_NULL__"
        return first.html()
    }

    fun clear() {
        docs.clear()
        nodesByDoc.clear()
    }

    private fun firstElement(docId: Int, elemIdsJson: String): Element? {
        val pool = nodesByDoc[docId] ?: return null
        val firstId = parseIdArray(elemIdsJson).firstOrNull() ?: return null
        return pool.getOrNull(firstId)
    }

    private fun resolveElements(docId: Int, elemIdsJson: String): List<Element> {
        val pool = nodesByDoc[docId] ?: return emptyList()
        return parseIdArray(elemIdsJson).mapNotNull { pool.getOrNull(it) }
    }

    private fun parseIdArray(raw: String): List<Int> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) add(arr.optInt(i, -1))
            }
        }.getOrDefault(emptyList())
    }

    private fun normalizeCheerioSelector(selector: String): String {
        // Jsoup uses :contains(text) cleanly; map common cheerio/jQuery :contains("foo") quotes safely
        return selector.trim()
            .replace(Regex(":contains\\((['\"])(.*?)\\1\\)")) { m ->
                ":contains(${m.groupValues[2]})"
            }
    }
}
