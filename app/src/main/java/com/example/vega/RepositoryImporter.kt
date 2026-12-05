package com.example.vega

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.security.MessageDigest
import java.util.Locale

data class ImportedRepositoryBundle(
    val config: UserRepositoryConfig,
    val providers: List<VegaProviderManifestEntry>,
    val syncedBaseUrls: Map<String, String> = emptyMap()
)

/**
 * Multi-ecosystem repository importer supporting both:
 * 1. Vega provider repositories (`manifest.json`, GitHub repository URLs, `owner/repo` shorthands, optional `urls.json` base URL maps).
 * 2. CloudStream extension repositories (`repo.json`, `plugins.json`, `cloudstreamrepo://` deep-links).
 */
class RepositoryImporter(
    private val httpClient: OkHttpClient = VegaJsRuntime.defaultVegaOkHttpClient(),
    private val cloudStreamEngine: CloudStreamSafeAdapterEngine = CloudStreamSafeAdapterEngine(httpClient = httpClient),
    private val allowLoopbackForTests: Boolean = false
) {

    suspend fun importRepository(
        rawInput: String,
        customName: String = ""
    ): Result<ImportedRepositoryBundle> = withContext(Dispatchers.IO) {
        runCatching {
            val normalizedUrl = normalizeRepositoryInput(rawInput)
            require(normalizedUrl.startsWith("http://") || normalizedUrl.startsWith("https://")) {
                "Enter a valid repository URL, GitHub owner/repo, or cloudstreamrepo:// link"
            }
            if (!allowLoopbackForTests) {
                val host = runCatching { URI(normalizedUrl).host.orEmpty().lowercase(Locale.US) }.getOrDefault("")
                require(host != "localhost" && host != "127.0.0.1" && !host.startsWith("10.") && !host.startsWith("192.168.")) {
                    "Private or local network URLs are not allowed"
                }
            }

            // Determine candidate URLs to probe
            val candidateUrls = buildCandidateUrls(normalizedUrl)
            var lastError: Throwable? = null

            for (candidateUrl in candidateUrls) {
                val fetched = runCatching { fetchText(candidateUrl) }
                val payload = fetched.getOrNull()?.trim().orEmpty()
                if (payload.isBlank()) {
                    lastError = fetched.exceptionOrNull()
                    continue
                }

                // Case 1: JSON Object -> CloudStream repo.json (has "pluginLists" or "manifestVersion")
                if (payload.startsWith("{")) {
                    val obj = runCatching { JSONObject(payload) }.getOrNull()
                    if (obj != null && (obj.has("pluginLists") || obj.has("manifestVersion"))) {
                        return@runCatching parseCloudStreamRepoJson(
                            repoUrl = candidateUrl,
                            obj = obj,
                            customName = customName
                        )
                    }
                }

                // Case 2: JSON Array -> Either Vega manifest.json OR CloudStream plugins.json
                if (payload.startsWith("[")) {
                    val arr = runCatching { JSONArray(payload) }.getOrNull()
                    if (arr != null && arr.length() > 0) {
                        val first = arr.optJSONObject(0)
                        val isCloudStreamPluginList = first != null && (
                            first.has("internalName") ||
                                first.has("tvTypes") ||
                                first.optString("url").endsWith(".cs3", ignoreCase = true)
                            )
                        return@runCatching if (isCloudStreamPluginList) {
                            parseCloudStreamPluginArray(
                                sourceUrl = candidateUrl,
                                repoName = customName.ifBlank { inferRepoNameFromUrl(candidateUrl, ProviderRepositoryType.CLOUDSTREAM) },
                                repoDescription = "CloudStream plugin list",
                                repoIconUrl = "",
                                arr = arr
                            )
                        } else {
                            parseVegaManifestArray(
                                manifestUrl = candidateUrl,
                                arr = arr,
                                customName = customName
                            )
                        }
                    }
                }
            }

            throw (lastError ?: IllegalArgumentException("Could not find a valid Vega manifest.json or CloudStream repo.json at $normalizedUrl"))
        }
    }

    private fun parseCloudStreamRepoJson(
        repoUrl: String,
        obj: JSONObject,
        customName: String
    ): ImportedRepositoryBundle {
        val repoName = customName.trim().ifBlank {
            obj.optString("name").trim().ifBlank {
                inferRepoNameFromUrl(repoUrl, ProviderRepositoryType.CLOUDSTREAM)
            }
        }
        val description = obj.optString("description").trim()
        val iconUrl = obj.optString("iconUrl").trim()
        val pluginListsArr = obj.optJSONArray("pluginLists")
        val pluginUrls = mutableListOf<String>()
        if (pluginListsArr != null) {
            for (i in 0 until pluginListsArr.length()) {
                val u = pluginListsArr.optString(i).trim()
                if (u.isNotBlank()) {
                    pluginUrls.add(resolveRelativeUrl(repoUrl, u))
                }
            }
        }
        if (pluginUrls.isEmpty()) {
            val siblingPlugins = repoUrl.substringBeforeLast('/') + "/plugins.json"
            pluginUrls.add(siblingPlugins)
        }

        val repoId = stableRepoId(ProviderRepositoryType.CLOUDSTREAM, repoUrl)
        val allProviders = mutableListOf<VegaProviderManifestEntry>()

        for (pUrl in pluginUrls) {
            val text = runCatching { fetchText(pUrl) }.getOrNull()?.trim().orEmpty()
            if (text.startsWith("[")) {
                val arr = runCatching { JSONArray(text) }.getOrNull() ?: continue
                val parsed = extractCloudStreamProvidersFromJsonArray(
                    arr = arr,
                    repositoryId = repoId,
                    repositoryName = repoName,
                    sourceUrl = pUrl
                )
                allProviders.addAll(parsed)
            }
        }

        val deduped = allProviders.distinctBy { it.value.lowercase(Locale.US) }
        require(deduped.isNotEmpty()) { "No active CloudStream extensions found in $repoName" }

        val config = UserRepositoryConfig(
            id = repoId,
            name = repoName,
            url = repoUrl,
            type = ProviderRepositoryType.CLOUDSTREAM,
            iconUrl = iconUrl,
            description = description,
            providerCount = deduped.size,
            lastSyncedAtMs = System.currentTimeMillis(),
            enabled = true
        )
        return ImportedRepositoryBundle(
            config = config,
            providers = deduped,
            syncedBaseUrls = emptyMap()
        )
    }

    private fun parseCloudStreamPluginArray(
        sourceUrl: String,
        repoName: String,
        repoDescription: String,
        repoIconUrl: String,
        arr: JSONArray
    ): ImportedRepositoryBundle {
        val repoId = stableRepoId(ProviderRepositoryType.CLOUDSTREAM, sourceUrl)
        val providers = extractCloudStreamProvidersFromJsonArray(
            arr = arr,
            repositoryId = repoId,
            repositoryName = repoName,
            sourceUrl = sourceUrl
        ).distinctBy { it.value.lowercase(Locale.US) }
        require(providers.isNotEmpty()) { "No active CloudStream plugins found at $sourceUrl" }

        val config = UserRepositoryConfig(
            id = repoId,
            name = repoName,
            url = sourceUrl,
            type = ProviderRepositoryType.CLOUDSTREAM,
            iconUrl = repoIconUrl,
            description = repoDescription,
            providerCount = providers.size,
            lastSyncedAtMs = System.currentTimeMillis(),
            enabled = true
        )
        return ImportedRepositoryBundle(
            config = config,
            providers = providers,
            syncedBaseUrls = emptyMap()
        )
    }

    private fun extractCloudStreamProvidersFromJsonArray(
        arr: JSONArray,
        repositoryId: String,
        repositoryName: String,
        sourceUrl: String
    ): List<VegaProviderManifestEntry> {
        val list = mutableListOf<VegaProviderManifestEntry>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val status = item.optInt("status", 1)
            val internalName = item.optString("internalName").trim()
            val displayName = item.optString("name").trim().ifBlank { internalName }
            if (displayName.isBlank()) continue

            val cleanSlug = (internalName.ifBlank { displayName })
                .lowercase(Locale.US)
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
            if (cleanSlug.isBlank()) continue
            val value = if (cleanSlug.startsWith("cs_")) cleanSlug else "cs_$cleanSlug"

            val adapterKey = cloudStreamEngine.resolveAdapterKey(internalName, displayName)
            val version = item.opt("version")?.toString()?.trim().orEmpty().ifBlank { "1" }
            val iconUrl = item.optString("iconUrl").trim().replace("%size%", "128")
            val pluginUrl = resolveRelativeUrl(sourceUrl, item.optString("url").trim())

            val lang = item.optString("language").trim().lowercase(Locale.US)
            val languages = buildList {
                if (lang.isNotBlank()) add(lang)
                val langsArr = item.optJSONArray("languages")
                if (langsArr != null) {
                    for (j in 0 until langsArr.length()) {
                        val l = langsArr.optString(j).trim().lowercase(Locale.US)
                        if (l.isNotBlank()) add(l)
                    }
                }
            }.distinct()

            val tvTypes = buildList {
                val tvArr = item.optJSONArray("tvTypes")
                if (tvArr != null) {
                    for (j in 0 until tvArr.length()) {
                        val t = tvArr.optString(j).trim()
                        if (t.isNotBlank()) add(t)
                    }
                }
            }

            val typeLabel = when {
                languages.any { it == "hi" || it == "hin" || it == "hindi" || it == "in" } -> "india"
                tvTypes.any { it.contains("anime", ignoreCase = true) } -> "anime"
                else -> "global"
            }

            list.add(
                VegaProviderManifestEntry(
                    displayName = displayName,
                    value = value,
                    version = version,
                    icon = iconUrl,
                    type = typeLabel,
                    disabled = (status == 0),
                    hasSettings = true,
                    repositoryId = repositoryId,
                    repositoryName = repositoryName,
                    sourceType = ProviderRepositoryType.CLOUDSTREAM,
                    scriptBaseUrl = sourceUrl.substringBeforeLast('/'),
                    adapterKey = adapterKey,
                    languages = languages,
                    tvTypes = tvTypes,
                    pluginUrl = pluginUrl
                )
            )
        }
        return list
    }

    private fun parseVegaManifestArray(
        manifestUrl: String,
        arr: JSONArray,
        customName: String
    ): ImportedRepositoryBundle {
        val baseDir = manifestUrl.substringBeforeLast('/')
        val repoName = customName.trim().ifBlank {
            inferRepoNameFromUrl(manifestUrl, ProviderRepositoryType.VEGA)
        }
        val repoId = stableRepoId(ProviderRepositoryType.VEGA, manifestUrl)
        val entries = mutableListOf<VegaProviderManifestEntry>()

        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val value = obj.optString("value").trim()
            val displayName = obj.optString("display_name").trim().ifBlank {
                obj.optString("displayName").trim().ifBlank { value }
            }
            if (value.isBlank() || displayName.isBlank()) continue
            val version = obj.optString("version", "1.0").trim().ifBlank { "1.0" }
            val icon = obj.optString("icon").trim()
            val type = obj.optString("type", "global").trim().ifBlank { "global" }
            val disabled = obj.optBoolean("disabled", false)

            entries.add(
                VegaProviderManifestEntry(
                    displayName = displayName,
                    value = value,
                    version = version,
                    icon = icon,
                    type = type,
                    disabled = disabled,
                    hasSettings = true,
                    repositoryId = repoId,
                    repositoryName = repoName,
                    sourceType = ProviderRepositoryType.VEGA,
                    scriptBaseUrl = baseDir,
                    adapterKey = value
                )
            )
        }

        val deduped = entries.distinctBy { it.value.lowercase(Locale.US) }
        require(deduped.isNotEmpty()) { "No valid Vega providers found in manifest at $manifestUrl" }

        // Optional sibling urls.json / update_url.json discovery
        val syncedUrls = mutableMapOf<String, String>()
        for (urlFile in listOf("$baseDir/urls.json", "$baseDir/update_url.json")) {
            val raw = runCatching { fetchText(urlFile) }.getOrNull()?.trim().orEmpty()
            if (raw.startsWith("{")) {
                val json = runCatching { JSONObject(raw) }.getOrNull() ?: continue
                val keys = json.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val directStr = json.optString(key).trim()
                    val nestedUrl = json.optJSONObject(key)?.optString("url")?.trim().orEmpty()
                    val resolved = nestedUrl.ifBlank { directStr }.trimEnd('/')
                    if (resolved.startsWith("http://") || resolved.startsWith("https://")) {
                        syncedUrls[key] = resolved
                    }
                }
                if (syncedUrls.isNotEmpty()) break
            }
        }

        val config = UserRepositoryConfig(
            id = repoId,
            name = repoName,
            url = manifestUrl,
            type = ProviderRepositoryType.VEGA,
            description = "Vega provider manifest (${deduped.size} providers)",
            providerCount = deduped.size,
            lastSyncedAtMs = System.currentTimeMillis(),
            enabled = true
        )
        return ImportedRepositoryBundle(
            config = config,
            providers = deduped,
            syncedBaseUrls = syncedUrls
        )
    }

    private fun fetchText(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json, text/plain, */*")
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                error("HTTP ${resp.code} fetching $url")
            }
            return VegaJsRuntime.readBoundedResponseText(resp.body, VegaJsRuntime.DEFAULT_MAX_RESPONSE_BYTES)
        }
    }

    companion object {

        /**
         * Normalizes user-entered repository URLs or shorthands:
         * - `cloudstreamrepo://...` -> `https://...`
         * - `https://github.com/owner/repo/blob/branch/path` -> `https://raw.githubusercontent.com/owner/repo/branch/path`
         * - `owner/repo` shorthand -> `https://raw.githubusercontent.com/owner/repo/refs/heads/main`
         */
        fun normalizeRepositoryInput(rawInput: String): String {
            var clean = rawInput.trim()
            if (clean.isBlank()) return ""

            if (clean.startsWith("cloudstreamrepo://", ignoreCase = true)) {
                val remainder = clean.substringAfter("://").trimStart('/')
                clean = if (remainder.startsWith("http://", ignoreCase = true) ||
                    remainder.startsWith("https://", ignoreCase = true)
                ) {
                    remainder
                } else {
                    "https://$remainder"
                }
            } else if (clean.startsWith("csrepo://", ignoreCase = true)) {
                val remainder = clean.substringAfter("://").trimStart('/')
                clean = "https://$remainder"
            }

            // GitHub owner/repo shorthand (e.g. "Zenda-Cross/vega-providers")
            val shorthandMatch = Regex("""^([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+)$""").matchEntire(clean)
            if (shorthandMatch != null) {
                val owner = shorthandMatch.groupValues[1]
                val repo = shorthandMatch.groupValues[2]
                return "https://raw.githubusercontent.com/$owner/$repo/refs/heads/main"
            }

            // Convert github.com/.../blob/... to raw.githubusercontent.com
            val blobRegex = Regex("""^https?://(?:www\.)?github\.com/([^/]+)/([^/]+)/blob/(.+)$""", RegexOption.IGNORE_CASE)
            blobRegex.matchEntire(clean)?.let { m ->
                return "https://raw.githubusercontent.com/${m.groupValues[1]}/${m.groupValues[2]}/${m.groupValues[3]}"
            }

            // Convert github.com/owner/repo(/tree/branch) to raw.githubusercontent.com
            val treeRegex = Regex("""^https?://(?:www\.)?github\.com/([^/]+)/([^/]+)/tree/([^/]+)(?:/(.*))?$""", RegexOption.IGNORE_CASE)
            treeRegex.matchEntire(clean)?.let { m ->
                val subPath = m.groupValues[4].trim('/')
                return if (subPath.isNotBlank()) {
                    "https://raw.githubusercontent.com/${m.groupValues[1]}/${m.groupValues[2]}/refs/heads/${m.groupValues[3]}/$subPath"
                } else {
                    "https://raw.githubusercontent.com/${m.groupValues[1]}/${m.groupValues[2]}/refs/heads/${m.groupValues[3]}"
                }
            }

            val repoRootRegex = Regex("""^https?://(?:www\.)?github\.com/([^/]+)/([^/]+)/?$""", RegexOption.IGNORE_CASE)
            repoRootRegex.matchEntire(clean)?.let { m ->
                return "https://raw.githubusercontent.com/${m.groupValues[1]}/${m.groupValues[2].removeSuffix(".git")}/refs/heads/main"
            }

            return clean.trimEnd('/')
        }

        private fun buildCandidateUrls(normalizedUrl: String): List<String> {
            val lower = normalizedUrl.lowercase(Locale.US)
            if (lower.endsWith(".json")) {
                return listOf(normalizedUrl)
            }
            return listOf(
                "$normalizedUrl/manifest.json",
                "$normalizedUrl/repo.json",
                "$normalizedUrl/plugins.json",
                normalizedUrl
            ).distinct()
        }

        private fun resolveRelativeUrl(baseUrl: String, target: String): String {
            val clean = target.trim()
            if (clean.isBlank()) return ""
            if (clean.startsWith("http://") || clean.startsWith("https://")) return clean
            val baseDir = baseUrl.substringBeforeLast('/')
            return "$baseDir/${clean.trimStart('/')}"
        }

        private fun inferRepoNameFromUrl(url: String, type: ProviderRepositoryType): String {
            val segments = url.substringBefore('?')
                .split('/')
                .filter {
                    it.isNotBlank() &&
                        !it.equals("https:", true) &&
                        !it.equals("http:", true) &&
                        !it.equals("raw.githubusercontent.com", true) &&
                        !it.equals("github.com", true) &&
                        !it.equals("refs", true) &&
                        !it.equals("heads", true) &&
                        !it.equals("main", true) &&
                        !it.equals("master", true) &&
                        !it.equals("builds", true) &&
                        !it.equals("dist", true) &&
                        !it.endsWith(".json", true)
                }
            val ownerOrRepo = when {
                segments.size >= 2 -> "${segments[0]}/${segments[1]}"
                segments.size == 1 -> segments[0]
                else -> if (type == ProviderRepositoryType.CLOUDSTREAM) "CloudStream Repository" else "Vega Repository"
            }
            return ownerOrRepo
        }

        fun stableRepoId(type: ProviderRepositoryType, url: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("${type.name}|${url.trim().lowercase(Locale.US)}".toByteArray(Charsets.UTF_8))
            val hex = digest.take(6).joinToString("") { "%02x".format(it) }
            val prefix = if (type == ProviderRepositoryType.CLOUDSTREAM) "repo_cs_" else "repo_vega_"
            return "$prefix$hex"
        }
    }
}
