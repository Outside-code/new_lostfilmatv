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
import coil3.network.NetworkClient
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import com.kraat.lostfilmnewtv.data.db.LostFilmDatabase
import javax.inject.Inject
import java.util.concurrent.TimeUnit
import com.kraat.lostfilmnewtv.playback.PlaybackPreferencesStore
import com.kraat.lostfilmnewtv.playback.scheduleLocalMaintenance
import com.kraat.lostfilmnewtv.data.parser.LostFilmBaseUrl
import com.kraat.lostfilmnewtv.data.network.HAS_NATIVE_PREVIEW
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
            catalogPosterIndex.get().warmUp()
            // Register periodic jobs off the startup path. The first automatic backup can
            // also start disk I/O immediately when WorkManager has no previous record.
            delay(2_000)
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
                val artworkNetwork by lazy { ArtworkNetworkClient(imageClient.asNetworkClient()) }
                add(NetworkFetcher.Factory(
                    networkClient = { artworkNetwork },
                    cacheStrategy = { CacheSuccessfulArtwork },
                    concurrentRequestStrategy = { DeDupeConcurrentRequestStrategy() },
                ))
                add(LostFilmArtworkInterceptor(catalogPosterIndex = { catalogPosterIndex.get() }))
                add(TmdbImageInterceptor(
                    bundledImages = { catalogPosterIndex.get().bundledImages },
                    bundledPreviews = { catalogPosterIndex.get().bundledPreviews },
                ))
            }
            .build()
    }
}

// A cold CDN must not open a TLS connection for every visible and prefetched poster.
// This sits after Coil's memory and disk caches; hits never queue behind downloads.
internal class ArtworkNetworkClient(private val delegate: NetworkClient) : NetworkClient {
    private val slots = Semaphore(3)
    private val upgrades = Semaphore(2)

    override suspend fun <T> executeRequest(
        request: NetworkRequest,
        block: suspend (NetworkResponse) -> T,
    ): T {
        if (!TmdbImageInterceptor.isTmdbArtworkUrl(request.url)) return delegate.executeRequest(request, block)
        suspend fun download() = slots.withPermit { delegate.executeRequest(request, block) }
        // Reserve capacity for cards with no LostFilm thumbnail and for the selected backdrop.
        return if (request.extras[HAS_NATIVE_PREVIEW] == true) upgrades.withPermit { download() }
        else download()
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
