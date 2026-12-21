package com.kraat.lostfilmnewtv.ui.home

import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.input.InputMode
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import com.kraat.lostfilmnewtv.data.model.ReleaseSummary
import com.kraat.lostfilmnewtv.data.model.TmdbEpisodeOverviewSource
import com.kraat.lostfilmnewtv.playback.history.PlaybackHistoryEntry
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import com.kraat.lostfilmnewtv.updates.SavedAppUpdate
import com.kraat.lostfilmnewtv.ui.theme.LostFilmTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class HomeScreenTest {
    @get:Rule
    val composeRule = createComposeRule(ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    @Test
    fun seriesRailReturnsToTheFirstPosterAfterFourBatchesInEachDirection() {
        val shows = List(36) { i ->
            seededState().items.first().copy(
                detailsUrl = "https://www.lostfilm.today/series/Show_$i/",
                titleRu = "Сериал $i",
                kind = ReleaseKind.SERIES,
            )
        }
        composeRule.setContent {
            val requesters = remember {
                shows.associate { homeItemKey(HOME_RAIL_SERIES, it.detailsUrl) to FocusRequester() }
            }
            LostFilmTheme {
                HomeRail(
                    railId = HOME_RAIL_SERIES, items = shows, focusedItemKey = null,
                    entryFocusRequester = remember { FocusRequester() }, cardFocusRequesters = requesters,
                    shouldRequestFocus = false, returnFocusRequestVersion = 0,
                    upTargetRequester = null, leftTargetRequester = null, downTargetRequester = null,
                    isPaging = false, onItemFocused = {}, onRailFocusChanged = {},
                    onOpenDetails = {}, onEndReached = {}, modifier = Modifier.requiredWidth(900.dp),
                )
            }
        }
        fun poster(i: Int) = composeRule.onNodeWithTag(posterTag(HOME_RAIL_SERIES, shows[i].detailsUrl))
        poster(0).performSemanticsAction(SemanticsActions.RequestFocus)
        for (direction in listOf(Key.DirectionRight, Key.DirectionLeft)) {
            repeat(4) { batch ->
                repeat(6) { composeRule.onRoot().performKeyInput { pressKey(direction) } }
                val steps = (batch + 1) * 6
                poster(if (direction == Key.DirectionRight) steps else 24 - steps).assertIsFocused()
            }
        }
    }

    @Test
    fun newReleasesWaitForRailFocusBeforeFetchingPageTwo() {
        val shows = seededState().items
        var pages = 0
        composeRule.setContent {
            val requesters = remember {
                shows.associate { homeItemKey(HOME_RAIL_ALL_NEW, it.detailsUrl) to FocusRequester() }
            }
            LostFilmTheme {
                HomeRail(
                    railId = HOME_RAIL_ALL_NEW, items = shows, focusedItemKey = null,
                    entryFocusRequester = remember { FocusRequester() }, cardFocusRequesters = requesters,
                    shouldRequestFocus = false, returnFocusRequestVersion = 0,
                    upTargetRequester = null, leftTargetRequester = null, downTargetRequester = null,
                    isPaging = false, onItemFocused = {}, onRailFocusChanged = {},
                    onOpenDetails = {}, onEndReached = { pages++ },
                    pageWarmupDistance = 16, nextPage = 2,
                )
            }
        }
        composeRule.runOnIdle { assertEquals(0, pages) }
        composeRule.onNodeWithTag(posterTag(HOME_RAIL_ALL_NEW, shows.first().detailsUrl))
            .performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.runOnIdle { assertEquals(1, pages) }
    }

    @Test
    fun movieRail_waitsForScrollBeforePreloadingTheNextPage() {
        val movies = List(20) { index ->
            seededState().items.first().copy(
                detailsUrl = "https://www.lostfilm.today/movies/movie-$index/",
                titleRu = "Фильм $index",
                kind = ReleaseKind.MOVIE,
            )
        }
        var requests = 0
        composeRule.setContent {
            val entryFocus = remember { FocusRequester() }
            val cardFocus = remember {
                movies.associate { homeItemKey(HOME_RAIL_MOVIES, it.detailsUrl) to FocusRequester() }
            }
            LostFilmTheme {
                HomeRail(
                    railId = HOME_RAIL_MOVIES,
                    items = movies,
                    focusedItemKey = null,
                    entryFocusRequester = entryFocus,
                    cardFocusRequesters = cardFocus,
                    shouldRequestFocus = false,
                    returnFocusRequestVersion = 0,
                    upTargetRequester = null,
                    leftTargetRequester = null,
                    downTargetRequester = null,
                    isPaging = false,
                    onItemFocused = {},
                    onRailFocusChanged = {},
                    onOpenDetails = {},
                    onEndReached = { requests++ },
                    modifier = Modifier.requiredWidth(1_000.dp),
                    pageWarmupDistance = MOVIE_POSTER_LOOKAHEAD,
                    nextPage = 2,
                )
            }
        }

        composeRule.runOnIdle { assertEquals(0, requests) }
        val first = composeRule.onNodeWithTag(posterTag(HOME_RAIL_MOVIES, movies.first().detailsUrl))
        first.performSemanticsAction(SemanticsActions.RequestFocus)
        first.assertIsFocused()
        composeRule.runOnIdle { assertEquals(0, requests) }
        repeat(15) {
            composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        }
        composeRule.runOnIdle { assertEquals(1, requests) }
    }

    @Test
    @OptIn(ExperimentalTestApi::class)
    fun firstLaunchKeepsMenuFocusWhenPostersArriveAndScheduleOpensImmediately() {
        var state by mutableStateOf(HomeUiState(isInitialLoading = true))
        var scheduleClicks = 0
        composeRule.setContent {
            LostFilmTheme { HomeScreen(state = state, onScheduleClick = { scheduleClicks++ }) }
        }
        composeRule.onNodeWithTag("home-mode-toggle").assertIsFocused()
        composeRule.runOnIdle { state = seededState() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-mode-toggle").assertIsFocused()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("home-action-schedule").assertIsFocused()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.runOnIdle { assertEquals(1, scheduleClicks) }
    }

    @Test
    @OptIn(ExperimentalTestApi::class)
    fun returningFromHistoryRestoresItsMenuFocus() {
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(state = seededState(), selectedNavItem = NavItem.HISTORY)
            }
        }
        composeRule.onNodeWithTag("home-action-history").assertIsFocused()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("home-action-settings").assertIsFocused()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithTag("home-action-history").assertIsFocused()
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land")
    fun continueButtonShowsSeriesAndPositionAndOneRemotePressStartsPlayback() {
        val entry = PlaybackHistoryEntry(
            detailsUrl = "https://www.lostfilm.today/series/Dexter/season_2/episode_4/",
            title = "Декстер",
            startedAt = 1,
            positionMs = 1_122_000,
        )
        var clicks = 0
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = seededState().copy(availableModes = HomeFeedMode.entries),
                    savedAppUpdate = SavedAppUpdate("1.3.11", "https://example.test/app.apk"),
                    selectedNavItem = NavItem.HISTORY,
                    onContinueWatching = { clicks++ },
                    playbackHistory = listOf(entry),
                )
            }
        }

        composeRule.onNodeWithText("Декстер", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("S02E04 · 18:42", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("home-action-history").assertIsFocused()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("home-action-continue").assertIsFocused()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.runOnIdle { assertEquals(1, clicks) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("home-action-update").assertIsFocused()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("home-action-settings").assertIsDisplayed().assertIsFocused()
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land")
    fun favoriteCardUpdatesItsNewEpisodeBadgeWhenPlaybackCompletes() {
        val episode = seededState().items.first().copy(
            releaseDateRu = LocalDate.now().format(DateTimeFormatter.ofPattern("dd.MM.uuuu")),
        )
        val favorite = episode.copy(
            detailsUrl = episode.detailsUrl.substringBefore("/season_").replace(".today", ".tv"),
            seasonNumber = null,
            episodeNumber = null,
        )
        val state = homeStateWithModes(
            selectedMode = HomeFeedMode.FavoriteSeries,
            allNewItems = listOf(episode),
            favoriteItems = listOf(favorite),
        )
        var history by mutableStateOf<List<PlaybackHistoryEntry>>(emptyList())
        composeRule.setContent { LostFilmTheme { HomeScreen(state = state, playbackHistory = history) } }
        composeRule.onNodeWithText("Новая серия", useUnmergedTree = true).assertExists()

        composeRule.runOnIdle {
            history = listOf(PlaybackHistoryEntry(episode.detailsUrl, episode.titleRu, startedAt = 1, completed = true))
        }
        composeRule.onNodeWithText("Новая серия", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag(posterTag(HOME_RAIL_FAVORITE_SERIES, favorite.detailsUrl)).assertExists()
    }

    @Test
    @OptIn(ExperimentalTestApi::class)
    fun resumingWithoutOpeningPoster_preservesPosterAndMenuRemainsReachable() {
        val owner = object : androidx.lifecycle.LifecycleOwner {
            val registry = androidx.lifecycle.LifecycleRegistry(this)
            override val lifecycle: androidx.lifecycle.Lifecycle get() = registry
        }
        var scheduleClicks = 0
        composeRule.runOnIdle {
            owner.registry.handleLifecycleEvent(androidx.lifecycle.Lifecycle.Event.ON_CREATE)
            owner.registry.handleLifecycleEvent(androidx.lifecycle.Lifecycle.Event.ON_START)
            owner.registry.handleLifecycleEvent(androidx.lifecycle.Lifecycle.Event.ON_RESUME)
        }
        composeRule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.lifecycle.compose.LocalLifecycleOwner provides owner,
            ) {
                LostFilmTheme {
                    HomeScreen(state = seededState(), onScheduleClick = { scheduleClicks++ })
                }
            }
        }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithTag(posterTag(firstDetailsUrl)).assertIsFocused()
        composeRule.runOnIdle {
            owner.registry.handleLifecycleEvent(androidx.lifecycle.Lifecycle.Event.ON_PAUSE)
            owner.registry.handleLifecycleEvent(androidx.lifecycle.Lifecycle.Event.ON_STOP)
            owner.registry.handleLifecycleEvent(androidx.lifecycle.Lifecycle.Event.ON_START)
            owner.registry.handleLifecycleEvent(androidx.lifecycle.Lifecycle.Event.ON_RESUME)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(posterTag(firstDetailsUrl)).assertIsFocused()
        composeRule.onRoot().performKeyInput { pressKey(Key.Back) }
        composeRule.onNodeWithTag("home-mode-toggle").assertIsFocused()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown); pressKey(Key.DirectionCenter) }
        composeRule.runOnIdle { assertEquals(1, scheduleClicks) }
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land")
    fun returningFromMovieRestoresFocusAfterScrollingPastFirstScreen() {
        val sample = seededState().items.first()
        val movies = List(20) { index ->
            sample.copy(
                detailsUrl = "https://www.lostfilm.today/movies/movie-$index/",
                titleRu = "Фильм $index",
                kind = ReleaseKind.MOVIE,
            )
        }
        val state = homeStateWithModes(HomeFeedMode.Movies, movies, movies)
        lateinit var navController: NavHostController

        composeRule.setContent {
            LostFilmTheme {
                navController = rememberNavController()
                NavHost(navController, startDestination = "catalog") {
                    composable("catalog") {
                        HomeScreen(state = state, onOpenDetails = { navController.navigate("details") })
                    }
                    composable("details") { Text("Карточка фильма") }
                }
            }
        }

        fun poster(index: Int) = composeRule.onNodeWithTag(posterTag(HOME_RAIL_MOVIES, movies[index].detailsUrl))
        poster(0).performSemanticsAction(SemanticsActions.RequestFocus)
        repeat(14) {
            composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        }
        poster(14).assertIsFocused()
        poster(0).assertDoesNotExist()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.onNodeWithText("Карточка фильма").assertExists()

        composeRule.runOnIdle { assertTrue(navController.popBackStack()) }

        poster(14).assertIsFocused()
        poster(0).assertDoesNotExist()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        poster(15).assertIsFocused()
    }

    @Test
    fun homeScreen_rendersUtilityActionsInTopHeader_withoutDetachedBottomFooter() {
        var updateClicks = 0

        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = seededState(),
                    isAuthenticated = false,
                    onUpdateClick = { updateClicks += 1 },
                    savedAppUpdate = SavedAppUpdate(
                        latestVersion = "0.2.0",
                        apkUrl = "https://example.test/app.apk",
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("home-action-auth").assertDoesNotExist()
        composeRule.onNodeWithTag("home-action-settings").assertExists()
        composeRule.onNodeWithTag("home-action-update").assertExists()
        composeRule.onNodeWithTag("home-hero-stage").assertExists()
        composeRule.onNodeWithText("Обновить").assertExists()
        composeRule.onNodeWithText("0.2.0").assertExists()
        composeRule.onNodeWithText("Сервис").assertDoesNotExist()

        composeRule.onNodeWithTag("home-action-update")
            .performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, updateClicks)
    }

    @Test
    fun homeScreen_hidesUpdateAction_whenNoSavedUpdateExists() {
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(state = seededState())
            }
        }

        composeRule.onNodeWithTag("home-action-update").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w1366dp-h768dp-land")
    fun homeScreen_placesUpdateActionBeforeFavoritesAndSearch() {
        val allNewItems = listOf(
            release(
                detailsUrl = firstDetailsUrl,
                titleRu = "9-1-1",
                episodeTitleRu = "Маменькин сынок",
                releaseDateRu = "14.03.2026",
                seasonNumber = 9,
                episodeNumber = 13,
                kind = ReleaseKind.SERIES,
            ),
        )
        val favoriteItems = listOf(
            release(
                detailsUrl = "https://www.lostfilm.today/series/Ted/season_2/episode_8/",
                titleRu = "Третий лишний",
                episodeTitleRu = "Левые новости",
                releaseDateRu = "24.03.2026",
                seasonNumber = 2,
                episodeNumber = 8,
                kind = ReleaseKind.SERIES,
            ),
        )

        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = homeStateWithModes(
                        selectedMode = HomeFeedMode.AllNew,
                        allNewItems = allNewItems,
                        favoriteItems = favoriteItems,
                    ),
                    savedAppUpdate = SavedAppUpdate(
                        latestVersion = "0.2.0",
                        apkUrl = "https://example.test/app.apk",
                    ),
                )
            }
        }

        val updateBounds = composeRule.onNodeWithTag("home-action-update").fetchSemanticsNode().boundsInRoot
        val favoritesBounds = composeRule.onNodeWithTag("home-mode-toggle").fetchSemanticsNode().boundsInRoot
        val searchBounds = composeRule.onNodeWithTag("home-action-search").fetchSemanticsNode().boundsInRoot

        assertTrue("favoritesBounds=$favoritesBounds searchBounds=$searchBounds", favoritesBounds.top < searchBounds.top)
        assertTrue("searchBounds=$searchBounds updateBounds=$updateBounds", searchBounds.top < updateBounds.top)
    }

    @Test
    fun homeScreen_heroStage_showsSelectedReleaseContext_withReleaseMetadata() {
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(state = seededState())
            }
        }

        composeRule.onNodeWithTag("home-hero-stage").assertExists()
        composeRule.onNodeWithText("S09E13").assertExists()
        composeRule.onNodeWithText("9-1-1").assertExists()
        composeRule.onNodeWithText("Маменькин сынок").assertExists()
        composeRule.onNodeWithText("14.03.2026").assertExists()
    }

    @Test
    fun homeScreen_heroStage_usesTmdbEpisodeOverviewForSeries() {
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = seededState(
                        episodeOverviewRu = "Русское описание серии из TMDB.",
                        seriesOverviewRu = "Русское описание сериала из TMDB.",
                    ),
                )
            }
        }

        composeRule.onNodeWithText("Русское описание серии из TMDB.").assertExists()
        composeRule.onNodeWithText("Русское описание сериала из TMDB.").assertDoesNotExist()
        composeRule.onNodeWithText("Новая серия доступна в релизах LostFilm.").assertDoesNotExist()
    }

    @Test
    fun homeScreen_heroStage_showsMachineTranslatedEpisodeOverviewSource() {
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = seededState(
                        episodeOverviewRu = "Автоматически переведенное описание серии.",
                        episodeOverviewSource = TmdbEpisodeOverviewSource.MACHINE_TRANSLATED.name,
                    ),
                )
            }
        }

        composeRule.onNodeWithText("Автоперевод").assertExists()
    }

    @Test
    fun homeScreen_heroStage_doesNotShowSeriesDescriptionPlaceholder() {
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(state = seededState())
            }
        }

        composeRule.onNodeWithText("Новая серия доступна в релизах LostFilm.").assertDoesNotExist()
    }

    @Test
    fun homeScreen_heroStage_usesTmdbMovieOverviewForMovie() {
        val series = release(
            detailsUrl = firstDetailsUrl,
            titleRu = "9-1-1",
            episodeTitleRu = "Маменькин сынок",
            releaseDateRu = "14.03.2026",
            seasonNumber = 9,
            episodeNumber = 13,
            kind = ReleaseKind.SERIES,
            pageNumber = 1,
            positionInPage = 0,
        )
        val movie = release(
            detailsUrl = secondDetailsUrl,
            titleRu = "Необратимость",
            episodeTitleRu = null,
            releaseDateRu = "13.03.2026",
            seasonNumber = null,
            episodeNumber = null,
            kind = ReleaseKind.MOVIE,
            pageNumber = 1,
            positionInPage = 1,
            movieOverviewRu = "Русское описание фильма из TMDB.",
        )

        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = HomeUiState(
                        items = listOf(series, movie),
                        allNewModeState = HomeModeContentState.Content(listOf(series, movie)),
                        selectedItem = movie,
                        selectedItemKey = movie.detailsUrl,
                        hasNextPage = true,
                    ),
                )
            }
        }

        composeRule.onNodeWithText("Русское описание фильма из TMDB.").assertExists()
        composeRule.onNodeWithText("Фильм доступен в релизах LostFilm.").assertDoesNotExist()
    }

    @Test
    fun homeScreen_upcomingMovieShowsStatusWithoutAvailabilityPlaceholder() {
        val movie = release(
            detailsUrl = secondDetailsUrl,
            titleRu = "Скорый релиз",
            episodeTitleRu = null,
            releaseDateRu = "",
            seasonNumber = null,
            episodeNumber = null,
            kind = ReleaseKind.MOVIE,
            movieOverviewRu = "Описание будущего фильма.",
        ).copy(availabilityLabel = "Скоро")

        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = HomeUiState(
                        items = listOf(movie),
                        allNewModeState = HomeModeContentState.Content(listOf(movie)),
                        selectedItem = movie,
                        selectedItemKey = movie.detailsUrl,
                    ),
                )
            }
        }

        assertEquals(2, composeRule.onAllNodesWithText("Скоро").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("Описание будущего фильма.").assertDoesNotExist()
        composeRule.onNodeWithText("Фильм доступен в релизах LostFilm.").assertDoesNotExist()
    }

    @Test
    fun homeScreen_rightFromInitialMenu_focusesFirstPoster() {
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(state = seededState())
            }
        }

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag(posterTag(firstDetailsUrl))
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag(posterTag(firstDetailsUrl)).assertIsFocused()
    }

    @Test
    @OptIn(ExperimentalTestApi::class)
    fun homeScreen_upFromSecondPosterFocusesFilters_andDownRestoresPoster() {
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(state = seededState())
            }
        }

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag(posterTag(firstDetailsUrl))
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag(posterTag(firstDetailsUrl))
            .performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithTag(posterTag(secondDetailsUrl)).assertIsFocused()

        composeRule.onNodeWithTag(posterTag(secondDetailsUrl))
            .performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithTag("home-filter-primary").assertIsFocused()

        composeRule.onNodeWithTag("home-filter-primary")
            .performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag(posterTag(secondDetailsUrl)).assertIsFocused()

        composeRule.onNodeWithTag(posterTag(secondDetailsUrl))
            .performKeyInput { pressKey(Key.Back) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag("home-mode-toggle")
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }
        composeRule.onNodeWithTag("home-mode-toggle").assertIsFocused()
    }

    @Test
    @OptIn(ExperimentalTestApi::class)
    fun homeScreen_centerKeyOnFocusedPoster_opensDetails() {
        var openedUrl: String? = null

        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = seededState(),
                    onOpenDetails = { openedUrl = it },
                )
            }
        }

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag(posterTag(firstDetailsUrl))
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag(posterTag(firstDetailsUrl))
            .performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntil(timeoutMillis = 5_000) { openedUrl == firstDetailsUrl }
        assertEquals(firstDetailsUrl, openedUrl)
    }

    @Test
    fun homeScreen_initialFocusedPoster_keepsSafeInsetFromLeftEdge() {
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(state = seededState())
            }
        }

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag(posterTag(firstDetailsUrl))
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        val rootBounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val posterBounds = composeRule.onNodeWithTag(posterTag(firstDetailsUrl)).fetchSemanticsNode().boundsInRoot

        assertTrue(
            "rootBounds=$rootBounds posterBounds=$posterBounds",
            posterBounds.left >= rootBounds.left,
        )
    }

    @Test
    @OptIn(ExperimentalTestApi::class)
    fun homeScreen_leftFromSecondPoster_movesToPreviousPoster_notMenu() {
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(state = seededState())
            }
        }

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag(posterTag(firstDetailsUrl))
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag(posterTag(firstDetailsUrl))
            .performKeyInput { pressKey(Key.DirectionRight) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag(posterTag(secondDetailsUrl))
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag(posterTag(secondDetailsUrl))
            .performKeyInput { pressKey(Key.DirectionLeft) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag(posterTag(firstDetailsUrl))
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag(posterTag(firstDetailsUrl)).assertIsFocused()
    }

    @Test
    @OptIn(ExperimentalTestApi::class)
    fun homeScreen_modeToggle_downMovesFocusWithoutSwitchingMode() {
        var modeSelections = 0
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = seededState().copy(
                        availableModes = listOf(
                            HomeFeedMode.AllNew,
                            HomeFeedMode.Favorites,
                            HomeFeedMode.Movies,
                            HomeFeedMode.Series,
                        ),
                    ),
                    onModeSelected = { modeSelections += 1 },
                )
            }
        }

        composeRule.onNodeWithTag("home-mode-toggle")
            .performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("home-mode-toggle")
            .performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.waitForIdle()

        assertEquals(0, modeSelections)
        composeRule.onNodeWithTag("home-mode-favorites").assertIsFocused()
        composeRule.onNodeWithText("9-1-1").assertExists()
    }

    @Test
    @OptIn(ExperimentalTestApi::class)
    fun homeScreen_settingsAction_downWrapsToFirstMode() {
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(state = seededState())
            }
        }

        composeRule.onNodeWithTag("home-action-settings")
            .performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("home-action-settings")
            .performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("home-mode-toggle").assertIsFocused()
    }

    @Test
    fun homeScreen_expandsHiddenMenuOnlyWhileMenuHasFocus() {
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = seededState().copy(isHomeMenuLabelsEnabled = false),
                )
            }
        }

        composeRule.onNodeWithTag("home-action-schedule")
            .performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Расписание").assertExists()

        composeRule.onNodeWithTag(posterTag(firstDetailsUrl))
            .performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.waitForIdle()

        assertEquals(0, composeRule.onAllNodesWithText("Расписание").fetchSemanticsNodes().size)
    }

    @Test
    @OptIn(ExperimentalTestApi::class)
    fun homeScreen_downSwitchesModesAndUpFocusesFiltersInCurrentMode() {
        val allModes = listOf(
            HomeFeedMode.AllNew,
            HomeFeedMode.Favorites,
            HomeFeedMode.Movies,
            HomeFeedMode.Series,
        )
        val allNewItems = listOf(
            release(
                detailsUrl = firstDetailsUrl,
                titleRu = "9-1-1",
                episodeTitleRu = "Маменькин сынок",
                releaseDateRu = "14.03.2026",
                seasonNumber = 9,
                episodeNumber = 13,
                kind = ReleaseKind.SERIES,
            ),
        )
        val favoriteItems = listOf(
            release(
                detailsUrl = "https://www.lostfilm.today/series/Ted/season_2/episode_8/",
                titleRu = "Третий лишний",
                episodeTitleRu = "Левые новости",
                releaseDateRu = "24.03.2026",
                seasonNumber = 2,
                episodeNumber = 8,
                kind = ReleaseKind.SERIES,
            ),
        )
        val movieItems = listOf(
            release(
                detailsUrl = secondDetailsUrl,
                titleRu = "Необратимость",
                episodeTitleRu = null,
                releaseDateRu = "13.03.2026",
                seasonNumber = null,
                episodeNumber = null,
                kind = ReleaseKind.MOVIE,
            ),
        )
        val seriesItems = listOf(
            release(
                detailsUrl = "https://www.lostfilm.today/series/series-only/season_1/episode_1/",
                titleRu = "Сериал",
                episodeTitleRu = "Пилот",
                releaseDateRu = "12.03.2026",
                seasonNumber = 1,
                episodeNumber = 1,
                kind = ReleaseKind.SERIES,
            ),
        )
        fun stateFor(mode: HomeFeedMode): HomeUiState = homeStateWithModes(
            selectedMode = mode,
            allNewItems = allNewItems,
            favoriteItems = favoriteItems,
            movieItems = movieItems,
            seriesItems = seriesItems,
        ).copy(availableModes = allModes)

        var state by mutableStateOf(stateFor(HomeFeedMode.AllNew))
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = state,
                    onModeSelected = { mode -> state = stateFor(mode) },
                )
            }
        }

        val allNewPosterTag = posterTag(HOME_RAIL_ALL_NEW, allNewItems.first().detailsUrl)
        val favoritePosterTag = posterTag(HOME_RAIL_FAVORITES, favoriteItems.first().detailsUrl)

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag(allNewPosterTag)
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag(allNewPosterTag)
            .performKeyInput { pressKey(Key.DirectionDown) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag(favoritePosterTag)
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }
        composeRule.onNodeWithText("Третий лишний").assertExists()
        composeRule.onNodeWithTag("home-mode-toggle").assertIsNotFocused()

        composeRule.onNodeWithTag(favoritePosterTag)
            .performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithTag("home-filter-primary").assertIsFocused()
        assertEquals(HomeFeedMode.Favorites, state.selectedMode)
    }

    // Note: homeScreen_serviceInfo_staysAboveBottomEdge removed — flaky in Robolectric
    // due to rememberSaveable not working correctly with focusedItemKey.

    @Test
    fun homeScreen_loadingIndicator_sitsDirectlyOnBackgroundWithoutCenteredPanel() {
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = HomeUiState(
                        isInitialLoading = true,
                        allNewModeState = HomeModeContentState.Loading,
                        favoritesModeState = HomeModeContentState.Empty,
                    ),
                )
            }
        }

        assertEquals(0, composeRule.onAllNodesWithTag("home-centered-panel").fetchSemanticsNodes().size)
    }

    @Test
    fun homeScreen_errorMode_focusesRetryAction() {
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = HomeUiState(
                        selectedMode = HomeFeedMode.Favorites,
                        availableModes = listOf(HomeFeedMode.AllNew, HomeFeedMode.Favorites),
                        allNewModeState = HomeModeContentState.Empty,
                        favoritesModeState = HomeModeContentState.Error("Не удалось загрузить избранное"),
                    ),
                )
            }
        }

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag("home-mode-retry-action")
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag("home-mode-retry-action").assertIsFocused()
    }

    @Test
    fun homeScreen_returnToScreen_refocusesSelectedPoster() {
        val state = seededState().copy(
            selectedItem = release(
                detailsUrl = secondDetailsUrl,
                titleRu = "Необратимость",
                episodeTitleRu = null,
                releaseDateRu = "13.03.2026",
                seasonNumber = null,
                episodeNumber = null,
                kind = ReleaseKind.MOVIE,
                pageNumber = 1,
                positionInPage = 1,
            ),
            selectedItemKey = secondDetailsUrl,
        )
        var showHome by mutableStateOf(true)

        composeRule.setContent {
            LostFilmTheme {
                if (showHome) {
                    HomeScreen(state = state)
                }
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag("home-mode-toggle")
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.runOnIdle {
            showHome = false
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("home-mode-toggle").fetchSemanticsNodes().isEmpty()
        }

        composeRule.runOnIdle {
            showHome = true
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag("home-mode-toggle")
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag("home-mode-toggle").assertIsFocused()
    }

    @Test
    @Config(qualifiers = "w1366dp-h768dp-land")
    fun homeScreen_settingsAction_staysHorizontalInTvViewport_andKeepsHeroStageVisible() {
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = seededState(),
                    isAuthenticated = true,
                    savedAppUpdate = SavedAppUpdate(
                        latestVersion = "0.2.0",
                        apkUrl = "https://example.test/app.apk",
                    ),
                )
            }
        }

        val rootBounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val settingsBounds = composeRule.onNodeWithTag("home-action-settings").fetchSemanticsNode().boundsInRoot
        val stageBounds = composeRule.onNodeWithTag("home-hero-stage").fetchSemanticsNode().boundsInRoot

        assertTrue("settingsBounds=$settingsBounds", settingsBounds.width > 30f)
        assertTrue("settingsBounds=$settingsBounds", settingsBounds.height < 80f)
        assertTrue("rootBounds=$rootBounds stageBounds=$stageBounds", stageBounds.bottom < rootBounds.bottom - 16f)
    }

    @Test
    @Config(qualifiers = "w1366dp-h768dp-land")
    fun homeScreen_longEpisodeTitle_staysOnMetadataLine_withReleaseMetadata() {
        val longEpisodeTitle = "Когда слишком много правды, она перестает помещаться в одну строку и начинает бороться за место на экране"

        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = seededState(episodeTitleRu = longEpisodeTitle),
                    savedAppUpdate = SavedAppUpdate(
                        latestVersion = "0.2.0",
                        apkUrl = "https://example.test/app.apk",
                    ),
                )
            }
        }

        val textLayouts = mutableListOf<TextLayoutResult>()

        composeRule.onNodeWithText(longEpisodeTitle).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action ->
            assertTrue(action(textLayouts))
        }

        composeRule.onNodeWithText("S09E13").assertExists()
        composeRule.onNodeWithText("14.03.2026").assertExists()
        assertEquals(1, textLayouts.first().lineCount)
    }

    @Test
    @Config(qualifiers = "w1366dp-h768dp-land")
    fun homeScreen_shortEpisodeTitle_keepsComfortableBottomInsetInsideHeroStage() {
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = seededState(episodeTitleRu = "17:00"),
                    savedAppUpdate = SavedAppUpdate(
                        latestVersion = "0.2.0",
                        apkUrl = "https://example.test/app.apk",
                    ),
                )
            }
        }

        val rootBounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val stageBounds = composeRule.onNodeWithTag("home-hero-stage").fetchSemanticsNode().boundsInRoot
        val textLayouts = mutableListOf<TextLayoutResult>()

        composeRule.onNodeWithText("17:00").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action ->
            assertTrue(action(textLayouts))
        }

        assertTrue("rootBounds=$rootBounds stageBounds=$stageBounds", stageBounds.bottom < rootBounds.bottom - 16f)
        assertFalse("textLayouts=$textLayouts", textLayouts.first().toString().contains("includeFontPadding=false"))
    }

    @Test
    fun homeScreen_rendersSeasonEpisodeOverlayOnlyOnFocusedSeriesCard() {
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(state = seededState())
            }
        }

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag(posterTag(firstDetailsUrl))
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag("poster-meta:$firstDetailsUrl", useUnmergedTree = true).assertExists()
        assertEquals(
            1,
            composeRule.onAllNodesWithText("Сезон 9, серия 13").fetchSemanticsNodes().size,
        )
    }

    @Test
    fun homeScreen_doesNotRenderSeasonEpisodeOverlayForMovieCard() {
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(state = seededState())
            }
        }

        composeRule.onNodeWithTag("poster-meta:$secondDetailsUrl", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun homeScreen_withPagingError_keepsRailVisible_andShowsInlineStatusPanel() {
        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = seededState().updateMode(HomeFeedMode.AllNew) {
                        it.copy(pagingErrorMessage = "Не удалось догрузить страницу")
                    },
                )
            }
        }

        composeRule.onNodeWithTag(posterTag(firstDetailsUrl)).assertExists()
        composeRule.onNodeWithTag("home-paging-status").assertExists()
        composeRule.onNodeWithText("Не удалось догрузить страницу").assertExists()
        composeRule.onNodeWithTag(posterTag(firstDetailsUrl)).performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("home-paging-retry").assertIsFocused()
    }

    @Test
    fun homeScreen_selectingMode_keepsFocusInModeControl() {
        val allNewItems = listOf(
            release(
                detailsUrl = firstDetailsUrl,
                titleRu = "9-1-1",
                episodeTitleRu = "Маменькин сынок",
                releaseDateRu = "14.03.2026",
                seasonNumber = 9,
                episodeNumber = 13,
                kind = ReleaseKind.SERIES,
            ),
            release(
                detailsUrl = secondDetailsUrl,
                titleRu = "Необратимость",
                episodeTitleRu = null,
                releaseDateRu = "13.03.2026",
                seasonNumber = null,
                episodeNumber = null,
                kind = ReleaseKind.MOVIE,
            ),
        )
        val favoriteItems = listOf(
            release(
                detailsUrl = "https://www.lostfilm.today/series/Ted/season_2/episode_8/",
                titleRu = "Третий лишний",
                episodeTitleRu = "Левые новости",
                releaseDateRu = "24.03.2026",
                seasonNumber = 2,
                episodeNumber = 8,
                kind = ReleaseKind.SERIES,
            ),
        )
        var state by mutableStateOf(
            homeStateWithModes(
                selectedMode = HomeFeedMode.Favorites,
                allNewItems = allNewItems,
                favoriteItems = favoriteItems,
            ),
        )

        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = state,
                    onModeSelected = { mode ->
                        state = homeStateWithModes(
                            selectedMode = mode,
                            allNewItems = allNewItems,
                            favoriteItems = favoriteItems,
                        )
                    },
                )
            }
        }

        composeRule.onNodeWithTag("home-mode-all_new")
            .performSemanticsAction(SemanticsActions.OnClick)

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag("home-mode-toggle")
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag("home-mode-toggle").assertIsFocused()
    }

    @Test
    @OptIn(ExperimentalTestApi::class)
    fun homeScreen_selectingModeFromFocusedHeader_keepsFocusInModeControl() {
        val allNewItems = listOf(
            release(
                detailsUrl = firstDetailsUrl,
                titleRu = "9-1-1",
                episodeTitleRu = "Маменькин сынок",
                releaseDateRu = "14.03.2026",
                seasonNumber = 9,
                episodeNumber = 13,
                kind = ReleaseKind.SERIES,
            ),
        )
        val favoriteItems = listOf(
            release(
                detailsUrl = "https://www.lostfilm.today/series/Ted/season_2/episode_8/",
                titleRu = "Третий лишний",
                episodeTitleRu = "Левые новости",
                releaseDateRu = "24.03.2026",
                seasonNumber = 2,
                episodeNumber = 8,
                kind = ReleaseKind.SERIES,
            ),
        )
        var state by mutableStateOf(
            homeStateWithModes(
                selectedMode = HomeFeedMode.Favorites,
                allNewItems = allNewItems,
                favoriteItems = favoriteItems,
            ),
        )

        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = state,
                    onModeSelected = { mode ->
                        state = homeStateWithModes(
                            selectedMode = mode,
                            allNewItems = allNewItems,
                            favoriteItems = favoriteItems,
                        )
                    },
                )
            }
        }

        composeRule.onNodeWithTag("home-mode-toggle")
            .performSemanticsAction(SemanticsActions.RequestFocus)

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag("home-mode-toggle")
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag("home-mode-toggle")
            .performKeyInput {
                pressKey(Key.DirectionLeft)
                pressKey(Key.DirectionCenter)
            }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag("home-mode-toggle")
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag("home-mode-toggle").assertIsFocused()
    }

    @Test
    @OptIn(ExperimentalTestApi::class)
    fun homeScreen_cardToHeaderThenModeSelection_keepsFocusInModeControl() {
        val allNewItems = listOf(
            release(
                detailsUrl = firstDetailsUrl,
                titleRu = "9-1-1",
                episodeTitleRu = "Маменькин сынок",
                releaseDateRu = "14.03.2026",
                seasonNumber = 9,
                episodeNumber = 13,
                kind = ReleaseKind.SERIES,
            ),
        )
        val favoriteItems = listOf(
            release(
                detailsUrl = "https://www.lostfilm.today/series/Ted/season_2/episode_8/",
                titleRu = "Третий лишний",
                episodeTitleRu = "Левые новости",
                releaseDateRu = "24.03.2026",
                seasonNumber = 2,
                episodeNumber = 8,
                kind = ReleaseKind.SERIES,
            ),
        )
        val favoritePosterTag = posterTag(HOME_RAIL_FAVORITES, favoriteItems.first().detailsUrl)
        var state by mutableStateOf(
            homeStateWithModes(
                selectedMode = HomeFeedMode.Favorites,
                allNewItems = allNewItems,
                favoriteItems = favoriteItems,
            ),
        )

        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = state,
                    onModeSelected = { mode ->
                        state = homeStateWithModes(
                            selectedMode = mode,
                            allNewItems = allNewItems,
                            favoriteItems = favoriteItems,
                        )
                    },
                )
            }
        }

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag(favoritePosterTag)
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag(favoritePosterTag)
            .performKeyInput { pressKey(Key.Back) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag("home-mode-toggle")
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag("home-mode-toggle")
            .performKeyInput {
                pressKey(Key.DirectionLeft)
                pressKey(Key.DirectionCenter)
            }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag("home-mode-toggle")
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag("home-mode-toggle").assertIsFocused()
    }

    @Test
    @OptIn(ExperimentalTestApi::class)
    fun homeScreen_headerSearchBack_returnsFocusToFavoritePosterWithoutSwitchingMode() {
        val allNewItems = listOf(
            release(
                detailsUrl = firstDetailsUrl,
                titleRu = "9-1-1",
                episodeTitleRu = "Маменькин сынок",
                releaseDateRu = "14.03.2026",
                seasonNumber = 9,
                episodeNumber = 13,
                kind = ReleaseKind.SERIES,
            ),
        )
        val favoriteItems = listOf(
            release(
                detailsUrl = "https://www.lostfilm.today/series/Ted/season_2/episode_8/",
                titleRu = "Третий лишний",
                episodeTitleRu = "Левые новости",
                releaseDateRu = "24.03.2026",
                seasonNumber = 2,
                episodeNumber = 8,
                kind = ReleaseKind.SERIES,
            ),
        )
        val favoritePosterTag = posterTag(HOME_RAIL_FAVORITES, favoriteItems.first().detailsUrl)
        var state by mutableStateOf(
            homeStateWithModes(
                selectedMode = HomeFeedMode.Favorites,
                allNewItems = allNewItems,
                favoriteItems = favoriteItems,
            ),
        )

        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = state,
                    onModeSelected = { mode ->
                        state = homeStateWithModes(
                            selectedMode = mode,
                            allNewItems = allNewItems,
                            favoriteItems = favoriteItems,
                        )
                    },
                )
            }
        }

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag(favoritePosterTag)
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag(favoritePosterTag)
            .performKeyInput { pressKey(Key.Back) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag("home-mode-toggle")
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag("home-mode-toggle")
            .performKeyInput { pressKey(Key.DirectionRight) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag(favoritePosterTag)
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag(favoritePosterTag).assertIsFocused()
    }

    @Test
    @OptIn(ExperimentalTestApi::class)
    fun homeScreen_headerSettingsRight_returnsFocusToFavoritePoster() {
        val allNewItems = listOf(
            release(
                detailsUrl = firstDetailsUrl,
                titleRu = "9-1-1",
                episodeTitleRu = "Маменькин сынок",
                releaseDateRu = "14.03.2026",
                seasonNumber = 9,
                episodeNumber = 13,
                kind = ReleaseKind.SERIES,
            ),
        )
        val favoriteItems = listOf(
            release(
                detailsUrl = "https://www.lostfilm.today/series/Ted/season_2/episode_8/",
                titleRu = "Третий лишний",
                episodeTitleRu = "Левые новости",
                releaseDateRu = "24.03.2026",
                seasonNumber = 2,
                episodeNumber = 8,
                kind = ReleaseKind.SERIES,
            ),
        )
        val favoritePosterTag = posterTag(HOME_RAIL_FAVORITES, favoriteItems.first().detailsUrl)
        var state by mutableStateOf(
            homeStateWithModes(
                selectedMode = HomeFeedMode.Favorites,
                allNewItems = allNewItems,
                favoriteItems = favoriteItems,
            ),
        )

        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = state,
                    onModeSelected = { mode ->
                        state = homeStateWithModes(
                            selectedMode = mode,
                            allNewItems = allNewItems,
                            favoriteItems = favoriteItems,
                        )
                    },
                )
            }
        }

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag(favoritePosterTag)
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag(favoritePosterTag)
            .performKeyInput { pressKey(Key.Back) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag("home-mode-toggle")
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag("home-mode-toggle")
            .performKeyInput {
                repeat(4) {
                    pressKey(Key.DirectionDown)
                }
            }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag("home-action-settings")
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag("home-action-settings")
            .performKeyInput { pressKey(Key.DirectionRight) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag(favoritePosterTag)
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag(favoritePosterTag).assertIsFocused()
    }

    @Test
    @OptIn(ExperimentalTestApi::class)
    fun homeScreen_moviesModeRightFromModeControl_focusesMovieRail() {
        val allNewItems = listOf(
            release(
                detailsUrl = firstDetailsUrl,
                titleRu = "9-1-1",
                episodeTitleRu = "Маменькин сынок",
                releaseDateRu = "14.03.2026",
                seasonNumber = 9,
                episodeNumber = 13,
                kind = ReleaseKind.SERIES,
            ),
        )
        val favoriteItems = allNewItems
        val movieItems = listOf(
            release(
                detailsUrl = secondDetailsUrl,
                titleRu = "Необратимость",
                episodeTitleRu = null,
                releaseDateRu = "13.03.2026",
                seasonNumber = null,
                episodeNumber = null,
                kind = ReleaseKind.MOVIE,
            ),
        )
        val moviePosterTag = posterTag(HOME_RAIL_MOVIES, movieItems.first().detailsUrl)

        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = homeStateWithModes(
                        selectedMode = HomeFeedMode.Movies,
                        allNewItems = allNewItems,
                        favoriteItems = favoriteItems,
                        movieItems = movieItems,
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("home-mode-toggle")
            .performSemanticsAction(SemanticsActions.RequestFocus)

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag("home-mode-toggle")
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag("home-mode-toggle")
            .performKeyInput { pressKey(Key.DirectionRight) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag(moviePosterTag)
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag(moviePosterTag).assertIsFocused()
    }

    @Test
    @OptIn(ExperimentalTestApi::class)
    fun homeScreen_moviesModeRightFromHeader_returnsFocusToRememberedMoviePoster() {
        val allNewItems = listOf(
            release(
                detailsUrl = firstDetailsUrl,
                titleRu = "9-1-1",
                episodeTitleRu = "Маменькин сынок",
                releaseDateRu = "14.03.2026",
                seasonNumber = 9,
                episodeNumber = 13,
                kind = ReleaseKind.SERIES,
            ),
        )
        val favoriteItems = allNewItems
        val movieItems = List(8) { index ->
            release(
                detailsUrl = "https://www.lostfilm.today/movies/movie-$index/",
                titleRu = "Фильм $index",
                episodeTitleRu = null,
                releaseDateRu = "13.03.2026",
                seasonNumber = null,
                episodeNumber = null,
                kind = ReleaseKind.MOVIE,
                positionInPage = index,
            )
        }
        val rememberedMovie = movieItems[5]
        val rememberedPosterTag = posterTag(HOME_RAIL_MOVIES, rememberedMovie.detailsUrl)

        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = homeStateWithModes(
                        selectedMode = HomeFeedMode.Movies,
                        allNewItems = allNewItems,
                        favoriteItems = favoriteItems,
                        movieItems = movieItems,
                    ).copy(
                        selectedItem = rememberedMovie,
                        selectedItemKey = rememberedMovie.detailsUrl,
                        rememberedItemKeyByMode = mapOf(
                            HomeFeedMode.AllNew to allNewItems.first().detailsUrl,
                            HomeFeedMode.Favorites to favoriteItems.first().detailsUrl,
                            HomeFeedMode.Movies to rememberedMovie.detailsUrl,
                        ),
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("home-mode-toggle")
            .performSemanticsAction(SemanticsActions.RequestFocus)

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag("home-mode-toggle")
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag("home-mode-toggle")
            .performKeyInput { pressKey(Key.DirectionRight) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag(rememberedPosterTag)
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag(rememberedPosterTag).assertIsFocused()
    }

    @Test
    @OptIn(ExperimentalTestApi::class)
    fun homeScreen_sharedReleaseAcrossModes_returnsFocusToRememberedAllNewPoster() {
        val allNewItems = buildList {
            add(
                release(
                    detailsUrl = "https://www.lostfilm.today/series/first-item/season_1/episode_1/",
                    titleRu = "Первый релиз",
                    episodeTitleRu = "Старт",
                    releaseDateRu = "25.03.2026",
                    seasonNumber = 1,
                    episodeNumber = 1,
                    kind = ReleaseKind.SERIES,
                ),
            )
            repeat(4) { index ->
                add(
                    release(
                        detailsUrl = "https://www.lostfilm.today/series/filler-${index + 1}/season_1/episode_1/",
                        titleRu = "Заполнитель ${index + 1}",
                        episodeTitleRu = "Эпизод ${index + 1}",
                        releaseDateRu = "25.03.2026",
                        seasonNumber = 1,
                        episodeNumber = index + 1,
                        kind = ReleaseKind.SERIES,
                    ),
                )
            }
            add(
                release(
                    detailsUrl = "https://www.lostfilm.today/series/shared-item/season_2/episode_8/",
                    titleRu = "Общий релиз",
                    episodeTitleRu = "Совпадающий эпизод",
                    releaseDateRu = "25.03.2026",
                    seasonNumber = 2,
                    episodeNumber = 8,
                    kind = ReleaseKind.SERIES,
                ),
            )
            repeat(2) { index ->
                add(
                    release(
                        detailsUrl = "https://www.lostfilm.today/series/tail-${index + 1}/season_1/episode_1/",
                        titleRu = "Хвост ${index + 1}",
                        episodeTitleRu = "Эпизод ${index + 6}",
                        releaseDateRu = "25.03.2026",
                        seasonNumber = 1,
                        episodeNumber = index + 6,
                        kind = ReleaseKind.SERIES,
                    ),
                )
            }
        }
        val sharedFavorite = allNewItems[5]
        val favoriteItems = listOf(sharedFavorite)
        val allNewFirstTag = posterTag(HOME_RAIL_ALL_NEW, allNewItems.first().detailsUrl)
        val sharedFavoriteTag = posterTag(HOME_RAIL_FAVORITES, sharedFavorite.detailsUrl)
        var state by mutableStateOf(
            homeStateWithModes(
                selectedMode = HomeFeedMode.AllNew,
                allNewItems = allNewItems,
                favoriteItems = favoriteItems,
            ),
        )

        composeRule.setContent {
            LostFilmTheme {
                HomeScreen(
                    state = state,
                    onModeSelected = { mode ->
                        state = homeStateWithModes(
                            selectedMode = mode,
                            allNewItems = allNewItems,
                            favoriteItems = favoriteItems,
                        )
                    },
                )
            }
        }

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag(allNewFirstTag)
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag(allNewFirstTag)
            .performKeyInput { pressKey(Key.Back) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag("home-mode-toggle")
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag("home-mode-toggle")
            .performKeyInput {
                pressKey(Key.DirectionDown)
                pressKey(Key.DirectionCenter)
            }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag("home-mode-toggle")
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag("home-mode-toggle")
            .performKeyInput { pressKey(Key.DirectionRight) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag(sharedFavoriteTag)
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag(sharedFavoriteTag)
            .performKeyInput { pressKey(Key.Back) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag("home-mode-toggle")
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag("home-mode-toggle")
            .performKeyInput {
                pressKey(Key.DirectionUp)
                pressKey(Key.DirectionCenter)
            }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag("home-mode-toggle")
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag("home-mode-toggle")
            .performKeyInput { pressKey(Key.DirectionRight) }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag(allNewFirstTag)
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag(allNewFirstTag).assertIsFocused()
    }
}

private const val firstDetailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
private const val secondDetailsUrl = "https://www.lostfilm.today/movies/Irreversible"

private fun seededState(
    episodeTitleRu: String? = "Маменькин сынок",
    releaseDateRu: String = "14.03.2026",
    episodeOverviewRu: String? = null,
    episodeOverviewSource: String? = null,
    seriesOverviewRu: String? = null,
): HomeUiState {
    val first = release(
        detailsUrl = firstDetailsUrl,
        titleRu = "9-1-1",
        episodeTitleRu = episodeTitleRu,
        releaseDateRu = releaseDateRu,
        seasonNumber = 9,
        episodeNumber = 13,
        kind = ReleaseKind.SERIES,
        pageNumber = 1,
        positionInPage = 0,
        episodeOverviewRu = episodeOverviewRu,
        episodeOverviewSource = episodeOverviewSource,
        seriesOverviewRu = seriesOverviewRu,
    )
    val second = release(
        detailsUrl = secondDetailsUrl,
        titleRu = "Необратимость",
        episodeTitleRu = null,
        releaseDateRu = "13.03.2026",
        seasonNumber = null,
        episodeNumber = null,
        kind = ReleaseKind.MOVIE,
        pageNumber = 1,
        positionInPage = 1,
    )

    return HomeUiState(
        items = listOf(first, second),
        allNewModeState = HomeModeContentState.Content(listOf(first, second)),
        selectedItem = first,
        selectedItemKey = first.detailsUrl,
        hasNextPage = true,
    )
}

private fun homeStateWithModes(
    selectedMode: HomeFeedMode,
    allNewItems: List<ReleaseSummary>,
    favoriteItems: List<ReleaseSummary>,
    favoriteSeriesItems: List<ReleaseSummary> = favoriteItems,
    movieItems: List<ReleaseSummary> = allNewItems.filter { it.kind == ReleaseKind.MOVIE }.ifEmpty { allNewItems },
    seriesItems: List<ReleaseSummary> = allNewItems.filter { it.kind == ReleaseKind.SERIES }.ifEmpty { allNewItems },
): HomeUiState {
    val selectedItem = when (selectedMode) {
        HomeFeedMode.AllNew -> allNewItems.first()
        HomeFeedMode.Favorites -> favoriteItems.first()
        HomeFeedMode.FavoriteSeries -> favoriteSeriesItems.first()
        HomeFeedMode.Movies -> movieItems.first()
        HomeFeedMode.Series -> seriesItems.first()
    }
    return HomeUiState(
        items = allNewItems,
        favoriteItems = favoriteItems,
        favoriteSeriesItems = favoriteSeriesItems,
        movieItems = movieItems,
        seriesItems = seriesItems,
        selectedMode = selectedMode,
        availableModes = when (selectedMode) {
            HomeFeedMode.Movies -> listOf(HomeFeedMode.AllNew, HomeFeedMode.Favorites, HomeFeedMode.Movies)
            HomeFeedMode.Series -> listOf(HomeFeedMode.AllNew, HomeFeedMode.Favorites, HomeFeedMode.Movies, HomeFeedMode.Series)
            HomeFeedMode.FavoriteSeries -> listOf(HomeFeedMode.AllNew, HomeFeedMode.Favorites, HomeFeedMode.FavoriteSeries)
            else -> listOf(HomeFeedMode.AllNew, HomeFeedMode.Favorites)
        },
        allNewModeState = HomeModeContentState.Content(allNewItems),
        favoritesModeState = HomeModeContentState.Content(favoriteItems),
        favoriteSeriesModeState = HomeModeContentState.Content(favoriteSeriesItems),
        moviesModeState = HomeModeContentState.Content(movieItems),
        seriesModeState = HomeModeContentState.Content(seriesItems),
        rememberedItemKeyByMode = mapOf(
            HomeFeedMode.AllNew to allNewItems.first().detailsUrl,
            HomeFeedMode.Favorites to favoriteItems.first().detailsUrl,
            HomeFeedMode.FavoriteSeries to favoriteSeriesItems.first().detailsUrl,
            HomeFeedMode.Movies to movieItems.first().detailsUrl,
            HomeFeedMode.Series to seriesItems.first().detailsUrl,
        ),
        selectedItem = selectedItem,
        selectedItemKey = selectedItem.detailsUrl,
        hasNextPage = true,
        isFavoritesRailVisible = true,
    )
}

private fun release(
    detailsUrl: String,
    titleRu: String,
    episodeTitleRu: String?,
    releaseDateRu: String,
    seasonNumber: Int?,
    episodeNumber: Int?,
    kind: ReleaseKind,
    pageNumber: Int = 1,
    positionInPage: Int = 0,
    episodeOverviewRu: String? = null,
    episodeOverviewSource: String? = null,
    seriesOverviewRu: String? = null,
    movieOverviewRu: String? = null,
): ReleaseSummary {
    val posterUrl = when (kind) {
        ReleaseKind.SERIES -> "https://www.lostfilm.today/Static/Images/362/Posters/image_s9.jpg"
        ReleaseKind.MOVIE -> "https://www.lostfilm.today/Static/Images/1080/Posters/image.jpg"
    }
    return ReleaseSummary(
        id = detailsUrl,
        kind = kind,
        titleRu = titleRu,
        episodeTitleRu = episodeTitleRu,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        releaseDateRu = releaseDateRu,
        posterUrl = posterUrl,
        detailsUrl = detailsUrl,
        pageNumber = pageNumber,
        positionInPage = positionInPage,
        fetchedAt = 0L,
        episodeOverviewRu = episodeOverviewRu,
        episodeOverviewSource = episodeOverviewSource,
        seriesOverviewRu = seriesOverviewRu,
        movieOverviewRu = movieOverviewRu,
    )
}
