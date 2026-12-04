package com.kraat.lostfilmnewtv.platform.torrserve

import com.kraat.lostfilmnewtv.data.parser.BASE_URL
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TorrServePosterResolverTest {
    @Test
    fun suppliesVerifiedSmallPosterAndReusesResult() {
        val directory = "$BASE_URL/Static/Images/981/Posters/"
        val source = "${directory}icon_s2.jpg"
        val portrait = "${directory}t_shmoster_s2.jpg"
        var requests = 0
        val resolver = TorrServePosterResolver(OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests++
            assertEquals("HEAD", request.method)
            assertEquals(portrait, request.url.toString())
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK")
                .header("Content-Type", "image/jpeg").body("".toResponseBody()).build()
        }.build())

        assertEquals(portrait, resolver.resolve(source))
        assertEquals(portrait, resolver.resolve(source))
        assertEquals(1, requests)
    }

    @Test
    fun keepsExistingPosterWhenTheSmallVariantIsMissing() {
        val source = "$BASE_URL/Static/Images/981/Posters/image_s2.jpg"
        val resolver = TorrServePosterResolver(OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(404).message("Not Found").body("".toResponseBody()).build()
        }.build())

        assertEquals(source, resolver.resolve(source))
    }
}
