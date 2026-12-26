package com.kraat.lostfilmnewtv.data.network

import android.os.SystemClock
import android.util.LruCache
import java.io.IOException
import java.net.SocketTimeoutException
import coil3.Extras
import coil3.Image
import coil3.getExtra
import coil3.intercept.Interceptor
import coil3.network.HttpException
import coil3.request.ErrorResult
import coil3.request.ImageResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.transformations
import coil3.size.Dimension
import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import com.kraat.lostfilmnewtv.data.parser.isLostFilmBackdropArtwork
import com.kraat.lostfilmnewtv.data.parser.isLostFilmCatalogPreview
import com.kraat.lostfilmnewtv.data.parser.lostFilmArtworkUrl
import com.kraat.lostfilmnewtv.data.parser.lostFilmPortraitUrl
import com.kraat.lostfilmnewtv.data.parser.lostFilmSchedulePreviewUrls
import com.kraat.lostfilmnewtv.data.poster.CatalogPosterIndex
import com.kraat.lostfilmnewtv.data.poster.catalogArtworkUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal val LOSTFILM_SERIES_PORTRAIT = Extras.Key(false)
internal val PREFER_LOSTFILM_PORTRAIT = Extras.Key(false)
internal val RAIL_POSTER = Extras.Key(false)
internal val HAS_NATIVE_PREVIEW = Extras.Key(false)
internal val LOSTFILM_COMPACT_ARTWORK = Extras.Key(false)
internal val LOSTFILM_SCHEDULE_SEASON = Extras.Key<Int?>(null)
private val PORTRAIT_REQUEST = Extras.Key(false)
private val VISIBLE_POSTER = Extras.Key(false)
private val BACKDROP_REQUEST = Extras.Key<BackdropRequest?>(null)
private val ARTWORK_DETAILS_URL = Extras.Key<String?>(null)
private const val MAX_REMEMBERED_MISSES = 512
private const val PORTRAIT_RETRY_MS = 5 * 60_000L
private const val PORTRAIT_TIMEOUT_MS = 9_000L
private const val VISIBLE_RECOVERY_DELAY_MS = 2_000L
private const val PORTRAIT_CANDIDATE_TIMEOUT_MS = 3_000L
private const val BACKDROP_ATTEMPT_TIMEOUT_MS = 3_200L

private data class BackdropRequest(val fallbackUrl: String?)

internal class LostFilmArtworkInterceptor(
    private val nowMillis: () -> Long = SystemClock::elapsedRealtime,
    private val catalogPosterIndex: () -> CatalogPosterIndex? = { null },
) : Interceptor {
    // Portrait variants LostFilm has not generated yet answer 404 every time a card scrolls into view.
    // Retry later so a newly published portrait can appear without restarting the app.
    private val missingPortraits = LruCache<String, Long>(MAX_REMEMBERED_MISSES)

    // Bound the large season originals only. Thumbnails and backdrops bypass this queue.
    private val nativePortraitSlots = Semaphore(2)

    private val preferredPortraits = LruCache<List<String>, PreferredPortrait>(MAX_REMEMBERED_MISSES)

    private data class PreferredPortrait(val url: String, val expiresAt: Long)

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        chain.request.getExtra(BACKDROP_REQUEST)?.let { return loadBackdrop(chain, it.fallbackUrl) }
        if (!chain.request.getExtra(PORTRAIT_REQUEST)) return loadArtwork(chain)
        suspend fun loadOnce() = withTimeoutOrNull(PORTRAIT_TIMEOUT_MS) { loadArtwork(chain) }
            ?: ErrorResult(null, chain.request, SocketTimeoutException("Portrait request timed out"))

        val result = loadOnce()
        if (!chain.request.getExtra(VISIBLE_POSTER) || !result.canRetry() ||
            (chain.request.data as? String)?.startsWith("https://") != true
        ) return result

        // Stay in the painter's coroutine. Scrolling away cancels the delayed retry.
        delay(VISIBLE_RECOVERY_DELAY_MS)
        return loadOnce()
    }

    private suspend fun loadBackdrop(chain: Interceptor.Chain, fallbackUrl: String?): ImageResult {
        val request = chain.request
        val first = withTimeoutOrNull(BACKDROP_ATTEMPT_TIMEOUT_MS) { chain.proceed() }
        if (first is SuccessResult) return first

        val fallback = fallbackUrl?.takeIf { it != request.data }
        if (fallback == null && !first.canRetry()) return checkNotNull(first)
        val next = fallback?.let { request.newBuilder().data(it).build() } ?: request
        return withTimeoutOrNull(BACKDROP_ATTEMPT_TIMEOUT_MS) { chain.withRequest(next).proceed() }
            ?: ErrorResult(null, next, SocketTimeoutException("Backdrop request timed out"))
    }

    private suspend fun loadArtwork(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val detailsUrl = request.getExtra(ARTWORK_DETAILS_URL)
        val indexed = detailsUrl?.let {
            withContext(Dispatchers.IO) {
                catalogPosterIndex()?.entry(catalogArtworkUrl(it, ReleaseKind.SERIES), null)
            }
        }
        val source = (request.data as? String)?.let { lostFilmArtworkUrl(it) }
        val alternate = indexed?.alternatePortrait()
        if (source != null && request.getExtra(RAIL_POSTER)) {
            val cached = catalogPosterIndex()?.coverFor(source)
            if (cached != null) {
                val bundled = request.newBuilder().data(cached).build()
                val result = chain.withRequest(bundled).proceed()
                if (result.isPortrait(allowSquare = false)) return result
            }
        }

        val scheduleSeason = request.getExtra(LOSTFILM_SCHEDULE_SEASON)
        val compact = request.getExtra(LOSTFILM_COMPACT_ARTWORK)
        val preferSeries = request.getExtra(LOSTFILM_SERIES_PORTRAIT)
        val portrait = source?.let { lostFilmPortraitUrl(it, preferSeries, compact) }
        val previews = if (scheduleSeason != null && source != null) {
            lostFilmSchedulePreviewUrls(source, scheduleSeason.takeIf { it > 0 })
        } else emptyList()
        val width = (chain.size.width as? Dimension.Pixels)?.px ?: 0
        val rail = request.getExtra(RAIL_POSTER)
        val indexedPoster = indexed?.tmdbPosterUrl()?.let {
            TmdbImageInterceptor.thumbnailUrl(it, width, if (compact || scheduleSeason != null || (rail && width <= 342)) 1920 else 3840)
        }
        val indexOnly = detailsUrl != null && request.data == detailsUrl
        if (source == null && alternate == null && !indexOnly) {
            val url = request.data as? String
            if (!request.getExtra(PORTRAIT_REQUEST) || url == null || !url.startsWith("https://") ||
                TmdbImageInterceptor.isTmdbArtworkUrl(url)
            ) return chain.proceed()
            val first = withTimeoutOrNull(PORTRAIT_CANDIDATE_TIMEOUT_MS) { chain.proceed() }
            return if (first.canRetry()) chain.proceed() else checkNotNull(first)
        }

        val preferIndexed = alternate != null || previews.isNotEmpty() || isLostFilmCatalogPreview(source)
        val allowedSource = source?.takeUnless {
            request.getExtra(PORTRAIT_REQUEST) && scheduleSeason == null && isLostFilmBackdropArtwork(it)
        }
        val nativeFirst = if (request.getExtra(PREFER_LOSTFILM_PORTRAIT)) {
            portrait ?: allowedSource?.takeUnless(::isLostFilmCatalogPreview)
        } else null
        val candidates = buildList {
            if (scheduleSeason != null) {
                val thumbnail = previews.firstOrNull { "/t_shmoster_" in it } ?: portrait?.takeIf { compact }
                if (thumbnail != null) add(thumbnail)
            }
            // The season original can be several MB. A rail has a separate instant
            // seasonal preview, so use a display-sized cover before the full original.
            if (rail && nativeFirst != null) {
                if (alternate != null) add(alternate)
                if (indexedPoster != null) add(indexedPoster)
            }
            if (nativeFirst != null) add(nativeFirst)
            if (alternate != null) add(alternate)
            if (preferIndexed && indexedPoster != null) add(indexedPoster)
            addAll(previews)
            if (portrait != null) add(portrait)
            if (portrait == null && allowedSource != null) add(allowedSource)
            if (indexedPoster != null) add(indexedPoster)
            if (allowedSource != null) add(allowedSource)
        }.distinct()

        val preferred = preferredPortraits.get(candidates)?.takeIf { nowMillis() < it.expiresAt }
        val ordered = if (preferred != null) listOf(preferred.url) + candidates.filterNot { it == preferred.url } else candidates
        var sourceResult: ImageResult? = null
        var lastResult: ImageResult? = null
        var retryCandidate: ImageRequest? = null
        for (url in ordered) {
            if (url != source && nowMillis() < (missingPortraits.get(url) ?: 0L)) continue
            val candidate = request.newBuilder().data(url).apply {
                if (rail && portrait != null && url == indexedPoster) extras.set(HAS_NATIVE_PREVIEW, true)
            }.build()
            val result = if (TmdbImageInterceptor.isTmdbArtworkUrl(url)) {
                // The CDN interceptor already owns the timeout and its one retry.
                chain.withRequest(candidate).proceed()
            } else {
                suspend fun fetch() = withTimeoutOrNull(PORTRAIT_CANDIDATE_TIMEOUT_MS) {
                    chain.withRequest(candidate).proceed()
                }
                if (url == nativeFirst && !compact && portrait != null) {
                    nativePortraitSlots.withPermit { fetch() }
                } else fetch()
            }
            if (result != null) lastResult = result
            if (url == source) sourceResult = result
            if (result?.isPortrait(allowSquare = scheduleSeason != null && (url in previews || url == source)) == true) {
                if (retryCandidate == null && url != preferred?.url && url != candidates.first()) {
                    preferredPortraits.put(candidates, PreferredPortrait(url, nowMillis() + PORTRAIT_RETRY_MS))
                }
                return result
            }
            if (url == preferred?.url) preferredPortraits.remove(candidates)
            val definitiveMiss = result?.isNotPublished() == true || result is SuccessResult
            if (url != source && definitiveMiss) missingPortraits.put(url, nowMillis() + PORTRAIT_RETRY_MS)
            if (retryCandidate == null && !TmdbImageInterceptor.isTmdbArtworkUrl(url) && result.canRetry()) {
                retryCandidate = candidate
            }
        }
        retryCandidate?.let { candidate ->
            val retry = withTimeoutOrNull(PORTRAIT_CANDIDATE_TIMEOUT_MS) {
                chain.withRequest(candidate).proceed()
            }
            if (retry is SuccessResult && (!request.getExtra(PORTRAIT_REQUEST) ||
                    retry.isPortrait(allowSquare = scheduleSeason != null))
            ) return retry
        }
        val fallback = sourceResult ?: lastResult
        if (!request.getExtra(PORTRAIT_REQUEST) && fallback != null) return fallback
        return fallback as? ErrorResult
            ?: ErrorResult(null, request, IllegalStateException("No portrait available"))
    }

}

internal fun ImageRequest.Builder.portraitRequest(visible: Boolean = false): ImageRequest.Builder =
    transformations(emptyList()).apply {
        extras.set(PORTRAIT_REQUEST, true)
        extras.set(VISIBLE_POSTER, visible)
    }

internal fun ImageRequest.Builder.backdropRequest(fallbackUrl: String?): ImageRequest.Builder =
    apply { extras.set(BACKDROP_REQUEST, BackdropRequest(fallbackUrl)) }

internal fun ImageRequest.Builder.artworkDetailsUrl(detailsUrl: String?): ImageRequest.Builder =
    apply { if (!detailsUrl.isNullOrBlank()) extras.set(ARTWORK_DETAILS_URL, detailsUrl) }

internal fun Image.hasPosterAspectRatio(allowSquare: Boolean = false): Boolean =
    width > 0 && (width < height || allowSquare && width == height)

private fun ImageResult.isPortrait(allowSquare: Boolean = false): Boolean =
    (this as? SuccessResult)?.image?.hasPosterAspectRatio(allowSquare) == true

private fun ImageResult.isNotPublished(): Boolean {
    val error = (this as? ErrorResult)?.throwable as? HttpException ?: return false
    return error.response.code == 404 || error.response.code == 410
}

private fun ImageResult?.canRetry(): Boolean {
    if (this == null) return true
    val error = (this as? ErrorResult)?.throwable
    val status = (error as? HttpException)?.response?.code
    return if (status != null) status == 408 || status in 500..599 else error is IOException
}
