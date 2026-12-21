package com.kraat.lostfilmnewtv.ui.overview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kraat.lostfilmnewtv.data.model.ReleaseDetails

@Composable
fun MovieOverviewRoute(initialPreview: ReleaseDetails? = null) {
    val viewModel: MovieOverviewViewModel = hiltViewModel()
    val state = viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { viewModel.onStart(initialPreview) }

    MovieOverviewScreen(
        state = state.value,
        onRetry = viewModel::onRetry,
    )
}
