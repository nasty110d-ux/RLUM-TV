package com.example

import com.example.vega.VegaCompatibilityLevel
import com.example.vega.VegaJsRuntime
import com.example.vega.VegaProviderCompatibility
import com.example.vega.VegaProviderProfileRegistry
import com.example.vega.VegaStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LumTvProviderAndPlaybackUpgradeTest {

    private fun repoRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, ".github/workflows/main.yml").exists()) {
            cwd
        } else {
            cwd.parentFile ?: cwd
        }
    }

    @Test
    fun githubWorkflows_areSyncedAndEnforceGoogleSignInSha1AndSdk36() {
        val root = repoRoot()
        val mainWf = File(root, ".github/workflows/main.yml")
        val mirror1 = File(root, "workflows/build-apk.yml")
        val mirror2 = File(root, "ci/build-apk.yml")

        assertTrue("Expected .github/workflows/main.yml to exist", mainWf.exists())
        assertTrue("Expected workflows/build-apk.yml to exist", mirror1.exists())
        assertTrue("Expected ci/build-apk.yml to exist", mirror2.exists())

        val mainText = mainWf.readText()
        assertEquals("workflows/build-apk.yml must stay synced with .github/workflows/main.yml", mainText, mirror1.readText())
        assertEquals("ci/build-apk.yml must stay synced with .github/workflows/main.yml", mainText, mirror2.readText())

        assertTrue(mainText.contains("java-version: '21'"))
        assertTrue(mainText.contains("platforms;android-36.1"))
        assertTrue(mainText.contains("build-tools;36.0.0"))
        assertTrue(mainText.contains("./gradlew :app:testDebugUnitTest"))
        assertTrue(mainText.contains("./gradlew :app:assembleDebug"))
        assertTrue(mainText.contains("gradle-9.3.1"))
        assertTrue(mainText.contains("DEBUG_KEYSTORE_BASE64"))
        assertTrue(mainText.contains("debug.keystore.base64"))
        assertTrue(mainText.contains("default_web_client_id"))
        assertTrue(mainText.contains("apksigner"))
        assertTrue(mainText.contains("--no-configuration-cache"))

        val wrapperProps = File(root, "gradle/wrapper/gradle-wrapper.properties")
        assertTrue("gradle-wrapper.properties must exist", wrapperProps.exists())
        assertTrue("gradle-wrapper.properties must pin Gradle 9.3.1", wrapperProps.readText().contains("gradle-9.3.1"))

        val googleServices = File(root, "app/google-services.json")
        assertTrue("app/google-services.json must be committed", googleServices.exists())
        val gsText = googleServices.readText()
        assertTrue("Package com.aistudio.lumtv.xacjho missing in google-services.json", gsText.contains("com.aistudio.lumtv.xacjho"))
        assertTrue(
            "Committed debug.keystore SHA-1 hash missing in google-services.json",
            gsText.contains("2fd9ef18766f48b2226e02076c9c91ecbe1f2277", ignoreCase = true)
        )
        assertTrue("Web OAuth client (client_type 3) missing in google-services.json", gsText.contains("\"client_type\": 3"))
        assertTrue(
            "Either debug.keystore.base64 or debug.keystore must exist at repo root",
            File(root, "debug.keystore.base64").exists() || File(root, "debug.keystore").exists()
        )
        assertTrue(".env.example must exist at repo root for Secrets plugin", File(root, ".env.example").exists())
    }

    @Test
    fun castleAndMovieBoxProfiles_enrichRequiredHeadersWithoutOverwritingCustomHeaders() {
        val castleHeaders = VegaProviderProfileRegistry.mergeProviderHeaders(
            providerId = "castle",
            streamUrl = "https://cdn.hlowb.com/vod/jailer2_1080p.m3u8"
        )
        assertEquals("https://api.hlowb.com/", castleHeaders["Referer"])
        assertEquals("https://api.hlowb.com", castleHeaders["Origin"])
        assertTrue(castleHeaders["User-Agent"].orEmpty().isNotBlank())

        val movieBoxHeaders = VegaProviderProfileRegistry.mergeProviderHeaders(
            providerId = "movieBoxWeb",
            streamUrl = "https://stream.mbcdn.example/movie/master.m3u8"
        )
        assertEquals("https://officialmoviebox.com/", movieBoxHeaders["Referer"])
        assertEquals("https://officialmoviebox.com", movieBoxHeaders["Origin"])

        val preserved = VegaProviderProfileRegistry.mergeProviderHeaders(
            providerId = "castle",
            streamUrl = "https://cdn.hlowb.com/vod/custom.m3u8",
            existingHeaders = mapOf("Referer" to "https://custom.castle.mirror/")
        )
        assertEquals("https://custom.castle.mirror/", preserved["Referer"])
    }

    @Test
    fun tenMinutePreviewDetection_flagsTruncatedMovieAndAllowsFullMovieOrSeries() {
        val previewStream = VegaStream(
            server = "Castle VIP Preview 10min",
            link = "https://cdn.hlowb.com/preview/jailer2.m3u8?is_preview=1",
            type = "m3u8",
            quality = "1080p"
        )
        val fullStream = VegaStream(
            server = "Castle Hindi 1080p Full",
            link = "https://cdn.hlowb.com/vod/jailer2_full.m3u8",
            type = "m3u8",
            quality = "1080p"
        )
        assertTrue(VegaProviderProfileRegistry.isLikelyPreviewOrTrailerStream(previewStream))
        assertFalse(VegaProviderProfileRegistry.isLikelyPreviewOrTrailerStream(fullStream))

        // 10-minute (600s) HLS media playlist
        val tenMinPlaylist = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-VERSION:3")
            repeat(60) { idx ->
                appendLine("#EXTINF:10.0,")
                appendLine("seg_$idx.ts")
            }
            appendLine("#EXT-X-ENDLIST")
        }
        val estimatedSeconds = VegaProviderProfileRegistry.estimateHlsDurationSeconds(tenMinPlaylist)
        assertNotNull(estimatedSeconds)
        assertEquals(600.0, estimatedSeconds!!, 0.5)

        // 10-minute cap on 160-minute movie (e.g., Jailer 2) MUST be flagged
        assertTrue(
            VegaProviderProfileRegistry.isTruncatedMoviePreviewDuration(
                actualDurationMs = 600_000L,
                expectedRuntimeMinutes = 160,
                isSeriesEpisode = false,
                providerId = "castle"
            )
        )
        // Full 155-minute movie MUST NOT be flagged
        assertFalse(
            VegaProviderProfileRegistry.isTruncatedMoviePreviewDuration(
                actualDurationMs = 155L * 60_000L,
                expectedRuntimeMinutes = 160,
                isSeriesEpisode = false,
                providerId = "castle"
            )
        )
        // Normal 12-minute short anime/series episode MUST NOT be flagged as truncated movie
        assertFalse(
            VegaProviderProfileRegistry.isTruncatedMoviePreviewDuration(
                actualDurationMs = 12L * 60_000L,
                expectedRuntimeMinutes = 24,
                isSeriesEpisode = true,
                providerId = "castle"
            )
        )
    }

    @Test
    fun compositeRankingScore_prioritizesFastWorkingHindiMultiResDownloadProviders() {
        val fastHindiFull = VegaProviderProfileRegistry.computeCompositeScore(
            providerId = "movieBoxWeb",
            compatibility = VegaProviderCompatibility(
                level = VegaCompatibilityLevel.WORKING,
                latencyMs = 320L,
                supportsHindi = true,
                supportsMultiRes = true,
                supportsDownloads = true,
                probeResultCount = 8
            )
        )
        val slowStreamOnlyNoHindi = VegaProviderProfileRegistry.computeCompositeScore(
            providerId = "autoEmbed",
            compatibility = VegaProviderCompatibility(
                level = VegaCompatibilityLevel.STREAMING_ONLY,
                latencyMs = 4200L,
                supportsHindi = false,
                supportsMultiRes = true,
                supportsDownloads = false,
                probeResultCount = 2
            )
        )
        val coolingDownScore = VegaProviderProfileRegistry.computeCompositeScore(
            providerId = "castle",
            compatibility = VegaProviderCompatibility(
                level = VegaCompatibilityLevel.WORKING,
                latencyMs = 250L,
                supportsHindi = true,
                supportsMultiRes = true,
                supportsDownloads = true
            ),
            isCoolingDown = true
        )

        assertTrue("Fast working Hindi+MultiRes+Download provider should score high ($fastHindiFull)", fastHindiFull >= 900)
        assertTrue("Fast Hindi+Download provider ($fastHindiFull) must outrank slow stream-only ($slowStreamOnlyNoHindi)", fastHindiFull > slowStreamOnlyNoHindi)
        assertEquals("Cooling down provider must score 0", 0, coolingDownScore)
    }

    @Test
    fun vegaJsRuntime_providesBufferFormDataHeadersAndCryptoJsPolyfills() = runTest {
        val runtime = VegaJsRuntime()
        val script = """
            exports.getPosts = async function() {
              const b64 = Buffer.from("LumTV-Castle-MovieBox", "utf8").toString("base64");
              const decoded = Buffer.from(b64, "base64").toString("utf8");
              const fd = new FormData();
              fd.append("q", "Jailer 2");
              const h = new Headers({ "X-Provider": "castle" });
              const md5 = CryptoJS.MD5("hello").toString();
              const sha = CryptoJS.SHA256("hello").toString();
              const hmac = CryptoJS.HmacSHA256("payload", "secret").toString();
              const enc = CryptoJS.AES.encrypt("full-movie", "castleKey123").toString();
              const dec = CryptoJS.AES.decrypt(enc, "castleKey123").toString(CryptoJS.enc.Utf8);
              const ok = decoded === "LumTV-Castle-MovieBox"
                && fd.get("q") === "Jailer 2"
                && h.get("x-provider") === "castle"
                && md5 === "5d41402abc4b2a76b9719d911017c592"
                && sha.length === 64
                && hmac.length === 64
                && dec === "full-movie";
              return ok ? [{ title: "Polyfills OK", link: "https://example.test/ok", image: "" }] : [];
            };
        """.trimIndent()

        val postsResult = runtime.executeGetPosts(
            providerId = "castle",
            scriptSource = script,
            filter = "",
            page = 1
        )
        assertTrue("Expected executeGetPosts to succeed: ${postsResult.exceptionOrNull()}", postsResult.isSuccess)
        val posts = postsResult.getOrThrow()
        assertEquals(1, posts.size)
        assertEquals("Polyfills OK", posts.first().title)
    }
}
