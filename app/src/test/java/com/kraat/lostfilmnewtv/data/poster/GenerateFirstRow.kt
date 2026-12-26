package com.kraat.lostfilmnewtv.data.poster

import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import com.kraat.lostfilmnewtv.data.network.OkHttpLostFilmHttpClient
import com.kraat.lostfilmnewtv.data.parser.LostFilmListParser
import com.kraat.lostfilmnewtv.data.parser.lostFilmPortraitUrl
import com.kraat.lostfilmnewtv.ui.home.latestSeriesReleases
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Optional release preparation. No user account, browsing history, API keys or network in normal builds. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GenerateFirstRow {
    /** Public history and small season thumbnails only. Never fetch this set at runtime. */
    @Test
    fun generateRecent() = runBlocking {
        val destination = System.getenv("LOSTFILM_RECENT_INDEX")
        assumeTrue("Set LOSTFILM_RECENT_INDEX to an empty staging directory", !destination.isNullOrBlank())
        val dir = File(requireNotNull(destination))
        require(dir.mkdirs() || dir.isDirectory && dir.list().isNullOrEmpty())
        val http = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).followRedirects(false).build()
        val client = OkHttpLostFilmHttpClient(okHttpClient = http)
        val parser = LostFilmListParser()
        val now = System.currentTimeMillis()
        val history = mutableListOf<com.kraat.lostfilmnewtv.data.model.ReleaseSummary>()
        val covers = File(dir, "mini").apply { mkdirs() }
        val tried = hashSetOf<String>()
        var bytes = 0
        for (page in 1..64) {
            val html = try {
                client.fetchNewPage(page)
            } catch (e: java.io.IOException) {
                if (history.isEmpty()) throw e
                break
            }
            val parsed = parser.parseNewReleasesPage(html, page, now, false)
            require(parsed.hasReleaseList && parsed.items.isNotEmpty())
            val items = parsed.items.filter { it.kind == ReleaseKind.SERIES }.map { it.copy(isWatched = false) }
            history += items
            for (item in items) {
                val url = lostFilmPortraitUrl(item.posterUrl, true, true) ?: continue
                val name = com.kraat.lostfilmnewtv.data.poster.seasonPreviewName(url) ?: continue
                if (!tried.add(name)) continue
                if (bytes >= 600 * 1024) break
                val data = try {
                    http.newCall(Request.Builder().url(url).build()).execute().use {
                        if (it.isSuccessful && it.body.contentLength() in 1..32768) it.body.bytes() else null
                    }
                } catch (_: java.io.IOException) {
                    null
                } ?: continue
                val image = ImageIO.read(data.inputStream()) ?: continue
                if (image.width !in 64..240 || image.height <= image.width) continue
                File(covers, name).writeBytes(data)
                bytes += data.size
            }
            if (!parsed.hasNextPage || bytes >= 600 * 1024) break
            kotlinx.coroutines.delay(250)
        }
        File(dir, "recent.json").writeText(Json.encodeToString(history.distinctBy { it.detailsUrl }))
    }

    @Test
    fun generate() = runBlocking {
        val destination = System.getenv("LOSTFILM_FIRST_ROW")
        assumeTrue("Set LOSTFILM_FIRST_ROW to an empty staging directory", !destination.isNullOrBlank())
        val dir = File(requireNotNull(destination))
        require(dir.mkdirs() || dir.isDirectory && dir.list().isNullOrEmpty())
        val client = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
        val html = OkHttpLostFilmHttpClient(okHttpClient = client).fetchNewPage(1)
        val items = LostFilmListParser().parse(html, 1, System.currentTimeMillis())
            .filter { it.kind == ReleaseKind.SERIES }
            .latestSeriesReleases().take(7)
            .map { it.copy(isWatched = false) }
        require(items.size >= 6)
        items.forEachIndexed { index, item ->
            val url = requireNotNull(lostFilmPortraitUrl(item.posterUrl, true, false))
            val image = client.newCall(Request.Builder().url(url).build()).execute().use {
                check(it.isSuccessful)
                requireNotNull(ImageIO.read(it.body.byteStream()))
            }
            require(image.width in 270 until image.height)
            val width = minOf(image.width, 342)
            val height = width * image.height / image.width
            val cover = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
            val g = cover.createGraphics()
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
                g.drawImage(image, 0, 0, width, height, null)
            } finally {
                g.dispose()
            }
            check(ImageIO.write(cover, "jpg", File(dir, "$index.jpg")))
        }
        File(dir, "items.json").writeText(Json.encodeToString(items))
        val index = CatalogPosterIndex(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        val cdn = File(dir, "cdn").apply { mkdirs() }
        val candidates = buildSet {
            val first = items.first()
            index.releaseEntry(first.detailsUrl, first.kind, first.originalReleaseYear)
                ?.backdropPath?.takeIf(CatalogPosterIndex.IMAGE_PATH::matches)?.let { add("w1920$it") }
            // Only fill first-page gaps. Never crawl the whole catalog.
            index.firstPage(ReleaseKind.SERIES, System.currentTimeMillis()).take(10).forEach { card ->
                if (card.posterUrl.startsWith("https://image.tmdb.org/t/p/")) {
                    index.entry(card.detailsUrl, card.originalReleaseYear)?.let { add("w342${it.posterPath}") }
                }
            }
        }
        for (path in candidates) {
            val request = Request.Builder().url("https://image.tmdb.org/t/p/$path").build()
            val data = client.newCall(request).execute().use {
                check(it.isSuccessful)
                it.body.bytes()
            }
            val image = requireNotNull(ImageIO.read(data.inputStream()))
            if (path.startsWith("w342/")) require(image.width <= 342 && image.height > image.width)
            else require(image.width in 1..1920 && image.height in 1..1080 && image.width > image.height)
            File(cdn, path.replace('/', '-')).writeBytes(data)
        }
    }
}
