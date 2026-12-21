package com.kraat.lostfilmnewtv.ui.overview

import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.kraat.lostfilmnewtv.data.model.SeriesOverview
import com.kraat.lostfilmnewtv.ui.theme.LostFilmTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w960dp-h540dp-land")
class SeriesOverviewFocusTest {
    @get:Rule
    val composeRule = createComposeRule(ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    @Test
    fun seriesActionsHaveVisibleFocusAndRespondToRemoteKeys() {
        var resumes = 0
        var trailers = 0
        composeRule.setContent {
            LostFilmTheme {
                SeriesOverviewScreen(
                    state = SeriesOverviewUiState(
                        overview = SeriesOverview(
                            seriesUrl = "https://www.lostfilm.today/series/example/",
                            titleRu = "Пример сериала",
                            trailerUrl = "https://www.youtube.com/watch?v=abcdefghijk",
                        ),
                    ),
                    onRetry = {},
                    onTrailerClick = { trailers++ },
                    resumeEpisodeLabel = "S01E02 · 9:04",
                    onResumeEpisode = { resumes++ },
                )
            }
        }

        val resume = composeRule.onNodeWithTag("series-overview-resume")
        val trailer = composeRule.onNodeWithTag("series-overview-trailer")
        fun key(key: Key) = composeRule.onRoot().performKeyInput { pressKey(key) }

        resume.assertIsFocused()
        key(Key.DirectionCenter)
        key(Key.DirectionDown)
        trailer.assertIsFocused()
        key(Key.DirectionCenter)
        key(Key.DirectionUp)
        resume.assertIsFocused()
        composeRule.runOnIdle {
            assertEquals(1, resumes)
            assertEquals(1, trailers)
        }
    }
}
