package com.kraat.lostfilmnewtv.ui.home
import androidx.compose.runtime.mutableIntStateOf
import com.kraat.lostfilmnewtv.ui.theme.LocalAppearance
import com.kraat.lostfilmnewtv.ui.theme.LostFilmAppearance
import com.kraat.lostfilmnewtv.ui.theme.titleFont
import androidx.compose.ui.platform.LocalLocale
import androidx.activity.compose.BackHandler
import com.kraat.lostfilmnewtv.data.model.CatalogSort
import com.kraat.lostfilmnewtv.playback.PlaybackPreferencesStore
import com.kraat.lostfilmnewtv.data.model.SeriesStatus
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import com.kraat.lostfilmnewtv.ui.components.rememberRussianDescription
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import com.kraat.lostfilmnewtv.ui.components.POSTER_CARD_HEIGHT
import com.kraat.lostfilmnewtv.ui.components.POSTER_CARD_WIDTH
import androidx.compose.ui.platform.LocalContext
import coil3.imageLoader
import com.kraat.lostfilmnewtv.SERIES_ONLY
import com.kraat.lostfilmnewtv.ui.guide.guideFrameUrl
import com.kraat.lostfilmnewtv.ui.components.posterSource
import com.kraat.lostfilmnewtv.ui.components.rememberPosterRequestFactory
import com.kraat.lostfilmnewtv.ui.components.rememberBackdropImageRequest
import com.kraat.lostfilmnewtv.ui.components.TvBackdrop
import com.kraat.lostfilmnewtv.data.parser.lostFilmBackdropUrl
import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import com.kraat.lostfilmnewtv.data.model.ReleaseSummary
import com.kraat.lostfilmnewtv.data.model.TmdbEpisodeOverviewSource
import com.kraat.lostfilmnewtv.playback.history.PlaybackHistoryEntry
import com.kraat.lostfilmnewtv.playback.history.releaseKey
import com.kraat.lostfilmnewtv.playback.history.latestUnfinishedSeriesEpisode
import java.time.LocalDate
import com.kraat.lostfilmnewtv.updates.SavedAppUpdate
import com.kraat.lostfilmnewtv.ui.components.ShimmerSkeletonBox
import com.kraat.lostfilmnewtv.ui.components.rememberShimmerSkeletonBrush
import com.kraat.lostfilmnewtv.ui.theme.BackgroundDeep
import com.kraat.lostfilmnewtv.ui.theme.BackgroundPrimary
import com.kraat.lostfilmnewtv.ui.theme.HomeAccentBlue
import com.kraat.lostfilmnewtv.ui.theme.HomeAccentGold
import com.kraat.lostfilmnewtv.ui.theme.FocusBorder
import com.kraat.lostfilmnewtv.ui.theme.HomePanelBorder
import com.kraat.lostfilmnewtv.ui.theme.HomePanelSurface
import com.kraat.lostfilmnewtv.ui.theme.HomePanelSurfaceStrong
import com.kraat.lostfilmnewtv.ui.theme.HomeStatusError
import com.kraat.lostfilmnewtv.ui.theme.HomeTextSecondary
import com.kraat.lostfilmnewtv.ui.theme.TextPrimary
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val HOME_PAGE_PREFETCH_DISTANCE = 16

@Composable
fun HomeScreen(
    state: HomeUiState = demoHomeUiState(),
    externalSelectedItemKey: String? = null,
    focusStateFlow: StateFlow<HomeFocusState>? = null,
    onItemFocused: (String) -> Unit = {},
    onModeSelected: (HomeFeedMode) -> Unit = {},
    onCatalogSortChanged: (CatalogSort) -> Unit = {},
    onSeriesStatusChanged: (SeriesStatus) -> Unit = {},
    onOpenDetails: (String) -> Unit = {},
    onOpenSeriesGuide: (String) -> Unit = onOpenDetails,
    onEndReached: () -> Unit = {},
    onSearchClick: () -> Unit = {},
    onScheduleClick: () -> Unit = {},
    onHistoryClick: () -> Unit = {},
    onSettingsClick: () -> Unit = {},
    onUpdateClick: () -> Unit = {},
    onAuthClick: () -> Unit = {},
    onRetry: () -> Unit = {},
    onPagingRetry: () -> Unit = {},
    onResume: () -> Unit = {},
    selectedNavItem: NavItem = NavItem.HOME,
    onNavItemSelected: (NavItem) -> Unit = {},
    onNavItemLongClick: (NavItem) -> Unit = {},
    isAuthenticated: Boolean = false,
    savedAppUpdate: SavedAppUpdate? = null,
    isUpdateDownloading: Boolean = false,
    updateDownloadProgress: Int? = null,
    onContinueWatching: (() -> Unit)? = null,
    isContinuingWatching: Boolean = false,
    playbackHistory: List<PlaybackHistoryEntry> = emptyList(),
    onPosterActionsClick: ((ReleaseSummary) -> Unit)? = null,
    filterPreferences: PlaybackPreferencesStore? = null,
    onWarmSeries: () -> Unit = {},
    onWarmShortFeed: () -> Unit = {},
) {
    val focusState by if (focusStateFlow != null) {
        focusStateFlow.collectAsStateWithLifecycle()
    } else {
        remember { mutableStateOf(HomeFocusState(selectedItemKey = externalSelectedItemKey)) }
    }
    val resolvedExternalSelectedItemKey = focusState.selectedItemKey

    val lifecycleOwner = LocalLifecycleOwner.current
    val resumeEpisode = remember(playbackHistory) { playbackHistory.latestUnfinishedSeriesEpisode() }
    val markedKeys = remember(playbackHistory) {
        playbackHistory.filter { it.watchedBy != null }.mapTo(hashSetOf()) { it.key }
    }
    val seriesWithNewEpisodes = if (state.selectedMode == HomeFeedMode.FavoriteSeries) {
        val today = LocalDate.now()
        remember(state.items, playbackHistory, today) {
            val completed = playbackHistory.filter { it.completed }.mapTo(mutableSetOf()) { it.key }
            state.items.seriesWithNewEpisodes(today, completed + markedKeys)
        }
    } else {
        emptySet()
    }
    val activeModeData = state.modeData(state.selectedMode)
    var newWatchFilter by rememberSaveable {
        mutableStateOf(filterPreferences?.readReleaseWatchFilter(HomeFeedMode.AllNew) ?: ReleaseWatchFilter.All)
    }
    var favoriteWatchFilter by rememberSaveable {
        mutableStateOf(filterPreferences?.readReleaseWatchFilter(HomeFeedMode.Favorites) ?: ReleaseWatchFilter.All)
    }
    var newFavoritesOnly by rememberSaveable { mutableStateOf(filterPreferences?.readFavoriteSeriesNewOnly() == true) }
    val watchFilter = if (state.selectedMode == HomeFeedMode.Favorites) favoriteWatchFilter else newWatchFilter
    val activeItems = remember(activeModeData.items, activeModeData.previewCount, state.selectedMode, watchFilter, newFavoritesOnly, seriesWithNewEpisodes, markedKeys) {
        when (state.selectedMode) {
            HomeFeedMode.AllNew, HomeFeedMode.Favorites -> {
                // Provisional episodes have no account-specific watched state.
                val source = if (watchFilter == ReleaseWatchFilter.All || activeModeData.previewCount == 0) {
                    activeModeData.items
                } else activeModeData.items.dropLast(activeModeData.previewCount)
                val releases = if (markedKeys.isEmpty()) source else source.map {
                    if (!it.isWatched && it.detailsUrl.releaseKey() in markedKeys) it.copy(isWatched = true) else it
                }
                watchFilter.apply(releases)
            }
            HomeFeedMode.FavoriteSeries -> if (newFavoritesOnly) {
                activeModeData.items.filter { it.detailsUrl.seriesSlug() in seriesWithNewEpisodes }
            } else activeModeData.items
            else -> activeModeData.items
        }
    }
    val activeModeState = when (val content = activeModeData.contentState) {
        is HomeModeContentState.Content ->
            if (activeItems.isEmpty()) HomeModeContentState.Empty else HomeModeContentState.Content(activeItems)
        else -> content
    }
    val canFilter = activeModeState !is HomeModeContentState.Loading
    val filterFocusRequester = remember { FocusRequester() }
    val nextPageRequester = remember { FocusRequester() }
    val pagingRetryRequester = remember { FocusRequester() }
    val filteredPageIsEmpty = activeModeState is HomeModeContentState.Empty && activeModeData.items.isNotEmpty()
    val showNextPage = filteredPageIsEmpty && activeModeData.hasNextPage
    val isAllNewMode by remember(state.selectedMode) {
        derivedStateOf { state.selectedMode == HomeFeedMode.AllNew }
    }
    val modeSwitchOrder = remember(state.availableModes) {
        HomeFeedMode.entries.filter { it in state.availableModes }
    }
    val activeRailId = when (state.selectedMode) {
        HomeFeedMode.AllNew -> HOME_RAIL_ALL_NEW
        HomeFeedMode.Favorites -> HOME_RAIL_FAVORITES
        HomeFeedMode.FavoriteSeries -> HOME_RAIL_FAVORITE_SERIES
        HomeFeedMode.Movies -> HOME_RAIL_MOVIES
        HomeFeedMode.Series -> HOME_RAIL_SERIES
    }
    val itemKeys = remember(activeItems) { activeItems.map { it.detailsUrl } }
    var focusedItemKey by rememberSaveable(state.selectedMode, itemKeys) {
        mutableStateOf(
            resolvedExternalSelectedItemKey ?: state.selectedItemKey ?: itemKeys.firstOrNull(),
        )
    }
    var lastSyncedKey by remember { mutableStateOf<String?>(null) }
    var startupContentFocusPending by rememberSaveable { mutableStateOf(false) }
    var openedPosterKey by rememberSaveable { mutableStateOf<String?>(null) }
    var returningPosterKey by remember { mutableStateOf<String?>(null) }
    var menuReturnFocusRequestVersion by remember { mutableIntStateOf(0) }
    var initialMenuFocusIgnored by remember { mutableStateOf(false) }
    var isSwitchingModeFromRail by remember { mutableStateOf(false) }
    var contentReturnFocusRequestVersion by remember { mutableIntStateOf(0) }
    var isContentRailFocused by remember(activeRailId) { mutableStateOf(false) }
    var isHomeMenuFocused by rememberSaveable { mutableStateOf(true) }
    val shouldShowHomeMenuLabels = state.isHomeMenuLabelsEnabled || isHomeMenuFocused

    LaunchedEffect(resolvedExternalSelectedItemKey, state.selectedItemKey, state.selectedMode, itemKeys) {
        val preferredKey = resolvedExternalSelectedItemKey ?: state.selectedItemKey ?: itemKeys.firstOrNull()
        if (preferredKey != null && preferredKey != lastSyncedKey) {
            focusedItemKey = preferredKey
            lastSyncedKey = preferredKey
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (openedPosterKey != null || !isContentRailFocused) {
                    startupContentFocusPending = false
                    isContentRailFocused = false
                    returningPosterKey = openedPosterKey
                    openedPosterKey = null
                    isHomeMenuFocused = returningPosterKey == null
                    if (returningPosterKey == null) menuReturnFocusRequestVersion += 1
                    initialMenuFocusIgnored = false
                    isSwitchingModeFromRail = false
                }
                onResume()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val modeFocusRequesters = remember {
        HomeFeedMode.entries.associateWith { FocusRequester() }
    }
    val searchRequester = remember { FocusRequester() }
    val scheduleRequester = remember { FocusRequester() }
    val historyRequester = remember { FocusRequester() }
    val settingsRequester = remember { FocusRequester() }
    val updateRequester = remember { FocusRequester() }
    val loginActionRequester = remember { FocusRequester() }
    val retryActionRequester = remember { FocusRequester() }
    val contentEntryRequester = remember { FocusRequester() }
    LaunchedEffect(returningPosterKey, activeModeState, itemKeys) {
        if (returningPosterKey != null && activeModeState != HomeModeContentState.Loading &&
            returningPosterKey !in itemKeys
        ) {
            returningPosterKey = null
            menuReturnFocusRequestVersion += 1
        }
    }
    LaunchedEffect(menuReturnFocusRequestVersion) {
        if (menuReturnFocusRequestVersion == 0) return@LaunchedEffect
        val modeRequester = (state.selectedMode.takeIf { it in state.availableModes }
            ?: modeSwitchOrder.firstOrNull())?.let(modeFocusRequesters::getValue) ?: searchRequester
        val requester = when (selectedNavItem) {
            NavItem.HOME, NavItem.UPDATE -> modeRequester
            NavItem.SEARCH -> searchRequester
            NavItem.SCHEDULE -> scheduleRequester
            NavItem.HISTORY -> historyRequester
            NavItem.SETTINGS -> settingsRequester
        }
        requestFocusWhenReady(requester)
    }
    val cardFocusRequesters = remember(activeRailId) {
        linkedMapOf<String, FocusRequester>()
    }
    val focusScope = rememberCoroutineScope()
    val focusTargets = remember(activeRailId, itemKeys) {
        val targets = itemKeys.associate { url ->
            val key = homeItemKey(activeRailId, url)
            key to cardFocusRequesters.getOrPut(key) { FocusRequester() }
        }
        cardFocusRequesters.keys.retainAll(targets.keys)
        targets
    }
    val headerDownTarget = when (activeModeState) {
        is HomeModeContentState.Content -> contentEntryRequester
        is HomeModeContentState.Error -> retryActionRequester
        is HomeModeContentState.LoginRequired -> loginActionRequester
        HomeModeContentState.Empty -> nextPageRequester.takeIf { showNextPage }
        else -> null
    }
    val railItems = (activeModeState as? HomeModeContentState.Content)?.items ?: activeItems
    val filterReturnRequester = focusedItemKey
        ?.let { focusTargets[homeItemKey(activeRailId, it)] }
        ?: headerDownTarget
    val itemByUrl = remember(railItems) { railItems.associateBy { it.detailsUrl } }
    val focusedItem = focusedItemKey?.let(itemByUrl::get)
        ?: state.selectedItem?.takeIf { selected -> railItems.any { it.detailsUrl == selected.detailsUrl } }
        ?: railItems.firstOrNull()
    fun switchModeFromRail(offset: Int) {
        val currentIndex = modeSwitchOrder.indexOf(state.selectedMode)
        if (currentIndex < 0 || modeSwitchOrder.size < 2) return
        val nextIndex = (currentIndex + offset + modeSwitchOrder.size) % modeSwitchOrder.size
        isSwitchingModeFromRail = true
        startupContentFocusPending = true
        contentReturnFocusRequestVersion += 1
        onModeSelected(modeSwitchOrder[nextIndex])
    }

    val startupAuxFocusTarget = when (activeModeState) {
        is HomeModeContentState.Error -> retryActionRequester
        is HomeModeContentState.LoginRequired -> loginActionRequester
        else -> null
    }

    LaunchedEffect(startupContentFocusPending, activeModeState, startupAuxFocusTarget) {
        if (!startupContentFocusPending || startupAuxFocusTarget == null) {
            return@LaunchedEffect
        }
        if (activeModeState == HomeModeContentState.Loading) {
            return@LaunchedEffect
        }
        requestFocusWhenReady(startupAuxFocusTarget)
    }

    val appearance = LocalAppearance.current.value
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to BackgroundPrimary,
                    0.70f to BackgroundPrimary,
                    1f to BackgroundDeep,
                ),
            ),
    ) {
        if (appearance == LostFilmAppearance.NEON_NIGHT) {
            Box(
                Modifier.matchParentSize().background(
                    Brush.radialGradient(
                        listOf(Color(0x736B4DFF), Color(0x2E439CFF), Color.Transparent),
                        center = Offset(280f, 80f),
                    ),
                ),
            )
        }
        var firstBackdropReady by remember(state.selectedMode) { mutableStateOf(false) }
        HomeBackdrop(item = focusedItem, onSettled = { firstBackdropReady = true })
        if (isAllNewMode && isHomeMenuFocused && !isContentRailFocused && state.items.isNotEmpty()) {
            // Prepare only the first screen of each enabled menu, after the visible row.
            LaunchedEffect(Unit) { delay(750); firstBackdropReady = true }
            if (firstBackdropReady) {
                val favorites = state.favoriteSeriesItems.takeIf { state.isFavoriteSeriesModeVisible }.orEmpty()
                val series = state.isSeriesModeVisible && state.seriesStatus != SeriesStatus.Favorites
                if (series && state.seriesItems.isEmpty()) LaunchedEffect(Unit) { onWarmSeries() }
                WarmMenuCovers(favorites, state.seriesItems.takeIf { series }.orEmpty())
                if (activeModeData.hasNextPage && activeModeData.nextPage == 2 &&
                    watchFilter == ReleaseWatchFilter.All
                ) {
                    LaunchedEffect(Unit) { delay(100); onWarmShortFeed() }
                }
            }
        }
        if (SERIES_ONLY && isAllNewMode && isContentRailFocused) {
            val frame = remember(focusedItem?.detailsUrl, focusedItem?.posterUrl, focusedItem?.backdropUrl) {
                focusedItem?.guideFrameUrl()
            }
            if (frame != null) {
                val loader = LocalContext.current.imageLoader
                val request = rememberBackdropImageRequest(frame)
                LaunchedEffect(loader, request) {
                    // Warm just the selected episode. Moving focus cancels the pending request.
                    delay(450)
                    loader.execute(request)
                }
            }
        }

        val headerPrimaryRequester = modeFocusRequesters.getValue(state.selectedMode)
        val filters: @Composable () -> Unit = {
            HomeFilterControls(
                state = state,
                watchFilter = watchFilter,
                onWatchFilterChanged = {
                    if (state.selectedMode == HomeFeedMode.Favorites) favoriteWatchFilter = it else newWatchFilter = it
                    filterPreferences?.writeReleaseWatchFilter(state.selectedMode, it)
                },
                newFavoritesOnly = newFavoritesOnly,
                onNewFavoritesOnlyChanged = {
                    newFavoritesOnly = it
                    filterPreferences?.writeFavoriteSeriesNewOnly(it)
                },
                onSortChanged = onCatalogSortChanged,
                onStatusChanged = onSeriesStatusChanged,
                focusRequester = filterFocusRequester,
                menuRequester = headerPrimaryRequester,
                contentRequester = filterReturnRequester,
            )
        }

        BackHandler(enabled = isContentRailFocused) {
            focusScope.launch {
                requestFocusWhenReady(headerPrimaryRequester)
            }
        }

        Row(
            modifier = Modifier.fillMaxSize().padding(start = 22.dp, top = 22.dp, end = 10.dp, bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(26.dp),
        ) {
            HomeHeader(
                selectedMode = state.selectedMode,
                availableModes = state.availableModes,
                onModeActivated = { mode ->
                    startupContentFocusPending = false
                    returningPosterKey = null
                    isHomeMenuFocused = true
                    onModeSelected(mode)
                    focusScope.launch {
                        withFrameNanos { }
                        requestFocusWhenReady(modeFocusRequesters.getValue(mode))
                    }
                },
                onHeaderInteraction = {
                    if (!isSwitchingModeFromRail) {
                        if (initialMenuFocusIgnored) {
                            startupContentFocusPending = false
                        } else {
                            initialMenuFocusIgnored = true
                        }
                        isHomeMenuFocused = true
                    }
                },
                onBackToContent = {
                    if (headerDownTarget == null) {
                        false
                    } else if (activeModeState is HomeModeContentState.Content) {
                        startupContentFocusPending = false
                        contentReturnFocusRequestVersion += 1
                        true
                    } else {
                        focusScope.launch {
                            requestFocusWhenReady(headerDownTarget)
                        }
                        true
                    }
                },
                onSearchClick = onSearchClick,
                onScheduleClick = onScheduleClick,
                onHistoryClick = onHistoryClick,
                onContinueWatching = onContinueWatching?.takeIf { resumeEpisode != null },
                continueWatchingEntry = resumeEpisode,
                isContinuingWatching = isContinuingWatching,
                onSettingsClick = onSettingsClick,
                onUpdateClick = if (savedAppUpdate != null) onUpdateClick else onRetry,
                selectedNavItem = selectedNavItem,
                onNavItemSelected = onNavItemSelected,
                onNavItemLongClick = onNavItemLongClick,
                updateVersionText = savedAppUpdate?.latestVersion,
                isUpdateDownloading = isUpdateDownloading,
                updateDownloadProgress = updateDownloadProgress,
                modeFocusRequesters = modeFocusRequesters,
                searchFocusRequester = searchRequester,
                scheduleFocusRequester = scheduleRequester,
                historyFocusRequester = historyRequester,
                updateFocusRequester = updateRequester,
                settingsFocusRequester = settingsRequester,
                downTarget = headerDownTarget ?: filterFocusRequester.takeIf { canFilter },
                showLabels = shouldShowHomeMenuLabels,
                isVisualFocusEnabled = !isSwitchingModeFromRail,
                modifier = Modifier.fillMaxHeight(),
            )

            Column(
                modifier = Modifier.weight(1f).fillMaxHeight().padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (isAllNewMode && state.fullScreenErrorMessage != null && state.items.isNotEmpty()) {
                    HomeStatusPanel(
                        tag = "home-error-status",
                        text = state.fullScreenErrorMessage,
                        isError = true,
                        actionLabel = "Повторить",
                        onAction = onRetry,
                    )
                }

                when {
                    isAllNewMode && state.isInitialLoading && state.items.isEmpty() && state.fullScreenErrorMessage == null -> {
                        // Room and the bundled first row normally finish during the first
                        // composition. Skip building and animating a throwaway poster row.
                        var showLoading by remember { mutableStateOf(false) }
                        LaunchedEffect(Unit) { delay(150); showLoading = true }
                        if (showLoading) HomeLoadingSkeleton(Modifier.fillMaxWidth().weight(1f))
                    }
                    isAllNewMode && state.items.isEmpty() && state.fullScreenErrorMessage != null -> {
                        HomeActionPanel(
                            message = state.fullScreenErrorMessage,
                            actionLabel = "Повторить",
                            onAction = onRetry,
                            modifier = Modifier.fillMaxWidth().weight(1f).padding(vertical = 8.dp),
                        )
                    }
                    else -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            if (canFilter && activeModeState !is HomeModeContentState.Content) {
                                filters()
                            }
                            when (activeModeState) {
                                is HomeModeContentState.Content -> {
                                    HomeHeroStage(
                                        item = focusedItem,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    HomeRailSectionHeader(
                                        selectedMode = state.selectedMode,
                                        favoriteSeriesCount = state.favoriteSeriesCount,
                                        filters = filters,
                                    )
                                    HomeRail(
                                        railId = activeRailId,
                                        items = activeModeState.items,
                                        seriesWithNewEpisodes = seriesWithNewEpisodes,
                                        modifier = Modifier
                                            .fillMaxWidth(),
                                        focusedItemKey = focusedItemKey,
                                        entryFocusRequester = contentEntryRequester,
                                        cardFocusRequesters = focusTargets,
                                        shouldRequestFocus = startupContentFocusPending,
                                        returnFocusRequestVersion = contentReturnFocusRequestVersion,
                                        returningPosterKey = returningPosterKey,
                                        onPosterFocusRestored = { focused ->
                                            returningPosterKey = null
                                            if (!focused) menuReturnFocusRequestVersion += 1
                                        },
                                        upTargetRequester = filterFocusRequester,
                                        leftTargetRequester = headerPrimaryRequester,
                                        firstCardLeftTarget = filterFocusRequester,
                                        downTargetRequester = pagingRetryRequester.takeIf { activeModeData.pagingErrorMessage != null },
                                        isPaging = activeModeData.isPaging,
                                        onItemFocused = { detailsUrl ->
                                            startupContentFocusPending = false
                                            isHomeMenuFocused = false
                                            isSwitchingModeFromRail = false
                                            focusedItemKey = detailsUrl
                                            onItemFocused(detailsUrl)
                                        },
                                        onRailFocusChanged = { isFocused ->
                                            isContentRailFocused = isFocused
                                            if (isFocused) {
                                                isHomeMenuFocused = false
                                            }
                                        },
                                        onOpenDetails = { detailsUrl ->
                                            openedPosterKey = detailsUrl
                                            if (state.selectedMode.opensGuide()) {
                                                onOpenSeriesGuide(detailsUrl)
                                            } else {
                                                onOpenDetails(detailsUrl)
                                            }
                                        },
                                        onPosterActionsClick = onPosterActionsClick,
                                        onMoveToNextMode = { switchModeFromRail(offset = 1) },
                                        onEndReached = onEndReached,
                                        nextPage = activeModeData.nextPage.takeIf { activeModeData.hasNextPage },
                                        previewCount = activeModeData.previewCount,
                                        pageWarmupDistance = when (state.selectedMode) {
                                            HomeFeedMode.AllNew -> if (watchFilter == ReleaseWatchFilter.All) HOME_PAGE_PREFETCH_DISTANCE else 0
                                            HomeFeedMode.Movies -> MOVIE_POSTER_LOOKAHEAD
                                            HomeFeedMode.Series -> SERIES_POSTER_LOOKAHEAD
                                            else -> 0
                                        },
                                    )
                                }
                                HomeModeContentState.Empty -> {
                                    HomeActionPanel(
                                        message = if (filteredPageIsEmpty) "По этому фильтру ничего не найдено"
                                        else when (state.selectedMode) {
                                            HomeFeedMode.Favorites -> "Пока нет новых релизов в избранном"
                                            HomeFeedMode.FavoriteSeries -> "Пока нет избранных сериалов"
                                            HomeFeedMode.Movies -> "Пока нет фильмов"
                                            HomeFeedMode.AllNew -> "Пока нет новых релизов"
                                            HomeFeedMode.Series -> "Пока нет сериалов"
                                        },
                                        actionLabel = "Следующая страница".takeIf { showNextPage },
                                        actionFocusRequester = nextPageRequester,
                                        onAction = onEndReached,
                                        modifier = Modifier.fillMaxWidth().weight(1f),
                                    )
                                }
                                is HomeModeContentState.Error -> {
                                    HomeActionPanel(
                                        message = activeModeState.message,
                                        actionLabel = "Повторить",
                                        actionFocusRequester = retryActionRequester,
                                        actionTestTag = "home-mode-retry-action",
                                        onAction = onRetry,
                                        modifier = Modifier.fillMaxWidth().weight(1f),
                                    )
                                }
                                is HomeModeContentState.LoginRequired -> {
                                    HomeActionPanel(
                                        message = activeModeState.message,
                                        actionLabel = "Войти",
                                        actionFocusRequester = loginActionRequester,
                                        actionTestTag = "home-mode-login-action",
                                        onAction = onAuthClick,
                                        modifier = Modifier.fillMaxWidth().weight(1f),
                                    )
                                }
                                HomeModeContentState.Loading -> {
                                    HomeLoadingSkeleton(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f),
                                    )
                                }
                            }
                            val activePagingErrorMessage = activeModeData.pagingErrorMessage
                            if (activePagingErrorMessage != null) {
                                HomeStatusPanel(
                                    tag = "home-paging-status",
                                    text = activePagingErrorMessage,
                                    isError = true,
                                    actionLabel = "Повторить",
                                    actionFocusRequester = pagingRetryRequester,
                                    onAction = {
                                        onPagingRetry()
                                        contentReturnFocusRequestVersion += 1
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

@Composable
private fun HomeHeroStage(
    item: ReleaseSummary?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(226.dp)
            .testTag("home-hero-stage")
            .padding(start = 2.dp, top = 4.dp, end = 280.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        ReleaseHeroMetaRow(item)

        val appearance = LocalAppearance.current.value
        val title = item?.titleRu.orEmpty()
        Text(
            text = if (appearance == LostFilmAppearance.RED_LABEL) title.uppercase(LocalLocale.current.platformLocale) else title,
            fontFamily = titleFont,
            color = TextPrimary,
            fontSize = if (appearance == LostFilmAppearance.RED_LABEL && title.length < 24) 48.sp else 34.sp,
            lineHeight = if (appearance == LostFilmAppearance.RED_LABEL && title.length < 24) 49.sp else 38.sp,
            style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.8f), Offset(0f, 2f), 8f)),
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = if (appearance == LostFilmAppearance.CLASSIC) TextOverflow.Clip else TextOverflow.Ellipsis,
        )

        item?.episodeTitleRu?.takeIf { it.isNotBlank() && !it.equals(item.titleRu, ignoreCase = true) }?.let { episodeTitle ->
            Text(
                text = episodeTitle,
                style = TextStyle(
                    platformStyle = PlatformTextStyle(includeFontPadding = true),
                    shadow = Shadow(Color.Black, Offset(0f, 2f), 8f),
                ),
                color = HomeAccentGold,
                fontSize = 18.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        rememberRussianDescription(
            item.heroDescription(), item?.seriesOverviewRu.orEmpty(),
        ).takeIf { it.isNotBlank() }?.let { description ->
            Text(
                text = description,
                color = TextPrimary,
                style = TextStyle(shadow = Shadow(Color.Black, Offset(0f, 2f), 8f)),
                fontSize = 17.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.width(760.dp),
            )
        }
    }
}

@Composable
private fun ReleaseHeroMetaRow(item: ReleaseSummary?) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item?.kind?.let { kind ->
            HeroMetaLabel(
                label = when (kind) {
                    ReleaseKind.SERIES -> "Сериал"
                    ReleaseKind.MOVIE -> "Фильм"
                },
            )
        }
        item?.availabilityLabel?.takeIf { it.isNotBlank() }?.let { label ->
            HeroMetaLabel(label = label, highlighted = true)
        }
        seasonEpisodeHeroLabel(item)?.let { label ->
            HeroMetaLabel(label = label)
        }
        item?.tmdbRating?.takeIf { it.isNotBlank() }?.let { rating ->
            HeroMetaLabel(label = "TMDB $rating")
        }
        item.episodeOverviewSourceLabel()?.let { label ->
            HeroMetaLabel(label = label)
        }
        item?.releaseDateRu?.takeIf { it.isNotBlank() }?.let { date ->
            HeroMetaLabel(label = date)
        }
    }
}

@Composable
private fun HeroMetaLabel(
    label: String,
    highlighted: Boolean = false,
) {
    Text(
        text = label,
        color = if (highlighted) BackgroundPrimary else TextPrimary,
        fontSize = 13.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = if (highlighted) {
            Modifier.background(FocusBorder, RoundedCornerShape(999.dp))
                .padding(horizontal = 9.dp, vertical = 3.dp)
        } else {
            Modifier
        },
    )
}

private fun seasonEpisodeHeroLabel(item: ReleaseSummary?): String? {
    if (item?.kind != ReleaseKind.SERIES) return null
    val season = item.seasonNumber?.let { "S${it.toString().padStart(2, '0')}" }
    val episode = item.episodeNumber?.let { "E${it.toString().padStart(2, '0')}" }
    return listOfNotNull(season, episode).joinToString("").takeIf { it.isNotBlank() }
}

private fun ReleaseSummary?.heroDescription(): String {
    val item = this ?: return ""
    if (item.kind == ReleaseKind.MOVIE && item.availabilityLabel.equals("Скоро", ignoreCase = true)) return ""
    return when (item.kind) {
        ReleaseKind.SERIES -> item.episodeOverviewRu
            ?.takeIf { it.isNotBlank() }
            ?: item.seriesOverviewRu?.takeIf { it.isNotBlank() }.orEmpty()
        ReleaseKind.MOVIE -> item.movieOverviewRu
            ?.takeIf { it.isNotBlank() }
            .orEmpty()
    }
}

private fun ReleaseSummary?.episodeOverviewSourceLabel(): String? {
    val item = this ?: return null
    if (item.kind != ReleaseKind.SERIES || item.episodeOverviewRu.isNullOrBlank()) return null
    return when (item.episodeOverviewSource) {
        TmdbEpisodeOverviewSource.MACHINE_TRANSLATED.name -> "Автоперевод"
        TmdbEpisodeOverviewSource.TMDB_EN.name -> "Автоперевод"
        else -> null
    }
}

@Composable
private fun HomeRailSectionHeader(
    selectedMode: HomeFeedMode,
    favoriteSeriesCount: Int?,
    filters: @Composable () -> Unit = {},
) {
    val title = when (selectedMode) {
        HomeFeedMode.AllNew -> "Свежие релизы"
        HomeFeedMode.Favorites -> "Избранное"
        HomeFeedMode.FavoriteSeries -> "Избранное"
        HomeFeedMode.Movies -> "Фильмы"
        HomeFeedMode.Series -> "Сериалы"
    }
    val countLabel = if (selectedMode == HomeFeedMode.Favorites) {
        favoriteSeriesCount?.let { "${it.formatFavoriteSeriesCount()} в избранном" }
    } else {
        null
    }

    Row(
        modifier = Modifier.padding(start = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = TextPrimary,
            fontSize = 20.sp,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
        )
        if (countLabel != null) {
            Text(
                text = countLabel,
                color = HomeTextSecondary,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        filters()
    }
}

private fun Int.formatFavoriteSeriesCount(): String {
    val absCount = kotlin.math.abs(this)
    val lastTwoDigits = absCount % 100
    val lastDigit = absCount % 10
    val suffix = when {
        lastTwoDigits in 11..14 -> "сериалов"
        lastDigit == 1 -> "сериал"
        lastDigit in 2..4 -> "сериала"
        else -> "сериалов"
    }
    return "$this $suffix"
}

// Only work while the menu is idle. Leave the first slots on a cold launch to the visible row.
@Composable
private fun WarmMenuCovers(favorites: List<ReleaseSummary>, items: List<ReleaseSummary>) {
    if (favorites.isEmpty() && items.isEmpty()) return
    val loader = LocalContext.current.imageLoader
    val requestForPoster = rememberPosterRequestFactory()
    val posters = remember(favorites, items) {
        (favorites.take(6) + items.take(SERIES_POSTER_LOOKAHEAD)).mapNotNull { it.posterSource() }.distinct()
    }
    LaunchedEffect(loader, posters, requestForPoster) {
        delay(250)
        posters.chunked(2).forEach { batch ->
            coroutineScope {
                batch.forEach { poster -> launch { loader.execute(requestForPoster(poster)) } }
            }
        }
    }

    val (url, fallback) = rememberHomeBackdrop(items.firstOrNull())
    if (url == null) return
    val request = rememberBackdropImageRequest(url, fallbackUrl = fallback)
    LaunchedEffect(loader, request) {
        delay(350)
        loader.execute(request)
    }
}

@Composable
internal fun rememberHomeBackdrop(item: ReleaseSummary?): Pair<String?, String?> =
    remember(item?.posterUrl, item?.backdropUrl) {
        val fallback = item?.posterUrl?.let(::lostFilmBackdropUrl)
        (item?.backdropUrl?.takeIf(String::isNotBlank) ?: fallback) to fallback
    }

@Composable
private fun HomeBackdrop(item: ReleaseSummary?, onSettled: () -> Unit) {
    val backdrop = rememberHomeBackdrop(item)
    var settledBackdrop by remember { mutableStateOf(backdrop) }
    LaunchedEffect(backdrop) {
        if (settledBackdrop != backdrop) {
            // Held D-pad keys should move focus without decoding a full-size backdrop per card.
            if (settledBackdrop.first != null) delay(215)
            settledBackdrop = backdrop
        }
    }
    val visible = if (settledBackdrop.first == null) backdrop else settledBackdrop
    TvBackdrop(
        visible.first,
        crossfadeMillis = 90,
        cacheInMemory = false,
        fallbackUrl = visible.second,
        onSettled = onSettled,
    )
}

@Composable
private fun HomeLoadingSkeleton(modifier: Modifier = Modifier) {
    val shimmerBrush = rememberShimmerSkeletonBrush(
        label = "homeSkeleton",
        baseColor = HomePanelSurfaceStrong,
        highlightColor = Color.White,
        baseAlpha = 0.72f,
        highlightAlpha = 0.10f,
        startOffset = -520f,
        endOffset = 1_160f,
        shimmerWidth = 440f,
        durationMillis = 1_300,
    )

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(226.dp)
                .background(
                    Brush.horizontalGradient(
                        0f to BackgroundPrimary.copy(alpha = 0.68f),
                        0.54f to BackgroundPrimary.copy(alpha = 0.22f),
                        1f to Color.Transparent,
                    ),
                )
                .padding(start = 2.dp, top = 4.dp, end = 280.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(4) { index ->
                    ShimmerSkeletonBox(
                        brush = shimmerBrush,
                        modifier = Modifier.size(width = listOf(64.dp, 58.dp, 74.dp, 68.dp)[index], height = 23.dp),
                        shape = RoundedCornerShape(999.dp),
                        baseColor = HomePanelSurface.copy(alpha = 0.46f),
                        borderColor = HomePanelBorder.copy(alpha = 0.46f),
                    )
                }
            }
            ShimmerSkeletonBox(
                brush = shimmerBrush,
                modifier = Modifier.size(width = 650.dp, height = 40.dp),
                shape = RoundedCornerShape(10.dp),
            )
            ShimmerSkeletonBox(
                brush = shimmerBrush,
                modifier = Modifier.size(width = 410.dp, height = 22.dp),
                shape = RoundedCornerShape(8.dp),
            )
            repeat(5) { index ->
                ShimmerSkeletonBox(
                    brush = shimmerBrush,
                    modifier = Modifier.size(width = listOf(760.dp, 735.dp, 710.dp, 690.dp, 520.dp)[index], height = 16.dp),
                    shape = RoundedCornerShape(8.dp),
                )
            }
        }

        ShimmerSkeletonBox(
            brush = shimmerBrush,
            modifier = Modifier
                .padding(start = 2.dp)
                .size(width = 128.dp, height = 18.dp),
            shape = RoundedCornerShape(9.dp),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            repeat(8) {
                ShimmerSkeletonBox(
                    brush = shimmerBrush,
                    modifier = Modifier.size(width = POSTER_CARD_WIDTH, height = POSTER_CARD_HEIGHT),
                    shape = RoundedCornerShape(12.dp),
                    baseColor = HomePanelSurfaceStrong,
                    borderColor = HomePanelBorder.copy(alpha = 0.14f),
                )
            }
        }
    }
}

@Composable
private fun HomeStatusPanel(
    text: String,
    isError: Boolean,
    modifier: Modifier = Modifier,
    tag: String? = null,
    actionLabel: String? = null,
    actionFocusRequester: FocusRequester? = null,
    onAction: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(24.dp)
    val background = if (isError) Color(0xCC2A0E10) else HomePanelSurfaceStrong
    val borderColor = if (isError) HomeStatusError.copy(alpha = 0.42f) else HomeAccentBlue.copy(alpha = 0.35f)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .background(background, shape)
            .border(BorderStroke(1.5.dp, borderColor), shape)
            .padding(horizontal = 22.dp, vertical = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            color = if (isError) TextPrimary else HomeTextSecondary,
            fontSize = 16.sp,
            modifier = Modifier.weight(1f),
        )
        if (actionLabel != null && onAction != null) {
            Button(
                onClick = onAction,
                modifier = if (actionFocusRequester != null) {
                    Modifier.focusRequester(actionFocusRequester).testTag("home-paging-retry")
                } else Modifier,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isError) HomeAccentGold else HomePanelSurface,
                ),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isError) HomeAccentGold else HomePanelBorder,
                ),
            ) {
                Text(
                    text = actionLabel,
                    color = if (isError) Color(0xFF0D1930) else TextPrimary,
                )
            }
        }
    }
}

@Composable
private fun HomeActionPanel(
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    actionFocusRequester: FocusRequester? = null,
    actionTestTag: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(28.dp)
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .testTag("home-centered-panel")
                .background(HomePanelSurfaceStrong, shape)
                .border(BorderStroke(1.dp, HomePanelBorder), shape)
                .padding(horizontal = 28.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = message,
                color = TextPrimary,
                fontSize = 18.sp,
            )
            if (actionLabel != null && onAction != null) {
                Button(
                    onClick = onAction,
                    modifier = Modifier
                        .then(if (actionFocusRequester != null) Modifier.focusRequester(actionFocusRequester) else Modifier)
                        .then(if (actionTestTag != null) Modifier.testTag(actionTestTag) else Modifier),
                    colors = ButtonDefaults.buttonColors(containerColor = HomeAccentGold),
                ) {
                    Text(actionLabel, color = Color(0xFF0D1930))
                }
            }
        }
    }
}

private fun demoHomeUiState(): HomeUiState {
    val demoItem = ReleaseSummary(
        id = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/",
        kind = ReleaseKind.SERIES,
        titleRu = "9-1-1",
        episodeTitleRu = "Маменькин сынок",
        seasonNumber = 9,
        episodeNumber = 13,
        releaseDateRu = "14.03.2026",
        posterUrl = "https://www.lostfilm.today/Static/Images/362/Posters/image_s9.jpg",
        detailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/",
        pageNumber = 1,
        positionInPage = 0,
        fetchedAt = 0L,
    )

    return HomeUiState(
        items = listOf(demoItem),
        allNewModeState = HomeModeContentState.Content(listOf(demoItem)),
        selectedItem = demoItem,
        selectedItemKey = demoItem.detailsUrl,
        hasNextPage = true,
    )
}

internal suspend fun requestFocusWhenReady(requester: FocusRequester): Boolean {
    var focusMoved = false
    withTimeoutOrNull(1_000L) {
        while (!focusMoved) {
            withFrameNanos { }
            focusMoved = runCatching { requester.requestFocus(FocusDirection.Enter) }.getOrDefault(false)
        }
    }
    return focusMoved
}
