package com.example

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI

internal object MovieLinkParser {
    private val mapper = ObjectMapper()
    private val contentPath = Regex("/(movie|series|drama|anime)/[^/?#]+", RegexOption.IGNORE_CASE)
    private val yearPattern = Regex("\\(((?:19|20)\\d{2})\\)")
    private val seasonPattern = Regex("\\b(?:S|Season\\s*)(\\d{1,2})\\b", RegexOption.IGNORE_CASE)
    private val episodePattern = Regex("\\bEpisodes?\\s*(\\d+)", RegexOption.IGNORE_CASE)
    private val episodeRangePattern = Regex("\\bEpisodes?\\s*(\\d+)\\s*[-–—]\\s*(\\d+)", RegexOption.IGNORE_CASE)
    private val episodeIdPattern = Regex("(?:^|[-_])episode[-_]?(\\d+)", RegexOption.IGNORE_CASE)
    private val pagePattern = Regex("(?:/page/|[?&]page=)(\\d+)", RegexOption.IGNORE_CASE)
    private val qualityPattern = Regex("(?<!\\d)(2160|1440|1080|720|480|360|240|144)\\s*p\\b", RegexOption.IGNORE_CASE)
    private val fourKPattern = Regex("\\b4\\s*k\\b", RegexOption.IGNORE_CASE)
    private val bestQualityPattern = Regex("\\b(?:best|highest|maximum|original)\\s*quality\\b", RegexOption.IGNORE_CASE)
    private val fslTextPattern = Regex("\\bFSL\\b", RegexOption.IGNORE_CASE)
    private val mediaExtension = Regex("\\.(?:mkv|mp4|webm|m4v|m3u8|mpd)(?:$|[?#])", RegexOption.IGNORE_CASE)
    val fslQualityOrder = listOf(1080, 2160, 720)
    const val bestQuality = 0

    data class Card(
        val title: String,
        val url: String,
        val poster: String?,
        val category: String?,
        val year: Int?,
    )

    data class Subtitle(val label: String, val url: String)

    data class Episode(
        val number: Int,
        val end: Int?,
        val label: String?,
        val season: Int?,
        val master: String?,
        val mp4: String?,
        val subtitles: List<Subtitle>,
    )

    data class Player(
        val master: String?,
        val mp4: String?,
        val startEpisode: Int?,
        val episodes: List<Episode>,
        val subtitles: List<Subtitle>,
    )

    data class Download(
        val episode: Int?,
        val endEpisode: Int?,
        val quality: Int,
        val url: String,
    )

    data class FslTarget(val url: String, val direct: Boolean)

    fun origin(url: String?): String? {
        val uri = runCatching { URI(url ?: return null) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (scheme != "https" && scheme != "http") return null
        val port = uri.port.takeIf { it > 0 && !(scheme == "https" && it == 443) && !(scheme == "http" && it == 80) }
        return "$scheme://$host${port?.let { ":$it" } ?: ""}"
    }

    fun absolute(base: String, path: String?): String? {
        val value = path?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (value.startsWith('#') || value.startsWith("javascript:", true) || value.startsWith("data:", true)) return null
        val resolved = runCatching { URI(base).resolve(value).toString() }.getOrNull() ?: return null
        return resolved.takeIf { origin(it) != null }
    }

    fun stablePath(url: String?): String? {
        val value = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (value.startsWith('/')) return value.substringBefore('#')
        val uri = runCatching { URI(value) }.getOrNull() ?: return null
        val path = uri.rawPath?.takeIf { it.isNotEmpty() } ?: return null
        return path + (uri.rawQuery?.let { "?$it" } ?: "")
    }

    fun contentCategory(url: String?): String? = url?.let { contentPath.find(it)?.groupValues?.get(1)?.lowercase() }

    fun year(title: String?): Int? = title?.let { yearPattern.find(it)?.groupValues?.get(1)?.toIntOrNull() }

    fun season(title: String?): Int? = title?.let { seasonPattern.find(it)?.groupValues?.get(1)?.toIntOrNull() }

    fun guideCatalog(document: Document): String? {
        val base = document.baseUri()
        val links = document.select("a[href]")
        val preferred = links.firstOrNull { it.text().contains("visit movielinkbd", ignoreCase = true) }?.attr("href")
        val candidates = listOfNotNull(preferred) + links.map { it.attr("href") }
        for (candidate in candidates.sortedBy { if (it.contains("movielinkbd.cx", ignoreCase = true)) 0 else 1 }) {
            val url = absolute(base, candidate) ?: continue
            val host = runCatching { URI(url).host?.lowercase() }.getOrNull() ?: continue
            if (host == "movielinkbd.com" || host == "www.movielinkbd.com") continue
            if (host == "movielinkbd.cx" || host.endsWith(".movielinkbd.cx") || host == "movielinkbd.tv" || host.endsWith(".movielinkbd.tv")) {
                val path = runCatching { URI(url).path }.getOrNull().orEmpty()
                if (path.isEmpty() || path == "/") return origin(url)
            }
        }
        return if (document.selectFirst(".movie-card a.title[href]") != null) origin(canonical(document) ?: base) else null
    }

    fun cards(document: Document): List<Card> {
        val base = canonical(document) ?: document.baseUri()
        return document.select("a.title[href]").mapNotNull { anchor ->
            val href = anchor.attr("href")
            if (contentCategory(href) == null) return@mapNotNull null
            val url = absolute(base, href) ?: return@mapNotNull null
            val title = anchor.text().trim().ifEmpty { anchor.attr("title").trim() }.ifEmpty { return@mapNotNull null }
            val card = anchor.parents().firstOrNull { it.hasClass("movie-card") }
            val image = card?.selectFirst("img")
            val poster = listOfNotNull(image?.attr("data-src"), image?.attr("data-original"), image?.attr("src"))
                .firstNotNullOfOrNull { absolute(base, it) }
            Card(title, url, poster, card?.attr("data-cat")?.takeIf { it.isNotBlank() }, year(title))
        }.distinctBy { it.title.lowercase() to it.poster }
    }

    fun hasNext(document: Document, page: Int): Boolean = document.select("a[href]").any { anchor ->
        val href = anchor.attr("href")
        anchor.attr("rel").split(' ').contains("next") || pagePattern.find(href)?.groupValues?.get(1)?.toIntOrNull()?.let { it > page } == true
    }

    fun canonical(document: Document): String? = document.selectFirst("link[rel=canonical][href]")?.attr("href")?.let { absolute(document.baseUri(), it) }

    fun detailTitle(document: Document): String? = document.selectFirst("h1")?.text()?.trim()?.takeIf { it.isNotEmpty() }

    fun displayTitle(title: String): String = title.replace(Regex("\\s*\\((?:19|20)\\d{2}\\)\\s*$"), "").trim().ifEmpty { title }

    fun detailSeason(document: Document): Int? = season(document.title()) ?: season(detailTitle(document))

    fun poster(document: Document): String? {
        val base = document.baseUri()
        val meta = document.selectFirst("meta[property=og:image][content]")?.attr("content")
        val image = document.selectFirst(".image-container-view img")
        return listOfNotNull(meta, image?.attr("data-src"), image?.attr("src")).firstNotNullOfOrNull { absolute(base, it) }
    }

    fun plot(document: Document): String? = document.selectFirst(".story-text")?.text()?.trim()?.takeIf { it.isNotEmpty() }
        ?: document.selectFirst("meta[name=description][content]")?.attr("content")?.trim()?.takeIf { it.isNotEmpty() && it.any { char -> char.isLetter() } }

    fun playerUrl(document: Document): String? {
        val base = document.baseUri()
        val preferred = document.selectFirst("iframe#mlbdHdFrame")
        val iframe = preferred ?: document.selectFirst("iframe[src*='/p/'], iframe[data-src*='/p/']")
        return listOfNotNull(iframe?.attr("src"), iframe?.attr("data-src")).firstNotNullOfOrNull { absolute(base, it) }
    }

    fun htmlEpisodes(document: Document): List<Int> {
        val headings = document.select(".mlbd-episode-title, .ep-card h5")
            .mapNotNull { episodePattern.find(it.text())?.groupValues?.get(1)?.toIntOrNull() }
        val cards = document.select(".ep-card[data-episode-number], .ep-card[data-range-start], .ep-card[data-player-episode-id]")
            .flatMap { card ->
                val start = card.attr("data-episode-number").toIntOrNull() ?: card.attr("data-range-start").toIntOrNull()
                    ?: episodeIdPattern.find(card.attr("data-player-episode-id"))?.groupValues?.get(1)?.toIntOrNull()
                val end = card.attr("data-range-end").toIntOrNull() ?: start
                if (start == null || end == null || start < 1 || end < start || end - start > 1000) emptyList() else (start..end).toList()
            }
        val playerButtons = document.select("#mlbdHdEps .mlbd-hdep[data-num]").mapNotNull { button ->
            button.attr("data-num").toIntOrNull()?.takeIf { it > 0 }
        }
        return (headings + cards + playerButtons).filter { it > 0 }.distinct().sorted()
    }

    fun hasCombined(document: Document, player: Player?): Boolean {
        if (htmlEpisodes(document).isNotEmpty() || player?.episodes.orEmpty().any { it.number > 0 }) return false
        val combinedPlayer = player?.episodes.orEmpty().any { episode ->
            episode.number == 0 && (!episode.master.isNullOrBlank() || !episode.mp4.isNullOrBlank())
        } || !player?.master.isNullOrBlank() || !player?.mp4.isNullOrBlank()
        return combinedPlayer || downloadsFor(document, null).isNotEmpty() || document.selectFirst("#mlbdHdEps .mlbd-hdfull") != null
    }

    fun quality(text: String?): Int? {
        val value = text ?: return null
        qualityPattern.find(value)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        return if (fourKPattern.containsMatchIn(value)) 2160 else null
    }

    private fun downloadQuality(anchor: Element): Int? {
        val labels = listOf(anchor.text(), anchor.attr("title"), anchor.attr("aria-label"), anchor.attr("data-quality"))
        return labels.firstNotNullOfOrNull(::quality) ?: bestQuality.takeIf { labels.any(bestQualityPattern::containsMatchIn) }
    }

    fun downloads(document: Document): List<Download> = document.select("a[data-dl], a[data-mlbd-dlk], a[href*='/file/']").mapNotNull { anchor ->
        val label = downloadQuality(anchor) ?: return@mapNotNull null
        val url = downloadUrl(document, anchor) ?: return@mapNotNull null
        val card = anchor.parents().firstOrNull { it.hasClass("ep-card") }
        val heading = card?.selectFirst(".mlbd-episode-title, h5")?.text().orEmpty()
        val start = card?.attr("data-episode-number")?.toIntOrNull()?.takeIf { it > 0 }
            ?: card?.attr("data-range-start")?.toIntOrNull()?.takeIf { it > 0 }
            ?: card?.attr("data-player-episode-id")?.let { episodeIdPattern.find(it)?.groupValues?.get(1)?.toIntOrNull() }?.takeIf { it > 0 }
            ?: episodePattern.find(heading)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }
        val end = card?.attr("data-range-end")?.toIntOrNull()?.takeIf { it > 0 && (start == null || it >= start) }
            ?: episodeRangePattern.find(heading)?.groupValues?.get(2)?.toIntOrNull()?.takeIf { start != null && it >= start }
            ?: start
        Download(start, end, label, url)
    }.distinctBy { Triple(it.episode, it.quality, it.url) }

    fun fslPriority(quality: Int?): Int = fslQualityOrder.indexOfFirst { it == quality }.takeIf { it >= 0 } ?: fslQualityOrder.size

    fun downloadsFor(document: Document, episode: Int?): List<Download> = downloads(document).filter { download ->
        if (episode == null) download.episode == null
        else download.episode?.let { episode >= it && episode <= (download.endEpisode ?: it) } == true
    }.filter { it.quality in fslQualityOrder || it.quality == bestQuality }.sortedBy { fslPriority(it.quality) }

    // CloudStream sorts download links by descending numeric quality and shows no suffix for Unknown (400).
    // Use the real 1080p quality and explicit names for 2160p/720p to keep 1080 > 2160 > 720 in its UI.
    fun fslUiQuality(quality: Int?): Int = if (quality == 1080) 1080 else 400

    fun fslName(quality: Int?, best: Boolean = false): String = when {
        best && quality != null && quality != 1080 && quality != bestQuality -> "FSL Best Quality ${quality}P"
        best -> "FSL Best Quality"
        quality == null || quality == 1080 -> "FSL"
        else -> "FSL ${quality}P"
    }

    fun fslPageQuality(document: Document): Int? = quality(document.title()) ?: quality(document.selectFirst("h1")?.text())
        ?: document.select("a[data-host=fsl], a.fsl-download").firstNotNullOfOrNull { anchor ->
            listOf(anchor.attr("data-quality"), anchor.attr("title"), anchor.text()).firstNotNullOfOrNull(::quality)
        }

    fun isFslMedia(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase().orEmpty()
        val path = uri.path.orEmpty()
        return host.contains("fsl") && !path.startsWith("/file/", true) &&
            (path.startsWith("/d/", true) || path.startsWith("/download/", true) || path.startsWith("/p/", true) || mediaExtension.containsMatchIn(url))
    }

    fun fslTargets(document: Document): List<FslTarget> = document.select("a[href], a[data-dl], a[data-mlbd-dlk]").mapNotNull { anchor ->
        val host = anchor.attr("data-host").trim().lowercase()
        val button = anchor.attr("data-btn")
        val text = anchor.text()
        if (host != "fsl" && !anchor.hasClass("fsl-download") && !fslTextPattern.containsMatchIn(button) && !fslTextPattern.containsMatchIn(text)) return@mapNotNull null
        val url = downloadUrl(document, anchor) ?: return@mapNotNull null
        FslTarget(url, directFsl(document, anchor, url))
    }.distinctBy { it.url }.sortedByDescending { it.direct }

    private fun directFsl(document: Document, anchor: Element, url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase().orEmpty()
        val path = uri.path.orEmpty()
        val pageHost = runCatching { URI(document.baseUri()).host?.lowercase() }.getOrNull()
        if (path.startsWith("/file/", true) && (host == pageHost || host.endsWith(".movielinkbd.cx") || host.endsWith(".movielinkbd.tv"))) return false
        if (isFslMedia(url)) return true
        if (mediaExtension.containsMatchIn(url) && host != pageHost) return true
        return anchor.hasClass("fsl-download") && host.isNotBlank() && host != pageHost
    }

    private fun downloadUrl(document: Document, anchor: Element): String? {
        val encoded = anchor.attr("data-dl").trim()
        val decrypted = if (encoded.isNotEmpty()) decryptDownload(encoded, anchor.attr("data-ds"), anchor.attr("data-dr")) else null
        val href = anchor.attr("href").trim()
        val raw = decrypted?.takeIf { it.startsWith("/") || it.startsWith("https://", true) || it.startsWith("http://", true) }
            ?: href.takeIf { it.isNotEmpty() && it != "#" }
        return absolute(document.baseUri(), raw)
    }

    private fun decryptDownload(encoded: String, seedText: String, roundsText: String): String? {
        val rounds = roundsText.trim().toIntOrNull() ?: 0
        if (rounds !in 0..10000) return null
        val seed = seedText.trim().takeIf { it.isNotEmpty() }?.toLongOrNull(16) ?: return null
        if (seed !in 0..0xffffffffL) return null
        val bytes = decodeBase64(encoded) ?: return null
        var x = seed.toInt()
        fun advance() { x = x * 1103515245 + 12345 }
        repeat(rounds) { advance() }
        val plain = ByteArray(bytes.size) { index ->
            advance()
            ((bytes[index].toInt() and 255) xor ((x ushr 16) and 255)).toByte()
        }
        return String(plain, Charsets.UTF_8).takeIf { it.isNotEmpty() }
    }

    private fun decodeBase64(value: String): ByteArray? {
        val text = value.filterNot { it.isWhitespace() }
        if (text.isEmpty() || text.length % 4 == 1) return null
        fun digit(char: Char): Int = when (char) {
            in 'A'..'Z' -> char - 'A'
            in 'a'..'z' -> char - 'a' + 26
            in '0'..'9' -> char - '0' + 52
            '+', '-' -> 62
            '/', '_' -> 63
            '=' -> -2
            else -> -1
        }
        val output = ArrayList<Byte>(text.length * 3 / 4)
        var buffer = 0
        var bits = 0
        var padding = false
        for (char in text) {
            val value = digit(char)
            if (value == -1) return null
            if (value == -2) { padding = true; continue }
            if (padding) return null
            buffer = (buffer shl 6) or value
            bits += 6
            if (bits >= 8) {
                bits -= 8
                output.add((buffer ushr bits and 255).toByte())
                buffer = buffer and ((1 shl bits) - 1)
            }
        }
        return if (bits == 0 || bits == 2 || bits == 4) output.toByteArray() else null
    }

    fun player(html: String): Player? {
        val json = extractPlayerJson(html) ?: return null
        val root = runCatching { mapper.readTree(json) }.getOrNull()?.takeIf { it.isObject } ?: return null
        val episodes = root.path("episodes").takeIf { it.isArray }?.mapNotNull { node ->
            val number = integer(node, "number") ?: return@mapNotNull null
            Episode(
                number = number,
                end = integer(node, "num_end")?.takeIf { it > 0 },
                label = text(node, "label"),
                season = integer(node, "season")?.takeIf { it > 0 },
                master = text(node, "master"),
                mp4 = text(node, "mp4"),
                subtitles = subtitles(node),
            )
        }.orEmpty()
        return Player(text(root, "master"), text(root, "mp4"), integer(root, "startEp"), episodes, subtitles(root))
    }

    private fun subtitles(node: JsonNode): List<Subtitle> = node.path("subs").takeIf { it.isArray }?.mapNotNull { subtitle ->
        val url = text(subtitle, "url") ?: return@mapNotNull null
        val label = text(subtitle, "label") ?: text(subtitle, "lang") ?: "Unknown"
        Subtitle(label, url)
    }?.distinctBy { it.url }.orEmpty()

    private fun text(node: JsonNode, key: String): String? = node.get(key)?.takeUnless { it.isNull }?.asText()?.trim()?.takeIf { it.isNotEmpty() }

    private fun integer(node: JsonNode, key: String): Int? = node.get(key)?.takeUnless { it.isNull }?.asText()?.toIntOrNull()

    private fun extractPlayerJson(html: String): String? {
        val marker = Regex("(?:window\\.)?__PD2\\s*=\\s*").find(html) ?: return null
        val start = marker.range.last + 1
        if (html.getOrNull(start) != '{') return null
        var depth = 0
        var quoted = false
        var escaped = false
        for (index in start until html.length) {
            val char = html[index]
            if (quoted) {
                if (escaped) escaped = false
                else if (char == '\\') escaped = true
                else if (char == '"') quoted = false
            } else when (char) {
                '"' -> quoted = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return html.substring(start, index + 1)
                }
            }
        }
        return null
    }
}
