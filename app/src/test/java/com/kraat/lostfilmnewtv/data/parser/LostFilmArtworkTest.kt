package com.kraat.lostfilmnewtv.data.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LostFilmArtworkTest {
    @Test
    fun artworkFromEitherMirrorIsLoadedOnSelectedMirror() {
        val path = "/Static/Images/123/Posters/image_s2.jpg"
        assertEquals("https://www.lostfilm.tv$path", lostFilmArtworkUrl("https://www.lostfilm.today$path", LostFilmBaseUrl.TV))
        assertEquals("https://www.lostfilm.today$path", lostFilmArtworkUrl("https://www.lostfilm.tv$path", LostFilmBaseUrl.TODAY))
        assertNull(lostFilmArtworkUrl("https://other.example$path", LostFilmBaseUrl.TV))
    }

    @Test
    fun previewKeepsTheOriginalImageAsFallbackAndUsesAFullSizeBackdrop() {
        val source = "/Static/Images/123/Posters/image_s2.jpg"
        assertEquals("$BASE_URL/Static/Images/123/Posters/t_shmoster_s2.jpg", lostFilmPortraitUrl(source, false, true))
        assertEquals("$BASE_URL/Static/Images/123/Posters/poster_s2.jpg", lostFilmBackdropUrl(source))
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
        assertEquals(emptyList<String>(), lostFilmSchedulePreviewUrls("${directory}image_s2.jpg", seasonNumber = 2))
    }

    @Test
    fun knownOldCatalogAddressesFollowTheNewMirrorWithoutRewritingExternalLinks() {
        val saved = LostFilmBaseUrl.get()
        try {
            LostFilmBaseUrl.set(LostFilmBaseUrl.TV)
            assertEquals("https://www.lostfilm.tv/series/Test/seasons?x=1", resolveUrl("https://www.lostfilm.today/series/Test/seasons?x=1"))
            assertEquals("https://n.tracktor.site/path", resolveUrl("https://n.tracktor.site/path"))
        } finally {
            LostFilmBaseUrl.set(saved)
        }
    }
}
