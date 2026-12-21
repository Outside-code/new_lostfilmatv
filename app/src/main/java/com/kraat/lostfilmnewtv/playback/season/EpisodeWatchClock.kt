package com.kraat.lostfilmnewtv.playback.season

/** Counts active time only. Seeking and the media timestamp never advance this clock. */
internal class EpisodeWatchClock {
    var episode = -1
        private set
    private var accumulated = 0L
    private var started: Long? = null

    fun select(index: Int, elapsed: Long = 0L) {
        episode = index
        accumulated = elapsed.coerceIn(0L, THRESHOLD_MS)
        started = null
    }

    fun elapsed(now: Long): Long =
        accumulated + (started?.let { (now - it).coerceAtLeast(0L) } ?: 0L)

    fun update(playing: Boolean, now: Long): Long {
        accumulated = elapsed(now)
        started = now.takeIf { playing && accumulated < THRESHOLD_MS }
        return (THRESHOLD_MS - accumulated).coerceAtLeast(0L)
    }

    companion object {
        const val THRESHOLD_MS = 60_000L
    }
}
