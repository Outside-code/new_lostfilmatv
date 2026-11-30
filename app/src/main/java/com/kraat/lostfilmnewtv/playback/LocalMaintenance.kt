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
import coil.annotation.ExperimentalCoilApi
import coil.imageLoader
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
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

@OptIn(ExperimentalCoilApi::class)
class ImageCacheCleanupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            applicationContext.imageLoader.diskCache?.clear()
            Result.success()
        } catch (error: IOException) {
            Log.w("ImageCacheCleanup", "Couldn't clear poster cache", error)
            Result.retry()
        }
    }
}
