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

    fun resolveDecision(
        requestedQuality: String = "480p",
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
                val netTarget = when {
                    network.connectionKind == ConnectionKind.CELLULAR_SLOW || network.downstreamKbps < 3_000 -> 480
                    network.connectionKind == ConnectionKind.CELLULAR_FAST || network.isMetered -> 720
                    network.downstreamKbps >= 30_000 && maxCapHeight >= 2160 -> 2160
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
                pool.filter { it <= rawTargetHeight }.maxOrNull()
                    ?: pool.minOrNull()
                    ?: rawTargetHeight
            } else {
                pool.filter { it <= rawTargetHeight }.maxOrNull()
                    ?: pool.minOrNull()
                    ?: rawTargetHeight
            }
        } else {
            rawTargetHeight
        }

        val code = codeFor(chosenHeight)
        val reason = if (isAuto) {
            "Auto selected $code (Near 480p+)"
        } else if (chosenHeight != rawTargetHeight) {
            "Fallback to available $code (Near 480p+)"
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
        height >= 1080 -> "1080p"
        height >= 720 -> "720p"
        height >= 540 -> "540p"
        height >= 480 -> "480p"
        else -> "360p"
    }
}
