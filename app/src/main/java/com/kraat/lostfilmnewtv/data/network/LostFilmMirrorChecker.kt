package com.kraat.lostfilmnewtv.data.network

import java.io.IOException
import java.util.concurrent.TimeUnit
import com.kraat.lostfilmnewtv.data.parser.LostFilmBaseUrl
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import okhttp3.CacheControl
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup

internal class LostFilmMirrorChecker(okHttpClient: OkHttpClient) {
    private val client = okHttpClient.newBuilder()
        .cache(null)
        .cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false)
        .callTimeout(4, TimeUnit.SECONDS)
        .build()

    // Called under failoverMutex. A failed sweep covers both clients and all waiting
    // screens. A user's explicit change creates a new Selection, even for the same URL.
    suspend fun verifiedBackup(selection: LostFilmBaseUrl.Selection): Pair<String, String>? {
        if (failedSelection === selection && retryAt?.hasNotPassedNow() == true) return null
        for (mirror in LostFilmBaseUrl.AUTO_MIRRORS) {
            if (mirror == selection.url) continue
            val body = verifiedPage(mirror) ?: continue
            return mirror to body
        }
        failedSelection = selection
        retryAt = TimeSource.Monotonic.markNow() + 10.seconds
        return null
    }

    private companion object {
        var failedSelection: LostFilmBaseUrl.Selection? = null
        var retryAt: TimeMark? = null
    }

    private suspend fun verifiedPage(baseUrl: String): String? {
        val url = "${baseUrl.trimEnd('/')}/new/".toHttpUrlOrNull() ?: return null
        val request = Request.Builder().url(url)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("User-Agent", OkHttpLostFilmHttpClient.USER_AGENT_PUBLIC)
            .build()
        return try {
            client.newCall(request).awaitBody(url).takeIf(::isLostFilmReleasePage)
        } catch (_: IOException) {
            null
        }
    }
}

internal fun isLostFilmReleasePage(html: String): Boolean =
    Jsoup.parse(html).selectFirst(".serials-list .row") != null
