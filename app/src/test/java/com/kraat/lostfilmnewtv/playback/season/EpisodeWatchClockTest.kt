package com.kraat.lostfilmnewtv.playback.season

import org.junit.Assert.assertEquals
import org.junit.Test

class EpisodeWatchClockTest {
    @Test fun markAtSixtySecondsOfActivePlaybackOnly() {
        val clock = EpisodeWatchClock()
        clock.select(0)
        assertEquals(60_000L, clock.update(false, 50_000))
        assertEquals(60_000L, clock.update(true, 80_000))
        assertEquals(40_000L, clock.update(false, 100_000))
        assertEquals(40_000L, clock.update(true, 1_000_000))
        assertEquals(1L, clock.update(true, 1_039_999))
        assertEquals(0L, clock.update(false, 1_040_000))
        clock.select(1)
        assertEquals(60_000L, clock.update(true, 1_041_000))
    }

    @Test fun restoringThePlayerKeepsElapsedTimeWithoutCountingTimeAway() {
        val clock = EpisodeWatchClock()
        clock.select(0, 37_000)
        assertEquals(23_000L, clock.update(true, 600_000))
        assertEquals(0L, clock.update(true, 623_000))
    }
}
