package com.kraat.lostfilmnewtv.ui.home

import com.kraat.lostfilmnewtv.SERIES_ONLY
import com.kraat.lostfilmnewtv.data.parser.LostFilmBaseUrl
import com.kraat.lostfilmnewtv.data.model.CatalogSort
import com.kraat.lostfilmnewtv.data.model.SeriesStatus
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kraat.lostfilmnewtv.data.model.FavoriteMutationResult
import com.kraat.lostfilmnewtv.data.model.FavoriteReleasesResult
import com.kraat.lostfilmnewtv.data.model.FavoriteSeriesResult
import com.kraat.lostfilmnewtv.data.model.PageState
import com.kraat.lostfilmnewtv.data.model.ReleaseSummary
import com.kraat.lostfilmnewtv.data.parser.resolveUrl
import com.kraat.lostfilmnewtv.data.repository.DetailsResult
import com.kraat.lostfilmnewtv.data.repository.LostFilmRepository
import com.kraat.lostfilmnewtv.data.repository.NewReleaseWindow
import com.kraat.lostfilmnewtv.data.repository.FavoritesRepository
import com.kraat.lostfilmnewtv.playback.CardPlaybackPrefetch
import com.kraat.lostfilmnewtv.playback.PlaybackPreferencesStore
import com.kraat.lostfilmnewtv.updates.AppUpdateCoordinator
import com.kraat.lostfilmnewtv.updates.SavedAppUpdate
import com.kraat.lostfilmnewtv.tvchannel.HomeChannelSyncManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val FOCUS_KEY = "home.focused_item_key"
private const val HOME_RESUME_REFRESH_INTERVAL_MS = 30 * 60 * 1000L

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val repository: LostFilmRepository,
    private val favoritesRepository: FavoritesRepository,
    private val savedStateHandle: SavedStateHandle,
    private val preferencesStore: PlaybackPreferencesStore,
    private val homeChannelSyncManager: HomeChannelSyncManager,
    private val appUpdateCoordinator: AppUpdateCoordinator,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    internal var clock: () -> Long = { System.currentTimeMillis() }

    private val initialSelectedMode: HomeFeedMode
        get() = preferencesStore.readHomeSelectedFeedMode().let {
            if (it == HomeFeedMode.Favorites) HomeFeedMode.FavoriteSeries else it
        }

    private val initialFavoritesRailVisible: Boolean
        get() = !SERIES_ONLY && preferencesStore.readHomeFavoritesRailEnabled()

    private val initialFavoriteSeriesModeVisible: Boolean
        get() = preferencesStore.readHomeFavoriteSeriesEnabled()

    private val initialMoviesModeVisible: Boolean
        get() = preferencesStore.readHomeMoviesEnabled()

    private val initialSeriesModeVisible: Boolean
        get() = preferencesStore.readHomeSeriesEnabled()

    private val initialHomeMenuLabelsEnabled: Boolean
        get() = preferencesStore.readHomeMenuLabelsEnabled()

    private val initialUiState = HomeUiState(
        selectedItemKey = savedStateHandle[FOCUS_KEY],
        isInitialLoading = true,
        selectedMode = resolvedInitialMode(
            initialSelectedMode = initialSelectedMode,
            isFavoritesVisible = initialFavoritesRailVisible,
            isFavoriteSeriesVisible = initialFavoriteSeriesModeVisible,
            isMoviesVisible = initialMoviesModeVisible,
            isSeriesVisible = initialSeriesModeVisible,
        ),
        availableModes = availableModes(
            isFavoritesVisible = initialFavoritesRailVisible,
            isFavoriteSeriesVisible = initialFavoriteSeriesModeVisible,
            isMoviesVisible = initialMoviesModeVisible,
            isSeriesVisible = initialSeriesModeVisible,
        ),
        allNewModeState = HomeModeContentState.Loading,
        favoritesModeState = if (initialFavoritesRailVisible) {
            HomeModeContentState.Loading
        } else {
            HomeModeContentState.Empty
        },
        favoriteSeriesModeState = HomeModeContentState.Loading,
        seriesModeState = HomeModeContentState.Loading,
        isFavoritesRailVisible = initialFavoritesRailVisible,
        isFavoriteSeriesModeVisible = initialFavoriteSeriesModeVisible,
        isMoviesModeVisible = initialMoviesModeVisible,
        isSeriesModeVisible = initialSeriesModeVisible,
        isHomeMenuLabelsEnabled = initialHomeMenuLabelsEnabled,
    ).copy(
        movieSort = preferencesStore.readCatalogSort(HomeFeedMode.Movies),
        seriesSort = preferencesStore.readCatalogSort(HomeFeedMode.Series),
        seriesStatus = preferencesStore.readSeriesStatus(),
    ).withResolvedHomeSelection()

    private val _uiState = MutableStateFlow(initialUiState)
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val _focusState = MutableStateFlow(HomeFocusState.from(initialUiState))
    val focusState: StateFlow<HomeFocusState> = _focusState.asStateFlow()

    private val _selectedNavItem = MutableStateFlow(NavItem.HOME)
    val selectedNavItem: StateFlow<NavItem> = _selectedNavItem.asStateFlow()

    val savedAppUpdate: StateFlow<SavedAppUpdate?> = appUpdateCoordinator.savedUpdateState

    private fun HomeUiState.resolveSelection(): HomeUiState =
        withResolvedHomeSelection(_focusState.value)

    private fun updateFocusFromResolvedState(state: HomeUiState) {
        _focusState.value = HomeFocusState.from(state)
    }

    private var started = false
    private var catalogServer = LostFilmBaseUrl.get()
    private var favoriteRequestToken = 0L
    private val newPages = NewReleaseWindow(viewModelScope)
    private var allNewLoadJob: Job? = null
    private var favoriteLoadJob: Job? = null
    private var favoriteSeriesLoadJob: Job? = null
    private val catalogJobs = mutableMapOf<HomeFeedMode, Job>()
    private var saveFocusJob: Job? = null
    private var lastAllNewRefreshAt = 0L

    fun onStart() {
        if (started) {
            onResume()
            return
        }
        started = true
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            favoritesRepository.observeAccountChanges().collect { onFavoriteContentInvalidated() }
        }
        if (initialSelectedMode !in _uiState.value.availableModes) {
            preferencesStore.writeHomeSelectedFeedMode(HomeFeedMode.AllNew)
        }
        loadPage(pageNumber = 1, isPagingRequest = false)
        loadSelectedCatalog()
        if (_uiState.value.isFavoritesRailVisible) loadFavoriteReleases()
        if (_uiState.value.isFavoriteSeriesModeVisible) loadFavoriteSeries()
    }

    fun onResume() {
        if (!started) return
        val server = LostFilmBaseUrl.get()
        if (catalogServer != server) {
            catalogServer = server
            catalogJobs.values.forEach(Job::cancel)
            catalogJobs.clear()
            _uiState.update { state ->
                state.updateModes(
                    HomeFeedMode.AllNew to { HomeModeData(isVisible = it.isVisible) },
                    HomeFeedMode.Movies to { HomeModeData(isVisible = it.isVisible) },
                    HomeFeedMode.Series to { HomeModeData(isVisible = it.isVisible) },
                ).resolveSelection()
            }
            loadPage(pageNumber = 1, isPagingRequest = false)
            loadSelectedCatalog()
            if (_uiState.value.isFavoritesRailVisible) loadFavoriteReleases()
            if (_uiState.value.isFavoriteSeriesModeVisible) loadFavoriteSeries()
            return
        }
        if (allNewLoadJob?.isActive == true) return

        val now = clock()
        if (now - lastAllNewRefreshAt < HOME_RESUME_REFRESH_INTERVAL_MS) return

        loadPage(pageNumber = 1, isPagingRequest = false)
    }

    fun onRetry() {
        when (_uiState.value.selectedMode) {
            HomeFeedMode.Favorites -> {
                val md = _uiState.value.modeData(HomeFeedMode.Favorites)
                if (md.pagingErrorMessage == null ||
                    md.isPaging ||
                    !md.hasNextPage ||
                    md.contentState !is HomeModeContentState.Content
                ) {
                    return
                }
                loadFavoriteReleases(pageNumber = md.nextPage, isPagingRequest = true)
                return
            }
            HomeFeedMode.Movies -> {
                loadMovies(pageNumber = 1, isPagingRequest = false)
                return
            }
            HomeFeedMode.FavoriteSeries -> {
                loadFavoriteSeries()
                return
            }
            HomeFeedMode.Series -> {
                loadSeriesCatalog(pageNumber = 1, isPagingRequest = false)
                return
            }
            HomeFeedMode.AllNew -> Unit
        }
        loadPage(pageNumber = 1, isPagingRequest = false)
    }

    fun onPagingRetry() {
        val state = _uiState.value
        val mode = state.selectedMode
        val md = state.modeData(mode)
        when (mode) {
            HomeFeedMode.AllNew -> {
                if (md.pagingErrorMessage == null || md.isPaging || state.isInitialLoading) return
                // A bundled preview cannot paginate until the real first page arrives.
                if (!md.hasNextPage) onRetry() else loadPage(pageNumber = md.nextPage, isPagingRequest = true)
            }
            HomeFeedMode.Movies, HomeFeedMode.Series -> {
                if (md.pagingErrorMessage == null || md.isPaging) return
                when {
                    !md.hasNextPage -> onRetry()
                    mode == HomeFeedMode.Movies -> loadMovies(pageNumber = md.nextPage, isPagingRequest = true)
                    else -> loadSeriesCatalog(pageNumber = md.nextPage, isPagingRequest = true)
                }
            }
            HomeFeedMode.Favorites -> {
                if (md.pagingErrorMessage == null ||
                    md.isPaging ||
                    !md.hasNextPage ||
                    md.contentState !is HomeModeContentState.Content
                ) {
                    return
                }
                loadFavoriteReleases(pageNumber = md.nextPage, isPagingRequest = true)
            }
            HomeFeedMode.FavoriteSeries -> Unit
        }
    }

    fun onEndReached() {
        val state = _uiState.value
        val mode = state.selectedMode
        val md = state.modeData(mode)
        when (mode) {
            HomeFeedMode.AllNew -> {
                if (state.isInitialLoading || md.isPaging || !md.hasNextPage ||
                    md.pagingErrorMessage != null || state.fullScreenErrorMessage != null
                ) return
                loadPage(pageNumber = md.nextPage, isPagingRequest = true)
            }
            HomeFeedMode.Movies -> {
                if (md.isPaging || !md.hasNextPage || md.contentState !is HomeModeContentState.Content) return
                loadMovies(pageNumber = md.nextPage, isPagingRequest = true)
            }
            HomeFeedMode.Favorites -> {
                if (md.isPaging ||
                    !md.hasNextPage ||
                    md.contentState !is HomeModeContentState.Content
                ) {
                    return
                }
                loadFavoriteReleases(pageNumber = md.nextPage, isPagingRequest = true)
            }
            HomeFeedMode.FavoriteSeries -> Unit
            HomeFeedMode.Series -> {
                if (md.isPaging || !md.hasNextPage || md.contentState !is HomeModeContentState.Content) return
                loadSeriesCatalog(pageNumber = md.nextPage, isPagingRequest = true)
            }
        }
    }

    private val cardPlaybackPrefetch = CardPlaybackPrefetch(viewModelScope, repository, ioDispatcher)

    private var guideWarmup: Job? = null

    internal suspend fun prefetchSelectedCard(isAuthenticated: Boolean) {
        combine(uiState, focusState) { home, focus ->
            val mode = home.selectedMode
            val items = home.modeData(mode).items
            val focused = preferredDetailsUrl(focus.selectedItemKey)
            val item = items.firstOrNull { it.detailsUrl == focused } ?: items.firstOrNull()
            val guide = mode.opensGuide()
            guide to item?.detailsUrl?.takeIf {
                guide || (isAuthenticated && !item.availabilityLabel.equals("Скоро", ignoreCase = true))
            }
        }.distinctUntilChanged().collect { (guide, url) ->
            cardPlaybackPrefetch.select(url.takeUnless { guide })
            guideWarmup?.cancel()
            if (guide && url != null) guideWarmup = viewModelScope.launch(ioDispatcher) {
                // Ignore intermediate posters during repeated D-pad presses.
                delay(if (SERIES_ONLY) 350L else 950L)
                try {
                    repository.prefetchSeriesGuide(url)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // The guide retries explicitly on entry.
                }
            }
        }
    }

    fun onItemFocused(itemKey: String) {
        val state = _uiState.value
        val mode = itemMode(state, itemKey)
        val normalizedKey = preferredDetailsUrl(itemKey) ?: itemKey
        if (mode == HomeFeedMode.AllNew && mode == state.selectedMode) {
            newPages.focus(state.items.indexOfFirst { it.detailsUrl == normalizedKey })
        }
        _focusState.update { focus ->
            focus.copy(
                rememberedItemKeyByMode = focus.rememberedItemKeyByMode + (mode to normalizedKey),
                selectedItemKey = if (mode == state.selectedMode) normalizedKey else focus.selectedItemKey,
            )
        }

        saveFocusJob?.cancel()
        saveFocusJob = viewModelScope.launch(ioDispatcher) {
            delay(500)
            savedStateHandle[FOCUS_KEY] = normalizedKey
        }
    }

    fun onNavItemSelected(item: NavItem) {
        _selectedNavItem.update { item }
    }

    internal suspend fun addPosterSeriesToFavorites(detailsUrl: String): FavoriteMutationResult {
        val slug = detailsUrl.seriesSlug()
            ?: return FavoriteMutationResult.Error("Не удалось определить сериал")
        val seriesUrl = resolveUrl("/series/$slug/")
        val result = withContext(ioDispatcher) {
            favoritesRepository.setFavorite(seriesUrl, targetFavorite = true)
        }
        if (result == FavoriteMutationResult.Updated) onFavoriteStateChanged(seriesUrl, true)
        return result
    }

    internal suspend fun markPosterEpisodeWatched(detailsUrl: String): Boolean = withContext(ioDispatcher) {
        val details = (repository.loadDetailsPreview(detailsUrl) as? DetailsResult.Success)?.details
            ?: return@withContext false
        val episodeId = details.playEpisodeId ?: return@withContext false
        repository.setEpisodeWatched(details.detailsUrl, episodeId, targetWatched = true) == true
    }

    fun onItemWatchedStateChanged(detailsUrl: String, isWatched: Boolean) {
        _uiState.update { state ->
            state.updateModes(
                *HomeFeedMode.entries.map { mode ->
                    mode to { md: HomeModeData ->
                        val updatedItems = md.items.updateWatched(detailsUrl, isWatched)
                        md.copy(
                            items = updatedItems,
                            contentState = md.contentState.updateItems(updatedItems),
                        )
                    }
                }.toTypedArray(),
            ).resolveSelection()
        }
    }

    fun onFavoritesRailVisibilityChanged(isVisible: Boolean) {
        onHomeModeVisibilityChanged(HomeFeedMode.Favorites, isVisible)
    }

    fun onHomeModeVisibilityChanged(mode: HomeFeedMode, isVisible: Boolean) {
        if (mode == HomeFeedMode.AllNew) return
        if (SERIES_ONLY && (mode == HomeFeedMode.Movies || mode == HomeFeedMode.Favorites)) return
        if (_uiState.value.modeData(mode).isVisible == isVisible) return

        when (mode) {
            HomeFeedMode.Favorites -> preferencesStore.writeHomeFavoritesRailEnabled(isVisible)
            HomeFeedMode.FavoriteSeries -> preferencesStore.writeHomeFavoriteSeriesEnabled(isVisible)
            HomeFeedMode.Movies -> preferencesStore.writeHomeMoviesEnabled(isVisible)
            HomeFeedMode.Series -> preferencesStore.writeHomeSeriesEnabled(isVisible)
            HomeFeedMode.AllNew -> Unit
        }

        favoriteLoadJob?.cancel()
        favoriteSeriesLoadJob?.cancel()
        catalogJobs.remove(mode)?.cancel()
        val shouldPersistFallback = _uiState.value.selectedMode == mode && !isVisible
        _uiState.update { state ->
            val selectedMode = if (state.selectedMode == mode && !isVisible) HomeFeedMode.AllNew else state.selectedMode
            state.copy(selectedMode = selectedMode).updateMode(mode) { md ->
                if (isVisible) {
                    md.copy(isVisible = true)
                } else {
                    md.copy(
                        items = emptyList(),
                        contentState = HomeModeContentState.Empty,
                        isVisible = false,
                    )
                }
            }.resolveSelection()
        }
        if (shouldPersistFallback) preferencesStore.writeHomeSelectedFeedMode(HomeFeedMode.AllNew)
        if (started && isVisible) {
            when (mode) {
                HomeFeedMode.Favorites -> loadFavoriteReleases()
                HomeFeedMode.FavoriteSeries -> loadFavoriteSeries()
                HomeFeedMode.Movies, HomeFeedMode.Series -> loadSelectedCatalog()
                HomeFeedMode.AllNew -> Unit
            }
        }
    }

    fun onHomeMenuLabelsVisibilityChanged(isVisible: Boolean) {
        preferencesStore.writeHomeMenuLabelsEnabled(isVisible)
        _uiState.update { it.copy(isHomeMenuLabelsEnabled = isVisible) }
    }

    fun onFavoriteContentInvalidated() {
        if (!started) return
        favoriteRequestToken++
        favoriteLoadJob?.cancel()
        favoriteSeriesLoadJob?.cancel()
        _uiState.update { state ->
            state.copy(favoriteSeriesCount = null).updateModes(
                HomeFeedMode.Favorites to { HomeModeData(isVisible = it.isVisible) },
                HomeFeedMode.FavoriteSeries to { HomeModeData(isVisible = it.isVisible) },
            ).resolveSelection()
        }
        if (_uiState.value.isFavoritesRailVisible) loadFavoriteReleases()
        if (_uiState.value.isFavoriteSeriesModeVisible) loadFavoriteSeries()
        if (_uiState.value.seriesStatus == SeriesStatus.Favorites) {
            catalogJobs.remove(HomeFeedMode.Series)?.cancel()
            _uiState.update { state ->
                state.updateMode(HomeFeedMode.Series) { HomeModeData(isVisible = it.isVisible) }.resolveSelection()
            }
            loadSeriesCatalog(1, isPagingRequest = false)
        }
    }

    fun onFavoriteStateChanged(detailsUrl: String, isFavorite: Boolean) {
        if (!started) return
        _uiState.update { state ->
            val updatedFavoriteItems = applyOptimisticFavoriteChange(
                currentFavoriteItems = state.favoriteItems,
                allNewItems = state.items,
                detailsUrl = detailsUrl,
                isFavorite = isFavorite,
            )
            state.updateMode(HomeFeedMode.Favorites) { md ->
                md.copy(
                    items = updatedFavoriteItems,
                    contentState = md.contentState.optimisticallyUpdateFavoriteItems(updatedFavoriteItems),
                )
            }.resolveSelection()
        }
        if (_uiState.value.isFavoritesRailVisible) loadFavoriteReleases(retainVisibleItemsOnFailure = true)
        if (_uiState.value.isFavoriteSeriesModeVisible) loadFavoriteSeries()
    }

    fun onModeSelected(mode: HomeFeedMode) {
        val current = _uiState.value
        if (mode == current.selectedMode || mode !in current.availableModes) return
        if (current.selectedMode == HomeFeedMode.AllNew) newPages.reset()
        preferencesStore.writeHomeSelectedFeedMode(mode)
        // Reset the target rail to its first card when changing sections from the menu.
        _focusState.update { focus ->
            focus.copy(
                rememberedItemKeyByMode = focus.rememberedItemKeyByMode - mode,
                selectedItemKey = null,
            )
        }
        _uiState.update { state -> state.copy(selectedMode = mode).resolveSelection() }
        updateFocusFromResolvedState(_uiState.value)
        if (started) {
            loadSelectedCatalog()
            if (mode == HomeFeedMode.FavoriteSeries && favoriteSeriesLoadJob?.isActive != true) {
                loadFavoriteSeries()
            }
        }
    }

    internal fun warmShortFeed() {
        val state = _uiState.value
        val feed = state.modeData(HomeFeedMode.AllNew)
        // Do not cancel a refresh or chase a chain of pages containing duplicate series.
        if (state.selectedMode == HomeFeedMode.AllNew && feed.nextPage == 2 &&
            feed.items.size - feed.previewCount in 1..8 && allNewLoadJob?.isActive != true
        ) {
            newPages.shortFirstPage()
            onEndReached()
        }
    }

    internal fun warmSeriesCatalog() {
        val state = _uiState.value
        if (!started || state.selectedMode != HomeFeedMode.AllNew || state.items.isEmpty() ||
            !state.isSeriesModeVisible || state.seriesStatus == SeriesStatus.Favorites ||
            HomeFeedMode.Series in catalogJobs || catalogServer != LostFilmBaseUrl.get()
        ) return
        // Use the normal catalog job so opening the tab can join a pending first page.
        loadSeriesCatalog(pageNumber = 1, isPagingRequest = false)
    }

    private fun loadSelectedCatalog() {
        val mode = _uiState.value.selectedMode
        if (mode in catalogJobs && _uiState.value.modeData(mode).contentState !is HomeModeContentState.Error) return
        when (mode) {
            HomeFeedMode.Movies -> loadMovies(pageNumber = 1, isPagingRequest = false)
            HomeFeedMode.Series -> loadSeriesCatalog(pageNumber = 1, isPagingRequest = false)
            else -> Unit
        }
    }

    private fun loadPage(pageNumber: Int, isPagingRequest: Boolean) {
        if (pageNumber == 1 && !isPagingRequest) {
            observeAllNewPage()
            return
        }
        collectNextPage(pageNumber, isPagingRequest)
    }

    private fun observeAllNewPage() {
        allNewLoadJob?.cancel()
        newPages.reset()
        _uiState.update { state ->
            val mode = state.modeData(HomeFeedMode.AllNew)
            state.copy(
                isInitialLoading = true,
                fullScreenErrorMessage = null,
            ).updateMode(HomeFeedMode.AllNew) {
                mode.copy(
                    isPaging = false,
                    pagingErrorMessage = null,
                    contentState = if (mode.items.isEmpty()) HomeModeContentState.Loading else mode.contentState,
                )
            }
        }
        allNewLoadJob = viewModelScope.launch(ioDispatcher) {
            var hadCacheEmission = false
            var sawFreshContent = false
            try {
                repository.observePage(1, newPages)
                    .onCompletion { cause ->
                        // Синхронизацию канала снимаем с пути сбора: syncNow()
                        // ждёт сеть (до 30 резолвов TMDB) и в вызове emit
                        // заблокировал бы поток на всё обогащение — лента стояла бы
                        // без постеров. Запускаем после завершения потока, когда
                        // кэши резолвера уже прогреты, и в отдельной корутине, чтобы
                        // коллектор вернулся сразу.
                        //
                        // Отмену пропускаем. Сбор первой страницы отменяют пагинация
                        // и повторная загрузка страницы 1 из onResume/onRetry, а сам
                        // ViewModel — при очистке; во всех случаях лента недогружена,
                        // поэтому публиковать её в канал рано, а syncNow идемпотентен
                        // и отработает при следующей успешной загрузке.
                        if (cause == null && sawFreshContent) {
                            viewModelScope.launch(ioDispatcher) {
                                homeChannelSyncManager.syncNow()
                            }
                        }
                    }
                    .collect { result ->
                        when (result) {
                            is PageState.Content -> {
                                val isStale = result.isStale
                                _uiState.update { state ->
                                    state.copy(
                                        isInitialLoading = false,
                                        fullScreenErrorMessage = null,
                                    ).updateMode(HomeFeedMode.AllNew) { md ->
                                        val keepTail = md.nextPage > result.pageNumber + 1
                                        val tail = if (keepTail) md.items.dropLast(md.previewCount)
                                            .filter { it.pageNumber > result.pageNumber } else emptyList()
                                        val live = (result.items + tail).distinctBy { it.detailsUrl }.latestSeriesReleases()
                                        val updated = live.withPublicTail(result.previewTail)
                                        md.copy(
                                            items = updated,
                                            previewCount = updated.size - live.size,
                                            isPaging = false,
                                            pagingErrorMessage = result.pagingErrorMessage,
                                            nextPage = if (keepTail) md.nextPage else result.pageNumber + 1,
                                            hasNextPage = if (keepTail) md.hasNextPage else result.hasNextPage,
                                            contentState = HomeModeContentState.Content(updated),
                                        )
                                    }.resolveSelection()
                                }
                                when {
                                    isStale -> hadCacheEmission = true
                                    // sawFreshContent отмечает приход свежей страницы
                                    // (isStale = false) — только тогда канал
                                    // синхронизируется, как и до прогрессивной ленты.
                                    // Свежий кэш попадает сюда тоже (в observePage
                                    // isStale = !cacheFresh), и там это оправдано;
                                    // stale-эмиссия и ошибка — нет.
                                    // lastAllNewRefreshAt — про гейт onResume, не про канал.
                                    else -> if (!sawFreshContent) {
                                        sawFreshContent = true
                                        lastAllNewRefreshAt = clock()
                                    }
                                }
                            }
                            is PageState.Error -> {
                                if (hadCacheEmission || _uiState.value.modeData(HomeFeedMode.AllNew).items.isNotEmpty()) {
                                    _uiState.update { state ->
                                        state.copy(
                                            isInitialLoading = false,
                                        ).updateMode(HomeFeedMode.AllNew) { md ->
                                            md.copy(
                                                isPaging = false,
                                                pagingErrorMessage = result.message,
                                            )
                                        }.resolveSelection()
                                    }
                                } else {
                                    _uiState.update { state ->
                                        state.copy(
                                            isInitialLoading = false,
                                            fullScreenErrorMessage = result.message,
                                        ).updateMode(HomeFeedMode.AllNew) { md ->
                                            md.copy(
                                                isPaging = false,
                                                pagingErrorMessage = null,
                                                contentState = HomeModeContentState.Error(result.message),
                                            )
                                        }.resolveSelection()
                                    }
                                }
                            }
                        }
                    }
            } catch (exception: CancellationException) {
                throw exception
            }
        }
    }

    private fun collectNextPage(pageNumber: Int, isPagingRequest: Boolean) {
        // Отменяем предыдущую загрузку всегда, а не только вне пагинации: сюда
        // попадает только пагинация, а поток первой страницы живёт до конца
        // прогрессивного обогащения. Без отмены его эмиссия постера перезапишет
        // уже применённую страницу и список откатится на первую страницу.
        allNewLoadJob?.cancel()
        _uiState.update { state ->
            state.copy(
                isInitialLoading = !isPagingRequest,
                fullScreenErrorMessage = if (isPagingRequest) state.fullScreenErrorMessage else null,
            ).updateMode(HomeFeedMode.AllNew) { md ->
                md.copy(
                    isPaging = isPagingRequest,
                    pagingErrorMessage = null,
                    contentState = if (isPagingRequest) md.contentState else HomeModeContentState.Loading,
                )
            }
        }
        allNewLoadJob = viewModelScope.launch(ioDispatcher) {
            var appliedEmission = false
            try {
                repository.observePage(pageNumber, newPages).collect { result ->
                    when (result) {
                        is PageState.Content -> {
                            // Кэш-эмиссия при пагинации — не новые данные: спиннер
                            // должен остаться, пока не придёт свежая страница. Но если
                            // кэш отдаёт pagingErrorMessage, эмиссию применять нужно —
                            // иначе пользователь теряет сообщение и кнопку повтора.
                            if (result.isStale && result.pagingErrorMessage == null) return@collect
                            appliedEmission = true
                            if (isPagingRequest && result.pagingErrorMessage != null) {
                                showAllNewPagingError(result.pagingErrorMessage, result.items)
                                return@collect
                            }
                            val live = result.items.latestSeriesReleases()
                            val updatedItems = live.withPublicTail(result.previewTail)
                            _uiState.update { state ->
                                state.copy(
                                    isInitialLoading = false,
                                    fullScreenErrorMessage = null,
                                ).updateMode(HomeFeedMode.AllNew) { md ->
                                    md.copy(
                                        items = updatedItems,
                                        previewCount = updatedItems.size - live.size,
                                        isPaging = false,
                                        pagingErrorMessage = result.pagingErrorMessage,
                                        nextPage = result.pageNumber + 1,
                                        hasNextPage = result.hasNextPage,
                                        contentState = HomeModeContentState.Content(updatedItems),
                                    )
                                }.resolveSelection()
                            }
                            if (!isPagingRequest) {
                                homeChannelSyncManager.syncNow()
                            }
                        }
                        is PageState.Error -> {
                            appliedEmission = true
                            if (isPagingRequest && _uiState.value.modeData(HomeFeedMode.AllNew).items.isNotEmpty()) {
                                showAllNewPagingError(result.message)
                                return@collect
                            }
                            _uiState.update { state ->
                                state.copy(
                                    isInitialLoading = false,
                                    fullScreenErrorMessage = result.message,
                                ).updateMode(HomeFeedMode.AllNew) { md ->
                                    md.copy(
                                        isPaging = false,
                                        pagingErrorMessage = null,
                                        contentState = HomeModeContentState.Error(result.message),
                                    )
                                }.resolveSelection()
                            }
                        }
                    }
                }
            } finally {
                // Страховка для реализаций репозитория, чей observePage завершается
                // после одной cache-эмиссии: эмиссия пропущена, а flow уже закрыт —
                // гасим спиннер, иначе он крутится вечно. Нынешний
                // LostFilmRepositoryImpl так не заканчивает, но полагаться на это
                // нельзя.
                if (!appliedEmission) {
                    _uiState.update { state ->
                        state.updateMode(HomeFeedMode.AllNew) { md -> md.copy(isPaging = false) }
                    }
                }
            }
        }
    }

    private fun showAllNewPagingError(message: String, cachedItems: List<ReleaseSummary> = emptyList()) {
        _uiState.update { state ->
            state.updateMode(HomeFeedMode.AllNew) { mode ->
                val items = (mode.items + cachedItems).distinctBy { it.detailsUrl }.latestSeriesReleases()
                mode.copy(items = items, isPaging = false, pagingErrorMessage = message,
                    contentState = HomeModeContentState.Content(items))
            }.resolveSelection()
        }
    }

    private fun loadFavoriteReleases(
        pageNumber: Int = 1,
        isPagingRequest: Boolean = false,
        retainVisibleItemsOnFailure: Boolean = false,
    ) {
        val requestToken = favoriteRequestToken + 1
        favoriteRequestToken = requestToken
        if (!isPagingRequest) {
            favoriteLoadJob?.cancel()
        }
        _uiState.update { state ->
            state.updateMode(HomeFeedMode.Favorites) { md ->
                md.copy(
                    isPaging = isPagingRequest,
                    pagingErrorMessage = null,
                    contentState = if (isPagingRequest || retainVisibleItemsOnFailure) {
                        md.contentState
                    } else {
                        HomeModeContentState.Loading
                    },
                )
            }
        }
        favoriteLoadJob = viewModelScope.launch(ioDispatcher) {
            try {
                favoritesRepository.observeFavoriteReleases(pageNumber).collect { result ->
                    if (favoriteRequestToken != requestToken) {
                        return@collect
                    }
                    _uiState.update { state ->
                        val md = state.modeData(HomeFeedMode.Favorites)
                        when (result) {
                            is FavoriteReleasesResult.Partial -> {
                                val updatedItems = if (isPagingRequest) {
                                    (md.items + result.items).distinctBy { it.detailsUrl }
                                } else {
                                    result.items
                                }
                                val favoriteState = if (updatedItems.isEmpty()) {
                                    md.contentState // keep Loading while streaming
                                } else {
                                    HomeModeContentState.Content(updatedItems)
                                }
                                state.updateMode(HomeFeedMode.Favorites) {
                                    it.copy(
                                        items = updatedItems,
                                        contentState = favoriteState,
                                        isPaging = false,
                                    )
                                }.resolveSelection()
                            }
                            is FavoriteReleasesResult.Success -> {
                                val updatedItems = if (isPagingRequest) {
                                    (md.items + result.items).distinctBy { it.detailsUrl }
                                } else {
                                    result.items
                                }
                                val favoriteState = if (updatedItems.isEmpty()) {
                                    HomeModeContentState.Empty
                                } else {
                                    HomeModeContentState.Content(updatedItems)
                                }
                                state.copy(
                                    favoriteSeriesCount = result.favoriteSeriesCount,
                                ).updateMode(HomeFeedMode.Favorites) {
                                    it.copy(
                                        items = updatedItems,
                                        contentState = favoriteState,
                                        isPaging = false,
                                        pagingErrorMessage = null,
                                        nextPage = result.pageNumber + 1,
                                        hasNextPage = result.hasNextPage,
                                    )
                                }.resolveSelection()
                            }
                            is FavoriteReleasesResult.Unavailable -> {
                                if (retainVisibleItemsOnFailure) {
                                    return@update state.updateMode(HomeFeedMode.Favorites) {
                                        it.copy(isPaging = false)
                                    }.resolveSelection()
                                }
                                if (isPagingRequest && md.items.isNotEmpty()) {
                                    return@update state.updateMode(HomeFeedMode.Favorites) {
                                        it.copy(
                                            isPaging = false,
                                            pagingErrorMessage = result.message ?: "Не удалось загрузить избранное",
                                        )
                                    }.resolveSelection()
                                }
                                val favoriteState = when {
                                    result.message.isNullOrBlank() -> HomeModeContentState.Error("Не удалось загрузить избранное")
                                    result.message.contains("Войдите", ignoreCase = true) -> HomeModeContentState.LoginRequired(result.message)
                                    else -> HomeModeContentState.Error(result.message)
                                }
                                state.copy(
                                    favoriteSeriesCount = null,
                                ).updateMode(HomeFeedMode.Favorites) {
                                    it.copy(
                                        items = emptyList(),
                                        contentState = favoriteState,
                                        isPaging = false,
                                        pagingErrorMessage = null,
                                    )
                                }.resolveSelection()
                            }
                        }
                    }
                }
            } catch (exception: CancellationException) {
                throw exception
            }
        }
    }

    private fun loadFavoriteSeries() {
        favoriteSeriesLoadJob?.cancel()
        _uiState.update { state ->
            state.updateMode(HomeFeedMode.FavoriteSeries) { md ->
                if (md.contentState is HomeModeContentState.Content || md.contentState == HomeModeContentState.Empty) {
                    md
                } else {
                    md.copy(contentState = HomeModeContentState.Loading)
                }
            }
        }
        favoriteSeriesLoadJob = viewModelScope.launch(ioDispatcher) {
            favoritesRepository.observeFavoriteSeries().collect { result ->
                _uiState.update { state ->
                    when (result) {
                        is FavoriteSeriesResult.Success -> state.copy(
                            favoriteSeriesCount = result.items.size,
                        ).updateMode(HomeFeedMode.FavoriteSeries) { md ->
                            md.copy(
                                items = result.items,
                                contentState = if (result.items.isEmpty()) HomeModeContentState.Empty
                                else HomeModeContentState.Content(result.items),
                            )
                        }.resolveSelection()

                        is FavoriteSeriesResult.Unavailable -> {
                            val needsLogin = result.message?.contains("Войдите", ignoreCase = true) == true
                            state.updateMode(HomeFeedMode.FavoriteSeries) { md ->
                                when {
                                    needsLogin -> md.copy(
                                        items = emptyList(),
                                        contentState = HomeModeContentState.LoginRequired(result.message.orEmpty()),
                                    )
                                    md.contentState is HomeModeContentState.Content -> md
                                    else -> md.copy(
                                        items = emptyList(),
                                        contentState = HomeModeContentState.Error(
                                            result.message ?: "Не удалось загрузить избранные сериалы",
                                        ),
                                    )
                                }
                            }.resolveSelection()
                        }
                    }
                }
            }
        }
    }

    fun onCatalogSortChanged(sort: CatalogSort) {
        when (_uiState.value.selectedMode) {
            HomeFeedMode.Movies -> {
                if (sort == _uiState.value.movieSort) return
                preferencesStore.writeCatalogSort(HomeFeedMode.Movies, sort)
                _uiState.update { it.copy(movieSort = sort) }
                loadMovies(pageNumber = 1, isPagingRequest = false)
            }
            HomeFeedMode.Series -> {
                if (sort == _uiState.value.seriesSort) return
                preferencesStore.writeCatalogSort(HomeFeedMode.Series, sort)
                _uiState.update { it.copy(seriesSort = sort) }
                loadSeriesCatalog(pageNumber = 1, isPagingRequest = false)
            }
            else -> Unit
        }
    }

    fun onSeriesStatusChanged(status: SeriesStatus) {
        if (status == _uiState.value.seriesStatus) return
        preferencesStore.writeSeriesStatus(status)
        _uiState.update { it.copy(seriesStatus = status) }
        loadSeriesCatalog(pageNumber = 1, isPagingRequest = false)
    }

    private fun loadMovies(pageNumber: Int, isPagingRequest: Boolean) {
        val sort = _uiState.value.movieSort
        loadCatalogPage(HomeFeedMode.Movies, pageNumber, isPagingRequest) { repository.observeMovies(it, sort) }
    }

    private fun loadSeriesCatalog(pageNumber: Int, isPagingRequest: Boolean) {
        val state = _uiState.value
        loadCatalogPage(HomeFeedMode.Series, pageNumber, isPagingRequest) {
            repository.observeSeriesCatalog(it, state.seriesSort, state.seriesStatus)
        }
    }

    private fun loadCatalogPage(
        mode: HomeFeedMode,
        pageNumber: Int,
        isPagingRequest: Boolean,
        observe: (Int) -> Flow<PageState>,
    ) {
        if (!isPagingRequest) catalogJobs.remove(mode)?.cancel()
        val catalogJob = catalogJobs.getOrPut(mode) { Job(viewModelScope.coroutineContext[Job]) }
        val existingKeys = if (isPagingRequest) {
            _uiState.value.modeData(mode).items.mapTo(mutableSetOf()) { it.detailsUrl }
        } else {
            emptySet()
        }
        _uiState.update { state ->
            state.updateMode(mode) { md ->
                md.copy(
                    isPaging = isPagingRequest,
                    pagingErrorMessage = null,
                    contentState = if (isPagingRequest) md.contentState else HomeModeContentState.Loading,
                )
            }
        }
        viewModelScope.launch(ioDispatcher + catalogJob) {
            var firstPageEmission = true
            var receivedSnapshot = false
            observe(pageNumber).collect { result ->
                when (result) {
                    is PageState.Content -> {
                        val pageItems = result.items.filterNot { it.detailsUrl in existingKeys }
                        val artworkByUrl = pageItems.associateBy { it.detailsUrl }
                        val replacePageContents = firstPageEmission || receivedSnapshot
                        _uiState.update { state ->
                            state.updateMode(mode) { md ->
                                val items = when {
                                    !replacePageContents -> md.items.map { item ->
                                        artworkByUrl[item.detailsUrl] ?: item
                                    }
                                    isPagingRequest -> (md.items + pageItems).distinctBy { it.detailsUrl }
                                    else -> pageItems
                                }
                                val content = if (items.isEmpty()) {
                                    HomeModeContentState.Empty
                                } else {
                                    HomeModeContentState.Content(items)
                                }
                                if (replacePageContents) {
                                    md.copy(
                                        items = items,
                                        contentState = content,
                                        isPaging = false,
                                        pagingErrorMessage = null,
                                        nextPage = result.pageNumber + 1,
                                        hasNextPage = result.hasNextPage,
                                    )
                                } else {
                                    md.copy(items = items, contentState = content)
                                }
                            }.resolveSelection()
                        }
                        firstPageEmission = false
                        receivedSnapshot = result.isStale
                    }
                    is PageState.Error -> _uiState.update { state ->
                        state.updateMode(mode) { md ->
                            if ((isPagingRequest || receivedSnapshot) && md.items.isNotEmpty()) {
                                md.copy(isPaging = false, pagingErrorMessage = result.message)
                            } else {
                                md.copy(
                                    items = emptyList(),
                                    isPaging = false,
                                    pagingErrorMessage = null,
                                    contentState = if (result.loginRequired) {
                                        HomeModeContentState.LoginRequired(result.message)
                                    } else {
                                        HomeModeContentState.Error(result.message)
                                    },
                                )
                            }
                        }.resolveSelection()
                    }
                }
            }
        }
    }
}

private fun applyOptimisticFavoriteChange(
    currentFavoriteItems: List<ReleaseSummary>,
    allNewItems: List<ReleaseSummary>,
    detailsUrl: String,
    isFavorite: Boolean,
): List<ReleaseSummary> {
    val favoriteSeriesSlug = detailsUrl.seriesSlug() ?: return currentFavoriteItems
    val favoriteItemsWithoutSeries = currentFavoriteItems.filterNot { it.detailsUrl.seriesSlug() == favoriteSeriesSlug }
    if (!isFavorite) return favoriteItemsWithoutSeries
    val matchingAllNewItem = allNewItems.firstOrNull { it.detailsUrl.seriesSlug() == favoriteSeriesSlug }
        ?: return currentFavoriteItems
    val matchingAllNewIndex = allNewItems.indexOfFirst { it.detailsUrl == matchingAllNewItem.detailsUrl }
    val insertIndex = favoriteItemsWithoutSeries.indexOfFirst { existing ->
        val idx = allNewItems.indexOfFirst { it.detailsUrl == existing.detailsUrl }
        idx == -1 || idx > matchingAllNewIndex
    }.let { if (it >= 0) it else favoriteItemsWithoutSeries.size }
    return favoriteItemsWithoutSeries.toMutableList().apply { add(insertIndex, matchingAllNewItem) }
}

private fun List<ReleaseSummary>.withPublicTail(tail: List<ReleaseSummary>): List<ReleaseSummary> {
    if (tail.isEmpty()) return this
    val known = mapTo(hashSetOf()) { it.detailsUrl.seriesSlug() ?: it.detailsUrl }
    return this + tail.filter { known.add(it.detailsUrl.seriesSlug() ?: it.detailsUrl) }
}

private fun HomeUiState.withResolvedHomeSelection(
    focusState: HomeFocusState = HomeFocusState(
        rememberedItemKeyByMode = rememberedItemKeyByMode,
        selectedItemKey = selectedItemKey,
    ),
): HomeUiState {
    val normalizedSelectedMode = if (selectedMode in availableModes) selectedMode else HomeFeedMode.AllNew
    val activeItems = itemsForMode(normalizedSelectedMode)
    val preferredKey = focusState.rememberedItemKeyByMode[normalizedSelectedMode]
        ?: preferredDetailsUrl(focusState.selectedItemKey)
        ?: rememberedItemKeyByMode[normalizedSelectedMode]
        ?: preferredDetailsUrl(selectedItemKey)
    val selectedItem = activeItems.firstOrNull { it.detailsUrl == preferredKey } ?: activeItems.firstOrNull()
    return copy(
        selectedMode = normalizedSelectedMode,
        availableModes = availableModes(
            isFavoritesVisible = isFavoritesRailVisible,
            isFavoriteSeriesVisible = isFavoriteSeriesModeVisible,
            isMoviesVisible = isMoviesModeVisible,
            isSeriesVisible = isSeriesModeVisible,
        ),
        rememberedItemKeyByMode = focusState.rememberedItemKeyByMode
            .withDefaultRememberedKeys(this),
        selectedItem = selectedItem,
        selectedItemKey = selectedItem?.detailsUrl,
    )
}

private fun List<ReleaseSummary>.updateWatched(detailsUrl: String, isWatched: Boolean): List<ReleaseSummary> =
    if (none { it.detailsUrl == detailsUrl }) this
    else map { if (it.detailsUrl == detailsUrl) it.copy(isWatched = isWatched) else it }

private fun HomeModeContentState.updateItems(items: List<ReleaseSummary>): HomeModeContentState =
    if (this is HomeModeContentState.Content) HomeModeContentState.Content(items) else this

private fun HomeModeContentState.optimisticallyUpdateFavoriteItems(items: List<ReleaseSummary>): HomeModeContentState {
    if (items.isNotEmpty()) return HomeModeContentState.Content(items)
    return when (this) {
        HomeModeContentState.Loading -> HomeModeContentState.Loading
        HomeModeContentState.Empty -> HomeModeContentState.Empty
        is HomeModeContentState.LoginRequired -> this
        is HomeModeContentState.Error -> this
        is HomeModeContentState.Content -> HomeModeContentState.Empty
    }
}

private fun availableModes(
    isFavoritesVisible: Boolean,
    isFavoriteSeriesVisible: Boolean,
    isMoviesVisible: Boolean,
    isSeriesVisible: Boolean,
): List<HomeFeedMode> = buildList {
    add(HomeFeedMode.AllNew)
    // The former episode favorites feed is retired; favorites contains series only.
    if (isFavoriteSeriesVisible) add(HomeFeedMode.FavoriteSeries)
    if (isMoviesVisible && !SERIES_ONLY) add(HomeFeedMode.Movies)
    if (isSeriesVisible) add(HomeFeedMode.Series)
}

private fun resolvedInitialMode(
    initialSelectedMode: HomeFeedMode,
    isFavoritesVisible: Boolean,
    isFavoriteSeriesVisible: Boolean,
    isMoviesVisible: Boolean,
    isSeriesVisible: Boolean,
): HomeFeedMode {
    return if (initialSelectedMode in availableModes(
            isFavoritesVisible = isFavoritesVisible,
            isFavoriteSeriesVisible = isFavoriteSeriesVisible,
            isMoviesVisible = isMoviesVisible,
            isSeriesVisible = isSeriesVisible,
        )
    ) {
        initialSelectedMode
    } else {
        HomeFeedMode.AllNew
    }
}

private fun itemMode(state: HomeUiState, itemKey: String): HomeFeedMode = when (railIdFromItemKey(itemKey)) {
    HOME_RAIL_FAVORITES -> HomeFeedMode.Favorites
    HOME_RAIL_FAVORITE_SERIES -> HomeFeedMode.FavoriteSeries
    HOME_RAIL_MOVIES -> HomeFeedMode.Movies
    HOME_RAIL_SERIES -> HomeFeedMode.Series
    HOME_RAIL_ALL_NEW -> HomeFeedMode.AllNew
    else -> state.selectedMode
}

private fun preferredDetailsUrl(itemKey: String?): String? {
    if (itemKey.isNullOrBlank()) return null
    return if (itemKey.contains("::")) itemKey.substringAfter("::", "") else itemKey
}

private fun Map<HomeFeedMode, String>.withDefaultRememberedKeys(
    state: HomeUiState,
): Map<HomeFeedMode, String> {
    val current = toMutableMap()
    for (mode in HomeFeedMode.entries) {
        if (mode !in current) {
            state.modeData(mode).items.firstOrNull()?.detailsUrl?.let { current[mode] = it }
        }
    }
    return current
}
