package com.kraat.lostfilmnewtv.ui.home

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import coil3.decode.BlackholeDecoder
import coil3.imageLoader
import com.kraat.lostfilmnewtv.SERIES_ONLY
import coil3.request.CachePolicy
import com.kraat.lostfilmnewtv.data.model.ReleaseSummary
import com.kraat.lostfilmnewtv.ui.components.POSTER_CARD_HEIGHT
import com.kraat.lostfilmnewtv.ui.components.POSTER_CARD_WIDTH
import com.kraat.lostfilmnewtv.ui.components.ShimmerSkeletonBox
import com.kraat.lostfilmnewtv.ui.components.rememberShimmerSkeletonBrush
import com.kraat.lostfilmnewtv.ui.components.PosterCard
import com.kraat.lostfilmnewtv.ui.components.PosterSource
import com.kraat.lostfilmnewtv.ui.components.posterSource
import com.kraat.lostfilmnewtv.ui.components.rememberBackdropImageRequest
import com.kraat.lostfilmnewtv.ui.components.rememberPosterRequestFactory
import com.kraat.lostfilmnewtv.ui.theme.HomePanelBorder
import com.kraat.lostfilmnewtv.ui.theme.HomePanelSurfaceStrong
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

private const val HOME_PAGING_SKELETON_COUNT = 4
// LostFilm returns 20 titles per catalog page. Keep 30% / 35% as the extra poster budget.
internal const val MOVIE_POSTER_LOOKAHEAD = 6
internal const val SERIES_POSTER_LOOKAHEAD = 7
private const val CATALOG_POSTERS_BEHIND = 2
private const val POSTERS_AHEAD = 10
private const val POSTERS_BEHIND = 8
private const val POSTER_PREFETCH_CONCURRENCY = 3
private const val NEW_RELEASES_LOOKAHEAD = 10
private val HOME_RAIL_CARD_SPACING = 9.dp

internal fun posterPrefetchIndices(
    first: Int,
    last: Int,
    count: Int,
    catalogBudget: Int?,
    reverse: Boolean,
): List<Int> {
    val forward = if (reverse) -1 else 1
    val leading = if (reverse) first - 1 else last + 1
    val trailing = if (reverse) last + 1 else first - 1
    val trailingCount = if (reverse) count - last - 1 else first
    val behind = minOf(trailingCount, if (catalogBudget == null) POSTERS_BEHIND else CATALOG_POSTERS_BEHIND)
    val ahead = catalogBudget?.minus(behind) ?: POSTERS_AHEAD
    return buildList {
        // Put the next two covers first. Keep both edges ready for a change of direction.
        repeat(maxOf(ahead, behind + 1)) { distance ->
            if (distance < ahead) {
                val index = leading + forward * distance
                if (index in 0 until count) add(index)
            }
            if (distance in 1..behind) add(trailing - forward * (distance - 1))
        }
    }
}

// Keep the in-flight download when a neighbour becomes the selected card. Never store
// BlackholeDecoder's empty image in the memory cache used by the visible backdrop.
@OptIn(coil3.annotation.ExperimentalCoilApi::class)
@Composable
private fun WarmAdjacentBackdrops(items: List<ReleaseSummary>, index: Int, reverse: Boolean) {
    val loader = LocalContext.current.imageLoader
    for (offset in 0..1) {
        val item = items.getOrNull(if (reverse) index - offset else index + offset) ?: break
        key(item.detailsUrl) {
            val (url, fallback) = rememberHomeBackdrop(item)
            if (url != null) {
                val request = rememberBackdropImageRequest(url, fallbackUrl = fallback)
                LaunchedEffect(loader, request) {
                    if (offset == 0) return@LaunchedEffect
                    delay(340)
                    loader.execute(
                        request.newBuilder()
                            .memoryCachePolicy(CachePolicy.DISABLED)
                            .decoderFactory(BlackholeDecoder.Factory())
                            .build(),
                    )
                }
            }
        }
    }
}

internal class PageWarmupWindow {
    private var furthest = -1
    private var lastPage = 0
    private var extraPages = 0

    fun advance(position: Int, page: Int, shortOnCards: Boolean = false): Boolean {
        if (page < lastPage) furthest = -1
        if (page == lastPage || position < furthest) return false
        if (position == furthest) {
            if (!shortOnCards || extraPages == 0) return false
            extraPages--
        } else {
            // A page may contain only episodes of series we already have.
            extraPages = if (shortOnCards && position > 0) 2 else 0
        }
        lastPage = page
        furthest = position
        return true
    }
}

private class RailStep {
    var lastFocusedIndex: Int? = null
    var pendingIndex: Int? = null
    var job: Job? = null

    fun reset() {
        job?.cancel()
        job = null
        pendingIndex = null
    }
}

private val HOME_RAIL_HORIZONTAL_PADDING = 6.dp

@OptIn(ExperimentalFoundationApi::class)
private val centerFocusedPoster = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        offset + (size - containerSize) / 2f
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeRail(
    railId: String,
    items: List<ReleaseSummary>,
    focusedItemKey: String?,
    entryFocusRequester: FocusRequester,
    cardFocusRequesters: Map<String, FocusRequester>,
    shouldRequestFocus: Boolean,
    returnFocusRequestVersion: Int,
    upTargetRequester: FocusRequester?,
    leftTargetRequester: FocusRequester?,
    downTargetRequester: FocusRequester?,
    isPaging: Boolean,
    onItemFocused: (String) -> Unit,
    onRailFocusChanged: (Boolean) -> Unit,
    onOpenDetails: (String) -> Unit,
    modifier: Modifier = Modifier,
    onMoveToNextMode: (() -> Unit)? = null,
    onEndReached: () -> Unit,
    pageWarmupDistance: Int = 0,
    previewCount: Int = 0,
    nextPage: Int? = null,
    seriesWithNewEpisodes: Set<String> = emptySet(),
    firstCardLeftTarget: FocusRequester? = leftTargetRequester,
    onPosterActionsClick: ((ReleaseSummary) -> Unit)? = null,
    returningPosterKey: String? = null,
    onPosterFocusRestored: (Boolean) -> Unit = {},
) {
    val itemKeys = remember(items) { items.map { it.detailsUrl } }
    val indices = remember(itemKeys) { itemKeys.withIndex().associate { it.value to it.index } }
    val targetKey = returningPosterKey
        ?: focusedItemKey?.takeIf { it in indices }
        ?: itemKeys.firstOrNull()
    val restingSelection by rememberUpdatedState(targetKey)
    val targetIndex = targetKey?.let(indices::get) ?: -1
    val targetRequester = targetKey?.let { detailsUrl ->
        cardFocusRequesters[homeItemKey(railId, detailsUrl)]
    }
    val listState = key(railId) { rememberLazyListState() }
    var focusedCardKey by remember(railId) { mutableStateOf<String?>(null) }
    val catalogPosterBudget = when (railId) {
        HOME_RAIL_MOVIES -> MOVIE_POSTER_LOOKAHEAD
        HOME_RAIL_SERIES -> SERIES_POSTER_LOOKAHEAD
        else -> null
    }
    val centerSelection = catalogPosterBudget != null
    val preferLostFilm = railId == HOME_RAIL_ALL_NEW
    var previousItemKeys by remember(railId) { mutableStateOf(itemKeys) }
    val focusBeforeUpdate = remember(railId, itemKeys) {
        focusedCardKey?.takeIf {
            centerSelection && previousItemKeys.indexOf(it) != itemKeys.indexOf(it)
        }
    }
    val focusAfterUpdate = remember(railId, itemKeys) {
        focusBeforeUpdate?.let { key ->
            key.takeIf { it in itemKeys }
                ?: itemKeys.getOrNull(previousItemKeys.indexOf(key).coerceAtMost(itemKeys.lastIndex))
        }
    }
    SideEffect { previousItemKeys = itemKeys }
    var handledReturnFocusRequestVersion by remember(railId) {
        mutableIntStateOf(returnFocusRequestVersion)
    }
    val requestNextPage by rememberUpdatedState(onEndReached)
    val currentItems by rememberUpdatedState(items)
    val requestForPoster = rememberPosterRequestFactory()
    val imageLoader = LocalContext.current.imageLoader

    // Bound replenishment by actual forward movement, even across duplicate-only pages.
    val pageWindow = remember(railId, itemKeys.firstOrNull(), pageWarmupDistance) { PageWarmupWindow() }
    LaunchedEffect(pageWindow, itemKeys, nextPage, previewCount) {
        if (items.isEmpty() || pageWarmupDistance == 0 || nextPage == null) return@LaunchedEffect
        val liveEnd = items.lastIndex - previewCount
        // With a verified continuation already on screen keep only one live row ahead.
        val distance = if (previewCount >= pageWarmupDistance) 6 else pageWarmupDistance
        val preloadFromIndex = (liveEnd - distance).coerceAtLeast(0)
        snapshotFlow {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            if (last < preloadFromIndex) null else focusedCardKey?.let(indices::get)
        }.first { position ->
            position != null && pageWindow.advance(
                position, nextPage, shortOnCards = preferLostFilm && items.lastIndex - position < 10,
            )
        }
        requestNextPage()
    }

    val context = LocalContext.current
    LaunchedEffect(railId, imageLoader, requestForPoster) {
        val inWindow = mutableMapOf<PosterSource, Job>()
        val permits = Semaphore(POSTER_PREFETCH_CONCURRENCY)
        val budget = when {
            preferLostFilm -> NEW_RELEASES_LOOKAHEAD
            railId == HOME_RAIL_FAVORITE_SERIES -> SERIES_POSTER_LOOKAHEAD
            else -> catalogPosterBudget
        }
        var initialWindow = true
        var previousFirst = 0
        var reverse = false
        snapshotFlow {
            if (focusedCardKey == null) return@snapshotFlow null
            val current = currentItems
            val visible = listState.layoutInfo.visibleItemsInfo
            val first = visible.firstOrNull()?.index ?: return@snapshotFlow null
            val last = minOf(visible.last().index, current.lastIndex)
            // Layout offsets change every animation frame. Only rebuild requests at card boundaries.
            if (first > last) null else Triple(current, first, last)
        }.collectLatest { window ->
            if (window == null) {
                // A D-pad step can briefly leave both cards unfocused.
                delay(100)
                inWindow.values.forEach { it.cancel() }
                inWindow.clear()
                return@collectLatest
            }
            val (current, first, last) = window
            // Give visible requests the first connection slots. Movement cancels this grace period.
            if (initialWindow) {
                initialWindow = false
                delay(180)
            }
            if (first != previousFirst) reverse = first < previousFirst
            previousFirst = first
            val pending = posterPrefetchIndices(first, last, current.size, budget, reverse)
                .mapNotNull { current[it].posterSource(preferLostFilm) }
                .distinct()
            val keep = pending.toSet() + current.subList(first, last + 1).mapNotNull { it.posterSource(preferLostFilm) }
            inWindow.entries.removeAll { (poster, job) ->
                if (poster in keep) false else {
                    job.cancel()
                    true
                }
            }
            for (poster in pending) {
                if (poster !in inWindow) {
                    // A change of viewport cancels collectLatest's child scope. Keep downloads
                    // in the rail scope instead, until the poster actually leaves the buffer.
                    inWindow[poster] = this@LaunchedEffect.launch {
                        permits.withPermit {
                            val preview = if (preferLostFilm) poster.lostFilmPreviewRequest(context) else null
                            val request = preview ?: requestForPoster(poster)
                            // Reuse the decoded card in the existing bounded Coil cache.
                            imageLoader.execute(if (SERIES_ONLY) request else
                                request.newBuilder().memoryCachePolicy(CachePolicy.READ_ONLY).build())
                        }
                    }
                }
            }
        }
    }

    // Keep at most one right press while the next page is arriving. Never
    // steal focus if the viewer already turned back or left the rail.
    var waitingAt by remember(railId) { mutableStateOf<String?>(null) }
    LaunchedEffect(waitingAt, focusedCardKey, itemKeys, nextPage, isPaging) {
        val anchor = waitingAt ?: return@LaunchedEffect
        if (focusedCardKey != anchor || anchor !in indices) {
            waitingAt = null
            return@LaunchedEffect
        }
        val index = indices.getValue(anchor) + 1
        val next = itemKeys.getOrNull(index)
        if (next == null) {
            if (!isPaging && nextPage == null) waitingAt = null
            return@LaunchedEffect
        }
        val requester = cardFocusRequesters[homeItemKey(railId, next)] ?: return@LaunchedEffect
        if (listState.layoutInfo.visibleItemsInfo.none { it.key == next }) {
            listState.scrollToItem((index - 4).coerceAtLeast(0))
        }
        if (focusedCardKey == anchor) requestFocusWhenReady(requester)
        waitingAt = null
    }
    val step = remember(railId) { RailStep() }
    var movingBack by remember(railId) { mutableStateOf(false) }
    if (railId == HOME_RAIL_SERIES || railId == HOME_RAIL_ALL_NEW) {
        focusedCardKey?.let(indices::get)?.let { WarmAdjacentBackdrops(items, it, movingBack) }
    }
    val railScope = rememberCoroutineScope()
    fun stepLeft(index: Int): Boolean {
        // Geometric focus search can jump diagonally to the menu during a fling.
        // Resolve the previous card by index, even if LazyRow has already disposed it.
        val previous = (step.pendingIndex ?: index) - 1
        if (previous < 0) return step.pendingIndex != null
        val url = itemKeys.getOrNull(previous) ?: return false
        val requester = cardFocusRequesters[homeItemKey(railId, url)] ?: return false
        step.reset()
        if (listState.layoutInfo.visibleItemsInfo.any { it.key == url } &&
            runCatching { requester.requestFocus() }.getOrDefault(false)
        ) return true
        step.pendingIndex = previous
        step.job = railScope.launch {
            try {
                listState.scrollToItem((previous - 2).coerceAtLeast(0))
                requestFocusWhenReady(requester)
            } finally {
                if (step.pendingIndex == previous) step.pendingIndex = null
            }
        }
        return true
    }

    fun handleVerticalNavigation(key: Key, isRepeat: Boolean): Boolean {
        return when {
            key == Key.DirectionUp && upTargetRequester != null -> {
                upTargetRequester.requestFocus()
                true
            }
            key == Key.DirectionDown && downTargetRequester != null -> {
                if (!isRepeat) downTargetRequester.requestFocus()
                true
            }
            key == Key.DirectionDown && onMoveToNextMode != null -> {
                if (!isRepeat) onMoveToNextMode()
                true
            }
            key == Key.DirectionUp || key == Key.DirectionDown -> true
            else -> false
        }
    }

    LaunchedEffect(shouldRequestFocus, returnFocusRequestVersion, returningPosterKey, targetIndex, targetRequester) {
        val restoringPoster = returningPosterKey != null
        val hasReturnFocusRequest = returnFocusRequestVersion != handledReturnFocusRequestVersion
        if ((!restoringPoster && !shouldRequestFocus && !hasReturnFocusRequest) ||
            targetRequester == null || targetIndex < 0
        ) {
            return@LaunchedEffect
        }

        handledReturnFocusRequestVersion = returnFocusRequestVersion
        if (restoringPoster) {
            withFrameNanos { }
        }
        if (listState.layoutInfo.visibleItemsInfo.none { it.key == targetKey }) {
            listState.scrollToItem(targetIndex)
        }
        val focused = requestFocusWhenReady(targetRequester)
        if (restoringPoster) onPosterFocusRestored(focused)
    }

    LaunchedEffect(railId, itemKeys) {
        val key = focusAfterUpdate ?: return@LaunchedEffect
        val requester = cardFocusRequesters[homeItemKey(railId, key)] ?: return@LaunchedEffect
        withFrameNanos { }
        val currentFocus = focusedCardKey
        if (currentFocus != null && currentFocus != focusBeforeUpdate) return@LaunchedEffect
        val isVisible = listState.layoutInfo.visibleItemsInfo.any { it.key == key }
        if (currentFocus == key && isVisible) return@LaunchedEffect
        if (!isVisible) listState.scrollToItem(itemKeys.indexOf(key))
        requestFocusWhenReady(requester)
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val endPadding = if (centerSelection) {
            ((maxWidth - POSTER_CARD_WIDTH) / 2).coerceAtLeast(10.dp)
        } else {
            10.dp
        }
        CompositionLocalProvider(
            LocalBringIntoViewSpec provides if (centerSelection) {
                centerFocusedPoster
            } else {
                LocalBringIntoViewSpec.current
            },
        ) {
            LazyRow(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("home-rail:$railId")
                    .focusRequester(entryFocusRequester)
                    .focusProperties {
                        up = FocusRequester.Cancel
                        down = FocusRequester.Cancel
                    }
                    .onPreviewKeyEvent { event ->
                        event.type == KeyEventType.KeyDown && handleVerticalNavigation(event.key, event.nativeKeyEvent.repeatCount > 0)
                    }
                    .height(POSTER_CARD_HEIGHT + 22.dp),
                horizontalArrangement = Arrangement.spacedBy(
                    if (centerSelection) POSTER_CARD_WIDTH * -0.15f else HOME_RAIL_CARD_SPACING,
                ),
                contentPadding = PaddingValues(
                    start = if (centerSelection) 12.dp else HOME_RAIL_HORIZONTAL_PADDING,
                    top = 12.dp,
                    end = endPadding,
                    bottom = 8.dp,
                ),
            ) {
                itemsIndexed(items = items, key = { _, item -> item.detailsUrl }) { index, item ->
                    val itemKey = remember(railId, item.detailsUrl) { homeItemKey(railId, item.detailsUrl) }
                    val focused by remember(itemKey) { derivedStateOf { focusedCardKey == item.detailsUrl } }
                    val selected by remember(itemKey) {
                        derivedStateOf { (focusedCardKey ?: restingSelection) == item.detailsUrl }
                    }
                    val slug = remember(item.detailsUrl) { item.detailsUrl.seriesSlug() }
                    PosterCard(
                        item = item,
                        preferLostFilm = preferLostFilm,
                        onClick = { onOpenDetails(item.detailsUrl) },
                        onLongClick = onPosterActionsClick?.takeIf { slug != null }?.let { open ->
                            { open(item) }
                        },
                        isFocused = focused,
                        carouselSelected = if (centerSelection) selected else null,
                        hasNewEpisode = seriesWithNewEpisodes.isNotEmpty() && slug in seriesWithNewEpisodes,
                        modifier = Modifier
                            .focusRequester(cardFocusRequesters.getValue(itemKey))
                            .focusProperties {
                                up = FocusRequester.Cancel
                                if (firstCardLeftTarget != null && index == 0) {
                                    left = firstCardLeftTarget
                                }
                                down = FocusRequester.Cancel
                                if (isPaging && index == items.lastIndex) {
                                    right = FocusRequester.Cancel
                                }
                            }
                            .testTag(posterTag(railId, item.detailsUrl))
                            .onFocusChanged { focusState ->
                                if (focusState.isFocused) {
                                    onRailFocusChanged(true)
                                    step.lastFocusedIndex?.let { previous ->
                                        if (previous != index) movingBack = index < previous
                                    }
                                    step.lastFocusedIndex = index
                                    focusedCardKey = item.detailsUrl
                                    onItemFocused(item.detailsUrl)
                                    if (pageWarmupDistance == 0 && index == items.lastIndex) {
                                        onEndReached()
                                    }
                                } else if (focusedCardKey == item.detailsUrl) {
                                    onRailFocusChanged(false)
                                    focusedCardKey = null
                                }
                            }
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) {
                                    return@onPreviewKeyEvent false
                                }

                                if (SERIES_ONLY) {
                                    if (event.key != Key.DirectionRight) waitingAt = null
                                    if (event.key == Key.DirectionLeft) return@onPreviewKeyEvent stepLeft(index)
                                    if (event.key == Key.DirectionRight && index == items.lastIndex &&
                                        nextPage != null && pageWarmupDistance > 0
                                    ) {
                                        if (preferLostFilm) waitingAt = item.detailsUrl
                                        if (!isPaging && event.nativeKeyEvent.repeatCount == 0) requestNextPage()
                                        return@onPreviewKeyEvent true
                                    }
                                    step.reset()
                                }
                                when {
                                    event.key == Key.Back && leftTargetRequester != null -> {
                                        leftTargetRequester.requestFocus()
                                        true
                                    }
                                    handleVerticalNavigation(event.key, event.nativeKeyEvent.repeatCount > 0) -> true
                                    else -> false
                                }
                            },
                    )
                }

                if (isPaging) {
                    items(
                        count = HOME_PAGING_SKELETON_COUNT,
                        key = { skeletonIndex -> "paging-skeleton-$skeletonIndex" },
                    ) { skeletonIndex ->
                        AnimatedVisibility(
                            visible = true,
                            enter = fadeIn(),
                            exit = fadeOut(),
                        ) {
                            HomePagingPosterSkeleton(
                                modifier = Modifier
                                    .focusable(false)
                                    .testTag("home-paging-skeleton-$skeletonIndex"),
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun posterTag(detailsUrl: String): String = posterTag(HOME_RAIL_ALL_NEW, detailsUrl)

internal fun posterTag(railId: String, detailsUrl: String): String = "poster:$railId:$detailsUrl"

@Composable
private fun HomePagingPosterSkeleton(modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(12.dp)
    val shimmerBrush = rememberShimmerSkeletonBrush(
        label = "homePagingSkeleton",
        baseColor = HomePanelSurfaceStrong,
        highlightColor = Color.White,
        baseAlpha = 0.72f,
        highlightAlpha = 0.12f,
        startOffset = -220f,
        endOffset = 420f,
        shimmerWidth = 180f,
        verticalOffset = 264f,
        durationMillis = 1_150,
    )

    ShimmerSkeletonBox(
        brush = shimmerBrush,
        modifier = modifier
            .size(width = POSTER_CARD_WIDTH, height = POSTER_CARD_HEIGHT),
        shape = shape,
        baseColor = HomePanelSurfaceStrong,
        borderColor = HomePanelBorder.copy(alpha = 0.20f),
    )
}
