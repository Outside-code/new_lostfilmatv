package com.kraat.lostfilmnewtv.ui.guide

import com.kraat.lostfilmnewtv.SERIES_ONLY
import com.kraat.lostfilmnewtv.data.model.ReleaseSummary
import com.kraat.lostfilmnewtv.data.model.SeriesGuideEpisode
import com.kraat.lostfilmnewtv.data.model.SeriesGuideSeason
import com.kraat.lostfilmnewtv.data.parser.lostFilmArtworkUrl
import com.kraat.lostfilmnewtv.playback.history.releaseKey
import com.kraat.lostfilmnewtv.playback.history.PlaybackHistoryEntry

internal fun List<SeriesGuideSeason>.visibleSeasons(): List<SeriesGuideSeason> {
    if (!SERIES_ONLY) return this
    return mapNotNull { season ->
        if (season.episodes.none { it.episodeNumber == 999 }) return@mapNotNull season
        val rows = season.episodes.filterNot { it.episodeNumber == 999 }
        if (rows.isEmpty()) null else season.copy(episodes = rows)
    }
}

internal fun SeriesGuideSeason.displayEpisodes() = episodes.distinctBy { it.detailsUrl }.sortedBy { it.episodeNumber }

internal fun List<SeriesGuideEpisode>.startIndex(target: String?): Int {
    val key = target?.releaseKey()
    if (key != null && "/episode_" in key) {
        indexOfFirst { it.detailsUrl.releaseKey() == key }.takeIf { it >= 0 }?.let { return it }
    }
    return indexOfFirst { it.isAvailable && !it.isWatched }.coerceAtLeast(0)
}

private val artworkDirectory = Regex("/Static/Images/([0-9]+)/")
private val numericId = Regex("[0-9]+")

internal fun guideDirectory(artworkId: String?, poster: String?, episodes: List<SeriesGuideEpisode>): String? {
    val id = artworkId ?: artworkDirectory.find(poster.orEmpty())?.groupValues?.get(1)
        ?: episodes.firstNotNullOfOrNull { it.episodeId?.dropLast(6)?.takeIf(String::isNotBlank) }
    return id?.takeIf { it.matches(numericId) }?.let { "/Static/Images/$it/Posters" }
}

private fun frame(directory: String?, season: Int, episode: Int) =
    directory?.let { lostFilmArtworkUrl("$it/e_${season}_${episode}.jpg") }

internal fun SeriesGuideEpisode.frameUrl(directory: String?) = frame(directory, seasonNumber, episodeNumber)

internal fun ReleaseSummary.guideFrameUrl(): String? {
    val season = seasonNumber ?: return null
    val episode = episodeNumber?.takeIf { it in 1..998 } ?: return null
    val directory = guideDirectory(null, posterUrl, emptyList()) ?: guideDirectory(null, backdropUrl, emptyList())
    return frame(directory, season, episode)
}

internal fun List<SeriesGuideSeason>.withPlaybackMarks(history: List<PlaybackHistoryEntry>): List<SeriesGuideSeason> {
    val marked = history.filter { it.watchedBy != null }.mapTo(hashSetOf()) { it.key }
    if (marked.isEmpty()) return this
    return map { season ->
        season.copy(episodes = season.episodes.map { episode ->
            if (!episode.isWatched && episode.detailsUrl.releaseKey() in marked) episode.copy(isWatched = true)
            else episode
        })
    }
}
