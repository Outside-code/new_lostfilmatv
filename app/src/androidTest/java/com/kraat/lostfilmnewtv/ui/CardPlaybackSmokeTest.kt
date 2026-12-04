package com.kraat.lostfilmnewtv.ui

import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.kraat.lostfilmnewtv.MainActivity
import com.kraat.lostfilmnewtv.data.auth.AuthRepositoryContract
import com.kraat.lostfilmnewtv.data.db.LostFilmDatabase
import com.kraat.lostfilmnewtv.data.model.AuthState
import com.kraat.lostfilmnewtv.data.model.PageState
import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import com.kraat.lostfilmnewtv.data.model.ReleaseSummary
import com.kraat.lostfilmnewtv.data.network.OkHttpLostFilmHttpClient
import com.kraat.lostfilmnewtv.data.parser.LostFilmDetailsParser
import com.kraat.lostfilmnewtv.data.parser.LostFilmFavoriteSeriesParser
import com.kraat.lostfilmnewtv.data.parser.LostFilmListParser
import com.kraat.lostfilmnewtv.data.parser.LostFilmSeasonEpisodesParser
import com.kraat.lostfilmnewtv.data.repository.LostFilmRepository
import com.kraat.lostfilmnewtv.data.repository.LostFilmRepositoryImpl
import com.kraat.lostfilmnewtv.data.poster.TmdbEnrichmentServiceImpl
import com.kraat.lostfilmnewtv.data.poster.TmdbPosterResolver
import com.kraat.lostfilmnewtv.di.TestFakeAuthRepository
import com.kraat.lostfilmnewtv.di.TestFakeRepository
import com.kraat.lostfilmnewtv.playback.PlaybackPreferencesStore
import com.kraat.lostfilmnewtv.playback.PlaybackQualityPreference
import com.kraat.lostfilmnewtv.ui.home.HomeFeedMode
import com.kraat.lostfilmnewtv.ui.home.posterTag
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

@HiltAndroidTest
@OptIn(ExperimentalTestApi::class)
class CardPlaybackSmokeTest {
    private val hiltRule = HiltAndroidRule(this)
    private val composeRule = createEmptyComposeRule()

    @get:Rule
    val ruleChain = RuleChain.outerRule(hiltRule).around(composeRule)

    @Inject lateinit var repository: LostFilmRepository
    @Inject lateinit var authRepository: AuthRepositoryContract
    @Inject lateinit var preferences: PlaybackPreferencesStore
    @Inject lateinit var tmdbResolver: TmdbPosterResolver

    @Test
    fun focusedCardUsesPrefetchedPlayback_andSettingsSelectExactQuality() {
        hiltRule.inject()
        preferences.writeHomeSelectedFeedMode(HomeFeedMode.AllNew)
        preferences.writeDefaultQuality(PlaybackQualityPreference.Q1080)
        (authRepository as TestFakeAuthRepository).authState = AuthState(isAuthenticated = true, session = null)
        val cold = movie("Cold")
        val warm = movie("Warm")
        val warmReady = AtomicBoolean()
        val playbackRequests = AtomicInteger()

        val database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), LostFilmDatabase::class.java,
        ).build()
        try {
            val client = OkHttpLostFilmHttpClient(okHttpClient = OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                if (request.url.encodedPath in setOf("/v_search.php", "/V/")) {
                    playbackRequests.incrementAndGet()
                }
                SystemClock.sleep(350)
                val body = when (request.url.encodedPath) {
                    "/v_search.php" -> """<a href="/V/?id=${request.url.queryParameter("a")}">скачать</a>"""
                    "/V/" -> {
                        """
                        <div class="inner-box--item"><div class="inner-box--label">1080</div>
                        <div class="inner-box--link main"><a href="https://n.tracktor.site/td.php?s=fullhd">1080p</a></div></div>
                        <div class="inner-box--item"><div class="inner-box--label">720p</div>
                        <div class="inner-box--link main"><a href="https://n.tracktor.site/td.php?s=hd">720p</a></div></div>
                        """.trimIndent()
                    }
                    else -> """
                        <h1 class="title-ru">${request.url.pathSegments.last { it.isNotBlank() }}</h1>
                        <div class="external-btn" onclick="PlayEpisode('${if (request.url.encodedPath.contains("Cold")) 12 else 13}')"></div>
                    """.trimIndent()
                }
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(body.toResponseBody()).build()
            }.build())
            val cardRepository = LostFilmRepositoryImpl(
                httpClient = client,
                releaseDao = database.releaseDao(),
                tmdbPosterDao = database.tmdbPosterDao(),
                listParser = LostFilmListParser(),
                detailsParser = LostFilmDetailsParser(),
                favoriteSeriesParser = LostFilmFavoriteSeriesParser(),
                seasonEpisodesParser = LostFilmSeasonEpisodesParser(),
                hasAuthenticatedSession = { true },
                tmdbResolver = tmdbResolver,
                tmdbEnrichmentService = TmdbEnrichmentServiceImpl(tmdbResolver, database.releaseDao()),
                favoritesRepository = dagger.Lazy { repository as TestFakeRepository },
            )
            (repository as TestFakeRepository).apply {
                pageState = PageState.Content(1, listOf(cold, warm), hasNextPage = false, isStale = false)
                this.cardRepository = cardRepository
                onPrefetch = { url ->
                    if (url == warm.detailsUrl) {
                        cardRepository.prefetchCardPlayback(url)
                        warmReady.set(true)
                    }
                }
            }

            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                waitForText("Свежие релизы")
                press("home-mode-toggle", Key.DirectionRight)
                val coldMs = openDetails(cold, expectedQuality = "1080p")
                assertEquals(2, playbackRequests.get())
                scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                waitForText("Свежие релизы")
                press(posterTag(cold.detailsUrl), Key.DirectionRight)
                composeRule.waitUntil(timeoutMillis = 8_000) { warmReady.get() }
                assertEquals(4, playbackRequests.get())
                val warmMs = openDetails(warm, expectedQuality = "1080p")
                assertEquals(4, playbackRequests.get())
                scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                waitForText("Свежие релизы")
                preferences.writeDefaultQuality(PlaybackQualityPreference.Q720)
                openDetails(warm, expectedQuality = "720p")
                Log.i("CardPlaybackTiming", "fixture, opening to focused Watch: cold=${coldMs}ms preloaded=${warmMs}ms")
                assertEquals(4, playbackRequests.get())
            }
        } finally {
            database.close()
        }
    }

    private fun openDetails(movie: ReleaseSummary, expectedQuality: String): Long {
        val start = SystemClock.elapsedRealtime()
        press(posterTag(movie.detailsUrl), Key.DirectionCenter)
        waitForText(expectedQuality)
        composeRule.onNodeWithText(expectedQuality).assertIsEnabled().assertIsFocused()
        return SystemClock.elapsedRealtime() - start
    }

    private fun press(tag: String, key: Key) {
        composeRule.onNodeWithTag(tag).assertIsFocused().performKeyInput {
            keyDown(key)
            keyUp(key)
        }
    }

    private fun waitForText(text: String) {
        composeRule.waitUntil(conditionDescription = text, timeoutMillis = 8_000) {
            composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun movie(title: String): ReleaseSummary {
        val url = "https://www.lostfilm.today/movies/$title"
        return ReleaseSummary(
            id = url, kind = ReleaseKind.MOVIE, titleRu = title, episodeTitleRu = null,
            seasonNumber = null, episodeNumber = null, releaseDateRu = "",
            posterUrl = "", detailsUrl = url, pageNumber = 1, positionInPage = 0, fetchedAt = 0,
        )
    }
}
