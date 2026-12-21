package com.kraat.lostfilmnewtv.playback

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import coil3.annotation.ExperimentalCoilApi
import coil3.imageLoader
import com.kraat.lostfilmnewtv.data.repository.CatalogPageCache
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit

internal fun scheduleLocalMaintenance(workManager: WorkManager) {
    workManager.enqueueUniquePeriodicWork(
        "settings-auto-backup",
        ExistingPeriodicWorkPolicy.KEEP,
        PeriodicWorkRequestBuilder<SettingsAutoBackupWorker>(3, TimeUnit.DAYS).build(),
    )
    workManager.enqueueUniquePeriodicWork(
        "image-cache-cleanup",
        ExistingPeriodicWorkPolicy.KEEP,
        PeriodicWorkRequestBuilder<ImageCacheCleanupWorker>(7, TimeUnit.DAYS)
            .setInitialDelay(7, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiresDeviceIdle(true).build())
            .build(),
    )
}

@HiltWorker
class SettingsAutoBackupWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val preferences: PlaybackPreferencesStore,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            SettingsBackupFiles(applicationContext).saveAutomatic(preferences.settingsBackup().encode())
            Result.success()
        } catch (error: IOException) {
            Log.w("SettingsAutoBackup", "Couldn't save settings", error)
            Result.retry()
        } catch (error: SecurityException) {
            Log.w("SettingsAutoBackup", "Couldn't access downloads", error)
            Result.failure()
        }
    }
}

@Singleton
class LocalCacheCleaner @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val catalogPageCache: CatalogPageCache,
) {
    private val mutex = Mutex()

    @OptIn(ExperimentalCoilApi::class)
    suspend fun clear() = withContext(Dispatchers.IO) {
        mutex.withLock {
            catalogPageCache.clear()
            val imageLoader = context.imageLoader
            imageLoader.memoryCache?.clear()
            imageLoader.diskCache?.clear()
        }
    }
}

@HiltWorker
class ImageCacheCleanupWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val cacheCleaner: LocalCacheCleaner,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = try {
        cacheCleaner.clear()
        Result.success()
    } catch (error: IOException) {
        Log.w("ImageCacheCleanup", "Couldn't clear the local cache", error)
        Result.retry()
    }
}
