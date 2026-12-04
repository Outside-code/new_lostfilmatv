package com.kraat.lostfilmnewtv.data.model

import com.kraat.lostfilmnewtv.data.network.TmdbImageFallbackInterceptor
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
    catalogPreviewUrl = catalogPreviewUrl,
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
        posterUrl = posterUrl.preferKnownArtwork(preview.posterUrl).orEmpty(),
        backdropUrl = backdropUrl.preferKnownArtwork(preview.backdropUrl),
        episodeOverviewRu = episodeOverviewRu?.takeIf(String::isNotBlank) ?: preview.episodeOverviewRu,
        episodeOverviewSource = episodeOverviewSource ?: preview.episodeOverviewSource,
        movieOverviewRu = movieOverviewRu?.takeIf(String::isNotBlank) ?: preview.movieOverviewRu,
        tmdbRating = tmdbRating ?: preview.tmdbRating,
        catalogPreviewUrl = catalogPreviewUrl ?: preview.catalogPreviewUrl,
    )
}

internal fun String?.preferKnownArtwork(preview: String?): String? =
    when {
        this.isNullOrBlank() -> preview
        lostFilmArtworkUrl(this) != null -> this
        lostFilmArtworkUrl(preview) != null -> preview
        !preview.isNullOrBlank() &&
            TmdbImageFallbackInterceptor.isTmdbArtworkUrl(preview) &&
            !TmdbImageFallbackInterceptor.isTmdbArtworkUrl(this) -> preview
        else -> this
    }
