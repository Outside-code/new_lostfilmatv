package com.kraat.lostfilmnewtv.ui.settings

import androidx.lifecycle.ViewModel
import com.kraat.lostfilmnewtv.ui.TORRSERVE_LAN_DENIED
import androidx.lifecycle.viewModelScope
import com.kraat.lostfilmnewtv.BuildConfig
import com.kraat.lostfilmnewtv.data.auth.AuthRepositoryContract
import com.kraat.lostfilmnewtv.playback.LocalCacheCleaner
import com.kraat.lostfilmnewtv.playback.PlaybackPreferencesStore
import com.kraat.lostfilmnewtv.playback.SettingsBackup
import com.kraat.lostfilmnewtv.data.parser.LostFilmBaseUrl
import com.kraat.lostfilmnewtv.playback.PlaybackQualityPreference
import com.kraat.lostfilmnewtv.playback.WatchedMarkingMode
import com.kraat.lostfilmnewtv.tvchannel.AndroidTvChannelMode
import com.kraat.lostfilmnewtv.tvchannel.HomeChannelBackgroundScheduler
import com.kraat.lostfilmnewtv.tvchannel.HomeChannelSyncManager
import com.kraat.lostfilmnewtv.ui.home.HomeFeedMode
import com.kraat.lostfilmnewtv.updates.AppUpdateBackgroundScheduler
import com.kraat.lostfilmnewtv.updates.AppUpdateCoordinator
import com.kraat.lostfilmnewtv.updates.ReleaseApkLauncher
import com.kraat.lostfilmnewtv.updates.AppUpdateRefreshResult
import com.kraat.lostfilmnewtv.updates.SavedAppUpdate
import com.kraat.lostfilmnewtv.updates.UpdateCheckMode
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesStore: PlaybackPreferencesStore,
    private val appUpdateCoordinator: AppUpdateCoordinator,
    private val homeChannelSyncManager: HomeChannelSyncManager,
    private val homeChannelBackgroundScheduler: HomeChannelBackgroundScheduler,
    private val appUpdateBackgroundScheduler: AppUpdateBackgroundScheduler,
    private val releaseApkLauncher: ReleaseApkLauncher,
    private val torrServeEndpointChecker: TorrServeEndpointChecker,
    private val cacheCleaner: LocalCacheCleaner,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val authRepository: AuthRepositoryContract? = null,
) : ViewModel() {

    private var debounceIntervalMs: Long = DEFAULT_DEBOUNCE_INTERVAL_MS

    private val savedUpdateState: StateFlow<SavedAppUpdate?> = appUpdateCoordinator.savedUpdateState

    private var activeRefreshJob: Job? = null
    private var installJob: Job? = null
    private var mirrorJob: Job? = null
    private var torrServeSaveJob: Job? = null
    private var torrServeCheckJob: Job? = null
    private var refreshRequestToken: Long = 0
    private var lastCheckTimestamp = 0L
    private var pendingBackup: SettingsBackup? = null

    private val initialSavedUpdate = savedUpdateState.value

    private val _uiState = MutableStateFlow(
        SettingsUiState(
            playbackQuality = preferencesStore.readDefaultQuality(),
            updateMode = preferencesStore.readUpdateCheckMode(),
            channelMode = preferencesStore.readAndroidTvChannelMode(),
            isHomeFavoritesRailEnabled = preferencesStore.readHomeFavoritesRailEnabled(),
            isHomeFavoriteSeriesEnabled = preferencesStore.readHomeFavoriteSeriesEnabled(),
            isHomeMoviesEnabled = preferencesStore.readHomeMoviesEnabled(),
            isHomeSeriesEnabled = preferencesStore.readHomeSeriesEnabled(),
            isHomeMenuLabelsEnabled = preferencesStore.readHomeMenuLabelsEnabled(),
            watchedMarkingMode = preferencesStore.readWatchedMarkingMode(),
            torrServeBaseUrl = preferencesStore.readTorrServeBaseUrl(),
            torrServeUsername = preferencesStore.readTorrServeUsername(),
            torrServePassword = preferencesStore.readTorrServePassword(),
            lostFilmHost = preferencesStore.readLostFilmBaseUrl(),
            automaticMirror = preferencesStore.readAutomaticLostFilmMirror(),
            installedVersionText = BuildConfig.VERSION_NAME,
            savedAppUpdate = initialSavedUpdate,
            installUrl = initialSavedUpdate?.apkUrl,
        ),
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private val _railVisibilityEvents = MutableSharedFlow<Boolean>(extraBufferCapacity = 1)
    val railVisibilityEvents: SharedFlow<Boolean> = _railVisibilityEvents.asSharedFlow()
    private val _homeModeVisibilityEvents = MutableSharedFlow<Pair<HomeFeedMode, Boolean>>(extraBufferCapacity = 4)
    val homeModeVisibilityEvents: SharedFlow<Pair<HomeFeedMode, Boolean>> = _homeModeVisibilityEvents.asSharedFlow()
    private val _homeMenuLabelsVisibilityEvents = MutableSharedFlow<Boolean>(extraBufferCapacity = 1)
    val homeMenuLabelsVisibilityEvents: SharedFlow<Boolean> = _homeMenuLabelsVisibilityEvents.asSharedFlow()

    init {
        viewModelScope.launch(ioDispatcher) {
            savedUpdateState.drop(1).collectLatest { savedUpdate ->
                _uiState.update {
                    it.copy(
                        savedAppUpdate = savedUpdate,
                        installUrl = savedUpdate?.apkUrl,
                        isDownloadingUpdate = false,
                        installDownloadProgress = null,
                    )
                }
            }
        }
    }

    fun onScreenShown() {
        if (_uiState.value.updateMode == UpdateCheckMode.QUIET_CHECK) refreshUpdateInfo()
    }

    fun onSectionSelected(section: SettingsSection) {
        _uiState.update { it.copy(currentSection = section) }
    }

    fun onSectionBack() {
        _uiState.update { it.copy(currentSection = SettingsSection.PLAYBACK) }
    }

    fun onDeepLinkSection(sectionName: String) {
        val section = SettingsSection.entries.firstOrNull { it.name == sectionName }
            ?: if (sectionName == "QUALITY") SettingsSection.PLAYBACK else return
        _uiState.update { it.copy(currentSection = section) }
    }

    fun onSaveSettingsBackup(write: (String) -> String) = runBackupOperation("Не удалось сохранить копию") {
        val location = withContext(ioDispatcher) { write(preferencesStore.settingsBackup().encode()) }
        _uiState.update { it.copy(backupStatusText = "Сохранено в $location") }
    }

    fun onReadSettingsBackup(read: () -> String?) = runBackupOperation("Не удалось прочитать копию LostFilm.TV") {
        val backup = withContext(ioDispatcher) { read()?.let(SettingsBackup::decode) }
        if (backup == null) {
            _uiState.update { it.copy(backupStatusText = "Копия в папке «Загрузки» не найдена") }
        } else {
            pendingBackup = backup
            _uiState.update {
                it.copy(backupConfirmation = listOf(
                    "Качество ${backup.quality}",
                    "Сервер LostFilm ${backup.lostFilmUrl}",
                    "TorrServe ${backup.torrServeUrl}",
                ).joinToString("\n"))
            }
        }
    }

    fun onCancelSettingsRestore() {
        pendingBackup = null
        _uiState.update { it.copy(backupConfirmation = null) }
    }

    fun onConfirmSettingsRestore() {
        val backup = pendingBackup ?: return
        onCancelSettingsRestore()
        runBackupOperation("Не удалось восстановить настройки") {
            val restored = withContext(ioDispatcher) {
                if (backup.lostFilmUrl != preferencesStore.readLostFilmBaseUrl() && authRepository?.hasSavedSession() == true) {
                    false
                } else {
                    preferencesStore.restoreSettingsBackup(backup)
                    LostFilmBaseUrl.set(preferencesStore.readLostFilmBaseUrl())
                    true
                }
            }
            if (!restored) {
                _uiState.update { it.copy(backupStatusText = "Чтобы изменить сервер из копии, выйдите из LostFilm") }
                return@runBackupOperation
            }
            applyRestoredSettings()
        }
    }

    fun onClearCache() {
        if (_uiState.value.isClearingCache) return
        _uiState.update { it.copy(isClearingCache = true, cacheStatusText = null) }
        viewModelScope.launch {
            try {
                cacheCleaner.clear()
                _uiState.update { it.copy(cacheStatusText = "Кеш очищен") }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _uiState.update { it.copy(cacheStatusText = "Не удалось очистить кеш") }
            } finally {
                _uiState.update { it.copy(isClearingCache = false) }
            }
        }
    }

    private fun runBackupOperation(failure: String, operation: suspend () -> Unit) {
        if (_uiState.value.isBackupBusy || pendingBackup != null) return
        _uiState.update { it.copy(isBackupBusy = true, backupStatusText = null) }
        viewModelScope.launch {
            try {
                operation()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _uiState.update { it.copy(backupStatusText = failure) }
            } finally {
                _uiState.update { it.copy(isBackupBusy = false) }
            }
        }
    }

    private fun applyRestoredSettings() {
        val previous = _uiState.value
        val updated = previous.copy(
            playbackQuality = preferencesStore.readDefaultQuality(),
            updateMode = preferencesStore.readUpdateCheckMode(),
            channelMode = preferencesStore.readAndroidTvChannelMode(),
            isHomeFavoritesRailEnabled = preferencesStore.readHomeFavoritesRailEnabled(),
            isHomeFavoriteSeriesEnabled = preferencesStore.readHomeFavoriteSeriesEnabled(),
            isHomeMoviesEnabled = preferencesStore.readHomeMoviesEnabled(),
            isHomeSeriesEnabled = preferencesStore.readHomeSeriesEnabled(),
            isHomeMenuLabelsEnabled = preferencesStore.readHomeMenuLabelsEnabled(),
            watchedMarkingMode = preferencesStore.readWatchedMarkingMode(),
            torrServeBaseUrl = preferencesStore.readTorrServeBaseUrl(),
            torrServeUsername = preferencesStore.readTorrServeUsername(),
            torrServePassword = preferencesStore.readTorrServePassword(),
            lostFilmHost = preferencesStore.readLostFilmBaseUrl(),
            automaticMirror = preferencesStore.readAutomaticLostFilmMirror(),
            lostFilmHostStatusText = null,
            torrServeStatusText = null,
            isCheckingTorrServe = false,
            backupStatusText = "Настройки восстановлены",
        )
        torrServeCheckJob?.cancel()
        _uiState.value = updated
        if (previous.isHomeFavoritesRailEnabled != updated.isHomeFavoritesRailEnabled) {
            _railVisibilityEvents.tryEmit(updated.isHomeFavoritesRailEnabled)
        }
        if (previous.isHomeFavoriteSeriesEnabled != updated.isHomeFavoriteSeriesEnabled) {
            _homeModeVisibilityEvents.tryEmit(HomeFeedMode.FavoriteSeries to updated.isHomeFavoriteSeriesEnabled)
        }
        if (previous.isHomeMoviesEnabled != updated.isHomeMoviesEnabled) {
            _homeModeVisibilityEvents.tryEmit(HomeFeedMode.Movies to updated.isHomeMoviesEnabled)
        }
        if (previous.isHomeSeriesEnabled != updated.isHomeSeriesEnabled) {
            _homeModeVisibilityEvents.tryEmit(HomeFeedMode.Series to updated.isHomeSeriesEnabled)
        }
        if (previous.isHomeMenuLabelsEnabled != updated.isHomeMenuLabelsEnabled) {
            _homeMenuLabelsVisibilityEvents.tryEmit(updated.isHomeMenuLabelsEnabled)
        }
        if (previous.updateMode != updated.updateMode) appUpdateBackgroundScheduler.syncForCurrentMode()
        if (previous.channelMode != updated.channelMode) {
            viewModelScope.launch(ioDispatcher) {
                homeChannelBackgroundScheduler.syncForCurrentMode()
                homeChannelSyncManager.syncNow()
            }
        }
    }

    fun onPlaybackQualitySelected(quality: PlaybackQualityPreference) {
        preferencesStore.writeDefaultQuality(quality)
        _uiState.update { it.copy(playbackQuality = quality) }
    }

    fun onUpdateModeSelected(mode: UpdateCheckMode) {
        if (mode == _uiState.value.updateMode) return
        preferencesStore.writeUpdateCheckMode(mode)
        _uiState.update { it.copy(updateMode = mode) }
        appUpdateBackgroundScheduler.syncForCurrentMode()
        if (mode == UpdateCheckMode.QUIET_CHECK) refreshUpdateInfo()
    }

    fun onChannelModeSelected(mode: AndroidTvChannelMode) {
        if (mode == _uiState.value.channelMode) return
        preferencesStore.writeAndroidTvChannelMode(mode)
        _uiState.update { it.copy(channelMode = mode) }
        viewModelScope.launch(ioDispatcher) {
            homeChannelBackgroundScheduler.syncForCurrentMode()
            homeChannelSyncManager.syncNow()
        }
    }

    fun onHomeFavoritesRailVisibilitySelected(enabled: Boolean) {
        if (enabled == _uiState.value.isHomeFavoritesRailEnabled) return
        preferencesStore.writeHomeFavoritesRailEnabled(enabled)
        _railVisibilityEvents.tryEmit(enabled)
        _homeModeVisibilityEvents.tryEmit(HomeFeedMode.Favorites to enabled)
        _uiState.update { it.copy(isHomeFavoritesRailEnabled = enabled) }
    }

    fun onHomeFavoriteSeriesVisibilitySelected(enabled: Boolean) {
        if (enabled == _uiState.value.isHomeFavoriteSeriesEnabled) return
        preferencesStore.writeHomeFavoriteSeriesEnabled(enabled)
        _homeModeVisibilityEvents.tryEmit(HomeFeedMode.FavoriteSeries to enabled)
        _uiState.update { it.copy(isHomeFavoriteSeriesEnabled = enabled) }
    }

    fun onHomeMoviesVisibilitySelected(enabled: Boolean) {
        if (enabled == _uiState.value.isHomeMoviesEnabled) return
        preferencesStore.writeHomeMoviesEnabled(enabled)
        _homeModeVisibilityEvents.tryEmit(HomeFeedMode.Movies to enabled)
        _uiState.update { it.copy(isHomeMoviesEnabled = enabled) }
    }

    fun onHomeSeriesVisibilitySelected(enabled: Boolean) {
        if (enabled == _uiState.value.isHomeSeriesEnabled) return
        preferencesStore.writeHomeSeriesEnabled(enabled)
        _homeModeVisibilityEvents.tryEmit(HomeFeedMode.Series to enabled)
        _uiState.update { it.copy(isHomeSeriesEnabled = enabled) }
    }

    fun onHomeMenuLabelsVisibilitySelected(enabled: Boolean) {
        if (enabled == _uiState.value.isHomeMenuLabelsEnabled) return
        preferencesStore.writeHomeMenuLabelsEnabled(enabled)
        _homeMenuLabelsVisibilityEvents.tryEmit(enabled)
        _uiState.update { it.copy(isHomeMenuLabelsEnabled = enabled) }
    }

    fun onWatchedMarkingModeSelected(mode: WatchedMarkingMode) {
        if (mode == _uiState.value.watchedMarkingMode) return
        preferencesStore.writeWatchedMarkingMode(mode)
        _uiState.update { it.copy(watchedMarkingMode = mode) }
    }

    fun onTorrServeUsernameChanged(value: String) { _uiState.update { it.copy(torrServeUsername = value) } }
    fun onTorrServePasswordChanged(value: String) { _uiState.update { it.copy(torrServePassword = value) } }

    fun onTorrServeBaseUrlChanged(value: String) {
        _uiState.update { it.copy(torrServeBaseUrl = value, torrServeStatusText = null) }
    }

    fun onSaveTorrServeBaseUrlClick() {
        val draft = _uiState.value
        val normalized = normalizeTorrServeBaseUrl(draft.torrServeBaseUrl)
        if (normalized == null) {
            _uiState.update { it.copy(torrServeStatusText = "Неверный адрес TorrServe") }
            return
        }
        if (torrServeSaveJob?.isActive == true) return
        torrServeSaveJob = viewModelScope.launch(ioDispatcher) {
            val saved = preferencesStore.writeTorrServeCredentials(draft.torrServeUsername.trim(), draft.torrServePassword)
            if (saved) preferencesStore.writeTorrServeBaseUrl(normalized)
            _uiState.update {
                it.copy(
                    torrServeBaseUrl = if (saved && it.torrServeBaseUrl == draft.torrServeBaseUrl) normalized else it.torrServeBaseUrl,
                    torrServeStatusText = if (saved) "Адрес сохранен" else "Не удалось сохранить данные TorrServe",
                )
            }
        }
    }

    fun onResetTorrServeBaseUrlClick() {
        preferencesStore.resetTorrServeBaseUrl()
        _uiState.update {
            it.copy(
                torrServeBaseUrl = preferencesStore.readTorrServeBaseUrl(),
            torrServeUsername = preferencesStore.readTorrServeUsername(),
            torrServePassword = preferencesStore.readTorrServePassword(),
                torrServeStatusText = "Адрес сброшен",
            )
        }
    }

    fun onAutomaticMirrorChanged(enabled: Boolean) {
        preferencesStore.writeAutomaticLostFilmMirror(enabled)
        LostFilmBaseUrl.setAutomatic(enabled)
        _uiState.update { it.copy(automaticMirror = enabled, lostFilmHostStatusText = null) }
    }

    fun onLostFilmMirrorSelected(url: String) {
        if (url !in LostFilmBaseUrl.MIRRORS || url == preferencesStore.readLostFilmBaseUrl() || mirrorJob?.isActive == true) return
        mirrorJob = viewModelScope.launch(ioDispatcher) {
            if (authRepository?.hasSavedSession() == true) {
                _uiState.update { it.copy(lostFilmHostStatusText = "Чтобы сменить зеркало, выйдите из LostFilm") }
                return@launch
            }
            var saved = preferencesStore.commitLostFilmBaseUrl(url)
            for (pause in listOf(200L, 400L)) {
                if (saved) break
                kotlinx.coroutines.delay(pause)
                saved = preferencesStore.commitLostFilmBaseUrl(url)
            }
            if (saved) LostFilmBaseUrl.set(url)
            _uiState.update {
                it.copy(
                    lostFilmHost = preferencesStore.readLostFilmBaseUrl(),
                    lostFilmHostStatusText = if (saved) "Адрес сохранен" else "Не удалось сохранить адрес",
                )
            }
        }
    }

    fun onCheckTorrServeClick(requestNetworkAccess: suspend (String) -> Boolean) {
        if (torrServeCheckJob?.isActive == true) return
        val draft = _uiState.value
        val address = normalizeTorrServeBaseUrl(draft.torrServeBaseUrl)
        if (address == null) {
            _uiState.update { it.copy(torrServeStatusText = "Неверный адрес TorrServe") }
            return
        }
        if (address != normalizeTorrServeBaseUrl(preferencesStore.readTorrServeBaseUrl()) ||
            draft.torrServeUsername.trim() != preferencesStore.readTorrServeUsername() ||
            draft.torrServePassword != preferencesStore.readTorrServePassword()
        ) {
            _uiState.update { it.copy(torrServeStatusText = "Сохраните настройки TorrServe перед проверкой") }
            return
        }
        torrServeCheckJob = viewModelScope.launch(ioDispatcher) {
            if (!requestNetworkAccess(address)) {
                _uiState.update {
                    it.copy(torrServeStatusText = TORRSERVE_LAN_DENIED)
                }
                return@launch
            }
            _uiState.update { it.copy(isCheckingTorrServe = true, torrServeStatusText = "Проверяем TorrServe...") }
            val result = runCatching {
                torrServeEndpointChecker.check(address)
            }.getOrNull()
            _uiState.update {
                if (normalizeTorrServeBaseUrl(it.torrServeBaseUrl) != address ||
                    it.torrServeUsername != draft.torrServeUsername ||
                    it.torrServePassword != draft.torrServePassword
                ) {
                    return@update it.copy(isCheckingTorrServe = false, torrServeStatusText = null)
                }
                val message = when {
                    result == null -> "Не удалось проверить TorrServe"
                    result.normalizedBaseUrl == null -> "Неверный адрес TorrServe"
                    result.requiresAuthentication -> "TorrServe требует логин и пароль"
                    result.credentialsRejected -> "TorrServe отклонил сохранённый логин или пароль"
                    result.unexpectedResponse -> "Ответ не похож на TorrServe. Проверьте адрес и порт"
                    result.isEndpointReachable -> "TorrServe доступен" + (result.elapsedMs?.let { " · $it мс" } ?: "")
                    result.isAppInstalled -> "Приложение найдено, HTTP недоступен"
                    else -> "TorrServe недоступен"
                }
                it.copy(
                    torrServeStatusText = message,
                    isCheckingTorrServe = false,
                )
            }
        }
    }






    fun onCheckForUpdatesClick() {
        val now = System.currentTimeMillis()
        if (now - lastCheckTimestamp < debounceIntervalMs) return
        lastCheckTimestamp = now
        refreshUpdateInfo()
    }

    fun onInstallUpdateFailed() {
        _uiState.update {
            it.copy(
                statusText = INSTALL_UPDATE_FAILED_MESSAGE,
                isDownloadingUpdate = false,
                installDownloadProgress = null,
            )
        }
    }

    fun onInstallDownloadProgress(isDownloading: Boolean) {
        _uiState.update {
            it.copy(
                isDownloadingUpdate = isDownloading,
                installDownloadProgress = if (isDownloading) it.installDownloadProgress else null,
                statusText = if (isDownloading) DOWNLOADING_UPDATE_MESSAGE else it.statusText,
            )
        }
    }

    private fun onInstallDownloadProgress(progress: Int) {
        _uiState.update {
            it.copy(
                isDownloadingUpdate = true,
                installDownloadProgress = progress.coerceIn(0, 100),
                statusText = "$DOWNLOADING_UPDATE_MESSAGE ${progress.coerceIn(0, 100)}%",
            )
        }
    }

    fun installUpdate(apkUrl: String) {
        if (installJob?.isActive == true) return
        _uiState.update {
            it.copy(
                statusText = "$DOWNLOADING_UPDATE_MESSAGE 0%",
                isDownloadingUpdate = true,
                installDownloadProgress = 0,
            )
        }
        installJob = viewModelScope.launch(ioDispatcher) {
            try {
                onInstallDownloadProgress(true)
                val launched = releaseApkLauncher.launch(
                    apkUrl = apkUrl,
                    onDownloadingChange = { onInstallDownloadProgress(it) },
                    onDownloadProgress = { onInstallDownloadProgress(it) },
                )
                if (launched) {
                    _uiState.update {
                        it.copy(
                            statusText = INSTALLER_OPENED_MESSAGE,
                            isDownloadingUpdate = false,
                            installDownloadProgress = null,
                        )
                    }
                } else {
                    onInstallUpdateFailed()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                onInstallUpdateFailed()
            } finally {
                installJob = null
            }
        }
    }

    private fun refreshUpdateInfo() {
        val requestToken = ++refreshRequestToken
        activeRefreshJob?.cancel()
        _uiState.update {
            it.copy(
                statusText = CHECKING_UPDATES_MESSAGE,
                isCheckingForUpdates = true,
                isDownloadingUpdate = false,
                installDownloadProgress = null,
            )
        }
        activeRefreshJob = viewModelScope.launch(ioDispatcher) {
            val result = appUpdateCoordinator.refreshSavedUpdateState()
            if (refreshRequestToken == requestToken) {
                _uiState.update { it.toCheckedState(result) }
            }
        }
    }

    constructor(
        preferencesStore: PlaybackPreferencesStore,
        appUpdateCoordinator: AppUpdateCoordinator,
        homeChannelSyncManager: HomeChannelSyncManager,
        homeChannelBackgroundScheduler: HomeChannelBackgroundScheduler,
        appUpdateBackgroundScheduler: AppUpdateBackgroundScheduler,
        releaseApkLauncher: ReleaseApkLauncher,
        torrServeEndpointChecker: TorrServeEndpointChecker,
        cacheCleaner: LocalCacheCleaner,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        debounceIntervalMs: Long,
    ) : this(
        preferencesStore = preferencesStore,
        appUpdateCoordinator = appUpdateCoordinator,
        homeChannelSyncManager = homeChannelSyncManager,
        homeChannelBackgroundScheduler = homeChannelBackgroundScheduler,
        appUpdateBackgroundScheduler = appUpdateBackgroundScheduler,
        releaseApkLauncher = releaseApkLauncher,
        torrServeEndpointChecker = torrServeEndpointChecker,
        cacheCleaner = cacheCleaner,
        ioDispatcher = ioDispatcher,
    ) {
        this.debounceIntervalMs = debounceIntervalMs
    }
}

private fun SettingsUiState.toCheckedState(result: AppUpdateRefreshResult): SettingsUiState = when (result) {
    is AppUpdateRefreshResult.UpToDate -> copy(
        installedVersionText = result.installedVersion, savedAppUpdate = null,
        latestVersionText = result.installedVersion, statusText = "Установлена последняя версия",
        isCheckingForUpdates = false, isDownloadingUpdate = false, installDownloadProgress = null, installUrl = null,
    )
    is AppUpdateRefreshResult.UpdateSaved -> copy(
        savedAppUpdate = result.savedUpdate.copy(manuallyChecked = true),
        latestVersionText = result.savedUpdate.latestVersion, statusText = "Доступно обновление",
        isCheckingForUpdates = false, isDownloadingUpdate = false, installDownloadProgress = null, installUrl = result.savedUpdate.apkUrl,
    )
    is AppUpdateRefreshResult.FailedKeptPrevious -> copy(
        installedVersionText = result.installedVersion, statusText = result.message,
        isCheckingForUpdates = false, isDownloadingUpdate = false, installDownloadProgress = null,
    )
    is AppUpdateRefreshResult.FailedEmpty -> copy(
        installedVersionText = result.installedVersion, savedAppUpdate = null,
        latestVersionText = null, statusText = result.message,
        isCheckingForUpdates = false, isDownloadingUpdate = false, installDownloadProgress = null, installUrl = null,
    )
}

private const val CHECKING_UPDATES_MESSAGE = "Проверяем обновления..."
private const val DOWNLOADING_UPDATE_MESSAGE = "Скачивание обновления..."
private const val INSTALLER_OPENED_MESSAGE = "Открыт установщик обновления"
private const val INSTALL_UPDATE_FAILED_MESSAGE = "Не удалось открыть обновление."
private const val DEFAULT_DEBOUNCE_INTERVAL_MS = 1000L
