package com.kraat.lostfilmnewtv.ui.guide

import com.kraat.lostfilmnewtv.data.model.SeriesGuideEpisode
import com.kraat.lostfilmnewtv.data.model.SeriesGuideSeason
import com.kraat.lostfilmnewtv.playback.season.awaitTorrentStreamUrl
import com.kraat.lostfilmnewtv.playback.season.playbackEpisodes
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class SeasonPlaylistTest {
    @Test fun playlistOrdersAvailableEpisodesAndExcludesUpcomingAndSeasonPacks() {
        fun episode(n: Int, available: Boolean = true) = SeriesGuideEpisode(
            "https://www.lostfilm.today/series/Test/season_1/episode_$n/", null, 1, n, null, "", false, available,
        )
        val season = SeriesGuideSeason(1, listOf(episode(4, false), episode(3), episode(1), episode(2), episode(2), episode(999)))
        assertEquals(listOf(1, 2, 3), season.playbackEpisodes().map { it.episodeNumber })
    }
    @Test fun streamSelectsFullVideoInsteadOfSubtitlesAndSample() = runTest {
        val response = """{"hash":"1234567890123456789012345678901234567890","file_stats":[
          {"id":1,"path":"Sample/sample.mkv","length":100},
          {"id":2,"path":"Show.S01E01.1080p.mkv","length":2000000},
          {"id":3,"path":"Show.srt","length":3000000}
        ]}"""
        val url = awaitTorrentStreamUrl("http://127.0.0.1:8090", response) { error("Video is already available") }
        assertTrue(url.contains("/stream/Show.S01E01.1080p.mkv"))
        assertTrue(url.contains("index=2"))
        assertTrue(url.contains("play="))
        assertEquals(url, awaitTorrentStreamUrl("http://127.0.0.1:8090", "[$response]") { error("Video is already available") })
    }
    @Test(expected = IOException::class) fun missingVideoDoesNotProduceUnplayableLink() = runTest {
        val emptyTorrent = """{"hash":"1234567890123456789012345678901234567890","file_stats":[]}"""
        awaitTorrentStreamUrl("http://127.0.0.1:8090", emptyTorrent) { emptyTorrent }
        Unit
    }

    @Test fun waitsForFilesWhenTorrServeReturnsOnlyTheHashAtFirst() = runTest {
        val hash = "1234567890123456789012345678901234567890"
        val added = """{"hash":"$hash","file_stats":[]}"""
        val ready = """{"hash":"$hash","file_stats":[{"id":1,"path":"episode.mkv","length":200000}]}"""
        val requests = mutableListOf<String>()
        val url = awaitTorrentStreamUrl("http://127.0.0.1:8090", added) { requested ->
            requests += requested
            if (requests.size == 1) added else ready
        }

        assertEquals(listOf(hash, hash), requests)
        assertTrue(url.contains("/stream/episode.mkv"))
    }

    private val westworld = """{"hash":"1234567890123456789012345678901234567890","file_stats":[
        {"id":5,"path":"Westworld/Westworld.S01E05.1080p.mkv","length":5000},
        {"id":1,"path":"Westworld/Westworld.S01E01.1080p.mkv","length":3700},
        {"id":2,"path":"Westworld/Westworld.S01E02.1080p.mkv","length":3300}]}"""

    @Test fun seasonPackUsesRequestedEpisodeInsteadOfLargestFile() = runTest {
        for (number in listOf(1, 2, 5)) {
            val url = awaitTorrentStreamUrl("http://127.0.0.1:8090", westworld, 1, number) { error("ready") }
            assertTrue(url.contains("S01E0$number.1080p"))
            assertTrue(url.contains("index=$number"))
        }
    }

    @Test(expected = IOException::class) fun neverStartWrongSeason() = runTest {
        awaitTorrentStreamUrl("http://127.0.0.1:8090", westworld, 2, 1) { westworld }
        Unit
    }
    @Test fun videoDimensionsAreNotEpisodeNumbers() = runTest {
        val response = """{"hash":"1234567890123456789012345678901234567890","file_stats":[
            {"id":1,"path":"Show.1280x720.mkv","length":1000}]}"""
        val url = awaitTorrentStreamUrl("http://127.0.0.1:8090", response, 1, 2) { error("ready") }
        assertTrue(url.contains("index=1"))
    }
}
