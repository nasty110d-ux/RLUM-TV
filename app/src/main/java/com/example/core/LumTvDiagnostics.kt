package com.example.core

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.example.BuildConfig
import com.example.data.playback.NxshaNetworkConfig
import com.example.model.DownloadRecord
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

data class DiagnosticEvent(
    val timestampMs: Long,
    val category: String,
    val message: String
)

data class DiagnosticSnapshot(
    val appVersion: String,
    val androidVersion: String,
    val deviceTier: String,
    val isOnline: Boolean,
    val activeEngine: String,
    val healthyProvidersCount: Int,
    val unavailableProvidersCount: Int,
    val downloadsBytes: Long,
    val cacheBytes: Long,
    val availableStorageBytes: Long,
    val lastPlaybackError: String?,
    val lastDownloadError: String?,
    val recentEvents: List<DiagnosticEvent>
)

/**
 * Lightweight, privacy-safe internal diagnostic collector for LUMTV troubleshooting.
 * Automatically scrubs tokens, cookies, emails, query secrets, and authorization headers
 * before recording or exporting any diagnostic text.
 */
object LumTvDiagnostics {

    private const val MAX_EVENTS = 30
    private val events = CopyOnWriteArrayList<DiagnosticEvent>()

    @Volatile
    var lastPlaybackError: String? = null
        private set

    @Volatile
    var lastDownloadError: String? = null
        private set

    private val emailRegex = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val secretParamRegex = Regex(
        """(?i)(token|auth|key|apikey|api_key|sig|signature|cookie|session|secret|password|bearer|jwt|expires)=[^&\s]+"""
    )
    private val bearerRegex = Regex("""(?i)\bBearer\s+[A-Za-z0-9\-._~+/]+=*""")
    private val urlRegex = Regex("""https?://[^\s"'<>]+""")

    fun sanitize(raw: String?): String {
        val text = raw?.trim().orEmpty()
        if (text.isBlank()) return ""
        val urlsRedacted = urlRegex.replace(text) { match ->
            NxshaNetworkConfig.redactUrlForLog(match.value)
        }
        return urlsRedacted
            .replace(bearerRegex, "Bearer [REDACTED]")
            .replace(secretParamRegex) { m ->
                val key = m.groupValues.getOrNull(1) ?: "param"
                "$key=[REDACTED]"
            }
            .replace(emailRegex, "[REDACTED_EMAIL]")
            .take(280)
    }

    fun recordPlaybackError(rawMessage: String?) {
        val clean = sanitize(rawMessage)
        if (clean.isBlank()) return
        lastPlaybackError = clean
        addEvent("Playback", clean)
    }

    fun recordDownloadError(rawMessage: String?) {
        val clean = sanitize(rawMessage)
        if (clean.isBlank()) return
        lastDownloadError = clean
        addEvent("Download", clean)
    }

    fun recordInfo(category: String, rawMessage: String?) {
        val clean = sanitize(rawMessage)
        if (clean.isBlank()) return
        addEvent(category, clean)
    }

    private fun addEvent(category: String, cleanMessage: String) {
        events.add(
            DiagnosticEvent(
                timestampMs = System.currentTimeMillis(),
                category = category,
                message = cleanMessage
            )
        )
        while (events.size > MAX_EVENTS) {
            runCatching { events.removeAt(0) }
        }
    }

    fun clearHistory() {
        events.clear()
        lastPlaybackError = null
        lastDownloadError = null
    }

    fun computeAppCacheBytes(context: Context): Long {
        return runCatching {
            val cacheDir = context.applicationContext.cacheDir
            if (!cacheDir.exists()) return@runCatching 0L
            cacheDir.walkTopDown()
                .filter { it.isFile && it.name != "lumtv_offline.db" }
                .sumOf { it.length() }
        }.getOrDefault(0L)
    }

    fun buildSnapshot(
        context: Context,
        isOnline: Boolean,
        vegaActive: Boolean,
        healthyProvidersCount: Int,
        unavailableProvidersCount: Int,
        downloadsBytes: Long,
        availableStorageBytes: Long
    ): DiagnosticSnapshot {
        val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val isLowRam = am?.isLowRamDevice == true || (am?.memoryClass ?: 256) <= 128
        val tier = if (isLowRam) "Low-RAM (${am?.memoryClass ?: 128} MB heap)" else "Standard (${am?.memoryClass ?: 256} MB heap)"
        return DiagnosticSnapshot(
            appVersion = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            deviceTier = tier,
            isOnline = isOnline,
            activeEngine = if (vegaActive) "Unified Auto (Vega + Nxsha failover)" else "Nxsha Streaming",
            healthyProvidersCount = healthyProvidersCount,
            unavailableProvidersCount = unavailableProvidersCount,
            downloadsBytes = downloadsBytes,
            cacheBytes = computeAppCacheBytes(context),
            availableStorageBytes = availableStorageBytes,
            lastPlaybackError = lastPlaybackError,
            lastDownloadError = lastDownloadError,
            recentEvents = events.toList().takeLast(12)
        )
    }

    fun formatExportReport(snapshot: DiagnosticSnapshot): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        return buildString {
            appendLine("LUMTV Diagnostics Report (Sanitized)")
            appendLine("Generated: ${fmt.format(Date())}")
            appendLine("App Version: ${snapshot.appVersion}")
            appendLine("Platform: ${snapshot.androidVersion}")
            appendLine("Memory Profile: ${snapshot.deviceTier}")
            appendLine("Network: ${if (snapshot.isOnline) "Online" else "Offline"}")
            appendLine("Streaming Mode: ${snapshot.activeEngine}")
            appendLine("Providers: ${snapshot.healthyProvidersCount} healthy, ${snapshot.unavailableProvidersCount} temporarily unavailable")
            appendLine(
                "Storage: Downloads ${DownloadRecord.formatBytes(snapshot.downloadsBytes)} | " +
                    "Temp Cache ${DownloadRecord.formatBytes(snapshot.cacheBytes)} | " +
                    "Free ${DownloadRecord.formatBytes(snapshot.availableStorageBytes)}"
            )
            appendLine("Last Playback Issue: ${snapshot.lastPlaybackError ?: "None"}")
            appendLine("Last Download Issue: ${snapshot.lastDownloadError ?: "None"}")
            if (snapshot.recentEvents.isNotEmpty()) {
                appendLine()
                appendLine("Recent Events:")
                snapshot.recentEvents.forEach { ev ->
                    appendLine("- [${fmt.format(Date(ev.timestampMs))}] ${ev.category}: ${sanitize(ev.message)}")
                }
            }
        }.trim()
    }
}
