package com.kraat.lostfilmnewtv.ui.settings

import androidx.core.net.toUri
import com.kraat.lostfilmnewtv.SERIES_ONLY
import com.kraat.lostfilmnewtv.ui.theme.titleFont
import com.kraat.lostfilmnewtv.data.parser.LostFilmBaseUrl
import androidx.activity.compose.BackHandler
import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.kraat.lostfilmnewtv.BuildConfig
import com.kraat.lostfilmnewtv.ui.home.requestFocusWhenReady
import com.kraat.lostfilmnewtv.playback.PlaybackQualityPreference
import com.kraat.lostfilmnewtv.playback.WatchedMarkingMode
import com.kraat.lostfilmnewtv.tvchannel.AndroidTvChannelMode
import com.kraat.lostfilmnewtv.ui.theme.BackgroundPrimary
import com.kraat.lostfilmnewtv.ui.theme.LocalAppearance
import com.kraat.lostfilmnewtv.ui.theme.LostFilmAppearance
import com.kraat.lostfilmnewtv.ui.theme.TextPrimary
import com.kraat.lostfilmnewtv.updates.UpdateCheckMode
import kotlinx.coroutines.launch

private val serverMirrorTargets = LostFilmBaseUrl.MIRRORS.map { SettingsFocusTarget.LostFilmMirror(it) }

@Composable
fun SettingsScreen(
    currentSection: SettingsSection = SettingsSection.PLAYBACK,
    onSectionSelected: (SettingsSection) -> Unit = {},
    onSectionBack: () -> Unit = {},
    onNavigateBack: () -> Unit = {},
    selectedQuality: PlaybackQualityPreference,
    onQualitySelected: (PlaybackQualityPreference) -> Unit,
    selectedUpdateMode: UpdateCheckMode,
    selectedChannelMode: AndroidTvChannelMode,
    isHomeFavoritesRailEnabled: Boolean = false,
    isHomeFavoriteSeriesEnabled: Boolean = true,
    isHomeMoviesEnabled: Boolean = true,
    isHomeSeriesEnabled: Boolean = true,
    isHomeMenuLabelsEnabled: Boolean = true,
    selectedWatchedMarkingMode: WatchedMarkingMode = WatchedMarkingMode.AUTO,
    onWatchedMarkingModeSelected: (WatchedMarkingMode) -> Unit = {},
    torrServeBaseUrl: String = "",
    torrServeUsername: String = "",
    torrServePassword: String = "",
    onTorrServeUsernameChanged: (String) -> Unit = {},
    onTorrServePasswordChanged: (String) -> Unit = {},
    torrServeStatusText: String? = null,
    isCheckingTorrServe: Boolean = false,
    onTorrServeBaseUrlChanged: (String) -> Unit = {},
    onSaveTorrServeClick: () -> Unit = {},
    onResetTorrServeClick: () -> Unit = {},
    onCheckTorrServeClick: () -> Unit = {},
    lostFilmHost: String = "",
    activeLostFilmHost: String = lostFilmHost,
    automaticMirror: Boolean = false,
    onAutomaticMirrorChanged: (Boolean) -> Unit = {},
    lostFilmHostStatusText: String? = null,
    onLostFilmMirrorSelected: (String) -> Unit = {},
    isAuthenticated: Boolean = false,
    onAuthClick: () -> Unit = {},
    installedVersionText: String,
    latestVersionText: String?,
    statusText: String?,
    isCheckingForUpdates: Boolean,
    isDownloadingUpdate: Boolean = false,
    installDownloadProgress: Int? = null,
    installUrl: String?,
    onUpdateModeSelected: (UpdateCheckMode) -> Unit,
    onChannelModeSelected: (AndroidTvChannelMode) -> Unit,
    onHomeFavoritesRailVisibilitySelected: (Boolean) -> Unit = {},
    onHomeFavoriteSeriesVisibilitySelected: (Boolean) -> Unit = {},
    onHomeMoviesVisibilitySelected: (Boolean) -> Unit = {},
    onHomeSeriesVisibilitySelected: (Boolean) -> Unit = {},
    onHomeMenuLabelsVisibilitySelected: (Boolean) -> Unit = {},
    onCheckForUpdatesClick: () -> Unit,
    onInstallUpdateClick: () -> Unit,
    isBackupBusy: Boolean = false,
    backupStatusText: String? = null,
    onSaveBackup: () -> Unit = {},
    onRestoreBackup: () -> Unit = {},
    onRestoreAutomaticBackup: () -> Unit = {},
    isClearingCache: Boolean = false,
    cacheStatusText: String? = null,
    onClearCache: () -> Unit = {},
) {
    val appearance = LocalAppearance.current
    val appearanceScrollScope = rememberCoroutineScope()
    val appearanceTargets = remember { LostFilmAppearance.entries.map { SettingsFocusTarget.Appearance(it) } }
    val visibleSections = SettingsSection.entries
    var selectedSectionName by rememberSaveable { mutableStateOf(currentSection.name) }
    LaunchedEffect(currentSection, visibleSections) {
        selectedSectionName = currentSection.takeIf { it in visibleSections }?.name ?: SettingsSection.PLAYBACK.name
    }
    val selectedSection = SettingsSection.fromName(selectedSectionName).takeIf { it in visibleSections }
        ?: SettingsSection.PLAYBACK
    val qualityOptions = remember { listOf(PlaybackQualityPreference.Q1080, PlaybackQualityPreference.Q720, PlaybackQualityPreference.Q480) }
    val updateModes = remember { listOf(UpdateCheckMode.QUIET_CHECK, UpdateCheckMode.MANUAL) }
    val channelModes = remember { listOf(AndroidTvChannelMode.ALL_NEW, AndroidTvChannelMode.UNWATCHED, AndroidTvChannelMode.DISABLED) }
    val contentScrollState = remember(selectedSection) { androidx.compose.foundation.ScrollState(0) }
    val railRequesters = remember(visibleSections) {
        visibleSections.associateWith { FocusRequester() }
    }
    val torrServeUsernameRequester = remember { FocusRequester() }
    val torrServePasswordRequester = remember { FocusRequester() }
    val contentRequesters = remember {
        buildMap {
            appearanceTargets.forEach { put(it.toTag(), FocusRequester()) }
            qualityOptions.forEach { put(it.buttonTag(), FocusRequester()) }
            updateModes.forEach { put(it.buttonTag(), FocusRequester()) }
            channelModes.forEach { put(it.buttonTag(), FocusRequester()) }
            put(SettingsFocusTarget.WatchedMarkingToggle.toTag(), FocusRequester())
            put(SettingsFocusTarget.HomeFavoriteSeriesToggle.toTag(), FocusRequester())
            put(SettingsFocusTarget.HomeMoviesToggle.toTag(), FocusRequester())
            put(SettingsFocusTarget.HomeSeriesToggle.toTag(), FocusRequester())
            put(SettingsFocusTarget.HomeMenuLabelsToggle.toTag(), FocusRequester())
            put(SettingsFocusTarget.TorrServeBaseUrl.toTag(), FocusRequester())
            put(SettingsFocusTarget.TorrServeSave.toTag(), FocusRequester())
            put(SettingsFocusTarget.TorrServeCheck.toTag(), FocusRequester())
            put(SettingsFocusTarget.TorrServeReset.toTag(), FocusRequester())
            put(SettingsFocusTarget.AutomaticMirror.toTag(), FocusRequester())
            serverMirrorTargets.forEach { put(it.toTag(), FocusRequester()) }
            put(SettingsFocusTarget.CheckForUpdates.toTag(), FocusRequester())
            put(SettingsFocusTarget.InstallUpdate.toTag(), FocusRequester())
            put(SettingsFocusTarget.AccountAuth.toTag(), FocusRequester())
            put(SettingsFocusTarget.SaveBackup.toTag(), FocusRequester())
            put(SettingsFocusTarget.RestoreBackup.toTag(), FocusRequester())
            put(SettingsFocusTarget.RestoreAutomaticBackup.toTag(), FocusRequester())
            put(SettingsFocusTarget.ClearCache.toTag(), FocusRequester())
            put(SettingsFocusTarget.AboutGitHubLink.toTag(), FocusRequester())
        }
    }
    var contentHasFocus by remember { mutableStateOf(false) }
    var rememberedActionBySection by remember {
        mutableStateOf(
            mapOf(
                SettingsSection.PLAYBACK.name to SettingsFocusTarget.PlaybackQuality(selectedQuality),
                SettingsSection.HOME_SCREEN.name to SettingsFocusTarget.HomeFavoriteSeriesToggle,
                SettingsSection.CHANNEL.name to SettingsFocusTarget.ChannelMode(selectedChannelMode),
                SettingsSection.TORRSERVE.name to SettingsFocusTarget.TorrServeBaseUrl,
                SettingsSection.SERVER.name to SettingsFocusTarget.LostFilmMirror(LostFilmBaseUrl.TODAY),
                SettingsSection.UPDATES.name to SettingsFocusTarget.UpdateChannel(selectedUpdateMode),
                SettingsSection.ACCOUNT.name to SettingsFocusTarget.AccountAuth,
            ),
        )
    }

    LaunchedEffect(Unit) {
        requestFocusWhenReady(railRequesters.getValue(selectedSection))
    }
    BackHandler {
        if (contentHasFocus) {
            railRequesters.getValue(selectedSection).requestFocus()
            contentHasFocus = false
        } else {
            onNavigateBack()
        }
    }

    val qualitySummary = selectedQuality.shortLabel()
    val watchedSummary = if (selectedWatchedMarkingMode == WatchedMarkingMode.AUTO) "Авто" else "Выкл"
    val playbackSummary = "$qualitySummary · отметка $watchedSummary"
    val updateSummary = updateSummary(
        selectedUpdateMode = selectedUpdateMode,
        statusText = statusText,
        isCheckingForUpdates = isCheckingForUpdates,
        isDownloadingUpdate = isDownloadingUpdate,
        installDownloadProgress = installDownloadProgress,
        installUrl = installUrl,
    )
    val channelSummary = selectedChannelMode.shortLabel()
    val homeScreenSummary = listOfNotNull(
        "Избранное ${if (isHomeFavoriteSeriesEnabled) "вкл" else "выкл"}",
        if (SERIES_ONLY) null else "фильмы ${if (isHomeMoviesEnabled) "вкл" else "выкл"}",
        "сериалы ${if (isHomeSeriesEnabled) "вкл" else "выкл"}",
        "подписи ${if (isHomeMenuLabelsEnabled) "вкл" else "выкл"}",
    ).joinToString(" · ")
    val torrServeSummary = when {
        isCheckingTorrServe -> "Проверяем..."
        !torrServeStatusText.isNullOrBlank() -> torrServeStatusText
        else -> torrServeBaseUrl.ifBlank { "По умолчанию" }
    }
    val serverSummary = lostFilmHostStatusText?.takeIf { it.isNotBlank() }
        ?: activeLostFilmHost.ifBlank { "По умолчанию" }
    val accountSummary = if (isAuthenticated) "Вход выполнен" else "Без входа"
    val aboutSummary = BuildConfig.VERSION_NAME

    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides SettingsBringIntoView,
    ) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BackgroundPrimary)
            .padding(horizontal = 48.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text(
            text = "Настройки",
            fontFamily = titleFont,
            color = TextPrimary,
            fontSize = 34.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            SettingsSectionRail(
                selectedSection = selectedSection,
                playbackSummary = playbackSummary,
                updateSummary = updateSummary,
                channelSummary = channelSummary,
                homeScreenSummary = homeScreenSummary,
                torrServeSummary = torrServeSummary,
                serverSummary = serverSummary,
                accountSummary = accountSummary,
                aboutSummary = aboutSummary,
                sections = visibleSections,
                onSectionSelected = {
                    selectedSectionName = it.name
                    onSectionSelected(it)
                },
                focusRequesterForSection = { railRequesters.getValue(it) },
                contentRequesterForSection = { section ->
                    targetContentTag(
                        section = section,
                        selectedQuality = selectedQuality,
                        selectedUpdateMode = selectedUpdateMode,
                        selectedChannelMode = selectedChannelMode,
                        installUrl = installUrl,
                        rememberedActionBySection = rememberedActionBySection,
                    )?.let { contentRequesters.getValue(it.toTag()) } ?: railRequesters.getValue(section)
                },
                modifier = Modifier
                    .width(232.dp)
                    .fillMaxHeight(),
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .onFocusChanged { contentHasFocus = it.hasFocus }
                    .focusGroup()
                    .padding(bottom = 8.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(contentScrollState),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    when (selectedSection) {
                        SettingsSection.PLAYBACK -> {
                            SettingsOptionsSection {
                                SettingsOverviewCard(
                                    title = "Воспроизведение",
                                    subtitle = "Качество для запуска торрента и автоматическая отметка просмотренного.",
                                ) {
                                    SettingsOverviewValue(text = "Качество: ${selectedQuality.shortLabel()}")
                                    SettingsOverviewValue(text = "Отметка просмотренного: $watchedSummary")
                                }
                                Column(modifier = Modifier.focusGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    qualityOptions.forEachIndexed { index, quality ->
                                        SettingsRowButton(
                                            title = quality.shortLabel(),
                                            description = quality.description(),
                                            value = if (quality == selectedQuality) "Выбрано" else "Выбрать",
                                            onClick = {
                                                onQualitySelected(quality)
                                                contentRequesters.getValue(quality.buttonTag()).requestFocus()
                                            },
                                            isSelected = quality == selectedQuality,
                                            tag = quality.buttonTag(),
                                            onFocused = {
                                                rememberedActionBySection = rememberedActionBySection + (
                                                    SettingsSection.PLAYBACK.name to SettingsFocusTarget.PlaybackQuality(quality)
                                                )
                                            },
                                            modifier = Modifier
                                                .focusRequester(contentRequesters.getValue(quality.buttonTag()))
                                                .focusProperties {
                                                    left = railRequesters.getValue(SettingsSection.PLAYBACK)
                                                    up = if (index > 0) {
                                                        contentRequesters.getValue(qualityOptions[index - 1].buttonTag())
                                                    } else {
                                                        railRequesters.getValue(SettingsSection.PLAYBACK)
                                                    }
                                                    down = if (index < qualityOptions.lastIndex) {
                                                        contentRequesters.getValue(qualityOptions[index + 1].buttonTag())
                                                    } else {
                                                        contentRequesters.getValue(SettingsFocusTarget.WatchedMarkingToggle.toTag())
                                                    }
                                                },
                                        )
                                    }
                                    SettingsRowButton(
                                        title = "Отметка просмотренного",
                                        description = "Ставит галочку после 60 секунд просмотра серии.",
                                        value = watchedSummary,
                                        onClick = {
                                            onWatchedMarkingModeSelected(
                                                if (selectedWatchedMarkingMode == WatchedMarkingMode.AUTO) {
                                                    WatchedMarkingMode.DISABLED
                                                } else {
                                                    WatchedMarkingMode.AUTO
                                                },
                                            )
                                            contentRequesters.getValue(SettingsFocusTarget.WatchedMarkingToggle.toTag()).requestFocus()
                                        },
                                        isSelected = selectedWatchedMarkingMode == WatchedMarkingMode.AUTO,
                                        tag = SettingsFocusTarget.WatchedMarkingToggle.toTag(),
                                        onFocused = {
                                            rememberedActionBySection = rememberedActionBySection + (
                                                SettingsSection.PLAYBACK.name to SettingsFocusTarget.WatchedMarkingToggle
                                            )
                                        },
                                        modifier = Modifier
                                            .focusRequester(contentRequesters.getValue(SettingsFocusTarget.WatchedMarkingToggle.toTag()))
                                            .focusProperties {
                                                left = railRequesters.getValue(SettingsSection.PLAYBACK)
                                                up = contentRequesters.getValue(qualityOptions.last().buttonTag())
                                                down = FocusRequester.Default
                                            },
                                    )
                                }
                            }
                        }

                        SettingsSection.HOME_SCREEN -> {
                            SettingsOptionsSection {
                                SettingsOverviewCard(
                                    title = "Главный экран",
                                    subtitle = "Что показывать в домашнем экране приложения.",
                                ) {
                                    SettingsOverviewValue(text = homeScreenSummary)
                                }
                                Column(modifier = Modifier.focusGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    SettingsRowButton(
                                        title = "Избранное",
                                        description = "Одна карточка на сериал, без отдельных серий.",
                                        value = if (isHomeFavoriteSeriesEnabled) "Вкл" else "Выкл",
                                        onClick = {
                                            onHomeFavoriteSeriesVisibilitySelected(!isHomeFavoriteSeriesEnabled)
                                            contentRequesters.getValue(SettingsFocusTarget.HomeFavoriteSeriesToggle.toTag()).requestFocus()
                                        },
                                        isSelected = isHomeFavoriteSeriesEnabled,
                                        tag = SettingsFocusTarget.HomeFavoriteSeriesToggle.toTag(),
                                        onFocused = {
                                            rememberedActionBySection = rememberedActionBySection + (
                                                SettingsSection.HOME_SCREEN.name to SettingsFocusTarget.HomeFavoriteSeriesToggle
                                            )
                                        },
                                        modifier = Modifier
                                            .focusRequester(contentRequesters.getValue(SettingsFocusTarget.HomeFavoriteSeriesToggle.toTag()))
                                            .focusProperties {
                                                left = railRequesters.getValue(SettingsSection.HOME_SCREEN)
                                                up = railRequesters.getValue(SettingsSection.HOME_SCREEN)
                                                down = contentRequesters.getValue(if (SERIES_ONLY) SettingsFocusTarget.HomeSeriesToggle.toTag() else SettingsFocusTarget.HomeMoviesToggle.toTag())
                                            },
                                    )
                                    if (!SERIES_ONLY) SettingsRowButton(
                                        title = "Фильмы",
                                        description = "Показывает вкладку с фильмами LostFilm.",
                                        value = if (isHomeMoviesEnabled) "Вкл" else "Выкл",
                                        onClick = {
                                            onHomeMoviesVisibilitySelected(!isHomeMoviesEnabled)
                                            contentRequesters.getValue(SettingsFocusTarget.HomeMoviesToggle.toTag()).requestFocus()
                                        },
                                        isSelected = isHomeMoviesEnabled,
                                        tag = SettingsFocusTarget.HomeMoviesToggle.toTag(),
                                        onFocused = {
                                            rememberedActionBySection = rememberedActionBySection + (
                                                SettingsSection.HOME_SCREEN.name to SettingsFocusTarget.HomeMoviesToggle
                                            )
                                        },
                                        modifier = Modifier
                                            .focusRequester(contentRequesters.getValue(SettingsFocusTarget.HomeMoviesToggle.toTag()))
                                            .focusProperties {
                                                left = railRequesters.getValue(SettingsSection.HOME_SCREEN)
                                                up = contentRequesters.getValue(SettingsFocusTarget.HomeFavoriteSeriesToggle.toTag())
                                                down = contentRequesters.getValue(SettingsFocusTarget.HomeSeriesToggle.toTag())
                                            },
                                    )
                                    SettingsRowButton(
                                        title = "Сериалы",
                                        description = "Показывает вкладку общего каталога сериалов.",
                                        value = if (isHomeSeriesEnabled) "Вкл" else "Выкл",
                                        onClick = {
                                            onHomeSeriesVisibilitySelected(!isHomeSeriesEnabled)
                                            contentRequesters.getValue(SettingsFocusTarget.HomeSeriesToggle.toTag()).requestFocus()
                                        },
                                        isSelected = isHomeSeriesEnabled,
                                        tag = SettingsFocusTarget.HomeSeriesToggle.toTag(),
                                        onFocused = {
                                            rememberedActionBySection = rememberedActionBySection + (
                                                SettingsSection.HOME_SCREEN.name to SettingsFocusTarget.HomeSeriesToggle
                                            )
                                        },
                                        modifier = Modifier
                                            .focusRequester(contentRequesters.getValue(SettingsFocusTarget.HomeSeriesToggle.toTag()))
                                            .focusProperties {
                                                left = railRequesters.getValue(SettingsSection.HOME_SCREEN)
                                                up = contentRequesters.getValue(if (SERIES_ONLY) SettingsFocusTarget.HomeFavoriteSeriesToggle.toTag() else SettingsFocusTarget.HomeMoviesToggle.toTag())
                                                down = contentRequesters.getValue(SettingsFocusTarget.HomeMenuLabelsToggle.toTag())
                                            },
                                    )
                                    SettingsRowButton(
                                        title = "Подписи в меню",
                                        description = "Показывает текст рядом с иконками бокового меню.",
                                        value = if (isHomeMenuLabelsEnabled) "Вкл" else "Выкл",
                                        onClick = {
                                            onHomeMenuLabelsVisibilitySelected(!isHomeMenuLabelsEnabled)
                                            contentRequesters.getValue(SettingsFocusTarget.HomeMenuLabelsToggle.toTag()).requestFocus()
                                        },
                                        isSelected = isHomeMenuLabelsEnabled,
                                        tag = SettingsFocusTarget.HomeMenuLabelsToggle.toTag(),
                                        onFocused = {
                                            rememberedActionBySection = rememberedActionBySection + (
                                                SettingsSection.HOME_SCREEN.name to SettingsFocusTarget.HomeMenuLabelsToggle
                                            )
                                        },
                                        modifier = Modifier
                                            .focusRequester(contentRequesters.getValue(SettingsFocusTarget.HomeMenuLabelsToggle.toTag()))
                                            .focusProperties {
                                                left = railRequesters.getValue(SettingsSection.HOME_SCREEN)
                                                up = contentRequesters.getValue(SettingsFocusTarget.HomeSeriesToggle.toTag())
                                                down = contentRequesters.getValue(appearanceTargets.first().toTag())
                                            },
                                    )
                                    appearanceTargets.forEachIndexed { index, target ->
                                        val bringIntoView = remember { BringIntoViewRequester() }
                                        val previous = appearanceTargets.getOrNull(index - 1)
                                            ?: SettingsFocusTarget.HomeMenuLabelsToggle
                                        val next = appearanceTargets.getOrNull(index + 1)
                                        SettingsRowButton(
                                            title = target.value.label,
                                            description = if (index == 0) "Оформление приложения" else null,
                                            value = if (appearance.value == target.value) "Выбрано" else "Выбрать",
                                            isSelected = appearance.value == target.value,
                                            tag = target.toTag(),
                                            onClick = {
                                                appearance.onSelected(target.value)
                                                appearanceScrollScope.launch {
                                                    // The new font can change the height of the focused row.
                                                    withFrameNanos { }
                                                    bringIntoView.bringIntoView()
                                                }
                                            },
                                            onFocused = {
                                                rememberedActionBySection = rememberedActionBySection +
                                                    (SettingsSection.HOME_SCREEN.name to target)
                                            },
                                            modifier = Modifier
                                                .bringIntoViewRequester(bringIntoView)
                                                .focusRequester(contentRequesters.getValue(target.toTag()))
                                                .focusProperties {
                                                    left = railRequesters.getValue(SettingsSection.HOME_SCREEN)
                                                    up = contentRequesters.getValue(previous.toTag())
                                                    down = next?.let { contentRequesters.getValue(it.toTag()) }
                                                        ?: FocusRequester.Cancel
                                                },
                                        )
                                    }
                                }
                            }
                        }

                        SettingsSection.CHANNEL -> {
                            SettingsOptionsSection {
                                SettingsOverviewCard(
                                    title = "Android TV",
                                    subtitle = "Канал с релизами на главном экране Android TV, вне приложения.",
                                ) {
                                    SettingsOverviewValue(text = "Сейчас: ${selectedChannelMode.label()}")
                                }
                                Column(modifier = Modifier.focusGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    channelModes.forEachIndexed { index, mode ->
                                        SettingsRowButton(
                                            title = mode.shortLabel(),
                                            description = mode.description(),
                                            value = if (mode == selectedChannelMode) "Выбрано" else "Выбрать",
                                            onClick = {
                                                onChannelModeSelected(mode)
                                                contentRequesters.getValue(mode.buttonTag()).requestFocus()
                                            },
                                            isSelected = mode == selectedChannelMode,
                                            tag = mode.buttonTag(),
                                            onFocused = {
                                                rememberedActionBySection = rememberedActionBySection + (
                                                    SettingsSection.CHANNEL.name to SettingsFocusTarget.ChannelMode(mode)
                                                )
                                            },
                                            modifier = Modifier
                                                .focusRequester(contentRequesters.getValue(mode.buttonTag()))
                                                .focusProperties {
                                                    left = railRequesters.getValue(SettingsSection.CHANNEL)
                                                    up = if (index > 0) {
                                                        contentRequesters.getValue(channelModes[index - 1].buttonTag())
                                                    } else {
                                                        railRequesters.getValue(SettingsSection.CHANNEL)
                                                    }
                                                    down = if (index < channelModes.lastIndex) {
                                                        contentRequesters.getValue(channelModes[index + 1].buttonTag())
                                                    } else {
                                                        FocusRequester.Default
                                                    }
                                                },
                                        )
                                    }
                                }
                            }
                        }

                        SettingsSection.TORRSERVE -> {
                            SettingsOptionsSection {
                                SettingsOverviewCard(
                                    title = "TorrServe",
                                    subtitle = "Адрес сервера TorrServe для воспроизведения торрентов.",
                                ) {
                                    SettingsOverviewValue(text = torrServeStatusText ?: "Сейчас: $torrServeBaseUrl")
                                }
                                Column(modifier = Modifier.focusGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    SettingsTextField(
                                        value = torrServeBaseUrl,
                                        onValueChange = onTorrServeBaseUrlChanged,
                                        label = "Адрес TorrServe",
                                        sectionRequester = railRequesters.getValue(SettingsSection.TORRSERVE),
                                        downRequester = torrServeUsernameRequester,
                                        tag = SettingsFocusTarget.TorrServeBaseUrl.toTag(),
                                        onFocused = {
                                            rememberedActionBySection = rememberedActionBySection + (
                                                SettingsSection.TORRSERVE.name to SettingsFocusTarget.TorrServeBaseUrl
                                            )
                                        },
                                        modifier = Modifier.focusRequester(contentRequesters.getValue(SettingsFocusTarget.TorrServeBaseUrl.toTag())),
                                    )
                                    SettingsTextField(
                                        value = torrServeUsername, onValueChange = onTorrServeUsernameChanged,
                                        label = "Логин TorrServe (если требуется)", tag = "settings-torrserve-username",
                                        sectionRequester = railRequesters.getValue(SettingsSection.TORRSERVE),
                                        downRequester = torrServePasswordRequester,
                                        upRequester = contentRequesters.getValue(SettingsFocusTarget.TorrServeBaseUrl.toTag()),
                                        modifier = Modifier.focusRequester(torrServeUsernameRequester),
                                    )
                                    SettingsTextField(
                                        value = torrServePassword, onValueChange = onTorrServePasswordChanged,
                                        label = "Пароль TorrServe", tag = "settings-torrserve-password", isPassword = true,
                                        sectionRequester = railRequesters.getValue(SettingsSection.TORRSERVE),
                                        downRequester = contentRequesters.getValue(SettingsFocusTarget.TorrServeSave.toTag()),
                                        upRequester = torrServeUsernameRequester,
                                        modifier = Modifier.focusRequester(torrServePasswordRequester),
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        SettingsRowButton(
                                            title = "Сохранить",
                                            description = "Применить указанный адрес TorrServe.",
                                            value = "Сохранить",
                                            onClick = onSaveTorrServeClick,
                                            tag = SettingsFocusTarget.TorrServeSave.toTag(),
                                            onFocused = {
                                                rememberedActionBySection = rememberedActionBySection + (
                                                    SettingsSection.TORRSERVE.name to SettingsFocusTarget.TorrServeSave
                                                )
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .focusRequester(contentRequesters.getValue(SettingsFocusTarget.TorrServeSave.toTag()))
                                                .focusProperties { up = torrServePasswordRequester },
                                        )
                                        SettingsRowButton(
                                            title = "Сбросить",
                                            description = "Вернуть адрес по умолчанию (127.0.0.1:8090).",
                                            value = "Сбросить",
                                            onClick = onResetTorrServeClick,
                                            tag = SettingsFocusTarget.TorrServeReset.toTag(),
                                            onFocused = {
                                                rememberedActionBySection = rememberedActionBySection + (
                                                    SettingsSection.TORRSERVE.name to SettingsFocusTarget.TorrServeReset
                                                )
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .focusRequester(contentRequesters.getValue(SettingsFocusTarget.TorrServeReset.toTag())),
                                        )
                                    }
                                    SettingsRowButton(
                                        title = "Проверить подключение",
                                        description = torrServeStatusText ?: "Проверка с сохранённым логином и паролем.",
                                        value = if (isCheckingTorrServe) "Проверяем…" else "Проверить",
                                        // Disabling a focused TV button moves the D-pad back to the rail.
                                        onClick = { if (!isCheckingTorrServe) onCheckTorrServeClick() },
                                        tag = SettingsFocusTarget.TorrServeCheck.toTag(),
                                        onFocused = {
                                            rememberedActionBySection = rememberedActionBySection + (
                                                SettingsSection.TORRSERVE.name to SettingsFocusTarget.TorrServeCheck
                                            )
                                        },
                                        modifier = Modifier.focusRequester(contentRequesters.getValue(SettingsFocusTarget.TorrServeCheck.toTag())),
                                    )
                                }
                            }
                        }

                        SettingsSection.SERVER -> {
                            SettingsOptionsSection {
                                SettingsOverviewCard(
                                    title = "Зеркало LostFilm",
                                    subtitle = "Выберите основной адрес. Автопереключение проверяет резервные зеркала при сбое.",
                                ) {
                                    SettingsOverviewValue(text = "Сейчас: ${activeLostFilmHost.ifBlank { "по умолчанию" }}")
                                    lostFilmHostStatusText?.let { SettingsOverviewValue(text = it) }
                                }
                                val automaticTarget = SettingsFocusTarget.AutomaticMirror
                                SettingsRowButton(
                                    title = "Автопереключение",
                                    value = if (automaticMirror) "Вкл" else "Выкл",
                                    isSelected = automaticMirror,
                                    onClick = { onAutomaticMirrorChanged(!automaticMirror) },
                                    tag = automaticTarget.toTag(),
                                    onFocused = {
                                        rememberedActionBySection = rememberedActionBySection +
                                            (SettingsSection.SERVER.name to automaticTarget)
                                    },
                                    modifier = Modifier
                                        .focusRequester(contentRequesters.getValue(automaticTarget.toTag()))
                                        .focusProperties {
                                            left = railRequesters.getValue(SettingsSection.SERVER)
                                            down = contentRequesters.getValue(serverMirrorTargets.first().toTag())
                                        },
                                )
                                serverMirrorTargets.forEachIndexed { index, target ->
                                    val url = target.url
                                    SettingsRowButton(
                                        title = url.substringAfter("www."),
                                        value = if (lostFilmHost == url) "Выбрано" else "Выбрать",
                                        onClick = { onLostFilmMirrorSelected(url) },
                                        tag = target.toTag(),
                                        onFocused = {
                                            rememberedActionBySection = rememberedActionBySection +
                                                (SettingsSection.SERVER.name to target)
                                        },
                                        modifier = Modifier
                                            .focusRequester(contentRequesters.getValue(target.toTag()))
                                            .focusProperties {
                                                left = railRequesters.getValue(SettingsSection.SERVER)
                                                val previous = serverMirrorTargets.getOrNull(index - 1) ?: automaticTarget
                                                up = contentRequesters.getValue(previous.toTag())
                                                serverMirrorTargets.getOrNull(index + 1)?.let {
                                                    down = contentRequesters.getValue(it.toTag())
                                                }
                                            },
                                    )
                                }
                            }
                        }

                        SettingsSection.UPDATES -> {
                            SettingsOptionsSection {
                                UpdatesSectionContent(
                                    selectedUpdateMode = selectedUpdateMode,
                                    installedVersionText = installedVersionText,
                                    latestVersionText = latestVersionText,
                                    statusText = statusText,
                                    isCheckingForUpdates = isCheckingForUpdates,
                                    isDownloadingUpdate = isDownloadingUpdate,
                                    installDownloadProgress = installDownloadProgress,
                                    installUrl = installUrl,
                                    updateModes = updateModes,
                                    onUpdateModeSelected = onUpdateModeSelected,
                                    onCheckForUpdatesClick = onCheckForUpdatesClick,
                                    onInstallUpdateClick = onInstallUpdateClick,
                                    railRequester = railRequesters.getValue(SettingsSection.UPDATES),
                                    contentRequesters = contentRequesters,
                                    onActionFocused = { tag ->
                                        rememberedActionBySection = rememberedActionBySection + (
                                            SettingsSection.UPDATES.name to tag
                                        )
                                    },
                                )
                            }
                        }

                        SettingsSection.ACCOUNT -> {
                            SettingsOptionsSection {
                                SettingsOverviewCard(
                                    title = "Аккаунт LostFilm",
                                    subtitle = "Вход нужен для Избранного и синхронизации просмотренного.",
                                ) {
                                    SettingsOverviewValue(text = "Статус: $accountSummary")
                                }
                                Column(modifier = Modifier.focusGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    SettingsRowButton(
                                        title = "Аккаунт",
                                        description = if (isAuthenticated) "Завершить текущую сессию." else "Войти через QR-код в браузере.",
                                        value = if (isAuthenticated) "Выйти" else "Войти",
                                        onClick = onAuthClick,
                                        tag = SettingsFocusTarget.AccountAuth.toTag(),
                                        onFocused = {
                                            rememberedActionBySection = rememberedActionBySection + (
                                                SettingsSection.ACCOUNT.name to SettingsFocusTarget.AccountAuth
                                            )
                                        },
                                        modifier = Modifier
                                            .focusRequester(contentRequesters.getValue(SettingsFocusTarget.AccountAuth.toTag()))
                                            .focusProperties {
                                                left = railRequesters.getValue(SettingsSection.ACCOUNT)
                                                up = railRequesters.getValue(SettingsSection.ACCOUNT)
                                                down = FocusRequester.Default
                                            },
                                    )
                                }
                            }
                        }

                        SettingsSection.BACKUP -> {
                            SettingsOptionsSection {
                                SettingsOverviewCard(
                                    title = "Резервная копия",
                                    subtitle = "Автокопия настроек каждые 3 дня.",
                                ) {
                                    if (isBackupBusy) SettingsOverviewValue(text = "Работаем с файлом…")
                                    backupStatusText?.let { SettingsOverviewValue(text = it) }
                                }
                                listOf(
                                    Triple(SettingsFocusTarget.SaveBackup, "Сохранить копию", onSaveBackup),
                                    Triple(SettingsFocusTarget.RestoreBackup, "Восстановить копию", onRestoreBackup),
                                    Triple(SettingsFocusTarget.RestoreAutomaticBackup, "Восстановить автокопию", onRestoreAutomaticBackup),
                                ).forEach { (action, title, onClick) ->
                                    SettingsRowButton(
                                        title = title,
                                        value = if (action == SettingsFocusTarget.SaveBackup) "Сохранить" else "Открыть",
                                        onClick = onClick,
                                        enabled = !isBackupBusy,
                                        tag = action.toTag(),
                                        onFocused = {
                                            rememberedActionBySection = rememberedActionBySection + (
                                                SettingsSection.BACKUP.name to action
                                            )
                                        },
                                        modifier = Modifier
                                            .focusRequester(contentRequesters.getValue(action.toTag()))
                                            .focusProperties { left = railRequesters.getValue(SettingsSection.BACKUP) },
                                    )
                                }
                            }
                        }

                        SettingsSection.CACHE -> {
                            SettingsOptionsSection {
                                SettingsOverviewCard(
                                    title = "Кеш",
                                    subtitle = "Постеры и первые страницы каталогов. Автоматическая очистка раз в неделю в простое.",
                                ) {
                                    cacheStatusText?.let { SettingsOverviewValue(text = it) }
                                }
                                val tag = SettingsFocusTarget.ClearCache.toTag()
                                SettingsRowButton(
                                    title = "Очистить кеш",
                                    value = if (isClearingCache) "Очистка…" else "Очистить",
                                    onClick = onClearCache,
                                    tag = tag,
                                    modifier = Modifier
                                        .focusRequester(contentRequesters.getValue(tag))
                                        .focusProperties { left = railRequesters.getValue(SettingsSection.CACHE) },
                                )
                            }
                        }

                        SettingsSection.ABOUT -> {
                            SettingsOptionsSection {
                                val context = LocalContext.current
                                SettingsOverviewCard(
                                    title = "О приложении",
                                    subtitle = "Неофициальный клиент LostFilm для Android TV.",
                                ) {
                                    SettingsOverviewValue(text = "Версия: ${BuildConfig.VERSION_NAME} (сборка ${BuildConfig.VERSION_CODE})")
                                }
                                Column(modifier = Modifier.focusGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    val gitHubTag = SettingsFocusTarget.AboutGitHubLink.toTag()
                                    SettingsRowButton(
                                        title = "Исходный код на GitHub",
                                        description = "Репозиторий Outside-code/new_lostfilmatv",
                                        value = "Открыть",
                                        onClick = {
                                            try {
                                                context.startActivity(
                                                    Intent(Intent.ACTION_VIEW, "https://github.com/Outside-code/new_lostfilmatv".toUri()).apply {
                                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    },
                                                )
                                            } catch (_: ActivityNotFoundException) {
                                                Toast.makeText(context, "На телевизоре нет браузера", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        tag = gitHubTag,
                                        onFocused = {
                                            rememberedActionBySection = rememberedActionBySection + (
                                                SettingsSection.ABOUT.name to SettingsFocusTarget.AboutGitHubLink
                                            )
                                        },
                                        modifier = Modifier
                                            .focusRequester(contentRequesters.getValue(gitHubTag))
                                            .focusProperties {
                                                left = railRequesters.getValue(SettingsSection.ABOUT)
                                                up = railRequesters.getValue(SettingsSection.ABOUT)
                                                down = FocusRequester.Cancel
                                            },
                                    )

                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

enum class SettingsSection(
    val railTitle: String,
    val tag: String,
    val summaryTag: String,
) {
    PLAYBACK("Воспроизведение", "settings-section-playback", "settings-section-playback-summary"),
    HOME_SCREEN("Главный экран", "settings-section-home-screen", "settings-section-home-screen-summary"),
    CHANNEL("Android TV", "settings-section-channel", "settings-section-channel-summary"),
    TORRSERVE("TorrServe", "settings-section-torrserve", "settings-section-torrserve-summary"),
    SERVER("Сервер", "settings-section-server", "settings-section-server-summary"),
    UPDATES("Обновления", "settings-section-updates", "settings-section-updates-summary"),
    ACCOUNT("Аккаунт", "settings-section-account", "settings-section-account-summary"),
    BACKUP("Резервная копия", "settings-section-backup", "settings-section-backup-summary"),
    CACHE("Кеш", "settings-section-cache", "settings-section-cache-summary"),
    ABOUT("О приложении", "settings-section-about", "settings-section-about-summary");

    companion object {
        fun fromName(name: String): SettingsSection {
            return entries.firstOrNull { it.name == name }
                ?: if (name == "QUALITY") PLAYBACK else PLAYBACK
        }
    }
}

@Composable
private fun SettingsSectionRail(
    selectedSection: SettingsSection,
    playbackSummary: String,
    updateSummary: String,
    channelSummary: String,
    homeScreenSummary: String,
    torrServeSummary: String,
    serverSummary: String,
    accountSummary: String,
    aboutSummary: String,
    sections: List<SettingsSection>,
    onSectionSelected: (SettingsSection) -> Unit,
    focusRequesterForSection: (SettingsSection) -> FocusRequester,
    contentRequesterForSection: (SettingsSection) -> FocusRequester,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        sections.forEachIndexed { index, section ->
            SettingsTvButton(
                text = section.railTitle,
                summary = when (section) {
                    SettingsSection.PLAYBACK -> playbackSummary
                    SettingsSection.HOME_SCREEN -> homeScreenSummary
                    SettingsSection.CHANNEL -> channelSummary
                    SettingsSection.TORRSERVE -> torrServeSummary
                    SettingsSection.UPDATES -> updateSummary
                    SettingsSection.ACCOUNT -> accountSummary
                    SettingsSection.BACKUP -> "Локальный файл"
                    SettingsSection.CACHE -> "Постеры и каталоги"
                    SettingsSection.SERVER -> serverSummary
                    SettingsSection.ABOUT -> aboutSummary
                },
                summaryTag = section.summaryTag,
                isSelected = section == selectedSection,
                tag = section.tag,
                onClick = { onSectionSelected(section) },
                onFocused = { onSectionSelected(section) },
                modifier = Modifier
                    .focusRequester(focusRequesterForSection(section))
                    .focusProperties {
                        right = contentRequesterForSection(section)
                        up = if (index > 0) focusRequesterForSection(sections[index - 1]) else focusRequesterForSection(sections.last())
                        down = if (index < sections.lastIndex) focusRequesterForSection(sections[index + 1]) else focusRequesterForSection(sections.first())
                    },
            )
        }
    }
}

@Composable
private fun SettingsOptionsSection(
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        content = content,
    )
}

@Composable
private fun UpdatesSectionContent(
    selectedUpdateMode: UpdateCheckMode,
    installedVersionText: String,
    latestVersionText: String?,
    statusText: String?,
    isCheckingForUpdates: Boolean,
    isDownloadingUpdate: Boolean,
    installDownloadProgress: Int?,
    installUrl: String?,
    updateModes: List<UpdateCheckMode>,
    onUpdateModeSelected: (UpdateCheckMode) -> Unit,
    onCheckForUpdatesClick: () -> Unit,
    onInstallUpdateClick: () -> Unit,
    railRequester: FocusRequester,
    contentRequesters: Map<String, FocusRequester>,
    onActionFocused: (SettingsFocusTarget) -> Unit,
) {
    val isInstallVisible by remember(installUrl) {
        derivedStateOf { !installUrl.isNullOrBlank() }
    }
    val isCheckEnabled by remember(isCheckingForUpdates) {
        derivedStateOf { !isCheckingForUpdates }
    }
    val isInstallEnabled by remember(isDownloadingUpdate) {
        derivedStateOf { !isDownloadingUpdate }
    }
    val updateStatus = when {
        isDownloadingUpdate -> installDownloadProgress?.let { "Скачивание обновления… $it%" } ?: "Скачивание обновления…"
        else -> statusText ?: selectedUpdateMode.summaryLabel()
    }
    SettingsOverviewCard(
        title = "Обновления",
        subtitle = "Режим проверки и установка новой версии через GitHub.",
    ) {
        SettingsOverviewValue(text = "Установлена версия: $installedVersionText")
        SettingsOverviewValue(text = "Последняя версия: ${latestVersionText ?: "-"}")
        SettingsOverviewValue(text = updateStatus)
    }
    Column(
        modifier = Modifier.focusGroup(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val orderedTags = buildList {
            updateModes.forEach { add(it.buttonTag()) }
            add(SettingsFocusTarget.CheckForUpdates.toTag())
            if (isInstallVisible) add(SettingsFocusTarget.InstallUpdate.toTag())
        }
        updateModes.forEach { mode ->
            val tag = mode.buttonTag()
            val focusTarget = SettingsFocusTarget.UpdateChannel(mode)
            val index = orderedTags.indexOf(tag)
            SettingsRowButton(
                title = mode.shortLabel(),
                description = mode.description(),
                value = if (mode == selectedUpdateMode) "Выбрано" else "Выбрать",
                onClick = { onUpdateModeSelected(mode) },
                isSelected = mode == selectedUpdateMode,
                tag = tag,
                onFocused = { onActionFocused(focusTarget) },
                modifier = Modifier
                    .focusRequester(contentRequesters.getValue(tag))
                    .focusProperties {
                        left = railRequester
                        up = if (index > 0) {
                            contentRequesters.getValue(orderedTags[index - 1])
                        } else {
                            railRequester
                        }
                        down = if (index < orderedTags.lastIndex) {
                            contentRequesters.getValue(orderedTags[index + 1])
                        } else {
                            FocusRequester.Default
                        }
                    },
            )
        }
        val checkUpdatesTag = SettingsFocusTarget.CheckForUpdates.toTag()
        val checkUpdatesIndex = orderedTags.indexOf(checkUpdatesTag)
        SettingsRowButton(
            title = "Проверить обновления",
            description = "Запустить проверку сейчас.",
            value = if (isCheckingForUpdates) "Проверяем..." else "Проверить",
            onClick = onCheckForUpdatesClick,
            enabled = isCheckEnabled,
            tag = checkUpdatesTag,
            onFocused = { onActionFocused(SettingsFocusTarget.CheckForUpdates) },
            modifier = Modifier
                .focusRequester(contentRequesters.getValue(checkUpdatesTag))
                .focusProperties {
                    left = railRequester
                    up = if (checkUpdatesIndex > 0) {
                        contentRequesters.getValue(orderedTags[checkUpdatesIndex - 1])
                    } else {
                        railRequester
                    }
                    down = if (checkUpdatesIndex < orderedTags.lastIndex) {
                        contentRequesters.getValue(orderedTags[checkUpdatesIndex + 1])
                    } else {
                        FocusRequester.Default
                    }
                },
        )
        if (isInstallVisible) {
            val installUpdateTag = SettingsFocusTarget.InstallUpdate.toTag()
            val installUpdateIndex = orderedTags.indexOf(installUpdateTag)
            SettingsRowButton(
                title = if (isDownloadingUpdate) "Скачивается обновление" else "Скачать и установить",
                description = "Открыть APK новой версии.",
                value = when {
                    isDownloadingUpdate && installDownloadProgress != null -> "${installDownloadProgress}%"
                    isDownloadingUpdate -> "Скачивание…"
                    else -> "Установить"
                },
                onClick = onInstallUpdateClick,
                enabled = isInstallEnabled,
                tag = installUpdateTag,
                onFocused = { onActionFocused(SettingsFocusTarget.InstallUpdate) },
                modifier = Modifier
                    .focusRequester(contentRequesters.getValue(installUpdateTag))
                    .focusProperties {
                        left = railRequester
                        up = if (installUpdateIndex > 0) {
                            contentRequesters.getValue(orderedTags[installUpdateIndex - 1])
                        } else {
                            railRequester
                        }
                        down = if (installUpdateIndex < orderedTags.lastIndex) {
                            contentRequesters.getValue(orderedTags[installUpdateIndex + 1])
                        } else {
                            FocusRequester.Default
                        }
                    },
            )
        }
    }
}

private fun targetContentTag(
    section: SettingsSection,
    selectedQuality: PlaybackQualityPreference,
    selectedUpdateMode: UpdateCheckMode,
    selectedChannelMode: AndroidTvChannelMode,
    installUrl: String?,
    rememberedActionBySection: Map<String, SettingsFocusTarget>,
): SettingsFocusTarget? {
    val rememberedTarget = rememberedActionBySection[section.name]
    return when {
        rememberedTarget != null && isActionAvailable(rememberedTarget, installUrl) -> rememberedTarget
        section == SettingsSection.PLAYBACK -> SettingsFocusTarget.PlaybackQuality(selectedQuality)
        section == SettingsSection.HOME_SCREEN -> SettingsFocusTarget.HomeFavoriteSeriesToggle
        section == SettingsSection.CHANNEL -> SettingsFocusTarget.ChannelMode(selectedChannelMode)
        section == SettingsSection.TORRSERVE -> SettingsFocusTarget.TorrServeBaseUrl
        section == SettingsSection.UPDATES -> SettingsFocusTarget.UpdateChannel(selectedUpdateMode)
        section == SettingsSection.ACCOUNT -> SettingsFocusTarget.AccountAuth
        section == SettingsSection.SERVER -> SettingsFocusTarget.LostFilmMirror(LostFilmBaseUrl.TODAY)
        section == SettingsSection.BACKUP -> SettingsFocusTarget.SaveBackup
        section == SettingsSection.CACHE -> SettingsFocusTarget.ClearCache
        section == SettingsSection.ABOUT -> SettingsFocusTarget.AboutGitHubLink
        else -> SettingsFocusTarget.PlaybackQuality(selectedQuality)
    }
}

private fun isActionAvailable(target: SettingsFocusTarget, installUrl: String?): Boolean {
    return target != SettingsFocusTarget.InstallUpdate || !installUrl.isNullOrBlank()
}

private fun updateSummary(
    selectedUpdateMode: UpdateCheckMode,
    statusText: String?,
    isCheckingForUpdates: Boolean,
    isDownloadingUpdate: Boolean,
    installDownloadProgress: Int?,
    installUrl: String?,
): String {
    return when {
        isDownloadingUpdate -> installDownloadProgress?.let { "Скачивание $it%" } ?: "Скачивание"
        isCheckingForUpdates -> "Проверяем..."
        !statusText.isNullOrBlank() -> statusText
        !installUrl.isNullOrBlank() -> "Доступно обновление"
        else -> selectedUpdateMode.shortSummary()
    }
}

private fun PlaybackQualityPreference.shortLabel(): String {
    return when (this) {
        PlaybackQualityPreference.Q1080 -> "1080p"
        PlaybackQualityPreference.Q720 -> "720p"
        PlaybackQualityPreference.Q480 -> "480p"
    }
}

private fun PlaybackQualityPreference.description(): String {
    return when (this) {
        PlaybackQualityPreference.Q1080 -> "Максимальное качество, если доступно."
        PlaybackQualityPreference.Q720 -> "Оптимальный баланс качества и размера."
        PlaybackQualityPreference.Q480 -> "Меньше трафика и быстрее запуск."
    }
}

private fun PlaybackQualityPreference.buttonTag(): String {
    return SettingsFocusTarget.PlaybackQuality(this).toTag()
}

private fun UpdateCheckMode.shortLabel(): String {
    return when (this) {
        UpdateCheckMode.MANUAL -> "Ручная проверка"
        UpdateCheckMode.QUIET_CHECK -> "Автоматическая проверка"
    }
}

private fun UpdateCheckMode.description(): String {
    return when (this) {
        UpdateCheckMode.MANUAL -> "Приложение не ищет обновления само."
        UpdateCheckMode.QUIET_CHECK -> "Тихо проверять и показывать доступную версию."
    }
}

private fun UpdateCheckMode.summaryLabel(): String {
    return when (this) {
        UpdateCheckMode.MANUAL -> "Ручная проверка"
        UpdateCheckMode.QUIET_CHECK -> "Автоматическая проверка"
    }
}

private fun UpdateCheckMode.shortSummary(): String {
    return when (this) {
        UpdateCheckMode.MANUAL -> "Вручную"
        UpdateCheckMode.QUIET_CHECK -> "Авто"
    }
}

private fun UpdateCheckMode.buttonTag(): String {
    return SettingsFocusTarget.UpdateChannel(this).toTag()
}

private fun AndroidTvChannelMode.shortLabel(): String {
    return when (this) {
        AndroidTvChannelMode.ALL_NEW -> "Все новые релизы"
        AndroidTvChannelMode.UNWATCHED -> "Только непросмотренные"
        AndroidTvChannelMode.DISABLED -> "Не показывать"
    }
}

private fun AndroidTvChannelMode.description(): String {
    return when (this) {
        AndroidTvChannelMode.ALL_NEW -> "Публиковать все свежие карточки."
        AndroidTvChannelMode.UNWATCHED -> "Показывать только то, что еще не отмечено просмотренным."
        AndroidTvChannelMode.DISABLED -> "Убрать канал приложения с главного экрана TV."
    }
}

private fun AndroidTvChannelMode.label(): String {
    return when (this) {
        AndroidTvChannelMode.ALL_NEW -> "Все новые релизы"
        AndroidTvChannelMode.UNWATCHED -> "Только непросмотренные"
        AndroidTvChannelMode.DISABLED -> "Не показывать"
    }
}

private fun AndroidTvChannelMode.buttonTag(): String {
    return SettingsFocusTarget.ChannelMode(this).toTag()
}
