package com.kraat.lostfilmnewtv

import org.junit.Assert.assertEquals
import org.junit.Test

class AppShellSmokeTest {
    @Test
    fun applicationId_matchesPublishedApp() {
        assertEquals("com.outside.lostfilmnewtv", BuildConfig.APPLICATION_ID)
    }
}
