package com.kraat.lostfilmnewtv.ui.settings

import com.kraat.lostfilmnewtv.playback.PlaybackQualityPreference
import com.kraat.lostfilmnewtv.playback.WatchedMarkingMode
import com.kraat.lostfilmnewtv.tvchannel.AndroidTvChannelMode
import com.kraat.lostfilmnewtv.updates.SavedAppUpdate
import com.kraat.lostfilmnewtv.updates.UpdateCheckMode

data class SettingsUiState(
    val currentSection: SettingsSection = SettingsSection.PLAYBACK,
    val playbackQuality: PlaybackQualityPreference,
    val updateMode: UpdateCheckMode,
    val channelMode: AndroidTvChannelMode,
    val isHomeFavoritesRailEnabled: Boolean,
    val isHomeFavoriteSeriesEnabled: Boolean = true,
    val isHomeMoviesEnabled: Boolean = true,
    val isHomeSeriesEnabled: Boolean = true,
    val isHomeMenuLabelsEnabled: Boolean = true,
    val watchedMarkingMode: WatchedMarkingMode,
    val torrServeBaseUrl: String,
    val torrServeUsername: String = "",
    val torrServePassword: String = "",
    val lostFilmHost: String = "",
    val automaticMirror: Boolean = false,
    val lostFilmHostStatusText: String? = null,
    val torrServeStatusText: String? = null,
    val isCheckingTorrServe: Boolean = false,
    val installedVersionText: String,
    val savedAppUpdate: SavedAppUpdate? = null,
    val latestVersionText: String? = null,
    val statusText: String? = null,
    val isCheckingForUpdates: Boolean = false,
    val isDownloadingUpdate: Boolean = false,
    val installDownloadProgress: Int? = null,
    val installUrl: String? = null,
    val isClearingCache: Boolean = false,
    val cacheStatusText: String? = null,
    val isBackupBusy: Boolean = false,
    val backupStatusText: String? = null,
    val backupConfirmation: String? = null,
)
