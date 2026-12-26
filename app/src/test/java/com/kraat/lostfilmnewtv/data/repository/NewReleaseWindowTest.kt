package com.kraat.lostfilmnewtv.data.repository

import com.kraat.lostfilmnewtv.data.parser.LostFilmBaseUrl
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class NewReleaseWindowTest {
    @Test
    fun boundedToKnownPages_andNoRepeatsAtRestOrOnReverse() = runTest {
        val window = NewReleaseWindow(this)
        val server = LostFilmBaseUrl.selection
        window.recordLimit(server, 6)
        val calls = ConcurrentLinkedQueue<Int>()
        fun preload(after: Int) = window.prepareAfter(after, server) { calls.add(it); "page $it" }
        preload(1)
        assertNull(window.take(2))
        window.focus(0)
        preload(2)
        assertEquals("page 3", window.take(3)?.await())
        assertNull(window.take(4))
        window.focus(1)
        preload(3)
        preload(3)
        window.focus(0)
        preload(4)
        for (page in 4..6) assertEquals("page $page", window.take(page)?.await())
        assertEquals(listOf(3, 4, 5, 6), calls.sorted())
        window.focus(1)
        preload(6)
        assertNull(window.take(7))
    }

    @Test
    fun failedSpeculationIsNotRetriedAfterReversingOrSwitchingServer() = runTest {
        val window = NewReleaseWindow(this)
        val server = LostFilmBaseUrl.selection
        window.recordLimit(server, 10)
        window.focus(4)
        window.prepareAfter(2, server) { throw IOException() }
        val third = window.take(3)
        window.focus(3)
        window.focus(3)
        assertNull(third?.await())
        assertFalse(window.stillNeeded(server))
        window.focus(4)
        assertTrue(window.stillNeeded(server))
        assertFalse(window.stillNeeded(server.copy()))
    }

    @Test
    fun shortFirstRowOnlyPrimesTwoConfirmedFollowingPages() = runTest {
        val window = NewReleaseWindow(this)
        val server = LostFilmBaseUrl.selection
        window.shortFirstPage()
        window.prepareAfter(2, server) { error("Unknown page should not be fetched") }
        window.recordLimit(server, 12)
        window.prepareAfter(2, server) { "preview $it" }
        window.prepareAfter(2, server) { error("Already requested") }
        assertEquals("preview 3", window.take(3)?.await())
        assertEquals("preview 4", window.take(4)?.await())
        assertNull(window.take(5))
        window.reset()
        window.prepareAfter(4, server) { error("Should stop outside the rail") }
        assertNull(window.take(5))
    }

    @Test
    fun doesNotUseResponsesFromAnOldMirrorOrKeepFailedPage() = runTest {
        val window = NewReleaseWindow(this)
        val server = LostFilmBaseUrl.selection
        window.recordLimit(server, 20)
        window.focus(0)
        window.focus(1)
        window.prepareAfter(2, server) { if (it == 3) throw IOException() else "cached" }
        assertNull(window.take(3)?.await())
        assertNull(window.take(6))
        window.prepareAfter(6, server) { "old" }
        try {
            LostFilmBaseUrl.set(LostFilmBaseUrl.TV, automatic = false)
            assertNull(window.take(7))
            window.prepareAfter(7, server) { error("old mirror was requested") }
            assertNull(window.take(8))
        } finally {
            LostFilmBaseUrl.set(server.url, server.automatic)
        }
    }
}
