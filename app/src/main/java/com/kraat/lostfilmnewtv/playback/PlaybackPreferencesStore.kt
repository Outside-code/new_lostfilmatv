package com.kraat.lostfilmnewtv.playback

import com.kraat.lostfilmnewtv.SERIES_ONLY
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.kraat.lostfilmnewtv.data.model.CatalogSort
import com.kraat.lostfilmnewtv.data.model.SeriesStatus
import com.kraat.lostfilmnewtv.ui.home.ReleaseWatchFilter
import com.kraat.lostfilmnewtv.tvchannel.AndroidTvChannelMode
import com.kraat.lostfilmnewtv.ui.home.HomeFeedMode
import com.kraat.lostfilmnewtv.ui.theme.LostFilmAppearance
import com.kraat.lostfilmnewtv.updates.UpdateCheckMode
import com.kraat.lostfilmnewtv.data.parser.LostFilmBaseUrl
import com.kraat.lostfilmnewtv.playback.WatchedMarkingMode

class PlaybackPreferencesStore internal constructor(
    context: Context,
    prefsName: String,
    securePreferences: () -> SharedPreferences,
) {
    constructor(context: Context, prefsName: String = DEFAULT_PREFS_NAME) : this(
        context, prefsName, { encryptedTorrServeSettings(context.applicationContext, prefsName) },
    )

    private val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val torrServeSecrets by lazy(securePreferences)

    fun readAppearance(): LostFilmAppearance {
        val value = prefs.getString(KEY_APP_APPEARANCE, null)
        return LostFilmAppearance.entries.firstOrNull { it.name == value } ?: LostFilmAppearance.CLASSIC
    }

    fun writeAppearance(value: LostFilmAppearance) {
        prefs.edit { putString(KEY_APP_APPEARANCE, value.name) }
    }

    fun readDefaultQuality(): PlaybackQualityPreference {
        return PlaybackQualityPreference.fromStorageValue(
            prefs.getString(KEY_DEFAULT_QUALITY, null),
        )
    }

    fun writeDefaultQuality(value: PlaybackQualityPreference) {
        prefs.edit()
            .putString(KEY_DEFAULT_QUALITY, value.storageValue)
            .apply()
    }

    fun readUpdateCheckMode(): UpdateCheckMode {
        return UpdateCheckMode.fromStorageValue(
            prefs.getString(KEY_UPDATE_CHECK_MODE, null),
        )
    }

    fun writeUpdateCheckMode(value: UpdateCheckMode) {
        prefs.edit()
            .putString(KEY_UPDATE_CHECK_MODE, value.storageValue)
            .apply()
    }

    fun readAndroidTvChannelMode(): AndroidTvChannelMode {
        return AndroidTvChannelMode.fromStorageValue(
            prefs.getString(KEY_ANDROID_TV_CHANNEL_MODE, null),
        )
    }

    fun writeAndroidTvChannelMode(value: AndroidTvChannelMode) {
        prefs.edit()
            .putString(KEY_ANDROID_TV_CHANNEL_MODE, value.storageValue)
            .apply()
    }

    fun readAndroidTvChannelId(): Long? {
        return if (prefs.contains(KEY_ANDROID_TV_CHANNEL_ID)) {
            prefs.getLong(KEY_ANDROID_TV_CHANNEL_ID, 0L)
        } else {
            null
        }
    }

    fun writeAndroidTvChannelId(value: Long) {
        prefs.edit()
            .putLong(KEY_ANDROID_TV_CHANNEL_ID, value)
            .apply()
    }

    fun clearAndroidTvChannelId() {
        prefs.edit()
            .remove(KEY_ANDROID_TV_CHANNEL_ID)
            .apply()
    }

    fun readAndroidTvFavoritesChannelId(): Long? {
        return if (prefs.contains(KEY_ANDROID_TV_FAVORITES_CHANNEL_ID)) {
            prefs.getLong(KEY_ANDROID_TV_FAVORITES_CHANNEL_ID, 0L)
        } else {
            null
        }
    }

    fun writeAndroidTvFavoritesChannelId(value: Long) {
        prefs.edit()
            .putLong(KEY_ANDROID_TV_FAVORITES_CHANNEL_ID, value)
            .apply()
    }

    fun clearAndroidTvFavoritesChannelId() {
        prefs.edit()
            .remove(KEY_ANDROID_TV_FAVORITES_CHANNEL_ID)
            .apply()
    }

    fun readHomeFavoritesRailEnabled(): Boolean {
        return prefs.getBoolean(KEY_HOME_FAVORITES_RAIL_ENABLED, true)
    }

    fun writeHomeFavoritesRailEnabled(value: Boolean) {
        prefs.edit()
            .putBoolean(KEY_HOME_FAVORITES_RAIL_ENABLED, value)
            .apply()
    }

    fun readHomeFavoriteSeriesEnabled(): Boolean {
        return prefs.getBoolean(KEY_HOME_FAVORITE_SERIES_ENABLED, true)
    }

    fun writeHomeFavoriteSeriesEnabled(value: Boolean) {
        prefs.edit()
            .putBoolean(KEY_HOME_FAVORITE_SERIES_ENABLED, value)
            .apply()
    }

    fun readHomeMoviesEnabled(): Boolean {
        return !SERIES_ONLY && prefs.getBoolean(KEY_HOME_MOVIES_ENABLED, true)
    }

    fun writeHomeMoviesEnabled(value: Boolean) {
        prefs.edit()
            .putBoolean(KEY_HOME_MOVIES_ENABLED, value)
            .apply()
    }

    fun readHomeSeriesEnabled(): Boolean {
        return prefs.getBoolean(KEY_HOME_SERIES_ENABLED, true)
    }

    fun writeHomeSeriesEnabled(value: Boolean) {
        prefs.edit()
            .putBoolean(KEY_HOME_SERIES_ENABLED, value)
            .apply()
    }

    fun readHomeMenuLabelsEnabled(): Boolean {
        return prefs.getBoolean(KEY_HOME_MENU_LABELS_ENABLED, true)
    }

    fun writeHomeMenuLabelsEnabled(value: Boolean) {
        prefs.edit()
            .putBoolean(KEY_HOME_MENU_LABELS_ENABLED, value)
            .apply()
    }

    fun readWatchedMarkingMode(): WatchedMarkingMode {
        return WatchedMarkingMode.fromStorageValue(
            prefs.getString(KEY_WATCHED_MARKING_MODE, null),
        )
    }

    fun writeWatchedMarkingMode(value: WatchedMarkingMode) {
        prefs.edit()
            .putString(KEY_WATCHED_MARKING_MODE, value.storageValue)
            .apply()
    }

    fun readTorrServeUsername(): String = readTorrServeCredentials().first
    fun readTorrServePassword(): String = readTorrServeCredentials().second

    fun writeTorrServeCredentials(username: String, password: String): Boolean = synchronized(prefs) {
        runCatching {
            if (!torrServeSecrets.edit().putString(KEY_TORRSERVE_USERNAME, username)
                    .putString(KEY_TORRSERVE_PASSWORD, password).commit()) return false
            prefs.edit().putBoolean(KEY_TORRSERVE_CREDENTIALS_MIGRATED, true)
                .remove(KEY_TORRSERVE_USERNAME).remove(KEY_TORRSERVE_PASSWORD).commit()
        }.getOrDefault(false)
    }

    private fun readTorrServeCredentials(): Pair<String, String> = synchronized(prefs) {
        if (prefs.getBoolean(KEY_TORRSERVE_CREDENTIALS_MIGRATED, false)) {
            return runCatching {
                torrServeSecrets.getString(KEY_TORRSERVE_USERNAME, "").orEmpty() to
                    torrServeSecrets.getString(KEY_TORRSERVE_PASSWORD, "").orEmpty()
            }.getOrDefault("" to "")
        }
        val username = prefs.getString(KEY_TORRSERVE_USERNAME, "").orEmpty()
        val password = prefs.getString(KEY_TORRSERVE_PASSWORD, "").orEmpty()
        if (username.isNotEmpty() || password.isNotEmpty()) writeTorrServeCredentials(username, password)
        username to password
    }

    fun torrServeHeaders(): Map<String, String> {
        val (username, password) = readTorrServeCredentials()
        return if (username.isBlank()) emptyMap() else mapOf("Authorization" to okhttp3.Credentials.basic(username, password))
    }

    fun readTorrServeBaseUrl(): String {
        return prefs.getString(KEY_TORRSERVE_BASE_URL, null)
            ?.takeIf { it.isNotBlank() }
            ?: DEFAULT_TORRSERVE_BASE_URL
    }

    fun writeTorrServeBaseUrl(value: String) {
        prefs.edit()
            .putString(KEY_TORRSERVE_BASE_URL, value)
            .apply()
    }

    fun resetTorrServeBaseUrl() {
        prefs.edit()
            .remove(KEY_TORRSERVE_BASE_URL)
            .apply()
    }

    fun readAutomaticLostFilmMirror(): Boolean = prefs.getBoolean(KEY_LOSTFILM_AUTOMATIC_MIRROR, false)

    fun writeAutomaticLostFilmMirror(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LOSTFILM_AUTOMATIC_MIRROR, enabled).apply()
    }

    fun readLostFilmBaseUrl(): String {
        return runCatching { prefs.getString(KEY_LOSTFILM_BASE_URL, null) }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: DEFAULT_LOSTFILM_BASE_URL
    }

    fun writeLostFilmBaseUrl(value: String) {
        prefs.edit().putString(KEY_LOSTFILM_BASE_URL, value).apply()
    }

    internal fun commitLostFilmBaseUrl(value: String): Boolean = synchronized(prefs) {
        val previous = readLostFilmBaseUrl()
        if (prefs.edit().putString(KEY_LOSTFILM_BASE_URL, value).commit()) return true
        prefs.edit().putString(KEY_LOSTFILM_BASE_URL, previous).apply()
        false
    }

    fun readHomeSelectedFeedMode(): HomeFeedMode {
        return HomeFeedMode.fromStorageValue(
            prefs.getString(KEY_HOME_SELECTED_FEED_MODE, null),
        )
    }

    fun writeHomeSelectedFeedMode(value: HomeFeedMode) {
        prefs.edit()
            .putString(KEY_HOME_SELECTED_FEED_MODE, value.storageValue)
            .apply()
    }

    internal fun readFeedWatchedOwner(): String? = prefs.getString("feed_watched_owner", null)
    internal fun writeFeedWatchedOwner(owner: String) {
        prefs.edit().putString("feed_watched_owner", owner).apply()
    }

    internal fun readCatalogSort(mode: HomeFeedMode): CatalogSort =
        CatalogSort.entries.firstOrNull { it.name == prefs.getString("catalog_sort_${mode.storageValue}", null) }
            ?: CatalogSort.Added

    internal fun writeCatalogSort(mode: HomeFeedMode, sort: CatalogSort) {
        prefs.edit().putString("catalog_sort_${mode.storageValue}", sort.name).apply()
    }

    internal fun readSeriesStatus(): SeriesStatus =
        SeriesStatus.entries.firstOrNull { it.name == prefs.getString("catalog_series_status", null) }
            ?: SeriesStatus.All

    internal fun writeSeriesStatus(status: SeriesStatus) {
        prefs.edit().putString("catalog_series_status", status.name).apply()
    }

    internal fun readReleaseWatchFilter(mode: HomeFeedMode): ReleaseWatchFilter =
        ReleaseWatchFilter.entries.firstOrNull { it.name == prefs.getString("release_filter_${mode.storageValue}", null) }
            ?: ReleaseWatchFilter.All

    internal fun writeReleaseWatchFilter(mode: HomeFeedMode, filter: ReleaseWatchFilter) {
        prefs.edit().putString("release_filter_${mode.storageValue}", filter.name).apply()
    }

    internal fun readFavoriteSeriesNewOnly(): Boolean = prefs.getBoolean("favorite_series_new_only", false)
    internal fun writeFavoriteSeriesNewOnly(enabled: Boolean) {
        prefs.edit().putBoolean("favorite_series_new_only", enabled).apply()
    }

    internal fun readScheduleFavoritesOnly(): Boolean = prefs.getBoolean("schedule_favorites_only", false)
    internal fun writeScheduleFavoritesOnly(enabled: Boolean) {
        prefs.edit().putBoolean("schedule_favorites_only", enabled).apply()
    }

    internal fun settingsBackup(): SettingsBackup = SettingsBackup(
        version = SettingsBackup.VERSION,
        format = SettingsBackup.FORMAT,
        quality = readDefaultQuality().storageValue,
        updateMode = readUpdateCheckMode().storageValue,
        channelMode = readAndroidTvChannelMode().storageValue,
        watchedMode = readWatchedMarkingMode().storageValue,
        favoriteReleasesEnabled = readHomeFavoritesRailEnabled(),
        favoriteSeriesEnabled = readHomeFavoriteSeriesEnabled(),
        moviesEnabled = readHomeMoviesEnabled(),
        seriesEnabled = readHomeSeriesEnabled(),
        menuLabelsEnabled = readHomeMenuLabelsEnabled(),
        torrServeUrl = readTorrServeBaseUrl().withoutUserInfo(),
        lostFilmUrl = readLostFilmBaseUrl().withoutUserInfo(),
    )

    internal fun restoreSettingsBackup(backup: SettingsBackup) {
        val editor = prefs.edit()
            .putString(KEY_DEFAULT_QUALITY, backup.quality)
            .putString(KEY_UPDATE_CHECK_MODE, backup.updateMode)
            .putString(KEY_ANDROID_TV_CHANNEL_MODE, backup.channelMode)
            .putString(KEY_WATCHED_MARKING_MODE, backup.watchedMode)
            .putBoolean(KEY_HOME_FAVORITES_RAIL_ENABLED, backup.favoriteReleasesEnabled)
            .putBoolean(KEY_HOME_FAVORITE_SERIES_ENABLED, backup.favoriteSeriesEnabled)
            .putBoolean(KEY_HOME_MOVIES_ENABLED, backup.moviesEnabled)
            .putBoolean(KEY_HOME_SERIES_ENABLED, backup.seriesEnabled)
            .putBoolean(KEY_HOME_MENU_LABELS_ENABLED, backup.menuLabelsEnabled)
            .putString(KEY_TORRSERVE_BASE_URL, backup.torrServeUrl)
            .putString(KEY_LOSTFILM_BASE_URL, backup.lostFilmUrl)
        if (backup.torrServeUrl != readTorrServeBaseUrl() && readTorrServeCredentials() != ("" to "")) {
            check(writeTorrServeCredentials("", "")) { "Не удалось очистить сохранённые данные TorrServe" }
        }
        editor.apply()
    }

    @Suppress("DEPRECATION")
    private companion object {
        private fun encryptedTorrServeSettings(context: Context, prefsName: String): SharedPreferences {
            val key = MasterKey.Builder(context, "lostfilm_torrserve_key")
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            return EncryptedSharedPreferences.create(
                context, "${prefsName}_torrserve_secure", key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }

        const val KEY_TORRSERVE_USERNAME = "torrserve_username"
        const val KEY_TORRSERVE_PASSWORD = "torrserve_password"
        const val KEY_TORRSERVE_CREDENTIALS_MIGRATED = "torrserve_credentials_migrated"
        const val DEFAULT_PREFS_NAME = "lostfilm_playback_prefs"
        private const val KEY_APP_APPEARANCE = "app_appearance"
        const val KEY_DEFAULT_QUALITY = "default_quality"
        const val KEY_UPDATE_CHECK_MODE = "update_check_mode"
        const val KEY_ANDROID_TV_CHANNEL_MODE = "android_tv_channel_mode"
        const val KEY_ANDROID_TV_CHANNEL_ID = "android_tv_channel_id"
        const val KEY_ANDROID_TV_FAVORITES_CHANNEL_ID = "android_tv_favorites_channel_id"
        const val KEY_HOME_FAVORITES_RAIL_ENABLED = "home_favorites_rail_enabled"
        const val KEY_HOME_FAVORITE_SERIES_ENABLED = "home_favorite_series_enabled"
        const val KEY_HOME_MOVIES_ENABLED = "home_movies_enabled"
        const val KEY_HOME_SERIES_ENABLED = "home_series_enabled"
        const val KEY_HOME_MENU_LABELS_ENABLED = "home_menu_labels_enabled"
        const val KEY_HOME_SELECTED_FEED_MODE = "home_selected_feed_mode"
        const val KEY_WATCHED_MARKING_MODE = "watched_marking_mode"
        const val KEY_TORRSERVE_BASE_URL = "torrserve_base_url"
        const val KEY_LOSTFILM_AUTOMATIC_MIRROR = "lostfilm_automatic_mirror"
        const val KEY_LOSTFILM_BASE_URL = "lostfilm_base_url"
        const val DEFAULT_LOSTFILM_BASE_URL = LostFilmBaseUrl.DEFAULT
        const val DEFAULT_TORRSERVE_BASE_URL = "http://127.0.0.1:8090"
    }
}
