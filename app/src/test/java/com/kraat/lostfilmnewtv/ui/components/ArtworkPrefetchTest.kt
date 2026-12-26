package com.kraat.lostfilmnewtv.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkPrefetchTest {
    @Test
    fun changesDirectionWithoutReloadingVisibleImages() {
        assertEquals(listOf(8, 9, 2), adjacentArtwork(3, 7, 11, false))
        assertEquals(listOf(2, 1, 8), adjacentArtwork(3, 7, 11, true))
        assertEquals(listOf(8), adjacentArtwork(9, 10, 11, false))
        assertEquals(listOf(4), adjacentArtwork(0, 3, 11, true))
        assertTrue(adjacentArtwork(0, 3, 4, false).isEmpty())
        assertTrue(adjacentArtwork(4, 7, 2, true).isEmpty())
        assertTrue(adjacentArtwork(0, -1, 0, false).isEmpty())
    }
}
