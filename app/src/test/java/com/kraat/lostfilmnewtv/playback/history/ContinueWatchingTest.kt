package com.kraat.lostfilmnewtv.playback.history

import com.kraat.lostfilmnewtv.data.model.SeriesGuide
import com.kraat.lostfilmnewtv.data.model.SeriesGuideEpisode
import com.kraat.lostfilmnewtv.data.model.SeriesGuideSeason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import com.kraat.lostfilmnewtv.data.repository.SeriesGuideResult
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest

class ContinueWatchingTest {
    @Test
    fun startsAfterLatestSeriesEpisodeAndSkipsUnavailableAndWatchedEpisodes() {
        val anchor = history(episode(1, 1).detailsUrl)
        val locallyCompleted = history(episode(2, 1).detailsUrl.replace("example.org", "mirror.example.org"), true)
        val next = episode(2, 2)
        val history = listOf(history("https://example.org/movies/a-film"), anchor, locallyCompleted)
        val guide = guide(
            SeriesGuideSeason(2, listOf(episode(2, 3), next, episode(2, 1))),
            SeriesGuideSeason(1, listOf(
                episode(1, 1),
                episode(1, 2).copy(isWatched = true),
                episode(1, 3).copy(isAvailable = false),
                episode(1, 999),
            )),
        )

        assertEquals(anchor, history.latestUnfinishedSeriesEpisode())
        assertEquals(next, guide.nextUnwatchedEpisode(anchor.detailsUrl, history))
    }

    @Test
    fun doesNotReturnEarlierEpisodesAfterFinishingASeries() {
        val anchor = history(episode(1, 2).detailsUrl)
        val guide = guide(SeriesGuideSeason(1, listOf(episode(1, 1), episode(1, 2))))
        assertNull(guide.nextUnwatchedEpisode(anchor.detailsUrl, listOf(anchor)))
        assertNull(listOf(history("https://example.org/movies/a-film")).latestUnfinishedSeriesEpisode())
    }

    @Test
    fun continueSelectsTheInterruptedEpisodeWithItsSavedPosition() {
        val interrupted = history(episode(1, 3).detailsUrl).copy(positionMs = 120_000)
        val finished = history(episode(2, 1).detailsUrl, completed = true)
        val history = listOf(finished, interrupted)

        assertEquals(interrupted, history.latestUnfinishedSeriesEpisode())
        assertEquals(120_000L, history.latestUnfinishedSeriesEpisode()?.positionMs)
        assertNull(listOf(finished).latestUnfinishedSeriesEpisode())
    }

    @Test
    fun seriesCardResumesOnlyItsOwnUnfinishedEpisodeAcrossMirrors() {
        val other = history("https://example.org/series/a-series-2026/season_1/episode_1")
        val finished = history(episode(2, 1).detailsUrl, completed = true)
        val unfinished = history(episode(1, 3).detailsUrl).copy(positionMs = 180_000)
        val timeline = listOf(other, finished, unfinished)

        assertEquals(other, timeline.latestUnfinishedSeriesEpisode())
        assertEquals(unfinished, timeline.latestUnfinishedSeriesEpisode("https://mirror.example.org/series/a-series/"))
        assertNull(timeline.latestUnfinishedSeriesEpisode("https://mirror.example.org/series/never-started/"))
        assertNull(timeline.latestUnfinishedSeriesEpisode("https://example.org/movies/a-series"))
    }

    @Test
    fun resumeLabelShowsTheEpisodeAndElapsedPlaybackTime() {
        val entry = history(episode(2, 4).detailsUrl + "/?from=history")
        assertEquals("S02E04 · 18:42", entry.copy(positionMs = 1_122_500).episodeAndPositionLabel())
        assertEquals("S02E04 · 1:01:02", entry.copy(positionMs = 3_662_000).episodeAndPositionLabel())
        assertEquals("S02E04", entry.episodeAndPositionLabel())
        assertEquals("S02E04", entry.copy(positionMs = 0).episodeAndPositionLabel())
        assertNull(history("https://example.org/movies/a-film").episodeAndPositionLabel())
    }

    @Test fun autoPlayUsesTheNextEpisodeEvenOnRewatchWithoutWaitingForEnrichment() = runTest {
        val next = episode(1, 2).copy(isWatched = true)
        val updates = flow {
            emit(SeriesGuideResult.Success(guide(SeriesGuideSeason(1, listOf(episode(1, 999), next)))))
            error("Must not wait for artwork")
        }
        assertEquals(next, updates.nextInSequence(episode(1, 1).detailsUrl))
    }

    @Test fun waitsForFreshGuideBeforeChangingSeasonsAndNeverSkipsAGap() = runTest {
        val current = episode(1, 3)
        val next = episode(1, 4)
        val premiere = episode(2, 1)
        val cached = SeriesGuideResult.Success(guide(SeriesGuideSeason(1, listOf(current, episode(1, 999))),
            SeriesGuideSeason(2, listOf(premiere))))
        fun updated(row: SeriesGuideEpisode) = SeriesGuideResult.Success(guide(SeriesGuideSeason(1, listOf(current, row)),
            SeriesGuideSeason(2, listOf(premiere))))
        assertEquals(premiere, flowOf(cached).nextInSequence(current.detailsUrl))
        assertEquals(next, flowOf(cached, updated(next)).nextInSequence(current.detailsUrl))
        assertNull(flowOf(cached, updated(next.copy(isAvailable = false))).nextInSequence(current.detailsUrl))
        assertNull(flowOf(updated(episode(1, 5))).nextInSequence(current.detailsUrl))
        assertNull(flowOf(cached).nextInSequence(premiere.detailsUrl))
    }

    private fun episode(season: Int, number: Int) = SeriesGuideEpisode(
        detailsUrl = "https://example.org/series/a-series/season_${season}/episode_$number",
        episodeId = null,
        seasonNumber = season,
        episodeNumber = number,
        episodeTitleRu = null,
        releaseDateRu = "",
        isWatched = false,
    )

    private fun history(url: String, completed: Boolean = false) = PlaybackHistoryEntry(
        detailsUrl = url, title = "Release", startedAt = 1L, completed = completed,
    )

    private fun guide(vararg seasons: SeriesGuideSeason) = SeriesGuide(
        seriesTitleRu = "Series", posterUrl = null, selectedEpisodeDetailsUrl = null, seasons = seasons.toList(),
    )
}
