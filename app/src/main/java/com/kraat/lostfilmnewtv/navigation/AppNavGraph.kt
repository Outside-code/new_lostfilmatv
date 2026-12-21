package com.kraat.lostfilmnewtv.navigation

import com.kraat.lostfilmnewtv.SERIES_ONLY
import com.kraat.lostfilmnewtv.playback.season.EpisodePlaybackFailure
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dagger.hilt.android.EntryPointAccessors
import com.kraat.lostfilmnewtv.di.AppGraphEntryPoint
import com.kraat.lostfilmnewtv.platform.torrserve.TorrServeOpenResult
import com.kraat.lostfilmnewtv.playback.history.ContinueWatchingResult
import com.kraat.lostfilmnewtv.playback.history.PlaybackHistoryEntry
import com.kraat.lostfilmnewtv.playback.history.latestUnfinishedSeriesEpisode
import com.kraat.lostfilmnewtv.playback.history.prepareEpisodeResume
import com.kraat.lostfilmnewtv.playback.history.releaseKey
import com.kraat.lostfilmnewtv.playback.history.forViewer
import com.kraat.lostfilmnewtv.playback.history.toPlaybackHistoryEntry
import com.kraat.lostfilmnewtv.playback.season.SeasonPlayerActivity
import com.kraat.lostfilmnewtv.playback.season.openSeriesTrailer
import com.kraat.lostfilmnewtv.data.model.FavoriteMutationResult
import com.kraat.lostfilmnewtv.data.model.ReleaseDetails
import com.kraat.lostfilmnewtv.data.model.ReleaseSummary
import com.kraat.lostfilmnewtv.data.model.toCardPreview
import com.kraat.lostfilmnewtv.ui.details.DetailsTorrentRowUiModel
import com.kraat.lostfilmnewtv.ui.auth.AuthScreen
import com.kraat.lostfilmnewtv.ui.auth.AuthUiState
import com.kraat.lostfilmnewtv.ui.auth.AuthViewModel
import com.kraat.lostfilmnewtv.ui.details.DetailsRoute
import com.kraat.lostfilmnewtv.ui.guide.SeriesGuideRoute
import com.kraat.lostfilmnewtv.ui.history.PlaybackHistoryScreen
import com.kraat.lostfilmnewtv.ui.home.HomeScreen
import com.kraat.lostfilmnewtv.ui.home.HomePosterAction
import com.kraat.lostfilmnewtv.ui.home.HomePosterActionsDialog
import com.kraat.lostfilmnewtv.ui.overview.MovieOverviewRoute
import com.kraat.lostfilmnewtv.ui.overview.SeriesOverviewRoute
import com.kraat.lostfilmnewtv.ui.search.SearchRoute
import com.kraat.lostfilmnewtv.ui.home.HomeViewModel
import com.kraat.lostfilmnewtv.ui.home.NavItem
import com.kraat.lostfilmnewtv.ui.schedule.ScheduleRoute
import com.kraat.lostfilmnewtv.ui.settings.SettingsRoute
import com.kraat.lostfilmnewtv.ui.settings.SettingsSection
import com.kraat.lostfilmnewtv.ui.settings.SettingsViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private const val HOME_WATCHED_DETAILS_URL_KEY = "home.watched_details_url"
private const val HOME_WATCHED_CHANGED_STATE_KEY = "home.watched_changed_state"
private const val HOME_FAVORITE_CHANGED_DETAILS_URL_KEY = "home.favorite_changed_details_url"
private const val HOME_FAVORITE_CHANGED_STATE_KEY = "home.favorite_changed_state"

@Composable
fun AppNavGraph(initialDetailsUrl: String? = null, backupUri: Uri? = null) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val appContext = context.applicationContext
    val appGraphEntryPoint = remember(appContext) {
        EntryPointAccessors.fromApplication(appContext, AppGraphEntryPoint::class.java)
    }

    suspend fun openEpisodePlayer(
        details: ReleaseDetails,
        torrent: DetailsTorrentRowUiModel,
        startPositionMs: Long = 0L,
    ): Boolean {
        return try {
            val playlist = appGraphEntryPoint.seasonPlaybackCoordinator().prepareEpisode(details, torrent)
            context.startActivity(SeasonPlayerActivity.episodeIntent(context, playlist, startPositionMs))
            true
        } catch (error: CancellationException) {
            throw error
        } catch (failure: EpisodePlaybackFailure) {
            if (SERIES_ONLY) throw failure
            false
        } catch (_: Exception) {
            false
        }
    }

    // AuthViewModel scoped to the NavHost — один экземпляр на весь граф
    val authViewModel: AuthViewModel = hiltViewModel()
    val authState by authViewModel.uiState.collectAsStateWithLifecycle()
    val isAuthenticated = authState is AuthUiState.Authenticated
    val historyStore = appGraphEntryPoint.playbackHistoryStore()
    val viewer by authViewModel.watchOwner.collectAsStateWithLifecycle()
    val storedHistory by historyStore.entries.collectAsStateWithLifecycle()
    val playbackHistory = remember(storedHistory, viewer) { storedHistory.forViewer(viewer) }
    var isContinuingWatching by remember { mutableStateOf(false) }
    var pendingBackupUri by remember(backupUri) { mutableStateOf(backupUri) }
    var cardPreview by remember { mutableStateOf<ReleaseDetails?>(null) }

    fun previewFor(url: String?): ReleaseDetails? =
        cardPreview?.takeIf { url?.releaseKey() == it.detailsUrl.releaseKey() }

    LaunchedEffect(backupUri) {
        if (backupUri != null) {
            navController.navigate(AppDestination.Settings.createRoute(SettingsSection.BACKUP.name)) {
                launchSingleTop = true
            }
        }
    }

    suspend fun resumeWatching(entry: PlaybackHistoryEntry, report: (String) -> Unit = {
        Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
    }) {
        if (isContinuingWatching) return
        if (authState !is AuthUiState.Authenticated) {
            navController.navigate(AppDestination.Auth.createRoute(autoStart = true))
            return
        }
        isContinuingWatching = true
        val message = try {
            when (val next = appGraphEntryPoint.lostFilmRepository().prepareEpisodeResume(
                entry,
                appGraphEntryPoint.playbackPreferencesStore(),
                appGraphEntryPoint.torrServeLinkBuilder()::supportsSource,
            )) {
                is ContinueWatchingResult.Unavailable -> next.message
                is ContinueWatchingResult.Ready -> {
                    val details = next.details
                    if (openEpisodePlayer(details, next.torrent, next.positionMs)) {
                        null
                    } else if (SERIES_ONLY) {
                        "Не удалось открыть выбранную серию. Проверьте TorrServe."
                    } else when (appGraphEntryPoint.torrServeActionHandler().open(
                        context, next.torrent.url, details.titleRu, details.posterUrl,
                    )) {
                        TorrServeOpenResult.Success -> {
                            historyStore.recordLaunch(
                                details.toPlaybackHistoryEntry(System.currentTimeMillis())
                                    .copy(positionMs = next.positionMs.takeIf { it > 0 }),
                            )
                            "Открыто во внешнем плеере. Продолжение зависит от его истории."
                        }
                        TorrServeOpenResult.Unavailable -> "Не удалось подключиться к TorrServe"
                        TorrServeOpenResult.LaunchError -> "Не удалось открыть TorrServe"
                    }
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (failure: EpisodePlaybackFailure) {
            failure.displayText
        } catch (_: Exception) {
            "Не удалось продолжить просмотр"
        } finally {
            isContinuingWatching = false
        }
        if (message != null) report(message)
    }

    LaunchedEffect(initialDetailsUrl) {
        initialDetailsUrl?.takeIf { it.isNotBlank() && (!SERIES_ONLY || it.releaseKey().startsWith("/series/")) }?.let { url ->
            navController.navigate(releaseRoute(url, isAuthenticated)) {
                launchSingleTop = true
            }
        }
    }

    NavHost(navController = navController, startDestination = AppDestination.Home.route) {

        // ── Home ──────────────────────────────────────────────────────────────
        composable(AppDestination.Home.route) { backStackEntry ->
            val homeViewModel: HomeViewModel = hiltViewModel()
            val state by homeViewModel.uiState.collectAsStateWithLifecycle()
            val savedAppUpdate by homeViewModel.savedAppUpdate.collectAsStateWithLifecycle()
            val selectedNavItem by homeViewModel.selectedNavItem.collectAsStateWithLifecycle()
            val homeScope = rememberCoroutineScope()
            var quickActionsItem by remember { mutableStateOf<ReleaseSummary?>(null) }
            var quickActionJob by remember { mutableStateOf<Job?>(null) }
            var updateInstallJob by remember { mutableStateOf<Job?>(null) }
            var isUpdateDownloading by remember { mutableStateOf(false) }
            var updateDownloadProgress by remember { mutableStateOf<Int?>(null) }

            val watchedDetailsUrl by backStackEntry.savedStateHandle
                .getStateFlow<String?>(HOME_WATCHED_DETAILS_URL_KEY, null)
                .collectAsStateWithLifecycle()
            val watchedChangedState by backStackEntry.savedStateHandle
                .getStateFlow<Boolean?>(HOME_WATCHED_CHANGED_STATE_KEY, null)
                .collectAsStateWithLifecycle()
            val favoriteChangedDetailsUrl by backStackEntry.savedStateHandle
                .getStateFlow<String?>(HOME_FAVORITE_CHANGED_DETAILS_URL_KEY, null)
                .collectAsStateWithLifecycle()
            val favoriteChangedState by backStackEntry.savedStateHandle
                .getStateFlow<Boolean?>(HOME_FAVORITE_CHANGED_STATE_KEY, null)
                .collectAsStateWithLifecycle()

            LaunchedEffect(Unit) { homeViewModel.onStart() }
            LaunchedEffect(isAuthenticated) { homeViewModel.prefetchSelectedCard(isAuthenticated) }

            LaunchedEffect(watchedDetailsUrl, watchedChangedState) {
                val url = watchedDetailsUrl
                val isWatched = watchedChangedState
                if (url != null && isWatched != null) {
                    homeViewModel.onItemWatchedStateChanged(url, isWatched)
                    backStackEntry.savedStateHandle[HOME_WATCHED_DETAILS_URL_KEY] = null
                    backStackEntry.savedStateHandle[HOME_WATCHED_CHANGED_STATE_KEY] = null
                }
            }
            LaunchedEffect(favoriteChangedDetailsUrl, favoriteChangedState) {
                val url = favoriteChangedDetailsUrl
                val isFav = favoriteChangedState
                if (url != null && isFav != null) {
                    homeViewModel.onFavoriteStateChanged(url, isFav)
                    backStackEntry.savedStateHandle[HOME_FAVORITE_CHANGED_DETAILS_URL_KEY] = null
                    backStackEntry.savedStateHandle[HOME_FAVORITE_CHANGED_STATE_KEY] = null
                }
            }

            HomeScreen(
                state = state,
                onWarmSeries = homeViewModel::warmSeriesCatalog,
                filterPreferences = appGraphEntryPoint.playbackPreferencesStore(),
                focusStateFlow = homeViewModel.focusState,
                onItemFocused = homeViewModel::onItemFocused,
                onModeSelected = homeViewModel::onModeSelected,
                onCatalogSortChanged = homeViewModel::onCatalogSortChanged,
                onSeriesStatusChanged = homeViewModel::onSeriesStatusChanged,
                onOpenDetails = { url ->
                    cardPreview = state.modeData(state.selectedMode).items
                        .firstOrNull { it.detailsUrl == url }?.toCardPreview()
                    homeViewModel.onNavItemSelected(NavItem.HOME)
                    navController.navigate(releaseRoute(url, isAuthenticated))
                },
                onOpenSeriesGuide = { url ->
                    cardPreview = state.modeData(state.selectedMode).items
                        .firstOrNull { it.detailsUrl == url }?.toCardPreview()
                    homeViewModel.onNavItemSelected(NavItem.HOME)
                    navController.navigate(AppDestination.SeriesGuide.createRoute(url))
                },
                onEndReached = homeViewModel::onEndReached,
                onRetry = homeViewModel::onRetry,
                onPagingRetry = homeViewModel::onPagingRetry,
                onResume = homeViewModel::onResume,
                selectedNavItem = selectedNavItem,
                onNavItemSelected = homeViewModel::onNavItemSelected,
                onNavItemLongClick = { navItem ->
                    homeViewModel.onNavItemSelected(navItem)
                    when (navItem) {
                        NavItem.SEARCH -> navController.navigate(AppDestination.Search.route)
                        NavItem.SCHEDULE -> navController.navigate(AppDestination.Schedule.route)
                        NavItem.SETTINGS -> navController.navigate(AppDestination.Settings.createRoute())
                        else -> Unit
                    }
                },
                onAuthClick = {
                    if (isAuthenticated) authViewModel.logout()
                    else navController.navigate(AppDestination.Auth.createRoute())
                },
                onSearchClick = { navController.navigate(AppDestination.Search.route) },
                onScheduleClick = { navController.navigate(AppDestination.Schedule.route) },
                onHistoryClick = { navController.navigate(AppDestination.PlaybackHistory.route) },
                onContinueWatching = {
                    playbackHistory.latestUnfinishedSeriesEpisode()?.let { entry ->
                        homeScope.launch { resumeWatching(entry) }
                    }
                },
                playbackHistory = playbackHistory,
                isContinuingWatching = isContinuingWatching,
                onPosterActionsClick = { item ->
                    if (quickActionJob?.isActive != true) quickActionsItem = item
                },
                onSettingsClick = { navController.navigate(AppDestination.Settings.createRoute()) },
                onUpdateClick = {
                    val apkUrl = savedAppUpdate?.apkUrl
                    if (!apkUrl.isNullOrBlank() && updateInstallJob?.isActive != true) {
                        updateInstallJob = scope.launch {
                            try {
                                appGraphEntryPoint.releaseApkLauncher().launch(
                                    apkUrl = apkUrl,
                                    onDownloadingChange = { isDownloading ->
                                        isUpdateDownloading = isDownloading
                                        if (isDownloading) {
                                            updateDownloadProgress = null
                                        }
                                    },
                                    onDownloadProgress = { progress ->
                                        updateDownloadProgress = progress
                                    },
                                )
                            } finally {
                                isUpdateDownloading = false
                                updateDownloadProgress = null
                                updateInstallJob = null
                            }
                        }
                    }
                },
                isAuthenticated = isAuthenticated,
                savedAppUpdate = savedAppUpdate,
                isUpdateDownloading = isUpdateDownloading,
                updateDownloadProgress = updateDownloadProgress,
            )

            quickActionsItem?.let { item ->
                HomePosterActionsDialog(
                    item = item,
                    onDismiss = { quickActionsItem = null },
                    onAction = { action ->
                        quickActionsItem = null
                        if (quickActionJob?.isActive == true) return@HomePosterActionsDialog
                        if (action != HomePosterAction.OpenTrailer && authState !is AuthUiState.Authenticated) {
                            navController.navigate(AppDestination.Auth.createRoute(autoStart = true))
                            return@HomePosterActionsDialog
                        }
                        quickActionJob = homeScope.launch {
                            val message = try {
                                when (action) {
                                    HomePosterAction.AddFavorite -> when (val result =
                                        homeViewModel.addPosterSeriesToFavorites(item.detailsUrl)
                                    ) {
                                        FavoriteMutationResult.Updated -> "Добавлено в избранное"
                                        FavoriteMutationResult.NoOp -> "Сериал уже в избранном"
                                        is FavoriteMutationResult.RequiresLogin -> {
                                            navController.navigate(AppDestination.Auth.createRoute(autoStart = true))
                                            null
                                        }
                                        is FavoriteMutationResult.Error -> result.message
                                    }
                                    HomePosterAction.OpenTrailer -> {
                                        val url = appGraphEntryPoint.lostFilmRepository().loadSeriesTrailer(item.detailsUrl)
                                        if (url == null) {
                                            "Трейлер пока недоступен"
                                        } else {
                                            openSeriesTrailer(context, item.titleRu, url)
                                            null
                                        }
                                    }
                                    HomePosterAction.MarkWatched -> {
                                        if (homeViewModel.markPosterEpisodeWatched(item.detailsUrl)) {
                                            historyStore.markCompleted(item.detailsUrl)
                                            homeViewModel.onItemWatchedStateChanged(item.detailsUrl, true)
                                            "Серия отмечена просмотренной"
                                        } else {
                                            "Не удалось обновить статус просмотра"
                                        }
                                    }
                                }
                            } catch (error: CancellationException) {
                                throw error
                            } catch (_: Exception) {
                                "Не удалось выполнить действие"
                            }
                            if (message != null) Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            }
        }

        // ── Details ───────────────────────────────────────────────────────────
        composable(
            route = AppDestination.Details.route,
            arguments = listOf(
                navArgument(AppDestination.Details.detailsUrlArg) { type = NavType.StringType },
                navArgument(AppDestination.Details.isAuthenticatedArg) { type = NavType.BoolType; defaultValue = true },
            ),
        ) { backStackEntry ->
            val detailsUrl = Uri.decode(
                backStackEntry.arguments?.getString(AppDestination.Details.detailsUrlArg).orEmpty(),
            )
            DetailsRoute(
                detailsUrl = detailsUrl,
                initialPreview = previewFor(detailsUrl),
                isAuthenticated = isAuthenticated,
                preferredPlaybackQuality = appGraphEntryPoint.playbackPreferencesStore().readDefaultQuality(),
                watchedMarkingMode = appGraphEntryPoint.playbackPreferencesStore().readWatchedMarkingMode(),
                actionHandler = appGraphEntryPoint.torrServeActionHandler(),
                linkBuilder = appGraphEntryPoint.torrServeLinkBuilder(),
                onPlaybackLaunched = appGraphEntryPoint.playbackHistoryStore()::recordLaunch,
                openEpisodePlayer = { details, torrent -> openEpisodePlayer(details, torrent) },
                onWatchedStateChanged = { url, isWatched ->
                    navController.previousBackStackEntry?.savedStateHandle?.set(HOME_WATCHED_DETAILS_URL_KEY, url)
                    navController.previousBackStackEntry?.savedStateHandle?.set(HOME_WATCHED_CHANGED_STATE_KEY, isWatched)
                },
                onFavoriteContentChanged = { url, isFav ->
                    navController.previousBackStackEntry?.savedStateHandle?.set(HOME_FAVORITE_CHANGED_DETAILS_URL_KEY, url)
                    navController.previousBackStackEntry?.savedStateHandle?.set(HOME_FAVORITE_CHANGED_STATE_KEY, isFav)
                },
                onOpenMovieOverview = { url -> navController.navigate(AppDestination.MovieOverview.createRoute(url)) },
                onOpenSeriesOverview = { url -> navController.navigate(AppDestination.SeriesOverview.createRoute(url)) },
                onOpenSeriesGuide = { url -> navController.navigate(AppDestination.SeriesGuide.createRoute(url)) },
                onAuthClick = { navController.navigate(AppDestination.Auth.createRoute(autoStart = true)) },
                onChannelContentChanged = appGraphEntryPoint.homeChannelSyncManager()::syncNow,
            )
        }

        // ── Series Overview ───────────────────────────────────────────────────
        composable(
            route = AppDestination.SeriesOverview.route,
            arguments = listOf(
                navArgument(AppDestination.SeriesOverview.detailsUrlArg) { type = NavType.StringType },
            ),
        ) { entry ->
            val history = playbackHistory
            val routeScope = rememberCoroutineScope()
            SeriesOverviewRoute(
                initialPreview = previewFor(entry.arguments?.getString(AppDestination.SeriesOverview.detailsUrlArg)),
                playbackHistory = history,
                isResumingEpisode = isContinuingWatching,
                onResumeEpisode = { entry -> routeScope.launch { resumeWatching(entry) } },
            )
        }

        // ── Movie Overview ───────────────────────────────────────────────────
        composable(
            route = AppDestination.MovieOverview.route,
            arguments = listOf(
                navArgument(AppDestination.MovieOverview.detailsUrlArg) { type = NavType.StringType },
            ),
        ) { entry ->
            MovieOverviewRoute(
                initialPreview = previewFor(entry.arguments?.getString(AppDestination.MovieOverview.detailsUrlArg)),
            )
        }

        // ── Series Guide ──────────────────────────────────────────────────────
        composable(
            route = AppDestination.SeriesGuide.route,
            enterTransition = { androidx.compose.animation.EnterTransition.None },
            arguments = listOf(
                navArgument(AppDestination.SeriesGuide.detailsUrlArg) { type = NavType.StringType },
            ),
        ) { entry ->
            val history = playbackHistory
            val routeScope = rememberCoroutineScope()
            var launchMessage by remember { mutableStateOf<String?>(null) }
            SeriesGuideRoute(
                launchMessage = launchMessage,
                clearMessage = { launchMessage = null },
                isAuthenticated = isAuthenticated,
                initialPreview = previewFor(entry.arguments?.getString(AppDestination.SeriesGuide.detailsUrlArg)),
                playbackHistory = history,
                isResumingEpisode = isContinuingWatching,
                onResumeEpisode = { entry -> routeScope.launch { resumeWatching(entry) } },
                onOpenAuth = { navController.navigate(AppDestination.Auth.createRoute(autoStart = true)) },
                onFavoriteChanged = { url, isFav ->
                    navController.previousBackStackEntry?.savedStateHandle?.set(HOME_FAVORITE_CHANGED_DETAILS_URL_KEY, url)
                    navController.previousBackStackEntry?.savedStateHandle?.set(HOME_FAVORITE_CHANGED_STATE_KEY, isFav)
                },
                onHome = { navController.popBackStack(AppDestination.Home.route, false) },
                onPlayEpisode = { url ->
                    val saved = history.firstOrNull { it.key == url.releaseKey() && !it.completed }
                    val episode = saved?.copy(detailsUrl = url)
                        ?: PlaybackHistoryEntry(detailsUrl = url, title = "", startedAt = System.currentTimeMillis())
                    launchMessage = null
                    routeScope.launch { resumeWatching(episode) { launchMessage = it } }
                },
            )
        }

        // ── Search ───────────────────────────────────────────────────────────
        composable(AppDestination.Search.route) {
            SearchRoute(
                onOpenItem = { item ->
                    cardPreview = item.toCardPreview()
                    when (item.kind) {
                        com.kraat.lostfilmnewtv.data.model.ReleaseKind.SERIES -> {
                            navController.navigate(AppDestination.SeriesGuide.createRoute(item.targetUrl))
                        }
                        com.kraat.lostfilmnewtv.data.model.ReleaseKind.MOVIE -> {
                            navController.navigate(AppDestination.Details.createRoute(item.targetUrl, isAuthenticated))
                        }
                    }
                },
            )
        }

        // ── Schedule ─────────────────────────────────────────────────────────
        composable(AppDestination.Schedule.route) {
            ScheduleRoute(
                isAuthenticated = isAuthenticated,
                onOpenItem = { item ->
                    when (item.kind) {
                        com.kraat.lostfilmnewtv.data.model.ReleaseKind.SERIES -> {
                            navController.navigate(AppDestination.SeriesGuide.createRoute(item.targetUrl))
                        }
                        com.kraat.lostfilmnewtv.data.model.ReleaseKind.MOVIE -> {
                            navController.navigate(AppDestination.Details.createRoute(item.targetUrl, isAuthenticated))
                        }
                    }
                },
            )
        }

        composable(AppDestination.PlaybackHistory.route) {
            val entries = playbackHistory
            val visibleEntries = remember(entries) {
                if (SERIES_ONLY) entries.filter { it.key.startsWith("/series/") } else entries
            }
            PlaybackHistoryScreen(
                entries = visibleEntries,
                guideCache = if (SERIES_ONLY) appGraphEntryPoint.catalogPageCache() else null,
            ) { url ->
                navController.navigate(releaseRoute(url, isAuthenticated))
            }
        }

        // ── Settings ──────────────────────────────────────────────────────────
        composable(
            route = AppDestination.Settings.route,
            arguments = listOf(
                navArgument("section") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { backStackEntry ->
            val sectionArg = backStackEntry.arguments?.getString("section")
            val homeBackStack = remember(backStackEntry) {
                runCatching {
                    navController.getBackStackEntry(AppDestination.Home.route)
                }.getOrNull()
            }
            val homeViewModel: HomeViewModel? = homeBackStack?.let { hiltViewModel(it) }
            val settingsViewModel: SettingsViewModel = hiltViewModel()

            LaunchedEffect(settingsViewModel, homeViewModel) {
                if (homeViewModel == null) return@LaunchedEffect
                settingsViewModel.railVisibilityEvents.collect { isVisible ->
                    homeViewModel.onFavoritesRailVisibilityChanged(isVisible)
                }
            }
            LaunchedEffect(settingsViewModel, homeViewModel) {
                if (homeViewModel == null) return@LaunchedEffect
                settingsViewModel.homeMenuLabelsVisibilityEvents.collect { isVisible ->
                    homeViewModel.onHomeMenuLabelsVisibilityChanged(isVisible)
                }
            }
            LaunchedEffect(settingsViewModel, homeViewModel) {
                if (homeViewModel == null) return@LaunchedEffect
                settingsViewModel.homeModeVisibilityEvents.collect { (mode, isVisible) ->
                    homeViewModel.onHomeModeVisibilityChanged(mode, isVisible)
                }
            }

            SettingsRoute(
                viewModel = settingsViewModel,
                initialSection = sectionArg,
                initialBackupUri = pendingBackupUri.takeIf { sectionArg == SettingsSection.BACKUP.name },
                onInitialBackupRead = { pendingBackupUri = null },
                isAuthenticated = isAuthenticated,
                onNavigateBack = { navController.popBackStack() },
                onAuthClick = {
                    if (isAuthenticated) authViewModel.logout()
                    else navController.navigate(AppDestination.Auth.createRoute())
                },
            )
        }

        // ── Auth ──────────────────────────────────────────────────────────────
        composable(
            route = AppDestination.Auth.route,
            arguments = listOf(
                navArgument(AppDestination.Auth.autoStartArg) {
                    type = NavType.BoolType
                    defaultValue = true
                },
            ),
        ) { backStackEntry ->
            val autoStart = backStackEntry.arguments?.getBoolean(AppDestination.Auth.autoStartArg) ?: false
            AuthScreen(
                viewModel = authViewModel,
                autoStart = autoStart,
                onAuthComplete = { navController.popBackStack() },
                onNavigateBack = { navController.popBackStack() },
            )
        }
    }
}
