package com.kraat.lostfilmnewtv.playback

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.kraat.lostfilmnewtv.tvchannel.AndroidTvChannelMode
import com.kraat.lostfilmnewtv.ui.home.HomeFeedMode
import com.kraat.lostfilmnewtv.updates.UpdateCheckMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PlaybackPreferencesStoreTest {
    @Test
    fun failedSecureCommitDoesNotRemoveLegacyCredentialsOrReportSuccess() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "torrserve-failed-migration"
        val legacy = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        legacy.edit().clear().putString("torrserve_username", "viewer")
            .putString("torrserve_password", "old").commit()
        val backing = context.getSharedPreferences("$name-secure", Context.MODE_PRIVATE)
        val unavailable = object : SharedPreferences by backing {
            override fun edit() = object : SharedPreferences.Editor by backing.edit() {
                override fun commit() = false
            }
        }
        val store = PlaybackPreferencesStore(context, name) { unavailable }

        assertEquals(false, store.writeTorrServeCredentials("other", "new"))
        assertEquals("viewer", legacy.getString("torrserve_username", null))
        assertEquals("old", legacy.getString("torrserve_password", null))
        assertEquals("old", store.readTorrServePassword())
    }

    @Test
    fun protectedTorrServeKeepsCredentialsAcrossRestartAndProducesBasicHeader() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "torrserve-basic-auth"
        context.deleteSharedPreferences(name)
        val store = testPreferencesWithSecureStorage(context, name)
        assertEquals(emptyMap<String, String>(), store.torrServeHeaders())
        store.writeTorrServeCredentials("viewer", "test-password")
        assertEquals(mapOf("Authorization" to okhttp3.Credentials.basic("viewer", "test-password")), testPreferencesWithSecureStorage(context, name).torrServeHeaders())
        assertEquals("https://example.com/torrserve", com.kraat.lostfilmnewtv.ui.settings.normalizeTorrServeBaseUrl("https://example.com/torrserve/"))
    }

    @Test
    fun migratesLegacyTorrServeCredentialsOutOfOrdinaryPreferences() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "torrserve-legacy-migration"
        val legacy = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        legacy.edit().clear().putString("torrserve_username", "viewer")
            .putString("torrserve_password", "old-password").commit()
        val upgraded = testPreferencesWithSecureStorage(context, name)
        assertEquals("old-password", upgraded.readTorrServePassword())
        assertEquals(false, legacy.contains("torrserve_password"))
        assertEquals("viewer", testPreferencesWithSecureStorage(context, name).readTorrServeUsername())
    }

    @Test
    fun readDefaultQuality_returns1080_whenNothingWasSaved() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "playback-store-default"
        context.deleteSharedPreferences(prefsName)
        val store = PlaybackPreferencesStore(context, prefsName = prefsName)

        assertEquals(PlaybackQualityPreference.Q1080, store.readDefaultQuality())
    }

    @Test
    fun writeDefaultQuality_persistsSelectedValue() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "playback-store-write"
        context.deleteSharedPreferences(prefsName)
        val store = PlaybackPreferencesStore(context, prefsName = prefsName)

        store.writeDefaultQuality(PlaybackQualityPreference.Q720)

        assertEquals(PlaybackQualityPreference.Q720, store.readDefaultQuality())
    }

    @Test
    fun readUpdateCheckMode_returnsQuietCheck_whenNothingWasSaved() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "playback-store-update-default"
        context.deleteSharedPreferences(prefsName)
        val store = PlaybackPreferencesStore(context, prefsName = prefsName)

        assertEquals(UpdateCheckMode.QUIET_CHECK, store.readUpdateCheckMode())
    }

    @Test
    fun writeUpdateCheckMode_persistsQuietCheck() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "playback-store-update-write"
        context.deleteSharedPreferences(prefsName)
        val store = PlaybackPreferencesStore(context, prefsName = prefsName)

        store.writeUpdateCheckMode(UpdateCheckMode.QUIET_CHECK)

        assertEquals(UpdateCheckMode.QUIET_CHECK, store.readUpdateCheckMode())
    }

    @Test
    fun writeDefaultQualityAndUpdateCheckMode_persistTogetherInSamePrefsFile() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "playback-store-combined"
        context.deleteSharedPreferences(prefsName)

        val store = PlaybackPreferencesStore(context, prefsName = prefsName)
        store.writeDefaultQuality(PlaybackQualityPreference.Q720)
        store.writeUpdateCheckMode(UpdateCheckMode.QUIET_CHECK)

        val recreatedStore = PlaybackPreferencesStore(context, prefsName = prefsName)

        assertEquals(PlaybackQualityPreference.Q720, recreatedStore.readDefaultQuality())
        assertEquals(UpdateCheckMode.QUIET_CHECK, recreatedStore.readUpdateCheckMode())
    }

    @Test
    fun readAndroidTvChannelMode_returnsAllNew_whenNothingWasSaved() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "playback-store-tv-channel-default"
        context.deleteSharedPreferences(prefsName)
        val store = PlaybackPreferencesStore(context, prefsName = prefsName)

        assertEquals(AndroidTvChannelMode.ALL_NEW, store.readAndroidTvChannelMode())
    }

    @Test
    fun readAndroidTvChannelId_returnsNull_whenNothingWasSaved() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "playback-store-tv-channel-id-default"
        context.deleteSharedPreferences(prefsName)
        val store = PlaybackPreferencesStore(context, prefsName = prefsName)

        assertNull(store.readAndroidTvChannelId())
    }

    @Test
    fun writeAndroidTvChannelModeAndChannelId_persistTogether() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "playback-store-tv-channel-write"
        context.deleteSharedPreferences(prefsName)
        val store = PlaybackPreferencesStore(context, prefsName = prefsName)

        store.writeAndroidTvChannelMode(AndroidTvChannelMode.UNWATCHED)
        store.writeAndroidTvChannelId(42L)

        val recreatedStore = PlaybackPreferencesStore(context, prefsName = prefsName)

        assertEquals(AndroidTvChannelMode.UNWATCHED, recreatedStore.readAndroidTvChannelMode())
        assertEquals(42L, recreatedStore.readAndroidTvChannelId())
    }

    @Test
    fun clearAndroidTvChannelId_removesOnlyStoredChannelId() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "playback-store-tv-channel-clear"
        context.deleteSharedPreferences(prefsName)
        val store = PlaybackPreferencesStore(context, prefsName = prefsName)

        store.writeAndroidTvChannelMode(AndroidTvChannelMode.DISABLED)
        store.writeAndroidTvChannelId(99L)

        store.clearAndroidTvChannelId()

        assertEquals(AndroidTvChannelMode.DISABLED, store.readAndroidTvChannelMode())
        assertNull(store.readAndroidTvChannelId())
    }

    @Test
    fun readAndroidTvFavoritesChannelId_returnsNull_whenNothingWasSaved() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "playback-store-tv-favorites-channel-id-default"
        context.deleteSharedPreferences(prefsName)
        val store = PlaybackPreferencesStore(context, prefsName = prefsName)

        assertNull(store.readAndroidTvFavoritesChannelId())
    }

    @Test
    fun writeAndClearAndroidTvFavoritesChannelId_persistIndependently() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "playback-store-tv-favorites-channel-id-write"
        context.deleteSharedPreferences(prefsName)
        val store = PlaybackPreferencesStore(context, prefsName = prefsName)

        store.writeAndroidTvChannelId(42L)
        store.writeAndroidTvFavoritesChannelId(77L)
        assertEquals(42L, store.readAndroidTvChannelId())
        assertEquals(77L, store.readAndroidTvFavoritesChannelId())

        store.clearAndroidTvFavoritesChannelId()

        assertEquals(42L, store.readAndroidTvChannelId())
        assertNull(store.readAndroidTvFavoritesChannelId())
    }

    @Test
    fun readHomeFavoritesRailEnabled_returnsTrue_whenNothingWasSaved() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "playback-store-home-favorites-default"
        context.deleteSharedPreferences(prefsName)
        val store = PlaybackPreferencesStore(context, prefsName = prefsName)

        assertEquals(true, store.readHomeFavoritesRailEnabled())
    }

    @Test
    fun writeHomeFavoritesRailEnabled_persistsSelectedValue() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "playback-store-home-favorites-write"
        context.deleteSharedPreferences(prefsName)
        val store = PlaybackPreferencesStore(context, prefsName = prefsName)

        store.writeHomeFavoritesRailEnabled(true)

        assertEquals(true, store.readHomeFavoritesRailEnabled())
    }

    @Test
    fun homeModeVisibilityPreferences_defaultToVisible_andPersistSelectedValues() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "playback-store-home-mode-visibility"
        context.deleteSharedPreferences(prefsName)
        val store = PlaybackPreferencesStore(context, prefsName = prefsName)

        assertEquals(true, store.readHomeFavoriteSeriesEnabled())
        assertEquals(!com.kraat.lostfilmnewtv.SERIES_ONLY, store.readHomeMoviesEnabled())
        assertEquals(true, store.readHomeSeriesEnabled())

        store.writeHomeFavoriteSeriesEnabled(false)
        store.writeHomeMoviesEnabled(false)
        store.writeHomeSeriesEnabled(false)

        assertEquals(false, store.readHomeFavoriteSeriesEnabled())
        assertEquals(false, store.readHomeMoviesEnabled())
        assertEquals(false, store.readHomeSeriesEnabled())
    }

    @Test
    fun readHomeSelectedFeedMode_returnsAllNew_whenNothingWasSaved() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "playback-store-home-feed-mode-default"
        context.deleteSharedPreferences(prefsName)
        val store = PlaybackPreferencesStore(context, prefsName = prefsName)

        assertEquals(HomeFeedMode.AllNew, store.readHomeSelectedFeedMode())
    }

    @Test
    fun writeHomeSelectedFeedMode_persistsFavorites() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "playback-store-home-feed-mode-write"
        context.deleteSharedPreferences(prefsName)
        val store = PlaybackPreferencesStore(context, prefsName = prefsName)

        store.writeHomeSelectedFeedMode(HomeFeedMode.Favorites)

        assertEquals(HomeFeedMode.Favorites, store.readHomeSelectedFeedMode())
    }

    @Test
    fun readHomeSelectedFeedMode_fallsBackToAllNew_whenStoredValueIsUnknown() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "playback-store-home-feed-mode-unknown"
        context.deleteSharedPreferences(prefsName)
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .edit()
            .putString("home_selected_feed_mode", "unexpected")
            .apply()
        val store = PlaybackPreferencesStore(context, prefsName = prefsName)

        assertEquals(HomeFeedMode.AllNew, store.readHomeSelectedFeedMode())
    }
}

internal fun testPreferencesWithSecureStorage(context: Context, name: String = "lostfilm_playback_prefs") =
    PlaybackPreferencesStore(context, name) { context.getSharedPreferences("${name}_fake_secure", Context.MODE_PRIVATE) }
