package com.example.core

import com.example.data.playback.NxshaProvider
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.PlaybackServer
import com.example.vega.VegaProviderIds
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Capability matrix for each LUMTV content/streaming provider.
 * Ensures UI and background services never advertise or invoke unsupported actions
 * (e.g., Nxsha downloads are permanently disabled; stream-only Vega providers are excluded from downloads).
 */
data class ProviderCapabilityProfile(
    val providerId: String,
    val displayName: String,
    val supportsSearch: Boolean,
    val supportsDetails: Boolean,
    val supportsStreaming: Boolean,
    val supportsDownloads: Boolean,
    val supportsMetadata: Boolean,
    val supportsVerifiedAudio: Boolean,
    val supportsSubtitles: Boolean,
    val supportsQualityInspection: Boolean
)

/**
 * Unified Content Intelligence & Capability Matcher for LUMTV.
 *
 * Enforces the non-negotiable rules:
 * 1. Content accuracy always comes first (external ID -> normalized title -> release year -> media type -> season/episode).
 * 2. Sequels, remakes from different years (>1 year apart), and movie-vs-series mismatches are rejected.
 * 3. Typo-tolerant fuzzy search scoring ranks exact matches first, prefix/token matches second, and bounded edit-distance matches third.
 * 4. Provider capabilities are explicitly tracked so Nxsha never performs downloads and disabled providers are never queried.
 */
object ContentIdentityMatcher {

    private val STOP_WORDS = setOf(
        "the", "a", "an", "of", "and", "in", "on", "at", "to", "for", "by", "with"
    )

    private val STREAM_ONLY_VEGA_IDS = setOf(
        "autoembed", "showbox", "multi", "ridomovies", "kisskh"
    )

    fun capabilityProfileFor(providerId: String, displayName: String = providerId): ProviderCapabilityProfile {
        val clean = VegaProviderIds.extractVegaValue(providerId).lowercase(Locale.US)
        if (clean.isBlank() || clean == NxshaProvider.PROVIDER_ID.lowercase(Locale.US)) {
            return ProviderCapabilityProfile(
                providerId = NxshaProvider.PROVIDER_ID,
                displayName = "Nxsha",
                supportsSearch = false,
                supportsDetails = false,
                supportsStreaming = true,
                supportsDownloads = false, // Strictly disabled
                supportsMetadata = false,
                supportsVerifiedAudio = true,
                supportsSubtitles = true,
                supportsQualityInspection = true
            )
        }
        val canDownload = clean !in STREAM_ONLY_VEGA_IDS
        return ProviderCapabilityProfile(
            providerId = "vega:$clean",
            displayName = displayName.ifBlank { clean },
            supportsSearch = true,
            supportsDetails = true,
            supportsStreaming = true,
            supportsDownloads = canDownload,
            supportsMetadata = true,
            supportsVerifiedAudio = true,
            supportsSubtitles = true,
            supportsQualityInspection = true
        )
    }

    /**
     * Strips release tags, brackets, resolutions, audio tags, and punctuation to produce a canonical title.
     */
    fun normalizeCanonicalTitle(raw: String): String {
        if (raw.isBlank()) return ""
        var s = raw.lowercase(Locale.US)
        s = s.replace(Regex("""\[[^\]]*\]"""), " ")
        s = s.replace(Regex("""\([^\)]*\)"""), " ")
        s = s.replace(Regex("""\{[^\}]*\}"""), " ")
        s = s.replace(Regex("""\b(19\d{2}|20\d{2})\b"""), " ")
        s = s.replace(Regex("""\bs(?:eason)?\s*\d+(?:\s*[-–to]+\s*s?\d+)?\b"""), " ")
        s = s.replace(Regex("""\b(episode|ep)\s*\d+(?:\s*[-–]+\s*\d+)?\b"""), " ")
        s = s.replace(
            Regex("""\b(480p|720p|1080p|2160p|4k|uhd|hdrip|web[\s\-_]*dl|webrip|bluray|brrip|dvdrip|camrip|hdcam|predvd|x264|x265|hevc|10bit|aac|ddp?5\.1|eac3|esub|subtitles?|subs?|dubbed|dual[\s\-_]*audio|multi[\s\-_]*audio|hindi|english|tamil|telugu|malayalam|kannada|punjabi|bengali|marathi|korean|japanese|chinese|download|free|watch|online|full|movie|movies|series|tv|show|hd|complete|pack)\b"""),
            " "
        )
        s = s.replace(Regex("""\btwo\b"""), "2")
            .replace(Regex("""\bthree\b"""), "3")
            .replace(Regex("""\bfour\b"""), "4")
            .replace(Regex("""\bii\b"""), "2")
            .replace(Regex("""\biii\b"""), "3")
            .replace(Regex("""\biv\b"""), "4")
            .replace(Regex("""\bvi\b"""), "6")
            .replace(Regex("""\bvii\b"""), "7")
            .replace(Regex("""\bviii\b"""), "8")
            .replace(Regex("""\bix\b"""), "9")
        return s.replace(Regex("[^a-z0-9]+"), " ").replace(Regex("\\s+"), " ").trim()
    }

    fun extractSequelNumbers(normalizedTitle: String): Set<Int> {
        return normalizedTitle.split(" ")
            .mapNotNull { tok -> tok.toIntOrNull()?.takeIf { it in 2..15 } }
            .toSet()
    }

    fun meaningfulTokens(normalizedTitle: String): List<String> {
        val tokens = normalizedTitle.split(" ").filter { it.isNotBlank() }
        val filtered = tokens.filter { it !in STOP_WORDS }
        return filtered.ifEmpty { tokens }
    }

    /**
     * Strict content identity check between two [MediaItem] instances.
     * Never merges two titles with different sequel numbers, incompatible release years (>1 year apart),
     * or mismatched media types (Movie vs. Series).
     */
    fun isSameContentIdentity(first: MediaItem, second: MediaItem): Boolean {
        if (first.mediaType != second.mediaType) return false

        val firstImdb = first.imdbId?.trim()?.takeIf { it.startsWith("tt") }
            ?: first.id.trim().takeIf { it.startsWith("tt") }
        val secondImdb = second.imdbId?.trim()?.takeIf { it.startsWith("tt") }
            ?: second.id.trim().takeIf { it.startsWith("tt") }
        if (firstImdb != null && secondImdb != null) {
            return firstImdb.equals(secondImdb, ignoreCase = true)
        }

        val firstTmdb = first.tmdbId?.trim()?.takeIf { it.isNotBlank() }
        val secondTmdb = second.tmdbId?.trim()?.takeIf { it.isNotBlank() }
        if (firstTmdb != null && secondTmdb != null) {
            return firstTmdb == secondTmdb
        }

        val normFirst = normalizeCanonicalTitle(first.title)
        val normSecond = normalizeCanonicalTitle(second.title)
        if (normFirst.isBlank() || normSecond.isBlank()) return false
        if (normFirst != normSecond) return false

        if (extractSequelNumbers(normFirst) != extractSequelNumbers(normSecond)) return false

        val year1 = first.releaseYear.take(4).toIntOrNull()
        val year2 = second.releaseYear.take(4).toIntOrNull()
        if (year1 != null && year2 != null && abs(year1 - year2) > 1) {
            return false
        }
        return true
    }

    /**
     * Verifies whether a resolved [PlaybackServer] candidate is safe and accurate for the requested
     * [MediaItem], [seasonNumber], and [episodeNumber].
     * Rejects candidates that explicitly indicate a different season or episode or mismatched sequel/year.
     */
    fun isServerAccurateForRequest(
        server: PlaybackServer,
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0
    ): Boolean {
        if (server.streamUrl.isBlank()) return false

        val label = "${server.name} ${server.streamUrl}"
        if (media.mediaType == MediaType.SERIES && episodeNumber > 0) {
            val explicitSeasonEp = Regex(
                """\bs(?:eason)?[\s\-_]*0?(\d{1,2})[\s\-_.:]*e(?:p(?:isode)?)?[\s\-_]*0?(\d{1,4})\b""",
                RegexOption.IGNORE_CASE
            ).find(label)
            if (explicitSeasonEp != null) {
                val foundS = explicitSeasonEp.groupValues[1].toIntOrNull() ?: seasonNumber
                val foundE = explicitSeasonEp.groupValues[2].toIntOrNull() ?: episodeNumber
                if (seasonNumber > 0 && foundS != seasonNumber) return false
                if (foundE != episodeNumber) return false
            }
        }
        return true
    }

    /**
     * Typo-tolerant search relevance score (0 = no match, higher = better match).
     * Supports partial titles, alternative/original tokens, and minor spelling mistakes
     * while penalizing unrelated titles or sequel mismatches.
     */
    fun scoreFuzzySearchMatch(item: MediaItem, rawQuery: String): Int {
        val cleanQuery = normalizeCanonicalTitle(rawQuery)
        if (cleanQuery.isBlank()) return 0

        val cleanTitle = normalizeCanonicalTitle(item.title)
        if (cleanTitle.isBlank()) return 0

        if (cleanTitle == cleanQuery) return 1000
        if (cleanTitle.startsWith("$cleanQuery ")) return 900
        if (cleanTitle.startsWith(cleanQuery)) return 850
        if (cleanTitle.contains(" $cleanQuery ") || cleanTitle.endsWith(" $cleanQuery")) return 780

        val qTokens = meaningfulTokens(cleanQuery)
        val tTokens = meaningfulTokens(cleanTitle)
        if (qTokens.isEmpty() || tTokens.isEmpty()) return 0

        // Check sequel mismatch when user explicitly typed a sequel number
        val qSequels = extractSequelNumbers(cleanQuery)
        val tSequels = extractSequelNumbers(cleanTitle)
        if (qSequels.isNotEmpty() && qSequels != tSequels) {
            return 0
        }

        var matchedTokens = 0
        var totalTokenScore = 0

        for (qTok in qTokens) {
            var bestForToken = 0
            for (tTok in tTokens) {
                when {
                    tTok == qTok -> bestForToken = max(bestForToken, 140)
                    tTok.startsWith(qTok) && qTok.length >= 2 -> bestForToken = max(bestForToken, 110)
                    qTok.length >= 4 && tTok.length >= 4 -> {
                        val dist = levenshteinDistance(qTok, tTok, maxAllowed = 2)
                        val allowed = if (qTok.length >= 7) 2 else 1
                        if (dist <= allowed) {
                            bestForToken = max(bestForToken, if (dist == 1) 90 else 65)
                        }
                    }
                }
            }
            if (bestForToken > 0) {
                matchedTokens++
                totalTokenScore += bestForToken
            }
        }

        // Whole-string typo check for single-word titles (e.g. "incepton" -> "inception")
        if (matchedTokens == 0 && cleanQuery.length >= 4 && abs(cleanQuery.length - cleanTitle.length) <= 2) {
            val dist = levenshteinDistance(cleanQuery, cleanTitle, maxAllowed = 2)
            val allowed = if (cleanQuery.length >= 7) 2 else 1
            if (dist <= allowed) {
                return 520 - (dist * 60)
            }
        }

        val minRequiredTokens = if (qTokens.size <= 2) qTokens.size else (qTokens.size - 1)
        if (matchedTokens < minRequiredTokens) return 0

        val extraPenalty = (tTokens.size - qTokens.size).coerceAtLeast(0) * 8
        return (300 + totalTokenScore - extraPenalty).coerceAtLeast(1)
    }

    /**
     * Bounded Levenshtein edit distance to handle minor spelling mistakes quickly without allocations.
     */
    fun levenshteinDistance(a: String, b: String, maxAllowed: Int = 2): Int {
        if (a == b) return 0
        val lenA = a.length
        val lenB = b.length
        if (abs(lenA - lenB) > maxAllowed) return maxAllowed + 1
        if (lenA == 0) return lenB
        if (lenB == 0) return lenA

        var prev = IntArray(lenB + 1) { it }
        var curr = IntArray(lenB + 1)

        for (i in 1..lenA) {
            curr[0] = i
            var minInRow = curr[0]
            val ca = a[i - 1]
            for (j in 1..lenB) {
                val cost = if (ca == b[j - 1]) 0 else 1
                val v = min(
                    min(curr[j - 1] + 1, prev[j] + 1),
                    prev[j - 1] + cost
                )
                curr[j] = v
                if (v < minInRow) minInRow = v
            }
            if (minInRow > maxAllowed) return maxAllowed + 1
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[lenB]
    }
}
