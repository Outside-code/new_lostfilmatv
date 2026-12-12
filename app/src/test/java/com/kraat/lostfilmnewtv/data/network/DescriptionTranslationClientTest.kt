package com.kraat.lostfilmnewtv.data.network

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DescriptionTranslationClientTest {
    @Test
    fun translateEnglishToRussian_postsTextToBridge() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"text":"Русское описание серии.","source_language":"EN","target_language":"RU","provider":"deepl"}"""),
        )
        server.start()
        try {
            val client = DescriptionTranslationClient(baseUrl(server), OkHttpClient())

            val result = client.translateEnglishToRussian("English episode overview.")
            val request = server.takeRequest()

            assertEquals("Русское описание серии.", result)
            assertEquals("/api/translate", request.path)
            assertEquals("POST", request.method)
            assertTrue(request.body.readUtf8().contains("English episode overview."))
        } finally {
            server.shutdown()
        }
    }

    private fun baseUrl(server: MockWebServer): String = server.url("/").toString().removeSuffix("/")

}
