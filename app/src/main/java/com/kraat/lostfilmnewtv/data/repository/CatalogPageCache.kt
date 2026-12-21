package com.kraat.lostfilmnewtv.data.repository

import com.kraat.lostfilmnewtv.data.commitChanges
import androidx.core.content.edit
import android.content.Context
import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import com.kraat.lostfilmnewtv.data.model.ReleaseSummary
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.io.File
import android.util.AtomicFile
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
    private val guides = File(context.cacheDir, "public-series")
    private val assets = context.assets

    private val bundledGuides by lazy {
        try {
            assets.list("guides").orEmpty().toSet()
        } catch (_: IOException) {
            emptySet()
        }
    }

    private fun File.isFresh() = isFile && System.currentTimeMillis() - lastModified() in 0 until RETENTION_MS

    internal fun hasGuide(root: String): Boolean {
        val key = guideKey(root) ?: return false
        return key in bundledGuides || File(guides, key).isFresh()
    }

    @Synchronized
    internal fun readGuide(root: String): GuideSnapshot? {
        val key = guideKey(root) ?: return null
        val file = File(guides, key)
        if (file.isFresh()) {
            decodeGuide { file.readText() }?.let { return it }
        }
        if (key !in bundledGuides) return null
        return decodeGuide { assets.open("guides/$key").bufferedReader().use { it.readText() } }
    }

    private fun guideKey(root: String) = root.trimEnd('/').substringAfterLast('/')
        .takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,140}")) }?.let { "$it.json" }

    private fun decodeGuide(read: () -> String): GuideSnapshot? = try {
        Json.decodeFromString<GuideSnapshot>(read()).takeIf { it.rows.isNotEmpty() }
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    @Synchronized
    internal fun writeGuide(root: String, snapshot: GuideSnapshot, expectedGeneration: Long) {
        val key = guideKey(root) ?: return
        if (generation != expectedGeneration || snapshot.rows.isEmpty()) return
        val data = Json.encodeToString(snapshot).toByteArray()
        if (data.size > 128 * 1024) return
        val file = AtomicFile(File(guides, key))
        try {
            val stream = file.startWrite()
            try {
                stream.write(data)
                file.finishWrite(stream)
            } catch (e: IOException) {
                file.failWrite(stream)
                return
            }
            guides.listFiles()?.sortedByDescending { it.lastModified() }?.drop(48)?.forEach { it.delete() }
        } catch (_: IOException) {
            // A full cache must not prevent opening a live guide.
        }
    }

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
        preferences.edit { putString(kind.name, Json.encodeToString(snapshot)) }
    }

    @Synchronized
    internal fun clear() {
        generation++
        guides.listFiles()?.forEach { it.delete() }
        if (!preferences.commitChanges { clear() }) throw IOException("Couldn't clear cached catalog pages")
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
