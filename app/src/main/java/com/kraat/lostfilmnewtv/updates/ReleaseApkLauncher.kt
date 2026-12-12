package com.kraat.lostfilmnewtv.updates

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Скачивает APK по HTTPS во внутренний кэш и открывает системный установщик (один тап в UI).
 */
open class ReleaseApkLauncher @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val httpClient: OkHttpClient,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
) {
    private val installLock = Mutex()
    private val minRequiredSpaceBytes = 100L * 1024 * 1024 // 100 MB

    protected open fun hasEnoughDiskSpace(): Boolean {
        val cacheDir = appContext.cacheDir.apply { mkdirs() }
        return cacheDir.freeSpace >= minRequiredSpaceBytes
    }

    open suspend fun launch(
        apkUrl: String,
        onDownloadingChange: (Boolean) -> Unit = {},
        onDownloadProgress: (Int) -> Unit = {},
    ): Boolean = installLock.withLock {
        val parsed = apkUrl.toHttpUrlOrNull() ?: return@withLock false
        if (!isAllowedDirectDownloadUrl(parsed) || !hasEnoughDiskSpace()) return@withLock false

        try {
            withContext(mainDispatcher) { onDownloadingChange(true) }
            val apkFile = withContext(ioDispatcher) { downloadApkToCache(parsed, onDownloadProgress) }
            withContext(mainDispatcher) { startPackageInstaller(apkFile) }
        } catch (_: IOException) {
            false
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        } finally {
            withContext(NonCancellable + mainDispatcher) { onDownloadingChange(false) }
        }
    }

    private fun downloadApkToCache(
        apkUrl: HttpUrl,
        onProgress: (Int) -> Unit,
    ): File {
        val dir = File(appContext.cacheDir, CACHE_SUBDIR).apply { mkdirs() }
        val target = File(dir, APK_FILE_NAME)
        val temporary = File(dir, ".download-$APK_FILE_NAME")
        dir.listFiles()?.filter { it.isFile && (it.extension == "apk" || it.extension == "part") }
            ?.forEach(File::delete)
        val request = Request.Builder()
            .url(apkUrl)
            .header("User-Agent", USER_AGENT)
            .build()

        try {
            val expectedDigest = fetchPublishedDigest(apkUrl)
            val actualDigest = expectedDigest?.let { MessageDigest.getInstance("SHA-256") }
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code}")
                }
                val body = response.body ?: throw IOException("Empty body")
                val contentLength = body.contentLength()
                body.byteStream().use { input ->
                    temporary.outputStream().use { output ->
                        val buffer = ByteArray(8192)
                        var bytesRead: Int
                        var totalBytesRead = 0L
                        var lastProgress = -1
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            output.write(buffer, 0, bytesRead)
                            actualDigest?.update(buffer, 0, bytesRead)
                            totalBytesRead += bytesRead
                            if (contentLength > 0) {
                                val progress = ((totalBytesRead * 100) / contentLength).toInt()
                                if (progress in (lastProgress + 1) until 100) {
                                    lastProgress = progress
                                    onProgress(progress)
                                }
                            }
                        }
                        if (contentLength >= 0 && totalBytesRead != contentLength) throw IOException("Incomplete APK")
                    }
                }
            }
            if (expectedDigest != null && !MessageDigest.isEqual(expectedDigest, requireNotNull(actualDigest).digest())) {
                throw IOException("APK checksum does not match the published digest")
            }
            if (!verificationMatchesInstalledApp(temporary)) throw IOException("Invalid APK signature or package")
            if (!temporary.renameTo(target)) throw IOException("Could not save verified APK")
            onProgress(100)
            return target
        } finally {
            temporary.delete()
        }
    }

    private fun fetchPublishedDigest(apkUrl: HttpUrl): ByteArray? {
        if (!AppUpdateUrlPolicy.isAllowedReleaseApkUrl(apkUrl)) return null
        val fileIndex = apkUrl.pathSegments.lastIndex
        val checksum = apkUrl.newBuilder().setPathSegment(fileIndex, apkUrl.pathSegments.last() + ".sha256").build()
        val request = Request.Builder().url(checksum).header("User-Agent", USER_AGENT).build()
        return httpClient.newCall(request).execute().use { response ->
            if (response.code == 404) return null // Releases published before checksum files still require a valid signature.
            if (!response.isSuccessful) throw IOException("Could not check the published APK digest")
            val source = response.body?.source() ?: throw IOException("Empty APK digest response")
            if (source.request(1025)) throw IOException("Invalid APK digest response")
            val hex = source.readUtf8().trim().takeWhile { !it.isWhitespace() }
            if (hex.length != 64 || hex.any { it.digitToIntOrNull(16) == null }) throw IOException("Invalid APK digest")
            ByteArray(32) { index -> hex.substring(index * 2, index * 2 + 2).toInt(16).toByte() }
        }
    }

    @Suppress("DEPRECATION")
    protected open fun verificationMatchesInstalledApp(file: File): Boolean {
        val manager = appContext.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val downloaded = manager.getPackageArchiveInfo(file.absolutePath, flags) ?: return false
        if (downloaded.packageName != appContext.packageName) return false
        val installed = manager.getPackageInfo(appContext.packageName, flags)
        val currentSigners = installed.signingInfo?.apkContentsSigners?.toSet().orEmpty()
        val artifactSigners = downloaded.signingInfo?.apkContentsSigners?.toSet().orEmpty()
        return currentSigners.isNotEmpty() && artifactSigners == currentSigners &&
            downloaded.longVersionCode > installed.longVersionCode
    }

    protected open fun isAllowedDirectDownloadUrl(url: HttpUrl): Boolean {
        return AppUpdateUrlPolicy.isAllowedReleaseApkUrl(url)
    }

    protected open fun startPackageInstaller(apkFile: File): Boolean {
        val authority = "${appContext.packageName}.fileprovider"
        val uri = FileProvider.getUriForFile(appContext, authority, apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, APK_MIME_TYPE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        appContext.startActivity(intent)
        return true
    }

    private companion object {
        const val CACHE_SUBDIR = "updates"
        const val APK_FILE_NAME = "app-update.apk"
        const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        const val USER_AGENT = "LostFilmNewTV-Update/1 (OkHttp)"
    }
}
