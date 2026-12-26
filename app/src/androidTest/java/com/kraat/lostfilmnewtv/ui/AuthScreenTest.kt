package com.kraat.lostfilmnewtv.ui

import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.input.InputMode
import android.Manifest
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.kraat.lostfilmnewtv.data.auth.AuthRepositoryContract
import com.kraat.lostfilmnewtv.data.model.AuthState
import com.kraat.lostfilmnewtv.ui.auth.AuthScreen
import com.kraat.lostfilmnewtv.ui.auth.AuthViewModel
import com.kraat.lostfilmnewtv.ui.theme.LostFilmTheme
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class AuthScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>(ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    @Before
    fun allowPhoneConnections() {
        if (Build.VERSION.SDK_INT >= 37) {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            instrumentation.uiAutomation.grantRuntimePermission(
                instrumentation.targetContext.packageName,
                Manifest.permission.ACCESS_LOCAL_NETWORK,
            )
        }
    }

    @Test
    fun phoneLoginShowsQrAndTvPasswordAlternative() {
        showAuth()
        composeRule.onNodeWithText("Войти с телефона").performClick()
        composeRule.onNodeWithContentDescription("QR-код для входа в LostFilm").assertIsDisplayed()
        composeRule.onNodeWithText("Войти на телевизоре").performClick()
        composeRule.onNodeWithText("Пароль").assertIsDisplayed()
    }

    @Test
    fun noLanStillOffersTvLogin() {
        showAuth(autoStart = true, available = false)
        composeRule.onNodeWithText("Попробовать ещё раз").assertIsDisplayed()
        composeRule.onNodeWithText("Войти на телевизоре").assertIsDisplayed()
    }

    @Test
    fun autoStartShowsScannableCodeWithoutExtraClick() {
        showAuth(autoStart = true)
        composeRule.onNodeWithContentDescription("QR-код для входа в LostFilm").assertIsDisplayed()
        composeRule.onNodeWithText("Назад").assertIsDisplayed()
    }

    private fun showAuth(autoStart: Boolean = false, available: Boolean = true) {
        val authState = MutableStateFlow(AuthState())
        val authRepository = object : AuthRepositoryContract {
            override suspend fun getAuthState() = authState.value
            override fun observeAuthState() = authState
            override suspend fun logout() = Unit
            override suspend fun startPhoneLogin(): String {
                if (!available) throw IOException("Disconnected")
                return "http://192.168.10.2:8765/#t=test"
            }
        }
        val viewModel = AuthViewModel(authRepository, Dispatchers.Main.immediate)
        composeRule.setContent {
            LostFilmTheme {
                AuthScreen(viewModel, autoStart, onAuthComplete = {}, onNavigateBack = {})
            }
        }
    }
}
