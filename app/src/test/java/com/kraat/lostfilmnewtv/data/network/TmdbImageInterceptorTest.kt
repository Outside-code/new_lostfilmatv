package com.kraat.lostfilmnewtv.data.network

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.test.core.app.ApplicationProvider
import coil3.intercept.Interceptor
import coil3.asImage
import coil3.network.HttpException
import coil3.network.NetworkResponse
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import coil3.size.Size
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TmdbImageInterceptorTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun thumbnailUrl_usesSmallerTmdbPosterOnlyWhenItCoversTheCardWidth() {
        val poster = "https://image.tmdb.org/t/p/w780/poster.jpg"
        val backdrop = "https://image.tmdb.org/t/p/original/backdrop.jpg"
        val other = "https://example.org/t/p/w780/poster.jpg"

        assertEquals("https://image.tmdb.org/t/p/w342/poster.jpg", TmdbImageInterceptor.thumbnailUrl(poster, 239, 1920))
        assertEquals("https://image.tmdb.org/t/p/w500/poster.jpg", TmdbImageInterceptor.thumbnailUrl(poster, 477, 3840))
        assertEquals("https://image.tmdb.org/t/p/w500/poster.jpg", TmdbImageInterceptor.thumbnailUrl(poster, 239, 3840))
        assertEquals("https://image.tmdb.org/t/p/w500/poster.jpg", TmdbImageInterceptor.thumbnailUrl(poster, 350, 1920))
        assertEquals(poster, TmdbImageInterceptor.thumbnailUrl(poster, 640, 3840))
        assertEquals(backdrop, TmdbImageInterceptor.thumbnailUrl(backdrop, 239, 1920))
        assertEquals(other, TmdbImageInterceptor.thumbnailUrl(other, 239, 1920))
    }

    @Test
    fun intercept_downloadsDirectlyForNewAndSavedImageUrls() = runTest {
        val previous = "https://lost.example.test/api/tmdb/t/p/"
        val interceptor = TmdbImageInterceptor(cachePrefix = previous)
        val direct = TmdbImageInterceptor.TMDB_DIRECT_IMAGE_PREFIX
        val legacy = "https://legacy.example.test/api/tmdb/t/p/"
        val path = "original/backdrop.jpg"

        for (prefix in listOf(direct, legacy, previous)) {
            val request = ImageRequest.Builder(context).data(prefix + path).build()
            val urls = mutableListOf<String>()
            val chain = FakeChain(request) { req ->
                urls += req.data.toString()
                assertEquals(previous + path, req.diskCacheKey)
                SuccessResult(ColorDrawable(Color.BLUE).asImage(), req, coil3.decode.DataSource.NETWORK)
            }

            assertTrue(interceptor.intercept(chain) is SuccessResult)
            assertEquals(listOf(direct + path), urls)
        }
    }

    @Test
    fun intercept_usesSmallerBackdropIfCdnDoesNotOfferFullHdVariant() = runTest {
        val base = TmdbImageInterceptor.TMDB_DIRECT_IMAGE_PREFIX
        val request = ImageRequest.Builder(context).data(base + "w1920/backdrop.jpg").build()
        val urls = mutableListOf<String>()
        val chain = FakeChain(request) { req ->
            val url = req.data.toString()
            urls += url
            if (url.contains("/w1920/")) {
                ErrorResult(null, req, HttpException(NetworkResponse(code = 404)))
            } else SuccessResult(ColorDrawable(Color.BLUE).asImage(), req, coil3.decode.DataSource.NETWORK)
        }

        assertTrue(TmdbImageInterceptor().intercept(chain) is SuccessResult)
        assertEquals(listOf(base + "w1920/backdrop.jpg", base + "w1280/backdrop.jpg"), urls)
    }

    @Test
    fun intercept_retriesTransientErrorOnTheSameHost() = runTest {
        val direct = TmdbImageInterceptor.TMDB_DIRECT_IMAGE_PREFIX + "w342/poster.jpg"
        val saved = "https://auth.example.test/api/tmdb/t/p/w342/poster.jpg"
        val request = ImageRequest.Builder(context).data(saved).build()
        val urls = mutableListOf<String>()
        val chain = FakeChain(request) { req ->
            urls += req.data.toString()
            ErrorResult(null, req, java.io.IOException("CDN unavailable"))
        }

        assertTrue(TmdbImageInterceptor().intercept(chain) is ErrorResult)
        assertEquals(listOf(direct, direct), urls)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun intercept_retriesSlowLargeThumbnailWithSmallerVariant() = runTest {
        val direct = TmdbImageInterceptor.TMDB_DIRECT_IMAGE_PREFIX
        val request = ImageRequest.Builder(context).data(direct + "w500/poster.jpg").build()
        val urls = mutableListOf<String>()
        val chain = FakeChain(request) { req ->
            val url = req.data.toString()
            urls += url
            if (url.contains("/w500/")) awaitCancellation()
            SuccessResult(ColorDrawable(Color.BLUE).asImage(), req, coil3.decode.DataSource.NETWORK)
        }

        assertTrue(TmdbImageInterceptor().intercept(chain) is SuccessResult)
        assertEquals(listOf(direct + "w500/poster.jpg", direct + "w342/poster.jpg"), urls)
        assertEquals(2_500L, testScheduler.currentTime)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun intercept_boundsTotalTimeWhenBothAttemptsStall() = runTest {
        val direct = TmdbImageInterceptor.TMDB_DIRECT_IMAGE_PREFIX + "w500/poster.jpg"
        val request = ImageRequest.Builder(context).data(direct).build()
        val chain = FakeChain(request) { awaitCancellation() }

        assertTrue(TmdbImageInterceptor().intercept(chain) is ErrorResult)
        assertEquals(2, chain.callCount)
        assertEquals(6_500L, testScheduler.currentTime)
    }

    @Test
    fun intercept_rewritesCachedArtworkButSkipsOtherImagesFromDisabledHosts() = runTest {
        val host = "https://images.example." + "ua"
        val saved = "$host/api/tmdb/t/p/w342/poster.jpg"
        val request = ImageRequest.Builder(context).data("$host/poster.jpg").build()
        val chain = FakeChain(request) { error("Disabled image host was requested") }

        assertTrue(TmdbImageInterceptor().intercept(chain) is ErrorResult)
        assertEquals(0, chain.callCount)
        assertEquals("https://image.tmdb.org/t/p/w342/poster.jpg", TmdbImageInterceptor.directImageUrl(saved))
        assertEquals("https://image.tmdb.org/t/p/w185/poster.jpg", TmdbImageInterceptor.smallPosterUrl(saved))
    }

    @Test
    fun intercept_leavesOtherImageUrlsAlone() = runTest {
        val url = "https://kinopoiskapiunofficial.tech/images/poster.jpg"
        val request = ImageRequest.Builder(context).data(url).build()
        val urls = mutableListOf<String>()
        val chain = FakeChain(request) { req ->
            urls += req.data.toString()
            ErrorResult(null, req, java.io.IOException("Not found"))
        }

        assertTrue(TmdbImageInterceptor().intercept(chain) is ErrorResult)
        assertEquals(listOf(url), urls)
    }

    @OptIn(coil3.annotation.ExperimentalCoilApi::class)
    private class FakeChain(
        override val request: ImageRequest,
        override val size: Size = Size.ORIGINAL,
        private val calls: IntArray = intArrayOf(0),
        private val handler: suspend (ImageRequest) -> ImageResult,
    ) : Interceptor.Chain {
        val callCount: Int get() = calls.single()

        override suspend fun proceed(): ImageResult {
            calls[0]++
            return handler(request)
        }

        override fun withSize(size: Size): Interceptor.Chain = this

        override fun withRequest(request: ImageRequest): Interceptor.Chain =
            FakeChain(request, size, calls, handler)
    }
}
