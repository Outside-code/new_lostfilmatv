package com.kraat.lostfilmnewtv.ui.guide

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.window.Dialog
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.kraat.lostfilmnewtv.ui.components.PrefetchArtwork
import androidx.compose.ui.platform.LocalContext
import com.kraat.lostfilmnewtv.SERIES_ONLY
import com.kraat.lostfilmnewtv.data.network.backdropRequest
import com.kraat.lostfilmnewtv.R
import com.kraat.lostfilmnewtv.ui.theme.HomeAccentGold
import com.kraat.lostfilmnewtv.data.parser.lostFilmArtworkUrl
import com.kraat.lostfilmnewtv.data.parser.lostFilmBackdropUrl
import com.kraat.lostfilmnewtv.ui.components.TvBackdrop
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.kraat.lostfilmnewtv.ui.home.requestFocusWhenReady
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kraat.lostfilmnewtv.ui.components.DetailPosterImage
import com.kraat.lostfilmnewtv.data.model.SeriesGuideSeason
import com.kraat.lostfilmnewtv.playback.season.isYouTubeTrailer
import com.kraat.lostfilmnewtv.ui.theme.BackgroundPrimary
import com.kraat.lostfilmnewtv.ui.theme.DetailsAccentBlue
import com.kraat.lostfilmnewtv.ui.theme.DetailsAccentGold
import com.kraat.lostfilmnewtv.ui.theme.FocusBorder
import com.kraat.lostfilmnewtv.ui.theme.SelectionSurface
import com.kraat.lostfilmnewtv.ui.theme.DetailsBackgroundMid
import com.kraat.lostfilmnewtv.ui.theme.DetailsBackgroundTop
import com.kraat.lostfilmnewtv.ui.theme.DetailsBorderDefault
import com.kraat.lostfilmnewtv.ui.theme.DetailsSurfaceFocused
import com.kraat.lostfilmnewtv.ui.theme.DetailsSurfaceReadable
import com.kraat.lostfilmnewtv.ui.theme.DetailsSurfaceSoft
import com.kraat.lostfilmnewtv.ui.theme.DetailsTextMuted
import com.kraat.lostfilmnewtv.ui.theme.DetailsTextSecondary
import com.kraat.lostfilmnewtv.ui.theme.TextPrimary
import kotlin.math.roundToInt
import java.time.LocalDate

@Composable
fun SeriesGuideScreen(
    state: SeriesGuideUiState,
    onRetry: () -> Unit,
    onSeasonSelected: (Int) -> Unit,
    onEpisodeClick: (String) -> Unit,
    onHome: () -> Unit,
    onFavoriteClick: () -> Unit = {},
    onTrailerClick: () -> Unit = {},
    resumeEpisodeLabel: String? = null,
    isResumingEpisode: Boolean = false,
    onResumeEpisode: () -> Unit = {},
    onEpisodeFocused: (String?) -> Unit = {},
) {
    val trailerLabel = state.trailerUrl?.let { url ->
        if (isYouTubeTrailer(url)) "Трейлер в YouTube" else "Трейлер"
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(guideBackgroundBrush()),
    ) {
        when {
            state.isLoading && state.seasons.isEmpty() -> {
                GuideLoadingState(state)
            }

            state.errorMessage != null -> {
                GuideErrorState(
                    state = state,
                    message = state.errorMessage,
                    onRetry = onRetry,
                )
            }

            state.seasons.isEmpty() -> {
                GuideEmptyState(
                    state = state,
                    onRetry = onRetry,
                    trailerLabel = trailerLabel,
                    onTrailerClick = onTrailerClick,
                    resumeEpisodeLabel = resumeEpisodeLabel,
                    isResumingEpisode = isResumingEpisode,
                    onResumeEpisode = onResumeEpisode,
                )
            }

            else -> {
                GuideContent(
                    actions = state,
                    onHome = onHome,
                    onFavoriteClick = onFavoriteClick,
                    onTrailerClick = onTrailerClick,
                    trailerLabel = trailerLabel,
                    resumeEpisodeLabel = resumeEpisodeLabel,
                    isResumingEpisode = isResumingEpisode,
                    onResumeEpisode = onResumeEpisode,
                    title = state.title,
                    posterUrl = state.posterUrl,
                    seasons = state.seasons,
                    selectedSeasonIndex = state.selectedSeasonIndex,
                    selectedEpisodeDetailsUrl = state.selectedEpisodeDetailsUrl,
                    onSeasonSelected = onSeasonSelected,
                    onEpisodeClick = onEpisodeClick,
                    onEpisodeFocused = onEpisodeFocused,
                )
            }
        }
    }
}

@Composable
private fun GuideTitle(title: String) {
    Image(painterResource(R.drawable.lostfilm_wordmark), "LostFilm", Modifier.size(148.dp, 34.dp),
        contentScale = ContentScale.Crop)
    Spacer(Modifier.height(17.dp))
    Text("ГИД ПО СЕРИЯМ", color = HomeAccentGold, fontWeight = FontWeight.Bold,
        fontSize = 12.sp, letterSpacing = 1.6.sp)
    Text(title, Modifier.fillMaxWidth(.77f).padding(vertical = 5.dp), color = TextPrimary,
        fontWeight = FontWeight.Bold, fontSize = 31.sp, lineHeight = 34.sp,
        maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun GuideLoadingState(state: SeriesGuideUiState) {
    TvBackdrop(state.backdropUrl ?: state.posterUrl?.let(::lostFilmBackdropUrl))
    Column(
        Modifier.fillMaxSize().padding(horizontal = 40.dp).testTag("series-guide-loading"),
        verticalArrangement = Arrangement.Center,
    ) {
        GuideTitle(state.title)
        Text(state.overview?.takeIf { it.isNotBlank() } ?: "Загружаем серии…",
            Modifier.fillMaxWidth(.59f).padding(top = 10.dp), color = DetailsTextSecondary,
            fontSize = 14.sp, lineHeight = 18.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(208.dp))
    }
}

@Composable
private fun GuideErrorState(
    state: SeriesGuideUiState,
    message: String,
    onRetry: () -> Unit,
) {
    val retryRequester = remember { FocusRequester() }

    LaunchedEffect(message) {
        withFrameNanos { }
        try {
            retryRequester.requestFocus()
        } catch (_: IllegalStateException) {
            // A successful retry may have already detached the button.
        }
    }

    GuideStatusLayout(state) {
        GuideCenteredStatePanel {
            Text(
                text = message,
                color = DetailsTextSecondary,
                fontSize = 18.sp,
            )
            GuideActionButton(
                label = "Повторить",
                subtitle = "Повторить загрузку",
                onClick = onRetry,
                modifier = Modifier.focusRequester(retryRequester),
                isPrimary = true,
            )
        }
    }
}

@Composable
private fun GuideEmptyState(
    state: SeriesGuideUiState,
    onRetry: () -> Unit,
    trailerLabel: String?,
    onTrailerClick: () -> Unit,
    resumeEpisodeLabel: String?,
    isResumingEpisode: Boolean,
    onResumeEpisode: () -> Unit,
) {
    val retryRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        try {
            retryRequester.requestFocus()
        } catch (_: IllegalStateException) {
            // A successful retry may have already detached the button.
        }
    }

    GuideStatusLayout(state) {
        GuideCenteredStatePanel {
            Text(
                text = "Список серий пока недоступен",
                color = TextPrimary,
                fontSize = 18.sp,
            )
            GuideActionButton(
                label = "Повторить",
                subtitle = "Повторить загрузку",
                onClick = onRetry,
                modifier = Modifier.focusRequester(retryRequester),
                isPrimary = true,
            )
            if (trailerLabel != null) {
                GuideTrailerButton(trailerLabel, onTrailerClick)
            }
            if (resumeEpisodeLabel != null) {
                GuideResumeButton(resumeEpisodeLabel, isResumingEpisode, onResumeEpisode)
            }
        }
    }
}

@Composable
private fun GuideStatusLayout(state: SeriesGuideUiState, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(start = 48.dp, top = 24.dp, end = 48.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (state.title.isNotBlank()) {
            GuideHeroSection(state.title, state.posterUrl, emptyList(), state.seriesUrl)
        }
        Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            content()
        }
    }
}

@Composable
private fun GuideCenteredStatePanel(
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(28.dp)

    Column(
        modifier = Modifier
            .background(DetailsSurfaceReadable, shape)
            .border(1.dp, DetailsBorderDefault, shape)
            .padding(horizontal = 28.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        content()
    }
}

@Composable
private fun GuideContent(
    actions: SeriesGuideUiState,
    onHome: () -> Unit,
    onFavoriteClick: () -> Unit,
    onTrailerClick: () -> Unit,
    trailerLabel: String?,
    resumeEpisodeLabel: String?,
    isResumingEpisode: Boolean,
    onResumeEpisode: () -> Unit,
    title: String,
    posterUrl: String?,
    seasons: List<SeriesGuideSeason>,
    selectedSeasonIndex: Int,
    selectedEpisodeDetailsUrl: String?,
    onSeasonSelected: (Int) -> Unit,
    onEpisodeClick: (String) -> Unit,
    onEpisodeFocused: (String?) -> Unit,
) {
    val season = seasons[selectedSeasonIndex.coerceIn(seasons.indices)]
    val list = remember(season) { season.displayEpisodes() }
    if (list.isEmpty()) return
    val start = remember(list, selectedEpisodeDetailsUrl) { list.startIndex(selectedEpisodeDetailsUrl) }
    var chooser by remember { mutableStateOf(false) }
    val seasonFocus = remember { FocusRequester() }
    val directory = remember(actions.artworkId, posterUrl, list, actions.backdropUrl) {
        guideDirectory(actions.artworkId, posterUrl, list)
            ?: guideDirectory(null, actions.backdropUrl, emptyList())
    }
    val banner = directory?.let { lostFilmArtworkUrl("$it/poster.jpg") } ?: actions.backdropUrl
    val context = LocalContext.current
    key(season.seasonNumber) {
        var selectedUrl by rememberSaveable { mutableStateOf(list[start].detailsUrl) }
        val index = list.indexOfFirst { it.detailsUrl == selectedUrl }.takeIf { it >= 0 } ?: start
        val episode = list[index]
        val overview = actions.overview?.takeIf { actions.previewUrl == episode.detailsUrl && it.isNotBlank() }
        val urls = remember(list) { list.map { it.detailsUrl } }
        val byUrl = remember { mutableMapOf<String, FocusRequester>() }
        val requesters = remember(urls) { urls.map { byUrl.getOrPut(it) { FocusRequester() } } }
        val scroll = rememberLazyListState((index - 2).coerceAtLeast(0))
        var background by remember { mutableStateOf(episode.frameUrl(directory) ?: banner) }
        LaunchedEffect(episode.detailsUrl, episode.isAvailable) {
            onEpisodeFocused(episode.detailsUrl.takeIf { episode.isAvailable })
        }
        LaunchedEffect(episode.detailsUrl, directory, banner) {
            delay(100)
            background = episode.frameUrl(directory) ?: banner
        }
        LaunchedEffect(season.seasonNumber) {
            if (scroll.layoutInfo.visibleItemsInfo.none { it.index == index }) scroll.scrollToItem(index)
            requestFocusWhenReady(requesters[index])
        }
        TvBackdrop(background, crossfadeMillis = 180, fallbackUrl = banner)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0.25f to Color.Transparent, 0.72f to BackgroundPrimary.copy(alpha = .78f), 1f to BackgroundPrimary,
        )))
        Column(Modifier.fillMaxSize().padding(top = 22.dp, bottom = 22.dp)) {
            Column(Modifier.padding(horizontal = 40.dp).weight(1f), verticalArrangement = Arrangement.Center) {
                GuideTitle(title)
                val code = "Сезон ${episode.seasonNumber}   ·   Серия ${episode.episodeNumber}"
                Text(listOfNotNull(code, episode.episodeTitleRu?.takeIf { it.isNotBlank() }).joinToString("   /   "),
                    Modifier.fillMaxWidth(.76f), color = TextPrimary, fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(overview ?: episode.availabilityLabel(LocalDate.now()),
                    Modifier.fillMaxWidth(.59f).padding(top = 10.dp).height(64.dp),
                    color = DetailsTextSecondary, fontSize = 14.sp, lineHeight = 18.sp,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 40.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.focusProperties { down = requesters[index] }) {
                item {
                    GuidePill("Сезон ${season.seasonNumber}  ▾", Modifier.focusRequester(seasonFocus)
                        .testTag("guide-season")) { chooser = true }
                }
                item {
                    GuidePill(when {
                        actions.isFavoriteBusy -> "Сохраняем…"
                        actions.isFavorite == true -> "♥ В избранном"
                        else -> "♡ В избранное"
                    }, Modifier.testTag("series-guide-favorite"), onFavoriteClick)
                }
                if (trailerLabel != null) item { GuidePill("Трейлер", Modifier.testTag("series-guide-trailer"), onTrailerClick) }
                if (resumeEpisodeLabel != null) item {
                    GuidePill("Продолжить $resumeEpisodeLabel", Modifier.testTag("series-guide-resume"), onResumeEpisode)
                }
                item { GuidePill("На главную", Modifier, onHome) }
            }
            Row(Modifier.fillMaxWidth().padding(start = 40.dp, end = 40.dp, top = 12.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Серии", color = TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(when {
                    isResumingEpisode -> "Запускаем серию…"
                    actions.actionMessage != null -> actions.actionMessage
                    !episode.isAvailable && overview != null -> episode.availabilityLabel(LocalDate.now())
                    else -> "Просмотрено ${list.count { it.isWatched }} из ${list.size}"
                }, color = DetailsTextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            fun frameRequest(frame: String?) = ImageRequest.Builder(context)
                .data(frame ?: banner).size(342, 192).backdropRequest(banner).build()
            if (SERIES_ONLY) PrefetchArtwork(scroll, list) { frameRequest(it.frameUrl(directory)) }
            LazyRow(state = scroll, contentPadding = PaddingValues(horizontal = 40.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(list, key = { _, e -> e.detailsUrl }) { i, e ->
                    var focus by remember { mutableStateOf(false) }
                    val shape = RoundedCornerShape(11.dp)
                    Column(Modifier.width(165.dp).focusRequester(requesters[i])
                        .focusProperties { up = seasonFocus }
                        .onFocusChanged { focus = it.isFocused; if (focus) selectedUrl = e.detailsUrl }
                        .clip(shape).background(if (focus) SelectionSurface else DetailsSurfaceReadable)
                        .border(if (focus) 2.dp else 1.dp, if (focus) FocusBorder else DetailsBorderDefault, shape)
                        .semantics { selected = i == index }
                        .testTag("series-guide-row-${e.detailsUrl}")
                        .clickable {
                            if (e.isAvailable && !isResumingEpisode) onEpisodeClick(e.detailsUrl)
                        }.padding(4.dp)) {
                        Box(Modifier.fillMaxWidth().height(87.dp).clip(RoundedCornerShape(8.dp))
                            .background(DetailsBackgroundMid), contentAlignment = Alignment.Center) {
                            Text("Серия ${e.episodeNumber}", color = DetailsTextMuted, fontSize = 14.sp)
                            val frame = e.frameUrl(directory)
                            val image = remember(context, frame, banner) {
                                if (SERIES_ONLY) frameRequest(frame) else frame
                            }
                            AsyncImage(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (e.isWatched) Text("✓", Modifier.align(Alignment.TopEnd).padding(5.dp)
                                .background(BackgroundPrimary, RoundedCornerShape(12.dp)).padding(horizontal = 6.dp),
                                color = HomeAccentGold, fontWeight = FontWeight.Bold)
                        }
                        Text("Серия ${e.episodeNumber}", Modifier.padding(start = 6.dp, top = 4.dp),
                            color = if (i == index) HomeAccentGold else TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(if (!e.isAvailable) "Ещё не вышла" else e.episodeTitleRu.orEmpty().ifBlank { e.releaseDateRu },
                            Modifier.padding(horizontal = 6.dp, vertical = 2.dp), color = DetailsTextSecondary,
                            fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
    if (chooser) {
        Dialog(onDismissRequest = { chooser = false }) {
            val current = remember { FocusRequester() }
            val scroll = rememberLazyListState(selectedSeasonIndex)
            Column(Modifier.width(320.dp).background(DetailsBackgroundMid, RoundedCornerShape(18.dp)).padding(20.dp)) {
                Text("Выберите сезон", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                LazyColumn(state = scroll, modifier = Modifier.heightIn(max = 300.dp).padding(top = 10.dp)) {
                    itemsIndexed(seasons) { i, s ->
                        GuidePill("Сезон ${s.seasonNumber}    ·    ${s.episodes.count { it.isWatched }} / ${s.episodes.size}",
                            Modifier.fillMaxWidth().then(if (i == selectedSeasonIndex) Modifier.focusRequester(current) else Modifier)) {
                            chooser = false
                            onSeasonSelected(i)
                        }
                    }
                }
            }
            LaunchedEffect(Unit) { requestFocusWhenReady(current) }
        }
    }
}

@Composable
private fun GuidePill(label: String, modifier: Modifier, onClick: () -> Unit) {
    var focus by remember { mutableStateOf(false) }
    Button(onClick = onClick, modifier = modifier.onFocusChanged { focus = it.isFocused },
        contentPadding = PaddingValues(horizontal = 17.dp, vertical = 8.dp),
        colors = ButtonDefaults.buttonColors(containerColor = if (focus) HomeAccentGold else DetailsSurfaceReadable,
            contentColor = if (focus) BackgroundPrimary else TextPrimary)) {
        Text(label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
    }
}

@Composable
private fun GuideResumeButton(episode: String, isResuming: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = !isResuming,
        colors = ButtonDefaults.buttonColors(containerColor = DetailsAccentBlue, contentColor = Color(0xFF081222)),
        modifier = Modifier.testTag("series-guide-resume"),
    ) {
        Text(if (isResuming) "Загружаем серию…" else "Продолжить $episode", fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun GuideTrailerButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = DetailsSurfaceSoft, contentColor = TextPrimary),
        modifier = Modifier.testTag("series-guide-trailer"),
    ) { Text(label) }
}

@Composable
private fun GuideHeroSection(
    title: String,
    posterUrl: String?,
    seasons: List<SeriesGuideSeason>,
    seriesUrl: String,
) {
    val density = LocalDensity.current
    val posterWidthPx = with(density) { 104.dp.toPx().roundToInt().coerceAtLeast(1) }
    val posterHeightPx = with(density) { 150.dp.toPx().roundToInt().coerceAtLeast(1) }
    val episodesCount = remember(seasons) { seasons.sumOf { it.episodes.size } }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(width = 104.dp, height = 150.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF3F586E), Color(0xFF172734), Color(0xFF0A131B)),
                    ),
                    RoundedCornerShape(18.dp),
                )
                .border(1.dp, DetailsBorderDefault.copy(alpha = 0.72f), RoundedCornerShape(18.dp)),
        ) {
            DetailPosterImage(
                url = posterUrl,
                widthPx = posterWidthPx,
                heightPx = posterHeightPx,
                contentDescription = title,
                preferSeriesPortrait = true,
                detailsUrl = seriesUrl,
                modifier = Modifier.fillMaxSize(),
                alpha = 0.94f,
            )
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                color = TextPrimary,
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 38.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GuideInfoChip("Гид по сериям")
                if (seasons.isNotEmpty()) {
                    GuideInfoChip("${seasons.size} сезонов")
                    GuideInfoChip("$episodesCount серий")
                }
            }
        }
    }
}

@Composable
private fun GuideInfoChip(text: String) {
    Box(
        modifier = Modifier
            .background(DetailsSurfaceSoft.copy(alpha = 0.72f), RoundedCornerShape(999.dp))
            .border(1.dp, DetailsBorderDefault.copy(alpha = 0.54f), RoundedCornerShape(999.dp))
            .padding(horizontal = 13.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = DetailsTextSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun GuideActionButton(
    label: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isPrimary: Boolean = false,
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.03f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "buttonScale",
    )

    val shape = RoundedCornerShape(22.dp)
    val background = when {
        isPrimary -> DetailsAccentGold
        isFocused -> DetailsSurfaceFocused
        else -> DetailsSurfaceSoft
    }
    val borderColor = when {
        isFocused -> FocusBorder
        isPrimary -> DetailsAccentGold
        else -> DetailsBorderDefault
    }
    val textColor = if (isPrimary) Color(0xFF0D1930) else TextPrimary
    val subtitleColor = if (isPrimary) Color(0xFF243B63) else DetailsTextMuted

    Button(
        onClick = onClick,
        shape = shape,
        colors = ButtonDefaults.buttonColors(containerColor = background),
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .border(1.5.dp, borderColor, shape)
            .onFocusChanged { isFocused = it.isFocused },
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                color = textColor,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = subtitle,
                color = subtitleColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.6.sp,
            )
        }
    }
}

@Composable
private fun guideBackgroundBrush(): Brush {
    return Brush.verticalGradient(
        0f to DetailsBackgroundTop,
        0.35f to DetailsBackgroundMid,
        1f to BackgroundPrimary,
    )
}
