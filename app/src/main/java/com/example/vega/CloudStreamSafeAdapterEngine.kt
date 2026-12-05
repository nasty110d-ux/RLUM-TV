package com.example.vega

import com.example.data.playback.NxshaNetworkConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URI
import java.net.URLEncoder
import java.util.Locale

/**
 * Policy-compliant safe execution engine for CloudStream repositories.
 *
 * Google Play System Integrity strictly prohibits downloading and executing external
 * `.dex`, `.jar`, `.apk`, or `.so` binaries (`.cs3` plugins contain compiled `.dex` bytecode).
 *
 * Instead of loading `.cs3` binaries, this engine maps CloudStream plugin entries
 * (`internalName`, `name`, `tvTypes`, `language`, live mirror URLs) to bundled native
 * Kotlin HTTP/HTML/JSON site adapters and extractor chains—delivering identical real-time
 * provider-direct posters, search, metadata, episode lists, HLS/MP4 streaming, and
 * WorkManager direct downloads with zero Dynamic Code Loading.
 */
class CloudStreamSafeAdapterEngine(
    private val httpClient: OkHttpClient = VegaJsRuntime.defaultVegaOkHttpClient(),
    private val baseUrlLookup: suspend (String) -> String = { "" },
    private val allowLoopbackForTests: Boolean = false,
    private val onMirrorRepaired: suspend (String, String) -> Unit = { _, _ -> }
) {

    /**
     * Resolves a canonical bundled adapter key from a CloudStream plugin's `internalName` or `name`
     * across Phisher98, CSX (Megix), Redowan, and CNCVerse repositories.
     */
    fun resolveAdapterKey(internalName: String, displayName: String): String {
        val combined = "$internalName $displayName".lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "")
        return when {
            combined.contains("castle") || combined.contains("hlowb") -> "castle"
            combined.contains("moviebox") || combined.contains("aoneroom") ||
                combined.contains("superstream") || combined.contains("showbox") ||
                combined.contains("cinestream") || combined.contains("streamplay") ||
                combined.contains("sorastream") ||
                combined.contains("torrastream") || combined.contains("streamflix") ||
                combined.contains("pikashow") || combined.contains("doflix") ||
                combined.contains("xonprovider") || combined.contains("rtally") ||
                combined.contains("watch32") -> "movieBoxWeb"
            combined.contains("vegamovies") || combined.contains("vega") ||
                combined.contains("rogmovies") -> "vega"
            combined.contains("4khdhub") || combined.contains("fourkhdhub") -> "4khdhub"
            combined.contains("hdhub4u") || combined.contains("hdhub") ||
                combined.contains("cncverse") -> "hdhub4u"
            combined.contains("topmovies") || combined.contains("moviesleech") -> "topmovies"
            combined.contains("moviesmod") -> "mod"
            combined.contains("moviesdrive") || combined.contains("mdrive") -> "drive"
            combined.contains("uhdmovies") -> "uhd"
            combined.contains("multimovies") -> "multi"
            combined.contains("cinevood") || combined.contains("1cinevood") ||
                combined.contains("cinevez") ||
                combined.contains("tamilblasters") || combined.contains("tamilmv") ||
                combined.contains("movierulz") || combined.contains("masstamilan") ||
                combined.contains("tamilian") || combined.contains("einthusan") -> "1cinevood"
            combined.contains("bollyflix") || combined.contains("9kmovies") ||
                combined.contains("themoviesflix") || combined.contains("moviesflix") ||
                combined.contains("extraflix") || combined.contains("hdmovie2") ||
                combined.contains("hindmoviez") || combined.contains("allmovieland") ||
                combined.contains("dudefilms") || combined.contains("xdmovies") ||
                combined.contains("zinkmovies") || combined.contains("desicinemas") ||
                combined.contains("piratexplay") -> "extraflix"
            combined.contains("cinemaluxe") || combined.contains("luxmovies") -> "luxMovies"
            combined.contains("katmovie") -> "katmovies"
            combined.contains("filmyfly") -> "filmyfly"
            combined.contains("movies4u") || combined.contains("movipk") -> "movies4u"
            combined.contains("zeefliz") -> "zeefliz"
            combined.contains("world4u") -> "world4u"
            combined.contains("gokuhd") -> "gokuHD"
            combined.contains("eonmovies") -> "eonMovies"
            combined.contains("moviezwap") || combined.contains("mp4moviez") -> "moviezwap"
            combined.contains("cinefreak") || combined.contains("cinedoze") ||
                combined.contains("mlsbd") || combined.contains("banglaplex") ||
                combined.contains("emwbd") -> "cinefreak"
            combined.contains("movielinkbd") || combined.contains("movienestbd") ||
                combined.contains("circleftp") || combined.contains("roarzone") ||
                combined.contains("bdixcloud") || combined.contains("dhakaflix") -> "movielinkdb"
            combined.contains("animesalt") || combined.contains("animedekho") ||
                combined.contains("animedubhindi") || combined.contains("anivortex") -> "animesalt"
            combined.contains("animeworld") -> "animeworld"
            combined.contains("anikoto") || combined.contains("anichi") ||
                combined.contains("anikage") || combined.contains("anilight") ||
                combined.contains("animesuge") || combined.contains("anizone") ||
                combined.contains("animexin") -> "anikoto"
            combined.contains("kickassanime") || combined.contains("animepahe") -> "kickAssAnime"
            combined.contains("kartoons") || combined.contains("toonhub") ||
                combined.contains("toonstream") || combined.contains("toontales") ||
                combined.contains("topcartoons") -> "kartoons"
            combined.contains("hianime") || combined.contains("aniwatch") || combined.contains("zoro") -> "hianime"
            combined.contains("proton") -> "protonMovies"
            combined.contains("flixhq") -> "flixhq"
            combined.contains("kisskh") || combined.contains("onetouchtv") -> "kissKh"
            combined.contains("dramacool") || combined.contains("asianc") -> "dramacool"
            combined.contains("ringz") -> "ringz"
            combined.contains("primewire") -> "primewire"
            combined.contains("guardahd") -> "guardahd"
            combined.contains("ridomovies") -> "ridomovies"
            combined.contains("archive") -> "internetArchive"
            else -> internalName.trim().ifBlank { displayName.trim().lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_") }
        }
    }

    /**
     * Returns TRUE if [adapterKey] corresponds to a compiled QuickJS provider bundle in the
     * Zenda-Cross `vega-providers` `dist/<adapterKey>/` repository.
     */
    fun hasBundledVegaJsAdapter(adapterKey: String): Boolean {
        return adapterKey in BUNDLED_VEGA_JS_ADAPTER_KEYS
    }

    fun isGitHubRepoOrigin(url: String): Boolean {
        val lower = url.trim().lowercase(Locale.US)
        return lower.contains("raw.githubusercontent.com") ||
            lower.contains("github.com") ||
            lower.contains("gitlab.com") ||
            lower.contains("codeberg.org")
    }

    /**
     * Resolves candidate live base URLs for a CloudStream plugin using user overrides,
     * synced mirror registries, and the bundled profile mirror list.
     * Never includes GitHub repository folder URLs (`raw.githubusercontent.com/.../builds`) as media domains.
     */
    suspend fun resolveCandidateDomains(entry: VegaProviderManifestEntry): List<String> {
        val adapterKey = entry.adapterKey.ifBlank { resolveAdapterKey(entry.value, entry.displayName) }
        val customUrl = baseUrlLookup(entry.value).trim().ifBlank { baseUrlLookup(adapterKey).trim() }
        val profile = VegaProviderProfileRegistry.profileFor(adapterKey)
        return buildList {
            if (customUrl.startsWith("http") && !isGitHubRepoOrigin(customUrl)) {
                add(customUrl.trimEnd('/'))
            }
            if (entry.scriptBaseUrl.startsWith("http") &&
                !entry.scriptBaseUrl.endsWith(".cs3", ignoreCase = true) &&
                !isGitHubRepoOrigin(entry.scriptBaseUrl)
            ) {
                add(entry.scriptBaseUrl.trimEnd('/'))
            }
            VegaProviderRepository.DEFAULT_PROVIDER_BASE_URLS[adapterKey]
                ?.takeIf { it.startsWith("http") && !isGitHubRepoOrigin(it) }
                ?.let { add(it.trimEnd('/')) }
            profile.fallbackDomains.forEach { dom ->
                if (dom.startsWith("http") && !isGitHubRepoOrigin(dom)) add(dom.trimEnd('/'))
            }
        }.distinct()
    }

    companion object {
        val BUNDLED_VEGA_JS_ADAPTER_KEYS: Set<String> = setOf(
            "vega",
            "hdhub4u",
            "4khdhub",
            "mod",
            "topmovies",
            "drive",
            "uhd",
            "multi",
            "movieBoxWeb",
            "castle",
            "1cinevood",
            "extraflix",
            "luxMovies",
            "katmovies",
            "filmyfly",
            "movies4u",
            "zeefliz",
            "world4u",
            "gokuHD",
            "eonMovies",
            "moviezwap",
            "cinefreak",
            "movielinkdb",
            "animesalt",
            "animeworld",
            "anikoto",
            "kickAssAnime",
            "kartoons",
            "hianime",
            "protonMovies",
            "flixhq",
            "kissKh",
            "kisskh",
            "dramacool",
            "ringz",
            "primewire",
            "guardahd",
            "ridomovies",
            "autoEmbed",
            "internetArchive",
            "Joya9tv",
            "skyMovieHD",
            "katMovieFix",
            "kmMovies",
            "ogomovies",
            "123Movies",
            "showbox",
            "animeetsu",
            "tokyoInsider",
            "rareanimes"
        )
    }

    /**
     * Fetches live home/catalog posters directly from the CloudStream provider's live site/API,
     * auto-repairing within the provider's own candidate domains and persisting only verified mirrors.
     */
    suspend fun fetchHomePosts(
        entry: VegaProviderManifestEntry,
        page: Int = 1
    ): Result<List<VegaPost>> = withContext(Dispatchers.IO) {
        runCatching {
            val adapterKey = entry.adapterKey.ifBlank { resolveAdapterKey(entry.value, entry.displayName) }
            val domains = resolveCandidateDomains(entry)
            check(domains.isNotEmpty()) { "No live mirror domain configured for ${entry.displayName}" }

            val primaryDomain = domains.firstOrNull().orEmpty()
            var lastError: Throwable? = null
            for (domain in domains.take(4)) {
                val res = runCatching {
                    when (adapterKey) {
                        "internetArchive" -> fetchInternetArchivePosts(domain, query = "", page = page, providerId = entry.value)
                        "movieBoxWeb" -> fetchMovieBoxApiOrHtmlPosts(domain, query = "", providerId = entry.value)
                        else -> {
                            val pageUrl = if (page <= 1) "$domain/" else "$domain/page/$page/"
                            val html = executeSafeGet(pageUrl, referer = "$domain/")
                            parseGenericCatalogHtml(html, baseUrl = domain, providerId = entry.value)
                        }
                    }
                }
                val posts = res.getOrNull().orEmpty()
                if (res.isSuccess && posts.isNotEmpty()) {
                    if (domain != primaryDomain) {
                        persistRepairedMirror(entry.value, adapterKey, domain)
                    }
                    return@runCatching posts
                }
                res.exceptionOrNull()?.let { lastError = it }
            }
            lastError?.let { throw it }
            emptyList()
        }
    }

    /**
     * Performs real-time search directly on the CloudStream provider's live site/API,
     * auto-repairing across the provider's candidate domains and persisting only verified mirrors.
     */
    suspend fun searchPosts(
        entry: VegaProviderManifestEntry,
        query: String,
        page: Int = 1
    ): Result<List<VegaPost>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanQuery = query.trim()
            if (cleanQuery.isBlank()) return@runCatching emptyList()
            val adapterKey = entry.adapterKey.ifBlank { resolveAdapterKey(entry.value, entry.displayName) }
            val domains = resolveCandidateDomains(entry)
            check(domains.isNotEmpty()) { "No live mirror domain configured for ${entry.displayName}" }
            val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
            val primaryDomain = domains.firstOrNull().orEmpty()

            var lastError: Throwable? = null
            for (domain in domains.take(4)) {
                val res = runCatching {
                    when (adapterKey) {
                        "internetArchive" -> fetchInternetArchivePosts(domain, query = cleanQuery, page = page, providerId = entry.value)
                        "movieBoxWeb" -> fetchMovieBoxApiOrHtmlPosts(domain, query = cleanQuery, providerId = entry.value)
                        else -> {
                            val searchPaths = listOf(
                                "$domain/?s=$encoded",
                                "$domain/search/$encoded",
                                "$domain/search?q=$encoded",
                                "$domain/search?keyword=$encoded"
                            )
                            var found = emptyList<VegaPost>()
                            for (url in searchPaths) {
                                val html = runCatching { executeSafeGet(url, referer = "$domain/") }.getOrNull().orEmpty()
                                if (html.isNotBlank()) {
                                    val parsed = parseGenericCatalogHtml(html, baseUrl = domain, providerId = entry.value)
                                    val relevant = filterRelevantSearchPosts(parsed, cleanQuery)
                                    if (relevant.isNotEmpty()) {
                                        found = relevant
                                        break
                                    }
                                }
                            }
                            found
                        }
                    }
                }
                val filtered = res.getOrNull()?.let { filterRelevantSearchPosts(it, cleanQuery) }.orEmpty()
                if (res.isSuccess && filtered.isNotEmpty()) {
                    if (domain != primaryDomain) {
                        persistRepairedMirror(entry.value, adapterKey, domain)
                    }
                    return@runCatching filtered
                }
                res.exceptionOrNull()?.let { lastError = it }
            }
            lastError?.let { throw it }
            emptyList()
        }
    }

    /**
     * Fetches real-time title metadata (poster, synopsis, IMDb ID, tags, direct quality links)
     * directly from a CloudStream provider's post page or JSON endpoint, with automatic
     * same-provider mirror repair when the original domain fails or blocks.
     */
    suspend fun fetchMeta(
        entry: VegaProviderManifestEntry,
        postLink: String
    ): Result<VegaMeta> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanLink = postLink.trim()
            check(cleanLink.startsWith("http://") || cleanLink.startsWith("https://")) {
                "Invalid post URL for ${entry.displayName}"
            }
            val adapterKey = entry.adapterKey.ifBlank { resolveAdapterKey(entry.value, entry.displayName) }
            val baseOrigin = extractOrigin(cleanLink)
            if (adapterKey == "internetArchive" && cleanLink.contains("archive.org/details/", ignoreCase = true)) {
                return@runCatching fetchInternetArchiveMeta(cleanLink)
            }
            val candidateLinks = buildList {
                add(cleanLink to baseOrigin)
                if (!baseOrigin.contains("127.0.0.1") && !baseOrigin.contains("localhost")) {
                    resolveCandidateDomains(entry)
                        .filter { !it.equals(baseOrigin, ignoreCase = true) }
                        .take(3)
                        .forEach { altOrigin ->
                            val rewritten = rewriteOrigin(cleanLink, baseOrigin, altOrigin)
                            add(rewritten to altOrigin)
                        }
                }
            }
            var lastError: Throwable? = null
            for ((idx, pair) in candidateLinks.withIndex()) {
                val (targetUrl, targetOrigin) = pair
                val attempt = runCatching {
                    val raw = executeSafeGet(targetUrl, referer = "$targetOrigin/")
                    if (raw.trimStart().startsWith("{")) {
                        parseJsonMetaFallback(raw, targetUrl)
                    } else {
                        parseGenericMetaHtml(raw, baseUrl = targetOrigin, pageUrl = targetUrl)
                    }
                }
                val meta = attempt.getOrNull()
                if (meta != null && (meta.title.isNotBlank() || meta.linkList.isNotEmpty())) {
                    if (idx > 0 && targetOrigin.isNotBlank()) {
                        persistRepairedMirror(entry.value, adapterKey, targetOrigin)
                    }
                    return@runCatching meta
                }
                attempt.exceptionOrNull()?.let { lastError = it }
            }
            lastError?.let { throw it }
            error("Failed to fetch metadata from ${entry.displayName}")
        }
    }

    /**
     * Extracts direct playable & downloadable media streams (`.m3u8`, `.mp4`, `.mkv`,
     * Pixeldrain, Gofile, HubCloud, GDFlix, Archive.org, MovieBox CDN) safely via native HTTP/HTML,
     * with automatic same-provider mirror fallback if the host page fails.
     */
    suspend fun extractStreams(
        entry: VegaProviderManifestEntry,
        targetLink: String,
        releaseTitle: String = ""
    ): Result<List<VegaStream>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanLink = targetLink.trim()
            check(cleanLink.startsWith("http://") || cleanLink.startsWith("https://")) {
                "Invalid stream target URL"
            }
            val lower = cleanLink.lowercase(Locale.US)
            val adapterKey = entry.adapterKey.ifBlank { resolveAdapterKey(entry.value, entry.displayName) }
            val headers = VegaProviderProfileRegistry.mergeProviderHeaders(
                providerId = adapterKey,
                streamUrl = cleanLink
            )

            // 1. Already a direct playable/downloadable file or HLS manifest
            if (isDirectMediaFileUrl(lower)) {
                val quality = VegaEngineService.detectResolutionToken("$releaseTitle $cleanLink") ?: "720p"
                return@runCatching listOf(
                    VegaStream(
                        server = "${entry.displayName} Direct $quality",
                        link = cleanLink,
                        type = inferStreamType(lower),
                        quality = quality,
                        headers = headers,
                        providerId = entry.value,
                        releaseTitle = releaseTitle
                    )
                )
            }

            // 2. Fetch page/API and extract direct media URLs safely (auto-repairing provider mirrors if needed)
            val origin = extractOrigin(cleanLink)
            val domains = if (!origin.contains("127.0.0.1") && !origin.contains("localhost")) {
                resolveCandidateDomains(entry)
            } else emptyList()
            val candidateLinks = buildList {
                add(cleanLink to origin)
                if (domains.any { it.equals(origin, ignoreCase = true) }) {
                    domains.filter { !it.equals(origin, ignoreCase = true) }
                        .take(3)
                        .forEach { altOrigin ->
                            add(rewriteOrigin(cleanLink, origin, altOrigin) to altOrigin)
                        }
                }
            }
            var lastError: Throwable? = null
            for ((idx, pair) in candidateLinks.withIndex()) {
                val (candidateUrl, candidateOrigin) = pair
                val attempt = runCatching {
                    val raw = executeSafeGet(candidateUrl, referer = "$candidateOrigin/")
                    extractDirectStreamsFromPayload(
                        rawPayload = raw,
                        pageUrl = candidateUrl,
                        providerId = entry.value,
                        providerName = entry.displayName,
                        adapterKey = adapterKey,
                        releaseTitle = releaseTitle
                    )
                }
                val extracted = attempt.getOrNull().orEmpty()
                if (attempt.isSuccess && extracted.isNotEmpty()) {
                    if (idx > 0 && candidateOrigin.isNotBlank()) {
                        persistRepairedMirror(entry.value, adapterKey, candidateOrigin)
                    }
                    return@runCatching extracted
                }
                attempt.exceptionOrNull()?.let { lastError = it }
            }
            lastError?.let { throw it }
            emptyList()
        }
    }

    private suspend fun persistRepairedMirror(providerId: String, adapterKey: String, workingOrigin: String) {
        val clean = workingOrigin.trimEnd('/')
        if (!clean.startsWith("http") || clean.contains("127.0.0.1") || clean.contains("localhost")) return
        runCatching { onMirrorRepaired(providerId, clean) }
        if (adapterKey.isNotBlank() && !adapterKey.equals(providerId, ignoreCase = true)) {
            runCatching { onMirrorRepaired(adapterKey, clean) }
        }
    }

    private fun rewriteOrigin(fullUrl: String, oldOrigin: String, newOrigin: String): String {
        val cleanNew = newOrigin.trimEnd('/')
        if (oldOrigin.isBlank() || !fullUrl.startsWith(oldOrigin, ignoreCase = true)) return fullUrl
        return cleanNew + fullUrl.substring(oldOrigin.length)
    }

    private fun fetchInternetArchivePosts(
        domain: String,
        query: String,
        page: Int,
        providerId: String
    ): List<VegaPost> {
        val qExpr = if (query.isBlank()) {
            "mediatype:(movies) AND format:(MPEG4 OR h.264)"
        } else {
            "title:(${query.replace("\"", "")}) AND mediatype:(movies)"
        }
        val encoded = URLEncoder.encode(qExpr, "UTF-8")
        val url = "$domain/advancedsearch.php?q=$encoded&fl[]=identifier,title,year&rows=24&page=$page&output=json"
        val raw = executeSafeGet(url, referer = "$domain/")
        val docs = JSONObject(raw).optJSONObject("response")?.optJSONArray("docs") ?: return emptyList()
        return buildList {
            for (i in 0 until docs.length()) {
                val obj = docs.optJSONObject(i) ?: continue
                val id = obj.optString("identifier", "").trim()
                val title = obj.optString("title", "").trim()
                if (id.isBlank() || title.isBlank()) continue
                add(
                    VegaPost(
                        title = title,
                        link = "$domain/details/$id",
                        image = "$domain/services/img/$id",
                        providerId = providerId
                    )
                )
            }
        }
    }

    private fun fetchInternetArchiveMeta(detailsUrl: String): VegaMeta {
        val identifier = detailsUrl.substringAfter("/details/").substringBefore("/").substringBefore("?").trim()
        val metaUrl = "https://archive.org/metadata/$identifier"
        val raw = executeSafeGet(metaUrl, referer = "https://archive.org/")
        val root = JSONObject(raw)
        val md = root.optJSONObject("metadata") ?: JSONObject()
        val files = root.optJSONArray("files") ?: JSONArray()
        val directLinks = buildList {
            for (i in 0 until files.length()) {
                val f = files.optJSONObject(i) ?: continue
                val name = f.optString("name", "").trim()
                val lower = name.lowercase(Locale.US)
                if (lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".webm")) {
                    val encodedName = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
                    val q = VegaEngineService.detectResolutionToken(name) ?: "720p"
                    add(
                        VegaDirectLinkItem(
                            title = "$q Direct MP4 ($name)",
                            link = "https://archive.org/download/$identifier/$encodedName",
                            quality = q
                        )
                    )
                }
            }
        }
        return VegaMeta(
            title = md.optString("title", identifier),
            synopsis = md.optString("description", "").replace(Regex("<[^>]+>"), " ").trim(),
            image = "https://archive.org/services/img/$identifier",
            type = "movie",
            tags = listOf("Archive.org", "Direct MP4"),
            linkList = if (directLinks.isNotEmpty()) {
                listOf(VegaLinkGroup(title = "Direct Downloads & Streams", quality = "720p", directLinks = directLinks))
            } else {
                emptyList()
            }
        )
    }

    private fun fetchMovieBoxApiOrHtmlPosts(
        domain: String,
        query: String,
        providerId: String
    ): List<VegaPost> {
        val candidateUrls = if (query.isBlank()) {
            listOf("$domain/")
        } else {
            val enc = URLEncoder.encode(query, "UTF-8")
            listOf(
                "$domain/search?keyword=$enc",
                "$domain/?s=$enc",
                "$domain/search/$enc"
            )
        }
        for (targetUrl in candidateUrls) {
            val raw = runCatching { executeSafeGet(targetUrl, referer = "$domain/") }.getOrNull().orEmpty()
            if (raw.isBlank()) continue
            val parsed = if (raw.trimStart().startsWith("{") || raw.trimStart().startsWith("[")) {
                parseJsonPostsFallback(raw, baseUrl = domain, providerId = providerId)
            } else {
                parseGenericCatalogHtml(raw, baseUrl = domain, providerId = providerId)
            }
            if (query.isBlank()) {
                if (parsed.isNotEmpty()) return parsed
            } else {
                val relevant = filterRelevantSearchPosts(parsed, query)
                if (relevant.isNotEmpty()) return relevant
            }
        }
        return emptyList()
    }

    internal fun filterRelevantSearchPosts(posts: List<VegaPost>, query: String): List<VegaPost> {
        if (posts.isEmpty()) return emptyList()
        val rawTokens = query.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
            .split(" ")
            .filter { it.isNotBlank() }
        if (rawTokens.isEmpty()) return emptyList()
        val stopWords = setOf("the", "a", "an", "of", "and", "in", "on", "at", "to", "for", "by", "with")
        val meaningful = rawTokens.filter { it !in stopWords }.ifEmpty { rawTokens }
        val significant = meaningful.filter { it.length >= 2 }.ifEmpty { meaningful }
        val collapsedQuery = meaningful.joinToString("")

        return posts.filter { post ->
            val normTitle = post.title.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), " ").trim()
            val normSlug = runCatching {
                URI(post.link).path.orEmpty().lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), " ").trim()
            }.getOrDefault("")
            val combinedText = "$normTitle $normSlug"
            val combinedTokens = combinedText.split(" ").filter { it.isNotBlank() }.toSet()
            val collapsedTitle = normTitle.replace(" ", "")
            val hasCollapsed = collapsedQuery.length >= 4 &&
                (collapsedTitle.contains(collapsedQuery) || normSlug.replace(" ", "").contains(collapsedQuery))
            if (hasCollapsed) return@filter true

            val matchedTokens = significant.count { tok ->
                tok in combinedTokens || (tok.length >= 4 && combinedTokens.any { it.startsWith(tok) || tok.startsWith(it) })
            }
            when {
                significant.size <= 1 -> matchedTokens >= 1
                significant.size == 2 -> matchedTokens >= 1 && (matchedTokens == 2 || significant.any { it.length >= 4 && it in combinedTokens })
                else -> matchedTokens >= kotlin.math.ceil(significant.size * 0.5).toInt().coerceAtLeast(2)
            }
        }
    }

    internal fun parseJsonPostsFallback(raw: String, baseUrl: String, providerId: String): List<VegaPost> {
        val out = mutableListOf<VegaPost>()
        val items = when {
            raw.trimStart().startsWith("[") -> JSONArray(raw)
            else -> {
                val obj = JSONObject(raw)
                obj.optJSONArray("items")
                    ?: obj.optJSONArray("data")
                    ?: obj.optJSONObject("data")?.optJSONArray("items")
                    ?: obj.optJSONObject("data")?.optJSONArray("list")
                    ?: JSONArray()
            }
        }
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val title = item.optString("title", item.optString("name", "")).trim()
            val link = item.optString("link", item.optString("url", item.optString("detailPath", ""))).trim()
            val image = item.optString("image", item.optString("poster", item.optString("cover", ""))).trim()
            if (title.isNotBlank() && link.isNotBlank()) {
                out.add(
                    VegaPost(
                        title = title,
                        link = resolveRelativeUrl(baseUrl, link),
                        image = resolveRelativeUrl(baseUrl, image),
                        providerId = providerId
                    )
                )
            }
        }
        return out.distinctBy { it.link }
    }

    internal fun parseGenericCatalogHtml(html: String, baseUrl: String, providerId: String): List<VegaPost> {
        val doc = Jsoup.parse(html, baseUrl)
        // Strip navigation, sidebar, header, footer, and widget chrome so unrelated menu/trending
        // links never leak into search or catalog results.
        doc.select(
            "header, nav, footer, aside, .sidebar, #sidebar, .widget, .menu, .navbar, .nav-menu, " +
                ".related-posts, .related, .trending-sidebar, [role=navigation], .breadcrumb, " +
                ".pagination, .page-numbers, script, style, noscript"
        ).remove()
        val seen = LinkedHashSet<String>()
        val results = mutableListOf<VegaPost>()
        val navLabels = setOf(
            "home", "movies", "web series", "series", "bollywood", "hollywood", "south",
            "anime", "genre", "genres", "contact", "contact us", "dmca", "privacy", "privacy policy",
            "disclaimer", "join telegram", "telegram", "how to download", "login", "register",
            "next", "prev", "previous", "page", "more", "menu", "search", "about", "request"
        )
        val selectors = listOf(
            "article a[href]",
            ".post a[href]",
            ".movie-card a[href]",
            ".film-poster a[href]",
            ".flw-item a[href]",
            ".item a[href]",
            "a[href]:has(img)"
        )
        for (selector in selectors) {
            val anchors = doc.select(selector)
            for (a in anchors) {
                val href = a.absUrl("href").trim().ifBlank { resolveRelativeUrl(baseUrl, a.attr("href")) }
                if (!href.startsWith("http") || href in seen) continue
                val lowerHref = href.lowercase(Locale.US)
                if (lowerHref.contains("/category/") ||
                    lowerHref.contains("/genre/") ||
                    lowerHref.contains("/tag/") ||
                    lowerHref.contains("/author/") ||
                    lowerHref.contains("/year/") ||
                    lowerHref.contains("/quality/") ||
                    lowerHref.contains("/language/") ||
                    lowerHref.contains("/page/") ||
                    lowerHref.contains("t.me/") ||
                    lowerHref.contains("telegram.me/") ||
                    lowerHref.contains("javascript:") ||
                    lowerHref.endsWith("#") ||
                    lowerHref.trimEnd('/') == baseUrl.lowercase(Locale.US).trimEnd('/')
                ) continue
                val img = a.selectFirst("img") ?: a.parent()?.selectFirst("img")
                val rawImg = listOf(
                    img?.attr("data-src"),
                    img?.attr("data-lazy-src"),
                    img?.attr("data-original"),
                    img?.attr("src")
                ).firstOrNull { !it.isNullOrBlank() && !it.startsWith("data:") }.orEmpty()
                val title = listOf(
                    a.attr("title"),
                    img?.attr("alt"),
                    a.text()
                ).mapNotNull { it?.trim() }.firstOrNull { it.length >= 2 } ?: continue
                if (title.length > 220) continue
                if (title.lowercase(Locale.US) in navLabels) continue
                if (seen.add(href)) {
                    results.add(
                        VegaPost(
                            title = title,
                            link = href,
                            image = resolveRelativeUrl(baseUrl, rawImg),
                            providerId = providerId
                        )
                    )
                }
                if (results.size >= 40) break
            }
            if (results.size >= 12) break
        }
        return results
    }

    internal fun parseGenericMetaHtml(html: String, baseUrl: String, pageUrl: String): VegaMeta {
        val doc = Jsoup.parse(html, baseUrl)
        val title = doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
            ?.ifBlank { null }
            ?: doc.selectFirst("h1")?.text()?.trim()?.ifBlank { null }
            ?: doc.title().trim()
        val poster = doc.selectFirst("meta[property=og:image]")?.attr("content")?.trim()
            ?.ifBlank { null }
            ?: doc.selectFirst("article img, .poster img, .entry-content img")?.let {
                it.attr("data-src").ifBlank { it.attr("src") }
            }.orEmpty()
        val synopsis = doc.selectFirst("meta[property=og:description]")?.attr("content")?.trim()
            ?.ifBlank { null }
            ?: doc.selectFirst("meta[name=description]")?.attr("content")?.trim()
            ?: ""
        val imdbId = Regex("""tt\d{7,9}""").find(html)?.value.orEmpty()
        val isSeries = Regex("""\b(season\s*\d+|s0?\d+e0?\d+|episodes?)\b""", RegexOption.IGNORE_CASE)
            .containsMatchIn("$title $synopsis")

        val directLinks = mutableListOf<VegaDirectLinkItem>()
        val seenLinks = HashSet<String>()
        // Collect direct video tags, download buttons, and known streaming/download mirrors
        doc.select("video source[src], video[src], a[href]").forEach { el ->
            val rawUrl = if (el.tagName() == "a") {
                el.absUrl("href").ifBlank { resolveRelativeUrl(baseUrl, el.attr("href")) }
            } else {
                el.absUrl("src").ifBlank { resolveRelativeUrl(baseUrl, el.attr("src")) }
            }.trim()
            if (!rawUrl.startsWith("http") || !seenLinks.add(rawUrl)) return@forEach
            val lower = rawUrl.lowercase(Locale.US)
            val label = el.text().trim().ifBlank { el.attr("title").trim() }
            val isMediaOrMirror = isDirectMediaFileUrl(lower) ||
                lower.contains("hubcloud") ||
                lower.contains("gdflix") ||
                lower.contains("gofile.io") ||
                lower.contains("pixeldrain") ||
                lower.contains("filepress") ||
                lower.contains("fastdl") ||
                lower.contains("stream") ||
                lower.contains("download")
            if (isMediaOrMirror) {
                val quality = VegaEngineService.detectResolutionToken("$label $rawUrl") ?: ""
                directLinks.add(
                    VegaDirectLinkItem(
                        title = label.ifBlank { quality.ifBlank { "Stream Source" } },
                        link = rawUrl,
                        quality = quality
                    )
                )
            }
        }
        // Also scan inline JSON/script media URLs directly on the detail page
        val inlineMedia = extractMediaUrlsFromText(html, baseUrl)
        inlineMedia.forEach { url ->
            if (seenLinks.add(url)) {
                val q = VegaEngineService.detectResolutionToken(url) ?: "720p"
                directLinks.add(
                    VegaDirectLinkItem(
                        title = "$q Direct Stream",
                        link = url,
                        quality = q
                    )
                )
            }
        }

        val groups = if (directLinks.isNotEmpty()) {
            listOf(
                VegaLinkGroup(
                    title = title.ifBlank { "Available Sources" },
                    quality = directLinks.firstOrNull { it.quality.isNotBlank() }?.quality.orEmpty(),
                    directLinks = directLinks.take(16)
                )
            )
        } else {
            listOf(
                VegaLinkGroup(
                    title = title.ifBlank { "Direct Page" },
                    directLinks = listOf(VegaDirectLinkItem(title = "Play Source", link = pageUrl))
                )
            )
        }

        return VegaMeta(
            title = title,
            synopsis = synopsis,
            image = resolveRelativeUrl(baseUrl, poster),
            imdbId = imdbId,
            type = if (isSeries) "series" else "movie",
            tags = listOfNotNull(
                if (title.contains("hindi", ignoreCase = true) || html.contains("dual audio", ignoreCase = true)) "Hindi" else null,
                if (isSeries) "Series" else "Movie"
            ),
            linkList = groups
        )
    }

    private fun parseJsonMetaFallback(raw: String, pageUrl: String): VegaMeta {
        val obj = JSONObject(raw)
        val data = obj.optJSONObject("data") ?: obj
        val title = data.optString("title", data.optString("name", "")).trim()
        val image = data.optString("image", data.optString("poster", data.optString("cover", ""))).trim()
        val synopsis = data.optString("synopsis", data.optString("description", "")).trim()
        val imdbId = data.optString("imdbId", "").trim()
        val directLinks = mutableListOf<VegaDirectLinkItem>()
        val streamsArr = data.optJSONArray("streams") ?: data.optJSONArray("sources") ?: data.optJSONArray("links")
        if (streamsArr != null) {
            for (i in 0 until streamsArr.length()) {
                val s = streamsArr.optJSONObject(i) ?: continue
                val link = s.optString("link", s.optString("url", "")).trim()
                if (link.startsWith("http")) {
                    val q = s.optString("quality", "").ifBlank { VegaEngineService.detectResolutionToken(link).orEmpty() }
                    directLinks.add(
                        VegaDirectLinkItem(
                            title = s.optString("server", s.optString("label", q.ifBlank { "Stream" })),
                            link = link,
                            quality = q
                        )
                    )
                }
            }
        }
        return VegaMeta(
            title = title,
            synopsis = synopsis,
            image = image,
            imdbId = imdbId,
            type = data.optString("type", "movie"),
            linkList = listOf(
                VegaLinkGroup(
                    title = title.ifBlank { "Sources" },
                    directLinks = directLinks.ifEmpty {
                        listOf(VegaDirectLinkItem(title = "Play", link = pageUrl))
                    }
                )
            )
        )
    }

    internal fun extractDirectStreamsFromPayload(
        rawPayload: String,
        pageUrl: String,
        providerId: String,
        providerName: String,
        adapterKey: String,
        releaseTitle: String
    ): List<VegaStream> {
        val origin = extractOrigin(pageUrl)
        val urls = LinkedHashSet<String>()
        // JSON payload check first
        if (rawPayload.trimStart().startsWith("{") || rawPayload.trimStart().startsWith("[")) {
            runCatching {
                val arr = if (rawPayload.trimStart().startsWith("[")) {
                    JSONArray(rawPayload)
                } else {
                    val root = JSONObject(rawPayload)
                    root.optJSONArray("streams")
                        ?: root.optJSONArray("sources")
                        ?: root.optJSONArray("data")
                        ?: JSONArray().put(root)
                }
                val fromJson = mutableListOf<VegaStream>()
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val link = item.optString("link", item.optString("url", item.optString("file", ""))).trim()
                    if (link.startsWith("http") && urls.add(link)) {
                        val q = item.optString("quality", "").ifBlank {
                            VegaEngineService.detectResolutionToken("$releaseTitle $link") ?: "720p"
                        }
                        val hdrs = VegaProviderProfileRegistry.mergeProviderHeaders(adapterKey, link)
                        fromJson.add(
                            VegaStream(
                                server = item.optString("server", item.optString("label", "$providerName $q")),
                                link = link,
                                type = item.optString("type", inferStreamType(link.lowercase(Locale.US))),
                                quality = q,
                                headers = hdrs,
                                providerId = providerId,
                                releaseTitle = releaseTitle
                            )
                        )
                    }
                }
                if (fromJson.isNotEmpty()) return fromJson
            }
        }

        // HTML / inline script extraction
        extractMediaUrlsFromText(rawPayload, origin).forEach { urls.add(it) }
        return urls.mapIndexed { idx, link ->
            val q = VegaEngineService.detectResolutionToken("$releaseTitle $link") ?: "720p"
            VegaStream(
                server = "$providerName Direct ${idx + 1} $q",
                link = link,
                type = inferStreamType(link.lowercase(Locale.US)),
                quality = q,
                headers = VegaProviderProfileRegistry.mergeProviderHeaders(adapterKey, link),
                providerId = providerId,
                releaseTitle = releaseTitle
            )
        }
    }

    private fun extractMediaUrlsFromText(text: String, baseOrigin: String): List<String> {
        val found = LinkedHashSet<String>()
        val unescaped = text.replace("\\/", "/")
        val regex = Regex("""https?://[^\s"'<>\\]+(?:\.m3u8|\.mp4|\.mkv|\.webm|\.mpd)(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE)
        regex.findAll(unescaped).forEach { m ->
            val url = m.value.trimEnd(',', ';', ')', ']')
            if (url.length in 14..1200 && !url.contains("sample", ignoreCase = true)) {
                found.add(url)
            }
        }
        return found.toList()
    }

    private fun executeSafeGet(url: String, referer: String): String {
        val parsed = url.toHttpUrlOrNull()
            ?: throw SecurityException("Blocked non-HTTP URL in CloudStream adapter: $url")
        VegaJsRuntime.validateSafeHttpUrl(parsed, allowLoopbackForTests)
        val req = Request.Builder()
            .url(parsed)
            .header("User-Agent", NxshaNetworkConfig.DEFAULT_USER_AGENT)
            .header("Accept", "application/json, text/html, */*;q=0.9")
            .header("Accept-Language", "en-US,en;q=0.9,hi;q=0.8")
            .apply { if (referer.isNotBlank()) header("Referer", referer) }
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code} from ${parsed.host}")
            }
            return VegaJsRuntime.readBoundedResponseText(resp.body, VegaJsRuntime.DEFAULT_MAX_RESPONSE_BYTES)
        }
    }

    private fun isDirectMediaFileUrl(lowerUrl: String): Boolean {
        val pathOnly = lowerUrl.substringBefore('?').substringBefore('#')
        return pathOnly.endsWith(".m3u8") ||
            pathOnly.endsWith(".mp4") ||
            pathOnly.endsWith(".mkv") ||
            pathOnly.endsWith(".webm") ||
            pathOnly.endsWith(".mpd") ||
            lowerUrl.contains("pixeldrain.com/api/file/") ||
            lowerUrl.contains("archive.org/download/")
    }

    private fun inferStreamType(lowerUrl: String): String = when {
        lowerUrl.contains(".m3u8") -> "m3u8"
        lowerUrl.contains(".mpd") -> "mpd"
        lowerUrl.contains(".mkv") -> "mkv"
        lowerUrl.contains(".webm") -> "webm"
        else -> "mp4"
    }

    private fun extractOrigin(url: String): String = runCatching {
        val uri = URI(url)
        val port = if (uri.port > 0 && uri.port != 80 && uri.port != 443) ":${uri.port}" else ""
        "${uri.scheme}://${uri.host}$port"
    }.getOrDefault("")

    private fun resolveRelativeUrl(baseUrl: String, candidate: String): String {
        val c = candidate.trim()
        if (c.isBlank()) return ""
        if (c.startsWith("http://") || c.startsWith("https://")) return c
        if (c.startsWith("//")) return "https:$c"
        val cleanBase = baseUrl.trimEnd('/')
        if (cleanBase.isBlank()) return c
        return if (c.startsWith("/")) "$cleanBase$c" else "$cleanBase/$c"
    }
}
