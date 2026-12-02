package com.example.data.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

enum class ConnectionKind {
    CELLULAR_SLOW,
    CELLULAR_FAST,
    WIFI_UNMETERED,
    OFFLINE,
    UNKNOWN
}

data class NetworkSnapshot(
    val connectionKind: ConnectionKind = ConnectionKind.WIFI_UNMETERED,
    val isMetered: Boolean = false,
    val downstreamKbps: Int = 20_000
)

data class QualityDecision(
    val effectiveResolutionCode: String,
    val isAutoSelected: Boolean,
    val reason: String
)

/**
 * Inspects real Android [NetworkCapabilities] and user preferences to select the optimal video
 * resolution in agreement with the user's "near 480p or more" preference (`480p` -> `720p` -> `1080p` -> `4K`),
 * avoiding `< 480p` whenever any `480p+` stream is available.
 */
object NetworkQualityAdvisor {

    fun inspectNetwork(context: Context?): NetworkSnapshot {
        val cm = context?.applicationContext?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return NetworkSnapshot()
        val activeNetwork = cm.activeNetwork
            ?: return NetworkSnapshot(ConnectionKind.OFFLINE, isMetered = false, downstreamKbps = 0)
        val caps = cm.getNetworkCapabilities(activeNetwork)
            ?: return NetworkSnapshot(ConnectionKind.UNKNOWN, isMetered = cm.isActiveNetworkMetered, downstreamKbps = 5_000)

        val isWifiOrEthernet = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        val isMetered = cm.isActiveNetworkMetered || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        val downstreamKbps = caps.linkDownstreamBandwidthKbps.takeIf { it > 0 }
            ?: if (isWifiOrEthernet) 25_000 else 6_000

        val kind = when {
            isWifiOrEthernet && !isMetered -> ConnectionKind.WIFI_UNMETERED
            downstreamKbps < 3_000 -> ConnectionKind.CELLULAR_SLOW
            else -> ConnectionKind.CELLULAR_FAST
        }
        return NetworkSnapshot(
            connectionKind = kind,
            isMetered = isMetered,
            downstreamKbps = downstreamKbps
        )
    }

    /**
     * Ranks resolutions in strict primary focus order:
     *   480p -> 540p -> 720p -> 1080p -> 1440p -> 2160p (4K) -> 360p/lower
     */
    fun resolutionLadderRank(codeOrLabel: String?): Int {
        val h = NxshaResolutionPolicy.parseHeight(codeOrLabel) ?: return 50
        return when {
            h in 460..510 -> 0   // 480p primary focus
            h in 511..620 -> 1   // 540p
            h in 621..820 -> 2   // 720p secondary focus
            h in 821..1200 -> 3  // 1080p tertiary focus
            h in 1201..1600 -> 4 // 1440p higher
            h > 1600 -> 5        // 2160p / 4K higher
            h in 320..459 -> 100 // 360p fallback only when no 480p+ exists
            else -> 200
        }
    }

    fun resolveDecision(
        requestedQuality: String = "auto",
        dataSaverEnabled: Boolean = false,
        preferredMaxQuality: String = "1080p",
        network: NetworkSnapshot = NetworkSnapshot(),
        availableResolutions: List<String> = emptyList()
    ): QualityDecision {
        val cleanReq = requestedQuality.trim().lowercase()
        val isAuto = cleanReq.isEmpty() || cleanReq == "auto" || cleanReq.startsWith("auto ")
        val maxCapHeight = heightFor(preferredMaxQuality).coerceAtLeast(480)

        val rawTargetHeight = if (isAuto) {
            if (dataSaverEnabled) {
                480
            } else {
                // Auto ladder starts fast at 480p and smoothly steps up 480p -> 720p -> 1080p -> higher
                val netTarget = when {
                    network.connectionKind == ConnectionKind.CELLULAR_SLOW || network.downstreamKbps < 2_500 -> 480
                    network.connectionKind == ConnectionKind.CELLULAR_FAST || network.isMetered -> 720
                    network.downstreamKbps >= 25_000 && maxCapHeight >= 2160 -> 2160
                    else -> 1080
                }
                minOf(netTarget, maxCapHeight).coerceAtLeast(480)
            }
        } else {
            heightFor(requestedQuality).coerceAtLeast(480)
        }

        val availableHeights = availableResolutions
            .map { heightFor(it) }
            .filter { it > 0 }
            .distinct()
            .sorted()

        val chosenHeight = if (availableHeights.isNotEmpty()) {
            val qualified480Plus = availableHeights.filter { it >= 480 }
            val pool = qualified480Plus.ifEmpty { availableHeights }
            if (isAuto) {
                // Primary focus 480p -> 720p -> 1080p -> higher within capability ceiling
                pool.firstOrNull { it >= 480 && it <= rawTargetHeight }
                    ?: pool.minOrNull()
                    ?: rawTargetHeight
            } else {
                pool.firstOrNull { it == rawTargetHeight }
                    ?: pool.filter { it <= rawTargetHeight }.maxOrNull()
                    ?: pool.minOrNull()
                    ?: rawTargetHeight
            }
        } else {
            rawTargetHeight
        }

        val code = codeFor(chosenHeight)
        val reason = if (isAuto) {
            "Auto (480p → 720p → 1080p+)"
        } else if (chosenHeight != rawTargetHeight) {
            "Switched to available $code"
        } else {
            "Selected $code"
        }

        return QualityDecision(
            effectiveResolutionCode = code,
            isAutoSelected = isAuto,
            reason = reason
        )
    }

    fun pickClosestAvailable(targetHeight: Int, available: List<Int>): Int {
        val effectiveTarget = maxOf(480, targetHeight)
        val distinct = available.filter { it > 0 }.distinct().sorted()
        if (distinct.isEmpty()) return effectiveTarget
        val qualified480Plus = distinct.filter { it >= 480 }
        if (qualified480Plus.isNotEmpty()) {
            val atOrAboveTarget = qualified480Plus.filter { it >= effectiveTarget }
            if (atOrAboveTarget.isNotEmpty()) {
                return atOrAboveTarget.minOrNull() ?: effectiveTarget
            }
            return qualified480Plus.maxOrNull() ?: effectiveTarget
        }
        return distinct.maxOrNull() ?: effectiveTarget
    }

    fun heightFor(code: String): Int = NxshaResolutionPolicy.parseHeight(code) ?: 480

    fun codeFor(height: Int): String = when {
        height >= 2160 -> "2160p"
        height >= 1440 -> "1440p"
        height >= 1080 -> "1080p"
        height >= 720 -> "720p"
        height >= 540 -> "540p"
        height >= 480 -> "480p"
        else -> "360p"
    }
}
