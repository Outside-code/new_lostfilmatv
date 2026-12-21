package com.kraat.lostfilmnewtv.ui.guide

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import com.kraat.lostfilmnewtv.data.model.ReleaseDetails
import com.kraat.lostfilmnewtv.playback.history.PlaybackHistoryEntry
import com.kraat.lostfilmnewtv.playback.history.episodeAndPositionLabel
import com.kraat.lostfilmnewtv.playback.history.latestUnfinishedSeriesEpisode
import com.kraat.lostfilmnewtv.playback.season.openSeriesTrailer
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun SeriesGuideRoute(
    onPlayEpisode: (String) -> Unit,
    onHome: () -> Unit = {},
    launchMessage: String? = null,
    clearMessage: () -> Unit = {},
    viewModel: SeriesGuideViewModel? = null,
    onOpenAuth: () -> Unit = {},
    onFavoriteChanged: (String, Boolean) -> Unit = { _, _ -> },
    playbackHistory: List<PlaybackHistoryEntry> = emptyList(),
    isResumingEpisode: Boolean = false,
    onResumeEpisode: (PlaybackHistoryEntry) -> Unit = {},
    initialPreview: ReleaseDetails? = null,
    isAuthenticated: Boolean = false,
) {
    val routeViewModel: SeriesGuideViewModel = viewModel ?: hiltViewModel()
    val state = routeViewModel.uiState.collectAsStateWithLifecycle()
    val resumeEpisode = playbackHistory.latestUnfinishedSeriesEpisode(state.value.seriesUrl)

    LaunchedEffect(Unit) { routeViewModel.onStart(initialPreview) }
    val context = LocalContext.current
    LaunchedEffect(state.value.requiresLogin) {
        if (state.value.requiresLogin) { routeViewModel.consumeLoginRequest(); onOpenAuth() }
    }
    LaunchedEffect(state.value.favoriteContentVersion) {
        if (state.value.favoriteContentVersion > 0) {
            onFavoriteChanged(state.value.seriesUrl, state.value.isFavorite == true)
        }
    }

    val current = state.value
    val display = if (current.isLoading && current.title.isBlank() && initialPreview != null) {
        current.copy(title = initialPreview.titleRu, backdropUrl = initialPreview.backdropUrl,
            posterUrl = initialPreview.posterUrl, overview = initialPreview.episodeOverviewRu)
    } else current
    val seasons = remember(display.seasons, playbackHistory) {
        display.seasons.withPlaybackMarks(playbackHistory)
    }
    SeriesGuideScreen(
        state = display.copy(seasons = seasons, actionMessage = launchMessage ?: current.actionMessage),
        onRetry = routeViewModel::onRetry,
        onSeasonSelected = routeViewModel::onSeasonSelected,
        onEpisodeClick = onPlayEpisode,
        onHome = onHome,
        onEpisodeFocused = { url -> clearMessage(); routeViewModel.onEpisodeFocused(url, isAuthenticated) },
        onFavoriteClick = routeViewModel::onFavoriteClick,
        resumeEpisodeLabel = resumeEpisode?.episodeAndPositionLabel(),
        isResumingEpisode = isResumingEpisode,
        onResumeEpisode = { resumeEpisode?.let(onResumeEpisode) },
        onTrailerClick = {
            val guide = state.value
            openSeriesTrailer(context, guide.title, guide.trailerUrl)
        },
    )
}
