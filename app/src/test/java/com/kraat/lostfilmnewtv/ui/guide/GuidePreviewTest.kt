package com.kraat.lostfilmnewtv.ui.guide

import com.kraat.lostfilmnewtv.SERIES_ONLY
import com.kraat.lostfilmnewtv.data.model.SeriesGuideEpisode
import com.kraat.lostfilmnewtv.data.model.SeriesGuideSeason
import com.kraat.lostfilmnewtv.playback.season.awaitTorrentStreamUrl
import com.kraat.lostfilmnewtv.playback.season.torrServeFailure
import com.kraat.lostfilmnewtv.ui.home.HomeFeedMode
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GuidePreviewTest {
    private val base = "http://127.0.0.1:8090"
    private val batch = """{"hash":"1234567890123456789012345678901234567890","file_stats":[
        {"id":5,"path":"Season 1/01.mkv","length":5000},
        {"id":2,"path":"Season 1/02.mkv","length":2000}]}"""

    @Test fun seasonPacksCannotLeaveAnEmptySelectedSeasonInPreview() {
        val pack = SeriesGuideEpisode("pack", null, 2, 999, null, "", false)
        val episode = SeriesGuideEpisode("episode", null, 1, 1, null, "", false)
        val seasons = listOf(SeriesGuideSeason(2, listOf(pack)), SeriesGuideSeason(1, listOf(episode)))
        assertEquals(if (SERIES_ONLY) listOf(seasons.last()) else seasons, seasons.visibleSeasons())
    }

    @Test fun distinguishesMissingAndRejectedCredentialsFromServerErrors() {
        for (code in listOf(401, 403)) {
            assertTrue(torrServeFailure(code, false).displayText.contains("Введите логин"))
            assertTrue(torrServeFailure(code, true).displayText.contains("отклонил"))
        }
        assertTrue(torrServeFailure(503, false).displayText.contains("503"))
    }

    @Test fun handlesNullFileStatsDuringStartup() = runTest {
        val pending = batch.substringBefore("[") + "null}"
        val url = awaitTorrentStreamUrl(base, pending, 1, 2) { batch }
        assertTrue(url.contains(if (SERIES_ONLY) "index=2" else "index=5"))
    }

    @Test fun newReleasesRouteToTheSameGuideAsSeriesInPreview() {
        assertTrue(HomeFeedMode.Series.opensGuide())
        assertEquals(SERIES_ONLY, HomeFeedMode.AllNew.opensGuide())
    }

    @Test fun previewPicksRequestedFileEvenWhenAnotherOneIsLarger() = runTest {
        val url = awaitTorrentStreamUrl(base, batch, 1, 2) { error("Already ready") }
        assertTrue(url.contains(if (SERIES_ONLY) "index=2" else "index=5"))
    }

    @Test fun previewRefusesAmbiguousPacksWithoutPollingOrLaunchingTheLargestFile() = runTest {
        val files = batch.replace("01.mkv", "A.mkv").replace("02.mkv", "B.mkv")
        val result = runCatching { awaitTorrentStreamUrl(base, files, 1, 2) { error("Already ready") } }
        assertEquals(SERIES_ONLY, result.exceptionOrNull() is IOException)
    }
}
