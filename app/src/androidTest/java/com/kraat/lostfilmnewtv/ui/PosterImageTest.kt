package com.kraat.lostfilmnewtv.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import coil.request.ImageRequest
import com.kraat.lostfilmnewtv.ui.components.PosterImage
import com.kraat.lostfilmnewtv.ui.theme.LostFilmTheme
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PosterImageTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun portraitRendersAndLandscapeStaysHiddenEvenWhenCached() {
        val loaded = AtomicInteger()
        val portrait = imageRequest(80, 120, Color.Green, loaded)
        val landscape = imageRequest(120, 80, Color.Red, loaded)
        val square = imageRequest(80, 80, Color.Blue, loaded)
        fun slot(tag: String) = Modifier.size(65.dp, 96.dp).background(Color.Black).testTag(tag)

        composeRule.setContent {
            LostFilmTheme {
                Row {
                    PosterImage(portrait, null, slot("portrait"), placeholderTitle = "Портрет")
                    PosterImage(landscape, null, slot("landscape"), placeholderTitle = "Фильм")
                    PosterImage(null, null, slot("cached"), cachedThumbnail = landscape, placeholderTitle = "Фильм")
                    PosterImage(square, null, slot("square"), placeholderTitle = "Фильм")
                    PosterImage(square, null, slot("schedule"), allowSquare = true, placeholderTitle = "Расписание")
                }
            }
        }
        composeRule.waitUntil(timeoutMillis = 10_000) { loaded.get() >= 5 }
        composeRule.waitForIdle()

        assertEquals(Color.Green, centerPixel("portrait"))
        assertEquals(Color.Black, centerPixel("landscape"))
        assertEquals(Color.Black, centerPixel("cached"))
        assertEquals(Color.Black, centerPixel("square"))
        assertEquals(Color.Blue, centerPixel("schedule"))
    }

    private fun imageRequest(width: Int, height: Int, color: Color, loaded: AtomicInteger): ImageRequest {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color.toArgb())
        return ImageRequest.Builder(composeRule.activity)
            .data(bitmap)
            .listener(onSuccess = { _, _ -> loaded.incrementAndGet() })
            .build()
    }

    private fun centerPixel(tag: String): Color {
        val pixels = composeRule.onNodeWithTag(tag).captureToImage().toPixelMap()
        return pixels[pixels.width / 2, pixels.height / 2]
    }
}
