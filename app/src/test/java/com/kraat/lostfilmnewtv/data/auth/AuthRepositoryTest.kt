package com.kraat.lostfilmnewtv.data.auth

import com.kraat.lostfilmnewtv.data.model.LostFilmSession
import com.kraat.lostfilmnewtv.data.network.LostFilmLoginClient
import com.kraat.lostfilmnewtv.data.network.LostFilmSessionVerifier
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthRepositoryTest {

    @Test
    fun getAuthState_verifiesPersistedSessionBeforeReportingAuthenticated() = runTest {
        val verifierServer = MockWebServer()
        verifierServer.enqueue(authenticatedProbeResponse())
        verifierServer.start()
        try {
            val sessionStore = FakeSessionStore(
                session = LostFilmSession(cookies = emptyList()),
                expired = false,
            )
            val repository = AuthRepository(
                loginClient = LostFilmLoginClient(OkHttpClient()),
                sessionStore = sessionStore,
                sessionVerifier = LostFilmSessionVerifier(
                    probeUrl = verifierServer.url("/").toString(),
                    okHttpClient = OkHttpClient(),
                ),
                verificationMaxAttempts = 1,
                verificationRetryDelayMillis = 1L,
            )

            val authState = repository.getAuthState()

            assertTrue(authState.isAuthenticated)
            assertEquals(sessionStore.session, authState.session)
            assertFalse(sessionStore.expired)
        } finally {
            verifierServer.shutdown()
        }
    }

    @Test
    fun getAuthState_marksStoredSessionExpired_whenProbeLooksAnonymous() = runTest {
        val verifierServer = MockWebServer()
        verifierServer.enqueue(anonymousProbeResponse())
        verifierServer.start()
        try {
            val sessionStore = FakeSessionStore(
                session = LostFilmSession(cookies = emptyList()),
                expired = false,
            )
            val repository = AuthRepository(
                loginClient = LostFilmLoginClient(OkHttpClient()),
                sessionStore = sessionStore,
                sessionVerifier = LostFilmSessionVerifier(
                    probeUrl = verifierServer.url("/").toString(),
                    okHttpClient = OkHttpClient(),
                ),
                verificationMaxAttempts = 1,
                verificationRetryDelayMillis = 1L,
            )

            val authState = repository.getAuthState()

            assertFalse(authState.isAuthenticated)
            assertEquals(sessionStore.session, authState.session)
            assertTrue(sessionStore.expired)
        } finally {
            verifierServer.shutdown()
        }
    }

    @Test
    fun getAuthState_keepsPersistedSessionOnVerificationNetworkError() = runTest {
        val verifierServer = MockWebServer()
        verifierServer.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        verifierServer.start()
        try {
            val sessionStore = FakeSessionStore(
                session = LostFilmSession(cookies = emptyList()),
                expired = false,
            )
            val repository = AuthRepository(
                loginClient = LostFilmLoginClient(OkHttpClient()),
                sessionStore = sessionStore,
                sessionVerifier = LostFilmSessionVerifier(
                    probeUrl = verifierServer.url("/").toString(),
                    okHttpClient = OkHttpClient(),
                ),
                verificationMaxAttempts = 1,
                verificationRetryDelayMillis = 1L,
            )

            val authState = repository.getAuthState()

            assertTrue(authState.isAuthenticated)
            assertEquals(sessionStore.session, authState.session)
            assertFalse(sessionStore.expired)
        } finally {
            verifierServer.shutdown()
        }
    }

    @Test
    fun getAuthState_keepsSavedSessionForUnrecognizedHtmlAndCoalescesRepeatedChecks() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("<html>Checking your browser</html>"))
            val saved = LostFilmSession(cookies = emptyList())
            val store = FakeSessionStore(session = saved)
            val client = OkHttpClient()
            val repository = AuthRepository(
                LostFilmLoginClient(client),
                store,
                LostFilmSessionVerifier(client, server.url("/").toString()),
                verificationMaxAttempts = 1,
            )

            repeat(2) {
                assertTrue(repository.getAuthState().isAuthenticated)
                assertFalse(store.expired)
                assertEquals(saved, store.session)
            }
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun getAuthState_respectsPreviouslyExpiredStoreWithoutRecheckingNetwork() = runTest {
        val sessionStore = FakeSessionStore(
            session = LostFilmSession(cookies = emptyList()),
            expired = false,
        )
        val verifierServer = MockWebServer()
        verifierServer.start()
        try {
            val repository = AuthRepository(
                loginClient = LostFilmLoginClient(OkHttpClient()),
                sessionStore = sessionStore,
                sessionVerifier = LostFilmSessionVerifier(
                    probeUrl = verifierServer.url("/").toString(),
                    okHttpClient = OkHttpClient(),
                ),
                verificationMaxAttempts = 1,
                verificationRetryDelayMillis = 1L,
            )
            sessionStore.markExpired()

            val authState = repository.getAuthState()

            assertFalse(authState.isAuthenticated)
            assertEquals(sessionStore.session, authState.session)
            assertEquals(0, verifierServer.requestCount)
        } finally {
            verifierServer.shutdown()
        }
    }

    @Test
    fun directLoginSavesOnlyVerifiedSession() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("login"))
            server.enqueue(
                MockResponse().setBody("""{"result":"ok","success":true}""")
                    .addHeader("Set-Cookie", "lf_session=local-test-cookie; Path=/"),
            )
            server.enqueue(authenticatedProbeResponse())
            val store = FakeSessionStore()
            val client = OkHttpClient()
            val repository = AuthRepository(
                loginClient = LostFilmLoginClient(client) { server.url("/").toString() },
                sessionStore = store,
                sessionVerifier = LostFilmSessionVerifier(client, server.url("/").toString()),
            )

            repository.beginPasswordLogin()
            assertEquals(PasswordLoginResult.Authenticated, repository.loginWithPassword("viewer@example.test", "test-password", null))
            assertEquals("local-test-cookie", store.session?.cookies?.single()?.value)
            assertEquals("/", server.takeRequest().path)
            assertEquals("/ajaxik.users.php", server.takeRequest().path)
            assertEquals("/", server.takeRequest().path)
        }
    }

    @Test
    fun captchaRetryKeepsServerCookiesAndUsesSameOrigin() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("login"))
            server.enqueue(
                MockResponse().setBody("""{"result":"ok","need_captcha":1}""")
                    .addHeader("Set-Cookie", "challenge=temporary; Path=/"),
            )
            server.enqueue(MockResponse().setBody("test-captcha"))
            server.enqueue(
                MockResponse().setBody("""{"result":"ok","success":true}""")
                    .addHeader("Set-Cookie", "lf_session=local-test-cookie; Path=/"),
            )
            server.enqueue(authenticatedProbeResponse())
            val store = FakeSessionStore()
            val client = OkHttpClient()
            val repository = AuthRepository(
                loginClient = LostFilmLoginClient(client) { server.url("/").toString() },
                sessionStore = store,
                sessionVerifier = LostFilmSessionVerifier(client, server.url("/").toString()),
            )

            repository.beginPasswordLogin()
            assertEquals(PasswordLoginResult.NeedCaptcha, repository.loginWithPassword("viewer@example.test", "test-password", null))
            assertNull(store.session)
            assertEquals("test-captcha", repository.loadCaptcha().decodeToString())
            assertEquals(PasswordLoginResult.Authenticated, repository.loginWithPassword("viewer@example.test", "test-password", "abcd"))
            repeat(2) { server.takeRequest() }
            val captcha = server.takeRequest()
            assertTrue(captcha.path!!.startsWith("/simple_captcha.php"))
            assertEquals("challenge=temporary", captcha.getHeader("Cookie"))
            val retry = server.takeRequest()
            assertEquals("challenge=temporary", retry.getHeader("Cookie"))
            assertTrue(retry.body.readUtf8().contains("need_captcha=1"))
        }
    }

    @Test
    fun anonymousVerificationRejectsNewSessionAndKeepsExistingOne() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("login"))
            server.enqueue(
                MockResponse().setBody("""{"result":"ok","success":true}""")
                    .addHeader("Set-Cookie", "lf_session=local-test-cookie; Path=/"),
            )
            server.enqueue(anonymousProbeResponse())
            val saved = LostFilmSession(emptyList(), accountId = "existing")
            val store = FakeSessionStore(saved)
            val client = OkHttpClient()
            val repository = AuthRepository(
                loginClient = LostFilmLoginClient(client) { server.url("/").toString() },
                sessionStore = store,
                sessionVerifier = LostFilmSessionVerifier(client, server.url("/").toString()),
            )

            assertEquals(PasswordLoginResult.VerificationFailed, repository.loginWithPassword("viewer@example.test", "test-password", null))
            assertEquals(saved, store.session)
        }
    }

    private fun authenticatedProbeResponse(): MockResponse = MockResponse()
        .setResponseCode(200)
        .setBody(
            """
            <html>
              <body>
                <a href="/logout">Выйти</a>
              </body>
            </html>
            """.trimIndent(),
        )

    private fun anonymousProbeResponse(): MockResponse = MockResponse()
        .setResponseCode(200)
        .setBody("""<html><body><form id="lf-login-form"></form></body></html>""")

    private class FakeSessionStore(
        var session: LostFilmSession? = null,
        var expired: Boolean = false,
        private val failOnSave: Boolean = false,
    ) : SessionStore {
        private val changesFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

        override suspend fun read(): LostFilmSession? = session

        override suspend fun save(session: LostFilmSession) {
            if (failOnSave) {
                throw IllegalStateException("save failed")
            }
            this.session = session
            expired = false
            changesFlow.tryEmit(Unit)
        }

        override suspend fun markExpired() {
            expired = true
            changesFlow.tryEmit(Unit)
        }

        override suspend fun clear() {
            session = null
            expired = false
            changesFlow.tryEmit(Unit)
        }

        override suspend fun isExpired(): Boolean = expired
        override fun changes(): Flow<Unit> = changesFlow
    }
}
