package com.kraat.lostfilmnewtv.data.model

import com.kraat.lostfilmnewtv.data.network.TmdbImageInterceptor
import com.kraat.lostfilmnewtv.data.parser.isLostFilmCatalogPreview
import com.kraat.lostfilmnewtv.data.parser.lostFilmArtworkUrl

internal fun ReleaseSummary.toCardPreview(): ReleaseDetails = ReleaseDetails(
    detailsUrl = detailsUrl,
    kind = kind,
    titleRu = titleRu,
    seasonNumber = seasonNumber,
    episodeNumber = episodeNumber,
    releaseDateRu = releaseDateRu,
    posterUrl = posterUrl,
    backdropUrl = backdropUrl,
    fetchedAt = fetchedAt,
    episodeTitleRu = episodeTitleRu,
    originalReleaseYear = originalReleaseYear,
    episodeOverviewRu = episodeOverviewRu ?: seriesOverviewRu,
    episodeOverviewSource = episodeOverviewSource,
    movieOverviewRu = movieOverviewRu,
    tmdbRating = tmdbRating,
)

internal fun LostFilmSearchItem.toCardPreview(): ReleaseDetails = ReleaseDetails(
    detailsUrl = targetUrl,
    kind = kind,
    titleRu = titleRu,
    seasonNumber = null,
    episodeNumber = null,
    releaseDateRu = "",
    posterUrl = posterUrl.orEmpty(),
    fetchedAt = 0,
    tmdbRating = tmdbRating,
)

internal fun ReleaseDetails.withCardPreview(preview: ReleaseDetails?): ReleaseDetails {
    if (preview == null || kind != preview.kind) return this
    return copy(
        posterUrl = kind.portraitOverMoviePreview(posterUrl, preview.posterUrl)
            ?: posterUrl.preferKnownArtwork(preview.posterUrl).orEmpty(),
        backdropUrl = backdropUrl.preferBackdropArtwork(preview.backdropUrl),
        episodeOverviewRu = episodeOverviewRu?.takeIf(String::isNotBlank) ?: preview.episodeOverviewRu,
        episodeOverviewSource = episodeOverviewSource ?: preview.episodeOverviewSource,
        movieOverviewRu = movieOverviewRu?.takeIf(String::isNotBlank) ?: preview.movieOverviewRu,
        tmdbRating = tmdbRating ?: preview.tmdbRating,
    )
}

internal fun String?.preferKnownArtwork(preview: String?): String? =
    when {
        this.isNullOrBlank() -> preview
        lostFilmArtworkUrl(this) != null -> this
        lostFilmArtworkUrl(preview) != null -> preview
        !preview.isNullOrBlank() &&
            TmdbImageInterceptor.isTmdbArtworkUrl(preview) &&
            !TmdbImageInterceptor.isTmdbArtworkUrl(this) -> preview
        else -> this
    }


internal fun String?.hasTmdbArtwork(): Boolean =
    !isNullOrBlank() && TmdbImageInterceptor.isTmdbArtworkUrl(this)

private fun String?.backdropRank(): Int = when {
    isNullOrBlank() -> 0
    TmdbImageInterceptor.isTmdbArtworkUrl(this) -> 3 // large TMDB frame, rendered from /original/
    lostFilmArtworkUrl(this) != null -> 2 // small LostFilm banner, only a fallback
    else -> 1
}

/** Backdrops, unlike portraits, prefer the large TMDB frame over the small LostFilm banner. */
internal fun String?.preferBackdropArtwork(other: String?): String? =
    if (other.backdropRank() > backdropRank()) other else this

internal fun ReleaseKind.portraitOverMoviePreview(first: String?, second: String?): String? {
    if (this != ReleaseKind.MOVIE || first.isNullOrBlank() || second.isNullOrBlank()) return null
    val firstIsPreview = isLostFilmCatalogPreview(first)
    val secondIsPreview = isLostFilmCatalogPreview(second)
    return when {
        firstIsPreview && !secondIsPreview -> second
        secondIsPreview && !firstIsPreview -> first
        else -> null
    }
}
