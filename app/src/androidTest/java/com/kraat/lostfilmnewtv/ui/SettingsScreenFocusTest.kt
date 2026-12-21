package com.kraat.lostfilmnewtv.ui

import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.input.InputMode
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import com.kraat.lostfilmnewtv.playback.PlaybackQualityPreference
import com.kraat.lostfilmnewtv.tvchannel.AndroidTvChannelMode
import com.kraat.lostfilmnewtv.ui.settings.SettingsScreen
import com.kraat.lostfilmnewtv.ui.settings.SettingsSection
import com.kraat.lostfilmnewtv.ui.theme.LostFilmAppearance
import com.kraat.lostfilmnewtv.ui.theme.LostFilmTheme
import com.kraat.lostfilmnewtv.updates.UpdateCheckMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class SettingsScreenFocusTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>(ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    @Test
    fun changingAppearanceKeepsTheSettingsOptionFocused() {
        val appearance = mutableStateOf(LostFilmAppearance.CLASSIC)
        composeRule.setContent {
            LostFilmTheme(appearance.value, { appearance.value = it }) {
                SettingsScreen(
                    currentSection = SettingsSection.HOME_SCREEN,
                    selectedQuality = PlaybackQualityPreference.Q1080,
                    onQualitySelected = {},
                    selectedUpdateMode = UpdateCheckMode.MANUAL,
                    selectedChannelMode = AndroidTvChannelMode.ALL_NEW,
                    installedVersionText = "1.3.35",
                    latestVersionText = null,
                    statusText = null,
                    isCheckingForUpdates = false,
                    installUrl = null,
                    onUpdateModeSelected = {},
                    onChannelModeSelected = {},
                    onCheckForUpdatesClick = {},
                    onInstallUpdateClick = {},
                )
            }
        }

        val labels = composeRule.onNodeWithTag("settings-home-menu-labels-toggle")
        labels.performSemanticsAction(SemanticsActions.RequestFocus)
        labels.assertIsFocused().performKeyInput {
            keyDown(Key.DirectionDown)
            keyUp(Key.DirectionDown)
        }
        val choices = listOf(
            "settings-appearance-classic" to LostFilmAppearance.CLASSIC,
            "settings-appearance-neon_night" to LostFilmAppearance.NEON_NIGHT,
            "settings-appearance-red_label" to LostFilmAppearance.RED_LABEL,
        )
        choices.forEachIndexed { index, (tag, value) ->
            val option = composeRule.onNodeWithTag(tag)
            option.assertIsFocused().performSemanticsAction(SemanticsActions.OnClick)
            composeRule.runOnIdle { assertEquals(value, appearance.value) }
            option.assertIsFocused().performKeyInput {
                val direction = if (index == choices.lastIndex) Key.DirectionLeft else Key.DirectionDown
                keyDown(direction)
                keyUp(direction)
            }
        }
        composeRule.onNodeWithTag("settings-section-home-screen").assertIsFocused()
    }

    @Test
    fun initialFocus_landsOnQualityRailItem_andMovesBetweenZones() {
        composeRule.setContent {
            LostFilmTheme {
                SettingsScreen(
                    selectedQuality = PlaybackQualityPreference.Q1080,
                    onQualitySelected = {},
                    selectedUpdateMode = UpdateCheckMode.MANUAL,
                    selectedChannelMode = AndroidTvChannelMode.ALL_NEW,
                    installedVersionText = "0.1.0",
                    latestVersionText = "0.2.0",
                    statusText = "Доступно обновление",
                    isCheckingForUpdates = false,
                    installUrl = "https://example.test/app.apk",
                    onUpdateModeSelected = {},
                    onChannelModeSelected = {},
                    onCheckForUpdatesClick = {},
                    onInstallUpdateClick = {},
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                composeRule.onNodeWithTag("settings-section-playback").assertIsFocused()
                true
            }.getOrDefault(false)
        }

        composeRule.onNodeWithTag("settings-section-playback").assertIsFocused()
        composeRule.onNodeWithTag("settings-section-playback").performKeyInput {
            keyDown(Key.DirectionRight)
            keyUp(Key.DirectionRight)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings-quality-1080").assertIsFocused()
        composeRule.onNodeWithTag("settings-quality-1080").performKeyInput {
            keyDown(Key.DirectionLeft)
            keyUp(Key.DirectionLeft)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings-section-playback").assertIsFocused()
    }

    @Test
    fun clearCacheCanBeActivatedAndKeepsRemoteFocus() {
        var requests = 0
        composeRule.setContent {
            LostFilmTheme {
                SettingsScreen(
                    currentSection = SettingsSection.CACHE,
                    selectedQuality = PlaybackQualityPreference.Q1080,
                    onQualitySelected = {},
                    selectedUpdateMode = UpdateCheckMode.MANUAL,
                    selectedChannelMode = AndroidTvChannelMode.ALL_NEW,
                    installedVersionText = "1.3.30",
                    latestVersionText = null,
                    statusText = null,
                    isCheckingForUpdates = false,
                    installUrl = null,
                    onUpdateModeSelected = {},
                    onChannelModeSelected = {},
                    onCheckForUpdatesClick = {},
                    onInstallUpdateClick = {},
                    onClearCache = { requests++ },
                )
            }
        }

        val section = composeRule.onNodeWithTag("settings-section-cache")
        section.assertIsFocused().performKeyInput {
            keyDown(Key.DirectionRight)
            keyUp(Key.DirectionRight)
        }
        val action = composeRule.onNodeWithTag("settings-action-clear-cache")
        action.assertIsFocused().performSemanticsAction(SemanticsActions.OnClick)
        composeRule.runOnIdle { assertEquals(1, requests) }
        action.assertIsFocused().performKeyInput {
            keyDown(Key.DirectionLeft)
            keyUp(Key.DirectionLeft)
        }
        section.assertIsFocused()
    }

    @Test
    fun returningToQualitySection_restoresLastFocusedValue() {
        composeRule.setContent {
            LostFilmTheme {
                SettingsScreen(
                    selectedQuality = PlaybackQualityPreference.Q1080,
                    onQualitySelected = {},
                    selectedUpdateMode = UpdateCheckMode.MANUAL,
                    selectedChannelMode = AndroidTvChannelMode.ALL_NEW,
                    installedVersionText = "0.1.0",
                    latestVersionText = null,
                    statusText = null,
                    isCheckingForUpdates = false,
                    installUrl = null,
                    onUpdateModeSelected = {},
                    onChannelModeSelected = {},
                    onCheckForUpdatesClick = {},
                    onInstallUpdateClick = {},
                )
            }
        }

        composeRule.onNodeWithTag("settings-section-playback")
            .performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.onNodeWithTag("settings-section-playback").performKeyInput {
            keyDown(Key.DirectionRight)
            keyUp(Key.DirectionRight)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings-quality-720")
            .performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.onNodeWithTag("settings-quality-720").assertIsFocused()

        composeRule.onNodeWithTag("settings-section-channel")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.onNodeWithTag("settings-section-playback")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.onNodeWithTag("settings-section-playback")
            .performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.onNodeWithTag("settings-section-playback").performKeyInput {
            keyDown(Key.DirectionRight)
            keyUp(Key.DirectionRight)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings-quality-720").assertIsFocused()
    }
}
