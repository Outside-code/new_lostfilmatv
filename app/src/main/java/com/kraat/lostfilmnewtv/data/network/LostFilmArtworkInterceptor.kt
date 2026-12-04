package com.kraat.lostfilmnewtv.data.network

import coil.intercept.Interceptor
import coil.request.ImageResult
import coil.request.SuccessResult
import com.kraat.lostfilmnewtv.data.parser.lostFilmArtworkUrl
import com.kraat.lostfilmnewtv.data.parser.lostFilmPortraitUrl
import com.kraat.lostfilmnewtv.data.parser.lostFilmSchedulePreviewUrls

internal const val LOSTFILM_SERIES_PORTRAIT = "lostfilm-series-portrait"
internal const val LOSTFILM_COMPACT_ARTWORK = "lostfilm-compact-artwork"
internal const val LOSTFILM_SCHEDULE_SEASON = "lostfilm-schedule-season"

internal class LostFilmArtworkInterceptor : Interceptor {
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
        if (portrait != null) {
            val result = chain.proceed(request.newBuilder().data(portrait).build())
            if (result is SuccessResult) return result
        }
        return chain.proceed(if (source == request.data) request else request.newBuilder().data(source).build())
    }
}
