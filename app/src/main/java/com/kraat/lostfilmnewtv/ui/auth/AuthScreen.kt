package com.kraat.lostfilmnewtv.ui.auth

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.kraat.lostfilmnewtv.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kraat.lostfilmnewtv.data.auth.PhoneLoginServer
import com.kraat.lostfilmnewtv.ui.theme.*
import com.kraat.lostfilmnewtv.ui.hasLocalNetworkAccess
import com.kraat.lostfilmnewtv.ui.rememberLocalNetworkAccess
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun AuthScreen(
    viewModel: AuthViewModel,
    autoStart: Boolean = true,
    onAuthComplete: () -> Unit,
    onNavigateBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val requestNetworkAccess = rememberLocalNetworkAccess()
    val scope = rememberCoroutineScope()
    var accessDenied by remember { mutableStateOf(false) }
    fun withPhoneAccess(onGranted: () -> Unit) {
        scope.launch {
            accessDenied = !requestNetworkAccess(null)
            if (!accessDenied) onGranted()
        }
    }
    val leave = { onNavigateBack() }
    BackHandler(onBack = leave)
    DisposableEffect(viewModel) {
        onDispose { viewModel.leaveAuthScreen() }
    }
    LaunchedEffect(autoStart) {
        if (autoStart && state is AuthUiState.Idle && context.hasLocalNetworkAccess()) {
            viewModel.startPhoneLoginLan()
        }
    }
    LaunchedEffect(state) {
        if (state is AuthUiState.Authenticated) onAuthComplete()
    }

    Row(
        Modifier.fillMaxSize()
            .background(Brush.horizontalGradient(listOf(BackgroundPrimary, BackgroundSurface)))
            .padding(horizontal = 48.dp, vertical = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Image(
                painter = painterResource(R.drawable.lostfilm_wordmark),
                contentDescription = "Lost Film",
                contentScale = ContentScale.Crop,
                modifier = Modifier.width(240.dp).height(52.dp),
            )
            Text("Вход в LostFilm", color = TextPrimary, fontSize = 34.sp,
                lineHeight = 40.sp, fontWeight = FontWeight.Bold)
            Text(
                text = "Подключите телефон к той же домашней сети, что и телевизор. " +
                    "Отсканируйте QR-код и войдите в аккаунт LostFilm.",
                color = HomeTextSecondary,
                fontSize = 17.sp,
                lineHeight = 25.sp,
            )
        }
        Column(
            Modifier.width(304.dp).verticalScroll(rememberScrollState())
                .background(HomePanelSurfaceStrong, RoundedCornerShape(14.dp))
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (accessDenied && state !is AuthUiState.EnterCredentials) {
                Text(
                    "Для входа с телефона разрешите доступ к устройствам поблизости в настройках приложения.",
                    color = HomeTextSecondary, lineHeight = 22.sp,
                )
            }
            when (val current = state) {
                is AuthUiState.WaitingForPhoneLan -> {
                    PhoneLoginCode(current.url)
                    AuthAction("Войти на телевизоре", null, viewModel::startCredentialsLogin)
                    AuthAction("Назад", state::class, leave)
                }
                is AuthUiState.EnterCredentials -> CredentialsForm(current, viewModel, leave)
                AuthUiState.CreatingCode -> {
                    CircularProgressIndicator(color = HomeAccentGold)
                    Text("Создаём QR-код…", color = TextPrimary)
                    AuthAction("Назад", state::class, leave)
                }
                AuthUiState.Authenticated -> Text("Вход выполнен", color = HomeAccentGold)
                AuthUiState.Idle -> {
                    AuthAction("Войти с телефона", state::class) { withPhoneAccess(viewModel::startPhoneLoginLan) }
                    AuthAction("Войти на телевизоре", null, viewModel::startCredentialsLogin)
                    AuthAction("Назад", null, leave)
                }
                is AuthUiState.Expired, is AuthUiState.RecoverableError -> {
                    val message = when (current) {
                        is AuthUiState.Expired -> current.messageRes
                        is AuthUiState.RecoverableError -> current.messageRes
                    }
                    Text(stringResource(message), color = HomeTextSecondary, lineHeight = 22.sp)
                    AuthAction("Попробовать ещё раз", state::class) { withPhoneAccess(viewModel::retryAuth) }
                    AuthAction("Войти на телевизоре", null, viewModel::startCredentialsLogin)
                    AuthAction("Назад", null, leave)
                }
            }
        }
    }
}

@Composable
private fun PhoneLoginCode(url: String) {
    val bitmap = remember(url) { QrCodeGenerator.generateImageBitmap(url, 768) }
    var secondsLeft by remember(url) { mutableIntStateOf((PhoneLoginServer.LOGIN_TTL_MS / 1000).toInt()) }
    LaunchedEffect(url) {
        while (secondsLeft > 0) {
            delay(1000)
            secondsLeft--
        }
    }
    Image(
        bitmap, "QR-код для входа в LostFilm",
        Modifier.size(208.dp).background(Color.White, RoundedCornerShape(12.dp)).padding(6.dp),
    )
    Text(
        "Код действует ещё ${secondsLeft / 60}:${(secondsLeft % 60).toString().padStart(2, '0')}",
        color = HomeTextSecondary,
        fontSize = 13.sp,
    )
}

@Composable
private fun CredentialsForm(
    state: AuthUiState.EnterCredentials,
    viewModel: AuthViewModel,
    onBack: () -> Unit,
) {
    var email by remember { mutableStateOf("") }
    val password = remember { TextFieldState() }
    var captcha by remember(state.captchaImage) { mutableStateOf("") }
    val emailFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { emailFocus.requestFocus() }
    OutlinedTextField(
        value = email,
        onValueChange = { email = it },
        label = { Text("E-mail") },
        singleLine = true,
        enabled = !state.submitting,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        modifier = Modifier.fillMaxWidth().focusRequester(emailFocus),
    )
    OutlinedSecureTextField(
        state = password,
        label = { Text("Пароль") },
        enabled = !state.submitting,
        textObfuscationMode = TextObfuscationMode.Hidden,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
    val bytes = state.captchaImage
    if (bytes != null) {
        val image = remember(bytes) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
        image?.let { Image(it, "Код с картинки", Modifier.height(54.dp)) }
        OutlinedTextField(
            value = captcha,
            onValueChange = { captcha = it },
            label = { Text("Код с картинки") },
            singleLine = true,
            enabled = !state.submitting,
            modifier = Modifier.fillMaxWidth(),
        )
        TextButton(onClick = viewModel::refreshCaptcha) { Text("Обновить картинку") }
    }
    state.messageRes?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
    Button(
        onClick = { viewModel.submitCredentials(email, password.text.toString(), captcha) },
        enabled = !state.submitting,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(if (state.submitting) "Входим…" else "Войти")
    }
    AuthAction("Назад", null, onBack)
}

@Composable
private fun AuthAction(label: String, focusKey: Any?, onClick: () -> Unit) {
    val requester = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(focusKey) { if (focusKey != null) requester.requestFocus() }
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
            .focusRequester(requester).onFocusChanged { focused = it.isFocused },
        shape = RoundedCornerShape(12.dp),
        border = androidx.compose.foundation.BorderStroke(
            if (focused) 2.dp else 1.dp, if (focused) FocusBorder else HomePanelBorder),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (focused) FocusBackground else Color.Transparent,
            contentColor = TextPrimary,
        ),
    ) { Text(label) }
}
