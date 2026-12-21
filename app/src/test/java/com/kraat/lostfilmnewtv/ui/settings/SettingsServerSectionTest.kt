package com.kraat.lostfilmnewtv.ui.settings

import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.kraat.lostfilmnewtv.playback.PlaybackQualityPreference
import com.kraat.lostfilmnewtv.tvchannel.AndroidTvChannelMode
import com.kraat.lostfilmnewtv.ui.theme.LostFilmTheme
import com.kraat.lostfilmnewtv.updates.UpdateCheckMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w960dp-h540dp-land")
class SettingsServerSectionTest {

    @get:Rule
    val composeRule = createComposeRule(ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    private fun setServerSection(
        host: String = "https://www.lostfilm.today",
        status: String? = null,
        onSelected: (String) -> Unit = {},
    ) {
        composeRule.setContent {
            LostFilmTheme {
                SettingsScreen(
                    currentSection = SettingsSection.SERVER,
                    selectedQuality = PlaybackQualityPreference.Q720,
                    onQualitySelected = {},
                    selectedUpdateMode = UpdateCheckMode.MANUAL,
                    selectedChannelMode = AndroidTvChannelMode.UNWATCHED,
                    installedVersionText = "0.1.0",
                    latestVersionText = null,
                    statusText = null,
                    isCheckingForUpdates = false,
                    installUrl = null,
                    onUpdateModeSelected = {},
                    onChannelModeSelected = {},
                    onCheckForUpdatesClick = {},
                    onInstallUpdateClick = {},
                    lostFilmHost = host,
                    lostFilmHostStatusText = status,
                    onLostFilmMirrorSelected = onSelected,
                )
            }
        }
    }

    @Test
    fun serverSection_showsAllMirrorChoices() {
        setServerSection()

        composeRule.onNodeWithTag("settings-section-server").assertIsSelected()
        composeRule.onNodeWithTag("settings-mirror-lostfilm.today").assertExists()
        composeRule.onNodeWithTag("settings-mirror-lostfilm.tv").assertExists()
        composeRule.onNodeWithTag("settings-mirror-lostfilm.download").assertExists()
        composeRule.onNodeWithTag("settings-torrserve-username").assertDoesNotExist()
        composeRule.onNodeWithTag("settings-torrserve-password").assertDoesNotExist()
    }

    @Test
    fun serverSummary_showsCurrentHostByDefault() {
        setServerSection(host = "")

        composeRule.onNodeWithTag("settings-section-server-summary", useUnmergedTree = true)
            .assertTextEquals("По умолчанию")
    }

    @Test
    fun serverSummary_showsSaveStatusWhenProvided() {
        setServerSection(status = "Адрес сохранен")

        composeRule.onNodeWithTag("settings-section-server-summary", useUnmergedTree = true)
            .assertTextEquals("Адрес сохранен")
    }

    @Test
    @OptIn(ExperimentalTestApi::class)
    fun remoteCanSelectEachMirrorAndReturnToSettingsRail() {
        val selected = mutableListOf<String>()
        setServerSection(onSelected = { selected += it })

        composeRule.onNodeWithTag("settings-section-server").assertIsFocused()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithTag("settings-mirror-lostfilm.today").assertIsFocused()
        composeRule.onRoot().performKeyInput {
            pressKey(Key.DirectionCenter)
            pressKey(Key.DirectionDown)
        }
        composeRule.onNodeWithTag("settings-mirror-lostfilm.tv").assertIsFocused()
        composeRule.onRoot().performKeyInput {
            pressKey(Key.DirectionCenter)
            pressKey(Key.DirectionDown)
        }
        composeRule.onNodeWithTag("settings-mirror-lostfilm.download").assertIsFocused()
        composeRule.onRoot().performKeyInput {
            pressKey(Key.DirectionCenter)
            pressKey(Key.DirectionUp)
        }
        composeRule.onNodeWithTag("settings-mirror-lostfilm.tv").assertIsFocused()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.onNodeWithTag("settings-section-server").assertIsFocused()
        assertEquals(
            listOf("https://www.lostfilm.today", "https://www.lostfilm.tv", "https://www.lostfilm.download"),
            selected,
        )
    }
}
