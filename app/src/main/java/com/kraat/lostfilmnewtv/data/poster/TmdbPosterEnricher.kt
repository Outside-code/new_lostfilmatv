package com.kraat.lostfilmnewtv.data.poster

import com.kraat.lostfilmnewtv.data.model.ReleaseDetails
import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import com.kraat.lostfilmnewtv.data.model.ReleaseSummary
import com.kraat.lostfilmnewtv.data.model.TmdbImageUrls
import com.kraat.lostfilmnewtv.data.model.portraitOverMoviePreview
import com.kraat.lostfilmnewtv.data.parser.isLostFilmMoviePreview
import com.kraat.lostfilmnewtv.data.parser.lostFilmArtworkUrl

object TmdbPosterEnricher {
    fun enrichSummary(
        summary: ReleaseSummary,
        tmdbUrls: TmdbImageUrls?,
    ): ReleaseSummary {
        if (tmdbUrls == null) {
            // «Ничего не нашлось» — это отсутствие новых данных, а не повод
            // затереть то, что уже есть. Раньше здесь обнулялся posterUrl, и
            // карточка с постером Кинопоиска (у него всегда нет фона, поэтому
            // hasCompleteArt() ложно) теряла постер и записывала пустоту в Room.
            return summary
        }
        return summary.copy(
            posterUrl = posterUrl(summary.kind, summary.posterUrl, tmdbUrls.posterUrl),
            catalogPreviewUrl = summary.catalogPreviewUrl
                ?: summary.posterUrl.takeIf { summary.kind == ReleaseKind.MOVIE && isLostFilmMoviePreview(it) },
            backdropUrl = lostFilmArtworkUrl(summary.backdropUrl) ?: tmdbUrls.backdropUrl.ifBlank { summary.backdropUrl },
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
            catalogPreviewUrl = details.catalogPreviewUrl
                ?: details.posterUrl.takeIf { details.kind == ReleaseKind.MOVIE && isLostFilmMoviePreview(it) },
            backdropUrl = lostFilmArtworkUrl(details.backdropUrl)
                ?: details.posterUrl.takeIf { details.kind == ReleaseKind.MOVIE && isLostFilmMoviePreview(it) }
                ?: tmdbUrls.backdropUrl.takeIf(String::isNotBlank)
                ?: details.backdropUrl,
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
        kind.portraitOverMoviePreview(source, candidate)
            ?: lostFilmArtworkUrl(source)
            ?: candidate.takeIf(String::isNotBlank)
            ?: source
}
