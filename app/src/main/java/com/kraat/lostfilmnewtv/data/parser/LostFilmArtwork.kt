package com.kraat.lostfilmnewtv.data.parser

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Element

internal fun lostFilmArtworkUrl(raw: String?, baseUrl: String = BASE_URL): String? {
    val source = raw?.trim()?.takeIf(String::isNotEmpty) ?: return null
    val base = baseUrl.toHttpUrlOrNull() ?: return null
    val image = base.resolve(source) ?: return null
    if ((!image.host.isOfficialLostFilmHost() && image.host != base.host) ||
        !image.encodedPath.startsWith("/Static/Images/", ignoreCase = true)
    ) return null
    return base.resolve(image.encodedPath + image.encodedQuery?.let { "?$it" }.orEmpty())?.toString()
}

internal fun Element.lostFilmImageUrl(selector: String): String? =
    select(selector).firstNotNullOfOrNull { lostFilmArtworkUrl(it.attr("src")) }

private val catalogPreviewArtwork =
    Regex("""/Static/Images/\d+/Posters/(?:image|poster|icon)\.jpg""", RegexOption.IGNORE_CASE)

internal fun isLostFilmCatalogPreview(url: String?): Boolean =
    lostFilmArtworkUrl(url)?.toHttpUrlOrNull()?.encodedPath?.let(catalogPreviewArtwork::matches) == true

private val seasonThumbnail =
    Regex("""(/Static/Images/\d+/Posters/)(?:image|icon)(_s\d+\.jpg)""", RegexOption.IGNORE_CASE)

private val seriesThumbnail =
    Regex("""(/Static/Images/\d+/Posters/)(?:image|icon|poster)\.jpg""", RegexOption.IGNORE_CASE)

internal fun lostFilmPortraitUrl(source: String, preferSeriesPortrait: Boolean, compact: Boolean): String? {
    val path = lostFilmArtworkUrl(source)?.toHttpUrlOrNull()?.encodedPath ?: return null
    val prefix = if (compact) "t_shmoster" else "shmoster"
    seasonThumbnail.matchEntire(path)?.let { match ->
        return lostFilmArtworkUrl(match.groupValues[1] + prefix + match.groupValues[2])
    }
    if (!preferSeriesPortrait) return null
    val match = seriesThumbnail.matchEntire(path) ?: return null
    return lostFilmArtworkUrl("${match.groupValues[1]}${prefix}_s1.jpg")
}

private val scheduleIcon =
    Regex("""(/Static/Images/\d+/Posters/)(?:icon(?:_s(\d+))?|image)\.jpg""", RegexOption.IGNORE_CASE)

internal fun lostFilmSchedulePreviewUrls(source: String, seasonNumber: Int?): List<String> {
    val path = lostFilmArtworkUrl(source)?.toHttpUrlOrNull()?.encodedPath ?: return emptyList()
    if (path.endsWith("image.jpg", ignoreCase = true) && seasonNumber == null) return emptyList()
    val icon = scheduleIcon.matchEntire(path) ?: return emptyList()
    val directory = icon.groupValues[1]
    val season = seasonNumber ?: icon.groupValues[2].toIntOrNull()
    return listOfNotNull(
        season?.let { lostFilmArtworkUrl("${directory}t_shmoster_s$it.jpg") },
        season?.let { lostFilmArtworkUrl("${directory}image_s$it.jpg") },
        lostFilmArtworkUrl("${directory}image.jpg"),
    )
}

private val fullPortrait =
    Regex("""(/Static/Images/\d+/Posters/)shmoster(_s\d+\.jpg)""", RegexOption.IGNORE_CASE)

private val catalogBackdropSource =
    Regex("""(/Static/Images/\d+/Posters/)(?:image|icon|poster)(?:_s\d+)?\.jpg""", RegexOption.IGNORE_CASE)

internal fun lostFilmPlaybackThumbnailUrl(source: String): String? {
    val path = lostFilmArtworkUrl(source)?.toHttpUrlOrNull()?.encodedPath ?: return null
    fullPortrait.matchEntire(path)?.let { match ->
        return lostFilmArtworkUrl(match.groupValues[1] + "t_shmoster" + match.groupValues[2])
    }
    return lostFilmPortraitUrl(source, preferSeriesPortrait = true, compact = true)
}

internal fun isLostFilmBackdropArtwork(url: String): Boolean =
    url.toHttpUrlOrNull()?.encodedPath?.endsWith("/Posters/poster.jpg", ignoreCase = true) == true

internal fun lostFilmBackdropUrl(poster: String): String? {
    val path = lostFilmArtworkUrl(poster)?.toHttpUrlOrNull()?.encodedPath ?: return null
    // The catalog thumbnail can be seasonal even when only the series-wide banner exists.
    val match = catalogBackdropSource.matchEntire(path) ?: return null
    return lostFilmArtworkUrl(match.groupValues[1] + "poster.jpg")
}
