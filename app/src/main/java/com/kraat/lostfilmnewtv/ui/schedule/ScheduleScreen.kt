package com.kraat.lostfilmnewtv.ui.schedule

import com.kraat.lostfilmnewtv.SERIES_ONLY
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.request.ImageRequest
import com.kraat.lostfilmnewtv.data.network.portraitRequest
import com.kraat.lostfilmnewtv.data.network.LOSTFILM_COMPACT_ARTWORK
import com.kraat.lostfilmnewtv.data.network.LOSTFILM_SERIES_PORTRAIT
import coil3.request.allowRgb565
import com.kraat.lostfilmnewtv.data.network.LOSTFILM_SCHEDULE_SEASON
import com.kraat.lostfilmnewtv.data.network.artworkDetailsUrl
import com.kraat.lostfilmnewtv.data.network.TmdbImageInterceptor
import com.kraat.lostfilmnewtv.ui.components.PosterImage
import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import com.kraat.lostfilmnewtv.data.model.ScheduleDay
import com.kraat.lostfilmnewtv.data.model.ScheduleItem
import com.kraat.lostfilmnewtv.ui.components.ShimmerSkeletonBox
import com.kraat.lostfilmnewtv.ui.components.rememberShimmerSkeletonBrush
import com.kraat.lostfilmnewtv.ui.home.requestFocusWhenReady
import com.kraat.lostfilmnewtv.ui.theme.BackgroundPrimary
import com.kraat.lostfilmnewtv.ui.theme.DetailsAccentGold
import com.kraat.lostfilmnewtv.ui.theme.BadgeSurface
import com.kraat.lostfilmnewtv.ui.theme.FocusBorder
import com.kraat.lostfilmnewtv.ui.theme.DetailsBackgroundMid
import com.kraat.lostfilmnewtv.ui.theme.DetailsBackgroundTop
import com.kraat.lostfilmnewtv.ui.theme.DetailsBorderDefault
import com.kraat.lostfilmnewtv.ui.theme.DetailsSurfaceFocused
import com.kraat.lostfilmnewtv.ui.theme.DetailsSurfaceReadable
import com.kraat.lostfilmnewtv.ui.theme.DetailsTextSecondary
import com.kraat.lostfilmnewtv.ui.theme.HomePanelBorder
import com.kraat.lostfilmnewtv.ui.theme.TextPrimary
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val fullDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")
private val ScheduleRowShape = RoundedCornerShape(8.dp)
private val EpisodeChipShape = RoundedCornerShape(6.dp)

@Composable
fun ScheduleScreen(
    state: ScheduleUiState,
    onRetry: () -> Unit,
    onOpenItem: (ScheduleItem) -> Unit,
    onToggleFavorites: () -> Unit = {},
) {
    val focusedRow = rememberSaveable { mutableStateOf<String?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(scheduleBackgroundBrush()),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(if (SERIES_ONLY) PaddingValues(46.dp, 12.dp, 46.dp, 18.dp)
                    else PaddingValues(48.dp, 24.dp, 48.dp, 20.dp)),
            verticalArrangement = Arrangement.spacedBy(if (SERIES_ONLY) 12.dp else 16.dp),
        ) {
            if (SERIES_ONLY) {
                CalendarHeader(state, onToggleFavorites)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Расписание",
                        color = TextPrimary,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = state.schedule?.title ?: "Даты выхода серий и фильмов LostFilm",
                        color = DetailsTextSecondary,
                        fontSize = 14.sp,
                    )
                }

                if (state.canFilterFavorites) {
                    Button(onClick = onToggleFavorites, modifier = Modifier.testTag("schedule-favorites-filter")) {
                        Text(if (state.favoritesOnly) "Только избранное" else "Все релизы")
                    }
                }
            }
            val waitingFavorites = state.favoritesOnly && state.favoriteSeries == null
            val error = state.errorMessage ?: if (waitingFavorites && state.favoritesError)
                "Не удалось загрузить избранное для расписания" else null
            if (error != null && state.schedule != null && !waitingFavorites) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(error, color = DetailsTextSecondary)
                    Button(onClick = onRetry) { Text("Повторить") }
                }
            }

            when {
                (state.isLoading && state.schedule == null) || (waitingFavorites && error == null) -> {
                    if (SERIES_ONLY) CalendarSkeleton() else ScheduleLoadingSkeleton()
                }

                error != null && (state.schedule == null || waitingFavorites) -> {
                    val retryRequester = remember { FocusRequester() }
                    LaunchedEffect(Unit) { requestFocusWhenReady(retryRequester) }
                    ScheduleCenteredStatePanel {
                        Text(
                            text = error,
                            color = DetailsTextSecondary,
                            fontSize = 18.sp,
                        )
                        Button(
                            onClick = onRetry,
                            modifier = Modifier
                                .focusRequester(retryRequester)
                                .testTag("schedule-retry"),
                            colors = ButtonDefaults.buttonColors(containerColor = DetailsAccentGold),
                        ) {
                            Text("Повторить", color = Color(0xFF0D1930))
                        }
                    }
                }

                state.schedule?.days.isNullOrEmpty() -> {
                    ScheduleCenteredStatePanel {
                        Text(
                            text = if (state.favoritesOnly) "В избранном пока нет ближайших релизов"
                            else "В расписании пока нет релизов",
                            color = TextPrimary,
                            fontSize = 18.sp,
                        )
                    }
                }

                SERIES_ONLY -> SeriesCalendar(
                    days = state.schedule.days,
                    favoriteSeries = state.favoriteSeries.orEmpty(),
                    filtered = state.favoritesOnly,
                    onOpenItem = onOpenItem,
                )

                else -> {
                    val days = state.schedule.days
                    val todayDate = days.firstOrNull { it.isToday }?.date ?: LocalDate.now()
                    val (initialDayIndex, initialRowIndex) = remember(state.favoritesOnly) {
                        initialFocusPosition(days, todayDate, focusedRow.value)
                    }
                    val initialItemRequester = remember { FocusRequester() }
                    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialDayIndex)
                    // Poster updates replace the schedule data while the user is moving through it.
                    LaunchedEffect(state.favoritesOnly) {
                        withFrameNanos { }
                        if (listState.layoutInfo.visibleItemsInfo.none { it.index == initialDayIndex }) {
                            listState.scrollToItem(initialDayIndex)
                        }
                        requestFocusWhenReady(initialItemRequester)
                    }
                    if (state.isLoading) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(
                                color = DetailsAccentGold,
                                strokeWidth = 2.dp,
                            )
                            Text(
                                text = "Обновляем расписание",
                                color = DetailsTextSecondary,
                                fontSize = 14.sp,
                            )
                        }
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        itemsIndexed(days, key = { _, day -> day.date.toString() }) { index, day ->
                            ScheduleDaySection(
                                day = day,
                                todayDate = todayDate,
                                initialRowIndex = initialRowIndex.takeIf { index == initialDayIndex },
                                initialItemRequester = initialItemRequester,
                                onItemFocused = { focusedRow.value = it.focusKey(day.date) },
                                onOpenItem = onOpenItem,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun initialFocusPosition(days: List<ScheduleDay>, today: LocalDate, focusedRow: String?): Pair<Int, Int> {
    if (focusedRow != null) {
        for ((dayIndex, day) in days.withIndex()) {
            val rowIndex = day.items.indexOfFirst { it.focusKey(day.date) == focusedRow }
            if (rowIndex >= 0) return dayIndex to rowIndex
        }
    }
    val todayIndex = days.indexOfFirst { it.date >= today }
    return todayIndex.coerceAtLeast(0) to 0
}

internal fun ScheduleItem.focusKey(date: LocalDate): String = "$date|${targetUrl.trimEnd('/')}|${episodeLabel.orEmpty()}"

@Composable
private fun ColumnScope.ScheduleLoadingSkeleton() {
    val brush = rememberShimmerSkeletonBrush(
        label = "schedule-loading",
        baseColor = DetailsSurfaceReadable,
        highlightColor = Color.White,
        baseAlpha = 0.72f,
        highlightAlpha = 0.10f,
        startOffset = -560f,
        endOffset = 1_360f,
        shimmerWidth = 520f,
        verticalOffset = 180f,
        durationMillis = 1_350,
    )
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f)
            .testTag("schedule-loading"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(4) { index ->
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ShimmerSkeletonBox(
                        brush = brush,
                        modifier = Modifier
                            .width(
                                when (index) {
                                    0 -> 86.dp
                                    1 -> 132.dp
                                    2 -> 184.dp
                                    else -> 64.dp
                                },
                            )
                            .height(22.dp),
                        shape = RoundedCornerShape(8.dp),
                    )
                }
                repeat(if (index == 0) 4 else if (index == 1) 3 else 2) { rowIndex ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth(if (rowIndex == 1) 0.96f else 1f)
                            .height(98.dp)
                            .clip(ScheduleRowShape)
                            .background(DetailsSurfaceReadable)
                            .border(1.dp, HomePanelBorder, ScheduleRowShape)
                            .padding(start = 8.dp, end = 22.dp, top = 6.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ShimmerSkeletonBox(
                            brush = brush,
                            modifier = Modifier
                                .width(70.dp)
                                .height(70.dp),
                            shape = RoundedCornerShape(6.dp),
                            baseColor = Color(0xFF172636),
                        )
                        Column(
                            modifier = Modifier.width(178.dp),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            ShimmerSkeletonBox(
                                brush = brush,
                                modifier = Modifier
                                    .fillMaxWidth(if (rowIndex == 0) 0.74f else 0.64f)
                                    .height(20.dp),
                                shape = RoundedCornerShape(8.dp),
                            )
                            ShimmerSkeletonBox(
                                brush = brush,
                                modifier = Modifier
                                    .padding(top = 5.dp)
                                    .height(14.dp)
                                    .fillMaxWidth(if (rowIndex == 0) 0.42f else 0.34f),
                                shape = RoundedCornerShape(7.dp),
                            )
                        }
                        ShimmerSkeletonBox(
                            brush = brush,
                            modifier = Modifier
                                .width(92.dp)
                                .height(36.dp),
                            shape = EpisodeChipShape,
                            baseColor = BadgeSurface,
                        )
                        ShimmerSkeletonBox(
                            brush = brush,
                            modifier = Modifier
                                .weight(1f)
                                .height(18.dp),
                            shape = RoundedCornerShape(7.dp),
                        )
                        Column(
                            modifier = Modifier.width(118.dp),
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            ShimmerSkeletonBox(
                                brush = brush,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(16.dp),
                                shape = RoundedCornerShape(7.dp),
                            )
                            ShimmerSkeletonBox(
                                brush = brush,
                                modifier = Modifier
                                    .padding(top = 5.dp)
                                    .width(74.dp)
                                    .height(13.dp),
                                shape = RoundedCornerShape(7.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduleDaySection(
    day: ScheduleDay,
    todayDate: LocalDate,
    initialRowIndex: Int?,
    initialItemRequester: FocusRequester,
    onItemFocused: (ScheduleItem) -> Unit,
    onOpenItem: (ScheduleItem) -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = day.label,
                color = TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = day.date.format(fullDateFormatter),
                color = DetailsTextSecondary,
                fontSize = 13.sp,
            )
            day.relativeDayLabel(todayDate)?.let { relativeLabel ->
                Text(
                    text = relativeLabel,
                    color = DetailsAccentGold,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            day.items.forEachIndexed { index, item ->
                ScheduleItemRow(
                    item = item,
                    onClick = { onOpenItem(item) },
                    onFocused = { onItemFocused(item) },
                    modifier = if (index == initialRowIndex) {
                        Modifier.focusRequester(initialItemRequester)
                    } else {
                        Modifier
                    },
                )
            }
        }
    }
}

private fun ScheduleDay.relativeDayLabel(todayDate: LocalDate): String? = when (date) {
    todayDate -> "Сегодня".takeUnless { dayHasSchedulePeriodLabel() }
    todayDate.plusDays(1) -> "Завтра".takeUnless { dayHasSchedulePeriodLabel() }
    else -> null
}

private fun ScheduleDay.dayHasSchedulePeriodLabel(): Boolean {
    val normalized = label.lowercase()
    return normalized == "сегодня" ||
        normalized == "на этой неделе" ||
        normalized == "на следующей неделе" ||
        normalized == "позже"
}

@Composable
private fun ScheduleItemRow(
    item: ScheduleItem,
    onClick: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.015f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "scheduleItemScale",
    )
    val kindLabel = when (item.kind) {
        ReleaseKind.SERIES -> "Сериал"
        ReleaseKind.MOVIE -> "Фильм"
    }

    Button(
        onClick = onClick,
        shape = ScheduleRowShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isFocused) DetailsSurfaceFocused else DetailsSurfaceReadable,
        ),
        contentPadding = PaddingValues(0.dp),
        modifier = modifier
            .fillMaxWidth()
            .height(98.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = if (isFocused) FocusBorder else HomePanelBorder,
                shape = ScheduleRowShape,
            )
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) onFocused()
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 8.dp, end = 22.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ScheduleItemImage(
                item = item,
                modifier = Modifier
                    .width(70.dp)
                    .height(70.dp),
            )
            Column(
                modifier = Modifier.width(178.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = item.title,
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = kindLabel,
                    color = DetailsTextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .width(92.dp)
                    .height(36.dp)
                    .background(BadgeSurface, EpisodeChipShape)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = item.episodeLabel?.takeIf { it.isNotBlank() } ?: kindLabel,
                    color = TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = item.episodeTitle?.takeIf { it.isNotBlank() } ?: kindLabel,
                color = DetailsTextSecondary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Column(
                modifier = Modifier.width(118.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = item.releaseDateLabel?.takeIf { it.isNotBlank() } ?: kindLabel,
                    color = DetailsTextSecondary.copy(alpha = 0.88f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                item.relativeDateLabel?.takeIf { it.isNotBlank() }?.let { relativeDateLabel ->
                    Text(
                        text = relativeDateLabel,
                        color = DetailsAccentGold,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun ScheduleItemImage(
    item: ScheduleItem,
    modifier: Modifier = Modifier,
) {
    val posterUrl = item.posterUrl?.takeIf { it.isNotBlank() }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(
                Brush.horizontalGradient(
                    0f to Color(0xFF172636),
                    1f to Color(0xFF0B1320),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (posterUrl != null || SERIES_ONLY) {
            val context = LocalContext.current
            val request = remember(context, item) { scheduleImageRequest(context, item) }
            PosterImage(
                model = request,
                contentDescription = item.title,
                allowSquare = true,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = item.title,
                color = DetailsTextSecondary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 14.dp),
            )
        }
    }
}

internal fun scheduleImageRequest(context: android.content.Context, item: ScheduleItem): ImageRequest {
    val source = item.posterUrl?.takeIf(String::isNotBlank) ?: item.targetUrl
    val season = item.episodeLabel?.takeWhile(Char::isDigit)?.toIntOrNull()
    return ImageRequest.Builder(context)
        .data(TmdbImageInterceptor.smallPosterUrl(source))
        .size(300)
        .precision(coil3.size.Precision.INEXACT)
        .apply {
            extras.set(LOSTFILM_SCHEDULE_SEASON, season ?: 0)
            extras.set(LOSTFILM_SERIES_PORTRAIT, item.kind == ReleaseKind.SERIES)
            extras.set(LOSTFILM_COMPACT_ARTWORK, true)
        }
        .artworkDetailsUrl(item.targetUrl)
        .portraitRequest()
        .allowRgb565(false)
        .build()
}

@Composable
private fun ColumnScope.ScheduleCenteredStatePanel(
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .background(DetailsSurfaceReadable, RoundedCornerShape(28.dp))
                .border(1.dp, DetailsBorderDefault, RoundedCornerShape(28.dp))
                .padding(horizontal = 28.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}

@Composable
internal fun scheduleBackgroundBrush(): Brush = Brush.verticalGradient(
    0f to DetailsBackgroundTop,
    0.32f to DetailsBackgroundMid,
    1f to BackgroundPrimary,
)
