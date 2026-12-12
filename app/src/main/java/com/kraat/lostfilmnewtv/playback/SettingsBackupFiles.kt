package com.kraat.lostfilmnewtv.playback

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.AtomicFile
import androidx.annotation.RequiresApi
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

internal class SettingsBackupFiles(private val context: Context) {
    private val resolver = context.contentResolver
    private val privateAutomaticBackup = AtomicFile(File(context.noBackupFilesDir, "settings-auto.json"))

    fun write(uri: Uri, content: String) {
        val output = resolver.openOutputStream(uri, "wt") ?: throw IOException("Backup file is unavailable")
        output.use { it.write(content.toByteArray(Charsets.UTF_8)) }
    }

    fun saveInDownloads(content: String): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) throw IOException("Downloads storage is unavailable")
        val name = newFileName()
        val uri = saveDownload(name, content)
        val actualName = resolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: name
        return "Загрузки/$BACKUP_FOLDER/$actualName"
    }

    fun saveAutomatic(content: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveDownload("LostFilm.TV-settings-auto-${LocalDateTime.now().format(timestamp)}.json", content)
            automaticDownloads().drop(AUTOMATIC_COPIES_TO_KEEP).forEach { uri ->
                resolver.delete(uri, null, null)
            }
        } else synchronized(privateBackupLock) {
            val output = privateAutomaticBackup.startWrite()
            try {
                output.write(content.toByteArray(Charsets.UTF_8))
                privateAutomaticBackup.finishWrite(output)
            } catch (error: Exception) {
                privateAutomaticBackup.failWrite(output)
                throw error
            }
        }
    }

    fun readLatestAutomatic(): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return automaticDownloads().firstOrNull()?.let(::read)
        return synchronized(privateBackupLock) {
            try {
                privateAutomaticBackup.readFully().decodeToString()
            } catch (_: FileNotFoundException) {
                null
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun automaticDownloads(): List<Uri> {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val projection = arrayOf(MediaStore.Downloads._ID)
        val selection = "${MediaStore.Downloads.RELATIVE_PATH} = ? AND " +
            "${MediaStore.Downloads.DISPLAY_NAME} LIKE ? AND " +
            "${MediaStore.Downloads.OWNER_PACKAGE_NAME} = ? AND ${MediaStore.Downloads.IS_PENDING} = 0"
        val args = arrayOf(DIRECTORY, AUTOMATIC_PATTERN, context.packageName)
        return resolver.query(collection, projection, selection, args, SORT_NEWEST)?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(ContentUris.withAppendedId(collection, cursor.getLong(0)))
            }
        }.orEmpty()
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveDownload(name: String, content: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, JSON_TYPE)
            put(MediaStore.Downloads.RELATIVE_PATH, DIRECTORY)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Cannot create backup")
        try {
            write(uri, content)
            val ready = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            if (resolver.update(uri, ready, null, null) != 1) throw IOException("Cannot save backup")
        } catch (error: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
        return uri
    }

    fun read(uri: Uri): String {
        require(uri.scheme == ContentResolver.SCHEME_CONTENT || uri.scheme == ContentResolver.SCHEME_FILE)
        val input = resolver.openInputStream(uri) ?: throw IOException("Backup file is unavailable")
        return input.use {
            val result = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(result.size() + count <= MAX_BYTES)
                result.write(buffer, 0, count)
            }
            result.toByteArray().toString(Charsets.UTF_8)
        }
    }

    fun readLatest(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val id = resolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.RELATIVE_PATH} = ? AND ${MediaStore.Downloads.DISPLAY_NAME} LIKE ? AND " +
                "${MediaStore.Downloads.OWNER_PACKAGE_NAME} = ? AND ${MediaStore.Downloads.IS_PENDING} = 0",
            arrayOf(DIRECTORY, "LostFilm.TV-settings-%.json", context.packageName),
            SORT_NEWEST,
        )?.use { if (it.moveToFirst()) it.getLong(0) else null } ?: return null
        return read(ContentUris.withAppendedId(collection, id))
    }

    companion object {
        const val JSON_TYPE = "application/json"
        private val privateBackupLock = Any()
        private const val AUTOMATIC_PATTERN = "LostFilm.TV-settings-auto-%.json"
        private const val AUTOMATIC_COPIES_TO_KEEP = 3
        private val SORT_NEWEST = "${MediaStore.Downloads.DATE_ADDED} DESC, ${MediaStore.Downloads._ID} DESC"
        private const val MAX_BYTES = 32 * 1024
        private const val BACKUP_FOLDER = "LostFilm.TV Audit"
        private val DIRECTORY = "${Environment.DIRECTORY_DOWNLOADS}/$BACKUP_FOLDER/"
        private val timestamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

        fun newFileName(): String = "LostFilm.TV-settings-${LocalDateTime.now().format(timestamp)}.json"
    }
}
