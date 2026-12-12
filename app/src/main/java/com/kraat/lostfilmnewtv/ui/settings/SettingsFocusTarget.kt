package com.kraat.lostfilmnewtv.ui.settings

import com.kraat.lostfilmnewtv.playback.PlaybackQualityPreference
import com.kraat.lostfilmnewtv.playback.WatchedMarkingMode
import com.kraat.lostfilmnewtv.tvchannel.AndroidTvChannelMode
import com.kraat.lostfilmnewtv.ui.theme.LostFilmAppearance
import com.kraat.lostfilmnewtv.updates.UpdateCheckMode

sealed class SettingsFocusTarget {
    data class Appearance(val value: LostFilmAppearance) : SettingsFocusTarget()
    data class PlaybackQuality(val quality: PlaybackQualityPreference) : SettingsFocusTarget()
    data object TorrServeBaseUrl : SettingsFocusTarget()
    data object TorrServeSave : SettingsFocusTarget()
    data object TorrServeCheck : SettingsFocusTarget()
    data object TorrServeReset : SettingsFocusTarget()
    data object AutomaticMirror : SettingsFocusTarget()
    data class LostFilmMirror(val url: String) : SettingsFocusTarget()
    data object HomeFavoritesToggle : SettingsFocusTarget()
    data object HomeFavoriteSeriesToggle : SettingsFocusTarget()
    data object HomeMoviesToggle : SettingsFocusTarget()
    data object HomeSeriesToggle : SettingsFocusTarget()
    data object HomeMenuLabelsToggle : SettingsFocusTarget()
    data class UpdateChannel(val mode: UpdateCheckMode) : SettingsFocusTarget()
    data object CheckForUpdates : SettingsFocusTarget()
    data object InstallUpdate : SettingsFocusTarget()
    data class ChannelMode(val mode: AndroidTvChannelMode) : SettingsFocusTarget()
    data class WatchedMarking(val mode: WatchedMarkingMode) : SettingsFocusTarget()
    data object WatchedMarkingToggle : SettingsFocusTarget()
    data object AccountAuth : SettingsFocusTarget()
    data object SaveBackup : SettingsFocusTarget()
    data object RestoreBackup : SettingsFocusTarget()
    data object RestoreAutomaticBackup : SettingsFocusTarget()
    data object ClearCache : SettingsFocusTarget()
    data object AboutGitHubLink : SettingsFocusTarget()
}

fun SettingsFocusTarget.toTag(): String = when (this) {
    is SettingsFocusTarget.Appearance -> "settings-appearance-${value.name.lowercase()}"
    is SettingsFocusTarget.PlaybackQuality -> "settings-quality-${quality.storageValue}"
    SettingsFocusTarget.TorrServeBaseUrl -> "settings-torrserve-base-url"
    SettingsFocusTarget.TorrServeSave -> "settings-torrserve-save"
    SettingsFocusTarget.TorrServeCheck -> "settings-torrserve-check"
    SettingsFocusTarget.TorrServeReset -> "settings-torrserve-reset"
    SettingsFocusTarget.AutomaticMirror -> "settings-automatic-mirror"
    is SettingsFocusTarget.LostFilmMirror -> "settings-mirror-${url.substringAfter("www.")}"
    SettingsFocusTarget.HomeFavoritesToggle -> "settings-home-favorites-toggle"
    SettingsFocusTarget.HomeFavoriteSeriesToggle -> "settings-home-favorite-series-toggle"
    SettingsFocusTarget.HomeMoviesToggle -> "settings-home-movies-toggle"
    SettingsFocusTarget.HomeSeriesToggle -> "settings-home-series-toggle"
    SettingsFocusTarget.HomeMenuLabelsToggle -> "settings-home-menu-labels-toggle"
    is SettingsFocusTarget.UpdateChannel -> when (mode) {
        UpdateCheckMode.MANUAL -> "settings-update-mode-manual"
        UpdateCheckMode.QUIET_CHECK -> "settings-update-mode-quiet"
    }
    SettingsFocusTarget.CheckForUpdates -> "settings-action-check-updates"
    SettingsFocusTarget.InstallUpdate -> "settings-install-update"
    is SettingsFocusTarget.ChannelMode -> when (mode) {
        AndroidTvChannelMode.ALL_NEW -> "settings-tv-channel-all-new"
        AndroidTvChannelMode.UNWATCHED -> "settings-tv-channel-unwatched"
        AndroidTvChannelMode.DISABLED -> "settings-tv-channel-disabled"
    }
    is SettingsFocusTarget.WatchedMarking -> when (mode) {
        WatchedMarkingMode.AUTO -> "settings-watched-marking-auto"
        WatchedMarkingMode.DISABLED -> "settings-watched-marking-disabled"
    }
    SettingsFocusTarget.WatchedMarkingToggle -> "settings-watched-marking-toggle"
    SettingsFocusTarget.AccountAuth -> "settings-account-auth-action"
    SettingsFocusTarget.SaveBackup -> "settings-backup-save"
    SettingsFocusTarget.RestoreBackup -> "settings-backup-restore"
    SettingsFocusTarget.RestoreAutomaticBackup -> "settings-backup-restore-automatic"
    SettingsFocusTarget.ClearCache -> "settings-action-clear-cache"
    SettingsFocusTarget.AboutGitHubLink -> "settings-about-github-link"
}
