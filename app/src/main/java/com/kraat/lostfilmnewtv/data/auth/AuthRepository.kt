package com.kraat.lostfilmnewtv.data.auth

import com.kraat.lostfilmnewtv.data.model.AuthState
import com.kraat.lostfilmnewtv.data.model.LostFilmSession
import com.kraat.lostfilmnewtv.data.network.LostFilmLoginClient
import com.kraat.lostfilmnewtv.data.network.LostFilmSessionVerifier
import com.kraat.lostfilmnewtv.data.network.LostFilmSessionVerification
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class AuthRepository(
    private val loginClient: LostFilmLoginClient,
    private val sessionStore: SessionStore,
    private val sessionVerifier: LostFilmSessionVerifier,
    private val verificationMaxAttempts: Int = 3,
    private val verificationRetryDelayMillis: Long = 250L,
) : AuthRepositoryContract {
    private val loginMutex = Mutex()
    private var needsWarmup = true
    private val phoneLoginServer = lazy {
        PhoneLoginServer(::loginWithPassword, ::loadCaptcha)
    }

    override suspend fun hasSavedSession(): Boolean = sessionStore.read() != null

    private val verificationMutex = Mutex()
    private val sessionMutex = Mutex()
    private var cachedVerification: CachedVerification? = null
    private var sessionRevision = 0L

    override suspend fun getAuthState(): AuthState = verificationMutex.withLock {
        var (state, revision) = sessionMutex.withLock { storedAuthState() to sessionRevision }
        while (state.isAuthenticated) {
            val session = requireNotNull(state.session)
            val verified = cachedVerification?.takeIf {
                it.revision == revision && it.session == session && System.nanoTime() - it.checkedAt < it.ttlNanos
            }?.result ?: verifySessionWithRetries(session).also {
                cachedVerification = CachedVerification(session, revision, it, System.nanoTime())
            }
            val (current, currentRevision) = sessionMutex.withLock {
                val saved = storedAuthState()
                val sameSession = saved.session == session && sessionRevision == revision
                val checked = if (sameSession && saved.isAuthenticated && verified == VerificationResult.UNAUTHENTICATED) {
                    sessionStore.markExpired()
                    saved.copy(isAuthenticated = false)
                } else saved
                checked to sessionRevision
            }
            if (current.session == session && currentRevision == revision) return@withLock current
            state = current
            revision = currentRevision
        }
        state
    }

    private suspend fun storedAuthState(): AuthState {
        val session = sessionStore.read()
        return AuthState(isAuthenticated = session != null && !sessionStore.isExpired(), session = session)
    }

    private data class CachedVerification(
        val session: LostFilmSession,
        val revision: Long,
        val result: VerificationResult,
        val checkedAt: Long,
    ) {
        val ttlNanos = if (result == VerificationResult.AUTHENTICATED) 60_000_000_000L else 10_000_000_000L
    }

    override fun observeAuthState(): Flow<AuthState> {
        return sessionStore.changes()
            .onStart { emit(Unit) }
            .map { getAuthState() }
            .distinctUntilChanged()
    }

    override suspend fun beginPasswordLogin() = loginMutex.withLock {
        loginClient.reset()
        needsWarmup = true
    }

    override suspend fun startPhoneLogin(): String = withContext(Dispatchers.IO) {
        stopPhoneLogin()
        beginPasswordLogin()
        phoneLoginServer.value.start()
    }

    override suspend fun stopPhoneLogin() {
        if (phoneLoginServer.isInitialized()) phoneLoginServer.value.stop()
    }

    override suspend fun loadCaptcha(): ByteArray =
        loginMutex.withLock { loginClient.fetchCaptcha() }

    override suspend fun loginWithPassword(
        email: String,
        password: String,
        captcha: String?,
    ): PasswordLoginResult = loginMutex.withLock {
        val result = try {
            if (needsWarmup) {
                try {
                    loginClient.warmUp()
                } catch (_: IOException) {
                    // Login can still receive its initial cookies with the form response.
                }
                currentCoroutineContext().ensureActive()
                needsWarmup = false
            }
            loginClient.login(email, password, captcha)
        } catch (_: IOException) {
            return@withLock PasswordLoginResult.NetworkError
        }
        when (result) {
            LostFilmLoginClient.LoginResult.NeedCaptcha -> PasswordLoginResult.NeedCaptcha
            LostFilmLoginClient.LoginResult.WrongCaptcha -> PasswordLoginResult.WrongCaptcha
            LostFilmLoginClient.LoginResult.InvalidCredentials -> PasswordLoginResult.InvalidCredentials
            is LostFilmLoginClient.LoginResult.Success -> verifyAndSave(result.session)
        }
    }

    private suspend fun verifyAndSave(session: LostFilmSession): PasswordLoginResult {
        return when (verifySessionWithRetries(session)) {
            VerificationResult.AUTHENTICATED -> {
                currentCoroutineContext().ensureActive()
                try {
                    sessionMutex.withLock {
                        currentCoroutineContext().ensureActive()
                        sessionStore.save(session)
                        sessionRevision++
                    }
                    PasswordLoginResult.Authenticated
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    PasswordLoginResult.NetworkError
                }
            }
            VerificationResult.UNAUTHENTICATED -> PasswordLoginResult.VerificationFailed
            VerificationResult.NETWORK_ERROR -> PasswordLoginResult.NetworkError
        }
    }

    private suspend fun verifySessionWithRetries(
        session: com.kraat.lostfilmnewtv.data.model.LostFilmSession,
    ): VerificationResult {
        val attempts = verificationMaxAttempts.coerceAtLeast(1)
        repeat(attempts) { attempt ->
            try {
                return when (sessionVerifier.verify(session)) {
                    LostFilmSessionVerification.AUTHENTICATED -> VerificationResult.AUTHENTICATED
                    LostFilmSessionVerification.ANONYMOUS -> VerificationResult.UNAUTHENTICATED
                    LostFilmSessionVerification.UNKNOWN -> VerificationResult.NETWORK_ERROR
                }
            } catch (e: IOException) {
                if (attempt == attempts - 1) {
                    return VerificationResult.NETWORK_ERROR
                }
                delay(verificationRetryDelayMillis)
            }
        }

        return VerificationResult.NETWORK_ERROR
    }

    override suspend fun logout() {
        stopPhoneLogin()
        loginMutex.withLock {
            loginClient.reset()
            needsWarmup = true
            sessionMutex.withLock {
                sessionStore.clear()
                sessionRevision++
            }
        }
    }

    private enum class VerificationResult {
        AUTHENTICATED,
        UNAUTHENTICATED,
        NETWORK_ERROR,
    }

}
