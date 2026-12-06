package com.kraat.lostfilmnewtv.data.network

import android.os.SystemClock
import android.util.LruCache
import coil.intercept.Interceptor
import coil.network.HttpException
import coil.request.ErrorResult
import coil.request.ImageResult
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Dimension
import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import com.kraat.lostfilmnewtv.data.parser.lostFilmArtworkUrl
import com.kraat.lostfilmnewtv.data.parser.lostFilmPortraitUrl
import com.kraat.lostfilmnewtv.data.parser.lostFilmSchedulePreviewUrls
import com.kraat.lostfilmnewtv.data.poster.CatalogPosterIndex
import com.kraat.lostfilmnewtv.data.poster.catalogArtworkUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal const val LOSTFILM_SERIES_PORTRAIT = "lostfilm-series-portrait"
internal const val LOSTFILM_COMPACT_ARTWORK = "lostfilm-compact-artwork"
internal const val LOSTFILM_SCHEDULE_SEASON = "lostfilm-schedule-season"
private const val ARTWORK_DETAILS_URL = "artwork-details-url"
private const val MAX_REMEMBERED_MISSES = 512
private const val PORTRAIT_RETRY_MS = 5 * 60_000L
private const val ALTERNATE_PORTRAIT_TIMEOUT_MS = 2_500L

internal class LostFilmArtworkInterceptor(
    private val nowMillis: () -> Long = SystemClock::elapsedRealtime,
    private val catalogPosterIndex: () -> CatalogPosterIndex? = { null },
) : Interceptor {
    // Portrait variants LostFilm has not generated yet answer 404 every time a card scrolls into view.
    // Retry later so a newly published portrait can appear without restarting the app.
    private val missingPortraits = LruCache<String, Long>(MAX_REMEMBERED_MISSES)

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val detailsUrl = request.parameters.value<String>(ARTWORK_DETAILS_URL)
        val indexed = detailsUrl?.let {
            withContext(Dispatchers.IO) {
                catalogPosterIndex()?.entry(catalogArtworkUrl(it, ReleaseKind.SERIES), null)
            }
        }
        val source = (request.data as? String)?.let { lostFilmArtworkUrl(it) }
        val scheduleSeason = request.parameters.value<Int>(LOSTFILM_SCHEDULE_SEASON)
        val compact = request.parameters.value<Boolean>(LOSTFILM_COMPACT_ARTWORK) == true
        indexed?.alternatePortrait()?.let { alternate ->
            val portrait = withTimeoutOrNull(ALTERNATE_PORTRAIT_TIMEOUT_MS) {
                chain.proceed(request.newBuilder().data(alternate).build())
            }
            if (portrait?.isPortrait() == true) return portrait
            val fallback = chain.indexedPortrait(indexed, compact || scheduleSeason != null)
            if (fallback.isPortrait() || request.data == alternate) return fallback
        }
        if (source == null) return chain.proceed(request)
        if (scheduleSeason != null) {
            for (preview in lostFilmSchedulePreviewUrls(source, scheduleSeason.takeIf { it > 0 })) {
                val result = chain.proceed(request.newBuilder().data(preview).build())
                if (result.isPortrait(allowSquare = true)) return result
            }
        }
        val preferSeries = request.parameters.value<Boolean>(LOSTFILM_SERIES_PORTRAIT) == true
        val portrait = lostFilmPortraitUrl(source, preferSeriesPortrait = preferSeries, compact = compact)
        if (portrait != null && nowMillis() >= (missingPortraits.get(portrait) ?: 0L)) {
            val result = chain.proceed(request.newBuilder().data(portrait).build())
            if (result.isPortrait()) return result
            // Only a real "not published" answer is remembered; offline or timeouts must stay retryable.
            if (result.isNotPublished() || result is SuccessResult) {
                missingPortraits.put(portrait, nowMillis() + PORTRAIT_RETRY_MS)
            }
        }
        if (detailsUrl != null) {
            val original = if (portrait == null) chain.proceed(request.newBuilder().data(source).build()) else null
            if (original?.isPortrait(allowSquare = scheduleSeason != null) == true) return original
            if (indexed != null && indexed.alternatePortrait() == null) {
                val result = chain.indexedPortrait(indexed, compact || scheduleSeason != null)
                if (result.isPortrait()) return result
            }
            if (original != null) return original
        }
        return chain.proceed(if (source == request.data) request else request.newBuilder().data(source).build())
    }

    private suspend fun Interceptor.Chain.indexedPortrait(entry: CatalogPosterIndex.Entry, compact: Boolean): ImageResult {
        val width = (size.width as? Dimension.Pixels)?.px ?: 0
        val url = TmdbImageInterceptor.thumbnailUrl(entry.tmdbPosterUrl(), width, if (compact) 1920 else 3840)
        return proceed(request.newBuilder().data(url).build())
    }
}

internal fun ImageRequest.Builder.artworkDetailsUrl(detailsUrl: String?): ImageRequest.Builder =
    if (detailsUrl.isNullOrBlank()) this else setParameter(ARTWORK_DETAILS_URL, detailsUrl, null)

private fun ImageResult.isPortrait(allowSquare: Boolean = false): Boolean {
    val image = (this as? SuccessResult)?.drawable ?: return false
    val width = image.intrinsicWidth
    val height = image.intrinsicHeight
    return width > 0 && (width < height || allowSquare && width == height)
}

private fun ImageResult.isNotPublished(): Boolean {
    val error = (this as? ErrorResult)?.throwable as? HttpException ?: return false
    return error.response.code == 404 || error.response.code == 410
}
