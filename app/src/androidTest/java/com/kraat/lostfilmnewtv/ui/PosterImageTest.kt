package com.kraat.lostfilmnewtv.ui

import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.input.InputMode
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import coil3.request.ImageRequest
import com.kraat.lostfilmnewtv.ui.components.PosterImage
import com.kraat.lostfilmnewtv.ui.components.BackdropImage
import com.kraat.lostfilmnewtv.ui.theme.LostFilmTheme
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PosterImageTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>(ComposeUiTestConfig(inputMode = InputMode.Keyboard))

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
                    PosterImage(null, null, slot("cached"), thumbnailRequest = landscape, placeholderTitle = "Фильм")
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

    @Test
    fun portraitPreviewGivesWayToTheFullPoster() {
        val previewLoaded = AtomicInteger()
        val fullLoaded = AtomicInteger()
        val preview = imageRequest(120, 160, Color.Blue, previewLoaded)
        val full = mutableStateOf<ImageRequest?>(null)
        composeRule.setContent {
            LostFilmTheme {
                PosterImage(
                    model = full.value,
                    contentDescription = null,
                    modifier = Modifier.size(65.dp, 96.dp).testTag("season"),
                    thumbnailRequest = preview,
                )
            }
        }
        composeRule.waitUntil(timeoutMillis = 10_000) { previewLoaded.get() > 0 }
        assertEquals(Color.Blue, centerPixel("season"))
        composeRule.runOnIdle { full.value = imageRequest(300, 450, Color.Green, fullLoaded) }
        composeRule.waitUntil(timeoutMillis = 10_000) { fullLoaded.get() > 0 }
        assertEquals(Color.Green, centerPixel("season"))
    }

    @Test
    fun backdropKeepsTheLastImageUntilAnotherSucceeds() {
        val loaded = AtomicInteger()
        val failed = AtomicInteger()
        val request = mutableStateOf(imageRequest(160, 90, Color.Green, loaded))
        composeRule.setContent {
            BackdropImage(request.value, Modifier.size(150.dp, 85.dp).testTag("backdrop"))
        }
        composeRule.waitUntil(timeoutMillis = 10_000) { loaded.get() == 1 }
        assertEquals(Color.Green, centerPixel("backdrop"))

        composeRule.runOnIdle {
            request.value = ImageRequest.Builder(composeRule.activity)
                .data("file:///nonexistent-backdrop.jpg")
                .listener(onError = { _, _ -> failed.incrementAndGet() })
                .build()
        }
        composeRule.waitUntil(timeoutMillis = 10_000) { failed.get() == 1 }
        assertEquals(Color.Green, centerPixel("backdrop"))

        composeRule.runOnIdle { request.value = imageRequest(160, 90, Color.Blue, loaded) }
        composeRule.waitUntil(timeoutMillis = 10_000) { loaded.get() == 2 }
        assertEquals(Color.Blue, centerPixel("backdrop"))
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
