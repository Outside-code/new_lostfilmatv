package com.kraat.lostfilmnewtv.data.poster

import com.kraat.lostfilmnewtv.data.model.ReleaseDetails
import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import com.kraat.lostfilmnewtv.data.model.ReleaseSummary
import com.kraat.lostfilmnewtv.data.model.TmdbImageUrls
import com.kraat.lostfilmnewtv.data.model.portraitOverMoviePreview
import com.kraat.lostfilmnewtv.data.parser.isLostFilmCatalogPreview
import com.kraat.lostfilmnewtv.data.model.preferredBackdropUrl
import com.kraat.lostfilmnewtv.data.parser.lostFilmArtworkUrl

object TmdbPosterEnricher {
    fun enrichSummary(
        summary: ReleaseSummary,
        tmdbUrls: TmdbImageUrls?,
        preferLostFilm: Boolean = false,
    ): ReleaseSummary {
        if (tmdbUrls == null) {
            // «Ничего не нашлось» — это отсутствие новых данных, а не повод
            // затереть то, что уже есть. Раньше здесь обнулялся posterUrl, и
            // карточка с постером Кинопоиска (у него всегда нет фона, поэтому
            // hasCompleteArt() ложно) теряла постер и записывала пустоту в Room.
            return summary
        }
        // Upcoming series can have a LostFilm preview before the season portrait is published.
        val upcomingSeriesPreview = summary.kind == ReleaseKind.SERIES &&
            summary.availabilityLabel == "Скоро" && isLostFilmCatalogPreview(summary.posterUrl)
        val nativePoster = lostFilmArtworkUrl(summary.posterUrl)?.takeIf {
            preferLostFilm && (summary.kind == ReleaseKind.SERIES || !isLostFilmCatalogPreview(it))
        }
        return summary.copy(
            posterUrl = when {
                nativePoster != null -> nativePoster
                upcomingSeriesPreview && tmdbUrls.posterUrl.isNotBlank() -> tmdbUrls.posterUrl
                else -> posterUrl(summary.kind, summary.posterUrl, tmdbUrls.posterUrl)
            },
            backdropUrl = preferredBackdropUrl(summary.backdropUrl, tmdbUrls.backdropUrl),
            episodeOverviewRu = tmdbUrls.episodeOverviewRu?.ifBlank { null } ?: summary.episodeOverviewRu,
            episodeOverviewSource = tmdbUrls.episodeOverviewSource?.ifBlank { null } ?: summary.episodeOverviewSource,
            seriesOverviewRu = tmdbUrls.seriesOverviewRu?.ifBlank { null } ?: summary.seriesOverviewRu,
            movieOverviewRu = tmdbUrls.movieOverviewRu?.ifBlank { null } ?: summary.movieOverviewRu,
            tmdbRating = tmdbUrls.rating?.ifBlank { null } ?: summary.tmdbRating,
        )
    }

    fun enrichDetails(
        details: ReleaseDetails,
        tmdbUrls: TmdbImageUrls?,
    ): ReleaseDetails {
        if (tmdbUrls == null) {
            return details
        }
        return details.copy(
            posterUrl = posterUrl(details.kind, details.posterUrl, tmdbUrls.posterUrl),
            backdropUrl = preferredBackdropUrl(details.backdropUrl, tmdbUrls.backdropUrl)
                ?: details.posterUrl.takeIf { details.kind == ReleaseKind.MOVIE && isLostFilmCatalogPreview(it) },
            episodeOverviewRu = tmdbUrls.episodeOverviewRu?.ifBlank { null }
                ?: details.episodeOverviewRu
                ?: tmdbUrls.seriesOverviewRu?.takeIf { details.kind == ReleaseKind.SERIES }?.ifBlank { null },
            episodeOverviewSource = tmdbUrls.episodeOverviewSource?.ifBlank { null } ?: details.episodeOverviewSource,
            movieOverviewRu = if (details.kind == ReleaseKind.MOVIE) {
                tmdbUrls.movieOverviewRu?.ifBlank { null } ?: details.movieOverviewRu
            } else {
                details.movieOverviewRu
            },
            tmdbRating = tmdbUrls.rating?.ifBlank { null } ?: details.tmdbRating,
        )
    }

    private fun posterUrl(kind: ReleaseKind, source: String, candidate: String): String =
        candidate.takeIf(String::isOfficialAppleTvArtwork)
            ?: source.takeIf(String::isOfficialAppleTvArtwork)
            ?: kind.portraitOverMoviePreview(source, candidate)
            ?: lostFilmArtworkUrl(source)
            ?: candidate.takeIf(String::isNotBlank)
            ?: source
}
