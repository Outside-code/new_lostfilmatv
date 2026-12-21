package com.kraat.lostfilmnewtv.playback.history

import androidx.core.content.edit
import android.content.Context
import com.kraat.lostfilmnewtv.data.model.LostFilmSession
import okio.ByteString.Companion.encodeUtf8
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Serializable
data class PlaybackHistoryEntry(
    val detailsUrl: String,
    val title: String,
    val subtitle: String = "",
    val posterUrl: String = "",
    val startedAt: Long,
    val completed: Boolean = false,
    val positionMs: Long? = null,
    // A check mark must not remove an interrupted episode from Continue Watching.
    val watchedBy: String? = null,
) {
    // The same release can be opened through different LostFilm mirrors.
    val key: String
        get() = detailsUrl.releaseKey()
}

internal fun LostFilmSession.watchOwner(): String =
    (accountId?.takeIf { it.isNotBlank() } ?: toCookieString()).encodeUtf8().sha256().hex()

internal fun List<PlaybackHistoryEntry>.forViewer(owner: String?): List<PlaybackHistoryEntry> =
    map { if (it.watchedBy == null || it.watchedBy == owner) it else it.copy(watchedBy = null) }

internal fun String.releaseKey(): String =
    toHttpUrlOrNull()?.encodedPath?.trimEnd('/')
        ?.takeIf { it.startsWith("/series/") || it.startsWith("/movies/") }
        ?: this

@Singleton
class PlaybackHistoryStore @Inject constructor(@ApplicationContext context: Context) {
    private val preferences = context.getSharedPreferences("playback_history", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())
    val entries = state.asStateFlow()

    @Synchronized
    fun recordLaunch(entry: PlaybackHistoryEntry) {
        if (entry.detailsUrl.isBlank() || entry.title.isBlank()) return
        val key = entry.key
        val existing = state.value.firstOrNull { it.key == key }
        val completed = entry.completed || existing?.completed == true
        val latest = entry.copy(
            completed = completed,
            watchedBy = entry.watchedBy ?: existing?.watchedBy,
            positionMs = if (completed) null else entry.positionMs ?: existing?.positionMs,
        )
        val next = listOf(latest) + state.value.filterNot { it.key == key }
        save(next.take(200))
    }

    @Synchronized
    fun savePosition(detailsUrl: String, positionMs: Long) {
        val key = detailsUrl.releaseKey()
        val entry = state.value.firstOrNull { it.key == key } ?: return
        if (positionMs < 0 || entry.completed || entry.positionMs == positionMs) return
        save(state.value.map { if (it.key == key) it.copy(positionMs = positionMs) else it })
    }

    @Synchronized
    fun markWatched(detailsUrl: String, owner: String) {
        val key = detailsUrl.releaseKey()
        if (state.value.none { it.key == key && it.watchedBy != owner }) return
        save(state.value.map { if (it.key == key) it.copy(watchedBy = owner) else it })
    }

    @Synchronized
    fun markCompleted(detailsUrl: String) {
        val key = detailsUrl.releaseKey()
        val entry = state.value.firstOrNull { it.key == key } ?: return
        if (entry.completed) return
        save(state.value.map { if (it.key == key) it.copy(completed = true, positionMs = null) else it })
    }

    private fun save(entries: List<PlaybackHistoryEntry>) {
        preferences.edit { putString("entries", Json.encodeToString(entries)) }
        state.value = entries
    }

    private fun read(): List<PlaybackHistoryEntry> {
        val saved = preferences.getString("entries", null) ?: return emptyList()
        return try {
            Json.decodeFromString(saved)
        } catch (_: SerializationException) {
            emptyList()
        }
    }
}
