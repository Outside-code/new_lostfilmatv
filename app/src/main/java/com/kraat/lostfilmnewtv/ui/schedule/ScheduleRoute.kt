package com.kraat.lostfilmnewtv.ui.schedule

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kraat.lostfilmnewtv.data.model.ScheduleItem

@Composable
fun ScheduleRoute(
    onOpenItem: (ScheduleItem) -> Unit,
    isAuthenticated: Boolean = false,
) {
    val viewModel: ScheduleViewModel = hiltViewModel()
    val state = viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { viewModel.onStart() }
    LaunchedEffect(isAuthenticated) { viewModel.onAuthenticationChanged(isAuthenticated) }

    ScheduleScreen(
        state = state.value,
        onRetry = viewModel::onRetry,
        onOpenItem = onOpenItem,
        onToggleFavorites = viewModel::onToggleFavorites,
    )
}
