package com.example.data.contentapi

import com.example.data.playback.EmbedStreamExtractor
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.Inet4Address
import java.net.InetAddress

/**
 * Centralized configuration for the Content API (`wefeed-h5api-bff`).
 *
 * Security & Compliance:
 * - Keeps all base URLs, multi-host failover mirrors, IPv4-first DNS, and playback headers in one configuration class.
 * - Never exposes provider brand names in UI strings.
 * - Never logs signed media URLs, cookies, or access tokens.
 * - Media CDN URLs receive [MEDIA_REFERER] exclusively when sent by the Content API provider;
 *   headers are never leaked to other upstream groups.
 */
object ContentApiConfig {
    const val PRIMARY_BASE_URL = "https://h5-api.aoneroom.com/wefeed-h5api-bff/"
    const val SECONDARY_BASE_URL = "https://mzfi.me/wefeed-h5api-bff/"
    const val TERTIARY_BASE_URL = "https://fmoviesunblocked.net/wefeed-h5api-bff/"
    const val QUATERNARY_BASE_URL = "https://moviebox.ng/wefeed-h5api-bff/"

    val FALLBACK_BASE_URLS: List<String> = listOf(
        SECONDARY_BASE_URL,
        TERTIARY_BASE_URL,
        QUATERNARY_BASE_URL
    )

    const val MEDIA_REFERER = "https://mzfi.me/"
    const val MEDIA_ORIGIN = "https://mzfi.me"
    const val DEFAULT_CLIENT_INFO = "{\"timezone\":\"Asia/Calcutta\"}"
    const val UPSTREAM_GROUP = "content_api"
    const val PROVIDER_ID = "content_api"
    const val PROVIDER_DISPLAY_NAME = "LUM Stream"

    const val CATALOGUE_CACHE_TTL_MS = 10L * 60L * 1000L // 10 minutes
    const val REC_CACHE_TTL_MS = 10L * 60L * 1000L
    const val DEFAULT_RATE_LIMIT_COOLDOWN_MS = 60_000L

    /**
     * Prioritizes IPv4 (`A`) records ahead of IPv6 (`AAAA`) records so dual-stack hosts
     * (`*.aoneroom.com`, `*.hakunaymatata.com`, `mzfi.me`) never stall on broken IPv6 routes.
     */
    val IPV4_FIRST_DNS: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addresses: List<InetAddress> = Dns.SYSTEM.lookup(hostname)
            return addresses.sortedBy { addr -> if (addr is Inet4Address) 0 else 1 }
        }
    }

    fun requestHeaders(): Map<String, String> = mapOf(
        "Accept" to "application/json",
        "Referer" to MEDIA_REFERER,
        "Origin" to MEDIA_ORIGIN,
        "x-client-info" to DEFAULT_CLIENT_INFO,
        "User-Agent" to EmbedStreamExtractor.DEFAULT_MOBILE_USER_AGENT
    )

    fun refererForDetailPath(detailPath: String?): String {
        val clean = detailPath?.trim()?.removePrefix("/").orEmpty()
        return if (clean.isNotBlank()) {
            "${MEDIA_ORIGIN}/movies/$clean"
        } else {
            MEDIA_REFERER
        }
    }

    fun playbackHeaders(detailPath: String? = null): Map<String, String> = mapOf(
        "Referer" to refererForDetailPath(detailPath),
        "Origin" to MEDIA_ORIGIN,
        "User-Agent" to EmbedStreamExtractor.DEFAULT_MOBILE_USER_AGENT
    )

    fun isSafeHttpsUrl(rawUrl: String?): Boolean {
        val candidate = rawUrl?.trim().orEmpty()
        if (candidate.isBlank()) return false
        val parsed = candidate.toHttpUrlOrNull() ?: return false
        return parsed.scheme.equals("https", ignoreCase = true) && parsed.host.isNotBlank()
    }

    fun isContentApiHost(rawUrl: String?): Boolean {
        val candidate = rawUrl?.trim().orEmpty()
        return candidate.contains("mzfi.me", ignoreCase = true) ||
            candidate.contains("aoneroom", ignoreCase = true) ||
            candidate.contains("hakunaymatata", ignoreCase = true) ||
            candidate.contains("fmoviesunblocked", ignoreCase = true) ||
            candidate.contains("moviebox", ignoreCase = true) ||
            candidate.contains("inmoviebox", ignoreCase = true)
    }

    fun redactUrlForLog(rawUrl: String?): String {
        val parsed = rawUrl?.trim()?.toHttpUrlOrNull() ?: return "<invalid-url>"
        return "${parsed.scheme}://${parsed.host}${parsed.encodedPath}"
    }
}
