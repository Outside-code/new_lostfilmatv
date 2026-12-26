package com.kraat.lostfilmnewtv

import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import com.kraat.lostfilmnewtv.ui.home.HomeFeedMode
import com.kraat.lostfilmnewtv.ui.components.warmFirstPosters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.kraat.lostfilmnewtv.ui.home.HomeViewModel
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.kraat.lostfilmnewtv.ui.components.DescriptionTranslator
import com.kraat.lostfilmnewtv.ui.components.LocalDescriptionTranslator
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.kraat.lostfilmnewtv.navigation.AppLaunchTarget
import com.kraat.lostfilmnewtv.navigation.AppNavGraph
import com.kraat.lostfilmnewtv.playback.PlaybackPreferencesStore
import com.kraat.lostfilmnewtv.tvchannel.HomeChannelBackgroundScheduler
import com.kraat.lostfilmnewtv.updates.AppUpdateBackgroundScheduler
import com.kraat.lostfilmnewtv.ui.theme.LostFilmTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var playbackPreferencesStore: PlaybackPreferencesStore
    @Inject lateinit var descriptionTranslator: DescriptionTranslator
    @Inject lateinit var homeChannelBackgroundScheduler: dagger.Lazy<HomeChannelBackgroundScheduler>
    @Inject lateinit var appUpdateBackgroundScheduler: dagger.Lazy<AppUpdateBackgroundScheduler>

    private val home: HomeViewModel by viewModels()
    private var hasResumedOnce = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hideLauncherBars()
        val initialDetailsUrl = AppLaunchTarget.parseDetailsUrl(intent)
        val backupUri = AppLaunchTarget.parseSettingsBackupUri(intent)
        // Start the same feed the UI observes while Compose builds the navigation graph.
        if (savedInstanceState == null && initialDetailsUrl == null && backupUri == null) {
            val startedAt = System.currentTimeMillis()
            home.onStart()
            val state = home.uiState
            lifecycleScope.launch(Dispatchers.IO) {
                val page = state.first { !it.isInitialLoading || it.selectedMode != HomeFeedMode.AllNew }
                if (page.selectedMode == HomeFeedMode.AllNew && page.items.isNotEmpty()) {
                    warmFirstPosters(applicationContext, page.items, startedAt)
                }
            }
        }
        setContent {
            var appearance by remember { mutableStateOf(playbackPreferencesStore.readAppearance()) }
            CompositionLocalProvider(LocalDescriptionTranslator provides descriptionTranslator) {
                LostFilmTheme(appearance, onAppearanceSelected = { selected ->
                    playbackPreferencesStore.writeAppearance(selected)
                    appearance = selected
                }) {
                    LostFilmApp(initialDetailsUrl = initialDetailsUrl, backupUri = backupUri)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (hasResumedOnce) {
            homeChannelBackgroundScheduler.get().requestImmediateRefresh()
            appUpdateBackgroundScheduler.get().requestImmediateRefresh()
        } else {
            hasResumedOnce = true
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideLauncherBars()
    }

    private fun hideLauncherBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        run {
            window.decorView.systemUiVisibility = FULLSCREEN_FLAGS
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private companion object {
        @Suppress("DEPRECATION")
        const val FULLSCREEN_FLAGS =
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }
}

@Composable
fun LostFilmApp(initialDetailsUrl: String? = null, backupUri: Uri? = null) {
    AppNavGraph(initialDetailsUrl = initialDetailsUrl, backupUri = backupUri)
}
