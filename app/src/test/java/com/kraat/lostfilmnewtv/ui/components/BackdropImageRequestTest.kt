package com.kraat.lostfilmnewtv.ui.components

import com.kraat.lostfilmnewtv.data.parser.BASE_URL
import org.junit.Assert.assertEquals
import org.junit.Test

class BackdropImageRequestTest {
    @Test
    fun choosesBackdropResolutionUpToFullHd() {
        val image = "https://image.tmdb.org/t/p/w780/backdrop.jpg"
        assertEquals("https://image.tmdb.org/t/p/w1280/backdrop.jpg", backdropUrlForDisplay(image, 1280, 720))
        assertEquals("https://image.tmdb.org/t/p/w1920/backdrop.jpg", backdropUrlForDisplay(image, 1920, 1080))
        assertEquals("https://image.tmdb.org/t/p/w1920/backdrop.jpg", backdropUrlForDisplay(image, 3840, 2160))
        val oldCachedUrl = "https://image.tmdb.org/t/p/original/backdrop.jpg"
        assertEquals("https://image.tmdb.org/t/p/w1920/backdrop.jpg", backdropUrlForDisplay(oldCachedUrl, 3840, 2160))
        assertEquals(
            "https://auth.example.com/api/tmdb/t/p/w1920/backdrop.jpg?v=1",
            backdropUrlForDisplay("https://auth.example.com/api/tmdb/t/p/w1280/backdrop.jpg?v=1", 1920, 1080),
        )
    }

    @Test
    fun preservesOtherProviders() {
        listOf(
            "https://st.kp.yandex.net/images/film_iphone/123.jpg",
            "https://lostfilm.today/posters/123.jpg",
            "https://other.example.com/t/p/w780/poster.jpg",
        ).forEach { assertEquals(it, backdropUrlForDisplay(it, 1920, 1080)) }
    }

    @Test
    fun usesTheSeriesBannerForCachedLostFilmThumbnails() {
        val directory = "$BASE_URL/Static/Images/123/Posters"
        assertEquals("$directory/poster.jpg", backdropUrlForDisplay("$directory/image_s2.jpg", 1920, 1080))
        assertEquals("$directory/poster.jpg", backdropUrlForDisplay("$directory/poster_s2.jpg", 1920, 1080))
        assertEquals("$directory/e_2_1.jpg", backdropUrlForDisplay("$directory/e_2_1.jpg", 1920, 1080))
    }
}
