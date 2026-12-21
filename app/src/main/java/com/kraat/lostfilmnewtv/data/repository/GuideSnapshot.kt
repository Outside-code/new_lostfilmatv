package com.kraat.lostfilmnewtv.data.repository

import com.kraat.lostfilmnewtv.data.model.SeriesGuide
import com.kraat.lostfilmnewtv.data.model.SeriesGuideEpisode
import com.kraat.lostfilmnewtv.data.model.SeriesGuideSeason
import kotlinx.serialization.Serializable

// Only public episode metadata is shared. Never persist user marks, cookies or playback URLs.
@Serializable
internal data class GuideSnapshot(
    val title: String,
    val art: String?,
    val rows: List<Row>,
) {
    @Serializable
    data class Row(val season: Int, val episode: Int, val id: String?, val name: String?, val date: String, val available: Boolean)

    fun guide(root: String, target: String): SeriesGuide = SeriesGuide(
        seriesTitleRu = title,
        seriesUrl = root,
        artworkId = art,
        posterUrl = null,
        selectedEpisodeDetailsUrl = target,
        seasons = rows.groupBy { it.season }.map { (number, items) ->
            SeriesGuideSeason(number, items.map { row ->
                SeriesGuideEpisode(
                    detailsUrl = "${root}season_${row.season}/episode_${row.episode}/",
                    episodeId = row.id, seasonNumber = row.season, episodeNumber = row.episode,
                    episodeTitleRu = row.name, releaseDateRu = row.date, isWatched = false, isAvailable = row.available,
                )
            })
        },
    )

    companion object {
        fun from(guide: SeriesGuide) = GuideSnapshot(guide.seriesTitleRu, guide.artworkId,
            guide.seasons.flatMap { it.episodes }.map {
                Row(it.seasonNumber, it.episodeNumber, it.episodeId, it.episodeTitleRu, it.releaseDateRu, it.isAvailable)
            })
    }
}
