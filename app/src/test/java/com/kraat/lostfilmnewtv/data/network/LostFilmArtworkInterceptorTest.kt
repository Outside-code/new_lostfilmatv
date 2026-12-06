package com.kraat.lostfilmnewtv.data.network

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.test.core.app.ApplicationProvider
import coil.annotation.ExperimentalCoilApi
import coil.decode.DataSource
import coil.intercept.Interceptor
import coil.network.HttpException
import coil.request.ErrorResult
import coil.request.ImageRequest
import coil.request.ImageResult
import coil.request.SuccessResult
import coil.size.Size
import com.kraat.lostfilmnewtv.data.parser.LostFilmBaseUrl
import com.kraat.lostfilmnewtv.data.poster.CatalogPosterIndex
import java.net.SocketTimeoutException
import kotlinx.coroutines.test.runTest
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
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
            .setParameter(LOSTFILM_SERIES_PORTRAIT, true)
            .build()
        val chain = RecordingChain(request, handler = { success(it) })

        assertEquals(portrait, LostFilmArtworkInterceptor().intercept(chain).request.data)
        assertEquals(listOf(portrait), chain.urls)
    }

    @Test
    fun landscapeReturnedAsASeasonPosterFallsBackToTheIndexedSeriesPortrait() = runTest {
        val banner = "${LostFilmBaseUrl.get()}/Static/Images/1133/Posters/poster.jpg"
        val badPortrait = "${LostFilmBaseUrl.get()}/Static/Images/1133/Posters/shmoster_s1.jpg"
        val fallback = "https://image.tmdb.org/t/p/w500/widows.jpg"
        val index = CatalogPosterIndex {
            """{"entries":{"/series/Widows_Bay":{"tmdbId":123,"posterPath":"/widows.jpg"}}}"""
        }
        val request = ImageRequest.Builder(context).data(banner)
            .setParameter(LOSTFILM_SERIES_PORTRAIT, true)
            .artworkDetailsUrl("${LostFilmBaseUrl.get()}/series/Widows_Bay/season_1/episode_1")
            .build()
        val chain = RecordingChain(request, size = Size(260, 390), handler = {
            if (it.data == badPortrait) success(it, width = 60, height = 40) else success(it)
        })
        val interceptor = LostFilmArtworkInterceptor(catalogPosterIndex = { index })

        assertEquals(fallback, interceptor.intercept(chain).request.data)
        assertEquals(listOf(badPortrait, fallback), chain.urls)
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
                .setParameter(LOSTFILM_COMPACT_ARTWORK, true)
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

    private fun recordingChain(handler: (ImageRequest) -> ImageResult): RecordingChain =
        RecordingChain(
            ImageRequest.Builder(context).data("${LostFilmBaseUrl.TODAY}$sourcePath")
                .setParameter(LOSTFILM_COMPACT_ARTWORK, true)
                .build(),
            handler = handler,
        )

    private fun httpError(request: ImageRequest, code: Int): ErrorResult =
        ErrorResult(
            null,
            request,
            HttpException(
                Response.Builder()
                    .request(Request.Builder().url(request.data.toString()).build())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("Test HTTP failure")
                    .build(),
            ),
        )

    private fun success(request: ImageRequest, width: Int = 40, height: Int = 60): SuccessResult =
        SuccessResult(
            BitmapDrawable(context.resources, Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)),
            request,
            DataSource.NETWORK,
        )

    @OptIn(ExperimentalCoilApi::class)
    private class RecordingChain(
        override val request: ImageRequest,
        override val size: Size = Size.ORIGINAL,
        val urls: MutableList<String> = mutableListOf(),
        private val handler: (ImageRequest) -> ImageResult,
    ) : Interceptor.Chain {
        override suspend fun proceed(request: ImageRequest): ImageResult {
            urls += request.data.toString()
            return handler(request)
        }

        override fun withRequest(request: ImageRequest): Interceptor.Chain =
            RecordingChain(request, size, urls, handler)

        override fun withSize(size: Size): Interceptor.Chain =
            RecordingChain(request, size, urls, handler)
    }
}
