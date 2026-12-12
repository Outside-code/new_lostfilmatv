package com.kraat.lostfilmnewtv.playback

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TorrServeCredentialMigrationTest {
    @Test
    fun upgradeMovesLegacyPasswordToEncryptedPreferences() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val namespace = "torrserve-migration-test"
        val secureNamespace = "${namespace}_torrserve_secure"
        context.deleteSharedPreferences(namespace)
        context.deleteSharedPreferences(secureNamespace)
        try {
            val legacy = context.getSharedPreferences(namespace, Context.MODE_PRIVATE)
            assertTrue(legacy.edit().putString("torrserve_username", "test-user")
                .putString("torrserve_password", "test-password").commit())

            val upgraded = PlaybackPreferencesStore(context, namespace)
            assertEquals("test-password", upgraded.readTorrServePassword())
            assertFalse(legacy.contains("torrserve_password"))
            assertEquals("test-user", PlaybackPreferencesStore(context, namespace).readTorrServeUsername())
            val encryptedEntries = context.getSharedPreferences(secureNamespace, Context.MODE_PRIVATE).all
            assertFalse(encryptedEntries.containsKey("torrserve_password"))
            assertFalse(encryptedEntries.containsValue("test-password"))
        } finally {
            context.deleteSharedPreferences(namespace)
            context.deleteSharedPreferences(secureNamespace)
        }
    }
}
