package com.kraat.lostfilmnewtv.platform.torrserve

import android.util.LruCache
import com.kraat.lostfilmnewtv.data.network.TmdbImageInterceptor
import com.kraat.lostfilmnewtv.data.parser.lostFilmPlaybackThumbnailUrl
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.OkHttpClient
import okhttp3.Request

@Singleton
class TorrServePosterResolver @Inject constructor(private val client: OkHttpClient) {
    private val verified = LruCache<String, Boolean>(32)

    fun resolve(source: String): String {
        val portrait = lostFilmPlaybackThumbnailUrl(source)?.takeUnless(TmdbImageInterceptor::hasUaDomain)
            ?: return TmdbImageInterceptor.smallPosterUrl(source)
        verified.get(portrait)?.let { return if (it) portrait else source }
        return try {
            val request = Request.Builder().url(portrait).head().build()
            val call = client.newCall(request)
            call.timeout().timeout(900, TimeUnit.MILLISECONDS)
            call.execute().use { response ->
                val available = response.isSuccessful && response.header("Content-Type").orEmpty().startsWith("image/")
                if (available || response.code == 404) verified.put(portrait, available)
                if (available) portrait else source
            }
        } catch (_: IOException) {
            source
        }
    }
}
