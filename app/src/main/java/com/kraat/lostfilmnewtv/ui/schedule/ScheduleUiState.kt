package com.kraat.lostfilmnewtv.ui.schedule

import com.kraat.lostfilmnewtv.data.model.ScheduleMonth

data class ScheduleUiState(
    val isLoading: Boolean = false,
    val schedule: ScheduleMonth? = null,
    val errorMessage: String? = null,
    val favoritesOnly: Boolean = false,
    val favoriteSeries: Set<String>? = null,
    val favoritesError: Boolean = false,
    val canFilterFavorites: Boolean = false,
)
