package com.example.data.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.HttpUtil
import com.example.data.contentapi.ContentApiConfig
import okhttp3.CacheControl
import okhttp3.ConnectionPool
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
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
 * Media3 [HttpDataSource] backed by a shared [OkHttpClient] configured with
 * IPv4-first DNS, connection pooling, cross-protocol redirects, and full HTTP
 * Range / Referer / Origin / Cookie header forwarding so CDN MP4/HLS/DASH streams
 * start cleanly without `DefaultHttpDataSource` IPv6 or TLS stalls.
 */
@UnstableApi
class ResilientOkHttpDataSource(
    private val client: OkHttpClient,
    private val defaultRequestProperties: HttpDataSource.RequestProperties? = null,
    private val userAgent: String? = null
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

        override fun createDataSource(): HttpDataSource {
            return ResilientOkHttpDataSource(
                client = customClient,
                defaultRequestProperties = defaultRequestProperties,
                userAgent = userAgent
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
        return response?.request?.url?.toString()?.let { Uri.parse(it) } ?: dataSpec?.uri
    }

    @Throws(HttpDataSource.HttpDataSourceException::class)
    override fun open(dataSpec: DataSpec): Long {
        this.dataSpec = dataSpec
        bytesRead = 0
        bytesToRead = 0
        transferInitializing(dataSpec)

        val request = makeRequest(dataSpec)
        val resp: Response
        val body: ResponseBody
        try {
            resp = client.newCall(request).execute()
            response = resp
            body = resp.body ?: throw HttpDataSource.HttpDataSourceException(
                "Empty HTTP response body",
                dataSpec,
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN
            )
            responseByteStream = body.byteStream()
        } catch (e: HttpDataSource.HttpDataSourceException) {
            throw e
        } catch (e: IOException) {
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                e,
                dataSpec,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN
            )
        }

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

        val contentType = body.contentType()?.toString().orEmpty()
        if (responseCode == 200 && dataSpec.position != 0L) {
            // Server ignored Range header; keep position offset logic handled by bytesToSkip if needed
            val bytesToSkip = dataSpec.position
            try {
                skipFully(bytesToSkip, dataSpec)
            } catch (e: HttpDataSource.HttpDataSourceException) {
                closeConnectionQuietly()
                throw e
            }
        }

        val contentLength = body.contentLength()
        bytesToRead = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            dataSpec.length
        } else if (contentLength != -1L) {
            contentLength
        } else {
            C.LENGTH_UNSET.toLong()
        }

        opened = true
        transferStarted(dataSpec)
        return bytesToRead
    }

    @Throws(HttpDataSource.HttpDataSourceException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        return try {
            readInternal(buffer, offset, length)
        } catch (e: IOException) {
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                e,
                dataSpec!!,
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

    private fun makeRequest(dataSpec: DataSpec): Request {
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
        defaultRequestProperties?.snapshot?.forEach { (k, v) ->
            headersBuilder.set(k, v)
        }
        requestProperties.snapshot.forEach { (k, v) ->
            headersBuilder.set(k, v)
        }
        dataSpec.httpRequestHeaders.forEach { (k, v) ->
            headersBuilder.set(k, v)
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
            .cacheControl(CacheControl.Builder().noStore().build())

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
                bytesTransferred(read)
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
        bytesTransferred(read)
        return read
    }

    private fun closeConnectionQuietly() {
        runCatching { responseByteStream?.close() }
        runCatching { response?.close() }
        responseByteStream = null
        response = null
    }

    companion object {
        val sharedMediaClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .dns(ContentApiConfig.IPV4_FIRST_DNS)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .connectionPool(ConnectionPool(16, 3, TimeUnit.MINUTES))
                .followRedirects(true)
                .followSslRedirects(true)
                .retryOnConnectionFailure(true)
                .build()
        }
    }
}
