package com.kraat.lostfilmnewtv.ui.overview

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kraat.lostfilmnewtv.data.model.ReleaseDetails
import com.kraat.lostfilmnewtv.data.model.SeriesOverview
import com.kraat.lostfilmnewtv.data.model.preferBackdropArtwork
import com.kraat.lostfilmnewtv.data.model.preferKnownArtwork
import com.kraat.lostfilmnewtv.data.repository.LostFilmRepository
import com.kraat.lostfilmnewtv.data.repository.SeriesOverviewResult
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
class SeriesOverviewViewModel @Inject constructor(
    private val repository: LostFilmRepository,
    private val savedStateHandle: SavedStateHandle,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SeriesOverviewUiState())
    val uiState: StateFlow<SeriesOverviewUiState> = _uiState.asStateFlow()

    private var started = false
    private var loadRequestToken = 0
    private var loadJob: Job? = null

    fun onStart(initialPreview: ReleaseDetails? = null) {
        if (started) return
        started = true
        initialPreview?.let(::showPreview)
        loadOverview()
    }

    fun onRetry() = loadOverview()

    private fun showPreview(preview: ReleaseDetails) {
        _uiState.update {
            it.copy(overview = SeriesOverview(
                seriesUrl = preview.detailsUrl,
                titleRu = preview.titleRu,
                posterUrl = preview.posterUrl,
                backdropUrl = preview.backdropUrl,
                tmdbRating = preview.tmdbRating,
            ))
        }
    }

    private fun loadOverview() {
        val detailsUrl = savedStateHandle.get<String>(AppDestination.SeriesOverview.detailsUrlArg).orEmpty()
        val requestToken = ++loadRequestToken
        loadJob?.cancel()
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }

        loadJob = viewModelScope.launch(ioDispatcher) {
            if (_uiState.value.overview == null) {
                val preview = repository.restoreCardPreview(detailsUrl)
                if (loadRequestToken != requestToken) return@launch
                preview?.let(::showPreview)
            }
            repository.observeSeriesOverview(detailsUrl).collect { result ->
                if (loadRequestToken != requestToken) return@collect
                when (result) {
                    is SeriesOverviewResult.Success -> _uiState.update { previous ->
                        val overview = result.overview
                        SeriesOverviewUiState(overview = overview.copy(
                            posterUrl = overview.posterUrl.preferKnownArtwork(previous.overview?.posterUrl),
                            backdropUrl = overview.backdropUrl.preferBackdropArtwork(previous.overview?.backdropUrl),
                            tmdbRating = overview.tmdbRating ?: previous.overview?.tmdbRating,
                        ))
                    }
                    is SeriesOverviewResult.Error ->
                        _uiState.update { it.copy(isLoading = false, errorMessage = result.message) }
                }
            }
        }
    }
}
