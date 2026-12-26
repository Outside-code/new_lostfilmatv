package com.kraat.lostfilmnewtv

import coil3.network.NetworkClient
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkNetworkClientTest {
    @Test
    fun queuedPostersDoNotBlockLostFilmAndCancellationReleasesTheSlot() = runTest {
        val gate = CompletableDeferred<Unit>()
        val started = mutableListOf<String>()
        val client = ArtworkNetworkClient(object : NetworkClient {
            override suspend fun <T> executeRequest(
                request: NetworkRequest,
                block: suspend (NetworkResponse) -> T,
            ): T {
                started += request.url
                if (request.url.startsWith("https://image.tmdb.org/")) gate.await()
                return block(NetworkResponse(code = 200))
            }
        })
        val requests = (1..4).map { index ->
            async(start = CoroutineStart.UNDISPATCHED) {
                client.executeRequest(NetworkRequest("https://image.tmdb.org/t/p/w342/$index.jpg")) { it.code }
            }
        }
        assertEquals(3, started.size)
        val native = "https://www.lostfilm.today/Static/Images/1/Posters/t_shmoster_s1.jpg"
        assertEquals(200, client.executeRequest(NetworkRequest(native)) { it.code })
        assertEquals(native, started.last())
        requests.first().cancelAndJoin()
        testScheduler.runCurrent()
        assertTrue(started.last().endsWith("/4.jpg"))
        gate.complete(Unit)
        requests.drop(1).forEach { assertEquals(200, it.await()) }
    }
}
