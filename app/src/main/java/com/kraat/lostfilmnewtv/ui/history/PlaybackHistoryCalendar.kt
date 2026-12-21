package com.kraat.lostfilmnewtv.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import com.kraat.lostfilmnewtv.data.model.ScheduleDay
import com.kraat.lostfilmnewtv.data.model.ScheduleItem
import com.kraat.lostfilmnewtv.data.parser.lostFilmArtworkUrl
import com.kraat.lostfilmnewtv.data.repository.CatalogPageCache
import com.kraat.lostfilmnewtv.playback.history.PlaybackHistoryEntry
import com.kraat.lostfilmnewtv.playback.history.episodeAndPositionLabel
import com.kraat.lostfilmnewtv.ui.guide.guideDirectory
import com.kraat.lostfilmnewtv.ui.home.seriesSlug
import com.kraat.lostfilmnewtv.ui.schedule.CalendarFilter
import com.kraat.lostfilmnewtv.ui.schedule.EpisodeCalendarHeader
import com.kraat.lostfilmnewtv.ui.schedule.SeriesCalendar
import com.kraat.lostfilmnewtv.ui.schedule.scheduleBackgroundBrush
import com.kraat.lostfilmnewtv.ui.theme.DetailsTextSecondary
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")
private val episodePrefix = Regex("""^(?:Сезон \d+ · серия \d+|S\d+E\d+)(?: · |$)""", RegexOption.IGNORE_CASE)

internal data class HistoryCalendarData(val days: List<ScheduleDay>, val captions: Map<String, String>)

internal fun historyCalendarData(
    entries: List<PlaybackHistoryEntry>, unfinishedOnly: Boolean, zone: ZoneId,
): HistoryCalendarData {
    val days = linkedMapOf<LocalDate, MutableList<ScheduleItem>>()
    val captions = mutableMapOf<String, String>()
    for (entry in entries.sortedByDescending { it.startedAt }) {
        if (unfinishedOnly && entry.completed) continue
        val time = Instant.ofEpochMilli(entry.startedAt).atZone(zone)
        val label = entry.episodeAndPositionLabel()
        val code = label?.substringBefore(" · ")?.removePrefix("S")?.replace('E', 'х')
        val position = label?.substringAfter(" · ", "")?.takeIf { it.isNotBlank() }
        val status = when {
            entry.completed -> "✓ Досмотрено"
            entry.watchedBy != null -> position?.let { "✓ Остановка на $it" } ?: "✓ Просмотрено"
            position != null -> "Остановка на $position"
            else -> "Запущено"
        }
        captions[entry.detailsUrl] = "${time.format(timeFormat)} · $status"
        val item = ScheduleItem(
            title = entry.title,
            episodeLabel = code,
            targetUrl = entry.detailsUrl,
            kind = ReleaseKind.SERIES,
            posterUrl = entry.posterUrl.takeIf(String::isNotBlank),
            episodeTitle = entry.subtitle.replaceFirst(episodePrefix, "").takeIf(String::isNotBlank),
        )
        days.getOrPut(time.toLocalDate()) { mutableListOf() }.add(item)
    }
    val today = LocalDate.now(zone)
    return HistoryCalendarData(days.map { (date, items) ->
        ScheduleDay(date, date.toString(), date == today, items)
    }, captions)
}

// Older launches may only have a poster and a short episode code. Use the local guide
// for the episode name and artwork without fetching a details page per history entry.
@Composable
private fun historyPreview(item: ScheduleItem, cache: CatalogPageCache?): ScheduleItem {
    val slug = item.targetUrl.seriesSlug() ?: return item
    if (cache == null || (item.episodeTitle != null && guideDirectory(null, item.posterUrl, emptyList()) != null)) return item
    val guide by produceState<com.kraat.lostfilmnewtv.data.repository.GuideSnapshot?>(null, slug, cache) {
        value = withContext(Dispatchers.IO) { cache.readGuide(slug) }
    }
    val snapshot = guide ?: return item
    return remember(item, snapshot) {
        val season = item.episodeLabel?.substringBefore('х')?.toIntOrNull()
        val episode = item.episodeLabel?.substringAfter('х')?.toIntOrNull()
        val title = snapshot.rows.firstOrNull { it.season == season && it.episode == episode }?.name
        val directory = guideDirectory(snapshot.art, item.posterUrl, emptyList())
        item.copy(
            posterUrl = directory?.let { lostFilmArtworkUrl("$it/icon.jpg") } ?: item.posterUrl,
            episodeTitle = item.episodeTitle ?: title,
        )
    }
}

@Composable
internal fun PlaybackHistoryCalendar(
    entries: List<PlaybackHistoryEntry>, guideCache: CatalogPageCache?, onOpen: (String) -> Unit,
) {
    var unfinishedOnly by rememberSaveable { mutableStateOf(false) }
    val zone = ZoneId.systemDefault()
    val data = remember(entries, unfinishedOnly, zone) { historyCalendarData(entries, unfinishedOnly, zone) }
    Column(
        Modifier.fillMaxSize().background(scheduleBackgroundBrush()).padding(46.dp, 12.dp, 46.dp, 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        EpisodeCalendarHeader("История просмотра") {
            if (entries.isNotEmpty()) {
                CalendarFilter("history-filter", "Все серии", "В процессе", unfinishedOnly, { unfinishedOnly = !unfinishedOnly })
            }
        }
        if (data.days.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    if (entries.isEmpty()) "Здесь появятся серии, которые вы запустите" else "Все серии досмотрены",
                    color = DetailsTextSecondary, fontSize = 18.sp,
                )
            }
        } else {
            SeriesCalendar(
                days = data.days,
                favoriteSeries = emptySet(),
                filtered = unfinishedOnly,
                listTag = "playback-history-list",
                rowSubtitle = { data.captions[it.targetUrl] },
                preview = { historyPreview(it, guideCache) },
                onOpenItem = { onOpen(it.targetUrl) },
            )
        }
    }
}
