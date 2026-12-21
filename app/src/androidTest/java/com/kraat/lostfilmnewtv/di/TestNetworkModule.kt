package com.kraat.lostfilmnewtv.di

import com.kraat.lostfilmnewtv.data.poster.TmdbPosterResolver
import com.kraat.lostfilmnewtv.data.model.TmdbImageUrls
import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import dagger.Module
import dagger.Provides
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import javax.inject.Singleton

/**
 * Заменяет [NetworkModule] в тестах.
 * Все сетевые зависимости заменены заглушками — реальных HTTP-запросов не происходит.
 */
@Module
@TestInstallIn(
    components = [SingletonComponent::class],
    replaces = [NetworkModule::class],
)
object TestNetworkModule {

    @Provides
    @Singleton
    fun provideDescriptionTranslator(): com.kraat.lostfilmnewtv.ui.components.DescriptionTranslator =
        com.kraat.lostfilmnewtv.ui.components.DescriptionTranslator { null }

    @Provides
    @Singleton
    fun provideOkHttpClient(requests: TestDownloadRequests): okhttp3.OkHttpClient =
        okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
            requests.urls.add(chain.request().url.toString())
            throw java.io.IOException("No external transfers in instrumented tests")
        }.build()

    @Provides
    @Singleton
    fun provideNoOpTmdbPosterResolver(): TmdbPosterResolver = object : TmdbPosterResolver {
        override suspend fun resolve(
            detailsUrl: String,
            titleRu: String,
            kind: ReleaseKind,
            originalReleaseYear: Int?,
        ): TmdbImageUrls? = null
    }
}

@Singleton
class TestDownloadRequests @javax.inject.Inject constructor() {
    val urls = java.util.concurrent.CopyOnWriteArrayList<String>()
}
