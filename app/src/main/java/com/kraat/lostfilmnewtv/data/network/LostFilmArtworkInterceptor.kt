package com.kraat.lostfilmnewtv.data.network

import android.os.SystemClock
import android.util.LruCache
import coil.intercept.Interceptor
import coil.network.HttpException
import coil.request.ErrorResult
import coil.request.ImageResult
import coil.request.SuccessResult
import com.kraat.lostfilmnewtv.data.parser.lostFilmArtworkUrl
import com.kraat.lostfilmnewtv.data.parser.lostFilmPortraitUrl
import com.kraat.lostfilmnewtv.data.parser.lostFilmSchedulePreviewUrls

internal const val LOSTFILM_SERIES_PORTRAIT = "lostfilm-series-portrait"
internal const val LOSTFILM_COMPACT_ARTWORK = "lostfilm-compact-artwork"
internal const val LOSTFILM_SCHEDULE_SEASON = "lostfilm-schedule-season"
private const val MAX_REMEMBERED_MISSES = 512
private const val PORTRAIT_RETRY_MS = 5 * 60_000L

internal class LostFilmArtworkInterceptor(
    private val nowMillis: () -> Long = SystemClock::elapsedRealtime,
) : Interceptor {
    // Portrait variants LostFilm has not generated yet answer 404 every time a card scrolls into view.
    // Retry later so a newly published portrait can appear without restarting the app.
    private val missingPortraits = LruCache<String, Long>(MAX_REMEMBERED_MISSES)

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val source = (request.data as? String)?.let { lostFilmArtworkUrl(it) } ?: return chain.proceed(request)
        val scheduleSeason = request.parameters.value<Int>(LOSTFILM_SCHEDULE_SEASON)
        if (scheduleSeason != null) {
            for (preview in lostFilmSchedulePreviewUrls(source, scheduleSeason.takeIf { it > 0 })) {
                val result = chain.proceed(request.newBuilder().data(preview).build())
                if (result is SuccessResult) return result
            }
        }
        val preferSeries = request.parameters.value<Boolean>(LOSTFILM_SERIES_PORTRAIT) == true
        val compact = request.parameters.value<Boolean>(LOSTFILM_COMPACT_ARTWORK) == true
        val portrait = lostFilmPortraitUrl(source, preferSeriesPortrait = preferSeries, compact = compact)
        if (portrait != null && nowMillis() >= (missingPortraits.get(portrait) ?: 0L)) {
            val result = chain.proceed(request.newBuilder().data(portrait).build())
            if (result is SuccessResult) return result
            // Only a real "not published" answer is remembered; offline or timeouts must stay retryable.
            if (result.isNotPublished()) {
                missingPortraits.put(portrait, nowMillis() + PORTRAIT_RETRY_MS)
            }
        }
        return chain.proceed(if (source == request.data) request else request.newBuilder().data(source).build())
    }
}

private fun ImageResult.isNotPublished(): Boolean {
    val error = (this as? ErrorResult)?.throwable as? HttpException ?: return false
    return error.response.code == 404 || error.response.code == 410
}
