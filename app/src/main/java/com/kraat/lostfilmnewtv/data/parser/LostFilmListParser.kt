package com.kraat.lostfilmnewtv.data.parser

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import android.util.Log
import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import com.kraat.lostfilmnewtv.data.model.ReleaseSummary
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

val BASE_URL: String get() = LostFilmBaseUrl.get()
private val seasonEpisodeRegex = Regex("""(\d+)\s+сезон\s+(\d+)\s+серия""")
private val specialEpisodeRegex = Regex("""спецэпизод\s+(\d+)""", RegexOption.IGNORE_CASE)
private val additionalEpisodeUrlRegex = Regex(""".*/additional/episode_(\d+)/?""")
private val paginatorRegex = Regex("""/new/page_(\d+)""")
private val yearRegex = Regex("""\b(19|20)\d{2}\b""")

data class ReleaseWatchMarker(
    val detailsUrl: String,
    val episodeId: String,
    val serialId: String,
)

internal data class ParsedNewReleasesPage(
    val items: List<ReleaseSummary>,
    val watchMarkers: List<ReleaseWatchMarker>,
    val hasReleaseList: Boolean,
    val hasNextPage: Boolean,
    val highestPageNumber: Int?,
)

class LostFilmListParser {
    fun parse(
        html: String,
        pageNumber: Int,
        fetchedAt: Long = 0L,
    ): List<ReleaseSummary> =
        parseRows(Jsoup.parse(html, BASE_URL).select(".serials-list .row"), pageNumber, fetchedAt)

    internal fun parseNewReleasesPage(
        html: String,
        pageNumber: Int,
        fetchedAt: Long,
        includeWatchMarkers: Boolean,
    ): ParsedNewReleasesPage {
        val document = Jsoup.parse(html, BASE_URL)
        val rows = document.select(".serials-list .row")
        val items = parseRows(rows, pageNumber, fetchedAt)
        val highestPageNumber = document.select("a[href*=/new/page_]")
            .mapNotNull { paginatorRegex.find(it.attr("href"))?.groupValues?.get(1)?.toIntOrNull() }
            .maxOrNull()
        return ParsedNewReleasesPage(
            items = items,
            watchMarkers = if (includeWatchMarkers) parseWatchMarkers(rows) else emptyList(),
            hasReleaseList = document.selectFirst(".serials-list") != null,
            highestPageNumber = highestPageNumber,
            hasNextPage = items.isNotEmpty() && (highestPageNumber == null || pageNumber < highestPageNumber),
        )
    }

    private fun parseRows(
        rows: List<Element>,
        pageNumber: Int,
        fetchedAt: Long,
    ): List<ReleaseSummary> = rows.mapIndexedNotNull { index, row ->
        try {
            parseRow(row, pageNumber, index, fetchedAt)
        } catch (e: Exception) {
            Log.w("LostFilmListParser", "Skipping malformed row $index", e)
            null
        }
    }

    fun parseWatchMarkers(html: String): List<ReleaseWatchMarker> =
        parseWatchMarkers(Jsoup.parse(html, BASE_URL).select(".serials-list .row"))

    private fun parseWatchMarkers(rows: List<Element>): List<ReleaseWatchMarker> =
        rows.mapNotNull { row ->
            val detailsUrl = row.selectFirst("a[href]:not(.comment-blue-box)")
                .absoluteUrl("href")
                .takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val watchedButton = row.selectFirst(".haveseen-btn, .isawthat-btn")
                ?: return@mapNotNull null
            val episodeId = watchedButton.attr("data-episode")
                .trim()
                .takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            val serialId = watchedButton.attr("data-code")
                .substringBefore('-')
                .trim()
                .takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null

            ReleaseWatchMarker(
                detailsUrl = detailsUrl,
                episodeId = episodeId,
                serialId = serialId,
            )
        }

    private fun parseRow(
        row: Element,
        pageNumber: Int,
        positionInPage: Int,
        fetchedAt: Long,
    ): ReleaseSummary? {
        val contentLink = row.selectFirst("a[href]:not(.comment-blue-box)")
            ?: return null
        val overlayLabel = contentLink.selectFirst(".overlay .left-part").textOrEmpty()
        val detailsUrl = contentLink.absoluteUrl("href")
        val isMovie = overlayLabel.contains("Фильм", ignoreCase = true) || detailsUrl.contains("/movies/")
        val availabilityLabel = contentLink.selectFirst(".picture-box .small-block")
            .textOrEmpty()
            .takeIf { it.isNotBlank() }
        val detailsPane = contentLink.selectFirst(".details-pane")
        val detailsPaneValues = contentLink.select(".details-pane .alpha, .details-pane .beta")
            .map { it.text().normalizeText() }
            .ifEmpty { listOfNotNull(detailsPane?.text()?.normalizeText()) }

        val posterUrl = contentLink.lostFilmImageUrl("img.thumb, .picture-box img").orEmpty()
        val isWatched = row.selectFirst(".haveseen-btn.checked") != null
        val releaseDateRu = detailsPaneValues
            .firstOrNull { it.startsWith("Дата выхода Ru:") }
            ?.substringAfter(':')
            ?.trim()
            .orEmpty()
        // Лента фильмов кладёт год строкой «Год выхода: 2026» прямо в
        // details-pane, а страница «Новые» — во вложенный .alpha/.beta с
        // подписью «Дата выхода Eng:». Читаем оба варианта.
        val originalReleaseYear = detailsPaneValues
            .firstOrNull { it.startsWith("Дата выхода Eng:", ignoreCase = true) }
            ?.extractYear()
            ?: detailsPaneValues
                .firstOrNull { it.startsWith("Год выхода:", ignoreCase = true) }
                ?.extractYear()

        val (seasonNumber, episodeNumber) = if (isMovie) {
            null to null
        } else {
            parseSeriesNumbers(
                overlayLabel = overlayLabel,
                detailsUrl = detailsUrl,
            )
        }

        val episodeTitleRu = detailsPaneValues
            .firstOrNull { value ->
                value.isNotBlank() && !value.startsWith("Дата выхода", ignoreCase = true)
            }
            ?.takeUnless { it.isBlank() }

        return ReleaseSummary(
            id = detailsUrl,
            kind = if (isMovie) ReleaseKind.MOVIE else ReleaseKind.SERIES,
            titleRu = contentLink.selectFirst(".name-ru").textOrEmpty(),
            episodeTitleRu = if (isMovie) null else episodeTitleRu,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            releaseDateRu = releaseDateRu,
            posterUrl = posterUrl,
            backdropUrl = lostFilmBackdropUrl(posterUrl),
            detailsUrl = detailsUrl,
            pageNumber = pageNumber,
            positionInPage = positionInPage,
            fetchedAt = fetchedAt,
            isWatched = isWatched,
            availabilityLabel = availabilityLabel,
            originalReleaseYear = originalReleaseYear,
        )
    }

    private fun parseSeriesNumbers(
        overlayLabel: String,
        detailsUrl: String,
    ): Pair<Int?, Int?> {
        seasonEpisodeRegex.find(overlayLabel)?.let { match ->
            return match.groupValues[1].toInt() to match.groupValues[2].toInt()
        }

        val specialEpisodeNumber = additionalEpisodeUrlRegex.matchEntire(detailsUrl)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?: specialEpisodeRegex.find(overlayLabel)
                ?.groupValues
                ?.getOrNull(1)
                ?.toIntOrNull()
        if (specialEpisodeNumber != null) {
            return null to specialEpisodeNumber
        }

        Log.w("LostFilmListParser", "Cannot parse season/episode from '$overlayLabel'")
        return null to null
    }
}

fun String.extractYear(): Int? =
    yearRegex.find(this)
        ?.value
        ?.toIntOrNull()

fun Element?.absoluteUrl(attributeName: String): String {
    val value = this?.attr("abs:$attributeName").orEmpty()

    return value.ifBlank {
        resolveUrl(this?.attr(attributeName).orEmpty())
    }
}

fun Element?.textOrEmpty(): String = this?.text()?.normalizeText().orEmpty()

fun String.normalizeText(): String = trim().replace('\u00A0', ' ')

fun resolveUrl(url: String): String = when {
    url.startsWith("http://") || url.startsWith("https://") || url.startsWith("//") -> {
        val absolute = if (url.startsWith("//")) "https:$url" else url
        val parsed = absolute.toHttpUrlOrNull()
        val base = BASE_URL.toHttpUrlOrNull()
        if (parsed?.scheme == "https" && parsed.host.isOfficialLostFilmHost() &&
            base?.host?.isOfficialLostFilmHost() == true
        ) {
            base.resolve(parsed.encodedPath + parsed.encodedQuery?.let { "?$it" }.orEmpty())?.toString() ?: absolute
        } else absolute
    }
    url.startsWith("/") -> "$BASE_URL$url"
    url.isBlank() -> ""
    else -> "$BASE_URL/$url"
}
