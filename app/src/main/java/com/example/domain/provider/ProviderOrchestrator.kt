package com.example.domain.provider

import com.example.core.AppError
import com.example.core.AppErrorException
import com.example.core.toAppError
import com.example.data.playback.NxshaProvider
import com.example.model.DownloadOption
import com.example.model.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Single-provider orchestrator exclusively backed by Nxsha (`nxsha`).
 * Handles TTL session caching, in-flight request deduplication, live health checks,
 * and Nxsha streaming + download resolution.
 */
class ProviderOrchestrator(
    private val nxshaProvider: StreamProvider,
    private val providerTimeoutMs: Long = DEFAULT_PROVIDER_TIMEOUT_MS
) {

    private val sessionCache = ConcurrentHashMap<String, OrchestratedPlaybackResult>()
    private val inFlightRequests = ConcurrentHashMap<String, CompletableDeferred<Result<OrchestratedPlaybackResult>>>()

    fun isProviderEnabled(providerId: String): Boolean =
        providerId.equals(NxshaProvider.PROVIDER_ID, ignoreCase = true)

    fun getCachedPlayback(
        mediaKey: String,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredAudioLang: String = "hi"
    ): OrchestratedPlaybackResult? {
        val now = System.currentTimeMillis()
        val langSuffix = preferredAudioLang.lowercase(Locale.US)
        val exactKey = buildCacheKey(mediaKey, seasonNumber, episodeNumber, langSuffix)
        sessionCache[exactKey]?.let { entry ->
            if (!entry.isExpired(now)) return entry
            sessionCache.remove(exactKey)
        }
        val prefix = "${mediaKey}_s${seasonNumber}_e${episodeNumber}_"
        return sessionCache.entries.firstOrNull { (k, v) ->
            k.startsWith(prefix) && !v.isExpired(now)
        }?.value
    }

    fun clearSessionCache() {
        sessionCache.clear()
    }

    fun invalidateMediaCache(mediaKey: String? = null, subjectId: String? = null) {
        if (mediaKey.isNullOrBlank()) {
            sessionCache.clear()
        } else {
            val prefix = "${mediaKey}_"
            sessionCache.keys().toList()
                .filter { it.startsWith(prefix) }
                .forEach { sessionCache.remove(it) }
        }
        nxshaProvider.invalidateCache(subjectId)
    }

    suspend fun checkAllProvidersHealth(): Map<String, ProviderHealthCheck> = withContext(Dispatchers.IO) {
        val health = runCatching {
            withTimeout(HEALTH_TIMEOUT_MS) { nxshaProvider.checkHealth() }
        }.getOrElse { err ->
            ProviderHealthCheck(
                providerId = nxshaProvider.providerId,
                displayName = nxshaProvider.displayName,
                status = ProviderHealthStatus.UNAVAILABLE,
                message = err.localizedMessage?.take(90) ?: "Nxsha health check failed"
            )
        }
        linkedMapOf(nxshaProvider.providerId to health)
    }

    suspend fun resolvePlayback(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredAudioLang: String = "hi",
        preferredSubtitleLang: String = "",
        preferredQuality: String = "480p",
        preferredServer: String = "",
        oneServerOnly: Boolean = false,
        disableDownloadButton: Boolean = false,
        disableAppAd: Boolean = true,
        forceRefresh: Boolean = false
    ): Result<OrchestratedPlaybackResult> = withContext(Dispatchers.IO) {
        val cacheKey = buildCacheKey(
            mediaKey = media.mediaKey,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            variant = "${preferredAudioLang.lowercase(Locale.US)}_${preferredSubtitleLang.lowercase(Locale.US)}_${preferredQuality.lowercase(Locale.US)}_${preferredServer.lowercase(Locale.US)}_${oneServerOnly}_${disableDownloadButton}"
        )

        if (forceRefresh) {
            invalidateMediaCache(media.mediaKey, media.nxshaContentId)
        } else {
            val cached = sessionCache[cacheKey]
            if (cached != null && !cached.isExpired()) {
                return@withContext Result.success(cached)
            } else if (cached != null) {
                sessionCache.remove(cacheKey)
            }
        }

        if (!forceRefresh) {
            while (true) {
                val existing = inFlightRequests[cacheKey]
                if (existing != null && existing.isActive) {
                    val joined = runCatching { existing.await() }.getOrNull()
                    if (joined != null) return@withContext joined
                    continue
                }
                val mine = CompletableDeferred<Result<OrchestratedPlaybackResult>>()
                val raced = inFlightRequests.putIfAbsent(cacheKey, mine)
                if (raced != null && raced.isActive) {
                    val joined = runCatching { raced.await() }.getOrNull()
                    if (joined != null) return@withContext joined
                    continue
                }
                if (raced != null) {
                    inFlightRequests.remove(cacheKey, raced)
                    continue
                }
                return@withContext try {
                    val res = executeNxshaResolution(
                        media = media,
                        seasonNumber = seasonNumber,
                        episodeNumber = episodeNumber,
                        preferredAudioLang = preferredAudioLang,
                        preferredSubtitleLang = preferredSubtitleLang,
                        preferredQuality = preferredQuality,
                        preferredServer = preferredServer,
                        oneServerOnly = oneServerOnly,
                        disableDownloadButton = disableDownloadButton,
                        disableAppAd = disableAppAd,
                        cacheKey = cacheKey
                    )
                    mine.complete(res)
                    res
                } catch (ce: CancellationException) {
                    mine.cancel(ce)
                    throw ce
                } catch (t: Throwable) {
                    val fail = Result.failure<OrchestratedPlaybackResult>(t)
                    mine.complete(fail)
                    fail
                } finally {
                    inFlightRequests.remove(cacheKey, mine)
                }
            }
        }

        executeNxshaResolution(
            media = media,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            preferredAudioLang = preferredAudioLang,
            preferredSubtitleLang = preferredSubtitleLang,
            preferredQuality = preferredQuality,
            preferredServer = preferredServer,
            oneServerOnly = oneServerOnly,
            disableDownloadButton = disableDownloadButton,
            disableAppAd = disableAppAd,
            cacheKey = cacheKey
        )
    }

    private suspend fun executeNxshaResolution(
        media: MediaItem,
        seasonNumber: Int,
        episodeNumber: Int,
        preferredAudioLang: String,
        preferredSubtitleLang: String,
        preferredQuality: String,
        preferredServer: String,
        oneServerOnly: Boolean,
        disableDownloadButton: Boolean,
        disableAppAd: Boolean,
        cacheKey: String
    ): Result<OrchestratedPlaybackResult> {
        val raw = queryProviderSafely(
            media = media,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            preferredAudioLang = preferredAudioLang,
            preferredSubtitleLang = preferredSubtitleLang,
            preferredQuality = preferredQuality,
            preferredServer = preferredServer,
            oneServerOnly = oneServerOnly,
            disableDownloadButton = disableDownloadButton,
            disableAppAd = disableAppAd
        )
        val ok = raw.getOrNull()?.takeIf { it.servers.isNotEmpty() || it.downloadOptions.isNotEmpty() }
        if (ok != null) {
            val orchestrated = OrchestratedPlaybackResult(
                activeProviderId = ok.providerId,
                activeProviderName = ok.providerName,
                servers = ok.servers,
                downloadOptions = ok.downloadOptions,
                subtitles = ok.subtitles,
                availableAudioOptions = ok.availableAudioOptions,
                availableQualityOptions = ok.availableQualityOptions,
                directFileSizeBytes = ok.directFileSizeBytes,
                matchedTitle = ok.matchedTitle.ifBlank { media.title },
                didAutoFailover = false,
                providerDiagnostics = mapOf(
                    ok.providerId to "Ready (${ok.servers.size} Nxsha server${if (ok.servers.size == 1) "" else "s"})"
                ),
                resolvedAtMs = System.currentTimeMillis(),
                expiresAtMs = ok.expiresAtMs
            )
            sessionCache[cacheKey] = orchestrated
            return Result.success(orchestrated)
        }
        val err = raw.exceptionOrNull()?.toAppError()
            ?: AppError.Empty("No Nxsha stream found for ${media.title}")
        return Result.failure(AppErrorException(err))
    }

    private suspend fun queryProviderSafely(
        media: MediaItem,
        seasonNumber: Int,
        episodeNumber: Int,
        preferredAudioLang: String,
        preferredSubtitleLang: String,
        preferredQuality: String,
        preferredServer: String,
        oneServerOnly: Boolean,
        disableDownloadButton: Boolean,
        disableAppAd: Boolean
    ): Result<ProviderStreamResult> {
        return try {
            withTimeout(providerTimeoutMs) {
                nxshaProvider.resolveStreams(
                    media = media,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    preferredAudioLang = preferredAudioLang,
                    preferredSubtitleLang = preferredSubtitleLang,
                    preferredQuality = preferredQuality,
                    preferredServer = preferredServer,
                    oneServerOnly = oneServerOnly,
                    disableDownloadButton = disableDownloadButton,
                    disableAppAd = disableAppAd
                )
            }
        } catch (ce: CancellationException) {
            if (ce is kotlinx.coroutines.TimeoutCancellationException) {
                Result.failure(
                    AppErrorException(AppError.Network("Nxsha request timed out", isOffline = false))
                )
            } else {
                throw ce
            }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    suspend fun resolveDownloads(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredAudioLang: String = "hi",
        preferredSubtitleLang: String = "",
        preferredServer: String = ""
    ): Result<List<DownloadOption>> = withContext(Dispatchers.IO) {
        runCatching {
            withTimeout(providerTimeoutMs) {
                nxshaProvider.resolveDownloads(
                    media = media,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    preferredAudioLang = preferredAudioLang,
                    preferredSubtitleLang = preferredSubtitleLang,
                    preferredServer = preferredServer
                )
            }
        }.fold(
            onSuccess = { res ->
                val list = res.getOrNull().orEmpty()
                if (list.isNotEmpty()) Result.success(list)
                else Result.failure(AppErrorException(AppError.Empty("No Nxsha download options available.")))
            },
            onFailure = { err ->
                Result.failure(AppErrorException(err.toAppError()))
            }
        )
    }

    suspend fun refreshFromNxsha(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredAudioLang: String = "hi"
    ): Result<ProviderStreamResult> = withContext(Dispatchers.IO) {
        nxshaProvider.invalidateCache(media.nxshaContentId)
        queryProviderSafely(
            media = media,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            preferredAudioLang = preferredAudioLang,
            preferredSubtitleLang = "",
            preferredQuality = "480p",
            preferredServer = "",
            oneServerOnly = false,
            disableDownloadButton = false,
            disableAppAd = true
        )
    }

    private fun buildCacheKey(
        mediaKey: String,
        seasonNumber: Int,
        episodeNumber: Int,
        variant: String
    ): String = "${mediaKey}_s${seasonNumber}_e${episodeNumber}_$variant"

    companion object {
        private const val DEFAULT_PROVIDER_TIMEOUT_MS = 12_000L
        private const val HEALTH_TIMEOUT_MS = 6_000L

        fun normalizeProviderId(@Suppress("UNUSED_PARAMETER") raw: String?): String =
            NxshaProvider.PROVIDER_ID
    }
}
