package com.example

import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageData
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SearchResponseList
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newSearchResponseList
import com.lagradost.cloudstream3.newSubtitleFile
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URI
import java.net.URLEncoder

class ExampleProvider : MainAPI() {
    override var mainUrl = "https://movielinkbd.com/"
    override var name = "MovieLinkBD"
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries, TvType.AsianDrama, TvType.Anime)
    override var lang = "en"
    override val hasMainPage = true
    override val mainPage = listOf(
        MainPageData("Recently Updated", "/"),
        MainPageData("Movies", "/type/movies"),
        MainPageData("Series", "/type/series"),
    )

    @Volatile private var cachedCatalog: String? = null
    @Volatile private var catalogCheckedAt = 0L

    private fun headers(referer: String? = null): Map<String, String> = buildMap {
        put("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36")
        put("Accept-Language", "en-US,en;q=0.9")
        if (!referer.isNullOrBlank()) put("Referer", referer)
    }

    private suspend fun fetchDocument(url: String, referer: String? = null): Document {
        val response = app.get(url, headers = headers(referer))
        return Jsoup.parse(response.text, response.url)
    }

    private suspend fun catalog(): String {
        val now = System.currentTimeMillis()
        cachedCatalog?.takeIf { now - catalogCheckedAt < 30 * 60 * 1000L }?.let { return it }

        val configured = mainUrl.trimEnd('/') + "/"
        val configuredHost = runCatching { URI(configured).host?.lowercase() }.getOrNull()
        if (configuredHost != null && configuredHost != "movielinkbd.com" && configuredHost != "www.movielinkbd.com") {
            MovieLinkParser.origin(configured)?.let { return cacheCatalog(it) }
        }

        val guide = runCatching { fetchDocument(configured) }.getOrNull()
        guide?.let(MovieLinkParser::guideCatalog)?.let { return cacheCatalog(it) }

        val fallback = "https://movielinkbd.cx/"
        val fallbackDocument = runCatching { fetchDocument(fallback) }.getOrNull()
        val redirected = fallbackDocument?.let(MovieLinkParser::canonical)?.let(MovieLinkParser::origin)
        return cacheCatalog(redirected ?: fallback.trimEnd('/'))
    }

    private fun cacheCatalog(url: String): String {
        cachedCatalog = url.trimEnd('/')
        catalogCheckedAt = System.currentTimeMillis()
        return cachedCatalog!!
    }

    private fun pageUrl(base: String, path: String, page: Int): String = if (page <= 1) {
        base + path
    } else {
        base + path.trimEnd('/') + "/page/$page"
    }

    private fun type(url: String, category: String? = null): TvType = when (MovieLinkParser.contentCategory(url)) {
        "anime" -> TvType.Anime
        "drama" -> TvType.AsianDrama
        "series" -> TvType.TvSeries
        "movie" -> if (category.equals("series", true)) TvType.TvSeries else TvType.Movie
        else -> if (category.equals("series", true)) TvType.TvSeries else TvType.Movie
    }

    private fun searchResponse(card: MovieLinkParser.Card): SearchResponse {
        val type = type(card.url, card.category)
        return if (type == TvType.Movie) {
            newMovieSearchResponse(card.title, card.url, type, fix = false) {
                posterUrl = card.poster
                year = card.year
            }
        } else {
            newTvSeriesSearchResponse(card.title, card.url, type, fix = false) {
                posterUrl = card.poster
                year = card.year
            }
        }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val base = catalog()
        val document = fetchDocument(pageUrl(base, request.data, page), "$base/")
        val items = MovieLinkParser.cards(document).map(::searchResponse)
        return newHomePageResponse(request, items, MovieLinkParser.hasNext(document, page))
    }

    override suspend fun search(query: String): List<SearchResponse> = search(query, 1).items

    override suspend fun search(query: String, page: Int): SearchResponseList {
        if (query.isBlank()) return newSearchResponseList(emptyList(), false)
        val base = catalog()
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "$base/search?q=$encoded" + if (page > 1) "&page=$page" else ""
        val document = fetchDocument(url, "$base/")
        val items = MovieLinkParser.cards(document).map(::searchResponse)
        return newSearchResponseList(items, MovieLinkParser.hasNext(document, page))
    }

    private suspend fun detailDocument(url: String): Document {
        val base = catalog()
        val initial = MovieLinkParser.absolute(base, url) ?: url
        val document = runCatching { fetchDocument(initial, "$base/") }.getOrNull()
        if (document != null && MovieLinkParser.detailTitle(document) != null) return document

        val path = MovieLinkParser.stablePath(url)
        if (path != null) {
            cachedCatalog = null
            val fresh = catalog()
            val retry = MovieLinkParser.absolute(fresh, path)
            if (retry != null && retry != initial) return fetchDocument(retry, "$fresh/")
        }
        return document ?: throw IllegalStateException("MovieLinkBD detail page is unavailable")
    }

    override suspend fun load(url: String): LoadResponse? {
        val document = detailDocument(url)
        val title = MovieLinkParser.detailTitle(document) ?: return null
        val displayTitle = MovieLinkParser.displayTitle(title)
        val canonical = MovieLinkParser.canonical(document) ?: url
        val data = MovieLinkParser.stablePath(canonical) ?: MovieLinkParser.stablePath(url) ?: url
        val poster = MovieLinkParser.poster(document)
        val plot = MovieLinkParser.plot(document)
        val year = MovieLinkParser.year(title) ?: MovieLinkParser.year(document.title())
        val htmlEpisodes = MovieLinkParser.htmlEpisodes(document)
        var type = type(url)
        if (type == TvType.Movie && (htmlEpisodes.isNotEmpty() || MovieLinkParser.detailSeason(document) != null)) type = TvType.TvSeries

        if (type == TvType.Movie) {
            return newMovieLoadResponse(displayTitle, canonical, type, data) {
                this.posterUrl = poster
                this.plot = plot
                this.year = year
            }
        }

        val playerUrl = MovieLinkParser.playerUrl(document)
        val player = playerUrl?.let { runCatching { fetchPlayer(it, canonical) }.getOrNull() }
        val season = MovieLinkParser.detailSeason(document) ?: player?.episodes?.firstNotNullOfOrNull { it.season } ?: 1
        val playerEpisodes = player?.episodes.orEmpty().filter { it.number > 0 }.map { episode ->
            newEpisode("$data#episode=${episode.number}", initializer = {
                this.name = episode.label ?: "Episode ${episode.number}"
                this.season = episode.season ?: season
                this.episode = episode.number
            }, fix = false)
        }
        val playerNumbers = playerEpisodes.mapNotNull { it.episode }.toSet()
        val downloadEpisodes = htmlEpisodes.filterNot { it in playerNumbers }.map { number ->
            newEpisode("$data#episode=$number", initializer = {
                this.name = "Episode $number"
                this.season = season
                this.episode = number
            }, fix = false)
        }
        val combined = if (playerEpisodes.isEmpty() && downloadEpisodes.isEmpty() && MovieLinkParser.hasCombined(document, player)) {
            listOf(newEpisode("$data#combined=1", initializer = {
                this.name = "All Episodes (Combined)"
                this.season = season
                this.episode = 1
            }, fix = false))
        } else emptyList()
        val episodes = (playerEpisodes + downloadEpisodes + combined).distinctBy { it.season to it.episode }
            .sortedWith(compareBy<Episode> { it.season ?: 0 }.thenBy { it.episode ?: 0 })

        return newTvSeriesLoadResponse(displayTitle, canonical, type, episodes) {
            this.posterUrl = poster
            this.plot = plot
            this.year = year
        }
    }

    private suspend fun fetchPlayer(url: String, referer: String): MovieLinkParser.Player? {
        val response = app.get(url, headers = headers(referer))
        return MovieLinkParser.player(response.text)
    }

    private data class FslPage(val url: String, val referer: String, val depth: Int, val quality: Int? = null)
    private data class FslLink(val url: String, val quality: Int?, val best: Boolean = false)

    private suspend fun resolveFsl(initial: String, referer: String, initialDocument: Document? = null): FslLink? {
        val pending = java.util.ArrayDeque<FslPage>()
        val visited = mutableSetOf<String>()
        pending.add(FslPage(initial, referer, 0))
        while (pending.isNotEmpty()) {
            val page = pending.removeFirst()
            if (page.depth > 5 || !visited.add(page.url)) continue
            val document = if (page.depth == 0 && initialDocument != null) initialDocument
                else runCatching { fetchDocument(page.url, page.referer) }.getOrNull() ?: continue
            val quality = page.quality ?: MovieLinkParser.fslPageQuality(document)
            for (target in MovieLinkParser.fslTargets(document)) {
                if (target.direct) return FslLink(target.url, quality)
                if (page.depth < 5 && target.url !in visited) pending.add(FslPage(target.url, page.url, page.depth + 1, quality))
            }
        }
        return null
    }

    private suspend fun emitFsl(link: FslLink, referer: String, callback: (ExtractorLink) -> Unit) {
        callback(newExtractorLink(name, MovieLinkParser.fslName(link.quality, link.best), link.url, ExtractorLinkType.VIDEO) {
            this.referer = referer
            this.quality = MovieLinkParser.fslUiQuality(link.quality)
            this.headers = headers()
        })
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        val fragment = data.substringAfter('#', "")
        val requestedEpisode = fragment.split('&').firstOrNull { it.startsWith("episode=") }?.substringAfter('=')?.toIntOrNull()
        val combined = fragment.split('&').contains("combined=1")
        val target = data.substringBefore('#')
        val base = catalog()
        val detailUrl = MovieLinkParser.absolute(base, target) ?: return false
        val isPlayer = target.contains("/p/")
        val isFile = target.contains("/file/")
        val detail = if (isPlayer || isFile) null else runCatching { detailDocument(detailUrl) }.getOrNull()
        val referer = MovieLinkParser.origin(detailUrl) ?: base
        var found = false

        if (isFile) {
            val document = runCatching { fetchDocument(detailUrl, "$referer/") }.getOrNull() ?: return false
            val direct = resolveFsl(detailUrl, "$referer/", document) ?: return false
            emitFsl(direct, referer, callback)
            return true
        }

        val downloads = detail?.let { MovieLinkParser.downloadsFor(it, if (combined) null else requestedEpisode) }.orEmpty()
        val emitted = mutableSetOf<String>()
        val fslLinks = mutableListOf<FslLink>()
        for (quality in MovieLinkParser.fslQualityOrder + MovieLinkParser.bestQuality) {
            for (download in downloads.filter { it.quality == quality }) {
                val direct = resolveFsl(download.url, detailUrl) ?: continue
                val best = quality == MovieLinkParser.bestQuality
                val link = FslLink(direct.url, if (best) direct.quality else quality, best)
                if (fslLinks.none { it.url == link.url }) fslLinks.add(link)
                if (!best) break
            }
        }
        fslLinks.sortedWith(compareBy<FslLink> { MovieLinkParser.fslPriority(it.quality) }.thenBy { if (it.best) 1 else 0 }).forEach { link ->
            if (emitted.add(link.url)) {
                emitFsl(link, referer, callback)
                found = true
            }
        }

        val playerUrl = if (isPlayer) detailUrl else detail?.let(MovieLinkParser::playerUrl)
        val player = playerUrl?.let { runCatching { fetchPlayer(it, detailUrl) }.getOrNull() } ?: return found
        val selected = when {
            combined -> player.episodes.firstOrNull { it.number == 0 } ?: player.episodes.firstOrNull { it.number == player.startEpisode }
            requestedEpisode != null -> player.episodes.firstOrNull { it.number == requestedEpisode }
            else -> player.episodes.firstOrNull { it.number == player.startEpisode } ?: player.episodes.firstOrNull()
        }
        val useRoot = combined || requestedEpisode == null || requestedEpisode == player.startEpisode || player.episodes.isEmpty() && requestedEpisode == 1
        val master = (selected?.master ?: player.master.takeIf { useRoot })?.let { MovieLinkParser.absolute(playerUrl, it) }
        val mp4 = (selected?.mp4 ?: player.mp4.takeIf { useRoot })?.let { MovieLinkParser.absolute(playerUrl, it) }
        val playerReferer = MovieLinkParser.origin(playerUrl) ?: base

        if (!mp4.isNullOrBlank()) {
            if (MovieLinkParser.isFslMedia(mp4)) {
                if (emitted.add(mp4)) {
                    callback(newExtractorLink(name, "FSL Player", mp4, ExtractorLinkType.VIDEO) {
                        this.referer = playerReferer
                        this.quality = Qualities.Unknown.value
                        this.headers = headers()
                    })
                    found = true
                }
            } else {
                callback(newExtractorLink(name, "$name MP4", mp4, ExtractorLinkType.VIDEO) {
                    this.referer = playerReferer
                    this.quality = Qualities.Unknown.value
                })
                found = true
            }
        }
        if (!master.isNullOrBlank()) {
            callback(newExtractorLink(name, "$name HLS", master, ExtractorLinkType.M3U8) {
                this.referer = playerReferer
                this.quality = Qualities.Unknown.value
            })
            found = true
        }

        val subtitles = selected?.subtitles.orEmpty().ifEmpty { if (useRoot) player.subtitles else emptyList() }
        subtitles.distinctBy { it.url }.forEach { subtitle ->
            val url = MovieLinkParser.absolute(playerUrl, subtitle.url) ?: return@forEach
            subtitleCallback(newSubtitleFile(subtitle.label, url))
        }
        return found
    }
}
