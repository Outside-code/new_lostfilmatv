package com.kraat.lostfilmnewtv.ui.schedule

import com.kraat.lostfilmnewtv.SERIES_ONLY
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
    @Volatile private var savedSchedule: ScheduleMonth? = null

    fun onStart() {
        if (started) {
            if (SERIES_ONLY && _uiState.value.canFilterFavorites && favoritesJob?.isActive != true) loadFavorites()
            return
        }
        started = true
        load()
    }

    fun onRetry() {
        load()
        if (_uiState.value.favoritesOnly || _uiState.value.favoritesError) loadFavorites()
    }

    fun onAuthenticationChanged(authenticated: Boolean) {
        if (authenticated == _uiState.value.canFilterFavorites) return
        favoritesJob?.cancel()
        val filter = authenticated && preferences.readScheduleFavoritesOnly()
        _uiState.update {
            it.copy(canFilterFavorites = authenticated, favoritesOnly = filter, schedule = savedSchedule,
                favoriteSeries = null, favoritesError = false)
        }
        if (authenticated && (filter || SERIES_ONLY)) loadFavorites()
    }

    fun onToggleFavorites() {
        if (!_uiState.value.canFilterFavorites) return
        val filter = !_uiState.value.favoritesOnly
        preferences.writeScheduleFavoritesOnly(filter)
        _uiState.update { it.copy(favoritesOnly = filter, schedule = visibleSchedule(filter, it.favoriteSeries)) }
        if (filter && favoritesJob?.isActive != true) loadFavorites()
    }

    private fun loadFavorites() {
        favoritesJob?.cancel()
        _uiState.update { it.copy(favoritesError = false) }
        favoritesJob = viewModelScope.launch(ioDispatcher) {
            try {
                favoritesRepository.observeFavoriteSeries().collect { result ->
                    if (result is FavoriteSeriesResult.Success) {
                        val slugs = result.items.mapNotNull { it.detailsUrl.seriesSlug() }.toSet()
                        _uiState.update {
                            if (!it.canFilterFavorites) it else it.copy(
                                schedule = visibleSchedule(it.favoritesOnly, slugs),
                                favoriteSeries = slugs,
                                favoritesError = false,
                            )
                        }
                    } else {
                        favoritesFailed()
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                favoritesFailed()
            }
        }
    }

    private fun favoritesFailed() {
        _uiState.update { it.copy(favoritesError = it.canFilterFavorites && it.favoriteSeries == null) }
    }

    private fun visibleSchedule(favoritesOnly: Boolean, favoriteSlugs: Set<String>?): ScheduleMonth? {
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
                            schedule = visibleSchedule(it.favoritesOnly, it.favoriteSeries),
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
