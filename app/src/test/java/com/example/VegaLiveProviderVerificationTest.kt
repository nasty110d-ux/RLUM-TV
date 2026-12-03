package com.example

import com.example.vega.InMemoryVegaKvStorage
import com.example.vega.VegaEngineService
import com.example.vega.VegaJsRuntime
import com.example.vega.VegaProviderSwitchState
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/**
 * Separated external-network verification suite against the official
 * `Zenda-Cross/vega-providers` repository (`internetArchive` provider,
 * open/public-domain Archive.org content).
 *
 * Kept strictly separate from deterministic offline unit/Robolectric tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VegaLiveProviderVerificationTest {

    private val rawBaseUrl = "https://raw.githubusercontent.com/Zenda-Cross/vega-providers/main"

    private fun fetchText(client: OkHttpClient, url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "LUMTV-Vega-Verification/1.0")
            .build()
        client.newCall(req).execute().use { resp ->
            check(resp.isSuccessful) { "HTTP ${resp.code} fetching $url" }
            return resp.body?.string().orEmpty()
        }
    }

    @Test
    fun liveVegaManifestProbe_fetchesOfficialRepositoryCatalog() = runTest {
        Assume.assumeFalse(
            "Skipping live external network probe on CI runner",
            System.getenv("CI").equals("true", ignoreCase = true)
        )
        val shortClient = OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
        val service = VegaEngineService(httpClient = shortClient)
        val entries = service.fetchLiveManifest().getOrThrow()
        println(
            "VEGA_LIVE_MANIFEST_OK total=${entries.size} enabled=${entries.count { !it.disabled }} " +
                "disabled=${entries.count { it.disabled }}"
        )
        assertTrue(entries.isNotEmpty())
    }

    @Test
    fun realVegaProvider_internetArchive_loadsSearchesFetchesMetaExtractsAndResolvesPlayableStream() = runTest {
        Assume.assumeFalse(
            "Skipping live external network probe on CI runner",
            System.getenv("CI").equals("true", ignoreCase = true)
        )
        val client = VegaJsRuntime.defaultVegaOkHttpClient().newBuilder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()

        val engine = VegaEngineService(httpClient = client)

        // 1. Load live official manifest.json and locate real `internetArchive` entry
        val manifest = engine.fetchLiveManifest().getOrThrow()
        assertTrue("Manifest should not be empty", manifest.isNotEmpty())
        val archiveEntry = manifest.firstOrNull { it.value == "internetArchive" }
        assertNotNull("Official manifest must contain internetArchive", archiveEntry)
        requireNotNull(archiveEntry)
        assertFalse("internetArchive should be enabled in manifest", archiveEntry.disabled)

        // 2. Download real compiled provider JS modules from Zenda-Cross/vega-providers/dist/internetArchive
        val postsJs = fetchText(client, "$rawBaseUrl/dist/internetArchive/posts.js")
        val metaJs = fetchText(client, "$rawBaseUrl/dist/internetArchive/meta.js")
        val streamJs = fetchText(client, "$rawBaseUrl/dist/internetArchive/stream.js")
        val catalogJs = runCatching { fetchText(client, "$rawBaseUrl/dist/internetArchive/catalog.js") }.getOrDefault("")
        assertTrue("posts.js must be non-empty", postsJs.length > 50)
        assertTrue("meta.js must be non-empty", metaJs.length > 50)
        assertTrue("stream.js must be non-empty", streamJs.length > 50)

        println(
            "VEGA_LIVE_PROVIDER_LOADED id=${archiveEntry.value} name=${archiveEntry.displayName} version=${archiveEntry.version} " +
                "sizes(catalog=${catalogJs.length},posts=${postsJs.length},meta=${metaJs.length},stream=${streamJs.length})"
        )

        val kv = InMemoryVegaKvStorage()
        val runtime = VegaJsRuntime(
            httpClient = client,
            kvStorage = kv,
            baseUrlResolver = { "https://archive.org" }
        )

        // Combine the split CommonJS dist modules cleanly inside one execution bundle
        val combinedBundleJs = buildString {
            appendLine(postsJs)
            appendLine(metaJs)
            appendLine(streamJs)
        }

        // 3. Search real Archive.org catalog via real Vega provider `getSearchPosts`
        val posts = runtime.executeGetSearchPosts(
            providerId = archiveEntry.value,
            scriptSource = combinedBundleJs,
            searchQuery = "Night of the Living Dead",
            page = 1
        ).getOrThrow()
        assertTrue("Real internetArchive search should return results", posts.isNotEmpty())
        val firstPost = posts.first()
        println("VEGA_LIVE_SEARCH_OK count=${posts.size} firstTitle=${firstPost.title} firstLink=${firstPost.link}")

        // 4. Fetch real metadata & link groups via real Vega provider `getMeta`
        val meta = runtime.executeGetMeta(
            providerId = archiveEntry.value,
            scriptSource = combinedBundleJs,
            link = firstPost.link
        ).getOrThrow()
        assertTrue("Metadata title should not be blank", meta.title.isNotBlank())
        assertTrue("Metadata linkList should contain playable links", meta.linkList.isNotEmpty())
        println("VEGA_LIVE_META_OK title=${meta.title} linkGroups=${meta.linkList.size} firstGroup=${meta.linkList.first().title}")

        // 5. Extract & resolve real playable links via VegaEngineService (Streaming ON, Downloading ON)
        val liveService = VegaEngineService(jsRuntime = runtime, httpClient = client)
        val sw = VegaProviderSwitchState(
            providerId = archiveEntry.value,
            streamingEnabled = true,
            downloadingEnabled = true
        )
        val streamBundle = liveService.resolveForStreaming(
            providerEntry = archiveEntry,
            switchState = sw,
            scriptSource = combinedBundleJs,
            meta = meta,
            preferredAudioLang = "hi",
            preferredQuality = "480p"
        ).getOrThrow()

        assertTrue("Real internetArchive should resolve at least one Media3 PlaybackServer", streamBundle.playbackServers.isNotEmpty())
        val resolvedServer = streamBundle.playbackServers.first()
        assertTrue(
            "Resolved URL must be http/https: ${resolvedServer.streamUrl}",
            resolvedServer.streamUrl.startsWith("http://") || resolvedServer.streamUrl.startsWith("https://")
        )

        val dlBundle = liveService.resolveForDownloading(
            providerEntry = archiveEntry,
            switchState = sw,
            scriptSource = combinedBundleJs,
            meta = meta,
            preferredAudioLang = "hi",
            preferredQuality = "480p"
        ).getOrThrow()
        assertTrue("Real internetArchive should resolve at least one DownloadOption", dlBundle.downloadOptions.isNotEmpty())

        // 6. Probe resolved Archive.org stream URL with HTTP Range bytes=0-1023 to confirm live media reachability
        val probeReq = Request.Builder()
            .url(resolvedServer.streamUrl)
            .header("Range", "bytes=0-1023")
            .apply {
                resolvedServer.headers.forEach { (k, v) -> header(k, v) }
            }
            .get()
            .build()
        val (statusCode, contentType, bytesRead) = client.newCall(probeReq).execute().use { resp ->
            val bytes = resp.body?.bytes() ?: ByteArray(0)
            Triple(resp.code, resp.header("Content-Type").orEmpty(), bytes.size)
        }
        println(
            "VEGA_LIVE_STREAM_OK server=${resolvedServer.name} quality=${resolvedServer.resolutionLabel} " +
                "type=${resolvedServer.providerType} http=$statusCode contentType=$contentType probeBytes=$bytesRead url=${resolvedServer.streamUrl}"
        )
        assertTrue("Live Archive.org stream must respond 200 or 206, was $statusCode", statusCode == 200 || statusCode == 206)
        assertTrue("Live Archive.org stream must return media bytes", bytesRead > 0)
    }

    @Test
    fun realVegaProvider_movieBoxWeb_loadsSearchesFetchesMetaAndResolvesStreams() = runTest {
        Assume.assumeFalse(
            "Skipping live external network probe on CI runner",
            System.getenv("CI").equals("true", ignoreCase = true)
        )
        val client = VegaJsRuntime.defaultVegaOkHttpClient().newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .build()

        val engine = VegaEngineService(httpClient = client)
        val manifest = engine.fetchLiveManifest().getOrThrow()
        val mbEntry = manifest.firstOrNull { it.value == "movieBoxWeb" }
        assertNotNull("Manifest must contain movieBoxWeb", mbEntry)
        requireNotNull(mbEntry)

        val postsJs = fetchText(client, "$rawBaseUrl/dist/movieBoxWeb/posts.js")
        val metaJs = fetchText(client, "$rawBaseUrl/dist/movieBoxWeb/meta.js")
        val streamJs = fetchText(client, "$rawBaseUrl/dist/movieBoxWeb/stream.js")
        val episodesJs = runCatching { fetchText(client, "$rawBaseUrl/dist/movieBoxWeb/episodes.js") }.getOrDefault("")
        val catalogJs = runCatching { fetchText(client, "$rawBaseUrl/dist/movieBoxWeb/catalog.js") }.getOrDefault("")

        assertTrue("movieBoxWeb posts.js must be non-empty", postsJs.length > 50)
        assertTrue("movieBoxWeb meta.js must be non-empty", metaJs.length > 50)
        assertTrue("movieBoxWeb stream.js must be non-empty", streamJs.length > 50)

        val kv = InMemoryVegaKvStorage()
        val runtime = VegaJsRuntime(
            httpClient = client,
            kvStorage = kv,
            baseUrlResolver = { "https://officialmoviebox.com" }
        )

        fun wrapMod(code: String): String {
            if (code.isBlank()) return ""
            return """
                ;(function() {
                  const __modExports = {};
                  const __mod = { exports: __modExports };
                  (function(exports, module, require) {
                $code
                  })(__modExports, __mod, require);
                  if (__mod.exports && typeof __mod.exports === "object") {
                    Object.assign(exports, __mod.exports);
                  }
                  Object.assign(exports, __modExports);
                  module.exports = exports;
                })();
            """.trimIndent() + "\n"
        }

        val combined = buildString {
            append(wrapMod(catalogJs))
            append(wrapMod(postsJs))
            append(wrapMod(metaJs))
            append(wrapMod(episodesJs))
            append(wrapMod(streamJs))
        }

        val posts = runtime.executeGetSearchPosts(
            providerId = "movieBoxWeb",
            scriptSource = combined,
            searchQuery = "Stranger Things",
            page = 1
        ).getOrThrow()
        assertTrue("movieBoxWeb search for 'Stranger Things' must return posts", posts.isNotEmpty())
        println("VEGA_MOVIEBOX_WEB_SEARCH_OK count=${posts.size} posts=${posts.take(4).map { it.title }}")

        val pickedPost = com.example.vega.VegaProviderRepository.selectBestMatchingPost(
            posts = posts,
            targetTitle = "Stranger Things",
            releaseYear = "2016",
            preferredAudioLang = "hi"
        ) ?: posts.first()
        println("VEGA_MOVIEBOX_WEB_PICKED_POST title=${pickedPost.title} link=${pickedPost.link}")

        val meta = runtime.executeGetMeta(
            providerId = "movieBoxWeb",
            scriptSource = combined,
            link = pickedPost.link
        ).getOrThrow()
        assertTrue("movieBoxWeb meta title must not be blank", meta.title.isNotBlank())
        assertTrue("movieBoxWeb meta linkList must not be empty", meta.linkList.isNotEmpty())
        println("VEGA_MOVIEBOX_WEB_META_OK title=${meta.title} type=${meta.type} linkGroups=${meta.linkList.map { "${it.title}(direct=${it.directLinks.size},ep=${it.episodesLink.take(60)})" }}")

        val rankedGroups = VegaEngineService.rankReleaseGroups(meta.linkList, "hi")
        val firstGroup = rankedGroups.first().first
        val epLink = if (firstGroup.episodesLink.isNotBlank()) {
            val eps = runtime.executeGetEpisodes(
                providerId = "movieBoxWeb",
                scriptSource = combined,
                url = firstGroup.episodesLink
            ).getOrThrow()
            println("VEGA_MOVIEBOX_WEB_EPISODES_OK count=${eps.size} first3=${eps.take(3).map { it.title }}")
            com.example.vega.VegaProviderRepository.findEpisodeLink(eps, 1, 1) ?: eps.first().link
        } else {
            firstGroup.directLinks.first().link
        }
        println("VEGA_MOVIEBOX_WEB_TARGET_LINK=$epLink")

        val streams = runtime.executeGetStream(
            providerId = "movieBoxWeb",
            scriptSource = combined,
            link = epLink,
            type = "series",
            isDownload = false,
            releaseTitle = firstGroup.title
        ).getOrThrow()
        println("VEGA_MOVIEBOX_WEB_STREAMS_OK count=${streams.size}")
        streams.forEachIndexed { idx, s ->
            println("VEGA_MOVIEBOX_WEB_STREAM[$idx] server=${s.server} quality=${s.quality} type=${s.type} headers=${s.headers} url=${s.link.take(140)}")
        }
        assertTrue("movieBoxWeb getStream must return playable streams", streams.isNotEmpty())

        val firstStream = streams.first()
        val probeReq = Request.Builder()
            .url(firstStream.link)
            .header("Range", "bytes=0-4095")
            .apply {
                firstStream.headers.forEach { (k, v) ->
                    if (k.isNotBlank()) header(k, v)
                }
            }
            .get()
            .build()
        val (statusCode, contentType, bytesRead) = client.newCall(probeReq).execute().use { resp ->
            val bytes = resp.body?.bytes() ?: ByteArray(0)
            Triple(resp.code, resp.header("Content-Type").orEmpty(), bytes.size)
        }
        println("VEGA_MOVIEBOX_WEB_MEDIA_PROBE http=$statusCode contentType=$contentType bytes=$bytesRead")
        assertTrue("movieBoxWeb stream must respond 200 or 206, was $statusCode", statusCode == 200 || statusCode == 206)
        assertTrue("movieBoxWeb stream must return media bytes", bytesRead > 0)
    }

    @Test
    fun auditAllOfficialVegaProviders_scriptBundleAndResolution() = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
        Assume.assumeFalse(
            "Skipping live multi-provider streaming audit on CI datacenter runner",
            System.getenv("CI").equals("true", ignoreCase = true)
        )
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val client = VegaJsRuntime.defaultVegaOkHttpClient().newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
        val repo = com.example.vega.VegaProviderRepository(
            context = context,
            httpClient = client
        )
        val manifest = repo.syncManifest().getOrElse { com.example.vega.VegaProviderRepository.DEFAULT_SEED_MANIFEST }
        val baseUrls = repo.syncBaseUrlsRegistry()
        println("VEGA_AUDIT_START manifestCount=${manifest.size} baseUrlsCount=${baseUrls.size}")

        val testMovie = com.example.model.MediaItem(
            id = "tmdb_24428",
            tmdbId = "24428",
            imdbId = "tt0848228",
            mediaType = com.example.model.MediaType.MOVIE,
            title = "The Avengers",
            overview = "Earth's mightiest heroes must come together.",
            posterUrl = "",
            backdropUrl = "",
            rating = 8.0,
            releaseYear = "2012",
            genres = listOf("Action", "Sci-Fi")
        )

        val activeTargets = manifest.filter {
            !it.disabled && com.example.vega.VegaProviderRepository.isProviderRelevantForMedia(it, testMovie)
        }
        val auditSem = kotlinx.coroutines.sync.Semaphore(6)
        val results = kotlinx.coroutines.coroutineScope {
            activeTargets.map { entry ->
                async(kotlinx.coroutines.Dispatchers.IO) {
                    auditSem.withPermit {
                        val sw = VegaProviderSwitchState(
                            providerId = entry.value,
                            streamingEnabled = true,
                            downloadingEnabled = true
                        )
                        val startMs = System.currentTimeMillis()
                        val res = kotlinx.coroutines.withTimeoutOrNull(18_000L) {
                            repo.resolveSingleProviderForMedia(
                                entry = entry,
                                switchState = sw,
                                mode = com.example.vega.VegaUsageMode.STREAMING,
                                media = testMovie,
                                seasonNumber = 0,
                                episodeNumber = 0,
                                preferredAudioLang = "hi",
                                preferredQuality = "1080p"
                            )
                        }
                        val elapsed = System.currentTimeMillis() - startMs
                        val bundle = res?.getOrNull()
                        if (bundle != null && bundle.playbackServers.isNotEmpty()) {
                            val qualities = bundle.playbackServers.mapNotNull { it.resolutionLabel.takeIf { q -> q.isNotBlank() } }.distinct()
                            val audios = bundle.playbackServers.mapNotNull { it.audioPriorityLabel.takeIf { a -> a.isNotBlank() } }.distinct()
                            println(
                                "VEGA_AUDIT[${entry.value}] OK (${elapsed}ms) servers=${bundle.playbackServers.size} " +
                                    "downloads=${bundle.downloadOptions.size} qualities=$qualities audios=$audios"
                            )
                            bundle
                        } else {
                            val err = res?.exceptionOrNull()?.message ?: "TIMEOUT"
                            println("VEGA_AUDIT[${entry.value}] SKIP (${elapsed}ms) reason=${err.take(120)}")
                            null
                        }
                    }
                }
            }.mapNotNull { it.await() }
        }

        assertTrue("Expected multiple official Vega providers to resolve streams in parallel", results.size >= 3)
        val allServers = results.flatMap { it.playbackServers }
        val allDownloads = results.flatMap { it.downloadOptions }
        assertTrue("Expected Hindi audio streams across resolved Vega providers", allServers.any { it.audioPriorityLabel.equals("Hindi", ignoreCase = true) })
        assertTrue("Expected direct Vega download options populated in the same pass", allDownloads.isNotEmpty())
        assertTrue("Expected Hindi download options across resolved Vega providers", allDownloads.any { it.audioLabel.equals("Hindi", ignoreCase = true) })
    }
}
