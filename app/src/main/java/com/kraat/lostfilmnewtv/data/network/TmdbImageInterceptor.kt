package com.kraat.lostfilmnewtv.data.network

import coil.intercept.Interceptor
import coil.memory.MemoryCache
import coil.request.ErrorResult
import coil.request.ImageResult
import com.kraat.lostfilmnewtv.BuildConfig
import java.io.IOException
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal class TmdbImageInterceptor(
    private val cachePrefix: String = "${BuildConfig.AUTH_BRIDGE_BASE_URL}/api/tmdb/t/p/",
) : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val url = request.data as? String ?: return chain.proceed(request)
        val path = imagePath(url)
        if (path == null) {
            return if (hasUaDomain(url)) ErrorResult(null, request, IOException("Artwork host is disabled"))
            else chain.proceed(request)
        }

        val directUrl = TMDB_DIRECT_IMAGE_PREFIX + path
        // The old key is kept for disk cache compatibility. Only directUrl goes to the network.
        val builder = request.newBuilder()
            .diskCacheKey(request.diskCacheKey ?: cachePrefix + path)
            .data(directUrl)
        if (request.memoryCacheKey == null && request.transformations.isEmpty()) {
            builder.memoryCacheKey(MemoryCache.Key(directUrl))
        }
        val directRequest = builder.build()
        if (path.substringBefore('/') !in setOf("w185", "w342", "w500")) {
            return chain.proceed(directRequest)
        }
        return withTimeoutOrNull(CDN_THUMBNAIL_TIMEOUT_MS) { chain.proceed(directRequest) }
            ?: ErrorResult(null, directRequest, IOException("TMDB image request timed out"))
    }

    companion object {
        private const val CDN_THUMBNAIL_TIMEOUT_MS = 2_500L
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
