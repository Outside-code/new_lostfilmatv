package com.kraat.lostfilmnewtv.navigation

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.kraat.lostfilmnewtv.SERIES_ONLY
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppLaunchTargetTest {
    @Test
    fun createDetailsIntent_roundTripsDetailsUrl() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val detailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"

        val intent = AppLaunchTarget.createDetailsIntent(context, detailsUrl)

        assertEquals(detailsUrl, AppLaunchTarget.parseDetailsUrl(intent))
    }

    @Test
    fun historyAndLauncherKeepExactEpisodeInPreviewGuide() {
        for (domain in listOf("lostfilm.tv", "lostfilm.today", "lostfilm.download")) {
            val url = "https://www.$domain/series/Westworld/season_1/episode_6/"
            for (authenticated in listOf(false, true)) {
                val expected = if (SERIES_ONLY) AppDestination.SeriesGuide.createRoute(url)
                    else AppDestination.Details.createRoute(url, authenticated)
                assertEquals(expected, releaseRoute(url, authenticated))
            }
        }
    }

    @Test
    fun movieRoutesKeepDetailsScreen() {
        val url = "https://www.lostfilm.today/movies/Test/"
        assertEquals(AppDestination.Details.createRoute(url, true), releaseRoute(url, true))
    }
}
