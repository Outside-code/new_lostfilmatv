package com.kraat.lostfilmnewtv.ui.history

import com.kraat.lostfilmnewtv.playback.history.PlaybackHistoryEntry
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackHistoryCalendarTest {
    private val zone = ZoneId.of("Europe/Moscow")
    private val entry = PlaybackHistoryEntry(
        "https://www.lostfilm.download/series/Westworld/season_1/episode_6/",
        "Мир Дикого Запада", subtitle = "Сезон 1 · серия 6 · Противник",
        startedAt = Instant.parse("2026-12-19T21:15:00Z").toEpochMilli(), positionMs = 124000,
    )
    private val prior = entry.copy(
        detailsUrl = entry.detailsUrl.replace("episode_6", "episode_5"),
        startedAt = entry.startedAt - 3600000, subtitle = "S01E05", completed = true,
    )

    @Test fun daysFollowLocalMidnightAndNewestEpisodeOpensByOriginalUrl() {
        val data = historyCalendarData(listOf(prior, entry), false, zone)
        assertEquals(listOf(LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 19)), data.days.map { it.date })
        val episode = data.days.first().items.single()
        assertEquals(entry.detailsUrl, episode.targetUrl)
        assertEquals("Противник", episode.episodeTitle)
        assertEquals("00:15 · Остановка на 2:04", data.captions[entry.detailsUrl])
        assertEquals("23:15 · ✓ Досмотрено", data.captions[prior.detailsUrl])
    }

    @Test fun unfinishedFilterDropsEmptyDatesAndHidesUnknownTime() {
        val data = historyCalendarData(listOf(prior, entry.copy(positionMs = 0)), true, zone)
        assertEquals(entry.detailsUrl, data.days.single().items.single().targetUrl)
        assertEquals("00:15 · Запущено", data.captions[entry.detailsUrl])
        assertTrue(historyCalendarData(listOf(prior), true, zone).days.isEmpty())
    }
}
