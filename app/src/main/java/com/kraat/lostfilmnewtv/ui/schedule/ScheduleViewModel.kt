package com.kraat.lostfilmnewtv.ui.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kraat.lostfilmnewtv.data.model.FavoriteSeriesResult
import com.kraat.lostfilmnewtv.data.model.ScheduleMonth
import com.kraat.lostfilmnewtv.data.repository.FavoritesRepository
import com.kraat.lostfilmnewtv.playback.PlaybackPreferencesStore
import com.kraat.lostfilmnewtv.ui.home.seriesSlug
import com.kraat.lostfilmnewtv.data.repository.LostFilmRepository
import com.kraat.lostfilmnewtv.data.repository.ScheduleResult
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

@HiltViewModel
class ScheduleViewModel @Inject constructor(
    private val repository: LostFilmRepository,
    private val favoritesRepository: FavoritesRepository,
    private val preferences: PlaybackPreferencesStore,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val _uiState = MutableStateFlow(ScheduleUiState(isLoading = true))
    val uiState: StateFlow<ScheduleUiState> = _uiState.asStateFlow()

    private var started = false
    private var loadJob: Job? = null
    private var favoritesJob: Job? = null
    private var savedSchedule: ScheduleMonth? = null
    private var favoriteSlugs: Set<String>? = null

    fun onStart() {
        if (started) return
        started = true
        load()
    }

    fun onRetry() {
        load()
        if (_uiState.value.favoritesOnly) loadFavorites()
    }

    fun onAuthenticationChanged(authenticated: Boolean) {
        if (authenticated == _uiState.value.canFilterFavorites) return
        favoritesJob?.cancel()
        favoriteSlugs = null
        val filter = authenticated && preferences.readScheduleFavoritesOnly()
        _uiState.update { it.copy(canFilterFavorites = authenticated, favoritesOnly = filter, schedule = savedSchedule) }
        if (filter) loadFavorites()
    }

    fun onToggleFavorites() {
        if (!_uiState.value.canFilterFavorites) return
        val filter = !_uiState.value.favoritesOnly
        preferences.writeScheduleFavoritesOnly(filter)
        _uiState.update { it.copy(favoritesOnly = filter, schedule = visibleSchedule(filter), errorMessage = null) }
        if (filter) loadFavorites()
    }

    private fun loadFavorites() {
        favoritesJob?.cancel()
        favoritesJob = viewModelScope.launch(ioDispatcher) {
            try {
                favoritesRepository.observeFavoriteSeries().collect { result ->
                    if (result is FavoriteSeriesResult.Success) {
                        favoriteSlugs = result.items.mapNotNull { it.detailsUrl.seriesSlug() }.toSet()
                        _uiState.update { it.copy(schedule = visibleSchedule(it.favoritesOnly), errorMessage = null) }
                    } else if (favoriteSlugs == null) {
                        _uiState.update { it.copy(errorMessage = "Не удалось загрузить избранное для расписания") }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _uiState.update { it.copy(errorMessage = "Не удалось загрузить избранное для расписания") }
            }
        }
    }

    private fun visibleSchedule(favoritesOnly: Boolean): ScheduleMonth? {
        val schedule = savedSchedule ?: return null
        val slugs = favoriteSlugs ?: return schedule
        if (!favoritesOnly) return schedule
        return schedule.copy(days = schedule.days.mapNotNull { day ->
            val items = day.items.filter { it.targetUrl.seriesSlug() in slugs }
            if (items.isEmpty()) null else day.copy(items = items)
        })
    }

    private fun load() {
        loadJob?.cancel()
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        loadJob = viewModelScope.launch(ioDispatcher) {
            repository.observeSchedule().collect { result ->
            when (result) {
                is ScheduleResult.Success -> {
                    savedSchedule = result.schedule
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            schedule = visibleSchedule(it.favoritesOnly),
                            errorMessage = null,
                        )
                    }
                }
                is ScheduleResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = result.message,
                        )
                    }
                }
            }
            }
        }
    }
}
