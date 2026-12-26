package com.kraat.lostfilmnewtv.data.network

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import coil3.annotation.ExperimentalCoilApi
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.asImage
import coil3.network.HttpException
import coil3.network.NetworkResponse
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import coil3.request.transformations
import coil3.transform.CircleCropTransformation
import coil3.size.Size
import com.kraat.lostfilmnewtv.data.parser.LostFilmBaseUrl
import com.kraat.lostfilmnewtv.data.poster.CatalogPosterIndex
import java.net.SocketTimeoutException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LostFilmArtworkInterceptorTest {
    private val sourcePath = "/Static/Images/123/Posters/image_s2.jpg"
    private val portraitPath = "/Static/Images/123/Posters/t_shmoster_s2.jpg"
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun missingPortraitFallsBackAndIsNotRequestedAgain() = runTest {
        val source = "${LostFilmBaseUrl.get()}$sourcePath"
        val portrait = "${LostFilmBaseUrl.get()}$portraitPath"
        for (code in listOf(404, 410)) {
            val interceptor = LostFilmArtworkInterceptor()
            val chain = recordingChain { request ->
                if (request.data == portrait) httpError(request, code) else success(request)
            }

            assertEquals(source, interceptor.intercept(chain).request.data)
            assertEquals(source, interceptor.intercept(chain).request.data)
            assertEquals(listOf(portrait, source, source), chain.urls)
        }
    }

    @Test
    fun transientPortraitFailureStaysRetryable() = runTest {
        val source = "${LostFilmBaseUrl.get()}$sourcePath"
        val portrait = "${LostFilmBaseUrl.get()}$portraitPath"
        val transientErrors: List<(ImageRequest) -> ErrorResult> = listOf(
            { httpError(it, 503) },
            { ErrorResult(null, it, SocketTimeoutException("Test timeout")) },
        )
        for (failure in transientErrors) {
            val interceptor = LostFilmArtworkInterceptor()
            var portraitAttempts = 0
            val chain = recordingChain { request ->
                if (request.data == portrait && ++portraitAttempts == 1) failure(request)
                else success(request)
            }

            assertEquals(source, interceptor.intercept(chain).request.data)
            assertEquals(portrait, interceptor.intercept(chain).request.data)
            assertEquals(listOf(portrait, source, portrait), chain.urls)
        }
    }

    @Test
    fun missingPortraitCanAppearWithoutRestartingTheApp() = runTest {
        val source = "${LostFilmBaseUrl.get()}$sourcePath"
        val portrait = "${LostFilmBaseUrl.get()}$portraitPath"
        var now = 0L
        val interceptor = LostFilmArtworkInterceptor(nowMillis = { now })
        val chain = recordingChain { request ->
            if (request.data == portrait && now == 0L) httpError(request, 404) else success(request)
        }

        assertEquals(source, interceptor.intercept(chain).request.data)
        now = 60_000L
        assertEquals(source, interceptor.intercept(chain).request.data)
        now = 5 * 60_000L
        assertEquals(portrait, interceptor.intercept(chain).request.data)
        assertEquals(listOf(portrait, source, source, portrait), chain.urls)
    }

    @Test
    fun changingMirrorTriesThePortraitEvenWhenItWasMissingOnTheOldMirror() = runTest {
        val originalHost = LostFilmBaseUrl.get()
        val oldPortrait = "${LostFilmBaseUrl.TODAY}$portraitPath"
        val oldSource = "${LostFilmBaseUrl.TODAY}$sourcePath"
        val newPortrait = "${LostFilmBaseUrl.DOWNLOAD}$portraitPath"
        val interceptor = LostFilmArtworkInterceptor()
        val chain = recordingChain { request ->
            if (request.data == oldPortrait) httpError(request, 404) else success(request)
        }

        try {
            LostFilmBaseUrl.set(LostFilmBaseUrl.TODAY)
            assertEquals(oldSource, interceptor.intercept(chain).request.data)
            LostFilmBaseUrl.set(LostFilmBaseUrl.DOWNLOAD)
            assertEquals(newPortrait, interceptor.intercept(chain).request.data)
            assertEquals(listOf(oldPortrait, oldSource, newPortrait), chain.urls)
        } finally {
            LostFilmBaseUrl.set(originalHost)
        }
    }

    @Test
    fun seriesGuideUsesASeasonPortraitInsteadOfTheSeriesBanner() = runTest {
        val banner = "${LostFilmBaseUrl.get()}/Static/Images/1107/Posters/poster.jpg"
        val portrait = "${LostFilmBaseUrl.get()}/Static/Images/1107/Posters/shmoster_s1.jpg"
        val request = ImageRequest.Builder(context).data(banner)
            .apply { extras.set(LOSTFILM_SERIES_PORTRAIT, true) }
            .build()
        val chain = RecordingChain(request, handler = { success(it) })

        assertEquals(portrait, LostFilmArtworkInterceptor().intercept(chain).request.data)
        assertEquals(listOf(portrait), chain.urls)
    }

    @Test
    fun catalogPreviewUsesIndexedPortraitBeforeGuessingTheSeasonFile() = runTest {
        val banner = "${LostFilmBaseUrl.get()}/Static/Images/1133/Posters/poster.jpg"
        val badPortrait = "${LostFilmBaseUrl.get()}/Static/Images/1133/Posters/shmoster_s1.jpg"
        val fallback = "https://image.tmdb.org/t/p/w500/widows.jpg"
        val index = CatalogPosterIndex {
            """{"entries":{"/series/Widows_Bay":{"tmdbId":123,"posterPath":"/widows.jpg"}}}"""
        }
        val request = ImageRequest.Builder(context).data(banner)
            .apply { extras.set(LOSTFILM_SERIES_PORTRAIT, true) }
            .artworkDetailsUrl("${LostFilmBaseUrl.get()}/series/Widows_Bay/season_1/episode_1")
            .build()
        val chain = RecordingChain(request, size = Size(260, 390), handler = {
            if (it.data == badPortrait) success(it, width = 60, height = 40) else success(it)
        })
        val interceptor = LostFilmArtworkInterceptor(catalogPosterIndex = { index })

        assertEquals(fallback, interceptor.intercept(chain).request.data)
        assertEquals(listOf(fallback), chain.urls)
    }

    @Test
    fun largeSeasonDownloadsLeaveThumbnailsAndBackdropsFreeToLoad() = runTest {
        val interceptor = LostFilmArtworkInterceptor()
        val release = CompletableDeferred<Unit>()
        var started = 0
        val large = (1..3).map { id ->
            val request = ImageRequest.Builder(context)
                .data("${LostFilmBaseUrl.TODAY}/Static/Images/$id/Posters/image_s1.jpg")
                .apply { extras.set(PREFER_LOSTFILM_PORTRAIT, true) }
                .portraitRequest()
                .build()
            async(start = CoroutineStart.UNDISPATCHED) {
                interceptor.intercept(RecordingChain(request, handler = {
                    started++
                    release.await()
                    success(it)
                }))
            }
        }
        assertEquals(2, started)
        assertTrue(interceptor.intercept(recordingChain { success(it) }) is SuccessResult)
        val backdrop = ImageRequest.Builder(context).data("${LostFilmBaseUrl.TODAY}/Static/Images/1/Posters/poster.jpg")
            .backdropRequest(null).build()
        assertTrue(interceptor.intercept(RecordingChain(backdrop, handler = { success(it, 80, 40) })) is SuccessResult)
        assertEquals(2, started)
        release.complete(Unit)
        large.forEach { assertTrue(it.await() is SuccessResult) }
        assertEquals(3, started)
    }

    @Test
    fun railPrefersScreenSizedPortraitAndFallsBackToNativeWithoutCropping() = runBlocking {
        val index = CatalogPosterIndex {
            """{"entries":{"/series/Example":{"tmdbId":123,"posterPath":"/cover.jpg"}}}"""
        }
        val interceptor = LostFilmArtworkInterceptor(catalogPosterIndex = { index })
        val server = LostFilmBaseUrl.get()
        val request = ImageRequest.Builder(context).data(server + sourcePath)
            .apply {
                extras.set(LOSTFILM_SERIES_PORTRAIT, true)
                extras.set(PREFER_LOSTFILM_PORTRAIT, true)
                extras.set(RAIL_POSTER, true)
            }
            .artworkDetailsUrl("$server/series/Example")
            .portraitRequest().build()
        val chain = RecordingChain(request, Size(270, 412), handler = { success(it) })
        val cover = "https://image.tmdb.org/t/p/w342/cover.jpg"
        assertEquals(cover, interceptor.intercept(chain).request.data)
        assertEquals(listOf(cover), chain.urls)
        val wrongShape = RecordingChain(request, Size(270, 412), handler = {
            if (it.data == cover) success(it, 80, 40) else success(it)
        })
        val season = "$server/Static/Images/123/Posters/shmoster_s2.jpg"
        assertEquals(season, interceptor.intercept(wrongShape).request.data)
        assertEquals(listOf(cover, season), wrongShape.urls)
    }

    @Test
    fun newReleasesTryNativeSeasonPortraitBeforeIndexedFallback() = runBlocking {
        val banner = "${LostFilmBaseUrl.get()}/Static/Images/1133/Posters/poster.jpg"
        val portrait = "${LostFilmBaseUrl.get()}/Static/Images/1133/Posters/shmoster_s1.jpg"
        val fallback = "https://image.tmdb.org/t/p/w500/widows.jpg"
        val index = CatalogPosterIndex {
            """{"entries":{"/series/Widows_Bay":{"tmdbId":123,"posterPath":"/widows.jpg"}}}"""
        }
        val interceptor = LostFilmArtworkInterceptor(catalogPosterIndex = { index })
        val request = ImageRequest.Builder(context).data(banner)
            .apply {
                extras.set(LOSTFILM_SERIES_PORTRAIT, true)
                extras.set(PREFER_LOSTFILM_PORTRAIT, true)
            }
            .artworkDetailsUrl("${LostFilmBaseUrl.get()}/series/Widows_Bay")
            .portraitRequest()
            .build()

        val available = RecordingChain(request, handler = { success(it) })
        assertEquals(portrait, interceptor.intercept(available).request.data)
        assertEquals(listOf(portrait), available.urls)

        val missing = RecordingChain(request, handler = {
            if (it.data == portrait) httpError(it, 404) else success(it)
        })
        assertEquals(fallback, interceptor.intercept(missing).request.data)
        assertEquals(listOf(portrait, fallback), missing.urls)
    }

    @Test
    fun verifiedFallbackSkipsTheWideSeasonFileOnRepeat() = runTest {
        val image = "${LostFilmBaseUrl.get()}$sourcePath"
        val wideSeason = "${LostFilmBaseUrl.get()}$portraitPath"
        val fallback = "https://image.tmdb.org/t/p/w342/poster.jpg"
        val index = CatalogPosterIndex {
            """{"entries":{"/series/Test":{"tmdbId":1,"posterPath":"/poster.jpg"}}}"""
        }
        val request = ImageRequest.Builder(context).data(image)
            .apply { extras.set(LOSTFILM_COMPACT_ARTWORK, true) }
            .artworkDetailsUrl("${LostFilmBaseUrl.get()}/series/Test/season_2/episode_1/")
            .build()
        val chain = RecordingChain(request, size = Size(260, 390), handler = {
            if (it.data == wideSeason) success(it, width = 60, height = 40) else success(it)
        })
        val interceptor = LostFilmArtworkInterceptor(catalogPosterIndex = { index })

        repeat(2) { assertEquals(fallback, interceptor.intercept(chain).request.data) }
        assertEquals(listOf(wideSeason, fallback, fallback), chain.urls)
    }

    @Test
    fun alternatePortraitWorksForSeriesCardsEpisodeLinksAndCachedTmdbArt() = runTest {
        val alternate = "https://is1-ssl.mzstatic.com/image/thumb/widows/400x710nr-60.jpg"
        val fallback = "https://image.tmdb.org/t/p/w342/widows.jpg"
        val banner = "${LostFilmBaseUrl.get()}/Static/Images/1133/Posters/poster.jpg"
        val index = CatalogPosterIndex {
            """{"entries":{"/series/Widows_Bay":{"tmdbId":123,"posterPath":"/widows.jpg","alternatePortraitUrl":"$alternate"}}}"""
        }
        val interceptor = LostFilmArtworkInterceptor(catalogPosterIndex = { index })
        val seriesUrl = "${LostFilmBaseUrl.get()}/series/Widows_Bay"
        val variants = listOf(
            seriesUrl to banner,
            "$seriesUrl/season_1/episode_2/" to fallback,
            "$seriesUrl/" to alternate,
        )
        for ((detailsUrl, posterUrl) in variants) {
            val request = ImageRequest.Builder(context).data(posterUrl)
                .apply { extras.set(LOSTFILM_COMPACT_ARTWORK, true) }
                .artworkDetailsUrl(detailsUrl).build()
            val chain = RecordingChain(request, size = Size(260, 390), handler = { success(it) })
            assertEquals(alternate, interceptor.intercept(chain).request.data)
            assertEquals(listOf(alternate), chain.urls)

            val unavailableAlternate = RecordingChain(request, size = Size(260, 390), handler = {
                if (it.data == alternate) httpError(it, 503) else success(it)
            })
            assertEquals(fallback, interceptor.intercept(unavailableAlternate).request.data)
            assertEquals(listOf(alternate, fallback), unavailableAlternate.urls)
        }
        val background = ImageRequest.Builder(context).data(banner).build()
        val chain = RecordingChain(background, handler = { success(it) })
        assertEquals(banner, interceptor.intercept(chain).request.data)
        assertEquals(listOf(banner), chain.urls)
    }

    @Test
    fun blankMoviePosterUsesAnIndexedCoverWithoutDownloadingTheDetailsPage() = runBlocking {
        val movie = "${LostFilmBaseUrl.TODAY}/movies/Leon"
        val index = CatalogPosterIndex {
            """{"entries":{"/movies/Leon":{"tmdbId":101,"posterPath":"/leon.jpg"}}}"""
        }
        val model = ImageRequest.Builder(context).data(movie).artworkDetailsUrl(movie).portraitRequest().build()
        val indexed = RecordingChain(model, handler = { success(it) })
        val missing = RecordingChain(model, handler = { error("The details page is not artwork") })

        val handler = LostFilmArtworkInterceptor(catalogPosterIndex = { index })
        val result = handler.intercept(indexed)
        assertTrue("Expected an indexed cover: $result", result is SuccessResult)
        assertEquals("https://image.tmdb.org/t/p/w500/leon.jpg", result.request.data)
        assertEquals(1, indexed.urls.size)
        assertTrue(LostFilmArtworkInterceptor().intercept(missing) is ErrorResult)
        assertTrue(missing.urls.isEmpty())
    }

    @Test
    fun posterRequestNeverCropsAnImageOrDownloadsTheBackdropAsItsCover() = runBlocking {
        val backdrop = "${LostFilmBaseUrl.TODAY}/Static/Images/1206/Posters/poster.jpg"
        val movie = "${LostFilmBaseUrl.TODAY}/movies/Leon"
        val index = CatalogPosterIndex {
            """{"entries":{"/movies/Leon":{"tmdbId":101,"posterPath":"/leon.jpg"}}}"""
        }
        val request = ImageRequest.Builder(context).data(backdrop)
            .transformations(CircleCropTransformation())
            .portraitRequest()
            .artworkDetailsUrl(movie)
            .build()
        val withIndex = RecordingChain(request, handler = { success(it) })
        val noIndex = RecordingChain(request, handler = { error("Backdrop was requested for a portrait") })

        assertTrue(request.transformations.isEmpty())
        assertTrue(LostFilmArtworkInterceptor(catalogPosterIndex = { index }).intercept(withIndex) is SuccessResult)
        assertEquals(listOf("https://image.tmdb.org/t/p/w500/leon.jpg"), withIndex.urls)
        assertTrue(LostFilmArtworkInterceptor().intercept(noIndex) is ErrorResult)
        assertTrue(noIndex.urls.isEmpty())
    }

    @Test
    fun backdropTimeoutFallsBackToLostFilmDuringTheSameRequest() = runTest {
        val primary = "https://image.tmdb.org/t/p/w1920/strike.jpg"
        val native = "${LostFilmBaseUrl.TODAY}/Static/Images/496/Posters/poster.jpg"
        val request = ImageRequest.Builder(context).data(primary).backdropRequest(native).build()
        val chain = RecordingChain(request, handler = {
            if (it.data == primary) delay(30_000)
            success(it, width = 128, height = 72)
        })

        assertEquals(native, LostFilmArtworkInterceptor().intercept(chain).request.data)
        assertEquals(listOf(primary, native), chain.urls)
    }

    @Test
    fun backdropKeepsSuccessfulPrimaryAndRetriesTransientFailuresWithoutAnAlternate() = runTest {
        val native = "${LostFilmBaseUrl.TODAY}/Static/Images/496/Posters/poster.jpg"
        val request = ImageRequest.Builder(context).data(native).backdropRequest(null).build()
        val chain = RecordingChain(request, handler = {
            success(it, width = 128, height = 72)
        })
        var retryAttempts = 0
        val retry = RecordingChain(request, handler = {
            if (retryAttempts++ == 0) httpError(it, 503)
            else success(it, width = 128, height = 72)
        })

        assertTrue(LostFilmArtworkInterceptor().intercept(chain) is SuccessResult)
        assertEquals(listOf(native), chain.urls)
        assertTrue(LostFilmArtworkInterceptor().intercept(retry) is SuccessResult)
        assertEquals(listOf(native, native), retry.urls)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun slowPortraitRetriesOnceAndThenEndsWithAnError() = runTest {
        val source = "${LostFilmBaseUrl.TODAY}/Static/Images/1206/Posters/image.jpg"
        val model = ImageRequest.Builder(context).data(source).portraitRequest().build()
        val chain = RecordingChain(model, handler = {
            delay(60_000)
            success(it)
        })

        val result = LostFilmArtworkInterceptor().intercept(chain)

        assertTrue(result is ErrorResult)
        assertTrue(testScheduler.currentTime <= 9_000)
        assertEquals(listOf(source, source), chain.urls)
    }

    @Test
    fun transientFailureCanRecoverDuringTheSameRequest() = runTest {
        val url = "${LostFilmBaseUrl.TODAY}/Static/Images/1206/Posters/image.jpg"
        val model = ImageRequest.Builder(context).data(url).portraitRequest().build()
        var attempts = 0
        val chain = RecordingChain(model, handler = {
            if (++attempts == 1) httpError(it, 503) else success(it)
        })

        assertTrue(LostFilmArtworkInterceptor().intercept(chain) is SuccessResult)
        assertEquals(listOf(url, url), chain.urls)
    }

    @Test
    fun visiblePosterRecoversAfterNetworkTimeoutWithoutRefocusing() = runTest {
        val url = "https://image.tmdb.org/t/p/w342/poster.jpg"
        val model = ImageRequest.Builder(context).data(url).portraitRequest(visible = true).build()
        var attempts = 0
        val chain = RecordingChain(model, handler = {
            if (++attempts == 1) ErrorResult(null, it, SocketTimeoutException("Temporary failure")) else success(it)
        })
        assertTrue(LostFilmArtworkInterceptor().intercept(chain) is SuccessResult)
        assertEquals(2, attempts)
    }

    @Test
    fun recoveryIsBoundedAndSkipsPrefetchAndPermanentErrors() = runTest {
        val url = "https://image.tmdb.org/t/p/w342/poster.jpg"
        for ((visible, code, expectedCalls) in listOf(
            Triple(false, 503, 1),
            Triple(true, 503, 2),
            Triple(true, 404, 1),
            Triple(true, 410, 1),
        )) {
            val model = ImageRequest.Builder(context).data(url).portraitRequest(visible = visible).build()
            val chain = RecordingChain(model, handler = { httpError(it, code) })
            assertTrue(LostFilmArtworkInterceptor().intercept(chain) is ErrorResult)
            assertEquals(expectedCalls, chain.urls.size)
        }
    }

    @Test
    fun leavingTheCardCancelsDelayedRecovery() = runTest {
        val model = ImageRequest.Builder(context).data("https://image.tmdb.org/t/p/w342/poster.jpg")
            .portraitRequest(visible = true).build()
        val chain = RecordingChain(model, handler = { httpError(it, 503) })
        val job = async(start = CoroutineStart.UNDISPATCHED) { LostFilmArtworkInterceptor().intercept(chain) }
        assertTrue(job.isActive)
        job.cancel()
        job.join()
        assertEquals(1, chain.urls.size)
    }

    @Test fun guideFrameNeverProbesAnotherMirror() = runTest {
        val path = "/Static/Images/790/Posters/e_2_8.jpg"
        val first = LostFilmBaseUrl.TODAY + path + "?ref=test"
        val model = ImageRequest.Builder(context).data(first).backdropRequest(null).build()
        val chain = RecordingChain(model, handler = {
            if (it.data == first) httpError(it, 503) else success(it, 80, 40)
        })
        val result = LostFilmArtworkInterceptor().intercept(chain)
        assertTrue(result is ErrorResult)
        assertEquals(listOf(first, first), chain.urls)
    }

    @Test fun missingEpisodeFrameFallsBackToTheSeriesBanner() = runTest {
        val path = "/Static/Images/790/Posters/"
        val frame = LostFilmBaseUrl.TV + path + "e_2_8.jpg"
        val banner = LostFilmBaseUrl.TV + path + "poster.jpg"
        val model = ImageRequest.Builder(context).data(frame).backdropRequest(banner).build()
        val chain = RecordingChain(model, handler = {
            if (it.data == banner) success(it, 80, 40) else httpError(it, 404)
        })
        assertEquals(banner, LostFilmArtworkInterceptor().intercept(chain).request.data)
        assertEquals(listOf(frame, banner), chain.urls)
    }

    private fun recordingChain(handler: (ImageRequest) -> ImageResult): RecordingChain =
        RecordingChain(
            ImageRequest.Builder(context).data("${LostFilmBaseUrl.TODAY}$sourcePath")
                .apply { extras.set(LOSTFILM_COMPACT_ARTWORK, true) }
                .build(),
            handler = handler,
        )

    private fun httpError(request: ImageRequest, code: Int): ErrorResult =
        ErrorResult(
            null,
            request,
            HttpException(NetworkResponse(code = code)),
        )

    private fun success(request: ImageRequest, width: Int = 40, height: Int = 60): SuccessResult =
        SuccessResult(
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).asImage(),
            request,
            DataSource.NETWORK,
        )

    @OptIn(ExperimentalCoilApi::class)
    private class RecordingChain(
        override val request: ImageRequest,
        override val size: Size = Size.ORIGINAL,
        val urls: MutableList<String> = mutableListOf(),
        private val handler: suspend (ImageRequest) -> ImageResult,
    ) : Interceptor.Chain {
        override suspend fun proceed(): ImageResult {
            urls += request.data.toString()
            return handler(request)
        }

        override fun withRequest(request: ImageRequest): Interceptor.Chain =
            RecordingChain(request, size, urls, handler)

        override fun withSize(size: Size): Interceptor.Chain =
            RecordingChain(request, size, urls, handler)
    }
}
