package com.kraat.lostfilmnewtv.data.network

import coil3.intercept.Interceptor
import coil3.network.HttpException
import coil3.request.ErrorResult
import coil3.request.ImageResult
import coil3.request.ImageRequest
import coil3.request.transformations
import java.io.IOException
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal class TmdbImageInterceptor(
    private val cachePrefix: String = "tmdb-image/",
) : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val url = request.data as? String ?: return chain.proceed()
        val path = imagePath(url)
        if (path == null) {
            return if (hasUaDomain(url)) ErrorResult(null, request, IOException("Artwork host is disabled"))
            else chain.proceed()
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
            val size = if (displayWidthPx <= 1920 && targetWidthPx <= 342) "w342" else "w500"
            return "${TMDB_DIRECT_IMAGE_PREFIX}$size/${path.substringAfter('/')}"
        }
    }
}
