package com.kraat.lostfilmnewtv.ui

import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.input.InputMode
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import com.kraat.lostfilmnewtv.data.model.ReleaseSummary
import com.kraat.lostfilmnewtv.updates.SavedAppUpdate
import com.kraat.lostfilmnewtv.ui.home.HOME_RAIL_ALL_NEW
import com.kraat.lostfilmnewtv.ui.home.HOME_RAIL_FAVORITES
import com.kraat.lostfilmnewtv.ui.home.HOME_RAIL_FAVORITE_SERIES
import com.kraat.lostfilmnewtv.ui.home.HOME_RAIL_MOVIES
import com.kraat.lostfilmnewtv.ui.home.HOME_RAIL_SERIES
import com.kraat.lostfilmnewtv.ui.home.HomeFeedMode
import com.kraat.lostfilmnewtv.ui.home.HomeModeContentState
import com.kraat.lostfilmnewtv.ui.home.posterTag
import com.kraat.lostfilmnewtv.ui.home.HomeScreen
import com.kraat.lostfilmnewtv.ui.home.HomeUiState
import com.kraat.lostfilmnewtv.ui.theme.LostFilmTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class HomeScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>(ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    @Test
    fun homeScreen_initialFocus_allowsScheduleAndFirstPosterFromMenu() {
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(state = seededState())
            }
        }

        val menu = composeRule.onNodeWithTag("home-mode-toggle")
        val schedule = composeRule.onNodeWithTag("home-action-schedule")
        menu.assertIsFocused().pressRemote(Key.DirectionDown)
        schedule.assertIsFocused().pressRemote(Key.DirectionUp)
        menu.assertIsFocused().pressRemote(Key.DirectionRight)
        composeRule.onNodeWithTag(posterTag(firstDetailsUrl)).assertIsFocused()
    }

    @Test
    fun railFocus_upEntersFiltersAndDownReturnsToPoster() {
        composeRule.setContent {
            LostFilmTheme {
                var state by remember { mutableStateOf(seededState()) }
                HomeScreen(
                    state = state,
                    savedAppUpdate = SavedAppUpdate(
                        latestVersion = "0.2.0",
                        apkUrl = "https://example.test/app.apk",
                    ),
                    onItemFocused = { focusedKey ->
                        state = state.copy(
                            selectedItemKey = focusedKey,
                            selectedItem = state.items.find { it.detailsUrl == focusedKey },
                        )
                    },
                )
            }
        }

        composeRule.onNodeWithTag(posterTag(firstDetailsUrl)).performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(posterTag(firstDetailsUrl)).assertIsFocused()

        composeRule.onNodeWithTag(posterTag(firstDetailsUrl)).performKeyInput {
            keyDown(Key.DirectionUp)
            keyUp(Key.DirectionUp)
        }
        composeRule.onNodeWithTag("home-filter-primary").assertIsFocused()

        composeRule.onNodeWithTag("home-filter-primary").performKeyInput {
            keyDown(Key.DirectionDown)
            keyUp(Key.DirectionDown)
        }
        composeRule.onNodeWithTag(posterTag(firstDetailsUrl)).assertIsFocused()
    }

    @Test
    fun lastNewPoster_waitsForNextPageWithoutAnotherPress() = verifyNewPageFocus(false)

    @Test
    fun lastNewPoster_turningBackCancelsPendingStep() = verifyNewPageFocus(true)

    private fun verifyNewPageFocus(turnBack: Boolean) {
        val template = seededState().items.first()
        val cards = (0..2).map { index ->
            val url = "https://www.lostfilm.today/series/Next$index/season_1/episode_1/"
            template.copy(id = url, detailsUrl = url, titleRu = "Next$index")
        }
        var loading by mutableStateOf(true)
        composeRule.setContent {
            val row = if (loading) cards.take(2) else cards
            LostFilmTheme {
                HomeScreen(state = HomeUiState(
                    items = row,
                    allNewModeState = HomeModeContentState.Content(row),
                    isPaging = loading,
                    nextPage = if (loading) 2 else 3,
                    hasNextPage = loading,
                ))
            }
        }
        fun card(index: Int) = composeRule.onNodeWithTag(posterTag(cards[index].detailsUrl))
        composeRule.onNodeWithTag("home-mode-toggle").assertIsFocused().pressRemote(Key.DirectionRight)
        card(0).assertIsFocused().pressRemote(Key.DirectionRight)
        card(1).assertIsFocused().pressRemote(Key.DirectionRight)
        card(1).assertIsFocused()
        if (turnBack) card(1).pressRemote(Key.DirectionLeft)
        composeRule.runOnIdle { loading = false }
        composeRule.waitForIdle()
        card(if (turnBack) 0 else 2).assertIsFocused()
    }

    @Test
    fun movingFocus_updatesHero() {
        composeRule.setContent {
            LostFilmTheme {
                var state by remember { mutableStateOf(seededState()) }
                HomeScreen(
                    state = state,
                    onItemFocused = { focusedKey ->
                        state = state.copy(
                            selectedItemKey = focusedKey,
                            selectedItem = state.items.find { it.detailsUrl == focusedKey },
                        )
                    },
                )
            }
        }

        composeRule.onNodeWithTag("home-hero-stage").assertExists()
        composeRule.onNodeWithText("9-1-1").assertExists()

        composeRule.onNodeWithTag(posterTag(firstDetailsUrl)).performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(posterTag(firstDetailsUrl)).assertIsFocused()

        composeRule.onNodeWithTag(posterTag(firstDetailsUrl)).performKeyInput {
            keyDown(Key.DirectionRight)
            keyUp(Key.DirectionRight)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(posterTag(secondDetailsUrl)).assertIsFocused()
        composeRule.onNodeWithTag("home-hero-stage").assertExists()
        composeRule.onNodeWithText("Необратимость").assertExists()
    }

    @Test
    fun modeToggle_switchesBetweenAllNewAndFavorites_withoutRenderingSecondRail() {
        composeRule.setContent {
            LostFilmTheme {
                var state by remember { mutableStateOf(seededModeState()) }
                HomeScreen(
                    state = state,
                    onItemFocused = { focusedKey ->
                        state = state.copy(
                            selectedItemKey = focusedKey,
                            selectedItem = when (state.selectedMode) {
                                HomeFeedMode.AllNew -> state.items.find { it.detailsUrl == focusedKey }
                                HomeFeedMode.Favorites -> state.favoriteItems.find { it.detailsUrl == focusedKey }
                                HomeFeedMode.FavoriteSeries -> state.favoriteSeriesItems.find { it.detailsUrl == focusedKey }
                                HomeFeedMode.Movies -> state.movieItems.find { it.detailsUrl == focusedKey }
                                HomeFeedMode.Series -> state.seriesItems.find { it.detailsUrl == focusedKey }
                            },
                        )
                    },
                    onModeSelected = { mode ->
                        state = state.copy(
                            selectedMode = mode,
                            selectedItemKey = when (mode) {
                                HomeFeedMode.AllNew -> firstDetailsUrl
                                HomeFeedMode.Favorites -> favoriteDetailsUrl
                                HomeFeedMode.FavoriteSeries -> state.favoriteSeriesItems.firstOrNull()?.detailsUrl ?: firstDetailsUrl
                                HomeFeedMode.Movies -> firstDetailsUrl
                                HomeFeedMode.Series -> firstDetailsUrl
                            },
                            selectedItem = when (mode) {
                                HomeFeedMode.AllNew -> state.items.first()
                                HomeFeedMode.Favorites -> state.favoriteItems.first()
                                HomeFeedMode.FavoriteSeries -> state.favoriteSeriesItems.firstOrNull() ?: state.items.first()
                                HomeFeedMode.Movies -> state.movieItems.firstOrNull() ?: state.items.first()
                                HomeFeedMode.Series -> state.seriesItems.firstOrNull() ?: state.items.first()
                            },
                        )
                    },
                )
            }
        }

        val currentMode = composeRule.onNodeWithTag("home-mode-toggle")
        val favoriteMode = composeRule.onNodeWithTag("home-mode-favorites")
        val newPoster = composeRule.onNodeWithTag(posterTag(HOME_RAIL_ALL_NEW, firstDetailsUrl))
        val favoritePoster = composeRule.onNodeWithTag(posterTag(HOME_RAIL_FAVORITES, favoriteDetailsUrl))

        newPoster.assertExists()
        favoritePoster.assertDoesNotExist()
        currentMode.assertIsFocused().pressRemote(Key.DirectionDown)
        favoriteMode.assertIsFocused().pressRemote(Key.DirectionCenter)
        currentMode.assertIsFocused().pressRemote(Key.DirectionRight)
        favoritePoster.assertIsFocused()
        newPoster.assertDoesNotExist()
        composeRule.onNodeWithText("Любимчики").assertExists()
    }

    @Test
    fun focusingModeToggle_doesNotSwitchModeWithoutClick() {
        composeRule.setContent {
            LostFilmTheme {
                var selectedMode by remember { mutableStateOf(HomeFeedMode.Favorites) }
                HomeScreen(
                    state = seededModeState().copy(
                        selectedMode = selectedMode,
                        selectedItem = seededModeState().favoriteItems.first(),
                        selectedItemKey = favoriteDetailsUrl,
                    ),
                    onModeSelected = { mode -> selectedMode = mode },
                )
            }
        }

        composeRule.onNodeWithTag("home-mode-toggle")
            .performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("home-mode-toggle").assertIsFocused()
        composeRule.onNodeWithText("Любимчики").assertExists()
    }

    @Test
    fun backPress_onFocusedMenu_finishesActivity() {
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = seededModeState().copy(
                        selectedMode = HomeFeedMode.Favorites,
                        selectedItem = seededModeState().favoriteItems.first(),
                        selectedItemKey = favoriteDetailsUrl,
                    ),
                )
            }
        }

        composeRule.onNodeWithText("Любимчики").assertExists()
        composeRule.onNodeWithTag("home-mode-toggle")
            .performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-mode-toggle").assertIsFocused()

        composeRule.runOnIdle {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.activity.isFinishing
        }
    }

    @Test
    fun enlargedPostersFitEveryHomeRail() {
        val rails = linkedMapOf(
            HomeFeedMode.AllNew to HOME_RAIL_ALL_NEW,
            HomeFeedMode.Favorites to HOME_RAIL_FAVORITES,
            HomeFeedMode.FavoriteSeries to HOME_RAIL_FAVORITE_SERIES,
            HomeFeedMode.Movies to HOME_RAIL_MOVIES,
            HomeFeedMode.Series to HOME_RAIL_SERIES,
        )
        val item = seededState().items.first().copy(posterUrl = "")
        val items = listOf(item)
        val content = HomeModeContentState.Content(items)
        var state by mutableStateOf(
            HomeUiState(
                items = items,
                favoriteItems = items,
                favoriteSeriesItems = items,
                movieItems = items,
                seriesItems = items,
                allNewModeState = content,
                favoritesModeState = content,
                favoriteSeriesModeState = content,
                moviesModeState = content,
                seriesModeState = content,
                availableModes = rails.keys.toList(),
                selectedItem = item,
                selectedItemKey = item.detailsUrl,
                isFavoritesRailVisible = true,
            ),
        )
        composeRule.setContent { LostFilmTheme { HomeScreen(state = state) } }
        for ((mode, rail) in rails) {
            composeRule.runOnIdle { state = state.copy(selectedMode = mode) }
            val poster = composeRule.onNodeWithTag(posterTag(rail, item.detailsUrl)).getUnclippedBoundsInRoot()
            val screen = composeRule.onRoot().getUnclippedBoundsInRoot()

            val width = poster.right - poster.left
            val height = poster.bottom - poster.top
            assertTrue("$mode poster width $width", width in 128.dp..130.dp)
            assertTrue("$mode poster height $height, screen $screen", height in 197.dp..199.dp)
            assertTrue("$mode poster fits on screen", poster.top >= screen.top && poster.bottom <= screen.bottom)
        }
    }

    @Test
    fun moviesRail_centersFocusedPosterAndKeepsRemoteFocus() =
        verifyCenteredCatalog(HomeFeedMode.Movies, HOME_RAIL_MOVIES, ReleaseKind.MOVIE)

    @Test
    fun seriesRail_centersFocusedPosterAndKeepsRemoteFocus() =
        verifyCenteredCatalog(HomeFeedMode.Series, HOME_RAIL_SERIES, ReleaseKind.SERIES)

    private fun verifyCenteredCatalog(mode: HomeFeedMode, railId: String, kind: ReleaseKind) {
        val template = seededState().items.first()
        val cards = List(16) { position ->
            val category = if (kind == ReleaseKind.MOVIE) "movies" else "series"
            val url = "https://example.test/$category/card-$position"
            template.copy(
                id = url,
                detailsUrl = url,
                kind = kind,
                titleRu = "Карточка $position",
                posterUrl = "",
                positionInPage = position,
            )
        }
        var catalog by mutableStateOf(cards)
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = HomeUiState(
                        movieItems = catalog,
                        seriesItems = catalog,
                        moviesModeState = HomeModeContentState.Content(catalog),
                        seriesModeState = HomeModeContentState.Content(catalog),
                        selectedMode = mode,
                        availableModes = listOf(mode),
                        selectedItem = cards.first(),
                        selectedItemKey = cards.first().detailsUrl,
                        moviesHasNextPage = false,
                        seriesHasNextPage = false,
                    ),
                )
            }
        }

        fun card(index: Int) = composeRule.onNodeWithTag(posterTag(railId, cards[index].detailsUrl))
        fun assertCentered(index: Int) {
            val rail = composeRule.onNodeWithTag("home-rail:$railId").getUnclippedBoundsInRoot()
            val poster = card(index).assertIsFocused().getUnclippedBoundsInRoot()
            val distance = (poster.left + poster.right - rail.left - rail.right) / 2f
            assertTrue("Poster $index should be centered, offset=$distance", distance in (-3).dp..3.dp)
        }

        val menu = composeRule.onNodeWithTag("home-mode-toggle")
        menu.assertIsFocused().pressRemote(Key.DirectionRight)
        (0 until cards.lastIndex).forEach { index ->
            card(index).assertIsFocused().pressRemote(Key.DirectionRight)
        }
        assertCentered(cards.lastIndex)

        for (index in cards.lastIndex downTo 10) {
            card(index).assertIsFocused().pressRemote(Key.DirectionLeft)
        }
        assertCentered(9)
        val selected = card(9).getUnclippedBoundsInRoot()
        val adjacent = card(10).getUnclippedBoundsInRoot()
        assertTrue("Carousel slots overlap", adjacent.left - selected.left < selected.right - selected.left)
        composeRule.runOnIdle { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        menu.assertIsFocused().pressRemote(Key.DirectionRight)
        assertCentered(9)

        composeRule.runOnIdle { catalog = listOf(cards[9]) + cards.filterIndexed { index, _ -> index != 9 } }
        card(9).assertIsFocused().pressRemote(Key.DirectionRight)
        card(0).assertIsFocused()

        composeRule.runOnIdle { catalog = catalog.filterNot { it == cards[0] } }
        card(1).assertIsFocused()

        composeRule.runOnIdle { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        menu.assertIsFocused()
        composeRule.runOnIdle { catalog = cards }
        menu.assertIsFocused()
    }

    @Test
    fun favoritesContentArrival_keepsMenuFocusUntilRightIsPressed() {
        var state by mutableStateOf(
            seededModeState().copy(
                selectedMode = HomeFeedMode.Favorites,
                selectedItem = null,
                selectedItemKey = null,
            ).updateMode(HomeFeedMode.Favorites) {
                it.copy(items = emptyList(), contentState = HomeModeContentState.Loading)
            },
        )
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = state,
                    onModeSelected = { mode -> state = state.copy(selectedMode = mode) },
                    onItemFocused = { focusedKey ->
                        state = state.copy(
                            selectedItemKey = focusedKey,
                            selectedItem = state.favoriteItems.find { it.detailsUrl == focusedKey },
                        )
                    },
                )
            }
        }

        composeRule.onNodeWithTag("home-mode-toggle")
            .performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            state = seededModeState().copy(
                selectedMode = HomeFeedMode.Favorites,
                selectedItem = seededModeState().favoriteItems.first(),
                selectedItemKey = favoriteDetailsUrl,
            )
        }

        composeRule.onNodeWithTag("home-mode-toggle").assertIsFocused().pressRemote(Key.DirectionRight)
        composeRule.onNodeWithTag(posterTag(HOME_RAIL_FAVORITES, favoriteDetailsUrl)).assertIsFocused()
    }

    @Test
    fun rightFromSidebar_restoresPosterAfterScrollingPastFirstScreen() {
        val template = seededState().items.first()
        val cards = List(16) { position ->
            val url = "https://example.test/series/card-$position"
            template.copy(id = url, detailsUrl = url, titleRu = "Карточка $position", positionInPage = position)
        }
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = HomeUiState(
                        items = cards,
                        allNewModeState = HomeModeContentState.Content(cards),
                        selectedItem = cards.first(),
                        selectedItemKey = cards.first().detailsUrl,
                    ),
                )
            }
        }

        val menu = composeRule.onNodeWithTag("home-mode-toggle")
        menu.assertIsFocused().pressRemote(Key.DirectionRight)
        cards.take(12).forEach { card ->
            composeRule.onNodeWithTag(posterTag(card.detailsUrl)).assertIsFocused()
                .pressRemote(Key.DirectionRight)
        }
        val distantCard = composeRule.onNodeWithTag(posterTag(cards[12].detailsUrl))
        distantCard.assertIsFocused()
        composeRule.runOnIdle { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        menu.assertIsFocused().pressRemote(Key.DirectionRight)
        distantCard.assertIsFocused()
    }

    @Test
    fun favoritesContentArrival_doesNotStealFocusFromSettings_afterHeaderNavigation() {
        var state by mutableStateOf(
            seededModeState().copy(
                selectedMode = HomeFeedMode.Favorites,
                selectedItem = null,
                selectedItemKey = null,
            ).updateMode(HomeFeedMode.Favorites) {
                it.copy(items = emptyList(), contentState = HomeModeContentState.Loading)
            },
        )

        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = state,
                    onModeSelected = { mode -> state = state.copy(selectedMode = mode) },
                )
            }
        }

        composeRule.onNodeWithTag("home-mode-toggle")
            .performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-mode-toggle").assertIsFocused()

        val schedule = composeRule.onNodeWithTag("home-action-schedule")
        val search = composeRule.onNodeWithTag("home-action-search")
        val history = composeRule.onNodeWithTag("home-action-history")
        val settings = composeRule.onNodeWithTag("home-action-settings")
        composeRule.onNodeWithTag("home-mode-toggle").pressRemote(Key.DirectionDown)
        schedule.assertIsFocused().pressRemote(Key.DirectionDown)
        search.assertIsFocused().pressRemote(Key.DirectionDown)
        history.assertIsFocused().pressRemote(Key.DirectionDown)
        settings.assertIsFocused()

        composeRule.runOnIdle {
            state = seededModeState().copy(
                selectedMode = HomeFeedMode.Favorites,
                selectedItem = seededModeState().favoriteItems.first(),
                selectedItemKey = favoriteDetailsUrl,
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("home-action-settings").assertIsFocused()
    }
}

@OptIn(ExperimentalTestApi::class)
private fun SemanticsNodeInteraction.pressRemote(key: Key) = performKeyInput {
    keyDown(key)
    keyUp(key)
}

private const val firstDetailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
private const val secondDetailsUrl = "https://www.lostfilm.today/movies/Irreversible"
private const val favoriteDetailsUrl = "https://www.lostfilm.today/series/favorites/season_4/episode_7/"

private fun seededState(): HomeUiState {
    val first = ReleaseSummary(
        id = firstDetailsUrl,
        kind = ReleaseKind.SERIES,
        titleRu = "9-1-1",
        episodeTitleRu = "Маменькин сынок",
        seasonNumber = 9,
        episodeNumber = 13,
        releaseDateRu = "14.03.2026",
        posterUrl = "https://www.lostfilm.today/Static/Images/362/Posters/image_s9.jpg",
        detailsUrl = firstDetailsUrl,
        pageNumber = 1,
        positionInPage = 0,
        fetchedAt = 0L,
    )
    val second = ReleaseSummary(
        id = secondDetailsUrl,
        kind = ReleaseKind.MOVIE,
        titleRu = "Необратимость",
        episodeTitleRu = null,
        seasonNumber = null,
        episodeNumber = null,
        releaseDateRu = "13.03.2026",
        posterUrl = "https://www.lostfilm.today/Static/Images/1080/Posters/image.jpg",
        detailsUrl = secondDetailsUrl,
        pageNumber = 1,
        positionInPage = 1,
        fetchedAt = 0L,
    )

    return HomeUiState(
        items = listOf(first, second),
        allNewModeState = HomeModeContentState.Content(listOf(first, second)),
        selectedItem = first,
        selectedItemKey = first.detailsUrl,
        hasNextPage = true,
    )
}

private fun seededModeState(): HomeUiState {
    val first = ReleaseSummary(
        id = firstDetailsUrl,
        kind = ReleaseKind.SERIES,
        titleRu = "9-1-1",
        episodeTitleRu = "Маменькин сынок",
        seasonNumber = 9,
        episodeNumber = 13,
        releaseDateRu = "14.03.2026",
        posterUrl = "https://www.lostfilm.today/Static/Images/362/Posters/image_s9.jpg",
        detailsUrl = firstDetailsUrl,
        pageNumber = 1,
        positionInPage = 0,
        fetchedAt = 0L,
    )
    val favorite = ReleaseSummary(
        id = favoriteDetailsUrl,
        kind = ReleaseKind.SERIES,
        titleRu = "Любимчики",
        episodeTitleRu = "Новая серия",
        seasonNumber = 4,
        episodeNumber = 7,
        releaseDateRu = "14.03.2026",
        posterUrl = "https://www.lostfilm.today/Static/Images/777/Posters/favorites.jpg",
        detailsUrl = favoriteDetailsUrl,
        pageNumber = 1,
        positionInPage = 0,
        fetchedAt = 0L,
    )

    return HomeUiState(
        items = listOf(first),
        favoriteItems = listOf(favorite),
        selectedMode = HomeFeedMode.AllNew,
        availableModes = listOf(HomeFeedMode.AllNew, HomeFeedMode.Favorites),
        allNewModeState = HomeModeContentState.Content(listOf(first)),
        favoritesModeState = HomeModeContentState.Content(listOf(favorite)),
        selectedItem = first,
        selectedItemKey = first.detailsUrl,
        hasNextPage = false,
        isFavoritesRailVisible = true,
    )
}
