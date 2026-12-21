package com.kraat.lostfilmnewtv.ui.guide

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kraat.lostfilmnewtv.data.repository.LostFilmRepository
import com.kraat.lostfilmnewtv.data.repository.FavoritesRepository
import com.kraat.lostfilmnewtv.data.model.FavoriteMutationResult
import com.kraat.lostfilmnewtv.data.model.SeriesGuide
import com.kraat.lostfilmnewtv.data.model.ReleaseDetails
import com.kraat.lostfilmnewtv.data.model.preferKnownArtwork
import com.kraat.lostfilmnewtv.data.parser.isLostFilmCatalogPreview
import com.kraat.lostfilmnewtv.data.repository.DetailsResult
import com.kraat.lostfilmnewtv.playback.history.releaseKey
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import com.kraat.lostfilmnewtv.data.repository.SeriesGuideResult
import com.kraat.lostfilmnewtv.navigation.AppDestination
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class SeriesGuideViewModel @Inject constructor(
    private val repository: LostFilmRepository,
    private val savedStateHandle: SavedStateHandle,
    private val favoritesRepository: FavoritesRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SeriesGuideUiState(isLoading = true))
    val uiState: StateFlow<SeriesGuideUiState> = _uiState.asStateFlow()

    private var started = false
    private var loadRequestToken = 0
    private var loadJob: Job? = null

    fun onStart(initialPreview: ReleaseDetails? = null) {
        if (started) return
        started = true
        initialPreview?.let(::showPreview)
        loadGuide()
    }

    private var previewJob: Job? = null

    internal fun onEpisodeFocused(url: String?, authenticated: Boolean) {
        val firstFocus = previewJob == null
        previewJob?.cancel()
        if (url == null) return
        previewJob = viewModelScope.launch(ioDispatcher) {
            if (!firstFocus) delay(150)
            val details = (repository.loadDetailsPreview(url) as? DetailsResult.Success)?.details ?: return@launch
            ensureActive()
            _uiState.update { state ->
                state.copy(
                    previewUrl = url,
                    overview = details.episodeOverviewRu ?: state.overview.takeIf { state.previewUrl == url },
                    backdropUrl = state.backdropUrl?.takeIf(String::isNotBlank) ?: details.backdropUrl,
                    posterUrl = state.posterUrl?.takeIf(String::isNotBlank) ?: details.posterUrl,
                )
            }
            if (authenticated) {
                try {
                    repository.prefetchEpisodePlayback(details)
                } catch (_: java.io.IOException) {
                    // Playback retries when the user confirms the episode.
                }
            }
        }
    }

    fun onRetry() = loadGuide()

    fun onSeasonSelected(index: Int) {
        _uiState.update { it.copy(selectedSeasonIndex = index) }
    }

    fun onFavoriteClick() {
        val state = _uiState.value
        if (state.isFavoriteBusy) return
        val url = state.seriesUrl.ifBlank {
            savedStateHandle.get<String>(AppDestination.SeriesGuide.detailsUrlArg).orEmpty().substringBefore("/season_")
        }
        val target = state.isFavorite != true
        _uiState.update { it.copy(isFavoriteBusy = true, actionMessage = null) }
        viewModelScope.launch(ioDispatcher) {
            try {
                when (favoritesRepository.setFavorite(url, target)) {
                    FavoriteMutationResult.Updated, FavoriteMutationResult.NoOp -> _uiState.update {
                        it.copy(isFavorite = target, favoriteContentVersion = it.favoriteContentVersion + 1,
                            actionMessage = if (target) "Добавлено в избранное" else "Удалено из избранного")
                    }
                    is FavoriteMutationResult.RequiresLogin -> _uiState.update { it.copy(requiresLogin = true) }
                    is FavoriteMutationResult.Error -> _uiState.update { it.copy(actionMessage = "Не удалось обновить избранное") }
                }
            } finally { _uiState.update { it.copy(isFavoriteBusy = false) } }
        }
    }

    fun consumeLoginRequest() { _uiState.update { it.copy(requiresLogin = false) } }

    private fun showPreview(preview: ReleaseDetails) {
        _uiState.update {
            it.copy(
                title = preview.titleRu,
                seriesUrl = it.seriesUrl.ifBlank { preview.detailsUrl },
                posterUrl = preview.posterUrl,
                backdropUrl = preview.backdropUrl,
                previewUrl = preview.detailsUrl,
                overview = preview.episodeOverviewRu,
            )
        }
    }

    private fun loadGuide() {
        val detailsUrl = savedStateHandle.get<String>(AppDestination.SeriesGuide.detailsUrlArg).orEmpty()
        val requestToken = ++loadRequestToken
        loadJob?.cancel()
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }

        loadJob = viewModelScope.launch(ioDispatcher) {
            if (_uiState.value.title.isBlank()) {
                val preview = repository.restoreCardPreview(detailsUrl)
                if (loadRequestToken != requestToken) return@launch
                preview?.let(::showPreview)
            }
            var guideDisplayed = false
            repository.observeSeriesGuide(detailsUrl).collect { result ->
                if (loadRequestToken != requestToken) return@collect
                when (result) {
                    is SeriesGuideResult.Success -> {
                        val guide = result.guide.copy(seasons = result.guide.seasons.visibleSeasons())
                        _uiState.update { previous ->
                            val listed = if (guideDisplayed) {
                                val selected = previous.seasons.getOrNull(previous.selectedSeasonIndex)?.seasonNumber
                                previous.copy(
                                    seasons = guide.seasons,
                                    selectedSeasonIndex = guide.seasons.indexOfFirst { it.seasonNumber == selected }.coerceAtLeast(0),
                                    isFavorite = if (previous.favoriteContentVersion > 0) previous.isFavorite else guide.isFavorite,
                                    trailerUrl = guide.trailerUrl,
                                    artworkId = guide.artworkId ?: previous.artworkId,
                                )
                            } else SeriesGuideUiState(
                                title = guide.seriesTitleRu,
                                artworkId = guide.artworkId,
                                previewUrl = previous.previewUrl,
                                overview = previous.overview,
                                backdropUrl = previous.backdropUrl,
                                selectedSeasonIndex = guide.initialSeasonIndex(),
                                seriesUrl = guide.seriesUrl,
                                isFavorite = guide.isFavorite,
                                trailerUrl = guide.trailerUrl,
                                seasons = guide.seasons,
                                selectedEpisodeDetailsUrl = guide.selectedEpisodeDetailsUrl,
                            )
                            listed.copy(
                                posterUrl = if (isLostFilmCatalogPreview(guide.posterUrl) && !previous.posterUrl.isNullOrBlank()) {
                                    previous.posterUrl
                                } else {
                                    guide.posterUrl.preferKnownArtwork(previous.posterUrl)
                                },
                            )
                        }
                        guideDisplayed = true
                    }
                    is SeriesGuideResult.Error -> if (!guideDisplayed)
                        _uiState.update { it.copy(isLoading = false, errorMessage = result.message) }
                }
            }
        }
    }
}

internal fun SeriesGuide.initialSeasonIndex(): Int {
    val target = selectedEpisodeDetailsUrl?.releaseKey()
    if (target != null && "/episode_" in target) {
        val exact = seasons.indexOfFirst { season -> season.episodes.any { it.detailsUrl.releaseKey() == target } }
        if (exact >= 0) return exact
    }
    return seasons.indexOfFirst { season -> season.episodes.any { it.isAvailable } }.coerceAtLeast(0)
}
