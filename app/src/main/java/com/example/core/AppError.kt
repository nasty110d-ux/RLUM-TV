package com.example.core

import com.squareup.moshi.JsonDataException
import retrofit2.HttpException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Typed application error hierarchy used across Nxsha, Downloads, and Offline Library.
 * Keeps provider error handling deterministic and maps technical errors to user-friendly copy.
 */
sealed class AppError(val technicalMessage: String) {

    data class Network(
        val reason: String,
        val isOffline: Boolean = false
    ) : AppError(reason)

    data class Http(
        val code: Int,
        val serverMessage: String = ""
    ) : AppError("HTTP $code${if (serverMessage.isNotBlank()) ": $serverMessage" else ""}") {
        val isServerError: Boolean get() = code in 500..599
        val isAuthError: Boolean get() = code == 401 || code == 403
        val isRateLimited: Boolean get() = code == 429
        val isNotFound: Boolean get() = code == 404
    }

    data class Auth(val reason: String) : AppError(reason)

    data class ContentNotFound(val contentId: String) : AppError("Content not found: $contentId")

    data class Empty(val reason: String = "No stream sources returned") : AppError(reason)

    data class NotConfigured(val reason: String) : AppError(reason)

    data class Storage(val reason: String) : AppError(reason)

    data class Unknown(val reason: String) : AppError(reason)

    /**
     * Provider fallback eligibility rule:
     * Automatic failover is permitted ONLY on Network, Http(5xx), or Empty.
     * NEVER auto-fallback on Auth, ContentNotFound, or 4xx client errors.
     */
    val isEligibleForProviderFallback: Boolean
        get() = when (this) {
            is Network -> !isOffline
            is Http -> isServerError
            is Empty -> true
            is NotConfigured -> true
            is Auth, is ContentNotFound, is Storage, is Unknown -> false
        }

    fun toUserMessage(): String = when (this) {
        is Network -> if (isOffline) {
            "You're offline. Check your connection or watch from Offline Library."
        } else {
            "Connection timed out. Please check your network and try again."
        }
        is Http -> when {
            isAuthError -> "Provider authentication failed ($code). Check your worker secret."
            isRateLimited -> "Too many requests right now (429). Please wait a moment and retry."
            isNotFound -> "This title isn't available on the selected provider."
            isServerError -> "Streaming server is temporarily unavailable ($code)."
            else -> "Request failed (HTTP $code). Please retry."
        }
        is Auth -> "Authentication error. Verify your backend credentials."
        is ContentNotFound -> "This title could not be found on the active provider."
        is Empty -> reason.ifBlank { "No playable streams were returned for this title." }
        is NotConfigured -> reason.ifBlank { "Streaming provider is not configured." }
        is Storage -> reason.ifBlank { "Not enough storage space available for this download." }
        is Unknown -> "Something went wrong. Please try again."
    }

    val userMessage: String
        get() = toUserMessage()
}

/**
 * Wrapper exception so repository methods can return standard Kotlin [Result]
 * while preserving the typed [AppError] inside [Result.failure].
 */
class AppErrorException(
    val appError: AppError,
    cause: Throwable? = null
) : Exception(appError.technicalMessage, cause) {
    val error: AppError
        get() = appError
}

fun Throwable.toAppError(isOffline: Boolean = false): AppError = when (this) {
    is AppErrorException -> this.appError
    is HttpException -> {
        val code = this.code()
        val msg = this.message().orEmpty()
        when (code) {
            401, 403 -> AppError.Auth("HTTP $code: $msg")
            404 -> AppError.ContentNotFound(msg.ifBlank { "404" })
            else -> AppError.Http(code = code, serverMessage = msg)
        }
    }
    is UnknownHostException -> AppError.Network(
        reason = message ?: "Unable to resolve host",
        isOffline = isOffline
    )
    is SocketTimeoutException -> AppError.Network(
        reason = message ?: "Connection timed out",
        isOffline = false
    )
    is ConnectException -> AppError.Network(
        reason = message ?: "Unable to connect to server",
        isOffline = isOffline
    )
    is IOException -> AppError.Network(
        reason = message ?: "Network I/O error",
        isOffline = isOffline
    )
    is JsonDataException -> AppError.Empty("Malformed API response: ${message.orEmpty()}")
    else -> AppError.Unknown(message ?: this::class.java.simpleName)
}
