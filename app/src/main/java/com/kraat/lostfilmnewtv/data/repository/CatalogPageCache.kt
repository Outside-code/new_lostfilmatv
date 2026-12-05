package com.kraat.lostfilmnewtv.data.repository

import android.content.Context
import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import com.kraat.lostfilmnewtv.data.model.ReleaseSummary
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Singleton
class CatalogPageCache @Inject constructor(@ApplicationContext context: Context) {
    private val preferences = context.getSharedPreferences("catalog_first_pages", Context.MODE_PRIVATE)
    private var generation = 0L

    @Serializable
    internal data class Snapshot(
        val server: String,
        val fetchedAt: Long,
        val items: List<ReleaseSummary>,
    )

    @Synchronized
    internal fun generation(): Long = generation

    @Synchronized
    internal fun read(kind: ReleaseKind, server: String, now: Long): Snapshot? =
        readSnapshot(kind)?.takeIf {
            it.server == server && now - it.fetchedAt in 0 until RETENTION_MS &&
                it.items.isNotEmpty() && it.items.all { item -> item.kind == kind && item.pageNumber == 1 }
        }

    @Synchronized
    internal fun write(kind: ReleaseKind, snapshot: Snapshot, expectedGeneration: Long) {
        if (generation != expectedGeneration) return
        val existing = readSnapshot(kind)
        if (existing?.server == snapshot.server && existing.fetchedAt > snapshot.fetchedAt) return
        preferences.edit().putString(kind.name, Json.encodeToString(snapshot)).apply()
    }

    @Synchronized
    internal fun clear() {
        generation++
        if (!preferences.edit().clear().commit()) throw IOException("Couldn't clear cached catalog pages")
    }

    private fun readSnapshot(kind: ReleaseKind): Snapshot? {
        val saved = preferences.getString(kind.name, null) ?: return null
        return try {
            Json.decodeFromString<Snapshot>(saved)
        } catch (_: SerializationException) {
            null
        }
    }

    private companion object {
        const val RETENTION_MS = 7L * 24 * 60 * 60 * 1000
    }
}
