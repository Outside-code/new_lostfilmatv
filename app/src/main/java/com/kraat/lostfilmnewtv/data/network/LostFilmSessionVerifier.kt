package com.kraat.lostfilmnewtv.data.network

import com.kraat.lostfilmnewtv.data.model.LostFilmSession
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

enum class LostFilmSessionVerification { AUTHENTICATED, ANONYMOUS, UNKNOWN }

class LostFilmSessionVerifier(
    okHttpClient: OkHttpClient,
    private val probeUrl: String = "",
) {
    private val okHttpClient = okHttpClient.withLostFilmRedirectProtection().newBuilder()
        .callTimeout(5, TimeUnit.SECONDS)
        .build()

    suspend fun verify(session: LostFilmSession): LostFilmSessionVerification = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(probeUrl.ifBlank { session.originUrl().toString() })
            .header("User-Agent", USER_AGENT)
            .withLostFilmSession(session)
            .build()
        if (probeUrl.isBlank() && request.header("Cookie") == null) {
            return@withContext LostFilmSessionVerification.UNKNOWN
        }

        okHttpClient.newCall(request).execute().use { response ->
            if (probeUrl.isBlank() && !response.request.url.isLostFilmSessionOrigin(session)) {
                return@withContext LostFilmSessionVerification.UNKNOWN
            }
            if (!response.isSuccessful) {
                throw IOException("LostFilm session check returned HTTP ${response.code}")
            }

            val body = response.body?.string() ?: return@withContext LostFilmSessionVerification.UNKNOWN
            when {
                lostFilmResponseLooksAuthenticated(body) -> LostFilmSessionVerification.AUTHENTICATED
                body.contains(ANONYMOUS_LOGIN_MARKER, ignoreCase = true) -> LostFilmSessionVerification.ANONYMOUS
                else -> LostFilmSessionVerification.UNKNOWN
            }
        }
    }

    private companion object {
        const val USER_AGENT = "Mozilla/5.0 (Android TV; LostFilmNewTV) AppleWebKit/537.36 Chrome/132.0.0.0 Safari/537.36"
    }
}

internal fun lostFilmResponseLooksAuthenticated(body: String): Boolean {
    val normalizedBody = body.lowercase()
    val hasProfileLink = normalizedBody.contains(PROFILE_LINK_MARKER)
    val hasUserPane = normalizedBody.contains(USER_PANE_MARKER)
    val hasAvatarMarker =
        normalizedBody.contains(AVATAR_MARKER) || normalizedBody.contains(DEFAULT_AVATAR_MARKER)
    val hasLogoutLink = normalizedBody.contains(LOGOUT_MARKER)

    return hasLogoutLink || (hasProfileLink && hasUserPane && hasAvatarMarker)
}

private const val ANONYMOUS_LOGIN_MARKER = "id=\"lf-login-form\""
private const val LOGOUT_MARKER = "href=\"/logout\""
private const val PROFILE_LINK_MARKER = "href=\"/my\""
private const val USER_PANE_MARKER = "class=\"user-pane\""
private const val AVATAR_MARKER = "/static/users/"
private const val DEFAULT_AVATAR_MARKER = "/vision/no-avatar-50.jpg"
