package com.kraat.lostfilmnewtv.di

import com.kraat.lostfilmnewtv.data.repository.CatalogPageCache
import com.kraat.lostfilmnewtv.data.repository.LostFilmRepository
import com.kraat.lostfilmnewtv.playback.PlaybackPreferencesStore
import com.kraat.lostfilmnewtv.playback.history.PlaybackHistoryStore
import com.kraat.lostfilmnewtv.playback.season.SeasonPlaybackCoordinator
import com.kraat.lostfilmnewtv.platform.torrserve.TorrServeActionHandler
import com.kraat.lostfilmnewtv.platform.torrserve.TorrServeLinkBuilder
import com.kraat.lostfilmnewtv.tvchannel.HomeChannelSyncManager
import com.kraat.lostfilmnewtv.updates.ReleaseApkLauncher
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
interface AppGraphEntryPoint {
    fun lostFilmRepository(): LostFilmRepository
    fun playbackPreferencesStore(): PlaybackPreferencesStore
    fun catalogPageCache(): CatalogPageCache
    fun playbackHistoryStore(): PlaybackHistoryStore
    fun seasonPlaybackCoordinator(): SeasonPlaybackCoordinator
    fun torrServeActionHandler(): TorrServeActionHandler
    fun torrServeLinkBuilder(): TorrServeLinkBuilder
    fun homeChannelSyncManager(): HomeChannelSyncManager
    fun releaseApkLauncher(): ReleaseApkLauncher
}
