package com.example.data.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

enum class ConnectionKind {
    WIFI_UNMETERED,
    CELLULAR_FAST,
    CELLULAR_SLOW,
    OFFLINE,
    UNKNOWN
}

data class NetworkSnapshot(
    val kind: ConnectionKind = ConnectionKind.UNKNOWN,
    val isMetered: Boolean = true,
    val downstreamKbps: Int = 4_000
)

data class ResolvedQualityDecision(
    val effectiveResolutionCode: String,
    val maxBitrateBps: Int,
    val isAutoSelected: Boolean,
    val reason: String
)

/**
 * Inspects real Android [ConnectivityManager] / [NetworkCapabilities] (Wi-Fi vs Cellular,
 * meteredness, and estimated downstream bandwidth) to choose an intelligent, data-efficient
 * streaming resolution whenever quality is set to `Auto` or Data Saver is enabled.
 */
object NetworkQualityAdvisor {

    fun inspectNetwork(context: Context): NetworkSnapshot {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return NetworkSnapshot()
            val network = cm.activeNetwork ?: return NetworkSnapshot(
                kind = ConnectionKind.OFFLINE,
                isMetered = true,
                downstreamKbps = 0
            )
            val caps = cm.getNetworkCapabilities(network) ?: return NetworkSnapshot()
            val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            if (!hasInternet) {
                return NetworkSnapshot(
                    kind = ConnectionKind.OFFLINE,
                    isMetered = true,
                    downstreamKbps = 0
                )
            }
            val isUnmetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            val isCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
            val downKbps = caps.linkDownstreamBandwidthKbps.takeIf { it > 0 } ?: if (isWifi) 15_000 else 4_000

            val kind = when {
                isWifi && isUnmetered -> ConnectionKind.WIFI_UNMETERED
                isCellular && downKbps < 3_000 -> ConnectionKind.CELLULAR_SLOW
                isCellular -> ConnectionKind.CELLULAR_FAST
                isWifi -> ConnectionKind.WIFI_UNMETERED
                else -> ConnectionKind.UNKNOWN
            }
            NetworkSnapshot(
                kind = kind,
                isMetered = !isUnmetered,
                downstreamKbps = downKbps
            )
        }.getOrDefault(NetworkSnapshot())
    }

    /**
     * Pure, deterministic resolution & bitrate planner:
     * - Slow mobile: 480p
     * - Normal mobile: 480p (Data Saver on) or 720p (Data Saver off)
     * - Stable Wi-Fi: 720p (Data Saver on) or 1080p (Data Saver off)
     * - 4K (2160p): only when genuinely available, allowed by [preferredMaxQuality], Data Saver off,
     *   and unmetered high-speed connection (>= 25 Mbps) — or when manually picked by user.
     */
    fun resolveDecision(
        requestedQuality: String?,
        dataSaverEnabled: Boolean,
        preferredMaxQuality: String = "1080p",
        network: NetworkSnapshot = NetworkSnapshot(),
        availableResolutions: List<String> = listOf("480p", "720p", "1080p", "2160p")
    ): ResolvedQualityDecision {
        val cleanReq = requestedQuality?.trim().orEmpty()
        val isAuto = cleanReq.isBlank() || cleanReq.equals("auto", ignoreCase = true)

        val maxAllowedHeight = heightFor(preferredMaxQuality).coerceAtLeast(480)
        val availHeights = availableResolutions.map(::heightFor).filter { it > 0 }.sorted()

        if (!isAuto) {
            val manualHeight = heightFor(cleanReq).coerceAtLeast(360)
            val matchedHeight = pickClosestAvailable(manualHeight, availHeights)
            val code = codeFor(matchedHeight)
            return ResolvedQualityDecision(
                effectiveResolutionCode = code,
                maxBitrateBps = bitrateCapFor(code, dataSaverEnabled),
                isAutoSelected = false,
                reason = if (matchedHeight == manualHeight) "Manual $code" else "Best available ($code)"
            )
        }

        val networkIdealHeight = when (network.kind) {
            ConnectionKind.OFFLINE,
            ConnectionKind.CELLULAR_SLOW -> 480

            ConnectionKind.CELLULAR_FAST -> if (dataSaverEnabled) {
                480
            } else if (network.downstreamKbps >= 7_000) {
                720
            } else {
                480
            }

            ConnectionKind.WIFI_UNMETERED -> when {
                dataSaverEnabled -> 480
                network.downstreamKbps >= 25_000 && maxAllowedHeight >= 2160 -> 2160
                network.downstreamKbps >= 8_000 -> 1080
                else -> 720
            }

            ConnectionKind.UNKNOWN -> if (dataSaverEnabled) 480 else 720
        }

        val cappedHeight = minOf(networkIdealHeight, maxAllowedHeight)
        val finalHeight = pickClosestAvailable(cappedHeight, availHeights)
        val finalCode = codeFor(finalHeight)

        val reason = when {
            network.kind == ConnectionKind.CELLULAR_SLOW -> "Auto · Slow mobile ($finalCode)"
            dataSaverEnabled && network.isMetered -> "Auto · Data Saver ($finalCode)"
            network.kind == ConnectionKind.WIFI_UNMETERED -> "Auto · Wi-Fi ($finalCode)"
            else -> "Auto · Adaptive ($finalCode)"
        }

        return ResolvedQualityDecision(
            effectiveResolutionCode = finalCode,
            maxBitrateBps = bitrateCapFor(finalCode, dataSaverEnabled),
            isAutoSelected = true,
            reason = reason
        )
    }

    fun heightFor(codeOrLabel: String?): Int {
        val clean = codeOrLabel.orEmpty().lowercase()
        return when {
            clean.contains("2160") || clean.contains("4k") || clean.contains("ultra hd") -> 2160
            clean.contains("1080") || clean.contains("full hd") -> 1080
            clean.contains("720") || (clean.contains("hd") && !clean.contains("ultra")) -> 720
            clean.contains("360") -> 360
            else -> 480
        }
    }

    fun codeFor(height: Int): String = when {
        height >= 2000 -> "2160p"
        height >= 1000 -> "1080p"
        height >= 680 -> "720p"
        height <= 380 -> "360p"
        else -> "480p"
    }

    fun bitrateCapFor(resolutionCode: String, dataSaverEnabled: Boolean): Int {
        val base = when (codeFor(heightFor(resolutionCode))) {
            "360p" -> 700_000
            "480p" -> 1_250_000
            "720p" -> 2_800_000
            "1080p" -> 6_500_000
            "2160p" -> 16_000_000
            else -> 1_250_000
        }
        return if (dataSaverEnabled && base > 1_250_000) (base * 80) / 100 else base
    }

    private fun pickClosestAvailable(targetHeight: Int, sortedAvailable: List<Int>): Int {
        if (sortedAvailable.isEmpty()) return targetHeight
        val atOrBelow = sortedAvailable.lastOrNull { it <= targetHeight }
        return atOrBelow ?: sortedAvailable.first()
    }
}
