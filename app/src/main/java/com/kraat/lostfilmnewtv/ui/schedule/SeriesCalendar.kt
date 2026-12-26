package com.kraat.lostfilmnewtv.ui.schedule

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.kraat.lostfilmnewtv.ui.components.PrefetchArtwork
import coil3.request.crossfade
import com.kraat.lostfilmnewtv.R
import com.kraat.lostfilmnewtv.data.model.ScheduleDay
import com.kraat.lostfilmnewtv.data.model.ScheduleItem
import com.kraat.lostfilmnewtv.data.network.backdropRequest
import com.kraat.lostfilmnewtv.data.parser.lostFilmArtworkUrl
import com.kraat.lostfilmnewtv.ui.guide.guideDirectory
import com.kraat.lostfilmnewtv.ui.home.requestFocusWhenReady
import com.kraat.lostfilmnewtv.ui.home.seriesSlug
import com.kraat.lostfilmnewtv.ui.theme.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

private val pill = RoundedCornerShape(50)
private val tile = RoundedCornerShape(10.dp)
private val russian = Locale.forLanguageTag("ru")
private val dateFormat = DateTimeFormatter.ofPattern("d MMMM", russian)
private val weekdayFormat = DateTimeFormatter.ofPattern("EEEE", russian)
private val episodePattern = Regex("""(\d+)\s*[xх×]\s*(\d+)""", RegexOption.IGNORE_CASE)

private fun LocalDate.heading(today: LocalDate) = when (this) {
    today -> "Сегодня"
    today.minusDays(1) -> "Вчера"
    today.plusDays(1) -> "Завтра"
    else -> format(weekdayFormat).replaceFirstChar { it.uppercase() }
}

@Composable
internal fun CalendarHeader(state: ScheduleUiState, toggle: () -> Unit) {
    EpisodeCalendarHeader("Расписание") {
        if (state.canFilterFavorites) {
            CalendarFilter("schedule-favorites-filter", "Все релизы", "Избранное", state.favoritesOnly, toggle, heart = true)
        }
    }
}

@Composable
internal fun EpisodeCalendarHeader(title: String, controls: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().height(51.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.lostfilm_wordmark), "LostFilm", Modifier.size(142.dp, 48.dp))
        Spacer(Modifier.padding(horizontal = 17.dp).width(1.dp).height(22.dp).background(HomePanelBorder))
        Text(title, color = TextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        controls()
    }
}

@Composable
internal fun CalendarFilter(
    tag: String, all: String, subset: String, filtered: Boolean, toggle: () -> Unit, heart: Boolean = false,
) {
    Row(Modifier.testTag(tag).background(HomePanelSurface, pill)
        .border(1.dp, HomePanelBorder, pill).padding(3.dp)) {
        FilterOption(all, !filtered, toggle)
        FilterOption(subset, filtered, toggle, heart = heart)
    }
}

@Composable
private fun FilterOption(text: String, active: Boolean, toggle: () -> Unit, heart: Boolean = false) {
    var focus by remember { mutableStateOf(false) }
    Row(
        Modifier.clip(pill).background(if (active) SelectionSurface else Color.Transparent)
            .then(if (focus) Modifier.border(2.dp, FocusBorder, pill) else Modifier)
            .onFocusChanged { focus = it.isFocused }.semantics { selected = active }
            .clickable { if (!active) toggle() }.padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (heart) Text("♡  ", fontSize = 15.sp, color = DetailsTextSecondary)
        Text(text, fontSize = 14.sp, color = if (active) TextPrimary else DetailsTextSecondary)
    }
}

@Composable
internal fun ColumnScope.SeriesCalendar(
    days: List<ScheduleDay>,
    favoriteSeries: Set<String>,
    filtered: Boolean,
    listTag: String = "schedule-list",
    rowSubtitle: (ScheduleItem) -> String? = { null },
    preview: @Composable (ScheduleItem) -> ScheduleItem = { it },
    onOpenItem: (ScheduleItem) -> Unit,
) {
    val today = days.firstOrNull { it.isToday }?.date ?: LocalDate.now()
    var selectedDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var rowKey by rememberSaveable { mutableStateOf<String?>(null) }
    val index = days.indexOfFirst { it.date.toEpochDay() == selectedDay }.takeIf { it >= 0 }
        ?: if (days.first().date > days.last().date) 0
        else days.indexOfFirst { it.date >= today }.takeIf { it >= 0 } ?: days.lastIndex
    val day = days[index]
    val dateFocus = remember { FocusRequester() }
    var calendarFocused by remember { mutableStateOf(false) }
    var browsingDates by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val list = key(filtered) { rememberLazyListState() }
    val rowFocus = remember(day.date, filtered) { FocusRequester() }
    val target = day.items.indexOfFirst { it.focusKey(day.date) == rowKey }.coerceAtLeast(0)
    suspend fun focusRow() {
        if (list.layoutInfo.visibleItemsInfo.none { it.index == target }) list.scrollToItem(target)
        requestFocusWhenReady(rowFocus)
    }
    fun changeDay(step: Int): Boolean {
        val next = days.getOrNull(index + step) ?: return false
        browsingDates = calendarFocused
        selectedDay = next.date.toEpochDay()
        rowKey = null
        return true
    }
    // A new poster or a refreshed favourite must never move focus back to the first row.
    LaunchedEffect(day.date) {
        if (rowKey == null) list.scrollToItem(0)
        if (!browsingDates) focusRow()
    }
    Column(Modifier.weight(1f).fillMaxWidth().onPreviewKeyEvent {
        if (it.type != KeyEventType.KeyDown) false else when (it.key) {
            Key.DirectionLeft -> changeDay(-1)
            Key.DirectionRight -> changeDay(1)
            Key.DirectionDown -> if (calendarFocused) {
                scope.launch { focusRow() }
                true
            } else false
            else -> false
        }
    }) {
        val start = (index - 2).coerceIn(0, (days.size - 7).coerceAtLeast(0))
        Row(
            Modifier.fillMaxWidth().height(48.dp).testTag("schedule-days")
                .focusRequester(dateFocus).onFocusChanged { calendarFocused = it.isFocused }
                .clickable(interactionSource = null, indication = null) { scope.launch { focusRow() } },
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("‹", fontSize = 24.sp, color = if (index > 0) DetailsTextSecondary else HomePanelBorder)
            val window = days.subList(start, minOf(start + 7, days.size))
            window.forEach { entry ->
                val active = entry.date == day.date
                Column(
                    Modifier.weight(1f).widthIn(max = 145.dp).fillMaxHeight().background(if (active) SelectionSurface else Color.Transparent, tile)
                        .then(if (active && calendarFocused) Modifier.border(2.dp, FocusBorder, tile) else Modifier)
                        .semantics { selected = active },
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(entry.date.heading(today), fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        color = TextPrimary, maxLines = 1)
                    Text(entry.date.format(dateFormat), fontSize = 12.sp,
                        color = if (active) HomeAccentGoldGlow else DetailsTextSecondary)
                }
            }
            Text("›", fontSize = 24.sp, color = if (index < days.lastIndex) DetailsTextSecondary else HomePanelBorder)
        }
        Spacer(Modifier.height(15.dp))
        val context = LocalContext.current
        PrefetchArtwork(list, day.items) { scheduleImageRequest(context, it) }
        LazyColumn(state = list, modifier = Modifier.testTag(listTag), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            itemsIndexed(day.items, key = { _, item -> item.focusKey(day.date) }) { n, item ->
                CalendarRow(
                    preview(item), rowSubtitle(item), item.targetUrl.seriesSlug() in favoriteSeries,
                    Modifier.then(if (n == target) Modifier.focusRequester(rowFocus) else Modifier)
                        .onPreviewKeyEvent {
                            if (it.type != KeyEventType.KeyDown) false else when (it.key) {
                                Key.DirectionUp -> if (n == 0) { dateFocus.requestFocus(); true } else false
                                Key.DirectionDown -> n == day.items.lastIndex && changeDay(1)
                                else -> false
                            }
                        },
                    onFocus = {
                        browsingDates = false
                        selectedDay = day.date.toEpochDay()
                        rowKey = item.focusKey(day.date)
                    },
                    onOpen = { onOpenItem(item) },
                )
            }
        }
    }
}

@Composable
private fun CalendarRow(
    item: ScheduleItem, subtitle: String?, favorite: Boolean, modifier: Modifier, onFocus: () -> Unit, onOpen: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val number = remember(item.episodeLabel) { episodePattern.find(item.episodeLabel.orEmpty())?.groupValues }
    val season = number?.get(1)?.toIntOrNull()
    val episode = number?.get(2)?.toIntOrNull()
    val code = if (season != null && episode != null) "S${season.toString().padStart(2, '0')}E${episode.toString().padStart(2, '0')}" else null
    Box(modifier.fillMaxWidth().height(if (focused) 83.dp else 65.dp)
        .clip(tile).background(if (focused) FocusBackground else HomePanelSurface)
        .border(if (focused) 2.dp else 1.dp, if (focused) FocusBorder else HomePanelBorder, tile)
        .onFocusChanged { focused = it.isFocused; if (focused) onFocus() }.clickable(onClick = onOpen)) {
        if (focused) CalendarFrame(item, season, episode, Modifier.align(Alignment.CenterEnd))
        Row(Modifier.fillMaxSize().padding(start = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(46.dp), contentAlignment = Alignment.Center) {
                ScheduleItemImage(item, Modifier.size(if (focused) 46.dp else 36.dp, if (focused) 69.dp else 54.dp))
            }
            Column(Modifier.weight(1.3f).padding(start = 14.dp, end = 10.dp)) {
                Text(item.title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 17.sp,
                    maxLines = if (subtitle == null || focused) 2 else 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) {
                    Text(subtitle, color = if (focused) HomeAccentGoldGlow else DetailsTextSecondary,
                        fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Box(Modifier.width(74.dp).background(if (focused) HomeAccentBlue else SelectionSurface, RoundedCornerShape(7.dp))
                .padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                Text(code ?: item.episodeLabel?.ifBlank { null } ?: "Серия", fontSize = 13.sp,
                    color = if (focused) BackgroundDeep else HomeAccentGoldGlow,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(item.episodeTitle.orEmpty(), Modifier.weight(1f).padding(start = 23.dp, end = 8.dp),
                fontSize = 14.sp, color = if (focused) TextPrimary else DetailsTextSecondary,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(142.dp))
            Text(if (favorite) "♥" else "", Modifier.width(40.dp), fontSize = 18.sp,
                color = if (focused) TextPrimary else HomeAccentBlue)
            Text("›", color = DetailsTextSecondary, fontSize = 24.sp)
        }
    }
}

@Composable
private fun CalendarFrame(item: ScheduleItem, season: Int?, episode: Int?, modifier: Modifier) {
    val directory = remember(item.posterUrl) { guideDirectory(null, item.posterUrl, emptyList()) } ?: return
    val context = LocalContext.current
    val request = remember(context, directory, season, episode) {
        val banner = lostFilmArtworkUrl("$directory/poster.jpg")
        val frame = if (season != null && episode != null && episode in 1..998) {
            lostFilmArtworkUrl("$directory/e_${season}_${episode}.jpg")
        } else null
        ImageRequest.Builder(context).data(frame ?: banner).backdropRequest(banner)
            .size(560, 260).crossfade(80).build()
    }
    // The row cover is already visible. Only fetch the much larger still after a brief dwell.
    var settled by remember(request) { mutableStateOf(false) }
    LaunchedEffect(request) {
        kotlinx.coroutines.delay(190)
        settled = true
    }
    if (!settled) return
    Box(modifier.width(245.dp).fillMaxHeight()) {
        AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
            0f to FocusBackground, .35f to Color.Transparent, .65f to Color.Transparent, 1f to FocusBackground,
        )))
    }
}

@Composable
internal fun CalendarSkeleton() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(7) { Spacer(Modifier.weight(1f).height(48.dp).background(HomePanelSurface, tile)) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        repeat(5) { index ->
            Row(Modifier.fillMaxWidth().height(if (index == 0) 83.dp else 65.dp)
                .background(HomePanelSurface, tile).padding(7.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.fillMaxHeight().aspectRatio(.67f).background(DetailsSurfaceReadable, tile))
                Spacer(Modifier.fillMaxWidth(.32f).height(16.dp).background(DetailsSurfaceReadable, pill))
                Spacer(Modifier.width(68.dp).height(24.dp).background(DetailsSurfaceReadable, tile))
                Spacer(Modifier.fillMaxWidth(.46f).height(13.dp).background(DetailsSurfaceReadable, pill))
            }
        }
    }
}
