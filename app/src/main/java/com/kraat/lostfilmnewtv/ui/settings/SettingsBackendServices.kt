package com.kraat.lostfilmnewtv.ui.settings

import android.content.Context
import com.kraat.lostfilmnewtv.data.db.ReleaseDao
import com.kraat.lostfilmnewtv.data.db.TmdbPosterDao
import com.kraat.lostfilmnewtv.data.repository.LostFilmRepository
import com.kraat.lostfilmnewtv.data.model.PageState
import com.kraat.lostfilmnewtv.platform.torrserve.TorrServeAvailabilityChecker
import com.kraat.lostfilmnewtv.playback.PlaybackPreferencesStore
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class TorrServeEndpointCheck(
    val normalizedBaseUrl: String?,
    val isAppInstalled: Boolean,
    val isEndpointReachable: Boolean,
    val requiresAuthentication: Boolean = false,
    val credentialsRejected: Boolean = false,
    val elapsedMs: Long? = null,
    val unexpectedResponse: Boolean = false,
)

interface TorrServeEndpointChecker {
    suspend fun check(baseUrl: String): TorrServeEndpointCheck
}

class OkHttpTorrServeEndpointChecker(
    private val okHttpClient: OkHttpClient,
    private val availabilityChecker: TorrServeAvailabilityChecker,
    private val preferences: PlaybackPreferencesStore,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : TorrServeEndpointChecker {
    override suspend fun check(baseUrl: String): TorrServeEndpointCheck = withContext(ioDispatcher) {
        val normalized = normalizeTorrServeBaseUrl(baseUrl)
        val appInstalled = availabilityChecker.isAvailable()
        val headers = if (normalized != null && normalized == normalizeTorrServeBaseUrl(preferences.readTorrServeBaseUrl())) {
            preferences.torrServeHeaders()
        } else {
            emptyMap()
        }
        val start = System.nanoTime()
        val response = normalized?.let { checkAccess(it, headers) }
        val responseCode = response?.code
        val authenticationFailed = responseCode == 401 || responseCode == 403
        TorrServeEndpointCheck(
            normalizedBaseUrl = normalized,
            isAppInstalled = appInstalled,
            isEndpointReachable = response?.valid == true,
            unexpectedResponse = responseCode != null && responseCode in 200..299 && !response.valid,
            elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
            requiresAuthentication = authenticationFailed && headers.isEmpty(),
            credentialsRejected = authenticationFailed && headers.isNotEmpty(),
        )
    }

    private data class Probe(val code: Int, val valid: Boolean)

    private fun checkAccess(baseUrl: String, headers: Map<String, String>): Probe? {
        val client = okHttpClient.newBuilder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .callTimeout(3, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()
        val request = Request.Builder()
            .url(baseUrl.trimEnd('/') + "/torrents")
            .apply { headers.forEach { (name, value) -> header(name, value) } }
            .post("""{"action":"list"}""".toRequestBody("application/json".toMediaType()))
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                // Read only the prefix. Never keep the user's torrent list or accept an HTML login page.
                val prefix = if (response.isSuccessful) response.peekBody(128).string().trimStart() else ""
                Probe(response.code, prefix.startsWith("[") || prefix.trimEnd() == "null")
            }
        } catch (error: IOException) {
            null
        } catch (error: IllegalArgumentException) {
            null
        }
    }
}

fun normalizeTorrServeBaseUrl(raw: String): String? {
    val withScheme = raw.trim()
        .takeIf { it.isNotBlank() }
        ?.let { if ("://" in it) it else "http://$it" }
        ?: return null
    val parsed = withScheme.toHttpUrlOrNull() ?: return null
    if (parsed.host.isBlank()) return null
    return parsed.newBuilder()
        .encodedPath(parsed.encodedPath.trimEnd('/') + "/")
        .query(null)
        .fragment(null)
        .build()
        .toString()
        .trimEnd('/')
}

/**
 * Normalizes a user-entered LostFilm host. Accepts a bare host or a full URL, adds the
 * `https://` scheme when it is missing and trims trailing slashes, query and fragment.
 * Returns null for empty or malformed input, or for non-HTTPS schemes (the app talks to
 * LostFilm over HTTPS only).
 */
fun normalizeLostFilmHost(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return null
    val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
    val parsed = withScheme.toHttpUrlOrNull() ?: return null
    if (parsed.scheme != "https") return null
    if (parsed.host.isBlank()) return null
    return parsed.newBuilder()
        .query(null)
        .fragment(null)
        .build()
        .toString()
        .trimEnd('/')
}
