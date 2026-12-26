package com.kraat.lostfilmnewtv.data.network

import com.kraat.lostfilmnewtv.data.model.CatalogSort
import com.kraat.lostfilmnewtv.data.model.SeriesStatus
import com.kraat.lostfilmnewtv.data.model.LostFilmSession
import android.util.Log
import com.kraat.lostfilmnewtv.data.parser.BASE_URL
import com.kraat.lostfilmnewtv.data.parser.LostFilmBaseUrl
import com.kraat.lostfilmnewtv.data.parser.isOfficialLostFilmHost
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit
import com.kraat.lostfilmnewtv.data.parser.resolveUrl
import com.kraat.lostfilmnewtv.data.auth.SessionStore
import com.kraat.lostfilmnewtv.data.model.FavoriteToggleNetworkResult
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

private fun schedulePageUrl(): String = "$BASE_URL/schedule/my_0/type_0"

interface LostFilmHttpClient {
    suspend fun fetchNewPage(pageNumber: Int): String

    suspend fun prefetchNewPage(server: String, pageNumber: Int): String? = null

    suspend fun fetchMoviesPage(pageNumber: Int = 1): String = fetchDetails(moviesPageUrl(pageNumber))

    suspend fun fetchSeriesCatalogPage(pageNumber: Int = 1): String = fetchDetails(seriesCatalogPageUrl(pageNumber))

    suspend fun fetchMoviesPage(pageNumber: Int, sort: CatalogSort): String =
        if (sort == CatalogSort.Added) fetchMoviesPage(pageNumber) else fetchDetails(moviesPageUrl(pageNumber, sort))

    suspend fun fetchSeriesCatalogPage(pageNumber: Int, sort: CatalogSort, status: SeriesStatus): String =
        if (sort == CatalogSort.Added && status == SeriesStatus.All) fetchSeriesCatalogPage(pageNumber)
        else fetchDetails(seriesCatalogPageUrl(pageNumber, sort, status))

    suspend fun fetchSchedulePage(): String = fetchDetails(schedulePageUrl())

    suspend fun fetchDetails(detailsUrl: String): String

    suspend fun fetchAccountPage(path: String): String

    suspend fun fetchSeasonWatchedEpisodeMarks(refererUrl: String, serialId: String): String

    suspend fun fetchTorrentRedirect(playEpisodeId: String): String

    suspend fun fetchTorrentPage(url: String): String

    suspend fun setEpisodeWatched(
        detailsUrl: String,
        playEpisodeId: String,
        ajaxSessionToken: String,
        targetWatched: Boolean,
    ): Boolean

    suspend fun toggleFavorite(
        refererUrl: String,
        favoriteTargetId: Int,
        ajaxSessionToken: String,
    ): FavoriteToggleNetworkResult
}

/**
 * Единственная реализация [LostFilmHttpClient].
 *
 * Персональные запросы идут на сервер сессии, публичные — на выбранное зеркало.
 *
 * До рефакторинга были два почти идентичных класса:
 * [OkHttpLostFilmHttpClient] и [AuthenticatedLostFilmHttpClient]. Они объединены здесь.
 */
class OkHttpLostFilmHttpClient(
    private val sessionStore: SessionStore? = null,
    okHttpClient: OkHttpClient,
) : LostFilmHttpClient {
    private val okHttpClient = okHttpClient.withLostFilmRedirectProtection()
    private val mirrorChecker = LostFilmMirrorChecker(okHttpClient)
    private val automaticClient = this.okHttpClient.newBuilder().callTimeout(5, TimeUnit.SECONDS).build()

    private suspend fun activeSession(): LostFilmSession? =
        sessionStore?.read()?.takeUnless { sessionStore.isExpired() }


    override suspend fun fetchNewPage(pageNumber: Int): String = withContext(Dispatchers.IO) {
        val url = if (pageNumber <= 1) "$BASE_URL/new/" else "$BASE_URL/new/page_$pageNumber"
        executeLostFilm(url, expectReleasePage = pageNumber <= 1)
    }

    // Speculation must never probe the backup mirror, follow redirects or carry credentials.
    private val previewClient by lazy {
        okHttpClient.newBuilder().cookieJar(okhttp3.CookieJar.NO_COOKIES)
            .callTimeout(5, TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false).build()
    }

    override suspend fun prefetchNewPage(server: String, pageNumber: Int): String? {
        if (server != BASE_URL || pageNumber <= 1) return null
        val url = requireLostFilmUrl("$server/new/page_$pageNumber")
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT_PUBLIC).build()
        return previewClient.newCall(request).awaitBody(url)
    }

    override suspend fun fetchMoviesPage(pageNumber: Int): String = withContext(Dispatchers.IO) {
        executeLostFilm(moviesPageUrl(pageNumber))
    }

    override suspend fun fetchSeriesCatalogPage(pageNumber: Int): String = withContext(Dispatchers.IO) {
        executeSeriesCatalogSearch(pageNumber)
    }

    override suspend fun fetchSeriesCatalogPage(
        pageNumber: Int,
        sort: CatalogSort,
        status: SeriesStatus,
    ): String = withContext(Dispatchers.IO) { executeSeriesCatalogSearch(pageNumber, sort, status) }

    override suspend fun fetchSchedulePage(): String = withContext(Dispatchers.IO) {
        executeLostFilm(schedulePageUrl())
    }

    override suspend fun fetchDetails(detailsUrl: String): String = withContext(Dispatchers.IO) {
        executeLostFilm(resolveUrl(detailsUrl))
    }

    override suspend fun fetchAccountPage(path: String): String = withContext(Dispatchers.IO) {
        executeLostFilm(resolveUrl(path))
    }

    override suspend fun fetchSeasonWatchedEpisodeMarks(
        refererUrl: String,
        serialId: String,
    ): String = withContext(Dispatchers.IO) {
        executeFetchSeasonWatchedEpisodeMarks(
            okHttpClient = okHttpClient,
            refererUrl = resolveUrl(refererUrl),
            serialId = serialId,
            session = activeSession(),
        )
    }

    override suspend fun fetchTorrentRedirect(playEpisodeId: String): String = withContext(Dispatchers.IO) {
        executeLostFilm("$BASE_URL/v_search.php?a=$playEpisodeId")
    }

    override suspend fun fetchTorrentPage(url: String): String = withContext(Dispatchers.IO) {
        executePublicTorrentPage(resolveUrl(url))
    }

    override suspend fun setEpisodeWatched(
        detailsUrl: String,
        playEpisodeId: String,
        ajaxSessionToken: String,
        targetWatched: Boolean,
    ): Boolean = withContext(Dispatchers.IO) {
        executeSetEpisodeWatched(
            okHttpClient = okHttpClient,
            refererUrl = resolveUrl(detailsUrl),
            playEpisodeId = playEpisodeId,
            ajaxSessionToken = ajaxSessionToken,
            targetWatched = targetWatched,
            session = activeSession(),
        )
    }

    override suspend fun toggleFavorite(
        refererUrl: String,
        favoriteTargetId: Int,
        ajaxSessionToken: String,
    ): FavoriteToggleNetworkResult = withContext(Dispatchers.IO) {
        executeToggleFavorite(
            okHttpClient = okHttpClient,
            refererUrl = refererUrl,
            favoriteTargetId = favoriteTargetId,
            ajaxSessionToken = ajaxSessionToken,
            session = activeSession(),
        )
    }

    private suspend fun executeLostFilm(url: String, expectReleasePage: Boolean = false): String {
        val session = activeSession()
        val parsedUrl = requireLostFilmUrl(url).forSession(session)
        return withPublicMirrorRetry(parsedUrl, session) { target, client, automatic ->
            val request = Request.Builder()
                .url(target)
                .header("User-Agent", USER_AGENT_PUBLIC)
                .withLostFilmSession(session)
                .build()
            val body = client.newCall(request).awaitBody(target)
            if (automatic && expectReleasePage && !isLostFilmReleasePage(body)) {
                throw IOException("LostFilm catalog is unavailable")
            }
            body
        }
    }

    private suspend fun withPublicMirrorRetry(
        url: HttpUrl,
        session: LostFilmSession?,
        request: suspend (HttpUrl, OkHttpClient, Boolean) -> String,
    ): String {
        val selection = LostFilmBaseUrl.selection
        if (!selection.automatic || session != null || !url.host.isOfficialLostFilmHost() ||
            selection.url !in LostFilmBaseUrl.MIRRORS
        ) {
            return request(url, okHttpClient, false)
        }
        val selected = requireLostFilmUrl(selection.url)
        try {
            return request(url.onLostFilmMirror(selected), automaticClient, true)
        } catch (failure: IOException) {
            coroutineContext.ensureActive()
            if (failure is LostFilmHttpFailure && failure.code != 403 && failure.code != 408 &&
                failure.code != 429 && failure.code !in 500..599
            ) throw failure
            var verifiedPage: String? = null
            val alternative = LostFilmBaseUrl.failoverMutex.withLock {
                val current = LostFilmBaseUrl.selection
                if (current !== selection) {
                    current.url.takeIf { current.revision == selection.revision }
                } else {
                    val (mirror, page) = mirrorChecker.verifiedBackup(selection) ?: return@withLock null
                    verifiedPage = page
                    mirror.takeIf { LostFilmBaseUrl.switchMirror(selection, it) }
                }
            } ?: throw failure
            coroutineContext.ensureActive()
            // The probe already fetched the anonymous first page without redirects or cookies.
            if (url.encodedPath == "/new/" && url.query == null) verifiedPage?.let { return it }
            return request(url.onLostFilmMirror(requireLostFilmUrl(alternative)), automaticClient, true)
        }
    }

    private suspend fun executePublicTorrentPage(url: String): String {
        // A public options page belongs to the selected mirror, not the account origin.
        // Never attach session cookies to this request.
        val parsedUrl = requireTorrentPageUrl(url)
        val request = Request.Builder()
            .url(parsedUrl)
            .header("User-Agent", USER_AGENT_PUBLIC)
            .build()

        return okHttpClient.newCall(request).awaitBody(parsedUrl)
    }

    private suspend fun executeSeriesCatalogSearch(
        pageNumber: Int,
        sort: CatalogSort = CatalogSort.Added,
        status: SeriesStatus = SeriesStatus.All,
    ): String {
        val offset = ((pageNumber.coerceAtLeast(1) - 1) * SERIES_CATALOG_PAGE_SIZE).coerceAtLeast(0)
        val session = if (status == SeriesStatus.Favorites) activeSession() else null
        val ajaxUrl = requireLostFilmUrl("$BASE_URL/ajaxik.php").forSession(session)
        return withPublicMirrorRetry(ajaxUrl, session) { target, client, _ ->
            val referer = requireLostFilmUrl("$BASE_URL/series/").onLostFilmMirror(target)
            val requestBuilder = Request.Builder()
                .url(target)
                .header("User-Agent", USER_AGENT_PUBLIC)
                .header("Accept", "application/json, text/javascript, */*; q=0.01")
                .header("Referer", referer.toString())
                .post(
                    FormBody.Builder()
                        .add("act", "serial")
                        .add("type", "search")
                        .add("o", offset.toString())
                        .add("s", sort.queryValue.toString())
                        .add("t", status.queryValue.toString())
                        .build(),
                )

            requestBuilder.withLostFilmSession(session)

            client.newCall(requestBuilder.build()).awaitBody(target)
        }
    }

    companion object {
        const val USER_AGENT_PUBLIC =
            "Mozilla/5.0 (Android TV; LostFilmNewTV) AppleWebKit/537.36 Chrome/132.0.0.0 Safari/537.36"
    }
}

private const val SERIES_CATALOG_PAGE_SIZE = 20

private fun moviesPageUrl(pageNumber: Int, sort: CatalogSort = CatalogSort.Added): String {
    val offset = ((pageNumber.coerceAtLeast(1) - 1) * 20).coerceAtLeast(0)
    return if (offset == 0) {
        "$BASE_URL/movies/?type=search&s=${sort.queryValue}&t=0"
    } else {
        "$BASE_URL/movies/?type=search&s=${sort.queryValue}&t=0&o=$offset"
    }
}

private fun seriesCatalogPageUrl(
    pageNumber: Int,
    sort: CatalogSort = CatalogSort.Added,
    status: SeriesStatus = SeriesStatus.All,
): String {
    val offset = ((pageNumber.coerceAtLeast(1) - 1) * SERIES_CATALOG_PAGE_SIZE).coerceAtLeast(0)
    return if (offset == 0) {
        "$BASE_URL/series/?type=search&s=${sort.queryValue}&t=${status.queryValue}"
    } else {
        "$BASE_URL/series/?type=search&s=${sort.queryValue}&t=${status.queryValue}&o=$offset"
    }
}

// Псевдоним для обратной совместимости мест, где явно использовался
// AuthenticatedLostFilmHttpClient (например, в тестах).
typealias AuthenticatedLostFilmHttpClient = OkHttpLostFilmHttpClient

private val markEpisodeResultRegex = Regex(""""result"\s*:\s*"(on|off)"""")
private val favoriteToggleResultRegex = Regex(""""result"\s*:\s*"(on|off)"""")

private suspend fun executeFetchSeasonWatchedEpisodeMarks(
    okHttpClient: OkHttpClient,
    refererUrl: String,
    serialId: String,
    session: LostFilmSession?,
): String {
    val ajaxUrl = requireLostFilmUrl("$BASE_URL/ajaxik.php").forSession(session)
    val safeRefererUrl = requireLostFilmUrl(refererUrl).forSession(session).toString()
    val requestBuilder = Request.Builder()
        .url(ajaxUrl)
        .header("User-Agent", OkHttpLostFilmHttpClient.USER_AGENT_PUBLIC)
        .header("Accept", "application/json, text/javascript, */*; q=0.01")
        .header("Origin", ajaxUrl.resolve("/").toString().trimEnd('/'))
        .header("Referer", safeRefererUrl)
        .header("X-Requested-With", "XMLHttpRequest")
        .post(
            FormBody.Builder()
                .add("act", "serial")
                .add("type", "getmarks")
                .add("id", serialId)
                .build(),
        )

    requestBuilder.withLostFilmSession(session)

    return okHttpClient.newCall(requestBuilder.build()).awaitBody(ajaxUrl)
}

private suspend fun executeSetEpisodeWatched(
    okHttpClient: OkHttpClient,
    refererUrl: String,
    playEpisodeId: String,
    ajaxSessionToken: String,
    targetWatched: Boolean,
    session: LostFilmSession?,
): Boolean {
    val ajaxUrl = requireLostFilmUrl("$BASE_URL/ajaxik.php").forSession(session)
    val safeRefererUrl = requireLostFilmUrl(refererUrl).forSession(session).toString()
    val requestBuilder = Request.Builder()
        .url(ajaxUrl)
        .header("User-Agent", OkHttpLostFilmHttpClient.USER_AGENT_PUBLIC)
        .header("Accept", "application/json, text/javascript, */*; q=0.01")
        .header("Origin", ajaxUrl.resolve("/").toString().trimEnd('/'))
        .header("Referer", safeRefererUrl)
        .header("X-Requested-With", "XMLHttpRequest")
        .post(
            FormBody.Builder()
                .add("act", "serial")
                .add("type", "markepisode")
                .add("val", playEpisodeId)
                .add("auto", "0")
                .add("mode", if (targetWatched) "on" else "off")
                .add("session", ajaxSessionToken)
                .build(),
        )

    requestBuilder.withLostFilmSession(session, mutation = true)

    val body = okHttpClient.newCall(requestBuilder.build()).awaitBody(ajaxUrl)
    val resultValue = markEpisodeResultRegex.find(body)?.groupValues?.getOrNull(1)
    if (resultValue == null) Log.w("LostFilmHttp", "Unexpected watched mutation response")
    return if (targetWatched) resultValue == "on" else resultValue == "off"
}

private suspend fun executeToggleFavorite(
    okHttpClient: OkHttpClient,
    refererUrl: String,
    favoriteTargetId: Int,
    ajaxSessionToken: String,
    session: LostFilmSession?,
): FavoriteToggleNetworkResult {
    val ajaxUrl = requireLostFilmUrl("$BASE_URL/ajaxik.php").forSession(session)
    val safeRefererUrl = requireLostFilmUrl(resolveUrl(refererUrl)).forSession(session).toString()
    val requestBuilder = Request.Builder()
        .url(ajaxUrl)
        .header("User-Agent", OkHttpLostFilmHttpClient.USER_AGENT_PUBLIC)
        .header("Accept", "application/json, text/javascript, */*; q=0.01")
        .header("Origin", ajaxUrl.resolve("/").toString().trimEnd('/'))
        .header("Referer", safeRefererUrl)
        .header("X-Requested-With", "XMLHttpRequest")
        .post(
            FormBody.Builder()
                .add("act", "serial")
                .add("type", "follow")
                .add("id", favoriteTargetId.toString())
                .add("session", ajaxSessionToken)
                .build(),
        )

    requestBuilder.withLostFilmSession(session, mutation = true)

    val body = okHttpClient.newCall(requestBuilder.build()).awaitBody(ajaxUrl)
    return when (favoriteToggleResultRegex.find(body)?.groupValues?.getOrNull(1)) {
        "on" -> FavoriteToggleNetworkResult.ToggledOn
        "off" -> FavoriteToggleNetworkResult.ToggledOff
        else -> FavoriteToggleNetworkResult.Unknown
    }
}

private class LostFilmHttpFailure(val code: Int, url: HttpUrl) :
    IOException("HTTP $code for ${url.redactedForError()}")

internal suspend fun Call.awaitBody(url: HttpUrl): String = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            continuation.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            val body = try {
                response.use {
                    if (!it.isSuccessful) throw LostFilmHttpFailure(it.code, url)
                    it.body.string()
                }
            } catch (error: IOException) {
                continuation.resumeWithException(error)
                return
            }
            continuation.resume(body)
        }
    })
}

private fun HttpUrl.forSession(session: LostFilmSession?): HttpUrl =
    if (session != null) onLostFilmSessionOrigin(session) else this

private fun requireLostFilmUrl(url: String): HttpUrl {
    val parsed = url.toHttpUrlOrNull() ?: throw IOException("Invalid LostFilm URL")
    if (parsed.scheme != "https" || parsed.host !in lostFilmCookieHosts()) {
        throw IOException("Rejected non-LostFilm URL: ${parsed.redactedForError()}")
    }
    return parsed
}

private fun requireTorrentPageUrl(url: String): HttpUrl {
    val parsed = url.toHttpUrlOrNull() ?: throw IOException("Invalid torrent URL")
    if (parsed.scheme != "https" || parsed.host !in torrentPageHosts()) {
        throw IOException("Rejected torrent URL: ${parsed.redactedForError()}")
    }
    return parsed
}

private fun HttpUrl.redactedForError(): String = newBuilder()
    .query(null)
    .fragment(null)
    .build()
    .toString()

private const val FALLBACK_LOSTFILM_HOST = "www.lostfilm.today"
private const val TORRENT_PAGE_HOST = "n.tracktor.site"

/**
 * Hosts allowed for LostFilm requests, derived from the currently configured base URL
 * (`BASE_URL`). Changing the host in Settings therefore also updates this allowlist.
 */
private fun lostFilmCookieHosts(): Set<String> {
    val host = BASE_URL.toHttpUrlOrNull()?.host?.takeIf { it.isNotBlank() } ?: FALLBACK_LOSTFILM_HOST
    val bareHost = host.removePrefix("www.")
    return setOf(bareHost, "www.$bareHost")
}

private fun torrentPageHosts(): Set<String> = lostFilmCookieHosts() + TORRENT_PAGE_HOST
