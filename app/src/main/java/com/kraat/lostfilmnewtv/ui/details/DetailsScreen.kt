package com.kraat.lostfilmnewtv.ui.details

import androidx.core.net.toUri
import com.kraat.lostfilmnewtv.ui.theme.LocalAppearance
import com.kraat.lostfilmnewtv.ui.theme.LocalLostFilmPalette
import com.kraat.lostfilmnewtv.ui.theme.LostFilmAppearance
import com.kraat.lostfilmnewtv.ui.theme.titleFont
import android.content.Intent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.requiredWidthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import com.kraat.lostfilmnewtv.ui.components.rememberRussianDescription
import com.kraat.lostfilmnewtv.ui.home.requestFocusWhenReady
import kotlinx.coroutines.delay
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.kraat.lostfilmnewtv.playback.PlaybackQualityPreference
import com.kraat.lostfilmnewtv.ui.components.TvBackdrop
import com.kraat.lostfilmnewtv.ui.components.DetailPosterImage
import com.kraat.lostfilmnewtv.data.model.ReleaseDetails
import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import com.kraat.lostfilmnewtv.data.model.TmdbEpisodeOverviewSource
import com.kraat.lostfilmnewtv.ui.components.ShimmerSkeletonBox
import com.kraat.lostfilmnewtv.ui.components.rememberShimmerSkeletonBrush
import com.kraat.lostfilmnewtv.ui.theme.BackgroundPrimary
import com.kraat.lostfilmnewtv.ui.theme.DetailsAccentGold
import com.kraat.lostfilmnewtv.ui.theme.DetailsAccentGoldFocus
import com.kraat.lostfilmnewtv.ui.theme.FocusBorder
import com.kraat.lostfilmnewtv.ui.theme.SelectionSurface
import com.kraat.lostfilmnewtv.ui.theme.DetailsBackgroundMid
import com.kraat.lostfilmnewtv.ui.theme.DetailsBackgroundTop
import com.kraat.lostfilmnewtv.ui.theme.DetailsBorderDefault
import com.kraat.lostfilmnewtv.ui.theme.DetailsSurfaceCard
import com.kraat.lostfilmnewtv.ui.theme.DetailsSurfaceFocused
import com.kraat.lostfilmnewtv.ui.theme.DetailsSurfaceSoft
import com.kraat.lostfilmnewtv.ui.theme.DetailsTextMuted
import com.kraat.lostfilmnewtv.ui.theme.DetailsTextSecondary
import com.kraat.lostfilmnewtv.ui.theme.TextPrimary
import kotlin.math.roundToInt

private val detailsWhitespaceRegex = Regex("""\s+""")
private val detailsNextEpisodeRegex = Regex("""Следующая серия:\s*(.+)$""", RegexOption.IGNORE_CASE)

@Composable
fun DetailsScreen(
    state: DetailsUiState,
    isAuthenticated: Boolean,
    onRetry: () -> Unit,
    onWatchedClick: () -> Unit = {},
    onFavoriteClick: () -> Unit = {},
    onMovieOverviewClick: () -> Unit = {},
    onSeriesOverviewClick: () -> Unit = {},
    onSeriesGuideClick: () -> Unit = {},
    onAuthClick: () -> Unit = {},
) {
    val context = LocalContext.current
    val torrentRows = state.details?.toTorrentRows().orEmpty()

    DetailsScreen(
        state = state,
        isAuthenticated = isAuthenticated,
        availableTorrentRowsCount = torrentRows.size,
        playbackRow = resolvePreferredTorrentRow(PlaybackQualityPreference.Q1080, torrentRows),
        torrServeMessage = null,
        activeTorrServeRowId = null,
        isTorrServeBusy = false,
        onRetry = onRetry,
        onWatchedClick = onWatchedClick,
        onFavoriteClick = onFavoriteClick,
        onMovieOverviewClick = onMovieOverviewClick,
        onSeriesOverviewClick = onSeriesOverviewClick,
        onSeriesGuideClick = onSeriesGuideClick,
        onAuthClick = onAuthClick,
        onOpenTorrServe = { _, url ->
            context.startActivity(
                Intent(Intent.ACTION_VIEW, url.toUri()).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
        },
    )
}

@Composable
fun DetailsScreen(
    state: DetailsUiState,
    isAuthenticated: Boolean,
    availableTorrentRowsCount: Int,
    playbackRow: DetailsTorrentRowUiModel?,
    torrServeMessage: TorrServeMessage?,
    activeTorrServeRowId: String?,
    isTorrServeBusy: Boolean,
    onRetry: () -> Unit,
    onWatchedClick: () -> Unit = {},
    onFavoriteClick: () -> Unit = {},
    onMovieOverviewClick: () -> Unit = {},
    onSeriesOverviewClick: () -> Unit = {},
    onSeriesGuideClick: () -> Unit = {},
    onAuthClick: () -> Unit = {},
    preferredPlaybackQuality: PlaybackQualityPreference = PlaybackQualityPreference.Q1080,
    supportedRows: List<DetailsTorrentRowUiModel> = state.details?.toTorrentRows().orEmpty(),
    onOpenTorrServe: (String, String) -> Unit,
) {
    when {
        state.errorMessage != null && state.details == null -> ErrorState(message = state.errorMessage, onRetry = onRetry)
        state.isLoading && state.details == null -> LoadingState()
        else -> ContentState(
            state = state,
            onRetry = onRetry,
            isAuthenticated = isAuthenticated,
            supportedRows = supportedRows.take(availableTorrentRowsCount),
            playbackRow = playbackRow,
            torrServeMessage = torrServeMessage,
            activeTorrServeRowId = activeTorrServeRowId,
            isTorrServeBusy = isTorrServeBusy,
            onWatchedClick = onWatchedClick,
            onFavoriteClick = onFavoriteClick,
            onMovieOverviewClick = onMovieOverviewClick,
            onSeriesOverviewClick = onSeriesOverviewClick,
            onSeriesGuideClick = onSeriesGuideClick,
            onAuthClick = onAuthClick,
            preferredPlaybackQuality = preferredPlaybackQuality,
            onOpenTorrServe = onOpenTorrServe,
        )
    }
}

@Composable
private fun LoadingState() {
    val shimmerBrush = rememberShimmerSkeletonBrush(
        label = "detailsSkeleton",
        baseColor = DetailsSurfaceSoft,
        highlightColor = DetailsBorderDefault,
        baseAlpha = 0.56f,
        highlightAlpha = 0.68f,
        startOffset = -560f,
        endOffset = 1_360f,
        shimmerWidth = 520f,
        verticalOffset = 280f,
        durationMillis = 1_400,
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(detailsBackgroundBrush()),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 44.dp, top = 44.dp, end = 48.dp, bottom = 40.dp)
                .testTag("details-loading"),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(26.dp),
                verticalAlignment = Alignment.Top,
            ) {
                ShimmerSkeletonBox(
                    brush = shimmerBrush,
                    modifier = Modifier.size(width = 242.dp, height = 360.dp),
                    shape = RoundedCornerShape(22.dp),
                    borderColor = DetailsBorderDefault.copy(alpha = 0.74f),
                )
                Column(
                    modifier = Modifier.padding(top = 46.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    ShimmerSkeletonBox(
                        brush = shimmerBrush,
                        modifier = Modifier.size(width = 540.dp, height = 32.dp),
                        shape = RoundedCornerShape(10.dp),
                    )
                    ShimmerSkeletonBox(
                        brush = shimmerBrush,
                        modifier = Modifier.size(width = 360.dp, height = 25.dp),
                        shape = RoundedCornerShape(8.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        repeat(4) { index ->
                            ShimmerSkeletonBox(
                                brush = shimmerBrush,
                                modifier = Modifier.size(width = listOf(78.dp, 72.dp, 92.dp, 64.dp)[index], height = 27.dp),
                                shape = RoundedCornerShape(999.dp),
                                borderColor = DetailsBorderDefault.copy(alpha = 0.58f),
                            )
                        }
                    }
                    repeat(2) { index ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ShimmerSkeletonBox(
                                brush = shimmerBrush,
                                modifier = Modifier.size(22.dp),
                                shape = RoundedCornerShape(8.dp),
                                borderColor = DetailsBorderDefault.copy(alpha = 0.45f),
                            )
                            ShimmerSkeletonBox(
                                brush = shimmerBrush,
                                modifier = Modifier.size(width = if (index == 0) 310.dp else 250.dp, height = 16.dp),
                                shape = RoundedCornerShape(8.dp),
                            )
                        }
                    }
                    ShimmerSkeletonBox(
                        brush = shimmerBrush,
                        modifier = Modifier.size(width = 640.dp, height = 1.dp),
                        shape = RoundedCornerShape(1.dp),
                    )
                    repeat(4) { index ->
                        ShimmerSkeletonBox(
                            brush = shimmerBrush,
                            modifier = Modifier.size(width = listOf(660.dp, 640.dp, 610.dp, 470.dp)[index], height = 16.dp),
                            shape = RoundedCornerShape(8.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ShimmerSkeletonBox(
                    brush = shimmerBrush,
                    modifier = Modifier.size(width = 242.dp, height = 56.dp),
                    shape = RoundedCornerShape(12.dp),
                    borderColor = DetailsAccentGold.copy(alpha = 0.70f),
                )
                repeat(4) { index ->
                    ShimmerSkeletonBox(
                        brush = shimmerBrush,
                        modifier = Modifier.size(width = listOf(118.dp, 104.dp, 128.dp, 152.dp)[index], height = 48.dp),
                        shape = RoundedCornerShape(10.dp),
                        borderColor = DetailsBorderDefault,
                    )
                }
            }
        }
    }
}

@Composable
private fun ErrorState(message: String, onRetry: () -> Unit) {
    val retryRequester = remember { FocusRequester() }

    LaunchedEffect(message) {
        withFrameNanos { }
        try {
            retryRequester.requestFocus()
        } catch (_: IllegalStateException) {
            // A successful retry may have already detached the button.
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(detailsBackgroundBrush()),
        contentAlignment = Alignment.Center,
    ) {
        DetailsCenteredStatePanel {
            Text(text = message, color = DetailsTextSecondary, fontSize = 18.sp)
            StageButton(
                label = "Повторить",
                subtitle = "Повторить загрузку",
                onClick = onRetry,
                modifier = Modifier.focusRequester(retryRequester),
                isPrimary = true,
                actionType = DetailsStageActionType.NONE,
            )
        }
    }
}

@Composable
private fun ContentState(
    state: DetailsUiState,
    onRetry: () -> Unit,
    isAuthenticated: Boolean,
    supportedRows: List<DetailsTorrentRowUiModel>,
    playbackRow: DetailsTorrentRowUiModel?,
    torrServeMessage: TorrServeMessage?,
    activeTorrServeRowId: String?,
    isTorrServeBusy: Boolean,
    onWatchedClick: () -> Unit,
    onFavoriteClick: () -> Unit,
    onMovieOverviewClick: () -> Unit,
    onSeriesOverviewClick: () -> Unit,
    onSeriesGuideClick: () -> Unit,
    onAuthClick: () -> Unit,
    preferredPlaybackQuality: PlaybackQualityPreference,
    onOpenTorrServe: (String, String) -> Unit,
) {
    val details = state.details
    val message = state.favoriteStatusMessage ?: state.watchedStatusMessage
    var visibleMessage by remember(message) { mutableStateOf(message) }
    LaunchedEffect(message) {
        if (message != null) {
            delay(3_500)
            visibleMessage = null
        }
    }
    val choices = remember(supportedRows) {
        PlaybackQualityPreference.entries.reversed().mapNotNull { quality ->
            supportedRows.firstOrNull { it.isTorrServeSupported && com.kraat.lostfilmnewtv.playback.playbackQuality(it.label) == quality }?.let { quality to it }
        }
    }
    var choosing by remember(details?.detailsUrl, isAuthenticated, choices) { mutableStateOf(false) }
    if (choosing && playbackRow == null && choices.isNotEmpty()) {
        QualityDialog(choices, onDismiss = { choosing = false }) { row ->
            choosing = false
            onOpenTorrServe(row.rowId, row.url)
        }
    }
    val stageUi = buildDetailsStageUi(
        state = state,
        isAuthenticated = isAuthenticated,
        availableTorrentRowsCount = choices.size,
        playbackRow = playbackRow,
        activeTorrServeRowId = activeTorrServeRowId,
        isTorrServeBusy = isTorrServeBusy,
        preferredPlaybackQuality = preferredPlaybackQuality,
        torrServeMessageText = torrServeMessage?.takeIf { msg -> supportedRows.any { it.rowId == msg.rowId } || msg.rowId == playbackRow?.rowId }?.text,
    ).let { it.copy(playbackStatus = it.playbackStatus ?: visibleMessage) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(detailsBackgroundBrush()),
    ) {
        BackgroundPoster(details = details)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 44.dp, top = 44.dp, end = 48.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            state.errorMessage?.let {
                DetailsStatusPanel(text = "Не удалось загрузить сведения")
                Button(onClick = onRetry) { Text("Повторить") }
            }
            HeroStage(
                details = details,
                stageUi = stageUi,
                onWatchedClick = onWatchedClick,
                onFavoriteClick = onFavoriteClick,
                onMovieOverviewClick = onMovieOverviewClick,
                onSeriesOverviewClick = onSeriesOverviewClick,
                onSeriesGuideClick = onSeriesGuideClick,
                onAuthClick = onAuthClick,
                onPrimaryClick = {
                    when (stageUi.primaryAction.actionType) {
                        DetailsStageActionType.RETRY_PLAYBACK -> onRetry()
                        DetailsStageActionType.CHOOSE_QUALITY -> choosing = true
                        DetailsStageActionType.OPEN_TORRSERVE -> playbackRow?.let { onOpenTorrServe(it.rowId, it.url) }
                        else -> Unit
                    }
                },
            )
        }
    }
}

@Composable
private fun QualityDialog(
    choices: List<Pair<PlaybackQualityPreference, DetailsTorrentRowUiModel>>,
    onDismiss: () -> Unit,
    onPlay: (DetailsTorrentRowUiModel) -> Unit,
) {
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss) {
        LaunchedEffect(first) { requestFocusWhenReady(first) }
        Column(
            modifier = Modifier
                .width(350.dp)
                .background(DetailsSurfaceCard, RoundedCornerShape(18.dp))
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Качество для этого запуска", color = TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text("Настройка по умолчанию сохранится", color = DetailsTextSecondary, fontSize = 14.sp)
            choices.forEachIndexed { index, (quality, row) ->
                androidx.tv.material3.Button(
                    onClick = { onPlay(row) },
                    modifier = Modifier.fillMaxWidth().then(if (index == 0) Modifier.focusRequester(first) else Modifier),
                    colors = androidx.tv.material3.ButtonDefaults.colors(
                        containerColor = DetailsSurfaceSoft,
                        contentColor = TextPrimary,
                        focusedContainerColor = LocalLostFilmPalette.current.primaryButton,
                        focusedContentColor = Color(0xFF080B10),
                    ),
                ) {
                    androidx.tv.material3.Text("Смотреть в ${quality.storageValue}p")
                }
            }
        }
    }
}

@Composable
private fun BackgroundPoster(details: ReleaseDetails?) {
    TvBackdrop(details?.backdropUrl?.takeIf { it.isNotBlank() } ?: details?.posterUrl, wideText = true)
}

@Composable
private fun HeroStage(
    details: ReleaseDetails?,
    stageUi: DetailsStageUiModel,
    onWatchedClick: () -> Unit,
    onFavoriteClick: () -> Unit,
    onMovieOverviewClick: () -> Unit,
    onSeriesOverviewClick: () -> Unit,
    onSeriesGuideClick: () -> Unit,
    onAuthClick: () -> Unit,
    onPrimaryClick: () -> Unit,
) {
    val primaryActionRequester = remember { FocusRequester() }
    val overflowActions = stageUi.overflowActions
    val moreAction = remember(overflowActions.map { it.actionId }) {
        if (overflowActions.isNotEmpty()) {
            DetailsStageActionUiModel(
                actionId = "more-actions",
                rowId = null,
                label = "",
                subtitle = "",
                actionType = DetailsStageActionType.OPEN_MORE_ACTIONS,
            )
        } else {
            null
        }
    }
    val secondaryActions = stageUi.secondaryActions + listOfNotNull(moreAction)
    val fallbackActionId = secondaryActions.firstOrNull { it.enabled }?.actionId
    var actionsHaveFocus by remember { mutableStateOf(false) }
    var watchWasReady by remember { mutableStateOf(false) }
    var actionsUsedWithRemote by remember { mutableStateOf(false) }
    var isOverflowPanelVisible by remember(stageUi.title, overflowActions.map { it.actionId }) { mutableStateOf(false) }
    val secondaryActionRequesters = remember(secondaryActions.map { it.actionId }) {
        secondaryActions.associate { it.actionId to FocusRequester() }
    }

    LaunchedEffect(stageUi.primaryAction.enabled, fallbackActionId) {
        val requester = if (stageUi.primaryAction.enabled) primaryActionRequester
        else secondaryActionRequesters[fallbackActionId]
        if (requester != null) {
            withFrameNanos { }
            val watchIsReady = stageUi.primaryAction.enabled &&
                stageUi.primaryAction.actionType != DetailsStageActionType.OPEN_AUTH
            val firstReady = watchIsReady && !watchWasReady && !actionsUsedWithRemote
            if (!actionsHaveFocus || firstReady) requestFocusWhenReady(requester)
            if (watchIsReady) watchWasReady = true
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopStart),
            horizontalArrangement = Arrangement.spacedBy(26.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(modifier = Modifier.width(242.dp)) {
                PosterCard(details = details)
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 46.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = stageUi.title.ifBlank { "Details" },
                    fontFamily = titleFont,
                    color = TextPrimary,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 32.sp,
                    maxLines = if (LocalAppearance.current.value == LostFilmAppearance.CLASSIC) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (stageUi.heroEpisodeTitle.isNotBlank()) {
                    Text(
                        text = stageUi.heroEpisodeTitle,
                        color = DetailsAccentGold,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 25.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val metaChips = remember(details, stageUi.heroMetaLine) {
                    buildDetailsMetaChips(details = details, heroMetaLine = stageUi.heroMetaLine)
                }
                if (metaChips.isNotEmpty()) {
                    Row(
                        modifier = Modifier.testTag("details-hero-meta"),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        metaChips.forEach { chip ->
                            DetailsMetaChip(text = chip)
                        }
                    }
                }
                DetailsInfoRows(details = details, statusLine = stageUi.heroStatusLine)
                DetailsDivider()
                DetailsDescription(details = details)
            }
        }

        stageUi.playbackStatus?.let { status ->
            Text(
                text = status,
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(bottom = 66.dp),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomStart)
                .testTag("details-actions")
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && when (event.key) {
                        Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp,
                        Key.DirectionDown, Key.DirectionCenter, Key.Enter -> true
                        else -> false
                    }) actionsUsedWithRemote = true
                    false
                }
                .onFocusChanged { actionsHaveFocus = it.hasFocus }
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(26.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StageButton(
                label = stageUi.primaryAction.label,
                subtitle = stageUi.primaryAction.subtitle,
                onClick = if (stageUi.primaryAction.actionType == DetailsStageActionType.OPEN_AUTH) onAuthClick else onPrimaryClick,
                modifier = Modifier
                    .width(242.dp)
                    .focusRequester(primaryActionRequester)
                    .testTag(primaryActionTag(stageUi.primaryAction)),
                isPrimary = true,
                actionType = stageUi.primaryAction.actionType,
                enabled = stageUi.primaryAction.enabled,
            )
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                secondaryActions.forEach { action ->
                    StageButton(
                        label = action.label,
                        subtitle = action.subtitle,
                        onClick = detailsActionClickHandler(
                            action = action,
                            onWatchedClick = onWatchedClick,
                            onFavoriteClick = onFavoriteClick,
                            onMovieOverviewClick = onMovieOverviewClick,
                            onSeriesOverviewClick = onSeriesOverviewClick,
                            onSeriesGuideClick = onSeriesGuideClick,
                            onMoreClick = { isOverflowPanelVisible = !isOverflowPanelVisible },
                        ),
                        modifier = Modifier.detailsSecondaryActionModifier(action)
                            .focusRequester(secondaryActionRequesters.getValue(action.actionId))
                            .testTag(secondaryActionTag(action)),
                        enabled = action.enabled,
                        isHighlighted = action.isHighlighted,
                        isSecondary = true,
                        actionType = action.actionType,
                    )
                }
            }
        }
        if (isOverflowPanelVisible && overflowActions.isNotEmpty()) {
            DetailsOverflowActionsPanel(
                actions = overflowActions,
                onActionClick = { action ->
                    isOverflowPanelVisible = false
                    detailsActionClickHandler(
                        action = action,
                        onWatchedClick = onWatchedClick,
                        onFavoriteClick = onFavoriteClick,
                        onMovieOverviewClick = onMovieOverviewClick,
                        onSeriesOverviewClick = onSeriesOverviewClick,
                        onSeriesGuideClick = onSeriesGuideClick,
                        onMoreClick = {},
                    ).invoke()
                },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 294.dp, end = 48.dp, bottom = 92.dp),
            )
        }
    }
}

private fun Modifier.detailsSecondaryActionModifier(action: DetailsStageActionUiModel): Modifier {
    val actionWidth = when (action.actionType) {
        DetailsStageActionType.OPEN_SERIES_OVERVIEW -> 118.dp
        DetailsStageActionType.OPEN_SERIES_GUIDE -> 104.dp
        DetailsStageActionType.TOGGLE_FAVORITE -> 128.dp
        DetailsStageActionType.TOGGLE_WATCHED -> 152.dp
        DetailsStageActionType.OPEN_MORE_ACTIONS -> 56.dp
        else -> 116.dp
    }
    return width(actionWidth)
}

@Composable
private fun DetailsOverflowActionsPanel(
    actions: List<DetailsStageActionUiModel>,
    onActionClick: (DetailsStageActionUiModel) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .widthIn(min = 220.dp, max = 320.dp)
            .background(DetailsSurfaceCard.copy(alpha = 0.96f), RoundedCornerShape(14.dp))
            .border(1.dp, DetailsBorderDefault, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "Еще",
            color = TextPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
        actions.forEach { action ->
            StageButton(
                label = action.label,
                subtitle = action.subtitle,
                onClick = { onActionClick(action) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(secondaryActionTag(action)),
                enabled = action.enabled,
                isHighlighted = action.isHighlighted,
                isSecondary = true,
                actionType = action.actionType,
            )
        }
    }
}

@Composable
private fun DetailsMetaChip(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(DetailsSurfaceSoft.copy(alpha = 0.72f))
            .border(1.dp, DetailsBorderDefault.copy(alpha = 0.58f), RoundedCornerShape(999.dp))
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = DetailsTextSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun buildDetailsMetaChips(
    details: ReleaseDetails?,
    heroMetaLine: String,
): List<String> {
    return buildList {
        if (details?.kind == ReleaseKind.SERIES) {
            details.seasonNumber?.let { add("Сезон $it") }
            details.episodeNumber?.let { add("Серия $it") }
        } else {
            heroMetaLine.takeIf { it.isNotBlank() }?.let(::add)
        }
        details?.tmdbRating?.takeIf { it.isNotBlank() }?.let { rating ->
            add("TMDB $rating")
        }
        details.episodeOverviewSourceLabel()?.let(::add)
        details?.releaseDateRu?.takeIf { it.isNotBlank() }?.let(::add)
        details?.kind?.let { kind ->
            add(
                when (kind) {
                    ReleaseKind.SERIES -> "Сериал"
                    ReleaseKind.MOVIE -> "Фильм"
                },
            )
        }
    }.distinct()
}

private fun ReleaseDetails?.episodeOverviewSourceLabel(): String? {
    val details = this ?: return null
    if (details.kind != ReleaseKind.SERIES || details.episodeOverviewRu.isNullOrBlank()) return null
    return when (details.episodeOverviewSource) {
        TmdbEpisodeOverviewSource.MACHINE_TRANSLATED.name -> "Автоперевод"
        TmdbEpisodeOverviewSource.TMDB_EN.name -> "Автоперевод"
        else -> null
    }
}

@Composable
private fun DetailsInfoRows(
    details: ReleaseDetails?,
    statusLine: String,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.testTag("details-info-rows"),
    ) {
        statusLine.takeIf { it.isNotBlank() }?.let { status ->
            DetailsInfoRow(
                iconType = DetailsInfoIconType.Calendar,
                text = status,
                modifier = Modifier.testTag("details-hero-status"),
            )
        }
        details?.seriesStatusRu
            ?.let(::extractNextEpisodeLine)
            ?.takeIf { it.isNotBlank() }
            ?.let { nextEpisode ->
            DetailsInfoRow(
                iconType = DetailsInfoIconType.Clock,
                text = nextEpisode,
            )
        }
    }
}

@Composable
private fun DetailsInfoRow(
    iconType: DetailsInfoIconType,
    text: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(DetailsSurfaceSoft.copy(alpha = 0.72f))
                .border(1.dp, DetailsBorderDefault.copy(alpha = 0.45f), RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            DetailsInfoIcon(type = iconType, tint = DetailsTextSecondary)
        }
        Text(
            text = text,
            color = DetailsTextSecondary,
            fontSize = 13.sp,
            lineHeight = 16.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private enum class DetailsInfoIconType {
    Calendar,
    Clock,
}

@Composable
private fun DetailsInfoIcon(type: DetailsInfoIconType, tint: Color) {
    Canvas(modifier = Modifier.size(13.dp)) {
        val strokeWidth = 1.15.dp.toPx()
        when (type) {
            DetailsInfoIconType.Calendar -> {
                drawRoundRect(
                    color = tint.copy(alpha = 0.92f),
                    topLeft = Offset(size.width * 0.16f, size.height * 0.22f),
                    size = androidx.compose.ui.geometry.Size(size.width * 0.68f, size.height * 0.62f),
                    cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
                    style = Stroke(width = strokeWidth),
                )
                drawLine(
                    color = tint.copy(alpha = 0.92f),
                    start = Offset(size.width * 0.16f, size.height * 0.40f),
                    end = Offset(size.width * 0.84f, size.height * 0.40f),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
                listOf(0.32f, 0.68f).forEach { xFactor ->
                    drawLine(
                        color = tint.copy(alpha = 0.92f),
                        start = Offset(size.width * xFactor, size.height * 0.14f),
                        end = Offset(size.width * xFactor, size.height * 0.29f),
                        strokeWidth = strokeWidth,
                        cap = StrokeCap.Round,
                    )
                }
                drawLine(
                    color = tint.copy(alpha = 0.92f),
                    start = Offset(size.width * 0.37f, size.height * 0.58f),
                    end = Offset(size.width * 0.63f, size.height * 0.58f),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
            }
            DetailsInfoIconType.Clock -> {
                drawCircle(
                    color = tint.copy(alpha = 0.92f),
                    radius = size.minDimension * 0.38f,
                    style = Stroke(width = strokeWidth),
                )
                drawLine(
                    color = tint.copy(alpha = 0.92f),
                    start = Offset(size.width * 0.50f, size.height * 0.50f),
                    end = Offset(size.width * 0.50f, size.height * 0.31f),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint.copy(alpha = 0.92f),
                    start = Offset(size.width * 0.50f, size.height * 0.50f),
                    end = Offset(size.width * 0.64f, size.height * 0.58f),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

private fun extractNextEpisodeLine(status: String): String? {
    val normalized = status.replace(detailsWhitespaceRegex, " ").trim()
    val match = detailsNextEpisodeRegex.find(normalized)
        ?: return null
    return "Следующая серия: ${match.groupValues[1].trim()}"
}

@Composable
private fun DetailsDivider() {
    Box(
        modifier = Modifier
            .width(640.dp)
            .height(1.dp)
            .background(DetailsBorderDefault.copy(alpha = 0.38f)),
    )
}

@Composable
private fun DetailsDescription(details: ReleaseDetails?) {
    val description = rememberRussianDescription(buildDetailsDescription(details))
    if (description.isBlank()) return

    Text(
        text = description,
        color = TextPrimary,
        fontSize = 16.sp,
        lineHeight = 23.sp,
        style = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color.Black, androidx.compose.ui.geometry.Offset(0f, 2f), 8f)),
        maxLines = 5,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .widthIn(max = 660.dp)
            .testTag("details-description"),
    )
}

private fun buildDetailsDescription(details: ReleaseDetails?): String {
    if (details == null) return ""
    return when (details.kind) {
        ReleaseKind.SERIES -> details.episodeOverviewRu
            ?.replace(detailsWhitespaceRegex, " ")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            .orEmpty()
        ReleaseKind.MOVIE -> details.movieOverviewRu
            ?.replace(detailsWhitespaceRegex, " ")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            .orEmpty()
    }
}

@Composable
private fun PosterCard(details: ReleaseDetails?) {
    val density = LocalDensity.current
    val posterWidthPx = with(density) { 242.dp.toPx().roundToInt().coerceAtLeast(1) }
    val posterHeightPx = with(density) { 360.dp.toPx().roundToInt().coerceAtLeast(1) }
    Box(
        modifier = Modifier
            .size(width = 242.dp, height = 360.dp)
            .shadow(28.dp, RoundedCornerShape(22.dp))
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF3F586E), Color(0xFF172734), Color(0xFF0A131B)),
                ),
            )
            .border(1.dp, DetailsBorderDefault.copy(alpha = 0.74f), RoundedCornerShape(22.dp)),
    ) {
        if (details != null) {
            DetailPosterImage(
                url = details.posterUrl,
                widthPx = posterWidthPx,
                heightPx = posterHeightPx,
                contentDescription = details.titleRu,
                contentScale = ContentScale.Fit,
                preferSeriesPortrait = details.kind == ReleaseKind.SERIES,
                detailsUrl = details.detailsUrl,
                modifier = Modifier.fillMaxSize(),
                alpha = 0.92f,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.54f to Color.Transparent,
                        1f to Color(0x38040A10),
                    ),
                ),
        )
    }
}

@Composable
private fun StageButton(
    label: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isPrimary: Boolean = false,
    isSecondary: Boolean = false,
    isHighlighted: Boolean = false,
    actionType: DetailsStageActionType = DetailsStageActionType.NONE,
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused && enabled) 1.06f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "buttonScale",
    )

    val palette = LocalLostFilmPalette.current
    val classic = LocalAppearance.current.value == LostFilmAppearance.CLASSIC
    val shape = RoundedCornerShape(if (isPrimary && classic) 12.dp else palette.buttonRadius)
    val background = when {
        !enabled -> DetailsSurfaceSoft.copy(alpha = 0.6f)
        isPrimary -> palette.primaryButton
        isHighlighted && isFocused -> DetailsSurfaceFocused
        isHighlighted -> SelectionSurface
        isFocused -> DetailsSurfaceFocused
        isSecondary -> DetailsSurfaceSoft
        else -> DetailsSurfaceCard
    }
    val border = when {
        isFocused -> FocusBorder
        isPrimary -> palette.primaryButton
        isHighlighted -> DetailsAccentGold
        else -> DetailsBorderDefault
    }
    val textColor = when {
        isPrimary -> if (classic) Color(0xFF0D1930) else Color(0xFF080B10)
        isHighlighted -> DetailsAccentGold
        else -> TextPrimary
    }
    val subtitleColor = when {
        isPrimary -> if (classic) Color(0xFF243B63) else Color(0xFF080B10)
        isHighlighted -> DetailsAccentGoldFocus
        else -> DetailsTextMuted
    }
    val isIconOnly = !isPrimary && label.isBlank() && subtitle.isBlank()

    Button(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        contentPadding = PaddingValues(
            horizontal = if (isPrimary) 16.dp else 12.dp,
            vertical = 0.dp,
        ),
        colors = ButtonDefaults.buttonColors(
            containerColor = background,
            disabledContainerColor = DetailsSurfaceSoft.copy(alpha = 0.55f),
        ),
        modifier = modifier
            .height(if (isPrimary) 56.dp else 48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = 1f
            }
            .border(if (isFocused) 2.dp else 1.dp, border, shape)
            .onFocusChanged { isFocused = it.isFocused },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = when {
                isIconOnly -> Arrangement.Center
                isPrimary -> Arrangement.spacedBy(12.dp)
                else -> Arrangement.spacedBy(9.dp)
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StageButtonIcon(
                actionType = actionType,
                isPrimary = isPrimary,
                tint = if (enabled) textColor else DetailsTextMuted,
            )
            if (!isIconOnly) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(if (isPrimary) 1.dp else 0.dp),
                    modifier = Modifier.requiredWidthIn(min = 0.dp),
                ) {
                    Text(
                        text = label,
                        color = if (enabled) textColor else DetailsTextMuted,
                        fontSize = if (isPrimary) 14.sp else 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = if (isPrimary) 17.sp else 15.sp,
                        maxLines = if (isPrimary) 1 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isPrimary && subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            color = if (enabled) subtitleColor else DetailsTextMuted.copy(alpha = 0.8f),
                            fontSize = if (isPrimary) 10.sp else 9.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StageButtonIcon(
    actionType: DetailsStageActionType,
    isPrimary: Boolean,
    tint: Color,
) {
    val modifier = Modifier.size(if (isPrimary) 32.dp else 22.dp)
    if (isPrimary) {
        PrimaryPlayIcon(tint = DetailsAccentGold, modifier = modifier)
    } else {
        when (actionType) {
            DetailsStageActionType.OPEN_SERIES_OVERVIEW -> InfoIcon(tint = tint, modifier = modifier)
            DetailsStageActionType.OPEN_MOVIE_OVERVIEW -> InfoIcon(tint = tint, modifier = modifier)
            DetailsStageActionType.OPEN_SERIES_GUIDE -> EpisodeListIcon(tint = tint, modifier = modifier)
            DetailsStageActionType.TOGGLE_FAVORITE -> HeartIcon(tint = tint, modifier = modifier)
            DetailsStageActionType.TOGGLE_WATCHED -> WatchedIcon(tint = tint, modifier = modifier)
            DetailsStageActionType.OPEN_MORE_ACTIONS -> MoreIcon(tint = tint, modifier = modifier)
            else -> InfoIcon(tint = tint, modifier = modifier)
        }
    }
}

@Composable
private fun PrimaryPlayIcon(tint: Color, modifier: Modifier) {
    Canvas(modifier = modifier) {
        val radius = size.minDimension / 2f
        drawCircle(color = Color(0xFF081222).copy(alpha = 0.92f), radius = radius)
        val triangle = Path().apply {
            moveTo(size.width * 0.43f, size.height * 0.33f)
            lineTo(size.width * 0.43f, size.height * 0.67f)
            lineTo(size.width * 0.68f, size.height * 0.50f)
            close()
        }
        drawPath(path = triangle, color = tint)
    }
}

@Composable
private fun InfoIcon(tint: Color, modifier: Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.55.dp.toPx()
        drawCircle(
            color = tint.copy(alpha = 0.92f),
            radius = size.minDimension * 0.43f,
            style = Stroke(width = strokeWidth),
        )
        drawCircle(
            color = tint.copy(alpha = 0.96f),
            radius = 1.15.dp.toPx(),
            center = Offset(size.width * 0.50f, size.height * 0.34f),
        )
        drawLine(
            color = tint.copy(alpha = 0.96f),
            start = Offset(size.width * 0.50f, size.height * 0.45f),
            end = Offset(size.width * 0.50f, size.height * 0.66f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun EpisodeListIcon(tint: Color, modifier: Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.45.dp.toPx()
        drawRoundRect(
            color = tint.copy(alpha = 0.9f),
            topLeft = Offset(size.width * 0.18f, size.height * 0.18f),
            size = androidx.compose.ui.geometry.Size(size.width * 0.64f, size.height * 0.64f),
            cornerRadius = CornerRadius(2.8.dp.toPx(), 2.8.dp.toPx()),
            style = Stroke(width = strokeWidth),
        )
        val rows = listOf(0.38f, 0.50f, 0.62f)
        rows.forEach { yFactor ->
            val y = size.height * yFactor
            drawCircle(
                color = tint.copy(alpha = 0.95f),
                radius = 0.85.dp.toPx(),
                center = Offset(size.width * 0.36f, y),
            )
            drawLine(
                color = tint.copy(alpha = 0.95f),
                start = Offset(size.width * 0.45f, y),
                end = Offset(size.width * 0.64f, y),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun HeartIcon(tint: Color, modifier: Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.65.dp.toPx()
        val path = Path().apply {
            moveTo(size.width * 0.50f, size.height * 0.76f)
            cubicTo(size.width * 0.19f, size.height * 0.54f, size.width * 0.15f, size.height * 0.37f, size.width * 0.26f, size.height * 0.27f)
            cubicTo(size.width * 0.36f, size.height * 0.18f, size.width * 0.47f, size.height * 0.24f, size.width * 0.50f, size.height * 0.34f)
            cubicTo(size.width * 0.53f, size.height * 0.24f, size.width * 0.64f, size.height * 0.18f, size.width * 0.74f, size.height * 0.27f)
            cubicTo(size.width * 0.85f, size.height * 0.37f, size.width * 0.81f, size.height * 0.54f, size.width * 0.50f, size.height * 0.76f)
        }
        drawPath(
            path = path,
            color = tint.copy(alpha = 0.95f),
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
private fun WatchedIcon(tint: Color, modifier: Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.55.dp.toPx()
        drawCircle(
            color = tint.copy(alpha = 0.92f),
            radius = size.minDimension * 0.43f,
            style = Stroke(width = strokeWidth),
        )
        val path = Path().apply {
            moveTo(size.width * 0.32f, size.height * 0.51f)
            lineTo(size.width * 0.45f, size.height * 0.64f)
            lineTo(size.width * 0.70f, size.height * 0.36f)
        }
        drawPath(
            path = path,
            color = tint.copy(alpha = 0.96f),
            style = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
private fun MoreIcon(tint: Color, modifier: Modifier) {
    Canvas(modifier = modifier) {
        val radius = size.minDimension * 0.09f
        val centerY = size.height * 0.5f
        listOf(0.28f, 0.5f, 0.72f).forEach { centerX ->
            drawCircle(color = tint, radius = radius, center = Offset(size.width * centerX, centerY))
        }
    }
}

@Composable
private fun detailsBackgroundBrush(): Brush {
    return Brush.verticalGradient(
        0f to DetailsBackgroundTop,
        0.35f to DetailsBackgroundMid,
        1f to BackgroundPrimary,
    )
}

private fun primaryActionTag(action: DetailsStageActionUiModel): String =
    if (action.actionType == DetailsStageActionType.OPEN_TORRSERVE && action.rowId != null) {
        "torrent-torrserve-${action.rowId}"
    } else "details-primary-action"

private fun secondaryActionTag(action: DetailsStageActionUiModel): String {
    return when (action.actionType) {
        DetailsStageActionType.TOGGLE_WATCHED -> "details-watched-action"
        DetailsStageActionType.TOGGLE_FAVORITE -> "details-favorite-action"
        DetailsStageActionType.OPEN_MOVIE_OVERVIEW -> "details-movie-description-action"
        DetailsStageActionType.OPEN_SERIES_OVERVIEW -> "details-series-overview-action"
        DetailsStageActionType.OPEN_SERIES_GUIDE -> "details-series-guide-action"
        DetailsStageActionType.OPEN_MORE_ACTIONS -> "details-more-action"
        DetailsStageActionType.RETRY_PLAYBACK,
        DetailsStageActionType.CHOOSE_QUALITY,
        DetailsStageActionType.OPEN_TORRSERVE -> "details-secondary-${action.actionId}"
        DetailsStageActionType.OPEN_AUTH -> "details-secondary-${action.actionId}"
        DetailsStageActionType.NONE -> "details-secondary-${action.actionId}"
    }
}

private fun detailsActionClickHandler(
    action: DetailsStageActionUiModel,
    onWatchedClick: () -> Unit,
    onFavoriteClick: () -> Unit,
    onMovieOverviewClick: () -> Unit,
    onSeriesOverviewClick: () -> Unit,
    onSeriesGuideClick: () -> Unit,
    onMoreClick: () -> Unit,
): () -> Unit {
    return when (action.actionType) {
        DetailsStageActionType.TOGGLE_WATCHED -> onWatchedClick
        DetailsStageActionType.TOGGLE_FAVORITE -> onFavoriteClick
        DetailsStageActionType.OPEN_MOVIE_OVERVIEW -> onMovieOverviewClick
        DetailsStageActionType.OPEN_SERIES_OVERVIEW -> onSeriesOverviewClick
        DetailsStageActionType.OPEN_SERIES_GUIDE -> onSeriesGuideClick
        DetailsStageActionType.OPEN_MORE_ACTIONS -> onMoreClick
        DetailsStageActionType.OPEN_TORRSERVE,
        DetailsStageActionType.RETRY_PLAYBACK,
        DetailsStageActionType.CHOOSE_QUALITY,
        DetailsStageActionType.OPEN_AUTH,
        DetailsStageActionType.NONE,
        -> ({})
    }
}
