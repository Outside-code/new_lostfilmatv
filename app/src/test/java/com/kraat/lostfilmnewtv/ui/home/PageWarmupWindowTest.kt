package com.kraat.lostfilmnewtv.ui.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageWarmupWindowTest {
    @Test
    fun shortFeedCanBridgeTwoDuplicatePagesOnlyOnForwardProgress() {
        val window = PageWarmupWindow()
        assertTrue(window.advance(0, 3, true))
        assertFalse(window.advance(0, 4, true))
        assertTrue(window.advance(1, 4, true))
        assertFalse(window.advance(1, 4, true))
        assertTrue(window.advance(1, 5, true))
        assertTrue(window.advance(1, 6, true))
        assertFalse(window.advance(1, 7, true))
        assertFalse(window.advance(0, 7, true))
        assertTrue(window.advance(2, 7, true))
        assertFalse(window.advance(2, 8, false))
    }

    @Test
    fun newPageWithoutForwardMovementCannotTriggerAnotherRequest() {
        val window = PageWarmupWindow()
        assertTrue(window.advance(10, 4))
        assertFalse(window.advance(10, 5))
        assertFalse(window.advance(9, 5))
        assertFalse(window.advance(10, 5))
        assertTrue(window.advance(11, 5))
        assertFalse(window.advance(12, 5))
        assertTrue(window.advance(0, 2))
    }
}
