package com.kraat.lostfilmnewtv.data.network

import com.kraat.lostfilmnewtv.data.parser.LostFilmBaseUrl
import java.io.IOException
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LostFilmMirrorFailoverTest {
    @After
    fun resetMirror() {
        LostFilmBaseUrl.set(LostFilmBaseUrl.DEFAULT, automatic = false)
    }

    @Test
    fun publicCatalogUsesVerifiedBackupWithoutCredentials() = runTest {
        LostFilmBaseUrl.set(LostFilmBaseUrl.TODAY, automatic = true)
        val requests = mutableListOf<Request>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests.add(request)
            if (request.url.host.endsWith(".today")) throw IOException("Mirror disconnected")
            response(request, VALID_PAGE)
        }.build()

        val result = OkHttpLostFilmHttpClient(okHttpClient = client).fetchNewPage(1)

        assertEquals(VALID_PAGE, result)
        assertEquals(LostFilmBaseUrl.TV, LostFilmBaseUrl.get())
        assertEquals(listOf("www.lostfilm.today", "www.lostfilm.tv"), requests.map { it.url.host })
        requests.forEach { assertNull(it.header("Cookie")) }
        LostFilmBaseUrl.setAutomatic(false)
        assertEquals(LostFilmBaseUrl.TODAY, LostFilmBaseUrl.get())
    }

    @Test
    fun anExplicitServerNeverProbesOtherMirrorsOnFailure() = runTest {
        LostFilmBaseUrl.set(LostFilmBaseUrl.DOWNLOAD, automatic = false)
        val requests = mutableListOf<Request>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests += chain.request()
            throw IOException("offline")
        }.build()
        val result = runCatching { OkHttpLostFilmHttpClient(okHttpClient = client).fetchNewPage(1) }
        assertTrue(result.exceptionOrNull() is IOException)
        assertEquals(listOf("www.lostfilm.download"), requests.map { it.url.host })
    }

    @Test
    fun offlineScreensShareFailedProbeButExplicitSelectionResetsIt() = runTest {
        LostFilmBaseUrl.set(LostFilmBaseUrl.TODAY, automatic = true)
        val requests = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests += chain.request().url.host
            throw IOException("offline")
        }.build()
        val feed = OkHttpLostFilmHttpClient(okHttpClient = client)
        val schedule = OkHttpLostFilmHttpClient(okHttpClient = client)
        assertTrue(runCatching { feed.fetchNewPage(1) }.exceptionOrNull() is IOException)
        assertTrue(runCatching { schedule.fetchSchedulePage() }.exceptionOrNull() is IOException)
        assertEquals(listOf("www.lostfilm.today", "www.lostfilm.tv", "www.lostfilm.today"), requests)
        LostFilmBaseUrl.set(LostFilmBaseUrl.TODAY, automatic = true)
        assertTrue(runCatching { feed.fetchNewPage(1) }.exceptionOrNull() is IOException)
        assertEquals(2, requests.count { it == "www.lostfilm.tv" })
    }

    @Test
    fun healthyAutoModeMakesOneRequestPerPage() = runTest {
        LostFilmBaseUrl.set(LostFilmBaseUrl.DOWNLOAD, automatic = true)
        val requests = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests += chain.request().url.host
            response(chain.request(), VALID_PAGE)
        }.build()
        val feed = OkHttpLostFilmHttpClient(okHttpClient = client)
        feed.fetchNewPage(1)
        feed.fetchSchedulePage()
        assertEquals(listOf("www.lostfilm.download", "www.lostfilm.download"), requests)
    }

    @Test
    fun lookaheadCannotProbeBackupOrForwardCookiesEvenWhenAutomatic() = runTest {
        LostFilmBaseUrl.set(LostFilmBaseUrl.TODAY, automatic = true)
        val requests = mutableListOf<Request>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests += chain.request()
            throw IOException("offline")
        }.build()
        val feed = OkHttpLostFilmHttpClient(okHttpClient = client)
        assertNull(feed.prefetchNewPage(LostFilmBaseUrl.TV, 4))
        assertTrue(runCatching { feed.prefetchNewPage(LostFilmBaseUrl.TODAY, 4) }.isFailure)
        assertEquals(listOf("https://www.lostfilm.today/new/page_4"), requests.map { it.url.toString() })
        assertNull(requests.single().header("Cookie"))
        assertEquals(LostFilmBaseUrl.TODAY, LostFilmBaseUrl.get())
    }

    @Test
    fun fakeCatalogDoesNotBecomeActiveMirror() = runTest {
        LostFilmBaseUrl.set(LostFilmBaseUrl.TODAY, automatic = true)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            response(chain.request(), "<html>Unrecognized page</html>")
        }.build()

        val result = runCatching { OkHttpLostFilmHttpClient(okHttpClient = client).fetchNewPage(1) }

        assertTrue(result.exceptionOrNull() is IOException)
        assertEquals(LostFilmBaseUrl.TODAY, LostFilmBaseUrl.get())
    }

    private fun response(request: Request, body: String) = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .body(body.toResponseBody("text/html".toMediaType()))
        .build()

    private companion object {
        const val VALID_PAGE = "<div class=serials-list><div class=row>Release</div></div>"
    }
}
