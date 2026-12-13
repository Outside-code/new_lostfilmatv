package com.kraat.lostfilmnewtv.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.kraat.lostfilmnewtv.data.model.FavoriteTargetKind
import com.kraat.lostfilmnewtv.data.model.ReleaseDetails
import com.kraat.lostfilmnewtv.data.model.ReleaseKind

@Entity(
    tableName = "release_details",
    indices = [Index(value = ["fetchedAt"])],
)
data class ReleaseDetailsEntity(
    @PrimaryKey val detailsUrl: String,
    val kind: String,
    val titleRu: String,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val releaseDateRu: String,
    val posterUrl: String,
    val backdropUrl: String?,
    val fetchedAt: Long,
    val playEpisodeId: String?,
    val torrentLinksJson: String?,
    val seriesStatusRu: String?,
    val favoriteTargetId: Int?,
    val favoriteTargetKind: String?,
    val isFavorite: Boolean?,
    val episodeOverviewRu: String? = null,
    val episodeOverviewSource: String? = null,
    val movieOverviewRu: String? = null,
    val tmdbRating: String? = null,
    val originalReleaseYear: Int? = null,
) {
    fun toModel(): ReleaseDetails = ReleaseDetails(
        detailsUrl = detailsUrl,
        kind = runCatching { ReleaseKind.valueOf(kind) }.getOrDefault(ReleaseKind.SERIES),
        titleRu = titleRu,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        releaseDateRu = releaseDateRu,
        posterUrl = posterUrl,
        backdropUrl = backdropUrl,
        fetchedAt = fetchedAt,
        playEpisodeId = playEpisodeId,
        seriesStatusRu = seriesStatusRu,
        favoriteTargetId = favoriteTargetId,
        favoriteTargetKind = favoriteTargetKind?.let { value ->
            runCatching { FavoriteTargetKind.valueOf(value) }.getOrNull()
        },
        isFavorite = isFavorite,
        episodeOverviewRu = episodeOverviewRu,
        episodeOverviewSource = episodeOverviewSource,
        movieOverviewRu = movieOverviewRu,
        tmdbRating = tmdbRating,
        originalReleaseYear = originalReleaseYear,
    )

    companion object {
        fun fromModel(model: ReleaseDetails): ReleaseDetailsEntity = ReleaseDetailsEntity(
            detailsUrl = model.detailsUrl,
            kind = model.kind.name,
            titleRu = model.titleRu,
            seasonNumber = model.seasonNumber,
            episodeNumber = model.episodeNumber,
            releaseDateRu = model.releaseDateRu,
            posterUrl = model.posterUrl,
            backdropUrl = model.backdropUrl,
            fetchedAt = model.fetchedAt,
            playEpisodeId = model.playEpisodeId,
            // Kept for Room schema compatibility. Signed links belong to the current session only.
            torrentLinksJson = null,
            seriesStatusRu = model.seriesStatusRu,
            favoriteTargetId = model.favoriteTargetId,
            favoriteTargetKind = model.favoriteTargetKind?.name,
            isFavorite = model.isFavorite,
            episodeOverviewRu = model.episodeOverviewRu,
            episodeOverviewSource = model.episodeOverviewSource,
            movieOverviewRu = model.movieOverviewRu,
            tmdbRating = model.tmdbRating,
            originalReleaseYear = model.originalReleaseYear,
        )
    }
}
