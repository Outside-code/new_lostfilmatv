package com.kraat.lostfilmnewtv.data.network

import com.kraat.lostfilmnewtv.data.model.LostFilmSession
import com.kraat.lostfilmnewtv.data.parser.LostFilmBaseUrl
import java.io.IOException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal fun LostFilmSession.originUrl(): HttpUrl =
    (origin?.takeIf { it in LostFilmBaseUrl.ACCOUNT_MIRRORS } ?: LostFilmBaseUrl.TODAY).toHttpUrl()

internal fun HttpUrl.onLostFilmSessionOrigin(session: LostFilmSession): HttpUrl =
    onLostFilmMirror(session.originUrl())

internal fun HttpUrl.onLostFilmMirror(mirror: HttpUrl): HttpUrl = mirror.newBuilder()
    .encodedPath(encodedPath)
    .encodedQuery(encodedQuery)
    .build()

private fun LostFilmSession.cookieHeader(url: HttpUrl): String? {
    if (!url.isSameOrigin(originUrl())) return null
    return cookies.filter { cookie ->
        val domain = cookie.domain.lowercase()
        val path = cookie.path.ifEmpty { "/" }
        val domainMatches = if (domain.startsWith('.')) {
            url.host == domain.drop(1) || url.host.endsWith(domain)
        } else {
            url.host == domain
        }
        domainMatches && (url.encodedPath == path || url.encodedPath.startsWith(path.trimEnd('/') + "/"))
    }.joinToString("; ") { "${it.name}=${it.value}" }.ifEmpty { null }
}

private fun HttpUrl.isSameOrigin(other: HttpUrl): Boolean =
    scheme == other.scheme && host == other.host && port == other.port

private class SessionRequest(val session: LostFilmSession?, val origin: HttpUrl, val mutation: Boolean)

internal fun Request.Builder.withLostFilmSession(session: LostFilmSession?, mutation: Boolean = false): Request.Builder {
    if (session == null && !mutation) return this
    val url = build().url
    tag(SessionRequest::class.java, SessionRequest(session, url, mutation))
    session?.cookieHeader(url)?.let { header("Cookie", it) }
    return this
}

internal fun OkHttpClient.withLostFilmRedirectProtection(): OkHttpClient = newBuilder()
    .addNetworkInterceptor(LostFilmRedirectProtection)
    .build()

private object LostFilmRedirectProtection : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val scope = request.tag(SessionRequest::class.java) ?: return chain.proceed(request)
        val builder = request.newBuilder().removeHeader("Cookie")
        if (request.url.isSameOrigin(scope.origin)) {
            scope.session?.cookieHeader(request.url)?.let { builder.header("Cookie", it) }
        } else if (scope.mutation) {
            throw IOException("LostFilm redirected an authenticated action to another origin")
        }
        return chain.proceed(builder.build())
    }
}

internal fun HttpUrl.isLostFilmSessionOrigin(session: LostFilmSession): Boolean = isSameOrigin(session.originUrl())
