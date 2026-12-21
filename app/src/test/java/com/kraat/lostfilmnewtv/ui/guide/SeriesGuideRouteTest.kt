package com.kraat.lostfilmnewtv.ui.guide

import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.input.InputMode
import androidx.lifecycle.SavedStateHandle
import androidx.compose.runtime.mutableStateOf
import com.kraat.lostfilmnewtv.playback.history.PlaybackHistoryEntry
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import com.kraat.lostfilmnewtv.data.model.FavoriteMutationResult
import com.kraat.lostfilmnewtv.data.model.FavoriteReleasesResult
import com.kraat.lostfilmnewtv.data.model.PageState
import com.kraat.lostfilmnewtv.data.model.SeriesGuide
import com.kraat.lostfilmnewtv.data.model.SeriesGuideEpisode
import com.kraat.lostfilmnewtv.data.model.SeriesGuideSeason
import com.kraat.lostfilmnewtv.data.repository.DetailsResult
import com.kraat.lostfilmnewtv.data.repository.LostFilmRepository
import com.kraat.lostfilmnewtv.data.repository.FavoritesRepository
import com.kraat.lostfilmnewtv.data.model.FavoriteSeriesResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import com.kraat.lostfilmnewtv.data.repository.SeriesGuideResult
import com.kraat.lostfilmnewtv.navigation.AppDestination
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SeriesGuideRouteTest {
    @get:Rule
    val composeRule = createComposeRule(ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    @Test
    fun catalogSkipsUpcomingSeasonButExplicitEpisodeStillWins() {
        val guide = testGuide("https://www.lostfilm.today/series/Ted/")
        val future = guide.seasons.first().episodes.first().copy(
            detailsUrl = "https://www.lostfilm.today/series/Ted/season_3/episode_1/",
            seasonNumber = 3, episodeNumber = 1, isAvailable = false,
        )
        val catalog = guide.copy(seasons = listOf(SeriesGuideSeason(3, listOf(future))) + guide.seasons)
        assertEquals(1, catalog.initialSeasonIndex())
        assertEquals(0, catalog.copy(selectedEpisodeDetailsUrl = future.detailsUrl).initialSeasonIndex())
    }

    @Test
    fun route_favoriteButtonAddsSeriesAndReflectsSavedState() {
        val url = "https://www.lostfilm.today/series/Ted/season_2/episode_8/"
        val repository = FakeSeriesGuideRepository.success(url).apply { favoriteResult = FavoriteMutationResult.Updated }
        var changed = false
        composeRule.setContent {
            SeriesGuideRoute(onPlayEpisode = {}, onFavoriteChanged = { _, favorite -> changed = favorite },
                viewModel = routeViewModel(url, repository))
        }
        composeRule.waitForText("Третий лишний")
        composeRule.onNodeWithTag("series-guide-favorite").performClick()
        composeRule.waitForText("♥ В избранном")
        composeRule.waitUntil(5000) { changed }
    }

    @Test
    fun route_showsGuideContent_andMarksCurrentEpisodeSelected() {
        val currentEpisodeUrl = "https://www.lostfilm.today/series/Ted/season_2/episode_8/"

        composeRule.setContent {
            SeriesGuideRoute(
                onPlayEpisode = {},
                viewModel = routeViewModel(
                    currentEpisodeUrl,
                    FakeSeriesGuideRepository.success(currentEpisodeUrl),
                ),
            )
        }

        composeRule.waitForText("Третий лишний")
        composeRule.onNodeWithTag("series-guide-row-$currentEpisodeUrl").assertIsSelected()
    }

    @Test
    fun watchMarkUpdatesOpenGuideWithoutDroppingResumeOrMovingSelection() {
        val url = "https://www.lostfilm.today/series/Ted/season_2/episode_8/"
        val vm = routeViewModel(url, FakeSeriesGuideRepository.success(url))
        val history = mutableStateOf(emptyList<PlaybackHistoryEntry>())
        composeRule.setContent {
            SeriesGuideRoute(onPlayEpisode = {}, viewModel = vm, playbackHistory = history.value)
        }
        composeRule.waitForText("Просмотрено 1 из 2")
        history.value = listOf(PlaybackHistoryEntry(
            url.replace(".today", ".download"), "Тед", startedAt = 1, positionMs = 62_000, watchedBy = "viewer",
        ))
        composeRule.waitForText("Просмотрено 2 из 2")
        composeRule.onNodeWithTag("series-guide-row-$url").assertIsSelected()
        composeRule.onNodeWithTag("series-guide-resume").assertExists()
    }

    @Test
    fun route_focusesCurrentEpisodeRow_afterFirstComposition() {
        val currentEpisodeUrl = "https://www.lostfilm.today/series/Ted/season_2/episode_8/"

        composeRule.setContent {
            SeriesGuideRoute(
                onPlayEpisode = {},
                viewModel = routeViewModel(
                    currentEpisodeUrl,
                    FakeSeriesGuideRepository.success(currentEpisodeUrl),
                ),
            )
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val node = composeRule.onAllNodesWithTag("series-guide-row-$currentEpisodeUrl")
                .fetchSemanticsNodes()
                .singleOrNull()
                ?: return@waitUntil false
            SemanticsProperties.Focused in node.config && node.config[SemanticsProperties.Focused]
        }

        composeRule.onNodeWithTag("series-guide-row-$currentEpisodeUrl").assertIsFocused()
    }

    @Test
    fun route_showsRetryState_whenGuideLoadFails() {
        val currentEpisodeUrl = "https://www.lostfilm.today/series/Ted/season_2/episode_8/"

        composeRule.setContent {
            SeriesGuideRoute(
                onPlayEpisode = {},
                viewModel = routeViewModel(
                    currentEpisodeUrl,
                    FakeSeriesGuideRepository.error(currentEpisodeUrl, "offline"),
                ),
            )
        }

        composeRule.waitForText("offline")
        composeRule.onNodeWithText("Повторить").assertExists()
    }

    @Test
    fun route_callsOnPlayEpisode_whenEpisodeRowIsClicked() {
        val currentEpisodeUrl = "https://www.lostfilm.today/series/Ted/season_2/episode_8/"
        val targetEpisodeUrl = "https://www.lostfilm.today/series/Ted/season_2/episode_7/"
        var openedUrl: String? = null

        composeRule.setContent {
            SeriesGuideRoute(
                onPlayEpisode = { openedUrl = it },
                viewModel = routeViewModel(
                    currentEpisodeUrl,
                    FakeSeriesGuideRepository.success(currentEpisodeUrl),
                ),
            )
        }

        composeRule.waitForTag("series-guide-row-$targetEpisodeUrl")
        composeRule.onNodeWithTag("series-guide-row-$targetEpisodeUrl")
            .performSemanticsAction(SemanticsActions.OnClick)

        assertEquals(targetEpisodeUrl, openedUrl)
    }
}

private fun ComposeContentTestRule.waitForTag(tag: String) {
    waitUntil(timeoutMillis = 5_000) {
        onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    }
}

private fun ComposeContentTestRule.waitForText(text: String) {
    waitUntil(timeoutMillis = 5_000) {
        onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }
}

private fun routeViewModel(
    detailsUrl: String,
    repository: LostFilmRepository,
): SeriesGuideViewModel = SeriesGuideViewModel(
    repository = repository,
    favoritesRepository = repository as FavoritesRepository,
    savedStateHandle = SavedStateHandle(
        mapOf(AppDestination.SeriesGuide.detailsUrlArg to detailsUrl),
    ),
    ioDispatcher = Dispatchers.Unconfined,
)

private class FakeSeriesGuideRepository(
    private val scriptedGuideResults: ConcurrentHashMap<String, MutableList<SeriesGuideResult>>,
) : LostFilmRepository, FavoritesRepository {
    override fun observeFavoriteReleases(pageNumber: Int): Flow<FavoriteReleasesResult> = flow { emit(FavoriteReleasesResult.Unavailable()) }
    override suspend fun loadFavoriteSeries(): FavoriteSeriesResult = FavoriteSeriesResult.Unavailable()
    override suspend fun invalidateCache() {}
    var favoriteResult: FavoriteMutationResult = FavoriteMutationResult.RequiresLogin()
    val loadedGuideUrls = CopyOnWriteArrayList<String>()

    override suspend fun loadPage(pageNumber: Int): PageState {
        error("Page loading is not used in guide route tests")
    }

    override suspend fun loadDetails(detailsUrl: String): DetailsResult {
        return DetailsResult.Error(detailsUrl, "Нет описания")
    }

    override suspend fun loadSeriesGuide(detailsUrl: String): SeriesGuideResult {
        loadedGuideUrls += detailsUrl
        return scriptedGuideResults[detailsUrl]?.removeAt(0)
            ?: error("No scripted guide result for $detailsUrl")
    }

    override suspend fun loadWatchedState(detailsUrl: String): Boolean? = null

    override suspend fun setEpisodeWatched(detailsUrl: String, playEpisodeId: String, targetWatched: Boolean): Boolean? = targetWatched

    override suspend fun setFavorite(detailsUrl: String, targetFavorite: Boolean): FavoriteMutationResult {
        return favoriteResult
    }

    companion object {
        fun success(selectedEpisodeUrl: String): FakeSeriesGuideRepository {
            return FakeSeriesGuideRepository(
                scriptedGuideResults = ConcurrentHashMap(
                    mapOf(
                        selectedEpisodeUrl to mutableListOf(
                            SeriesGuideResult.Success(testGuide(selectedEpisodeUrl)),
                        ),
                    ),
                ),
            )
        }

        fun error(detailsUrl: String, message: String): FakeSeriesGuideRepository {
            return FakeSeriesGuideRepository(
                scriptedGuideResults = ConcurrentHashMap(
                    mapOf(
                        detailsUrl to mutableListOf(
                            SeriesGuideResult.Error(message),
                        ),
                    ),
                ),
            )
        }
    }
}

private fun testGuide(selectedEpisodeUrl: String): SeriesGuide {
    return SeriesGuide(
        seriesTitleRu = "Третий лишний",
        seriesUrl = "https://www.lostfilm.today/series/Ted/",
        posterUrl = "https://www.lostfilm.today/Static/Images/810/Posters/image.jpg",
        selectedEpisodeDetailsUrl = selectedEpisodeUrl,
        seasons = listOf(
            SeriesGuideSeason(
                seasonNumber = 2,
                episodes = listOf(
                    SeriesGuideEpisode(
                        detailsUrl = "https://www.lostfilm.today/series/Ted/season_2/episode_8/",
                        episodeId = "810002008",
                        seasonNumber = 2,
                        episodeNumber = 8,
                        episodeTitleRu = "Левые новости",
                        releaseDateRu = "24.03.2026",
                        isWatched = false,
                    ),
                    SeriesGuideEpisode(
                        detailsUrl = "https://www.lostfilm.today/series/Ted/season_2/episode_7/",
                        episodeId = "810002007",
                        seasonNumber = 2,
                        episodeNumber = 7,
                        episodeTitleRu = "Сьюзен мотает срок",
                        releaseDateRu = "21.03.2026",
                        isWatched = true,
                    ),
                ),
            ),
        ),
    )
}
