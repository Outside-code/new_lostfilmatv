package com.kraat.lostfilmnewtv.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PosterPrefetchTest {
    @Test
    fun reversingPrioritizesThePreviousTwoCoversWithinTheSameBudget() {
        assertEquals(listOf(16, 17, 9, 18, 8, 19, 20), posterPrefetchIndices(10, 15, 40, 7, false))
        assertEquals(listOf(9, 8, 16, 7, 17, 6, 5), posterPrefetchIndices(10, 15, 40, 7, true))
    }

    @Test
    fun edgesNeverRequestVisibleOrMissingCards() {
        for (budget in listOf(6, 7, 10, null)) {
            for (reverse in listOf(true, false)) {
                for (first in 0..29) {
                    val last = minOf(first + 5, 29)
                    val indices = posterPrefetchIndices(first, last, 30, budget, reverse)
                    assertTrue(indices.all { it in 0..29 && it !in first..last })
                    assertTrue(indices.size <= (budget ?: 18))
                    assertEquals(indices.size, indices.distinct().size)
                }
            }
        }
        assertTrue(posterPrefetchIndices(0, 0, 1, 7, true).isEmpty())
    }
}
