package com.kraat.lostfilmnewtv.data.network

import coil3.intercept.Interceptor
import com.kraat.lostfilmnewtv.data.parser.LostFilmBaseUrl
import com.kraat.lostfilmnewtv.data.poster.seasonPreviewName
import com.kraat.lostfilmnewtv.data.parser.isOfficialLostFilmHost
import coil3.network.HttpException
import coil3.request.ErrorResult
import coil3.request.ImageResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.transformations
import java.io.IOException
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal class TmdbImageInterceptor(
    private val cachePrefix: String = "tmdb-image/",
    private val bundledPreviews: () -> Set<String> = { emptySet() },
    private val bundledImages: () -> Set<String> = { emptySet() },
) : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val url = request.data as? String ?: return chain.proceed()
        val path = imagePath(url)
        if (path == null) {
            if (hasUaDomain(url)) return ErrorResult(null, request, IOException("Artwork host is disabled"))
            // Public static artwork is identical across mirrors. Keep the actual network
            // destination but share one cache entry and one in-flight download per resource.
            val key = publicArtworkKey(url) ?: return chain.proceed()
            // Only the exact public thumbnail can use this file. Never replace its
            // full-size counterpart or a versioned URL with a low-resolution preview.
            if ("/t_shmoster_s" in key && '?' !in key) {
                val name = seasonPreviewName(key)
                if (name != null && name in bundledPreviews()) {
                    val local = request.newBuilder().data("file:///android_asset/first-row/mini/$name").build()
                    val result = chain.withRequest(local).proceed()
                    if (result is SuccessResult) return result
                }
            }
            val builder = request.newBuilder().diskCacheKey(request.diskCacheKey ?: key)
            if (request.memoryCacheKey == null && request.transformations.isEmpty()) builder.memoryCacheKey(key)
            return chain.withRequest(builder.build()).proceed()
        }

        // The build may include the first backdrop and catalog entries missing a
        // LostFilm image. Match the exact CDN filename and size, never the card position.
        val asset = path.replace('/', '-')
        if (asset in bundledImages()) {
            val local = request.newBuilder().data("file:///android_asset/first-row/cdn/$asset").build()
            val result = chain.withRequest(local).proceed()
            if (result is SuccessResult) return result
        }
        val directRequest = request.directRequest(path)
        val size = path.substringBefore('/')
        if (size == "w1920") {
            val result = chain.withRequest(directRequest).proceed()
            val status = ((result as? ErrorResult)?.throwable as? HttpException)?.response?.code
            return if (status == 400 || status == 404 || status == 410) {
                chain.withRequest(request.directRequest("w1280/${path.substringAfter('/')}")).proceed()
            } else result
        }
        if (size !in setOf("w185", "w342", "w500")) return chain.withRequest(directRequest).proceed()
        val firstResult = withTimeoutOrNull(CDN_THUMBNAIL_TIMEOUT_MS) { chain.withRequest(directRequest).proceed() }
        val error = (firstResult as? ErrorResult)?.throwable
        val status = (error as? HttpException)?.response?.code
        val smallerVariant = size == "w500" && status in listOf(400, 404, 410)
        val transientError = error is IOException || status == 408 || (status != null && status in 500..599)
        if (firstResult != null && !smallerVariant && !transientError) return firstResult

        // A timeout can be due to rapid scrolling, even while the CDN is reachable.
        // Give the visible card a second chance with a smaller download on the same host.
        val retryRequest = if (size == "w500") {
            request.directRequest("w342/${path.substringAfter('/')}")
        } else directRequest
        return withTimeoutOrNull(CDN_THUMBNAIL_RETRY_TIMEOUT_MS) { chain.withRequest(retryRequest).proceed() }
            ?: ErrorResult(null, retryRequest, IOException("TMDB image request timed out"))
    }

    private fun ImageRequest.directRequest(path: String): ImageRequest {
        val url = TMDB_DIRECT_IMAGE_PREFIX + path
        // Normalize legacy proxy URLs to the same cache entry and public CDN request.
        val builder = newBuilder().diskCacheKey(diskCacheKey ?: cachePrefix + path).data(url)
        if (memoryCacheKey == null && transformations.isEmpty()) builder.memoryCacheKey(url)
        return builder.build()
    }

    companion object {
        private const val CDN_THUMBNAIL_TIMEOUT_MS = 2_500L
        private const val CDN_THUMBNAIL_RETRY_TIMEOUT_MS = 4_000L
        const val TMDB_DIRECT_IMAGE_PREFIX = "https://image.tmdb.org/t/p/"
        private const val LEGACY_IMAGE_PATH = "/api/tmdb/t/p/"
        private val imageFile = Regex("(?:original|[wh][0-9]+)/[A-Za-z0-9_.-]+[.](?:jpe?g|png|webp)", RegexOption.IGNORE_CASE)

        internal fun publicArtworkKey(url: String): String? {
            val parsed = url.toHttpUrlOrNull() ?: return null
            if (!parsed.isHttps || parsed.port != 443 || !parsed.host.isOfficialLostFilmHost() ||
                parsed.username.isNotEmpty() || parsed.password.isNotEmpty() ||
                !parsed.encodedPath.startsWith("/Static/Images/")
            ) return null
            return LostFilmBaseUrl.DEFAULT + parsed.encodedPath + parsed.encodedQuery?.let { "?$it" }.orEmpty()
        }

        private fun imagePath(url: String): String? {
            val parsed = url.toHttpUrlOrNull() ?: return null
            val path = parsed.encodedPath
            val prefix = when {
                parsed.host == "image.tmdb.org" && path.startsWith("/t/p/") -> "/t/p/"
                path.startsWith(LEGACY_IMAGE_PATH) -> LEGACY_IMAGE_PATH
                else -> return null
            }
            return path.removePrefix(prefix).takeIf(imageFile::matches)
        }

        internal fun hasUaDomain(url: String): Boolean =
            url.toHttpUrlOrNull()?.host?.trimEnd('.')?.substringAfterLast('.') == "ua"

        internal fun directImageUrl(url: String): String =
            imagePath(url)?.let { TMDB_DIRECT_IMAGE_PREFIX + it }
                ?: url.takeUnless(::hasUaDomain).orEmpty()

        internal fun imageWidth(url: String): Int =
            imagePath(url)?.substringBefore('/')?.removePrefix("w")?.toIntOrNull() ?: 0

        internal fun isTmdbArtworkUrl(url: String): Boolean = imagePath(url) != null

        internal fun smallPosterUrl(url: String): String {
            val path = imagePath(url) ?: return directImageUrl(url)
            return "${TMDB_DIRECT_IMAGE_PREFIX}w185/${path.substringAfter('/')}"
        }

        internal fun thumbnailUrl(url: String, targetWidthPx: Int, displayWidthPx: Int): String {
            val path = imagePath(url) ?: return directImageUrl(url)
            if (targetWidthPx > 500 || !path.startsWith("w780/")) return TMDB_DIRECT_IMAGE_PREFIX + path
            val size = when {
                displayWidthPx <= 1920 && targetWidthPx in 1..185 -> "w185"
                displayWidthPx <= 1920 && targetWidthPx <= 342 -> "w342"
                else -> "w500"
            }
            return "${TMDB_DIRECT_IMAGE_PREFIX}$size/${path.substringAfter('/')}"
        }
    }
}
