package com.kraat.lostfilmnewtv

import android.app.Application
import androidx.work.Configuration
import androidx.work.WorkManager
import coil3.ImageLoader
import android.content.Context
import coil3.SingletonImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.disk.directory
import coil3.network.CacheStrategy
import coil3.network.DeDupeConcurrentRequestStrategy
import coil3.network.NetworkFetcher
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.network.okhttp.asNetworkClient
import coil3.request.Options
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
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
class LostFilmApplication : Application(), Configuration.Provider, SingletonImageLoader.Factory {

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
        LostFilmBaseUrl.set(
            playbackPreferencesStore.readLostFilmBaseUrl(),
            playbackPreferencesStore.readAutomaticLostFilmMirror(),
        )
        // Фоновый предпрогрев тяжелых синглтонов
        CoroutineScope(Dispatchers.IO).launch {
            okHttpClient.get()
            database.get()
            scheduleLocalMaintenance(WorkManager.getInstance(this@LostFilmApplication))
        }
    }

    @OptIn(ExperimentalCoilApi::class)
    override fun newImageLoader(context: Context): ImageLoader {
        return ImageLoader.Builder(context)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizeBytes(32 * 1024 * 1024)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("coil_image_cache"))
                    .maxSizePercent(0.05)
                    .build()
            }
            .components {
                val imageClient by lazy {
                    okHttpClient.get().newBuilder()
                        .connectTimeout(5, TimeUnit.SECONDS)
                        .readTimeout(15, TimeUnit.SECONDS)
                        .callTimeout(25, TimeUnit.SECONDS)
                        .build()
                }
                add(NetworkFetcher.Factory(
                    networkClient = { imageClient.asNetworkClient() },
                    cacheStrategy = { CacheSuccessfulArtwork },
                    concurrentRequestStrategy = { DeDupeConcurrentRequestStrategy() },
                ))
                add(LostFilmArtworkInterceptor(catalogPosterIndex = { catalogPosterIndex.get() }))
                add(TmdbImageInterceptor())
            }
            .build()
    }
}


// LostFilm can publish a missing portrait later. Only successful image responses
// should survive on disk between attempts.
@OptIn(ExperimentalCoilApi::class)
private object CacheSuccessfulArtwork : CacheStrategy by CacheStrategy.DEFAULT {
    override suspend fun read(
        cacheResponse: NetworkResponse,
        networkRequest: NetworkRequest,
        options: Options,
    ): CacheStrategy.ReadResult =
        if (cacheResponse.code in 200..299) CacheStrategy.DEFAULT.read(cacheResponse, networkRequest, options)
        else CacheStrategy.ReadResult(networkRequest)

    override suspend fun write(
        cacheResponse: NetworkResponse?,
        networkRequest: NetworkRequest,
        networkResponse: NetworkResponse,
        options: Options,
    ): CacheStrategy.WriteResult =
        if (networkResponse.code in 200..299) {
            CacheStrategy.DEFAULT.write(cacheResponse, networkRequest, networkResponse, options)
        } else CacheStrategy.WriteResult.DISABLED
}
