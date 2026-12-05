package com.example.data.playback

import android.net.Uri
import android.util.Log
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.HttpUtil
import okhttp3.ConnectionPool
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import kotlin.math.min

/**
 * Media3 [HttpDataSource] backed by [OkHttpClient] configured with IPv4-first DNS,
 * connection pooling, cross-protocol redirects, full HTTP Range / Referer / Cookie
 * header forwarding, and bounded HTTP 426 (Upgrade Required) / 403 CDN recovery
 * (including HTTP/1.1 protocol negotiation and clean browser header fallback).
 */
@UnstableApi
class ResilientOkHttpDataSource(
    private val client: OkHttpClient,
    private val defaultRequestProperties: HttpDataSource.RequestProperties? = null,
    private val userAgent: String? = null,
    private val http11FallbackClient: OkHttpClient = buildHttp11Client(client)
) : BaseDataSource(/* isNetwork = */ true), HttpDataSource {

    class Factory(
        private val initialHeaders: Map<String, String> = emptyMap(),
        private val customClient: OkHttpClient = sharedMediaClient
    ) : HttpDataSource.Factory {

        private val defaultRequestProperties = HttpDataSource.RequestProperties().apply {
            if (initialHeaders.isNotEmpty()) {
                set(initialHeaders)
            }
        }
        private var userAgent: String? = initialHeaders["User-Agent"]
        private val http11Client: OkHttpClient by lazy {
            if (customClient === sharedMediaClient) sharedHttp11MediaClient
            else buildHttp11Client(customClient)
        }

        override fun createDataSource(): HttpDataSource {
            return ResilientOkHttpDataSource(
                client = customClient,
                defaultRequestProperties = defaultRequestProperties,
                userAgent = userAgent,
                http11FallbackClient = http11Client
            )
        }

        override fun setDefaultRequestProperties(
            defaultRequestProperties: Map<String, String>
        ): HttpDataSource.Factory {
            this.defaultRequestProperties.clearAndSet(defaultRequestProperties)
            defaultRequestProperties["User-Agent"]?.let { userAgent = it }
            return this
        }
    }

    private val requestProperties = HttpDataSource.RequestProperties()
    private var dataSpec: DataSpec? = null
    private var response: Response? = null
    private var responseByteStream: InputStream? = null
    private var opened = false
    private var bytesToRead: Long = 0
    private var bytesRead: Long = 0

    override fun setRequestProperty(name: String, value: String) {
        requestProperties.set(name, value)
    }

    override fun clearRequestProperty(name: String) {
        requestProperties.remove(name)
    }

    override fun clearAllRequestProperties() {
        requestProperties.clear()
    }

    override fun getResponseCode(): Int {
        val resp = response
        return if (resp == null || resp.code <= 0) -1 else resp.code
    }

    override fun getResponseHeaders(): Map<String, List<String>> {
        return response?.headers?.toMultimap() ?: emptyMap()
    }

    override fun getUri(): Uri? {
        return response?.request?.url?.toString()?.toUri() ?: dataSpec?.uri
    }

    @Throws(HttpDataSource.HttpDataSourceException::class)
    override fun open(dataSpec: DataSpec): Long {
        this.dataSpec = dataSpec
        bytesRead = 0
        bytesToRead = 0
        transferInitializing(dataSpec)

        val initialHeaders = collectEffectiveHeaders(dataSpec)
        val initialRequest = makeRequest(dataSpec, initialHeaders)
        var resp = executeCall(client, initialRequest, dataSpec)

        if (!resp.isSuccessful && shouldAttemptHeaderOrProtocolRecovery(resp.code, dataSpec.uri.toString())) {
            val redactedHost = NxshaNetworkConfig.redactUrlForLog(dataSpec.uri.toString())
            val upgradeHeader = resp.header("Upgrade").orEmpty()
            runCatching {
                Log.w(
                    TAG,
                    "CDN returned HTTP ${resp.code} for $redactedHost" +
                        if (upgradeHeader.isNotBlank()) " (Upgrade: $upgradeHeader)" else "" +
                        " — attempting protocol/header recovery"
                )
            }
            val recovered = attemptRecoveryFor426Or403(
                dataSpec = dataSpec,
                initialCode = resp.code,
                initialHeaders = initialHeaders,
                failedResponse = resp
            )
            if (recovered != null) {
                resp = recovered
            }
        }

        response = resp
        val body: ResponseBody = resp.body ?: run {
            closeConnectionQuietly()
            throw HttpDataSource.HttpDataSourceException(
                "Empty HTTP response body",
                dataSpec,
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN
            )
        }
        responseByteStream = body.byteStream()

        val responseCode = resp.code
        if (!resp.isSuccessful) {
            if (responseCode == 416) {
                val documentSize = HttpUtil.getDocumentSize(resp.header("Content-Range"))
                if (dataSpec.position == documentSize) {
                    opened = true
                    transferStarted(dataSpec)
                    return if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else 0L
                }
            }
            val errorBodyBytes = runCatching { responseByteStream?.readBytes() }.getOrElse { ByteArray(0) } ?: ByteArray(0)
            val headersMap = resp.headers.toMultimap()
            closeConnectionQuietly()
            val cause = if (responseCode == 416) {
                androidx.media3.datasource.DataSourceException(
                    PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE
                )
            } else {
                null
            }
            throw HttpDataSource.InvalidResponseCodeException(
                responseCode,
                resp.message,
                cause,
                headersMap,
                dataSpec,
                errorBodyBytes
            )
        }

        val bytesSkipped = if (responseCode == 200 && dataSpec.position != 0L) {
            val bytesToSkip = dataSpec.position
            try {
                skipFully(bytesToSkip, dataSpec)
            } catch (e: HttpDataSource.HttpDataSourceException) {
                closeConnectionQuietly()
                throw e
            }
            bytesToSkip
        } else {
            0L
        }

        val contentLength = body.contentLength()
        bytesToRead = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            dataSpec.length
        } else if (contentLength != -1L) {
            (contentLength - bytesSkipped).coerceAtLeast(0L)
        } else {
            C.LENGTH_UNSET.toLong()
        }

        opened = true
        transferStarted(dataSpec)
        return bytesToRead
    }

    private fun shouldAttemptHeaderOrProtocolRecovery(httpCode: Int, rawUrl: String): Boolean {
        return httpCode == 403 || httpCode == 426 || httpCode == 429
    }

    private fun attemptRecoveryFor426Or403(
        dataSpec: DataSpec,
        initialCode: Int,
        initialHeaders: Map<String, String>,
        failedResponse: Response
    ): Response? {
        val rawUrl = dataSpec.uri.toString()
        val isNxsha = NxshaNetworkConfig.isNxshaHost(rawUrl)
        val profiles = if (isNxsha) {
            NxshaNetworkConfig.fallbackPlaybackHeaderProfiles(initialHeaders)
        } else {
            val enriched = com.example.vega.VegaProviderProfileRegistry.mergeProviderHeaders(
                providerId = "",
                streamUrl = rawUrl,
                existingHeaders = initialHeaders
            )
            buildList {
                if (enriched.isNotEmpty() && enriched != initialHeaders) {
                    add(enriched)
                }
                if (initialHeaders.isNotEmpty()) {
                    val withoutOrigin = initialHeaders.filterKeys { !it.equals("Origin", ignoreCase = true) }
                    if (withoutOrigin.size != initialHeaders.size) {
                        add(withoutOrigin)
                    }
                }
                val withoutOriginAndReferer = initialHeaders.filterKeys {
                    !it.equals("Origin", ignoreCase = true) && !it.equals("Referer", ignoreCase = true)
                }
                if (withoutOriginAndReferer.isNotEmpty()) {
                    add(withoutOriginAndReferer)
                }
                add(
                    mapOf(
                        "User-Agent" to NxshaNetworkConfig.DEFAULT_USER_AGENT,
                        "Accept" to "*/*"
                    )
                )
            }
        }
        val attempts = buildList<Pair<OkHttpClient, Map<String, String>>> {
            if (initialCode == 426 || initialCode == 429 || initialCode == 403) {
                add(http11FallbackClient to (profiles.firstOrNull() ?: initialHeaders))
            }
            profiles.forEach { profile ->
                add(client to profile)
                if (initialCode == 426 || initialCode == 429) {
                    add(http11FallbackClient to profile)
                }
            }
        }.distinctBy { (c, h) -> "${if (c === http11FallbackClient) "h11" else "def"}|$h" }
            .take(MAX_RECOVERY_ATTEMPTS)

        var lastFailed: Response = failedResponse
        val retryAfterSec = failedResponse.header("Retry-After")?.trim()?.toLongOrNull()
        val initialBackoffMs = if (retryAfterSec != null && retryAfterSec > 0L) {
            (retryAfterSec * 1000L).coerceAtMost(1_500L)
        } else {
            350L
        }
        for ((idx, entry) in attempts.withIndex()) {
            val (attemptClient, attemptHeaders) = entry
            if (initialCode == 429) {
                val sleepMs = if (idx == 0) initialBackoffMs else (350L * (idx + 1)).coerceAtMost(1_200L)
                runCatching { Thread.sleep(sleepMs) }
            }
            val req = runCatching { makeRequest(dataSpec, attemptHeaders) }.getOrNull() ?: continue
            val candidate = runCatching { attemptClient.newCall(req).execute() }.getOrNull() ?: continue
            if (candidate.isSuccessful) {
                runCatching { lastFailed.close() }
                return candidate
            } else {
                runCatching { lastFailed.close() }
                lastFailed = candidate
            }
        }
        return lastFailed
    }

    @Throws(HttpDataSource.HttpDataSourceException::class)
    private fun executeCall(
        callClient: OkHttpClient,
        request: Request,
        dataSpec: DataSpec
    ): Response {
        return try {
            callClient.newCall(request).execute()
        } catch (e: IOException) {
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                e,
                dataSpec,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN
            )
        }
    }

    @Throws(HttpDataSource.HttpDataSourceException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        return try {
            readInternal(buffer, offset, length)
        } catch (e: IOException) {
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                e,
                dataSpec ?: DataSpec(Uri.EMPTY),
                HttpDataSource.HttpDataSourceException.TYPE_READ
            )
        }
    }

    @Throws(HttpDataSource.HttpDataSourceException::class)
    override fun close() {
        if (opened) {
            opened = false
            transferEnded()
            closeConnectionQuietly()
        }
    }

    private fun collectEffectiveHeaders(dataSpec: DataSpec): Map<String, String> {
        val merged = linkedMapOf<String, String>()
        defaultRequestProperties?.snapshot?.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) merged[k] = v
        }
        requestProperties.snapshot.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) merged[k] = v
        }
        dataSpec.httpRequestHeaders.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) merged[k] = v
        }
        if (merged.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            merged["User-Agent"] = userAgent ?: EmbedStreamExtractor.DEFAULT_MOBILE_USER_AGENT
        }
        return merged
    }

    private fun makeRequest(dataSpec: DataSpec, effectiveHeaders: Map<String, String>): Request {
        val position = dataSpec.position
        val length = dataSpec.length
        val url = dataSpec.uri.toString().toHttpUrlOrNull()
            ?: throw HttpDataSource.HttpDataSourceException(
                "Malformed URL: ${dataSpec.uri}",
                dataSpec,
                PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN
            )

        val headersBuilder = Headers.Builder()
        effectiveHeaders.forEach { (k, v) ->
            if (k.isNotBlank()) {
                headersBuilder.set(k, v)
            }
        }

        if (headersBuilder["User-Agent"].isNullOrBlank()) {
            headersBuilder.set("User-Agent", userAgent ?: EmbedStreamExtractor.DEFAULT_MOBILE_USER_AGENT)
        }

        val rangeRequest = HttpUtil.buildRangeRequestHeader(position, length)
        if (rangeRequest != null) {
            headersBuilder.set("Range", rangeRequest)
        }
        if (!dataSpec.isFlagSet(DataSpec.FLAG_ALLOW_GZIP)) {
            headersBuilder.set("Accept-Encoding", "identity")
        }

        val requestBuilder = Request.Builder()
            .url(url)
            .headers(headersBuilder.build())

        val method = dataSpec.httpMethodString
        val httpBody = dataSpec.httpBody
        when (method) {
            "GET" -> requestBuilder.get()
            "HEAD" -> requestBuilder.head()
            "POST" -> requestBuilder.post(
                (httpBody ?: ByteArray(0)).toRequestBody("application/octet-stream".toMediaTypeOrNull())
            )
            else -> requestBuilder.method(
                method,
                httpBody?.toRequestBody("application/octet-stream".toMediaTypeOrNull())
            )
        }
        return requestBuilder.build()
    }

    @Throws(HttpDataSource.HttpDataSourceException::class)
    private fun skipFully(bytesToSkipInput: Long, dataSpec: DataSpec) {
        var bytesToSkip = bytesToSkipInput
        if (bytesToSkip == 0L) return
        val skipBuffer = ByteArray(4096)
        try {
            while (bytesToSkip > 0) {
                val readLength = min(bytesToSkip, skipBuffer.size.toLong()).toInt()
                val read = responseByteStream?.read(skipBuffer, 0, readLength) ?: -1
                if (Thread.currentThread().isInterrupted) {
                    throw InterruptedIOException()
                }
                if (read == -1) {
                    throw HttpDataSource.HttpDataSourceException(
                        dataSpec,
                        PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
                        HttpDataSource.HttpDataSourceException.TYPE_OPEN
                    )
                }
                bytesToSkip -= read
                if (opened && responseByteStream != null) {
                    bytesTransferred(read)
                }
            }
        } catch (e: IOException) {
            if (e is HttpDataSource.HttpDataSourceException) {
                throw e
            }
            throw HttpDataSource.HttpDataSourceException(
                dataSpec,
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN
            )
        }
    }

    @Throws(IOException::class)
    private fun readInternal(buffer: ByteArray, offset: Int, readLengthInput: Int): Int {
        var readLength = readLengthInput
        if (bytesToRead != C.LENGTH_UNSET.toLong()) {
            val bytesRemaining = bytesToRead - bytesRead
            if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
            readLength = min(readLength.toLong(), bytesRemaining).toInt()
        }
        val read = responseByteStream?.read(buffer, offset, readLength) ?: -1
        if (read == -1) {
            if (bytesToRead != C.LENGTH_UNSET.toLong() && bytesToRead != bytesRead) {
                throw EOFException()
            }
            return C.RESULT_END_OF_INPUT
        }
        bytesRead += read
        if (opened && responseByteStream != null) {
            bytesTransferred(read)
        }
        return read
    }

    private fun closeConnectionQuietly() {
        runCatching { responseByteStream?.close() }
        runCatching { response?.close() }
        responseByteStream = null
        response = null
    }

    companion object {
        private const val TAG = "ResilientOkHttpDS"
        private const val MAX_RECOVERY_ATTEMPTS = 5

        val sharedMediaClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .dns(NxshaNetworkConfig.IPV4_FIRST_DNS)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .connectionPool(ConnectionPool(16, 3, TimeUnit.MINUTES))
                .followRedirects(true)
                .followSslRedirects(true)
                .retryOnConnectionFailure(true)
                .build()
        }

        val sharedHttp11MediaClient: OkHttpClient by lazy {
            buildHttp11Client(sharedMediaClient)
        }

        internal fun buildHttp11Client(base: OkHttpClient): OkHttpClient {
            return base.newBuilder()
                .protocols(listOf(Protocol.HTTP_1_1))
                .build()
        }
    }
}
