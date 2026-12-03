package com.example.vega

import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.asyncFunction
import com.dokar.quickjs.binding.define
import com.dokar.quickjs.binding.function
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import com.example.data.playback.NxshaNetworkConfig
import okhttp3.ConnectionPool
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.select.Elements
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.coroutineContext

/**
 * Sandboxed QuickJS runtime for executing Vega provider JavaScript modules
 * (`catalog`, `posts`, `meta`, `episodes`, `stream`) using Kotlin's OkHttp + Jsoup bridges.
 *
 * Security & Resource Hardening:
 * - No access to Android Context, Room, Firebase, filesystem, or BuildConfig secrets.
 * - Strict `http://` and `https://` scheme validation + SSRF guard blocking private,
 *   loopback, site-local, CGNAT, and cloud-metadata IP ranges across all hops & redirects.
 * - Bounded response body size ([maxResponseBytes]) and hard coroutine timeout ([maxExecutionMs]).
 * - Per-session CookieJar supporting redirects and `Set-Cookie` headers.
 */
class VegaJsRuntime(
    httpClient: OkHttpClient = defaultVegaOkHttpClient(),
    private val kvStorage: VegaKvStorage = InMemoryVegaKvStorage(),
    private val baseUrlResolver: suspend (String) -> String = { "" },
    private val allowLoopbackForTests: Boolean = false,
    private val maxResponseBytes: Long = DEFAULT_MAX_RESPONSE_BYTES,
    private val maxExecutionMs: Long = DEFAULT_EXECUTION_TIMEOUT_MS
) {
    private val guardedHttpClient: OkHttpClient = httpClient.newBuilder()
        .addNetworkInterceptor { chain ->
            val req = chain.request()
            validateSafeHttpUrl(req.url, allowLoopbackForTests)
            chain.proceed(req)
        }
        .build()

    private val guardedHttp11Client: OkHttpClient by lazy {
        guardedHttpClient.newBuilder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .build()
    }

    suspend fun executeGetCatalog(
        providerId: String,
        scriptSource: String
    ): Result<VegaCatalogResponse> = runCatching {
        val raw = evaluateCatalogScript(providerId = providerId, scriptSource = scriptSource)
        parseCatalogJson(raw)
    }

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
            .put("providerValue", providerId)
            .put("filter", "")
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
            .put("provider", providerId)
            .put("providerValue", providerId)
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
            .put("link", url)
            .put("providerValue", providerId)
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
            .put("providerValue", providerId)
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

    private suspend fun evaluateCatalogScript(
        providerId: String,
        scriptSource: String
    ): String = withContext(Dispatchers.IO) {
        val domSession = JsoupDomRegistry()
        val quickJs = QuickJs.create(Dispatchers.IO)
        val activeCalls = ConcurrentHashMap<String, okhttp3.Call>()
        val isDisposed = AtomicBoolean(false)
        val inFlightAsync = AtomicInteger(0)
        try {
            withTimeout(maxExecutionMs) {
                installQuickJsBridge(quickJs, providerId, domSession, activeCalls, isDisposed, inFlightAsync)
                val catalogBootstrap = buildBootstrapJs(
                    providerId = providerId,
                    scriptSource = scriptSource,
                    functionName = "__readCatalogExports",
                    argsJson = "{}"
                )
                val result = quickJs.evaluate<String>(catalogBootstrap)
                coroutineContext.ensureActive()
                result
            }
        } finally {
            withContext(NonCancellable) {
                isDisposed.set(true)
                activeCalls.values.forEach { runCatching { it.cancel() } }
                activeCalls.clear()
                val deadlineMs = System.currentTimeMillis() + 3_000L
                while (inFlightAsync.get() > 0 && System.currentTimeMillis() < deadlineMs) {
                    delay(15L)
                }
                delay(25L)
                domSession.clear()
                runCatching { quickJs.close() }
            }
        }
    }

    private suspend fun evaluateProviderFunction(
        providerId: String,
        scriptSource: String,
        functionName: String,
        argsJson: String
    ): String = withContext(Dispatchers.IO) {
        val domSession = JsoupDomRegistry()
        val quickJs = QuickJs.create(Dispatchers.IO)
        val activeCalls = ConcurrentHashMap<String, okhttp3.Call>()
        val isDisposed = AtomicBoolean(false)
        val inFlightAsync = AtomicInteger(0)
        try {
            withTimeout(maxExecutionMs) {
                installQuickJsBridge(quickJs, providerId, domSession, activeCalls, isDisposed, inFlightAsync)
                val bootstrapScript = buildBootstrapJs(
                    providerId = providerId,
                    scriptSource = scriptSource,
                    functionName = functionName,
                    argsJson = argsJson
                )
                val result = quickJs.evaluate<String>(bootstrapScript)
                coroutineContext.ensureActive()
                result
            }
        } finally {
            withContext(NonCancellable) {
                isDisposed.set(true)
                activeCalls.values.forEach { runCatching { it.cancel() } }
                activeCalls.clear()
                val deadlineMs = System.currentTimeMillis() + 3_000L
                while (inFlightAsync.get() > 0 && System.currentTimeMillis() < deadlineMs) {
                    delay(15L)
                }
                delay(25L)
                domSession.clear()
                runCatching { quickJs.close() }
            }
        }
    }

    private fun installQuickJsBridge(
        quickJs: QuickJs,
        providerId: String,
        domSession: JsoupDomRegistry,
        activeCalls: ConcurrentHashMap<String, okhttp3.Call>,
        isDisposed: AtomicBoolean,
        inFlightAsync: AtomicInteger
    ) {
        quickJs.define("__lumtvBridge") {
            asyncFunction("httpRequest") { args ->
                if (isDisposed.get()) return@asyncFunction """{"status":0,"ok":false,"url":"","headers":{},"dataText":""}"""
                inFlightAsync.incrementAndGet()
                try {
                    coroutineContext.ensureActive()
                    val reqJson = args.getOrNull(0)?.toString().orEmpty()
                    performHttpRequest(reqJson, activeCalls)
                } finally {
                    inFlightAsync.decrementAndGet()
                }
            }
            function("cancelHttp") { args ->
                val callId = args.getOrNull(0)?.toString().orEmpty()
                activeCalls.remove(callId)?.cancel()
                Unit
            }
            asyncFunction("kvGet") { args ->
                if (isDisposed.get()) return@asyncFunction null
                inFlightAsync.incrementAndGet()
                try {
                    val key = args.getOrNull(0)?.toString().orEmpty()
                    kvStorage.getString(providerId, key)
                } finally {
                    inFlightAsync.decrementAndGet()
                }
            }
            asyncFunction("kvSet") { args ->
                if (isDisposed.get()) return@asyncFunction false
                inFlightAsync.incrementAndGet()
                try {
                    val key = args.getOrNull(0)?.toString().orEmpty()
                    val value = args.getOrNull(1)?.toString().orEmpty()
                    kvStorage.setString(providerId, key, value)
                    true
                } finally {
                    inFlightAsync.decrementAndGet()
                }
            }
            asyncFunction("kvDelete") { args ->
                if (isDisposed.get()) return@asyncFunction false
                inFlightAsync.incrementAndGet()
                try {
                    val key = args.getOrNull(0)?.toString().orEmpty()
                    kvStorage.deleteKey(providerId, key)
                    true
                } finally {
                    inFlightAsync.decrementAndGet()
                }
            }
            asyncFunction("getBaseUrl") { args ->
                if (isDisposed.get()) return@asyncFunction ""
                inFlightAsync.incrementAndGet()
                try {
                    val targetId = args.getOrNull(0)?.toString()?.takeIf { it.isNotBlank() } ?: providerId
                    baseUrlResolver(targetId)
                } finally {
                    inFlightAsync.decrementAndGet()
                }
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
            function("domRemove") { args ->
                val docId = (args.getOrNull(0) as? Number)?.toInt() ?: 0
                val elemIdsJson = args.getOrNull(1)?.toString().orEmpty()
                domSession.remove(docId, elemIdsJson)
            }
            function("domClone") { args ->
                val docId = (args.getOrNull(0) as? Number)?.toInt() ?: 0
                val elemIdsJson = args.getOrNull(1)?.toString().orEmpty()
                domSession.cloneNodes(docId, elemIdsJson)
            }
            function("base64Encode") { args ->
                val input = args.getOrNull(0)?.toString().orEmpty()
                Base64.getEncoder().encodeToString(input.toByteArray(StandardCharsets.UTF_8))
            }
            function("base64Decode") { args ->
                val input = args.getOrNull(0)?.toString().orEmpty().trim()
                runCatching {
                    val normalized = input.replace('-', '+').replace('_', '/')
                    val padded = normalized + "=".repeat((4 - normalized.length % 4) % 4)
                    String(Base64.getDecoder().decode(padded), StandardCharsets.UTF_8)
                }.getOrDefault("")
            }
            function("md5Hex") { args ->
                val input = args.getOrNull(0)?.toString().orEmpty()
                hashHex("MD5", input)
            }
            function("sha256Hex") { args ->
                val input = args.getOrNull(0)?.toString().orEmpty()
                hashHex("SHA-256", input)
            }
            function("hmacSha256Hex") { args ->
                val data = args.getOrNull(0)?.toString().orEmpty()
                val secret = args.getOrNull(1)?.toString().orEmpty()
                hmacSha256(data, secret, asBase64 = false)
            }
            function("hmacSha256Base64") { args ->
                val data = args.getOrNull(0)?.toString().orEmpty()
                val secret = args.getOrNull(1)?.toString().orEmpty()
                hmacSha256(data, secret, asBase64 = true)
            }
            function("aesCbcDecrypt") { args ->
                val cipherBase64 = args.getOrNull(0)?.toString().orEmpty()
                val keyStr = args.getOrNull(1)?.toString().orEmpty()
                val ivStr = args.getOrNull(2)?.toString().orEmpty()
                aesCbcTransform(cipherBase64, keyStr, ivStr, encrypt = false)
            }
            function("aesCbcEncrypt") { args ->
                val plainText = args.getOrNull(0)?.toString().orEmpty()
                val keyStr = args.getOrNull(1)?.toString().orEmpty()
                val ivStr = args.getOrNull(2)?.toString().orEmpty()
                aesCbcTransform(plainText, keyStr, ivStr, encrypt = true)
            }
        }
    }

    private fun hashHex(algo: String, input: String): String = runCatching {
        MessageDigest.getInstance(algo)
            .digest(input.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }.getOrDefault("")

    private fun hmacSha256(data: String, secret: String, asBase64: Boolean): String = runCatching {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
        val raw = mac.doFinal(data.toByteArray(StandardCharsets.UTF_8))
        if (asBase64) Base64.getEncoder().encodeToString(raw)
        else raw.joinToString("") { "%02x".format(it) }
    }.getOrDefault("")

    private fun aesCbcTransform(input: String, keyStr: String, ivStr: String, encrypt: Boolean): String = runCatching {
        val rawKey = keyStr.toByteArray(StandardCharsets.UTF_8)
        val keyLen = when {
            rawKey.size >= 32 -> 32
            rawKey.size >= 24 -> 24
            else -> 16
        }
        val keyBytes = ByteArray(keyLen)
        rawKey.copyInto(keyBytes, 0, 0, minOf(rawKey.size, keyLen))
        val ivBytes = ByteArray(16)
        val rawIv = ivStr.toByteArray(StandardCharsets.UTF_8)
        if (rawIv.isNotEmpty()) {
            rawIv.copyInto(ivBytes, 0, 0, minOf(rawIv.size, 16))
        }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE,
            SecretKeySpec(keyBytes, "AES"),
            IvParameterSpec(ivBytes)
        )
        if (encrypt) {
            Base64.getEncoder().encodeToString(cipher.doFinal(input.toByteArray(StandardCharsets.UTF_8)))
        } else {
            val normalized = input.trim().replace('-', '+').replace('_', '/')
            val padded = normalized + "=".repeat((4 - normalized.length % 4) % 4)
            String(cipher.doFinal(Base64.getDecoder().decode(padded)), StandardCharsets.UTF_8)
        }
    }.getOrDefault("")

    private fun performHttpRequest(
        reqJson: String,
        activeCalls: ConcurrentHashMap<String, okhttp3.Call>
    ): String {
        val reqObj = JSONObject(reqJson)
        val callId = reqObj.optString("callId", "")
        val url = reqObj.optString("url", "").trim()
        val parsed = url.toHttpUrlOrNull()
            ?: throw SecurityException("Blocked non-HTTP URL in Vega sandbox: $url")
        validateSafeHttpUrl(parsed, allowLoopbackForTests)

        val method = reqObj.optString("method", "GET").trim().uppercase()
        val headersObj = reqObj.optJSONObject("headers")
        val builder = Request.Builder().url(parsed)
        if (headersObj != null) {
            val keys = headersObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = if (headersObj.isNull(k)) "" else headersObj.optString(k, "")
                if (k.isNotBlank()) {
                    builder.header(k, v)
                }
            }
        }
        val bodyStr = if (reqObj.has("data") && !reqObj.isNull("data")) reqObj.optString("data") else null
        val contentType = headersObj?.optString("Content-Type")
            ?.takeIf { it.isNotBlank() }
            ?: headersObj?.optString("content-type")?.takeIf { it.isNotBlank() }
            ?: if (bodyStr != null && (bodyStr.trim().startsWith("{") || bodyStr.trim().startsWith("["))) {
                "application/json; charset=UTF-8"
            } else {
                "application/x-www-form-urlencoded; charset=UTF-8"
            }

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

        val timeoutMs = reqObj.optLong("timeout", 15_000L).coerceIn(1_000L, 30_000L)
        val callClient = if (timeoutMs != 15_000L) {
            guardedHttpClient.newBuilder()
                .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .build()
        } else {
            guardedHttpClient
        }
        val builtRequest = builder.build()
        val call = callClient.newCall(builtRequest)
        if (callId.isNotBlank()) activeCalls[callId] = call
        return try {
            var resp = call.execute()
            // Bounded 1-shot HTTP/1.1 + clean browser header recovery for 403 / 426 / 429 on Castle, MovieBox & Vega hosts
            if (resp.code in setOf(403, 426, 429) && method == "GET") {
                val retryReq = builtRequest.newBuilder()
                    .header("User-Agent", NxshaNetworkConfig.DEFAULT_USER_AGENT)
                    .header("Accept", "text/html,application/xhtml+xml,application/json,*/*;q=0.9")
                    .header("Accept-Language", "en-US,en;q=0.9,hi;q=0.8")
                    .removeHeader("Origin")
                    .build()
                val retryResp = runCatching { guardedHttp11Client.newCall(retryReq).execute() }.getOrNull()
                if (retryResp != null && retryResp.isSuccessful) {
                    runCatching { resp.close() }
                    resp = retryResp
                } else {
                    runCatching { retryResp?.close() }
                }
            }
            resp.use { finalResp ->
                val respBody = readBoundedResponseText(finalResp.body, maxResponseBytes)
                val respHeaders = JSONObject()
                finalResp.headers.names().forEach { name ->
                    respHeaders.put(name.lowercase(), finalResp.headers[name].orEmpty())
                }
                JSONObject()
                    .put("status", finalResp.code)
                    .put("statusText", finalResp.message)
                    .put("ok", finalResp.isSuccessful)
                    .put("url", finalResp.request.url.toString())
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
              globalScope.providerGlobal = globalScope;
              globalScope.self = globalScope;
              globalScope.window = globalScope;
              globalScope.atob = (s) => __lumtvBridge.base64Decode(String(s ?? ""));
              globalScope.btoa = (s) => __lumtvBridge.base64Encode(String(s ?? ""));
              globalScope.console = {
                log: () => {},
                warn: () => {},
                error: () => {},
                info: () => {},
                debug: () => {}
              };

              if (typeof globalScope.setTimeout !== "function") {
                globalScope.setTimeout = (fn, _ms, ...args) => {
                  if (typeof fn === "function") {
                    Promise.resolve().then(() => { try { fn(...args); } catch (_) {} });
                  }
                  return 1;
                };
                globalScope.clearTimeout = () => {};
                globalScope.setInterval = () => 1;
                globalScope.clearInterval = () => {};
              }

              class LumTextEncoder {
                encode(str) {
                  const s = unescape(encodeURIComponent(String(str ?? "")));
                  const arr = new Uint8Array(s.length);
                  for (let i = 0; i < s.length; i++) arr[i] = s.charCodeAt(i);
                  return arr;
                }
              }
              class LumTextDecoder {
                decode(input) {
                  if (!input) return "";
                  const bytes = input instanceof Uint8Array
                    ? input
                    : (input instanceof ArrayBuffer ? new Uint8Array(input) : new Uint8Array(input.buffer || input));
                  let raw = "";
                  for (let i = 0; i < bytes.length; i++) raw += String.fromCharCode(bytes[i]);
                  try { return decodeURIComponent(escape(raw)); } catch (_) { return raw; }
                }
              }
              globalScope.TextEncoder = LumTextEncoder;
              globalScope.TextDecoder = LumTextDecoder;

              globalScope.crypto = {
                getRandomValues(arr) {
                  if (arr && typeof arr.length === "number") {
                    for (let i = 0; i < arr.length; i++) arr[i] = Math.floor(Math.random() * 256);
                  }
                  return arr;
                }
              };

              class LumBuffer extends Uint8Array {
                static from(input, encoding) {
                  const enc = String(encoding || "utf8").toLowerCase();
                  if (typeof input === "string") {
                    if (enc === "base64" || enc === "base64url") {
                      const decoded = __lumtvBridge.base64Decode(input);
                      return new LumBuffer(new LumTextEncoder().encode(decoded));
                    }
                    if (enc === "hex") {
                      const clean = input.replace(/[^0-9a-fA-F]/g, "");
                      const out = new LumBuffer(Math.floor(clean.length / 2));
                      for (let i = 0; i < out.length; i++) {
                        out[i] = parseInt(clean.slice(i * 2, i * 2 + 2), 16) & 0xff;
                      }
                      return out;
                    }
                    return new LumBuffer(new LumTextEncoder().encode(input));
                  }
                  if (input instanceof ArrayBuffer) return new LumBuffer(new Uint8Array(input));
                  if (ArrayBuffer.isView(input)) return new LumBuffer(new Uint8Array(input.buffer, input.byteOffset, input.byteLength));
                  if (Array.isArray(input)) return new LumBuffer(input);
                  return new LumBuffer(0);
                }
                static alloc(size, fill) {
                  const buf = new LumBuffer(Number(size) || 0);
                  if (fill !== undefined) buf.fill(typeof fill === "number" ? fill : 0);
                  return buf;
                }
                static isBuffer(obj) {
                  return obj instanceof LumBuffer || obj instanceof Uint8Array;
                }
                static concat(list) {
                  const arrs = (list || []).map((x) => x instanceof Uint8Array ? x : LumBuffer.from(x));
                  const total = arrs.reduce((sum, a) => sum + a.length, 0);
                  const out = new LumBuffer(total);
                  let offset = 0;
                  for (const a of arrs) { out.set(a, offset); offset += a.length; }
                  return out;
                }
                toString(encoding) {
                  const enc = String(encoding || "utf8").toLowerCase();
                  if (enc === "hex") {
                    let s = "";
                    for (let i = 0; i < this.length; i++) s += this[i].toString(16).padStart(2, "0");
                    return s;
                  }
                  const text = new LumTextDecoder().decode(this);
                  if (enc === "base64" || enc === "base64url") {
                    const b64 = __lumtvBridge.base64Encode(text);
                    return enc === "base64url" ? b64.replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "") : b64;
                  }
                  return text;
                }
              }
              globalScope.Buffer = LumBuffer;

              class LumHeaders {
                constructor(init) {
                  this._map = {};
                  if (init instanceof LumHeaders) {
                    Object.assign(this._map, init._map);
                  } else if (init && typeof init === "object") {
                    for (const [k, v] of Object.entries(init)) {
                      if (v !== undefined && v !== null) this._map[String(k).toLowerCase()] = String(v);
                    }
                  }
                }
                get(name) { return this._map[String(name || "").toLowerCase()] ?? null; }
                set(name, val) { this._map[String(name || "").toLowerCase()] = String(val ?? ""); }
                append(name, val) {
                  const k = String(name || "").toLowerCase();
                  this._map[k] = this._map[k] ? (this._map[k] + ", " + String(val ?? "")) : String(val ?? "");
                }
                has(name) { return Object.prototype.hasOwnProperty.call(this._map, String(name || "").toLowerCase()); }
                delete(name) { delete this._map[String(name || "").toLowerCase()]; }
                entries() { return Object.entries(this._map)[Symbol.iterator](); }
                forEach(cb) { Object.entries(this._map).forEach(([k, v]) => cb(v, k, this)); }
                [Symbol.iterator]() { return Object.entries(this._map)[Symbol.iterator](); }
              }
              globalScope.Headers = LumHeaders;

              class LumFormData {
                constructor() { this._entries = []; this._isFormEncoded = true; }
                append(k, v) { this._entries.push([String(k), String(v ?? "")]); }
                set(k, v) {
                  this._entries = this._entries.filter(([key]) => key !== String(k));
                  this._entries.push([String(k), String(v ?? "")]);
                }
                get(k) { const f = this._entries.find(([key]) => key === String(k)); return f ? f[1] : null; }
                entries() { return this._entries[Symbol.iterator](); }
                toString() {
                  return this._entries.map(([k, v]) => encodeURIComponent(k) + "=" + encodeURIComponent(v)).join("&");
                }
              }
              globalScope.FormData = LumFormData;

              const cryptoJsShim = {
                enc: {
                  Utf8: {
                    parse: (s) => ({ _raw: String(s ?? ""), toString: () => String(s ?? "") }),
                    stringify: (w) => (w && w._raw !== undefined ? String(w._raw) : String(w ?? ""))
                  },
                  Base64: {
                    parse: (s) => ({ _raw: __lumtvBridge.base64Decode(String(s ?? "")), toString: () => String(s ?? "") }),
                    stringify: (w) => __lumtvBridge.base64Encode(w && w._raw !== undefined ? String(w._raw) : String(w ?? ""))
                  },
                  Hex: {
                    parse: (s) => ({ _raw: String(s ?? ""), toString: () => String(s ?? "") }),
                    stringify: (w) => (w && w._raw !== undefined ? String(w._raw) : String(w ?? ""))
                  }
                },
                mode: { CBC: "CBC", ECB: "ECB" },
                pad: { Pkcs7: "Pkcs7", ZeroPadding: "ZeroPadding" },
                MD5: (val) => ({ toString: () => __lumtvBridge.md5Hex(String(val && val._raw !== undefined ? val._raw : val ?? "")) }),
                SHA256: (val) => ({ toString: () => __lumtvBridge.sha256Hex(String(val && val._raw !== undefined ? val._raw : val ?? "")) }),
                HmacSHA256: (val, key) => {
                  const d = String(val && val._raw !== undefined ? val._raw : val ?? "");
                  const k = String(key && key._raw !== undefined ? key._raw : key ?? "");
                  return {
                    toString: (enc) => enc === cryptoJsShim.enc.Base64
                      ? __lumtvBridge.hmacSha256Base64(d, k)
                      : __lumtvBridge.hmacSha256Hex(d, k)
                  };
                },
                AES: {
                  decrypt: (cipher, key, cfg) => {
                    const c = String(cipher && cipher._raw !== undefined ? cipher._raw : cipher ?? "");
                    const k = String(key && key._raw !== undefined ? key._raw : key ?? "");
                    const iv = cfg && cfg.iv ? String(cfg.iv._raw !== undefined ? cfg.iv._raw : cfg.iv) : "";
                    const plain = __lumtvBridge.aesCbcDecrypt(c, k, iv);
                    return { _raw: plain, toString: () => plain };
                  },
                  encrypt: (plain, key, cfg) => {
                    const p = String(plain && plain._raw !== undefined ? plain._raw : plain ?? "");
                    const k = String(key && key._raw !== undefined ? key._raw : key ?? "");
                    const iv = cfg && cfg.iv ? String(cfg.iv._raw !== undefined ? cfg.iv._raw : cfg.iv) : "";
                    const enc = __lumtvBridge.aesCbcEncrypt(p, k, iv);
                    return { _raw: enc, toString: () => enc };
                  }
                }
              };
              globalScope.CryptoJS = cryptoJsShim;

              class LumURLSearchParams {
                constructor(init) {
                  this._entries = [];
                  this._isFormEncoded = true;
                  if (typeof init === "string") {
                    const clean = init.startsWith("?") ? init.slice(1) : init;
                    if (clean) {
                      for (const pair of clean.split("&")) {
                        const eqIdx = pair.indexOf("=");
                        const k = decodeURIComponent((eqIdx >= 0 ? pair.slice(0, eqIdx) : pair).replace(/\+/g, " "));
                        const v = decodeURIComponent((eqIdx >= 0 ? pair.slice(eqIdx + 1) : "").replace(/\+/g, " "));
                        this._entries.push([k, v]);
                      }
                    }
                  } else if (init instanceof LumURLSearchParams) {
                    this._entries = init._entries.map(([k, v]) => [k, v]);
                  } else if (Array.isArray(init)) {
                    for (const pair of init) {
                      if (Array.isArray(pair) && pair.length >= 2) {
                        this._entries.push([String(pair[0]), String(pair[1])]);
                      }
                    }
                  } else if (init && typeof init === "object") {
                    for (const [k, v] of Object.entries(init)) {
                      if (v !== undefined && v !== null) this._entries.push([String(k), String(v)]);
                    }
                  }
                }
                append(k, v) { this._entries.push([String(k), String(v)]); }
                set(k, v) {
                  this._entries = this._entries.filter(([key]) => key !== String(k));
                  this._entries.push([String(k), String(v)]);
                }
                delete(k) {
                  this._entries = this._entries.filter(([key]) => key !== String(k));
                }
                get(k) {
                  const found = this._entries.find(([key]) => key === String(k));
                  return found ? found[1] : null;
                }
                getAll(k) {
                  return this._entries.filter(([key]) => key === String(k)).map(([, v]) => v);
                }
                has(k) { return this._entries.some(([key]) => key === String(k)); }
                forEach(cb) { this._entries.forEach(([k, v]) => cb(v, k, this)); }
                entries() { return this._entries[Symbol.iterator](); }
                keys() { return this._entries.map(([k]) => k)[Symbol.iterator](); }
                values() { return this._entries.map(([, v]) => v)[Symbol.iterator](); }
                [Symbol.iterator]() { return this._entries[Symbol.iterator](); }
                toString() {
                  return this._entries.map(([k, v]) => encodeURIComponent(k) + "=" + encodeURIComponent(v)).join("&");
                }
              }

              class LumURL {
                constructor(input, base) {
                  let raw = String(input ?? "").trim();
                  if (base !== undefined && base !== null && !/^[a-zA-Z][a-zA-Z0-9+.-]*:\/\//.test(raw)) {
                    const b = String(base).trim();
                    const mBase = b.match(/^([a-zA-Z][a-zA-Z0-9+.-]*:\/\/[^/?#]+)/);
                    const originPart = mBase ? mBase[1] : b.replace(/\/+$/, "");
                    if (raw.startsWith("//")) {
                      const proto = (b.split("://")[0] || "https") + ":";
                      raw = proto + raw;
                    } else if (raw.startsWith("/")) {
                      raw = originPart + raw;
                    } else if (raw.startsWith("?")) {
                      raw = b.split("?")[0].split("#")[0] + raw;
                    } else if (!raw) {
                      raw = b;
                    } else {
                      const baseNoQuery = b.split("?")[0].split("#")[0];
                      const dir = baseNoQuery.endsWith("/") ? baseNoQuery : baseNoQuery.replace(/\/[^/]*$/, "/");
                      raw = dir + raw;
                    }
                  }
                  const m = raw.match(/^([a-zA-Z][a-zA-Z0-9+.-]*):\/\/([^/?#]*)([^?#]*)(\?[^#]*)?(#.*)?$/);
                  if (!m) throw new Error("Invalid URL: " + raw);
                  this.protocol = m[1].toLowerCase() + ":";
                  let hostPart = m[2] || "";
                  this.username = "";
                  this.password = "";
                  if (hostPart.includes("@")) {
                    const atIdx = hostPart.lastIndexOf("@");
                    const auth = hostPart.slice(0, atIdx);
                    hostPart = hostPart.slice(atIdx + 1);
                    const colonIdx = auth.indexOf(":");
                    this.username = colonIdx >= 0 ? auth.slice(0, colonIdx) : auth;
                    this.password = colonIdx >= 0 ? auth.slice(colonIdx + 1) : "";
                  }
                  this.host = hostPart;
                  this.hostname = this.host.split(":")[0] || "";
                  this.port = this.host.includes(":") ? (this.host.split(":")[1] || "") : "";
                  this.origin = this.protocol + "//" + this.host;
                  this.pathname = m[3] || "/";
                  this._initialSearch = m[4] || "";
                  this.hash = m[5] || "";
                  this.searchParams = new LumURLSearchParams(this._initialSearch);
                }
                get search() {
                  const qs = this.searchParams ? this.searchParams.toString() : "";
                  return qs ? ("?" + qs) : "";
                }
                set search(val) {
                  this.searchParams = new LumURLSearchParams(String(val ?? ""));
                }
                get href() {
                  return this.toString();
                }
                set href(val) {
                  const next = new LumURL(val);
                  Object.assign(this, next);
                }
                toString() {
                  const qs = this.searchParams ? this.searchParams.toString() : "";
                  return this.origin + (this.pathname || "/") + (qs ? "?" + qs : "") + (this.hash || "");
                }
              }
              globalScope.URL = LumURL;
              globalScope.URLSearchParams = LumURLSearchParams;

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
                removeEventListener(type, cb) {
                  if (type === "abort") {
                    this.listeners = this.listeners.filter((fn) => fn !== cb);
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
                if (data instanceof Uint8Array || data instanceof ArrayBuffer) {
                  return new LumTextDecoder().decode(data);
                }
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
                if (cfg.baseURL && !/^[a-zA-Z][a-zA-Z0-9+.-]*:\/\//.test(finalUrl)) {
                  finalUrl = String(cfg.baseURL).replace(/\/$/, "") + "/" + finalUrl.replace(/^\//, "");
                }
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
                if (cfg.responseType === "arraybuffer") {
                  dataValue = new LumTextEncoder().encode(String(dataValue ?? "")).buffer;
                } else if (cfg.responseType !== "text" && (ct.includes("application/json") || (dataValue && (dataValue.trim().startsWith("{") || dataValue.trim().startsWith("["))))) {
                  try {
                    dataValue = JSON.parse(dataValue);
                  } catch (_) {}
                }
                if (parsed.status >= 400 && !(cfg.validateStatus && cfg.validateStatus(parsed.status))) {
                  const err = new Error("Request failed with status code " + parsed.status);
                  err.response = { status: parsed.status, statusText: parsed.statusText || "", headers: parsed.headers, data: dataValue, config: cfg };
                  err.config = cfg;
                  throw err;
                }
                return {
                  data: dataValue,
                  status: parsed.status,
                  statusText: parsed.statusText || "",
                  headers: parsed.headers,
                  config: cfg,
                  request: { res: { responseUrl: parsed.url } }
                };
              }

              const axios = (cfg, extra) => axiosRequest(cfg, extra);
              axios.get = (url, cfg) => axiosRequest(Object.assign({}, cfg || {}, { url, method: "GET" }));
              axios.post = (url, data, cfg) => axiosRequest(Object.assign({}, cfg || {}, { url, data, method: "POST" }));
              axios.put = (url, data, cfg) => axiosRequest(Object.assign({}, cfg || {}, { url, data, method: "PUT" }));
              axios.delete = (url, cfg) => axiosRequest(Object.assign({}, cfg || {}, { url, method: "DELETE" }));
              axios.head = (url, cfg) => axiosRequest(Object.assign({}, cfg || {}, { url, method: "HEAD" }));
              axios.request = (cfg) => axiosRequest(cfg);
              axios.interceptors = { request: { use: () => 0 }, response: { use: () => 0 } };
              axios.create = (defaults) => {
                const mergeCfg = (cfg) => {
                  const base = Object.assign({}, defaults || {});
                  const next = Object.assign({}, base, cfg || {});
                  next.headers = Object.assign({}, base.headers || {}, (cfg && cfg.headers) || {});
                  return next;
                };
                const inst = (cfg, extra) => axiosRequest(mergeCfg(typeof cfg === "string" ? Object.assign({ url: cfg }, extra || {}) : (cfg || {})));
                inst.get = (url, cfg) => axiosRequest(mergeCfg(Object.assign({}, cfg || {}, { url, method: "GET" })));
                inst.post = (url, data, cfg) => axiosRequest(mergeCfg(Object.assign({}, cfg || {}, { url, data, method: "POST" })));
                inst.put = (url, data, cfg) => axiosRequest(mergeCfg(Object.assign({}, cfg || {}, { url, data, method: "PUT" })));
                inst.delete = (url, cfg) => axiosRequest(mergeCfg(Object.assign({}, cfg || {}, { url, method: "DELETE" })));
                inst.head = (url, cfg) => axiosRequest(mergeCfg(Object.assign({}, cfg || {}, { url, method: "HEAD" })));
                inst.request = (cfg) => axiosRequest(mergeCfg(cfg || {}));
                inst.interceptors = { request: { use: () => 0 }, response: { use: () => 0 } };
                return inst;
              };

              globalScope.fetch = async function(input, init) {
                const url = typeof input === "string" ? input : (input && input.url ? input.url : String(input));
                const opts = init || {};
                const method = (opts.method || "GET").toUpperCase();
                const headers = Object.assign({}, opts.headers || {});
                const res = await axiosRequest({
                  url,
                  method,
                  headers,
                  data: opts.body,
                  signal: opts.signal,
                  timeout: opts.timeout || 15000,
                  responseType: "text",
                  validateStatus: () => true
                });
                const rawText = typeof res.data === "string" ? res.data : JSON.stringify(res.data ?? "");
                const hdrObj = res.headers || {};
                return {
                  ok: res.status >= 200 && res.status < 300,
                  status: res.status,
                  statusText: res.statusText || "",
                  url: (res.request && res.request.res && res.request.res.responseUrl) || url,
                  headers: {
                    get: (name) => hdrObj[String(name || "").toLowerCase()] ?? null,
                    has: (name) => Object.prototype.hasOwnProperty.call(hdrObj, String(name || "").toLowerCase()),
                    entries: () => Object.entries(hdrObj)[Symbol.iterator](),
                    [Symbol.iterator]: () => Object.entries(hdrObj)[Symbol.iterator]()
                  },
                  text: async () => rawText,
                  json: async () => JSON.parse(rawText),
                  arrayBuffer: async () => new LumTextEncoder().encode(rawText).buffer
                };
              };

              function createCheerioInstance(html) {
                const docId = __lumtvBridge.domLoad(String(html || ""));
                function wrap(ids) {
                  const list = Array.isArray(ids) ? ids : [];
                  const wrapper = {
                    length: list.length,
                    _ids: list,
                    [Symbol.iterator]() {
                      const items = list.map((id) => wrap([id]));
                      return items[Symbol.iterator]();
                    },
                    find(sel) {
                      const next = JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify(list), String(sel || ""), "find"));
                      return wrap(next);
                    },
                    children(sel) {
                      const next = JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify(list), String(sel || "*"), "children"));
                      return wrap(next);
                    },
                    contents() {
                      const next = JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify(list), "", "contents"));
                      return wrap(next);
                    },
                    parent(sel) {
                      const next = JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify(list), String(sel || ""), "parent"));
                      return wrap(next);
                    },
                    parents(sel) {
                      const next = JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify(list), String(sel || ""), "parents"));
                      return wrap(next);
                    },
                    next(sel) {
                      const next = JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify(list), String(sel || ""), "next"));
                      return wrap(next);
                    },
                    nextAll(sel) {
                      const next = JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify(list), String(sel || ""), "nextAll"));
                      return wrap(next);
                    },
                    nextUntil(sel) {
                      const next = JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify(list), String(sel || ""), "nextUntil"));
                      return wrap(next);
                    },
                    prev(sel) {
                      const next = JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify(list), String(sel || ""), "prev"));
                      return wrap(next);
                    },
                    prevAll(sel) {
                      const next = JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify(list), String(sel || ""), "prevAll"));
                      return wrap(next);
                    },
                    prevUntil(sel) {
                      const next = JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify(list), String(sel || ""), "prevUntil"));
                      return wrap(next);
                    },
                    siblings(sel) {
                      const next = JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify(list), String(sel || ""), "siblings"));
                      return wrap(next);
                    },
                    closest(sel) {
                      const next = JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify(list), String(sel || ""), "closest"));
                      return wrap(next);
                    },
                    is(sel) {
                      if (!list.length) return false;
                      if (typeof sel === "function") {
                        return list.some((id, idx) => Boolean(sel.call(wrap([id]), idx, wrap([id]))));
                      }
                      const matched = JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify(list), String(sel || ""), "filter"));
                      return Array.isArray(matched) && matched.length > 0;
                    },
                    has(sel) {
                      if (!list.length) return wrap([]);
                      const kept = list.filter((id) => {
                        const found = JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify([id]), String(sel || "*"), "find"));
                        return Array.isArray(found) && found.length > 0;
                      });
                      return wrap(kept);
                    },
                    clone() {
                      const cloned = JSON.parse(__lumtvBridge.domClone(docId, JSON.stringify(list)));
                      return wrap(cloned);
                    },
                    remove(sel) {
                      if (sel) {
                        const sub = JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify(list), String(sel), "filter"));
                        __lumtvBridge.domRemove(docId, JSON.stringify(sub));
                      } else {
                        __lumtvBridge.domRemove(docId, JSON.stringify(list));
                      }
                      return wrapper;
                    },
                    replaceWith() {
                      __lumtvBridge.domRemove(docId, JSON.stringify(list));
                      return wrapper;
                    },
                    empty() {
                      const kids = JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify(list), "*", "children"));
                      __lumtvBridge.domRemove(docId, JSON.stringify(kids));
                      return wrapper;
                    },
                    end() {
                      return wrapper;
                    },
                    index() {
                      return 0;
                    },
                    append() { return wrapper; },
                    prepend() { return wrapper; },
                    after() { return wrapper; },
                    before() { return wrapper; },
                    css() { return ""; },
                    slice(start, end) {
                      return wrap(list.slice(start, end));
                    },
                    add(selOrWrapper) {
                      if (!selOrWrapper) return wrapper;
                      const extra = selOrWrapper._ids
                        ? selOrWrapper._ids
                        : JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify([-1]), String(selOrWrapper), "select"));
                      const combined = Array.from(new Set(list.concat(extra)));
                      return wrap(combined);
                    },
                    filter(sel) {
                      if (typeof sel === "function") {
                        const kept = list.filter((id, idx) => sel.call(wrap([id]), idx, wrap([id])));
                        return wrap(kept);
                      }
                      const next = JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify(list), String(sel || ""), "filter"));
                      return wrap(next);
                    },
                    not(sel) {
                      if (typeof sel === "function") {
                        const kept = list.filter((id, idx) => !sel.call(wrap([id]), idx, wrap([id])));
                        return wrap(kept);
                      }
                      const excluded = new Set(JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify(list), String(sel || ""), "filter")));
                      return wrap(list.filter((id) => !excluded.has(id)));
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
                    get(idx) {
                      if (idx === undefined) return list.map((id) => wrap([id]));
                      const i = idx < 0 ? list.length + idx : idx;
                      return i >= 0 && i < list.length ? wrap([list[i]]) : undefined;
                    },
                    attr(name) {
                      if (!name) {
                        const rawAttrs = __lumtvBridge.domAttr(docId, JSON.stringify(list), "__ALL_ATTRS__");
                        try { return JSON.parse(rawAttrs); } catch (_) { return {}; }
                      }
                      const val = __lumtvBridge.domAttr(docId, JSON.stringify(list), String(name || ""));
                      return val === "__LUMTV_NULL__" ? undefined : val;
                    },
                    prop(name) {
                      if (name === "tagName" || name === "nodeName") {
                        const t = __lumtvBridge.domAttr(docId, JSON.stringify(list), "__TAG_NAME__");
                        return t === "__LUMTV_NULL__" ? undefined : t.toUpperCase();
                      }
                      return this.attr(name);
                    },
                    data(name) {
                      if (!name) return undefined;
                      return this.attr("data-" + String(name));
                    },
                    val() {
                      return this.attr("value") ?? this.text();
                    },
                    hasClass(cls) {
                      const c = String(this.attr("class") || "");
                      return c.split(/\s+/).includes(String(cls || ""));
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
                      const mapped = list.map((id, idx) => cb.call(wrap([id]), idx, wrap([id]))).filter((v) => v !== undefined && v !== null);
                      const res = wrap(mapped.filter((x) => typeof x === "number"));
                      res.get = (idx) => (idx === undefined ? mapped : mapped[idx]);
                      res.toArray = () => mapped;
                      res[Symbol.iterator] = () => mapped[Symbol.iterator]();
                      return res;
                    },
                    toArray() {
                      return list.map((id) => wrap([id]));
                    }
                  };
                  function buildRawNode(id) {
                    const txt = __lumtvBridge.domText(docId, JSON.stringify([id]));
                    const tag = __lumtvBridge.domAttr(docId, JSON.stringify([id]), "__TAG_NAME__");
                    const isText = tag === "#text";
                    let attrs = {};
                    if (!isText) {
                      try {
                        attrs = JSON.parse(__lumtvBridge.domAttr(docId, JSON.stringify([id]), "__ALL_ATTRS__"));
                      } catch (_) {}
                    }
                    return {
                      _ids: [id],
                      type: isText ? "text" : "tag",
                      nodeType: isText ? 3 : 1,
                      name: isText ? "" : (tag === "__LUMTV_NULL__" ? "div" : tag),
                      tagName: isText ? "" : (tag === "__LUMTV_NULL__" ? "div" : tag),
                      data: txt,
                      nodeValue: txt,
                      attribs: attrs,
                      children: [{ type: "text", nodeType: 3, data: txt, nodeValue: txt }]
                    };
                  }
                  if (list.length > 0) {
                    let cachedFirst = null;
                    const getFirst = () => {
                      if (!cachedFirst) cachedFirst = buildRawNode(list[0]);
                      return cachedFirst;
                    };
                    Object.defineProperties(wrapper, {
                      type: { get: () => getFirst().type },
                      nodeType: { get: () => getFirst().nodeType },
                      name: { get: () => getFirst().name },
                      tagName: { get: () => getFirst().tagName },
                      data: { get: () => getFirst().data },
                      nodeValue: { get: () => getFirst().nodeValue },
                      attribs: { get: () => getFirst().attribs },
                      children: { get: () => getFirst().children }
                    });
                  }
                  for (let i = 0; i < list.length; i++) {
                    Object.defineProperty(wrapper, i, {
                      enumerable: true,
                      configurable: true,
                      get() {
                        return buildRawNode(list[i]);
                      }
                    });
                  }
                  return wrapper;
                }
                const cheerioQueryFn = function $(selectorOrWrapper, context) {
                  if (!selectorOrWrapper) return wrap([]);
                  if (selectorOrWrapper._ids) {
                    return wrap(selectorOrWrapper._ids);
                  }
                  const scopeIds = context && context._ids ? context._ids : [-1];
                  const selStr = String(selectorOrWrapper || "").trim();
                  if (!selStr) return wrap([]);
                  const next = JSON.parse(__lumtvBridge.domQuery(docId, JSON.stringify(scopeIds), selStr, "select"));
                  return wrap(next);
                };
                cheerioQueryFn.html = (el) => {
                  if (el && el._ids) return wrap(el._ids).html() || "";
                  return wrap([-1]).html() || "";
                };
                cheerioQueryFn.text = (el) => {
                  if (el && el._ids) return wrap(el._ids).text() || "";
                  return wrap([-1]).text() || "";
                };
                return cheerioQueryFn;
              }

              const cheerio = {
                load: (html) => createCheerioInstance(html)
              };

              async function hubcloudExtracter(link, signal) {
                try {
                  const baseMatch = String(link || "").match(/^https?:\/\/[^\/]+/);
                  const baseUrl = baseMatch ? baseMatch[0] : "";
                  const res = await axios.get(link, { headers: commonHeaders, signal });
                  const text = String(res.data || "");
                  let vcloudLink = link;
                  const urlVarMatch = text.match(/var\s+url\s*=\s*['"]([^'"]+)['"]/);
                  if (urlVarMatch && urlVarMatch[1]) {
                    vcloudLink = urlVarMatch[1];
                  } else {
                    const $0 = cheerio.load(text);
                    const dlHref = $0("#download").attr("href") || $0("a[href*='gamerxyt'], a[href*='hubcloud'], a[href*='vcloud']").first().attr("href");
                    if (dlHref) {
                      vcloudLink = dlHref.startsWith("http") ? dlHref : (baseUrl + dlHref);
                    }
                  }
                  if (vcloudLink.includes("/drive/")) {
                    const rMatch = text.match(/window\.location\.replace\(['"]([^'"]+)['"]\)/);
                    if (rMatch && rMatch[1]) {
                      vcloudLink = rMatch[1].startsWith("http") ? rMatch[1] : (baseUrl + rMatch[1]);
                    }
                  }
                  const res2 = (vcloudLink && vcloudLink !== link)
                    ? await axios.get(vcloudLink, { headers: Object.assign({}, commonHeaders, { Referer: link }), signal })
                    : res;
                  const html2 = String(res2.data || "");
                  const $ = cheerio.load(html2);
                  const streamLinks = [];
                  $("a").each((i, el) => {
                    const href = String($(el).attr("href") || "").trim();
                    const label = String($(el).text() || "").trim();
                    if (!href || !href.startsWith("http")) return;
                    if (href.includes("pixeldrain.com/u/") || href.includes("pixeldrain.dev/u/")) {
                      const fileId = href.split("/u/")[1]?.split("?")[0];
                      if (fileId) {
                        streamLinks.push({
                          server: "Pixeldrain",
                          link: "https://pixeldrain.dev/api/file/" + fileId + "?download",
                          type: "mkv"
                        });
                      }
                    } else if (
                      label.includes("FSL") ||
                      label.includes("10Gbps") ||
                      label.includes("Download") ||
                      label.includes("Direct") ||
                      label.includes("Fast") ||
                      label.includes("Instant") ||
                      href.includes(".mkv") ||
                      href.includes(".mp4") ||
                      href.includes(".m3u8") ||
                      href.includes("workers.dev") ||
                      href.includes("r2.dev") ||
                      href.includes("fsl") ||
                      href.includes("hubcdn") ||
                      href.includes("fastdl") ||
                      href.includes("video-downloads") ||
                      href.includes("gpdl")
                    ) {
                      streamLinks.push({
                        server: label || "HubCloud Direct",
                        link: href,
                        type: href.includes(".m3u8") ? "m3u8" : (href.includes(".mp4") ? "mp4" : "mkv"),
                        headers: { Referer: vcloudLink }
                      });
                    }
                  });
                  return streamLinks;
                } catch (err) {
                  return [];
                }
              }

              async function gofileExtracter(id) {
                try {
                  const acc = await axios.post("https://api.gofile.io/accounts", {});
                  const token = acc && acc.data && acc.data.data && acc.data.data.token;
                  if (!token) return { link: "", token: "" };
                  const content = await axios.get("https://api.gofile.io/contents/" + id + "?wt=4fd6sg89d7s6", {
                    headers: Object.assign({}, commonHeaders, { Authorization: "Bearer " + token })
                  });
                  const children = content && content.data && content.data.data && content.data.data.children;
                  if (!children) return { link: "", token };
                  const firstKey = Object.keys(children)[0];
                  const link = firstKey && children[firstKey] ? children[firstKey].link : "";
                  return { link: link || "", token };
                } catch (err) {
                  return { link: "", token: "" };
                }
              }

              async function gdFlixExtracter(link, signal) {
                try {
                  const res = await axios.get(link, { headers: commonHeaders, signal });
                  const $ = cheerio.load(String(res.data || ""));
                  const streams = [];
                  $("a").each((i, el) => {
                    const href = String($(el).attr("href") || "").trim();
                    const text = String($(el).text() || "").trim();
                    if (!href || !href.startsWith("http")) return;
                    if (href.includes("pixeldrain")) {
                      const fileId = href.split("/u/")[1]?.split("?")[0] || href.split("/file/")[1]?.split("?")[0];
                      if (fileId) {
                        streams.push({
                          server: "Pixeldrain",
                          link: "https://pixeldrain.dev/api/file/" + fileId + "?download",
                          type: "mkv"
                        });
                      }
                    } else if (
                      text.includes("Instant") ||
                      text.includes("Fast") ||
                      text.includes("Direct") ||
                      text.includes("Cloud") ||
                      text.includes("Download") ||
                      href.includes(".mp4") ||
                      href.includes(".mkv") ||
                      href.includes(".m3u8") ||
                      href.includes("workers.dev") ||
                      href.includes("r2.dev") ||
                      href.includes("fastdl")
                    ) {
                      streams.push({
                        server: text || "GDFlix",
                        link: href,
                        type: href.includes(".m3u8") ? "m3u8" : (href.includes(".mp4") ? "mp4" : "mkv"),
                        headers: { Referer: link }
                      });
                    }
                  });
                  return streams;
                } catch (err) {
                  return [];
                }
              }

              async function superVideoExtractor(data) {
                try {
                  const raw = String(data || "");
                  const directM3u8 = raw.match(/https?:\/\/[^"'\s]+\.m3u8[^"'\s]*/);
                  if (directM3u8 && directM3u8[0]) return directM3u8[0];
                  const packedMatch = raw.match(/eval\(function\(p,a,c,k,e,[dr]\)\{[\s\S]*?\}\('([\s\S]*?)',\s*(\d+),\s*(\d+),\s*'([\s\S]*?)'\.split\('\|'\)/);
                  if (packedMatch) {
                    let p = packedMatch[1];
                    const a = parseInt(packedMatch[2], 10);
                    let c = parseInt(packedMatch[3], 10);
                    const k = packedMatch[4].split("|");
                    const encodeBase = (num) => (num < a ? "" : encodeBase(Math.floor(num / a))) + ((num % a) > 35 ? String.fromCharCode((num % a) + 29) : (num % a).toString(36));
                    while (c--) {
                      if (k[c]) {
                        p = p.replace(new RegExp("\\b" + encodeBase(c) + "\\b", "g"), k[c]);
                      }
                    }
                    const unpackedM3u8 = p.match(/https?:\/\/[^"'\s]+\.m3u8[^"'\s]*/);
                    if (unpackedM3u8 && unpackedM3u8[0]) return unpackedM3u8[0];
                    const unpackedMp4 = p.match(/https?:\/\/[^"'\s]+\.mp4[^"'\s]*/);
                    if (unpackedMp4 && unpackedMp4[0]) return unpackedMp4[0];
                  }
                  return "";
                } catch (err) {
                  return "";
                }
              }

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
                extractors: {
                  hubcloudExtracter,
                  hubcloudExtractor: hubcloudExtracter,
                  gofileExtracter,
                  gofileExtractor: gofileExtracter,
                  gdFlixExtracter,
                  gdflixExtractor: gdFlixExtracter,
                  superVideoExtractor
                }
              };

              const module = { exports: {} };
              const exports = module.exports;
              const runner = new Function("module", "exports", "require", __LUMTV_PROVIDER_SCRIPT_SOURCE__);
              runner(module, exports, (modName) => {
                if (modName === "axios") return axios;
                if (modName === "cheerio") return cheerio;
                if (modName === "crypto-js" || modName === "crypto") return cryptoJsShim;
                if (modName === "buffer") return { Buffer: LumBuffer };
                if (modName === "url") return { URL: LumURL, URLSearchParams: LumURLSearchParams };
                throw new Error("Unsupported Node module in Vega Android sandbox: " + modName);
              });

              const exported = module.exports || exports;
              const fnName = $quotedFn;
              if (fnName === "__readCatalogExports") {
                return JSON.stringify({
                  catalog: Array.isArray(exported.catalog) ? exported.catalog : [],
                  genres: Array.isArray(exported.genres) ? exported.genres : []
                });
              }
              let fn = exported[fnName];
              if (typeof fn !== "function" && fnName === "getSearchPosts" && typeof exported["getPosts"] === "function") {
                fn = exported["getPosts"];
              }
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
        const val DEFAULT_MAX_RESPONSE_BYTES = 6L * 1024L * 1024L
        const val DEFAULT_EXECUTION_TIMEOUT_MS = 25_000L

        fun defaultVegaOkHttpClient(): OkHttpClient {
            return OkHttpClient.Builder()
                .dns(NxshaNetworkConfig.IPV4_FIRST_DNS)
                .connectionPool(ConnectionPool(12, 5, TimeUnit.MINUTES))
                .cookieJar(InMemoryVegaCookieJar())
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(18, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .retryOnConnectionFailure(true)
                .build()
        }

        internal fun validateSafeHttpUrl(url: HttpUrl, allowLoopbackForTests: Boolean) {
            if (url.scheme != "http" && url.scheme != "https") {
                throw SecurityException("Unsupported scheme '${url.scheme}' in Vega sandbox")
            }
            val host = url.host.trim()
            if (host.isBlank()) {
                throw SecurityException("Missing host in Vega request")
            }
            val resolved = runCatching { InetAddress.getAllByName(host) }.getOrNull().orEmpty()
            if (resolved.isEmpty()) {
                if (!allowLoopbackForTests) {
                    throw SecurityException("Could not resolve host '$host'")
                }
                return
            }
            resolved.forEach { addr ->
                if (isUnsafeAddress(addr, allowLoopbackForTests)) {
                    throw SecurityException(
                        "Blocked SSRF request to restricted address '${addr.hostAddress}' ($host)"
                    )
                }
            }
        }

        internal fun isUnsafeAddress(addr: InetAddress, allowLoopbackForTests: Boolean): Boolean {
            if (addr.isLoopbackAddress) {
                return !allowLoopbackForTests
            }
            if (addr.isAnyLocalAddress || addr.isLinkLocalAddress || addr.isSiteLocalAddress || addr.isMulticastAddress) {
                return true
            }
            val raw = addr.address
            if (addr is Inet4Address && raw.size == 4) {
                val b0 = raw[0].toInt() and 0xFF
                val b1 = raw[1].toInt() and 0xFF
                if (b0 == 0) return true // 0.0.0.0/8
                if (b0 == 100 && (b1 and 0xC0) == 64) return true // 100.64.0.0/10 CGNAT
                if (b0 == 169 && b1 == 254) return true // 169.254.0.0/16 Link-local/cloud metadata
                if (b0 == 127) return !allowLoopbackForTests
                if (b0 == 10) return true
                if (b0 == 172 && b1 in 16..31) return true
                if (b0 == 192 && b1 == 168) return true
            }
            if (addr is Inet6Address && raw.size == 16) {
                val b0 = raw[0].toInt() and 0xFF
                if ((b0 and 0xFE) == 0xFC) return true // fc00::/7 unique local address
            }
            return false
        }

        internal fun readBoundedResponseText(body: ResponseBody?, maxBytes: Long): String {
            if (body == null) return ""
            val contentLength = body.contentLength()
            if (contentLength > maxBytes) {
                throw SecurityException("Vega HTTP response exceeded ${maxBytes / (1024 * 1024)} MB cap")
            }
            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(16_384)
            var total = 0L
            body.byteStream().use { stream ->
                while (true) {
                    val read = stream.read(chunk)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) {
                        throw SecurityException("Vega HTTP response exceeded ${maxBytes / (1024 * 1024)} MB cap")
                    }
                    buffer.write(chunk, 0, read)
                }
            }
            return String(buffer.toByteArray(), StandardCharsets.UTF_8)
        }

        internal fun parseCatalogJson(raw: String): VegaCatalogResponse {
            if (raw.isBlank() || raw == "null") return VegaCatalogResponse()
            val obj = JSONObject(raw)
            fun parseArr(arr: JSONArray?): List<VegaCatalogCategory> = buildList {
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val title = item.optString("title", "").trim()
                        val filter = item.optString("filter", "").trim()
                        if (title.isNotBlank() && filter.isNotBlank()) {
                            add(VegaCatalogCategory(title = title, filter = filter))
                        }
                    }
                }
            }
            return VegaCatalogResponse(
                catalog = parseArr(obj.optJSONArray("catalog")),
                genres = parseArr(obj.optJSONArray("genres"))
            )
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
                                    val isNavLink = link.contains("/category/", ignoreCase = true) ||
                                        link.contains("/tag/", ignoreCase = true) ||
                                        link.contains("/author/", ignoreCase = true)
                                    if (link.isNotBlank() && !isNavLink) {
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
            val trimmed = raw.trim()
            if (trimmed.isBlank() || trimmed == "null") return emptyList()
            val arr = when {
                trimmed.startsWith("[") -> JSONArray(trimmed)
                trimmed.startsWith("{") -> {
                    val rootObj = JSONObject(trimmed)
                    rootObj.optJSONArray("streams")
                        ?: rootObj.optJSONArray("data")
                        ?: JSONArray().put(rootObj)
                }
                else -> return emptyList()
            }
            return buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val link = obj.optString("link", obj.optString("url", "")).trim()
                    if (link.isBlank()) continue
                    val headers = linkedMapOf<String, String>()
                    obj.optJSONObject("headers")?.let { hdr ->
                        val keys = hdr.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val v = hdr.optString(k, "")
                            if (k.isNotBlank()) headers[k] = v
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
                            nonDownloadableServer = obj.optBoolean("nonDownloadableServer", false),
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
                "contents" -> {
                    for (node in scope.childNodes()) {
                        when (node) {
                            is Element -> matched.add(node)
                            is org.jsoup.nodes.TextNode -> {
                                val rawTxt = node.wholeText
                                if (rawTxt.isNotEmpty()) {
                                    val synth = Element("lumtv_text_node").also { it.text(rawTxt) }
                                    matched.add(synth)
                                }
                            }
                        }
                    }
                }
                "parent" -> {
                    val p = scope.parent()
                    if (p != null) {
                        if (cleanSelector.isBlank() || cleanSelector == "*") {
                            matched.add(p)
                        } else {
                            Elements(listOf(p)).select(cleanSelector).let { matched.addAll(it) }
                        }
                    }
                }
                "parents" -> {
                    val ancestors = scope.parents()
                    if (cleanSelector.isBlank() || cleanSelector == "*") {
                        matched.addAll(ancestors)
                    } else {
                        matched.addAll(ancestors.select(cleanSelector))
                    }
                }
                "next" -> {
                    val nextEl = scope.nextElementSibling()
                    if (nextEl != null) {
                        if (cleanSelector == "*" || cleanSelector.isBlank()) {
                            matched.add(nextEl)
                        } else {
                            Elements(listOf(nextEl)).select(cleanSelector).let { matched.addAll(it) }
                        }
                    }
                }
                "nextAll" -> {
                    val after = scope.nextElementSiblings()
                    if (cleanSelector == "*" || cleanSelector.isBlank()) {
                        matched.addAll(after)
                    } else {
                        matched.addAll(after.select(cleanSelector))
                    }
                }
                "nextUntil" -> {
                    var curr = scope.nextElementSibling()
                    while (curr != null) {
                        if (cleanSelector.isNotBlank() && Elements(listOf(curr)).select(cleanSelector).isNotEmpty()) {
                            break
                        }
                        matched.add(curr)
                        curr = curr.nextElementSibling()
                    }
                }
                "prev" -> {
                    val prevEl = scope.previousElementSibling()
                    if (prevEl != null) {
                        if (cleanSelector == "*" || cleanSelector.isBlank()) {
                            matched.add(prevEl)
                        } else {
                            Elements(listOf(prevEl)).select(cleanSelector).let { matched.addAll(it) }
                        }
                    }
                }
                "prevAll" -> {
                    val before = scope.previousElementSiblings()
                    if (cleanSelector == "*" || cleanSelector.isBlank()) {
                        matched.addAll(before)
                    } else {
                        matched.addAll(before.select(cleanSelector))
                    }
                }
                "prevUntil" -> {
                    var curr = scope.previousElementSibling()
                    while (curr != null) {
                        if (cleanSelector.isNotBlank() && Elements(listOf(curr)).select(cleanSelector).isNotEmpty()) {
                            break
                        }
                        matched.add(curr)
                        curr = curr.previousElementSibling()
                    }
                }
                "siblings" -> {
                    val sibs = scope.siblingElements()
                    if (cleanSelector == "*" || cleanSelector.isBlank()) {
                        matched.addAll(sibs)
                    } else {
                        matched.addAll(sibs.select(cleanSelector))
                    }
                }
                "closest" -> {
                    if (cleanSelector.isNotBlank()) {
                        scope.closest(cleanSelector)?.let { matched.add(it) }
                    }
                }
                "filter" -> {
                    if (cleanSelector.isNotBlank()) {
                        runCatching {
                            if (scope.`is`(cleanSelector)) {
                                matched.add(scope)
                            } else {
                                Elements(listOf(scope)).select(cleanSelector).let { matched.addAll(it) }
                            }
                        }
                    }
                }
                else -> {
                    if (cleanSelector.isNotBlank()) {
                        runCatching {
                            val result: Elements = scope.select(cleanSelector)
                            matched.addAll(result)
                        }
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
        if (attrName == "__TAG_NAME__") {
            val tag = first.tagName()
            return if (tag == "lumtv_text_node") "#text" else tag
        }
        if (attrName == "__ALL_ATTRS__") {
            val obj = JSONObject()
            first.attributes().forEach { a -> obj.put(a.key, a.value) }
            return obj.toString()
        }
        if (!first.hasAttr(attrName)) return "__LUMTV_NULL__"
        return first.attr(attrName)
    }

    fun cloneNodes(docId: Int, elemIdsJson: String): String {
        val nodePool = nodesByDoc[docId] ?: return "[]"
        val elements = resolveElements(docId, elemIdsJson)
        val outIds = JSONArray()
        elements.forEach { el ->
            val cloned = el.clone()
            val idx = nodePool.size
            nodePool.add(cloned)
            outIds.put(idx)
        }
        return outIds.toString()
    }

    fun remove(docId: Int, elemIdsJson: String): Boolean {
        val elements = resolveElements(docId, elemIdsJson)
        elements.forEach { el ->
            runCatching {
                if (el.parent() != null) {
                    el.remove()
                } else {
                    el.empty()
                }
            }
        }
        return true
    }

    fun text(docId: Int, elemIdsJson: String): String {
        val elements = resolveElements(docId, elemIdsJson)
        return elements.joinToString("") { el ->
            val normalText = el.text()
            if (normalText.isNotEmpty()) normalText else el.data()
        }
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
        return selector.trim()
            .replace(Regex(":contains\\((['\"])(.*?)\\1\\)")) { m ->
                ":contains(${m.groupValues[2]})"
            }
    }
}
