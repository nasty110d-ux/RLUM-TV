package com.example.vega

import com.example.data.playback.NxshaNetworkConfig
import java.net.URI
import java.util.Locale

/**
 * Per-provider optimization & capability metadata for Castle TV, MovieBox Web,
 * and the full Zenda-Cross Vega ecosystem.
 */
data class VegaProviderProfile(
    val providerId: String,
    val defaultReferer: String = "",
    val defaultOrigin: String = "",
    val fallbackDomains: List<String> = emptyList(),
    val supportsHindi: Boolean = false,
    val supportsMultiRes: Boolean = true,
    val supportsDownloads: Boolean = true,
    val categories: Set<String> = setOf("Movies", "Series"),
    val mayReturnPreviewClips: Boolean = false,
    val extraHeaders: Map<String, String> = emptyMap()
)

object VegaProviderProfileRegistry {

    private val PROFILES: Map<String, VegaProviderProfile> = listOf(
        // Top Hindi + Multi-Res + Fast Stream & Download Providers
        VegaProviderProfile(
            providerId = "castle",
            defaultReferer = "https://api.hlowb.com/",
            defaultOrigin = "https://api.hlowb.com",
            fallbackDomains = listOf(
                "https://api.hlowb.com",
                "https://m.hlowb.com",
                "https://www.hlowb.com",
                "https://api.castletv.net",
                "https://api.castletv.app",
                "https://castletv.app"
            ),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true,
            categories = setOf("Movies", "Series", "Anime"),
            mayReturnPreviewClips = true,
            extraHeaders = mapOf(
                "Accept" to "*/*",
                "Accept-Language" to "en-US,en;q=0.9,hi;q=0.8"
            )
        ),
        VegaProviderProfile(
            providerId = "movieBoxWeb",
            defaultReferer = "https://officialmoviebox.com/",
            defaultOrigin = "https://officialmoviebox.com",
            fallbackDomains = listOf(
                "https://officialmoviebox.com",
                "https://moviebox.pk",
                "https://moviebox.ng",
                "https://moviebox.ph",
                "https://moviebox.id",
                "https://h5-api.aoneroom.com",
                "https://api.aoneroom.com"
            ),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true,
            categories = setOf("Movies", "Series", "Anime"),
            mayReturnPreviewClips = false,
            extraHeaders = mapOf(
                "Accept" to "*/*",
                "Accept-Language" to "en-US,en;q=0.9,hi;q=0.8"
            )
        ),
        VegaProviderProfile(
            providerId = "vega",
            defaultReferer = "https://vegamovies.latino/",
            defaultOrigin = "https://vegamovies.latino",
            fallbackDomains = listOf(
                "https://vegamovies.latino",
                "https://rogmovies.beauty",
                "https://vegamovies.rs",
                "https://vegamovies.ms",
                "https://vegamovies.yt"
            ),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true,
            categories = setOf("Movies", "Series", "Anime")
        ),
        VegaProviderProfile(
            providerId = "hdhub4u",
            defaultReferer = "https://new17.hdhub4u.cl/",
            defaultOrigin = "https://new17.hdhub4u.cl",
            fallbackDomains = listOf(
                "https://new17.hdhub4u.cl",
                "https://hdhub4u.tv",
                "https://hdhub4u.rehab",
                "https://hdhub4u.foo"
            ),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true,
            categories = setOf("Movies", "Series", "Anime")
        ),
        VegaProviderProfile(
            providerId = "4khdhub",
            defaultReferer = "https://4khdhub.one/",
            defaultOrigin = "https://4khdhub.one",
            fallbackDomains = listOf(
                "https://4khdhub.one",
                "https://4khdhub.dad",
                "https://4khdhub.fans"
            ),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true,
            categories = setOf("Movies", "Series")
        ),
        VegaProviderProfile(
            providerId = "mod",
            defaultReferer = "https://moviesmod.free/",
            defaultOrigin = "https://moviesmod.free",
            fallbackDomains = listOf(
                "https://moviesmod.free",
                "https://moviesleech.help",
                "https://moviesmod.plus",
                "https://moviesmod.email",
                "https://moviesmod.zip"
            ),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true,
            categories = setOf("Movies", "Series", "Anime")
        ),
        VegaProviderProfile(
            providerId = "drive",
            defaultReferer = "https://new5.moviesdrive.cyou/",
            defaultOrigin = "https://new5.moviesdrive.cyou",
            fallbackDomains = listOf(
                "https://new5.moviesdrive.cyou",
                "https://moviesdrive.design",
                "https://moviesdrive.cv",
                "https://moviesdrive.ma"
            ),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true,
            categories = setOf("Movies", "Series", "Anime")
        ),
        VegaProviderProfile(
            providerId = "hianime",
            defaultReferer = "https://hianime.to/",
            defaultOrigin = "https://hianime.to",
            fallbackDomains = listOf("https://hianime.to", "https://hianimez.to", "https://aniwatchtv.to"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = false,
            categories = setOf("Anime")
        ),
        VegaProviderProfile(
            providerId = "multi",
            defaultReferer = "https://m1.multimovies.courses/",
            defaultOrigin = "https://m1.multimovies.courses",
            fallbackDomains = listOf(
                "https://m1.multimovies.courses",
                "https://multimovies.lat",
                "https://multimovies.life"
            ),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true,
            categories = setOf("Movies", "Series", "Anime")
        ),
        VegaProviderProfile(
            providerId = "uhd",
            defaultReferer = "https://uhdmovies.ceo/",
            defaultOrigin = "https://uhdmovies.ceo",
            fallbackDomains = listOf(
                "https://uhdmovies.ceo",
                "https://uhdmovies.bet",
                "https://uhdmovies.fans"
            ),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true,
            categories = setOf("Movies", "Series")
        ),
        VegaProviderProfile(
            providerId = "1cinevood",
            defaultReferer = "https://new3.cinevood.plus/",
            defaultOrigin = "https://new3.cinevood.plus",
            fallbackDomains = listOf(
                "https://new3.cinevood.plus",
                "https://1cinevood.site"
            ),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true,
            categories = setOf("Movies", "Series")
        ),
        VegaProviderProfile(
            providerId = "extraflix",
            defaultReferer = "https://e14.extraflix.mobi/",
            defaultOrigin = "https://e14.extraflix.mobi",
            fallbackDomains = listOf(
                "https://e14.extraflix.mobi",
                "https://extraflix.mobi"
            ),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true,
            categories = setOf("Movies", "Series")
        ),
        VegaProviderProfile(
            providerId = "autoEmbed",
            defaultReferer = "https://autoembed.cc/",
            defaultOrigin = "https://autoembed.cc",
            fallbackDomains = listOf("https://autoembed.cc"),
            supportsHindi = false,
            supportsMultiRes = true,
            supportsDownloads = false,
            categories = setOf("Movies", "Series", "Anime")
        ),
        VegaProviderProfile(
            providerId = "internetArchive",
            defaultReferer = "https://archive.org/",
            defaultOrigin = "https://archive.org",
            fallbackDomains = listOf("https://archive.org"),
            supportsHindi = false,
            supportsMultiRes = true,
            supportsDownloads = true,
            categories = setOf("Movies", "Series")
        ),
        VegaProviderProfile(
            providerId = "lux",
            defaultReferer = "https://rogmovies.beauty/",
            defaultOrigin = "https://rogmovies.beauty",
            fallbackDomains = listOf("https://rogmovies.beauty", "https://cinemaluxe.store", "https://cinemaluxe.dad"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "luxMovies",
            defaultReferer = "https://rogmovies.beauty/",
            defaultOrigin = "https://rogmovies.beauty",
            fallbackDomains = listOf("https://rogmovies.beauty", "https://cinemaluxe.store", "https://cinemaluxe.dad"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "cinemaLuxe",
            defaultReferer = "https://rogmovies.beauty/",
            defaultOrigin = "https://rogmovies.beauty",
            fallbackDomains = listOf("https://rogmovies.beauty", "https://cinemaluxe.store", "https://cinemaluxe.dad"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "kat",
            defaultReferer = "https://new.katmoviehd.top/",
            defaultOrigin = "https://new.katmoviehd.top",
            fallbackDomains = listOf("https://new.katmoviehd.top", "https://katmoviehd.rodeo", "https://katmoviehd.nl"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "katmovies",
            defaultReferer = "https://new.katmoviehd.top/",
            defaultOrigin = "https://new.katmoviehd.top",
            fallbackDomains = listOf("https://new.katmoviehd.top", "https://katmoviehd.rodeo", "https://katmoviehd.nl"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "topmovies",
            defaultReferer = "https://moviesleech.help/",
            defaultOrigin = "https://moviesleech.help",
            fallbackDomains = listOf("https://moviesleech.help", "https://topmovies.bet", "https://topmovies.autos"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "filmyfly",
            defaultReferer = "https://filmyfly.deals/",
            defaultOrigin = "https://filmyfly.deals",
            fallbackDomains = listOf("https://filmyfly.deals", "https://filmyfly.earth", "https://filmyfly.care"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "movies4u",
            defaultReferer = "https://movies4u.tc/",
            defaultOrigin = "https://movies4u.tc",
            fallbackDomains = listOf("https://movies4u.tc", "https://movies4u.vip", "https://movies4u.bids"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "zeefliz",
            defaultReferer = "https://zeefliz.life/",
            defaultOrigin = "https://zeefliz.life",
            fallbackDomains = listOf("https://zeefliz.life", "https://zeefliz.store", "https://zeefliz.dad"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "world4u",
            defaultReferer = "https://world4ufree.men/",
            defaultOrigin = "https://world4ufree.men",
            fallbackDomains = listOf("https://world4ufree.men", "https://world4ufree.ist", "https://world4ufree.boutique"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "gokuHD",
            defaultReferer = "https://gokuhd.my/",
            defaultOrigin = "https://gokuhd.my",
            fallbackDomains = listOf("https://gokuhd.my"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "cinefreak",
            defaultReferer = "https://cinefreak.net/",
            defaultOrigin = "https://cinefreak.net",
            fallbackDomains = listOf("https://cinefreak.net"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "movielinkdb",
            defaultReferer = "https://movielinkbd.to/",
            defaultOrigin = "https://movielinkbd.to",
            fallbackDomains = listOf("https://movielinkbd.to", "https://cinefreak.net"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "animesalt",
            defaultReferer = "https://animesalt.in/",
            defaultOrigin = "https://animesalt.in",
            fallbackDomains = listOf("https://animesalt.in"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true,
            categories = setOf("Anime", "Series")
        ),
        VegaProviderProfile(
            providerId = "animeworld",
            defaultReferer = "https://watchanimeworld.one/",
            defaultOrigin = "https://watchanimeworld.one",
            fallbackDomains = listOf("https://watchanimeworld.one"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true,
            categories = setOf("Anime", "Series")
        ),
        VegaProviderProfile(
            providerId = "anikoto",
            defaultReferer = "https://anikototv.bz/",
            defaultOrigin = "https://anikototv.bz",
            fallbackDomains = listOf("https://anikototv.bz"),
            supportsHindi = false,
            supportsMultiRes = true,
            supportsDownloads = true,
            categories = setOf("Anime")
        ),
        VegaProviderProfile(
            providerId = "kickAssAnime",
            defaultReferer = "https://kaa.lt/",
            defaultOrigin = "https://kaa.lt",
            fallbackDomains = listOf("https://kaa.lt"),
            supportsHindi = false,
            supportsMultiRes = true,
            supportsDownloads = true,
            categories = setOf("Anime")
        ),
        VegaProviderProfile(
            providerId = "kartoons",
            defaultReferer = "https://api.kartoons.fun/",
            defaultOrigin = "https://api.kartoons.fun",
            fallbackDomains = listOf("https://api.kartoons.fun"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true,
            categories = setOf("Anime", "Series")
        ),
        VegaProviderProfile(
            providerId = "dramacool",
            defaultReferer = "https://asianc.id/",
            defaultOrigin = "https://asianc.id",
            fallbackDomains = listOf("https://asianc.id"),
            supportsHindi = false,
            supportsMultiRes = true,
            supportsDownloads = true,
            categories = setOf("Series")
        ),
        VegaProviderProfile(
            providerId = "animeetsu",
            defaultReferer = "https://animetsu.cc/",
            defaultOrigin = "https://animetsu.cc",
            fallbackDomains = listOf("https://animetsu.cc", "https://animetsu.to"),
            supportsHindi = false,
            supportsMultiRes = true,
            supportsDownloads = true,
            categories = setOf("Anime")
        ),
        VegaProviderProfile(
            providerId = "tokyoInsider",
            defaultReferer = "https://www.tokyoinsider.com/",
            defaultOrigin = "https://www.tokyoinsider.com",
            fallbackDomains = listOf("https://www.tokyoinsider.com"),
            supportsHindi = false,
            supportsMultiRes = true,
            supportsDownloads = true,
            categories = setOf("Anime")
        ),
        VegaProviderProfile(
            providerId = "kisskh",
            defaultReferer = "https://kisskh.do/",
            defaultOrigin = "https://kisskh.do",
            fallbackDomains = listOf("https://kisskh.do", "https://kisskh.co", "https://kisskh.la", "https://kisskh.ovh"),
            supportsHindi = false,
            supportsMultiRes = true,
            supportsDownloads = false,
            categories = setOf("Series", "Anime")
        ),
        VegaProviderProfile(
            providerId = "flixhq",
            defaultReferer = "https://flixhq.to/",
            defaultOrigin = "https://flixhq.to",
            fallbackDomains = listOf("https://flixhq.to", "https://flixhq.ws", "https://flixhq.click"),
            supportsHindi = false,
            supportsMultiRes = true,
            supportsDownloads = true,
            categories = setOf("Movies", "Series")
        ),
        VegaProviderProfile(
            providerId = "showbox",
            defaultReferer = "https://www.showbox.media/",
            defaultOrigin = "https://www.showbox.media",
            fallbackDomains = listOf("https://www.showbox.media", "https://febbox.com"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true,
            categories = setOf("Movies", "Series")
        ),
        VegaProviderProfile(
            providerId = "eonMovies",
            defaultReferer = "https://new4.eonmovies.click/",
            defaultOrigin = "https://new4.eonmovies.click",
            fallbackDomains = listOf("https://new4.eonmovies.click", "https://eonmovies.com", "https://eonmovies.vip"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "moviezwap",
            defaultReferer = "https://www.moviezwap.boo/",
            defaultOrigin = "https://www.moviezwap.boo",
            fallbackDomains = listOf("https://www.moviezwap.boo", "https://www.moviezwap.pink", "https://www.moviezwap.guru"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "Joya9tv",
            defaultReferer = "https://joya9tv1.com/",
            defaultOrigin = "https://joya9tv1.com",
            fallbackDomains = listOf("https://joya9tv1.com", "https://joya9tv.com", "https://joya9tv.net"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "protonMovies",
            defaultReferer = "https://m2.protonmovies.Space/",
            defaultOrigin = "https://m2.protonmovies.Space",
            fallbackDomains = listOf("https://m2.protonmovies.Space", "https://protonmovies.top", "https://protonmovies.pics"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "guardahd",
            defaultReferer = "https://guardahd.stream/",
            defaultOrigin = "https://guardahd.stream",
            fallbackDomains = listOf("https://guardahd.stream", "https://guardahd.click"),
            supportsHindi = false,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "ridomovies",
            defaultReferer = "https://ridomovies.tv/",
            defaultOrigin = "https://ridomovies.tv",
            fallbackDomains = listOf("https://ridomovies.tv", "https://ridomovies.cc"),
            supportsHindi = false,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "ringz",
            defaultReferer = "https://ringz.tv/",
            defaultOrigin = "https://ringz.tv",
            fallbackDomains = listOf("https://ringz.tv", "https://ringz.app"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "123Movies",
            defaultReferer = "https://123moviesfree.net/",
            defaultOrigin = "https://123moviesfree.net",
            fallbackDomains = listOf("https://123moviesfree.net", "https://123moviesfree.sc"),
            supportsHindi = false,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "primewire",
            defaultReferer = "https://primewire.pw/",
            defaultOrigin = "https://primewire.pw",
            fallbackDomains = listOf("https://primewire.pw", "https://www.primewire.tf", "https://www.primewire.mov"),
            supportsHindi = false,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "kmMovies",
            defaultReferer = "https://my.kmmovies.best/",
            defaultOrigin = "https://my.kmmovies.best",
            fallbackDomains = listOf("https://my.kmmovies.best", "https://kmmovies.store", "https://kmmovies.lol"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "ogomovies",
            defaultReferer = "https://ogomovies.dad/",
            defaultOrigin = "https://ogomovies.dad",
            fallbackDomains = listOf("https://ogomovies.dad", "https://ogomovies.pics"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "skyMovieHD",
            defaultReferer = "https://new6.skymovieshd.clinic/",
            defaultOrigin = "https://new6.skymovieshd.clinic",
            fallbackDomains = listOf("https://new6.skymovieshd.clinic"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "katMovieFix",
            defaultReferer = "https://katmoviefix.study/",
            defaultOrigin = "https://katmoviefix.study",
            fallbackDomains = listOf("https://katmoviefix.study"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "rareanimes",
            defaultReferer = "https://www.rareanimes.foo/",
            defaultOrigin = "https://www.rareanimes.foo",
            fallbackDomains = listOf("https://www.rareanimes.foo"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true,
            categories = setOf("Anime")
        ),
        VegaProviderProfile(
            providerId = "filmyfly",
            defaultReferer = "https://www.filmyfly.Deferred.com/",
            defaultOrigin = "https://www.filmyfly.Deferred.com",
            fallbackDomains = listOf("https://www.filmyfly.Deferred.com", "https://filmyfly.durban", "https://filmyfly.vet"),
            supportsHindi = true,
            supportsMultiRes = true,
            supportsDownloads = true
        ),
        VegaProviderProfile(
            providerId = "hianime",
            defaultReferer = "https://hianime.to/",
            defaultOrigin = "https://hianime.to",
            fallbackDomains = listOf("https://hianime.to", "https://hianime.nz", "https://hianime.sx"),
            supportsHindi = false,
            supportsMultiRes = true,
            supportsDownloads = true,
            categories = setOf("Anime")
        )
    ).associateBy { it.providerId.lowercase(Locale.US) }

    private val sharedAdapterResolver = CloudStreamSafeAdapterEngine()

    fun profileFor(providerId: String): VegaProviderProfile {
        val clean = VegaProviderIds.extractVegaValue(providerId).trim().removePrefix("cs_")
        val lower = clean.lowercase(Locale.US)
        PROFILES[lower]?.let { return it }
        val canonicalKey = sharedAdapterResolver.resolveAdapterKey(clean, clean)
        PROFILES[canonicalKey.lowercase(Locale.US)]?.let { return it }
        val inferredHindi = lower.contains("hindi") || lower.contains("bolly") ||
            lower.contains("hub") || lower.contains("filmy") || lower.contains("vega") ||
            lower.contains("movie") || lower.contains("lux") || lower.contains("kat") ||
            lower.contains("des") || lower.contains("vood") || lower.contains("flix") ||
            lower.contains("cnc") || lower.contains("drive") || lower.contains("mod")
        val inferredStreamOnly = clean in VegaProviderRepository.STREAM_ONLY_PROVIDERS ||
            canonicalKey in VegaProviderRepository.STREAM_ONLY_PROVIDERS
        val defaultUrl = VegaProviderRepository.DEFAULT_PROVIDER_BASE_URLS[clean]
            ?: VegaProviderRepository.DEFAULT_PROVIDER_BASE_URLS[canonicalKey]
            ?: ""
        return VegaProviderProfile(
            providerId = clean,
            defaultReferer = if (defaultUrl.isNotBlank()) "${defaultUrl.trimEnd('/')}/" else "",
            defaultOrigin = defaultUrl.trimEnd('/'),
            fallbackDomains = if (defaultUrl.isNotBlank()) listOf(defaultUrl.trimEnd('/')) else emptyList(),
            supportsHindi = inferredHindi,
            supportsMultiRes = true,
            supportsDownloads = !inferredStreamOnly,
            categories = if (clean in VegaProviderRepository.ANIME_ONLY_PROVIDERS) {
                setOf("Anime")
            } else {
                setOf("Movies", "Series")
            }
        )
    }

    /**
     * Enriches stream or download HTTP headers with provider-aware Referer, Origin,
     * and browser User-Agent without overwriting explicit headers returned by the JS module.
     */
    fun mergeProviderHeaders(
        providerId: String,
        streamUrl: String,
        existingHeaders: Map<String, String> = emptyMap()
    ): Map<String, String> {
        val profile = profileFor(providerId)
        val merged = linkedMapOf<String, String>()
        existingHeaders.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) merged[k.trim()] = v.trim()
        }
        fun hasKey(name: String): Boolean = merged.keys.any { it.equals(name, ignoreCase = true) }

        if (!hasKey("User-Agent")) {
            merged["User-Agent"] = NxshaNetworkConfig.DEFAULT_USER_AGENT
        }
        if (!hasKey("Accept")) {
            merged["Accept"] = "*/*"
        }
        profile.extraHeaders.forEach { (k, v) ->
            if (!hasKey(k)) merged[k] = v
        }

        val lowerUrl = streamUrl.lowercase(Locale.US)
        val isDirectOpenCdn = lowerUrl.contains("pixeldrain") ||
            lowerUrl.contains("gofile.io") ||
            lowerUrl.contains("workers.dev") ||
            lowerUrl.contains("r2.dev") ||
            lowerUrl.contains("r2.cloudflarestorage") ||
            lowerUrl.contains("fsl") ||
            lowerUrl.contains("fastdl") ||
            lowerUrl.contains("gpdl") ||
            lowerUrl.contains("hubcdn") ||
            lowerUrl.contains("hubcloud") ||
            lowerUrl.contains("hubdrive") ||
            lowerUrl.contains("gdflix") ||
            lowerUrl.contains("b-cdn") ||
            lowerUrl.contains("bunny") ||
            lowerUrl.contains("akamaized") ||
            lowerUrl.contains("archive.org") ||
            lowerUrl.contains("googleapis.com")

        if (!isDirectOpenCdn) {
            val isMovieBoxHost = lowerUrl.contains("moviebox") ||
                lowerUrl.contains("mbcdn") ||
                lowerUrl.contains("aoneroom") ||
                lowerUrl.contains("hakunaymatata") ||
                lowerUrl.contains("loklok") ||
                lowerUrl.contains("vidbox")
            val isCastleHost = lowerUrl.contains("hlowb") || lowerUrl.contains("castle")
            if (!hasKey("Referer")) {
                val inferredReferer = when {
                    isMovieBoxHost -> "https://officialmoviebox.com/"
                    isCastleHost -> "https://api.hlowb.com/"
                    profile.defaultReferer.isNotBlank() -> profile.defaultReferer
                    else -> originFromUrl(streamUrl)?.let { "$it/" }.orEmpty()
                }
                if (inferredReferer.isNotBlank()) {
                    merged["Referer"] = inferredReferer
                }
            }
            if (!hasKey("Origin") && (isMovieBoxHost || isCastleHost || profile.providerId in setOf("castle", "movieBoxWeb", "hianime"))) {
                val inferredOrigin = when {
                    isMovieBoxHost -> "https://officialmoviebox.com"
                    isCastleHost -> "https://api.hlowb.com"
                    profile.defaultOrigin.isNotBlank() -> profile.defaultOrigin
                    else -> originFromUrl(streamUrl).orEmpty()
                }
                if (inferredOrigin.isNotBlank()) {
                    merged["Origin"] = inferredOrigin
                }
            }
        }
        return merged
    }

    private fun originFromUrl(url: String): String? = runCatching {
        val uri = URI(url)
        val scheme = uri.scheme?.takeIf { it.isNotBlank() } ?: return null
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        val port = if (uri.port > 0 && uri.port != 80 && uri.port != 443) ":${uri.port}" else ""
        "$scheme://$host$port"
    }.getOrNull()

    /**
     * Detects preview, teaser, sample, trailer, or VIP 10-minute trial clip URLs/labels
     * so full-length movie streams are always ranked ahead of short previews.
     */
    fun isLikelyPreviewOrTrailerStream(stream: VegaStream): Boolean {
        val combined = "${stream.server} ${stream.releaseTitle} ${stream.link}".lowercase(Locale.US)
        return Regex(
            """\b(preview|trailer|teaser|promo|sample|vip[\s_\-]*preview|trial[\s_\-]*clip|free[\s_\-]*preview|10\s*min|short[\s_\-]*clip)\b"""
        ).containsMatchIn(combined) ||
            combined.contains("/preview/") ||
            combined.contains("preview=1") ||
            combined.contains("is_preview=1") ||
            combined.contains("try_watch=1")
    }

    /**
     * Sums `#EXTINF:<seconds>,` durations from an HLS media playlist to verify whether
     * the stream is a full-length movie or a short (~10-minute) preview clip.
     * Returns `null` for master playlists or unparseable text.
     */
    fun estimateHlsDurationSeconds(playlistText: String): Double? {
        if (!playlistText.contains("#EXTINF", ignoreCase = true)) return null
        var totalSeconds = 0.0
        var segmentCount = 0
        val regex = Regex("""#EXTINF:\s*([0-9]+(?:\.[0-9]+)?)""", RegexOption.IGNORE_CASE)
        regex.findAll(playlistText).forEach { match ->
            val sec = match.groupValues.getOrNull(1)?.toDoubleOrNull()
            if (sec != null && sec > 0.0 && sec < 600.0) {
                totalSeconds += sec
                segmentCount++
            }
        }
        return if (segmentCount > 0) totalSeconds else null
    }

    /**
     * Returns TRUE when a full-length movie stream reports an abnormally short duration
     * (e.g., Castle TV 10-minute preview cap ~540–660 seconds on a 90–180 min movie).
     */
    fun isTruncatedMoviePreviewDuration(
        actualDurationMs: Long,
        expectedRuntimeMinutes: Int?,
        isSeriesEpisode: Boolean,
        providerId: String = ""
    ): Boolean {
        if (isSeriesEpisode || actualDurationMs <= 0L) return false
        val actualMinutes = actualDurationMs / 60_000.0
        val cleanProv = VegaProviderIds.extractVegaValue(providerId).lowercase(Locale.US)
        val isPreviewProneProvider = cleanProv == "castle" || cleanProv.contains("castle")
        if (expectedRuntimeMinutes != null && expectedRuntimeMinutes >= 60) {
            // Movie expected >= 60m, yet stream is <= 18m (and >= 2m so we don't confuse live/unset)
            return actualMinutes in 2.0..18.0 && actualMinutes < (expectedRuntimeMinutes * 0.30)
        }
        // Even if runtime metadata is missing, a ~5-13 min cap on a movie from Castle TV is a preview clip
        return isPreviewProneProvider && actualMinutes in 4.0..13.5
    }

    /**
     * Composite 0–1000 provider ranking score weighting:
     * - Live Working Status & Fast Streaming Latency (up to 580 pts)
     * - Hindi / Dual-Audio Track Support (up to 160 pts)
     * - Multi-Resolution Support 480p/720p/1080p/4K (up to 120 pts)
     * - Direct Downloading Reliability (up to 140 pts)
     */
    fun computeCompositeScore(
        providerId: String,
        compatibility: VegaProviderCompatibility,
        isCoolingDown: Boolean = false
    ): Int {
        if (isCoolingDown ||
            compatibility.level == VegaCompatibilityLevel.UNAVAILABLE ||
            compatibility.level == VegaCompatibilityLevel.DISABLED_UPSTREAM
        ) {
            return 0
        }
        val profile = profileFor(providerId)
        val statusPts = when (compatibility.level) {
            VegaCompatibilityLevel.WORKING -> 400
            VegaCompatibilityLevel.STREAMING_ONLY -> 315
            VegaCompatibilityLevel.UNCHECKED -> 185
            VegaCompatibilityLevel.LIMITED -> 90
            VegaCompatibilityLevel.UNAVAILABLE, VegaCompatibilityLevel.DISABLED_UPSTREAM -> 0
        }
        val latencyPts = when {
            compatibility.latencyMs <= 0L -> if (compatibility.level == VegaCompatibilityLevel.WORKING) 90 else 40
            compatibility.latencyMs <= 450L -> 180
            compatibility.latencyMs <= 900L -> 150
            compatibility.latencyMs <= 1_600L -> 115
            compatibility.latencyMs <= 3_000L -> 75
            compatibility.latencyMs <= 5_500L -> 40
            else -> 15
        }
        val hasHindi = compatibility.supportsHindi || profile.supportsHindi
        val hasMultiRes = compatibility.supportsMultiRes || profile.supportsMultiRes
        val hasDownloads = compatibility.supportsDownloads && profile.supportsDownloads &&
            compatibility.level != VegaCompatibilityLevel.STREAMING_ONLY

        val hindiPts = if (hasHindi) 160 else 0
        val multiResPts = if (hasMultiRes) 120 else 0
        val downloadPts = if (hasDownloads) 140 else 0
        val resultsBonus = (compatibility.probeResultCount.coerceIn(0, 10)) * 2

        return (statusPts + latencyPts + hindiPts + multiResPts + downloadPts + resultsBonus)
            .coerceIn(0, 1000)
    }
}
