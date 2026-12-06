package com.kraat.lostfilmnewtv.data.parser

import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * Runtime holder for the LostFilm base URL.
 *
 * The address used to be a compile-time constant (`BASE_URL`). It is now configurable from the
 * app Settings, so the current value lives here and is read by every request builder.
 * [DEFAULT] keeps the historical behaviour until the user changes the host.
 */
object LostFilmBaseUrl {
    const val TODAY = "https://www.lostfilm.today"
    const val TV = "https://www.lostfilm.tv"
    const val DOWNLOAD = "https://www.lostfilm.download"
    const val DEFAULT = TODAY

    val MIRRORS: List<String> = listOf(TODAY, TV, DOWNLOAD)

    @Volatile
    private var current: String = DEFAULT

    fun get(): String = current

    fun set(value: String) {
        current = value.trim().trimEnd('/').ifBlank { DEFAULT }
    }
}

private val lostFilmMirrorHosts = LostFilmBaseUrl.MIRRORS.mapTo(mutableSetOf()) {
    it.toHttpUrl().host.removePrefix("www.")
}

internal fun String.isOfficialLostFilmHost(): Boolean = removePrefix("www.") in lostFilmMirrorHosts
