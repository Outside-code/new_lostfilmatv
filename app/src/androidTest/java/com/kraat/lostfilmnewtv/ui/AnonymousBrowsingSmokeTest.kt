package com.kraat.lostfilmnewtv.ui

import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.input.InputMode
import androidx.test.core.app.ActivityScenario
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import com.kraat.lostfilmnewtv.data.model.SeriesGuide
import com.kraat.lostfilmnewtv.data.model.SeriesGuideEpisode
import com.kraat.lostfilmnewtv.data.model.SeriesGuideSeason
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.kraat.lostfilmnewtv.MainActivity
import com.kraat.lostfilmnewtv.data.model.FavoriteMutationResult
import com.kraat.lostfilmnewtv.data.model.FavoriteReleasesResult
import com.kraat.lostfilmnewtv.data.model.LostFilmSearchItem
import com.kraat.lostfilmnewtv.data.model.PageState
import com.kraat.lostfilmnewtv.data.model.ReleaseDetails
import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import com.kraat.lostfilmnewtv.data.model.ReleaseSummary
import com.kraat.lostfilmnewtv.data.repository.DetailsResult
import com.kraat.lostfilmnewtv.data.repository.LostFilmRepository
import com.kraat.lostfilmnewtv.data.repository.SearchResultsResult
import com.kraat.lostfilmnewtv.data.repository.SeriesGuideResult
import com.kraat.lostfilmnewtv.di.TestFakeRepository
import com.kraat.lostfilmnewtv.playback.PlaybackPreferencesStore
import com.kraat.lostfilmnewtv.ui.home.HomeFeedMode
import com.kraat.lostfilmnewtv.ui.home.posterTag
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import javax.inject.Inject
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

/**
 * Smoke-тест сквозного флоу анонимного пользователя через реальный граф навигации.
 *
 * Зависимости подменяются через @TestInstallIn (TestDataModule, TestNetworkModule)
 * — реального HTTP-трафика нет. Настройка фейка происходит через @Inject TestFakeRepository
 * прямо в тесте.
 */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
class AnonymousBrowsingSmokeTest {

    private val hiltRule = HiltAndroidRule(this)
    private val composeRule = createEmptyComposeRule(ComposeUiTestConfig(inputMode = InputMode.Keyboard))
    private var scenario: ActivityScenario<MainActivity>? = null

    @get:Rule
    val ruleChain = RuleChain.outerRule(hiltRule).around(composeRule)

    // Hilt инжектирует тот же синглтон TestFakeRepository, что и в граф приложения
    @Inject
    lateinit var fakeRepository: LostFilmRepository

    @Inject
    lateinit var preferences: PlaybackPreferencesStore

    @Before
    fun setUp() {
        hiltRule.inject()
        preferences.writeHomeSelectedFeedMode(HomeFeedMode.AllNew)
        // Настраиваем фейк через cast — TestDataModule предоставляет TestFakeRepository
        (fakeRepository as TestFakeRepository).apply {
            pageState = PageState.Content(
                pageNumber = 1,
                items = listOf(SMOKE_SUMMARY),
                hasNextPage = false,
                isStale = false,
            )
            detailsResult = DetailsResult.Success(details = SMOKE_DETAILS, isStale = false)
            seriesGuideResult = SMOKE_SUMMARY.testGuide()
            searchResult = SearchResultsResult.Success(
                query = "dragon",
                items = listOf(
                    LostFilmSearchItem(
                        titleRu = "Дом дракона",
                        titleEn = "House of the Dragon",
                        subtitle = "Год выхода: 2022 • Жанр: Фэнтези",
                        posterUrl = null,
                        targetUrl = "https://www.lostfilm.today/series/House_of_the_Dragon",
                        kind = ReleaseKind.SERIES,
                    ),
                ),
            )
            favoriteReleasesResult = FavoriteReleasesResult.Unavailable()
        }
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun tearDown() {
        scenario?.close()
        scenario = null
    }

    @Test
    fun anonymousHome_launchesThroughRealAppWiring() {
        waitForText("Свежие релизы")
        composeRule.onNodeWithTag("home-mode-toggle").assertIsFocused()
        composeRule.onNodeWithTag(posterTag(SMOKE_SUMMARY.detailsUrl)).assertIsDisplayed()
    }

    @Test
    fun anonymousGuide_opensLoginAndReturnsToSamePoster() {
        waitForText("Свежие релизы")
        composeRule.onNodeWithTag("home-mode-toggle").performKeyInput {
            keyDown(Key.DirectionRight)
            keyUp(Key.DirectionRight)
        }
        waitForFocusedPoster()
        composeRule.onNodeWithTag(posterTag(SMOKE_SUMMARY.detailsUrl)).performKeyInput {
            keyDown(Key.DirectionCenter)
            keyUp(Key.DirectionCenter)
        }

        waitForText("Серия 1")
        val tag = "series-guide-row-${SMOKE_SUMMARY.detailsUrl}"
        composeRule.onNodeWithTag(tag).assertIsDisplayed().assertIsFocused()
        composeRule.onNodeWithText("Pilot").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("details-primary-action").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag(tag).performKeyInput {
            keyDown(Key.DirectionCenter)
            keyUp(Key.DirectionCenter)
        }
        waitForText("Войти на телевизоре")
        scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitForText("Серия 1")
        scenario?.onActivity { activity ->
            activity.onBackPressedDispatcher.onBackPressed()
        }
        waitForText("Свежие релизы")
        waitForFocusedPoster()
    }

    @Test
    fun anonymousSearch_opensFromHomeThroughRealNavGraph() {
        waitForText("Свежие релизы")

        composeRule.onNodeWithTag("home-action-search").performClick()

        composeRule.onNodeWithTag("search-query-input").assertIsDisplayed()
        composeRule.onNodeWithTag("search-query-input").performTextInput("dragon")

        waitForText("Дом дракона")
        composeRule.onNodeWithText("House of the Dragon").assertIsDisplayed()
    }

    private fun waitForText(text: String) {
        composeRule.waitUntil(conditionDescription = "виден текст «$text»", timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForFocusedPoster() {
        val tag = posterTag(SMOKE_SUMMARY.detailsUrl)
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().any {
                SemanticsProperties.Focused in it.config && it.config[SemanticsProperties.Focused]
            }
        }
    }
}

private val SMOKE_SUMMARY = ReleaseSummary(
    id = "https://example.com/series/smoke-series/season_1/episode_1/",
    kind = ReleaseKind.SERIES,
    titleRu = "Smoke Series",
    episodeTitleRu = "Pilot",
    seasonNumber = 1,
    episodeNumber = 1,
    releaseDateRu = "14.03.2026",
    posterUrl = "https://example.com/posters/smoke-series.jpg",
    detailsUrl = "https://example.com/series/smoke-series/season_1/episode_1/",
    pageNumber = 1,
    positionInPage = 0,
    fetchedAt = 0L,
)

private val SMOKE_DETAILS = ReleaseDetails(
    detailsUrl = SMOKE_SUMMARY.detailsUrl,
    kind = ReleaseKind.SERIES,
    titleRu = "Smoke Series Details",
    seasonNumber = 1,
    episodeNumber = 1,
    releaseDateRu = "14 марта 2026",
    posterUrl = "https://example.com/posters/smoke-series-details.jpg",
    fetchedAt = 0L,
    episodeTitleRu = "Pilot",
)


internal fun ReleaseSummary.testGuide() = SeriesGuideResult.Success(
    SeriesGuide(
        seriesTitleRu = titleRu,
        posterUrl = null,
        selectedEpisodeDetailsUrl = detailsUrl,
        seriesUrl = detailsUrl.substringBefore("/season_"),
        seasons = listOf(
            SeriesGuideSeason(1, listOf(
                SeriesGuideEpisode(detailsUrl, "12001001", 1, 1, episodeTitleRu, releaseDateRu, false),
            )),
        ),
    ),
)
