package com.kraat.lostfilmnewtv

import android.app.Application
import androidx.work.Configuration
import androidx.work.WorkManager
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import com.kraat.lostfilmnewtv.data.db.LostFilmDatabase
import javax.inject.Inject
import java.util.concurrent.TimeUnit
import com.kraat.lostfilmnewtv.playback.PlaybackPreferencesStore
import com.kraat.lostfilmnewtv.playback.scheduleLocalMaintenance
import com.kraat.lostfilmnewtv.data.parser.LostFilmBaseUrl
import com.kraat.lostfilmnewtv.data.network.TmdbImageInterceptor
import com.kraat.lostfilmnewtv.data.network.LostFilmArtworkInterceptor
import com.kraat.lostfilmnewtv.data.poster.CatalogPosterIndex

@HiltAndroidApp
class LostFilmApplication : Application(), Configuration.Provider, ImageLoaderFactory {

    @Inject
    lateinit var workerConfiguration: Configuration
    @Inject
    lateinit var playbackPreferencesStore: PlaybackPreferencesStore
    @Inject
    lateinit var okHttpClient: dagger.Lazy<OkHttpClient>
    @Inject
    lateinit var database: dagger.Lazy<LostFilmDatabase>
    @Inject
    lateinit var catalogPosterIndex: dagger.Lazy<CatalogPosterIndex>

    override val workManagerConfiguration: Configuration
        get() = workerConfiguration

    override fun onCreate() {
        super.onCreate()
        // Apply the user-configured LostFilm host before any networking can happen.
        LostFilmBaseUrl.set(playbackPreferencesStore.readLostFilmBaseUrl())
        // Фоновый предпрогрев тяжелых синглтонов
        CoroutineScope(Dispatchers.IO).launch {
            okHttpClient.get()
            database.get()
            scheduleLocalMaintenance(WorkManager.getInstance(this@LostFilmApplication))
        }
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient {
                okHttpClient.get().newBuilder()
                    .connectTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(15, TimeUnit.SECONDS)
                    .callTimeout(25, TimeUnit.SECONDS)
                    .build()
            }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("coil_image_cache"))
                    .maxSizePercent(0.05)
                    .build()
            }
            .components {
                add(LostFilmArtworkInterceptor(catalogPosterIndex = { catalogPosterIndex.get() }))
                add(TmdbImageInterceptor())
            }
            .crossfade(false)
            .build()
    }
}
