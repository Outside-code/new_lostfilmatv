package com.kraat.lostfilmnewtv.data.network

import com.kraat.lostfilmnewtv.data.model.LostFilmCookie
import com.kraat.lostfilmnewtv.data.model.LostFilmSession
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

class LostFilmSessionVerifierTest {

    @Test
    fun verify_recognizesExplicitAuthenticationWithoutSendingCookiesToTheProbeHost() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    <html>
                      <body>
                        <a href="/my">Мой профиль</a>
                        <a href="/logout">Выйти</a>
                      </body>
                    </html>
                    """.trimIndent(),
                ),
        )
        server.start()
        try {
            val verifier = LostFilmSessionVerifier(
                probeUrl = server.url("/").toString(),
                okHttpClient = OkHttpClient(),
            )

            val verified = verifier.verify(
                LostFilmSession(
                    cookies = listOf(
                        LostFilmCookie("lf_session", "cookie-value", ".lostfilm.today"),
                        LostFilmCookie("uid", "42", ".lostfilm.today"),
                    ),
                ),
            )

            val request = server.takeRequest()
            assertEquals(null, request.getHeader("Cookie"))
            assertEquals(LostFilmSessionVerification.AUTHENTICATED, verified)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun verify_returnsAuthenticated_whenAuthenticatedHomeUsesUserPaneWithoutLogoutLink() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    <html>
                      <body>
                        <div class="user-pane">
                          <a href="/my" title="Перейти в личный кабинет">
                            <img src="/Static/Users/c/c/f/avatar.jpg" class="imgavatar" />
                          </a>
                        </div>
                      </body>
                    </html>
                    """.trimIndent(),
                ),
        )
        server.start()
        try {
            val verifier = LostFilmSessionVerifier(
                probeUrl = server.url("/").toString(),
                okHttpClient = OkHttpClient(),
            )

            val verified = verifier.verify(
                LostFilmSession(
                    cookies = listOf(
                        LostFilmCookie("lf_session", "cookie-value", ".lostfilm.today"),
                        LostFilmCookie("lf_udv", "device-cookie", ".lostfilm.today"),
                    ),
                ),
            )

            assertEquals(LostFilmSessionVerification.AUTHENTICATED, verified)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun verify_returnsAuthenticated_whenAuthenticatedHomeUsesDefaultNoAvatarMarker() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    <html>
                      <body>
                        <div class="user-pane">
                          <a href="/my" title="Перейти в личный кабинет">
                            <img src="/vision/no-avatar-50.jpg" class="avatar" />
                          </a>
                        </div>
                      </body>
                    </html>
                    """.trimIndent(),
                ),
        )
        server.start()
        try {
            val verifier = LostFilmSessionVerifier(
                probeUrl = server.url("/").toString(),
                okHttpClient = OkHttpClient(),
            )

            val verified = verifier.verify(
                LostFilmSession(
                    cookies = listOf(
                        LostFilmCookie("lf_session", "cookie-value", ".lostfilm.today"),
                        LostFilmCookie("lf_udv", "device-cookie", ".lostfilm.today"),
                    ),
                ),
            )

            assertEquals(LostFilmSessionVerification.AUTHENTICATED, verified)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun verify_returnsAnonymous_whenProbeStillLooksAnonymous() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    <html>
                      <body>
                        <form id="lf-login-form"></form>
                      </body>
                    </html>
                    """.trimIndent(),
                ),
        )
        server.start()
        try {
            val verifier = LostFilmSessionVerifier(
                probeUrl = server.url("/").toString(),
                okHttpClient = OkHttpClient(),
            )

            val verified = verifier.verify(
                LostFilmSession(
                    cookies = listOf(
                        LostFilmCookie("lf_session", "cookie-value", ".lostfilm.today"),
                    ),
                ),
            )

            assertEquals(LostFilmSessionVerification.ANONYMOUS, verified)
        } finally {
            server.shutdown()
        }
    }

    @Test(expected = IOException::class)
    fun verify_throwsIOException_whenProbeReturnsServerError() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(503)
                .setBody("temporarily unavailable"),
        )
        server.start()
        try {
            val verifier = LostFilmSessionVerifier(
                probeUrl = server.url("/").toString(),
                okHttpClient = OkHttpClient(),
            )

            verifier.verify(
                LostFilmSession(
                    cookies = listOf(
                        LostFilmCookie("lf_session", "cookie-value", ".lostfilm.today"),
                    ),
                ),
            )
        } finally {
            server.shutdown()
        }
    }
}
