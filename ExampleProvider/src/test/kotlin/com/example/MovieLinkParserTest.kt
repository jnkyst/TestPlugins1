package com.example

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MovieLinkParserTest {
    @Test
    fun discoversTheLiveCatalogWithoutChangingTheGuideUrl() {
        val document = Jsoup.parse(
            """
            <a href="https://unrelated.example/">Other site</a>
            <a href="https://active.movielinkbd.cx/">Visit MovieLinkBD</a>
            """.trimIndent(),
            "https://movielinkbd.com/",
        )
        assertEquals("https://active.movielinkbd.cx", MovieLinkParser.guideCatalog(document))
    }

    @Test
    fun parsesCardsAndLazyPosters() {
        val document = Jsoup.parse(
            """
            <div class="movie-card" data-cat="series">
              <a class="title" href="/drama/example-2024">Example (2024)</a>
              <img data-src="//img.example/poster.jpg" src="data:image/svg+xml,placeholder">
            </div>
            <div class="movie-card" data-cat="movie">
              <a class="title" href="/movie/second">Second</a>
            </div>
            """.trimIndent(),
            "https://active.movielinkbd.cx/",
        )
        val cards = MovieLinkParser.cards(document)
        assertEquals(2, cards.size)
        assertEquals("Example (2024)", cards[0].title)
        assertEquals("https://active.movielinkbd.cx/drama/example-2024", cards[0].url)
        assertEquals("https://img.example/poster.jpg", cards[0].poster)
        assertEquals("series", cards[0].category)
        assertEquals(2024, cards[0].year)
        assertNull(cards[1].poster)
    }

    @Test
    fun detectsPaginationWithoutTreatingTheCurrentPageAsNext() {
        val document = Jsoup.parse(
            """<a class="page-link" href="/page/2">2</a><a href="/search?q=test&amp;page=3">3</a>""",
            "https://active.movielinkbd.cx/",
        )
        assertTrue(MovieLinkParser.hasNext(document, 1))
        assertTrue(MovieLinkParser.hasNext(document, 2))
        assertFalse(MovieLinkParser.hasNext(document, 3))
    }

    @Test
    fun extractsPlayerJsonWithoutBreakingOnBracesInsideStrings() {
        val player = MovieLinkParser.player(
            """
            <script>window.__PD2 = {
              "title":"A }; B", "master":"https://cdn.example/master", "mp4":"https://cdn.example/movie.mp4", "startEp":2,
              "subs":[{"label":"English","lang":"en","url":"https://cdn.example/root.vtt"}],
              "episodes":[{"number":2,"num_end":2,"label":"Episode 2","season":0,"master":"https://cdn.example/episode.m3u8","mp4":"","subs":[{"label":"English","lang":"en","url":"https://cdn.example/episode.vtt"}]}]
            };</script>
            """.trimIndent(),
        ) ?: error("Player data was not parsed")
        assertEquals("https://cdn.example/master", player.master)
        assertEquals("https://cdn.example/movie.mp4", player.mp4)
        assertEquals(2, player.startEpisode)
        assertEquals(1, player.episodes.size)
        assertEquals(2, player.episodes.single().number)
        assertEquals("Episode 2", player.episodes.single().label)
        assertNull(player.episodes.single().season)
        assertEquals("https://cdn.example/episode.vtt", player.episodes.single().subtitles.single().url)
        assertEquals("https://cdn.example/root.vtt", player.subtitles.single().url)
    }

    @Test
    fun parsesSeasonNumbersAndStablePaths() {
        val document = Jsoup.parse("<title>Dark (2017) S02 Hindi Download</title><h1>Dark (2017)</h1>", "https://active.movielinkbd.cx/series/dark-2017")
        assertEquals(2, MovieLinkParser.detailSeason(document))
        assertEquals(3, MovieLinkParser.season("Season 3 Complete"))
        assertEquals("Dark", MovieLinkParser.displayTitle("Dark (2017)"))
        assertEquals("/series/dark-2017?x=1", MovieLinkParser.stablePath("https://active.movielinkbd.cx/series/dark-2017?x=1#part"))
    }

    @Test
    fun ignoresInvalidPlayerData() {
        assertNull(MovieLinkParser.player("<script>window.__PD2 = {invalid};</script>"))
        assertNull(MovieLinkParser.player("<script>window.other = {};</script>"))
    }

    @Test
    fun decryptsDownloadButtonsAndKeepsTheRequestedEpisodeAndQualityOrder() {
        val document = Jsoup.parse(
            """
            <div class="ep-card" data-episode-number="2" data-range-start="2" data-range-end="2">
              <h5>Episode 2</h5>
              <a href="#" data-dl="KUmFNv69gcsN" data-ds="8123abcf" data-dr="300">Download [720p x264]</a>
              <a href="#" data-dl="TXcAY/zfvlxXFQ==" data-ds="8123abce" data-dr="300">Download [4K 2160p]</a>
              <a href="#" data-dl="kZWPqPNiU9C9Fw==" data-ds="8123abcd" data-dr="300">Download [1080p x264]</a>
              <a href="/file/480">Download [480p x264]</a>
            </div>
            <div class="ep-card" data-episode-number="3"><h5>Episode 3</h5><a href="/file/other">Download [1080p]</a></div>
            <a href="/file/movie">Download [720p]</a>
            """.trimIndent(),
            "https://active.movielinkbd.cx/series/dark-2017",
        )
        val downloads = MovieLinkParser.downloadsFor(document, 2)
        assertEquals(listOf(1080, 2160, 720), downloads.map { it.quality })
        assertEquals(listOf(2, 2, 2), downloads.map { it.episode })
        assertEquals(listOf("/file/1080", "/file/2160", "/file/720"), downloads.map { MovieLinkParser.stablePath(it.url) })
        assertEquals(listOf(1080), MovieLinkParser.downloadsFor(document, 3).map { it.quality })
        assertTrue(MovieLinkParser.downloadsFor(document, 4).isEmpty())
        assertEquals(listOf(720), MovieLinkParser.downloadsFor(document, null).map { it.quality })
    }

    @Test
    fun parsesFslIntermediateAndDirectLinksWithoutSelectingTelegramOrGoogle() {
        val intermediate = Jsoup.parse(
            """
            <a href="/file/telegram" data-host="telegram-entry">Telegram Download</a>
            <a href="/file/google" data-host="gp">GP Download</a>
            <a href="/file/fsl" data-host="fsl">FSL — Fastest Download</a>
            """.trimIndent(),
            "https://active.movielinkbd.cx/file/original",
        )
        assertEquals(listOf(MovieLinkParser.FslTarget("https://active.movielinkbd.cx/file/fsl", false)), MovieLinkParser.fslTargets(intermediate))
        val direct = Jsoup.parse(
            """
            <a href="/file/intermediate" data-host="fsl">FSL — Fastest Download</a>
            <a class="fsl-download" data-host="fsl" href="https://fsl-cdn.movielinkbdcdn1.workers.dev/d/token">FSL - DOWNLOAD NOW</a>
            <a href="https://telegram.example/file" data-host="telegram-entry">Telegram Download</a>
            """.trimIndent(),
            "https://active.movielinkbd.cx/file/intermediate",
        )
        assertEquals(listOf(true, false), MovieLinkParser.fslTargets(direct).map { it.direct })
        assertEquals("https://fsl-cdn.movielinkbdcdn1.workers.dev/d/token", MovieLinkParser.fslTargets(direct).first().url)
    }

    @Test
    fun cloudstreamSortingKeepsTheRequestedFslQualityOrderWithoutMisleadingSuffixes() {
        val labels = listOf(720, 2160, 1080).sortedBy { MovieLinkParser.fslQualityOrder.indexOf(it) }
        assertEquals(listOf(1080, 2160, 720), labels)
        assertEquals(listOf(1080, 400, 400), labels.map(MovieLinkParser::fslUiQuality))
        assertEquals(listOf("FSL", "FSL 2160P", "FSL 720P"), labels.map(MovieLinkParser::fslName))
        val cloudstreamOrder = labels.sortedByDescending(MovieLinkParser::fslUiQuality)
        assertEquals(listOf(1080, 2160, 720), cloudstreamOrder)
        assertEquals(2160, MovieLinkParser.quality("4K 2160p"))
        assertEquals(2160, MovieLinkParser.quality("4K"))
        assertNull(MovieLinkParser.quality("Best Quality"))
    }

    @Test
    fun handlesEpisodeRangesPlainLinksAndInvalidEncryptedLinks() {
        val document = Jsoup.parse(
            """
            <div class="ep-card" data-range-start="2" data-range-end="4"><h5>Episode 2-4</h5>
              <a href="/file/range">Download [1080p]</a>
              <a href="#" data-dl="invalid!" data-ds="8123abcd" data-dr="300">Download [720p]</a>
            </div>
            """.trimIndent(),
            "https://active.movielinkbd.cx/series/example",
        )
        assertEquals(listOf(2, 3, 4), MovieLinkParser.htmlEpisodes(document))
        assertEquals(listOf(1080), MovieLinkParser.downloadsFor(document, 3).map { it.quality })
        assertTrue(MovieLinkParser.downloadsFor(document, 5).isEmpty())
    }

    @Test
    fun recognizesCombinedSeriesAndDoesNotInventIndividualEpisodes() {
        val document = Jsoup.parse(
            """
            <div id="mlbdHdEps"><button class="mlbd-hdep mlbd-hdfull" data-i="0">All Episodes</button></div>
            <section id="mlbdEpisodeDownloads" hidden><div id="mlbdEpisodeDownloadGrid"></div></section>
            <h3>COMPLETE SERIES</h3>
            <a href="/file/720">Download [720p • 2.2 GB]</a>
            <a href="/file/1080">Download [1080p • 4.1 GB]</a>
            <a href="/file/best">Download [Best Quality 🔥 • 10.6 GB]</a>
            """.trimIndent(),
            "https://active.movielinkbd.cx/series/rebel-girl-2026",
        )
        val player = MovieLinkParser.player("""<script>window.__PD2 = {"startEp":0,"episodes":[{"number":0,"label":"Series","mp4":"https://fsl-cdn.example/p/token"}]};</script>""")
        assertTrue(MovieLinkParser.htmlEpisodes(document).isEmpty())
        assertTrue(MovieLinkParser.hasCombined(document, player))
        assertEquals(listOf(1080, 720, MovieLinkParser.bestQuality), MovieLinkParser.downloadsFor(document, null).map { it.quality })
        assertTrue(MovieLinkParser.downloadsFor(document, 1).isEmpty())
    }

    @Test
    fun doesNotExposeCombinedAsAnIndividualEpisodeWhenIndividualEpisodesExist() {
        val document = Jsoup.parse(
            """
            <div id="mlbdHdEps"><button class="mlbd-hdep mlbd-hdfull" data-i="0">All Episodes</button><button class="mlbd-hdep" data-num="2">Episode 2</button></div>
            <a href="/file/combined">Download [1080p]</a>
            """.trimIndent(),
            "https://active.movielinkbd.cx/series/example",
        )
        val player = MovieLinkParser.player("""<script>window.__PD2 = {"episodes":[{"number":2,"master":"https://cdn.example/2.m3u8"}]};</script>""")
        assertEquals(listOf(2), MovieLinkParser.htmlEpisodes(document))
        assertFalse(MovieLinkParser.hasCombined(document, player))
        assertFalse(MovieLinkParser.hasCombined(Jsoup.parse("<a href='/file/combined'>Download [1080p]</a>", "https://active.movielinkbd.cx/series/example"), player))
    }

    @Test
    fun resolvesBestQualityFromTheFilePageWithoutGuessing2160() {
        val filePage = Jsoup.parse(
            """<title>MovieLinkBD.com - Rebel.Girl.S01.HUNGAMA.1080p.Hindi.AAC.WEB-DL.h264.mkv</title><h1>Ready to Download</h1>""",
            "https://active.movielinkbd.cx/file/best",
        )
        assertEquals(1080, MovieLinkParser.fslPageQuality(filePage))
        assertNull(MovieLinkParser.fslPageQuality(Jsoup.parse("<title>Best Quality</title><h1>Ready to Download</h1>")))
        assertEquals("FSL Best Quality", MovieLinkParser.fslName(null, true))
        assertEquals("FSL Best Quality", MovieLinkParser.fslName(1080, true))
        assertEquals("FSL Best Quality 2160P", MovieLinkParser.fslName(2160, true))
        assertEquals(listOf(1080, 2160, 720, null), listOf(null, 720, 2160, 1080).sortedBy(MovieLinkParser::fslPriority))
    }

    @Test
    fun recognizesFslPlayerUrlsAndDoesNotConfuseIntermediateFileLinks() {
        val player = "https://fsl-cdn.movielinkbdcdn1.workers.dev/p/token"
        assertTrue(MovieLinkParser.isFslMedia(player))
        assertTrue(MovieLinkParser.isFslMedia("https://fsl-cdn.example/download/token"))
        assertFalse(MovieLinkParser.isFslMedia("https://active.movielinkbd.cx/file/token"))
        assertFalse(MovieLinkParser.isFslMedia("https://telegram.example/file/token.mp4"))
        val document = Jsoup.parse("<a data-host='fsl' href='$player'>FSL Player</a>", "https://active.movielinkbd.cx/file/initial")
        assertEquals(listOf(MovieLinkParser.FslTarget(player, true)), MovieLinkParser.fslTargets(document))
    }
}
