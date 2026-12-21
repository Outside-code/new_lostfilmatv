package com.kraat.lostfilmnewtv.data.repository

import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import com.kraat.lostfilmnewtv.data.model.ReleaseSummary
import com.kraat.lostfilmnewtv.data.model.SeriesGuide
import com.kraat.lostfilmnewtv.data.model.SeriesGuideEpisode
import com.kraat.lostfilmnewtv.data.model.SeriesGuideSeason
import com.kraat.lostfilmnewtv.playback.history.releaseKey

// Only merge the release into the displayed guide. Keep public snapshots independent of the user.
internal fun SeriesGuide?.forRelease(root: String, release: ReleaseSummary?): SeriesGuide? {
    if (release == null || release.kind != ReleaseKind.SERIES ||
        release.availabilityLabel.equals("Скоро", ignoreCase = true)
    ) return this
    val path = release.detailsUrl.releaseKey()
    val season = release.seasonNumber ?: return this
    val number = release.episodeNumber?.takeIf { it in 1..998 } ?: return this
    if (path != root.releaseKey() + "/season_$season/episode_$number") return this
    val guide = this ?: SeriesGuide(release.titleRu, release.posterUrl, release.detailsUrl, emptyList(), root)
    val existing = guide.seasons.firstOrNull { it.seasonNumber == season }
    if (existing?.episodes?.any { it.episodeNumber == number } == true) return guide
    val episode = SeriesGuideEpisode(
        detailsUrl = release.detailsUrl, episodeId = null, seasonNumber = season, episodeNumber = number,
        episodeTitleRu = release.episodeTitleRu, releaseDateRu = release.releaseDateRu, isWatched = release.isWatched,
    )
    val updated = if (existing == null) {
        (guide.seasons + SeriesGuideSeason(season, listOf(episode))).sortedByDescending { it.seasonNumber }
    } else {
        guide.seasons.map { if (it === existing) it.copy(episodes = it.episodes + episode) else it }
    }
    return guide.copy(seasons = updated)
}
