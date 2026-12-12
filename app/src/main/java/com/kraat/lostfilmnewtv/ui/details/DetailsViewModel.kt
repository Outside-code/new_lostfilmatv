package com.kraat.lostfilmnewtv.ui.details

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kraat.lostfilmnewtv.data.model.FavoriteMutationResult
import com.kraat.lostfilmnewtv.data.model.ReleaseDetails
import com.kraat.lostfilmnewtv.data.model.withCardPreview
import com.kraat.lostfilmnewtv.data.repository.DetailsResult
import com.kraat.lostfilmnewtv.data.repository.LostFilmRepository
import com.kraat.lostfilmnewtv.data.repository.FavoritesRepository
import com.kraat.lostfilmnewtv.navigation.AppDestination
import com.kraat.lostfilmnewtv.playback.PlaybackPreferencesStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class DetailsViewModel @Inject constructor(
    private val repository: LostFilmRepository,
    private val favoritesRepository: FavoritesRepository,
    private val savedStateHandle: SavedStateHandle,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val preferencesStore: PlaybackPreferencesStore? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DetailsUiState())
    val uiState: StateFlow<DetailsUiState> = _uiState.asStateFlow()

    // isAuthenticated читается из SavedStateHandle — передаётся через nav-аргумент
    private val isAuthenticated: Boolean
        get() = savedStateHandle.get<Boolean>(AppDestination.Details.isAuthenticatedArg) ?: true

    private var started = false
    private var loadRequestToken = 0
    private var loadJob: Job? = null
    private var watchedStateJob: Job? = null
    private var hasValidSession = isAuthenticated

    fun onStart(initialPreview: ReleaseDetails? = null) {
        if (started) return
        started = true
        if (initialPreview != null) _uiState.update { it.copy(details = initialPreview) }
        loadDetails()
    }

    fun onAuthenticationChanged(isAuthenticated: Boolean) {
        val authStateChanged = hasValidSession != isAuthenticated
        hasValidSession = isAuthenticated

        if (!started) {
            return
        }

        val needsFavoriteRefresh = isAuthenticated && authStateChanged && _uiState.value.details?.let { details ->
            details.favoriteTargetId == null || details.isFavorite == null
        } == true
        val needsWatchedRefresh = isAuthenticated && authStateChanged && _uiState.value.details?.playEpisodeId != null

        if (needsFavoriteRefresh) {
            loadDetails()
        } else {
            _uiState.update { it.withFavoritePresentation().withWatchedPresentation() }
            if (needsWatchedRefresh) {
                refreshWatchedState(
                    requestToken = loadRequestToken,
                    detailsUrl = _uiState.value.details?.detailsUrl.orEmpty(),
                    playEpisodeId = _uiState.value.details?.playEpisodeId,
                )
            }
        }
    }

    fun onRetry() = loadDetails()

    suspend fun markEpisodeWatched(detailsUrl: String, playEpisodeId: String): Boolean = withContext(ioDispatcher) {
        val marked = try {
            repository.setEpisodeWatched(detailsUrl, playEpisodeId, targetWatched = true) == true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(TAG, "Could not mark the episode as watched", error)
            false
        }
        if (marked && _uiState.value.details?.detailsUrl == detailsUrl) {
            watchedStateJob?.cancel()
            _uiState.update { state ->
                state.copy(isWatched = true, isWatchedStateLoading = false).withWatchedPresentation()
            }
        }
        marked
    }

    fun onWatchedClick() {
        val currentState = _uiState.value
        val currentDetails = currentState.details ?: return
        val currentWatched = currentState.isWatched ?: return
        val playEpisodeId = currentDetails.playEpisodeId ?: return
        if (currentState.isWatchedMutationInFlight) return

        _uiState.update {
            it.copy(
                isWatchedMutationInFlight = true,
                watchedStatusMessage = null,
            ).withWatchedPresentation()
        }

        viewModelScope.launch(ioDispatcher) {
            val targetWatched = !currentWatched
            watchedStateJob?.cancel()
            val effectiveWatched = try {
                repository.setEpisodeWatched(currentDetails.detailsUrl, playEpisodeId, targetWatched)
            } catch (error: CancellationException) {
                _uiState.update { it.copy(isWatchedMutationInFlight = false).withWatchedPresentation() }
                throw error
            } catch (error: Exception) {
                Log.w(TAG, "Could not update the watched status", error)
                null
            }
            _uiState.update { state ->
                when {
                    effectiveWatched == null -> {
                        state.copy(
                            isWatchedMutationInFlight = false,
                            watchedStatusMessage = "Не удалось обновить статус просмотра",
                        ).withWatchedPresentation()
                    }

                    else -> {
                        state.copy(
                            isWatched = effectiveWatched,
                            isWatchedMutationInFlight = false,
                            watchedContentVersion = state.watchedContentVersion + 1,
                            watchedStatusMessage = if (effectiveWatched) {
                                "Отмечено как просмотренное"
                            } else {
                                "Отмечено как непросмотренное"
                            },
                        ).withWatchedPresentation()
                    }
                }
            }
        }
    }

    fun onFavoriteClick() {
        val currentState = _uiState.value
        val currentDetails = currentState.details ?: return
        val currentFavorite = currentDetails.isFavorite ?: return
        if (currentState.isFavoriteMutationInFlight || currentDetails.favoriteTargetId == null) return

        _uiState.update { it.copy(isFavoriteMutationInFlight = true, favoriteStatusMessage = null).withFavoritePresentation() }

        viewModelScope.launch(ioDispatcher) {
            val targetFavorite = !currentFavorite
            val result = try {
                favoritesRepository.setFavorite(currentDetails.detailsUrl, targetFavorite)
            } catch (error: CancellationException) {
                _uiState.update { it.copy(isFavoriteMutationInFlight = false).withFavoritePresentation() }
                throw error
            } catch (error: Exception) {
                Log.w(TAG, "Could not update favorites", error)
                FavoriteMutationResult.Error("Не удалось обновить избранное")
            }
            when (result) {
                FavoriteMutationResult.Updated -> _uiState.update { state ->
                    state.copy(
                        details = state.details?.copy(isFavorite = targetFavorite),
                        isFavoriteMutationInFlight = false,
                        favoriteStatusMessage = if (targetFavorite) "Добавлено в избранное" else "Удалено из избранного",
                        favoriteContentVersion = state.favoriteContentVersion + 1,
                    ).withFavoritePresentation()
                }
                FavoriteMutationResult.NoOp -> _uiState.update { state ->
                    state.copy(
                        details = state.details?.copy(isFavorite = targetFavorite),
                        isFavoriteMutationInFlight = false,
                        favoriteStatusMessage = null,
                    ).withFavoritePresentation()
                }
                is FavoriteMutationResult.RequiresLogin -> {
                    hasValidSession = false
                    _uiState.update { state ->
                        state.copy(isFavoriteMutationInFlight = false, favoriteStatusMessage = result.message).withFavoritePresentation()
                    }
                }
                is FavoriteMutationResult.Error -> _uiState.update { state ->
                    state.copy(isFavoriteMutationInFlight = false, favoriteStatusMessage = "Не удалось обновить избранное").withFavoritePresentation()
                }
            }
        }
    }

    private fun loadDetails() {
        val detailsUrl = savedStateHandle.get<String>(AppDestination.Details.detailsUrlArg).orEmpty()
        val requestToken = ++loadRequestToken
        loadJob?.cancel()
        watchedStateJob?.cancel()
        _uiState.update {
            it.copy(
                isLoading = true,
                isCheckingPlayback = hasValidSession,
                playbackCheckFailed = false,
                errorMessage = null,
                isWatchedStateLoading = false,
            ).withWatchedPresentation()
        }

        loadJob = viewModelScope.launch(ioDispatcher) {
            try {
                if (_uiState.value.details == null) {
                    val preview = repository.restoreCardPreview(detailsUrl)
                    if (loadRequestToken != requestToken) return@launch
                    if (preview != null) _uiState.update { it.copy(details = preview) }
                }
                when (val result = repository.loadDetailsPreview(detailsUrl)) {
                    is DetailsResult.Success -> {
                        if (loadRequestToken != requestToken) return@launch
                        _uiState.update {
                            it.copy(
                                details = result.details.withCardPreview(it.details),
                                isLoading = false,
                                isCheckingPlayback = hasValidSession && result.details.torrentLinks.isEmpty(),
                                errorMessage = null,
                            ).withFavoritePresentation().withWatchedPresentation()
                        }
                        var watchedEpisodeId: String? = null
                        repository.observeDetailsExtras(result.details).collect { refreshed ->
                            if (loadRequestToken != requestToken) return@collect
                            _uiState.update { state ->
                                when (refreshed) {
                                    is DetailsResult.Success -> state.copy(
                                        details = refreshed.details.withCardPreview(state.details),
                                        isCheckingPlayback = false,
                                    ).withFavoritePresentation().withWatchedPresentation()
                                    is DetailsResult.Error -> state.copy(
                                        isCheckingPlayback = false,
                                        playbackCheckFailed = true,
                                    )
                                }
                            }
                            val episodeId = (refreshed as? DetailsResult.Success)?.details?.playEpisodeId
                                ?: result.details.playEpisodeId
                            if (episodeId != null && episodeId != watchedEpisodeId) {
                                watchedEpisodeId = episodeId
                                refreshWatchedState(requestToken, result.details.detailsUrl, episodeId)
                            }
                        }
                    }
                    is DetailsResult.Error -> {
                        if (loadRequestToken != requestToken) return@launch
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                isCheckingPlayback = false,
                                errorMessage = result.message,
                            ).withFavoritePresentation().withWatchedPresentation()
                        }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w(TAG, "Could not load release details", error)
                if (loadRequestToken == requestToken) _uiState.update {
                    it.copy(isLoading = false, isCheckingPlayback = false,
                        errorMessage = "Не удалось загрузить сведения")
                }
            }
        }
    }

    private companion object {
        const val TAG = "DetailsViewModel"
    }

    private fun refreshWatchedState(
        requestToken: Int,
        detailsUrl: String,
        playEpisodeId: String?,
    ) {
        if (!hasValidSession || playEpisodeId == null) {
            _uiState.update { it.copy(isWatchedStateLoading = false).withWatchedPresentation() }
            return
        }

        _uiState.update { it.copy(isWatchedStateLoading = true).withWatchedPresentation() }
        watchedStateJob?.cancel()
        val versionOnRequest = _uiState.value.watchedContentVersion
        watchedStateJob = viewModelScope.launch(ioDispatcher) {
            val watchedState = try {
                repository.loadWatchedState(detailsUrl)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w(TAG, "Could not load the watched status", error)
                null
            }
            if (loadRequestToken != requestToken) return@launch
            _uiState.update { state ->
                val canApply = !state.isWatchedMutationInFlight && state.watchedContentVersion == versionOnRequest
                state.copy(
                    isWatched = if (canApply) watchedState ?: state.isWatched else state.isWatched,
                    isWatchedStateLoading = false,
                ).withWatchedPresentation()
            }
        }
    }

    private fun DetailsUiState.withFavoritePresentation(): DetailsUiState {
        val currentDetails = details ?: return copy(favoriteActionLabel = "", isFavoriteActionEnabled = false)
        if (isFavoriteMutationInFlight) return copy(favoriteActionLabel = "Сохраняем...", isFavoriteActionEnabled = false)
        if (!hasValidSession) return copy(favoriteActionLabel = "Войдите в LostFilm", isFavoriteActionEnabled = false)
        if (currentDetails.favoriteTargetId == null) return copy(favoriteActionLabel = "Избранное недоступно", isFavoriteActionEnabled = false)
        return when (currentDetails.isFavorite) {
            true -> copy(favoriteActionLabel = "Убрать из избранного", isFavoriteActionEnabled = true)
            false -> copy(favoriteActionLabel = "Добавить в избранное", isFavoriteActionEnabled = true)
            null -> copy(favoriteActionLabel = "Избранное недоступно", isFavoriteActionEnabled = false)
        }
    }

    private fun DetailsUiState.withWatchedPresentation(): DetailsUiState {
        val currentDetails = details ?: return copy(watchedActionLabel = "", isWatchedActionEnabled = false)
        if (!hasValidSession) return copy(watchedActionLabel = "Войдите в LostFilm", isWatchedActionEnabled = false)
        if (currentDetails.playEpisodeId == null) return copy(watchedActionLabel = "Статус недоступен", isWatchedActionEnabled = false)
        if (isWatchedMutationInFlight) return copy(watchedActionLabel = "Сохраняем...", isWatchedActionEnabled = false)
        if (isWatchedStateLoading) return copy(watchedActionLabel = "Проверяем статус...", isWatchedActionEnabled = false)
        return when (isWatched) {
            true -> copy(watchedActionLabel = "Просмотрено", isWatchedActionEnabled = true)
            false -> copy(watchedActionLabel = "Не просмотрено", isWatchedActionEnabled = true)
            null -> copy(watchedActionLabel = "Статус недоступен", isWatchedActionEnabled = false)
        }
    }
}
