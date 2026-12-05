package com.example.vega

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

data class VegaProviderRuntimeStatus(
    val providerId: String,
    val isTemporarilyUnavailable: Boolean = false,
    val httpStatusCode: Int? = null,
    val reason: String = "",
    val unavailableUntilMs: Long = 0L,
    val consecutiveFailures: Int = 0,
    val lastUpdatedMs: Long = System.currentTimeMillis()
) {
    fun isCoolingDown(nowMs: Long = System.currentTimeMillis()): Boolean {
        return isTemporarilyUnavailable && unavailableUntilMs > nowMs
    }

    val remainingCooldownSeconds: Long
        get() = ((unavailableUntilMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
}

data class UnavailableSourceEntry(
    val id: String,
    val providerId: String,
    val providerName: String,
    val reason: String,
    val httpStatusCode: Int? = null,
    val isUserDisabled: Boolean = false,
    val url: String = "",
    val retryAfterSeconds: Long = 0L
)

/**
 * Runtime availability & cooldown tracker for Vega providers and resolved stream/download URLs.
 * Never alters persisted user ON/OFF preferences; only prevents broken/403/429 sources from
 * polluting primary selection lists while keeping them inspectable & retryable on demand.
 */
class VegaProviderHealthTracker {

    private val providerStates = ConcurrentHashMap<String, VegaProviderRuntimeStatus>()
    private val urlFailures = ConcurrentHashMap<String, VegaProviderRuntimeStatus>()

    private val _runtimeHealthFlow =
        MutableStateFlow<Map<String, VegaProviderRuntimeStatus>>(emptyMap())
    val runtimeHealthFlow: StateFlow<Map<String, VegaProviderRuntimeStatus>> =
        _runtimeHealthFlow.asStateFlow()

    fun normalizeProviderKey(providerIdOrManaged: String): String {
        return VegaProviderIds.extractVegaValue(providerIdOrManaged).trim().lowercase(Locale.US)
    }

    fun recordProviderFailure(
        providerId: String,
        httpStatusCode: Int? = null,
        reason: String = "",
        retryAfterSeconds: Long? = null,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val key = normalizeProviderKey(providerId)
        if (key.isBlank()) return
        val prev = providerStates[key]
        val failures = ((prev?.consecutiveFailures ?: 0) + 1).coerceAtMost(8)
        val cooldownMs = computeCooldownMs(httpStatusCode, retryAfterSeconds, failures)
        val cleanReason = formatReason(httpStatusCode, reason, cooldownMs / 1000L)
        val updated = VegaProviderRuntimeStatus(
            providerId = key,
            isTemporarilyUnavailable = true,
            httpStatusCode = httpStatusCode,
            reason = cleanReason,
            unavailableUntilMs = nowMs + cooldownMs,
            consecutiveFailures = failures,
            lastUpdatedMs = nowMs
        )
        providerStates[key] = updated
        emitSnapshot()
    }

    fun recordProviderSuccess(providerId: String, nowMs: Long = System.currentTimeMillis()) {
        val key = normalizeProviderKey(providerId)
        if (key.isBlank()) return
        providerStates[key] = VegaProviderRuntimeStatus(
            providerId = key,
            isTemporarilyUnavailable = false,
            httpStatusCode = 200,
            reason = "",
            unavailableUntilMs = 0L,
            consecutiveFailures = 0,
            lastUpdatedMs = nowMs
        )
        emitSnapshot()
    }

    fun clearProviderCooldown(providerId: String) {
        val key = normalizeProviderKey(providerId)
        if (key.isBlank()) return
        providerStates.remove(key)
        val iterator = urlFailures.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.value.providerId == key) {
                iterator.remove()
            }
        }
        emitSnapshot()
    }

    fun clearAll() {
        providerStates.clear()
        urlFailures.clear()
        emitSnapshot()
    }

    fun recordUrlFailure(
        url: String,
        providerId: String,
        httpStatusCode: Int? = null,
        reason: String = "",
        retryAfterSeconds: Long? = null,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val cleanUrl = url.trim()
        val key = normalizeProviderKey(providerId)
        if (cleanUrl.isNotBlank()) {
            val prev = urlFailures[cleanUrl]
            val failures = ((prev?.consecutiveFailures ?: 0) + 1).coerceAtMost(6)
            val cooldownMs = computeCooldownMs(httpStatusCode, retryAfterSeconds, failures)
            urlFailures[cleanUrl] = VegaProviderRuntimeStatus(
                providerId = key,
                isTemporarilyUnavailable = true,
                httpStatusCode = httpStatusCode,
                reason = formatReason(httpStatusCode, reason, cooldownMs / 1000L),
                unavailableUntilMs = nowMs + cooldownMs,
                consecutiveFailures = failures,
                lastUpdatedMs = nowMs
            )
        }
        // Only escalate HTTP 403/429/5xx/anti-bot/timeout/broken-script to provider-level cooldown
        if (key.isNotBlank() && (httpStatusCode == 403 || httpStatusCode == 429 || (httpStatusCode != null && httpStatusCode >= 500) || reason.contains("HTML", ignoreCase = true))) {
            recordProviderFailure(
                providerId = key,
                httpStatusCode = httpStatusCode,
                reason = reason,
                retryAfterSeconds = retryAfterSeconds,
                nowMs = nowMs
            )
        }
    }

    fun recordUrlSuccess(url: String, providerId: String) {
        val cleanUrl = url.trim()
        if (cleanUrl.isNotBlank()) {
            urlFailures.remove(cleanUrl)
        }
        recordProviderSuccess(providerId)
    }

    fun getProviderStatus(providerId: String, nowMs: Long = System.currentTimeMillis()): VegaProviderRuntimeStatus? {
        val key = normalizeProviderKey(providerId)
        val status = providerStates[key] ?: return null
        if (status.isTemporarilyUnavailable && status.unavailableUntilMs <= nowMs) {
            return status.copy(isTemporarilyUnavailable = false)
        }
        return status
    }

    fun getUrlStatus(url: String, nowMs: Long = System.currentTimeMillis()): VegaProviderRuntimeStatus? {
        val status = urlFailures[url.trim()] ?: return null
        if (status.isTemporarilyUnavailable && status.unavailableUntilMs <= nowMs) {
            urlFailures.remove(url.trim())
            return null
        }
        return status
    }

    fun isProviderUnavailable(providerId: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val status = getProviderStatus(providerId, nowMs) ?: return false
        return status.isCoolingDown(nowMs)
    }

    fun isUrlOrProviderUnavailable(
        url: String,
        providerId: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (url.isNotBlank() && getUrlStatus(url, nowMs)?.isCoolingDown(nowMs) == true) return true
        return isProviderUnavailable(providerId, nowMs)
    }

    private fun emitSnapshot() {
        _runtimeHealthFlow.value = providerStates.toMap()
    }

    companion object {
        val shared = VegaProviderHealthTracker()

        private const val DEFAULT_403_COOLDOWN_MS = 90_000L
        private const val DEFAULT_429_COOLDOWN_MS = 45_000L
        private const val DEFAULT_ERROR_COOLDOWN_MS = 60_000L
        private const val MAX_COOLDOWN_MS = 10L * 60_000L

        fun computeCooldownMs(
            httpStatusCode: Int?,
            retryAfterSeconds: Long?,
            consecutiveFailures: Int
        ): Long {
            val factor = 1L shl (consecutiveFailures - 1).coerceIn(0, 3)
            if (retryAfterSeconds != null && retryAfterSeconds > 0L) {
                return (retryAfterSeconds * 1000L).coerceIn(10_000L, MAX_COOLDOWN_MS)
            }
            val base = when (httpStatusCode) {
                429 -> DEFAULT_429_COOLDOWN_MS
                403, 401 -> DEFAULT_403_COOLDOWN_MS
                else -> DEFAULT_ERROR_COOLDOWN_MS
            }
            return (base * factor).coerceAtMost(MAX_COOLDOWN_MS)
        }

        fun formatReason(httpStatusCode: Int?, rawReason: String, retryAfterSec: Long): String {
            val cleanRaw = rawReason.trim()
            return when (httpStatusCode) {
                403 -> if (cleanRaw.isNotBlank()) cleanRaw else "Source blocked (HTTP 403)"
                429 -> if (retryAfterSec > 0L) "Rate limited (HTTP 429 · Retry in ${retryAfterSec}s)" else "Rate limited (HTTP 429)"
                404, 410 -> "Link expired or missing (HTTP $httpStatusCode)"
                503, 502, 504 -> "Server busy (HTTP $httpStatusCode)"
                else -> cleanRaw.ifBlank { "Source temporarily unavailable" }
            }
        }

        /**
         * Parses HTTP `Retry-After` header (either integer delay-seconds or RFC-1123/850/asctime HTTP-date).
         * Returns seconds until retry, or null if absent/invalid.
         */
        fun parseRetryAfterSeconds(headerValue: String?, nowMs: Long = System.currentTimeMillis()): Long? {
            val raw = headerValue?.trim()?.takeIf { it.isNotBlank() } ?: return null
            raw.toLongOrNull()?.let { sec ->
                return sec.coerceAtLeast(1L)
            }
            val patterns = arrayOf(
                "EEE, dd MMM yyyy HH:mm:ss z",
                "EEE, dd-MMM-yy HH:mm:ss z",
                "EEE MMM d HH:mm:ss yyyy"
            )
            for (pattern in patterns) {
                val parsedDate = runCatching {
                    SimpleDateFormat(pattern, Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("UTC")
                        isLenient = false
                    }.parse(raw)
                }.getOrNull()
                if (parsedDate != null) {
                    val diffSec = (parsedDate.time - nowMs) / 1000L
                    return diffSec.coerceAtLeast(1L)
                }
            }
            return null
        }
    }
}
