package com.kraat.lostfilmnewtv.data.parser

import okhttp3.HttpUrl.Companion.toHttpUrl

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex

object LostFilmBaseUrl {
    const val TODAY = "https://www.lostfilm.today"
    const val TV = "https://www.lostfilm.tv"
    const val DOWNLOAD = "https://www.lostfilm.download"
    const val DEFAULT = TODAY

    val MIRRORS: List<String> = listOf(TODAY, TV, DOWNLOAD)
    internal val ACCOUNT_MIRRORS = listOf(TODAY, TV)

    internal data class Selection(val url: String, val automatic: Boolean, val revision: Long = 0)

    @Volatile
    internal var selection = Selection(DEFAULT, false)
        private set
    internal val failoverMutex = Mutex()
    private var preferredUrl = DEFAULT
    private val current = MutableStateFlow(DEFAULT)
    val activeUrl = current.asStateFlow()

    fun get(): String = selection.url

    @Synchronized
    fun set(value: String, automatic: Boolean = selection.automatic) {
        preferredUrl = value.trim().trimEnd('/').ifBlank { DEFAULT }
        publish(Selection(preferredUrl, automatic, selection.revision + 1))
    }

    @Synchronized
    fun setAutomatic(automatic: Boolean) {
        val url = if (automatic) selection.url else preferredUrl
        publish(Selection(url, automatic, selection.revision + 1))
    }

    @Synchronized
    internal fun switchMirror(expected: Selection, url: String): Boolean {
        if (selection !== expected || !expected.automatic || url !in ACCOUNT_MIRRORS) return false
        publish(expected.copy(url = url))
        return true
    }

    private fun publish(next: Selection) {
        selection = next
        current.value = next.url
    }
}

private val lostFilmMirrorHosts = LostFilmBaseUrl.MIRRORS.mapTo(mutableSetOf()) {
    it.toHttpUrl().host.removePrefix("www.")
}

internal fun String.isOfficialLostFilmHost(): Boolean = removePrefix("www.") in lostFilmMirrorHosts
