package com.kraat.lostfilmnewtv.data.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LostFilmArtworkTest {
    @Test
    fun artworkFromKnownMirrorsIsLoadedOnSelectedMirror() {
        val path = "/Static/Images/123/Posters/image_s2.jpg"
        assertEquals("https://www.lostfilm.tv$path", lostFilmArtworkUrl("https://www.lostfilm.today$path", LostFilmBaseUrl.TV))
        assertEquals("https://www.lostfilm.today$path", lostFilmArtworkUrl("https://www.lostfilm.tv$path", LostFilmBaseUrl.TODAY))
        assertEquals("https://www.lostfilm.download$path", lostFilmArtworkUrl("https://www.lostfilm.today$path", LostFilmBaseUrl.DOWNLOAD))
        assertEquals("https://www.lostfilm.tv$path", lostFilmArtworkUrl("https://lostfilm.download$path", LostFilmBaseUrl.TV))
        assertNull(lostFilmArtworkUrl("https://other.example$path", LostFilmBaseUrl.TV))
    }

    @Test
    fun downloadMirrorArtworkIsRebasedBothWays() {
        val path = "/Static/Images/123/Posters/image_s2.jpg"
        assertEquals("https://www.lostfilm.download$path", lostFilmArtworkUrl("https://www.lostfilm.today$path", LostFilmBaseUrl.DOWNLOAD))
        assertEquals("https://www.lostfilm.download$path", lostFilmArtworkUrl("https://www.lostfilm.tv$path", LostFilmBaseUrl.DOWNLOAD))
        assertEquals("https://www.lostfilm.today$path", lostFilmArtworkUrl("https://www.lostfilm.download$path", LostFilmBaseUrl.TODAY))
        assertEquals("https://www.lostfilm.tv$path", lostFilmArtworkUrl("https://lostfilm.download$path", LostFilmBaseUrl.TV))
        assertNull(lostFilmArtworkUrl("https://other.example$path", LostFilmBaseUrl.DOWNLOAD))
    }

    @Test
    fun oldLinksFollowDownloadMirror() {
        val saved = LostFilmBaseUrl.get()
        try {
            LostFilmBaseUrl.set(LostFilmBaseUrl.DOWNLOAD)
            assertEquals("https://www.lostfilm.download/series/Test/seasons?x=1", resolveUrl("https://www.lostfilm.today/series/Test/seasons?x=1"))
            assertEquals("https://www.lostfilm.download/series/Test/", resolveUrl("https://www.lostfilm.tv/series/Test/"))
            assertEquals("https://www.lostfilm.download/new/", resolveUrl("/new/"))
            assertEquals("https://n.tracktor.site/path", resolveUrl("https://n.tracktor.site/path"))
            LostFilmBaseUrl.set(LostFilmBaseUrl.TODAY)
            assertEquals("https://www.lostfilm.today/series/Test/", resolveUrl("https://www.lostfilm.download/series/Test/"))
        } finally {
            LostFilmBaseUrl.set(saved)
        }
    }

    @Test
    fun previewKeepsTheOriginalImageAsFallbackAndUsesAFullSizeBackdrop() {
        val source = "/Static/Images/123/Posters/image_s2.jpg"
        assertEquals("$BASE_URL/Static/Images/123/Posters/t_shmoster_s2.jpg", lostFilmPortraitUrl(source, false, true))
        assertEquals("$BASE_URL/Static/Images/123/Posters/poster.jpg", lostFilmBackdropUrl(source))
        assertNull(lostFilmPortraitUrl("/Static/Images/123/Posters/image.jpg", false, true))
    }

    @Test
    fun scheduleUpgradesListIconsToSeasonPreviewAndKeepsSeriesFallback() {
        val directory = "$BASE_URL/Static/Images/894/Posters/"
        assertEquals(
            listOf("${directory}t_shmoster_s2.jpg", "${directory}image_s2.jpg", "${directory}image.jpg"),
            lostFilmSchedulePreviewUrls("${directory}icon.jpg", seasonNumber = 2),
        )
        assertEquals(
            listOf("${directory}image.jpg"),
            lostFilmSchedulePreviewUrls("${directory}icon.jpg", seasonNumber = null),
        )
        assertEquals("${directory}t_shmoster_s2.jpg",
            lostFilmSchedulePreviewUrls("${directory}image.jpg", seasonNumber = 2).first())
        assertEquals(emptyList<String>(), lostFilmSchedulePreviewUrls("${directory}image_s2.jpg", seasonNumber = 2))
    }

    @Test
    fun knownOldCatalogAddressesFollowTheNewMirrorWithoutRewritingExternalLinks() {
        val saved = LostFilmBaseUrl.get()
        try {
            LostFilmBaseUrl.set(LostFilmBaseUrl.TV)
            assertEquals("https://www.lostfilm.tv/series/Test/seasons?x=1", resolveUrl("https://www.lostfilm.today/series/Test/seasons?x=1"))
            assertEquals("https://www.lostfilm.tv/series/Test/seasons?x=1", resolveUrl("https://lostfilm.download/series/Test/seasons?x=1"))
            LostFilmBaseUrl.set(LostFilmBaseUrl.DOWNLOAD)
            assertEquals("https://www.lostfilm.download/series/Test/seasons?x=1", resolveUrl("https://www.lostfilm.tv/series/Test/seasons?x=1"))
            assertEquals("https://n.tracktor.site/path", resolveUrl("https://n.tracktor.site/path"))
        } finally {
            LostFilmBaseUrl.set(saved)
        }
    }
}
