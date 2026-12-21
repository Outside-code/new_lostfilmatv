package com.kraat.lostfilmnewtv.ui.schedule

import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.input.InputMode
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import com.kraat.lostfilmnewtv.data.model.ScheduleDay
import com.kraat.lostfilmnewtv.data.model.ScheduleItem
import com.kraat.lostfilmnewtv.data.model.ScheduleMonth
import com.kraat.lostfilmnewtv.data.repository.seriesCalendar
import com.kraat.lostfilmnewtv.ui.theme.LostFilmTheme
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalTestApi::class)
@Config(qualifiers = "w960dp-h540dp-land")
class SeriesCalendarTest {
    @get:Rule val rule = createComposeRule(ComposeUiTestConfig(inputMode = InputMode.Keyboard))
    private val today = LocalDate.of(2026, 12, 31)
    private fun item(id: Int) = ScheduleItem(
        title = "Сериал $id", episodeLabel = "1х02", kind = ReleaseKind.SERIES,
        targetUrl = "https://www.lostfilm.today/series/Show$id/season_1/episode_2/",
    )
    private val days = listOf(
        ScheduleDay(today, "Сегодня", true, (1..10).map(::item)),
        ScheduleDay(today.plusDays(1), "Завтра", false, listOf(item(11))),
    )

    @Test
    fun splitsWeekByActualReleaseDateAndHandlesYearChangeAndCachedRows() {
        val section = ScheduleDay(today, "На этой неделе", false, listOf(
            item(3).copy(releaseDateLabel = "Пт, 01.01.2027"),
            item(1).copy(releaseDateLabel = "Чт, 31.12.2026"),
            item(2).copy(releaseDateLabel = "31.02.2027"),
            item(4).copy(kind = ReleaseKind.MOVIE),
            item(3).copy(releaseDateLabel = "Пт, 01.01.2027"),
        ))
        val result = ScheduleMonth("Расписание", listOf(section)).seriesCalendar()
        assertEquals(listOf(today, today.plusDays(1)), result.days.map { it.date })
        assertEquals(listOf(2, 1), result.days.map { it.items.size })
        assertEquals(result, result.seriesCalendar())
    }

    private fun press(key: Key) = rule.onRoot().performKeyInput { pressKey(key) }

    @Test
    fun remoteMovesBetweenCalendarAndRowsAndOpensTheExactEpisode() {
        var opened: ScheduleItem? = null
        rule.setContent { LostFilmTheme {
            Column { SeriesCalendar(days, emptySet(), false) { opened = it } }
        } }
        rule.onNodeWithText("Сериал 1").assertIsFocused()
        press(Key.DirectionUp)
        press(Key.DirectionRight)
        rule.onNodeWithTag("schedule-days").assertIsFocused()
        press(Key.DirectionDown)
        rule.onNodeWithText("Сериал 11").assertIsFocused()
        press(Key.DirectionLeft)
        rule.onNodeWithText("Сериал 1").assertIsFocused()
        repeat(9) { press(Key.DirectionDown) }
        rule.onNodeWithText("Сериал 10").assertIsFocused()
        press(Key.DirectionCenter)
        rule.runOnIdle { assertEquals(item(10), opened) }
        press(Key.DirectionDown)
        rule.onNodeWithText("Сериал 11").assertIsFocused()
    }

    @Test
    fun canSelectFavoritesAndReturnToAllByRemote() {
        val filter = mutableStateOf(false)
        rule.setContent { LostFilmTheme {
            Column {
                CalendarHeader(ScheduleUiState(canFilterFavorites = true, favoritesOnly = filter.value)) {
                    filter.value = !filter.value
                }
                val rows = if (filter.value) days.take(1).map { it.copy(items = listOf(item(2))) } else days
                SeriesCalendar(rows, setOf("Show2"), filter.value) {}
            }
        } }
        rule.onNodeWithText("Сериал 1").assertIsFocused()
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        press(Key.DirectionRight)
        rule.onNodeWithText("Избранное").assertIsFocused()
        press(Key.DirectionCenter)
        rule.onNodeWithText("Избранное").assertIsSelected()
        rule.onNodeWithText("Сериал 1").assertDoesNotExist()
        rule.onNodeWithText("♥").assertExists()
        press(Key.DirectionLeft)
        press(Key.DirectionCenter)
        rule.onNodeWithText("Все релизы").assertIsSelected()
        rule.onNodeWithText("Сериал 1").assertExists()
    }
}
