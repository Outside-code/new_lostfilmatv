package com.kraat.lostfilmnewtv.playback

import android.content.Context
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.ContextWrapper
import android.database.MatrixCursor
import android.provider.MediaStore
import java.io.ByteArrayOutputStream
import androidx.test.core.app.ApplicationProvider
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.ListenableWorker
import coil3.SingletonImageLoader
import coil3.ImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.imageLoader
import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import com.kraat.lostfilmnewtv.data.parser.BASE_URL
import com.kraat.lostfilmnewtv.data.parser.LostFilmListParser
import com.kraat.lostfilmnewtv.data.parser.fixture
import com.kraat.lostfilmnewtv.data.repository.CatalogPageCache
import kotlinx.coroutines.test.runTest
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.mockingDetails
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class LocalMaintenanceTest {
    @Test
    fun appSchedulesBackupAndOffPeakCacheCleaningWithoutResettingTheirClocks() {
        val workManager = mock(WorkManager::class.java)
        scheduleLocalMaintenance(workManager)

        val requests = mockingDetails(workManager).invocations
            .filter { it.method.name == "enqueueUniquePeriodicWork" }
            .associate { call ->
                assertEquals(ExistingPeriodicWorkPolicy.KEEP, call.arguments[1])
                call.arguments[0].toString() to (call.arguments[2] as PeriodicWorkRequest).workSpec
            }
        assertEquals(TimeUnit.DAYS.toMillis(3), requests.getValue("settings-auto-backup").intervalDuration)
        val cleanup = requests.getValue("image-cache-cleanup")
        assertEquals(TimeUnit.DAYS.toMillis(7), cleanup.intervalDuration)
        assertEquals(TimeUnit.DAYS.toMillis(7), cleanup.initialDelay)
        assertTrue(cleanup.constraints.requiresDeviceIdle())
    }

    @Test
    @OptIn(ExperimentalCoilApi::class, coil3.annotation.DelicateCoilApi::class)
    fun weeklyCleanupClearsPostersAndCatalogAndKeepsLocalSettings() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = PlaybackPreferencesStore(context)
        preferences.writeHomeSeriesEnabled(false)
        val diskCache = DiskCache.Builder().directory(context.cacheDir.resolve("cleanup-test")).build()
        val oldLoader = context.imageLoader
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).diskCache { diskCache }.build())
        try {
            diskCache.openEditor("test-poster")!!.let { editor ->
                editor.data.toFile().writeText("image data")
                editor.commit()
            }
            diskCache.openSnapshot("test-poster")!!.close()
            val catalog = CatalogPageCache(context)
            val items = LostFilmListParser().parse(fixture("movies-rail.html"), 1, 1L)
            val snapshot = CatalogPageCache.Snapshot(BASE_URL, 1L, items)
            catalog.write(ReleaseKind.MOVIE, snapshot, catalog.generation())
            assertEquals(snapshot, catalog.read(ReleaseKind.MOVIE, BASE_URL, 1L))

            val cleaner = LocalCacheCleaner(context, catalog)
            val worker = ImageCacheCleanupWorker(context, mock(WorkerParameters::class.java), cleaner)
            assertEquals(ListenableWorker.Result.success(), worker.doWork())
            assertNull(diskCache.openSnapshot("test-poster"))
            assertNull(catalog.read(ReleaseKind.MOVIE, BASE_URL, 1L))
            assertEquals(false, preferences.readHomeSeriesEnabled())
        } finally {
            SingletonImageLoader.setUnsafe(oldLoader)
        }
    }

    @Test
    @Config(sdk = [29])
    fun androidTenReadsLatestAutomaticBackupFromDownloadsAfterRestart() {
        val downloads = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val first = ContentUris.withAppendedId(downloads, 1)
        val second = ContentUris.withAppendedId(downloads, 2)
        val storage = mock(ContentResolver::class.java)
        val bytes = ByteArrayOutputStream()
        `when`(storage.insert(eq(downloads), any(ContentValues::class.java))).thenReturn(first, second)
        `when`(storage.openOutputStream(first, "wt")).thenReturn(ByteArrayOutputStream())
        `when`(storage.openOutputStream(second, "wt")).thenReturn(bytes)
        `when`(storage.update(any(), any(), any(), any())).thenReturn(1)
        `when`(storage.query(eq(downloads), any(), any(), any(), any())).thenAnswer {
            MatrixCursor(arrayOf(MediaStore.Downloads._ID)).apply {
                if (bytes.size() > 0) addRow(arrayOf<Any>(2L))
                addRow(arrayOf<Any>(1L))
            }
        }
        `when`(storage.openInputStream(second)).thenAnswer { bytes.toByteArray().inputStream() }
        val context = object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
            override fun getContentResolver() = storage
        }
        val preferences = PlaybackPreferencesStore(context)
        val writer = SettingsBackupFiles(context)
        writer.saveAutomatic(preferences.settingsBackup().encode())

        preferences.writeHomeSeriesEnabled(false)
        writer.saveAutomatic(preferences.settingsBackup().encode())

        val restored = SettingsBackupFiles(context).readLatestAutomatic()?.let(SettingsBackup::decode)
        assertEquals(preferences.settingsBackup(), restored)
    }
}
