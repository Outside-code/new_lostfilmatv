package com.kraat.lostfilmnewtv.ui.components

import com.kraat.lostfilmnewtv.ui.theme.LocalAppearance
import com.kraat.lostfilmnewtv.ui.theme.LocalLostFilmPalette
import com.kraat.lostfilmnewtv.ui.theme.LostFilmAppearance
import com.kraat.lostfilmnewtv.data.network.portraitRequest
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import com.kraat.lostfilmnewtv.SERIES_ONLY
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Border
import android.content.Context
import coil3.imageLoader
import coil3.request.ImageRequest
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import coil3.size.Scale
import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import com.kraat.lostfilmnewtv.data.model.ReleaseSummary
import com.kraat.lostfilmnewtv.data.network.TmdbImageInterceptor
import com.kraat.lostfilmnewtv.data.network.LOSTFILM_COMPACT_ARTWORK
import com.kraat.lostfilmnewtv.data.network.LOSTFILM_SERIES_PORTRAIT
import com.kraat.lostfilmnewtv.data.network.PREFER_LOSTFILM_PORTRAIT
import com.kraat.lostfilmnewtv.data.network.RAIL_POSTER
import com.kraat.lostfilmnewtv.data.network.artworkDetailsUrl
import com.kraat.lostfilmnewtv.data.parser.lostFilmBackdropUrl
import com.kraat.lostfilmnewtv.data.parser.lostFilmPlaybackThumbnailUrl
import com.kraat.lostfilmnewtv.data.poster.catalogArtworkUrl
import com.kraat.lostfilmnewtv.ui.theme.FocusBackground
import com.kraat.lostfilmnewtv.ui.theme.FocusBorder
import com.kraat.lostfilmnewtv.ui.theme.BadgeSurface
import com.kraat.lostfilmnewtv.ui.theme.HomeAccentGoldGlow
import com.kraat.lostfilmnewtv.ui.theme.HomePanelBorder
import com.kraat.lostfilmnewtv.ui.theme.HomePanelSurface
import com.kraat.lostfilmnewtv.ui.theme.HomePanelSurfaceStrong
import kotlin.math.roundToInt

private const val HOME_POSTER_SCALE = 1.15f
internal val POSTER_CARD_WIDTH = 112.dp * HOME_POSTER_SCALE
internal val POSTER_CARD_HEIGHT = 172.dp * HOME_POSTER_SCALE
private const val POSTER_FOCUSED_SCALE = 1.04f

@Composable
fun PosterCard(
    item: ReleaseSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isFocused: Boolean = false,
    hasNewEpisode: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    carouselSelected: Boolean? = null,
    preferLostFilm: Boolean = false,
) {
    val palette = LocalLostFilmPalette.current
    val isClassic = LocalAppearance.current.value == LostFilmAppearance.CLASSIC
    val shape = RoundedCornerShape(palette.posterRadius)
    val overlayColor = if (isFocused) FocusBackground.copy(alpha = 0.82f) else HomePanelSurface.copy(alpha = 0.62f)
    val requestForPoster = rememberPosterRequestFactory()
    val source = remember(item.detailsUrl, item.kind, item.posterUrl, preferLostFilm) {
        item.posterSource(preferLostFilm)
    }
    val posterRequest = remember(source, requestForPoster) {
        source?.let(requestForPoster)
    }
    val context = LocalContext.current
    val previewRequest = remember(context, source) {
        source?.lostFilmPreviewRequest(context)
    }
    val carouselMotion = if (carouselSelected != null) {
        // Scale around the center without changing the slots used by D-pad focus search.
        val emphasis by animateFloatAsState(
            if (carouselSelected) 1f else 0f,
            animationSpec = if (SERIES_ONLY) tween(115) else androidx.compose.animation.core.spring(),
            label = "Carousel card focus",
        )
        Modifier.zIndex(if (carouselSelected) 1f else 0f)
            .graphicsLayer {
                scaleX = 0.82f + 0.18f * emphasis
                scaleY = scaleX
            }
            .drawWithContent {
                drawContent()
                if (emphasis < 1f) drawRect(Color.Black.copy(alpha = (1f - emphasis) * 0.22f))
            }
    } else {
        Modifier
    }

    Card(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier
            .then(carouselMotion)
            .size(width = POSTER_CARD_WIDTH, height = POSTER_CARD_HEIGHT)
            .semantics { contentDescription = item.titleRu },
        shape = CardDefaults.shape(shape),
        scale = CardDefaults.scale(focusedScale = if (carouselSelected == null) POSTER_FOCUSED_SCALE else 1f),
        border = CardDefaults.border(
            border = Border(
                border = BorderStroke(0.5.dp, HomePanelBorder.copy(alpha = 0.65f)),
                shape = shape
            ),
            focusedBorder = Border(
                border = BorderStroke(if (isClassic) 2.5.dp else 2.dp, FocusBorder),
                shape = shape
            )
        ),
        colors = CardDefaults.colors(
            containerColor = HomePanelSurfaceStrong,
            focusedContainerColor = HomePanelSurfaceStrong
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            PosterImage(
                model = posterRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                placeholderTitle = item.titleRu,
                thumbnailRequest = previewRequest,
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.42f to Color.Transparent,
                            1f to overlayColor,
                        ),
                    ),
            )

            if (isFocused) seasonEpisodeLabel(item)?.let { label ->
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .testTag("poster-meta:${item.detailsUrl}")
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                1f to overlayColor,
                            ),
                        )
                        .padding(horizontal = 13.dp, vertical = 12.dp),
                ) {
                    Text(
                        text = label,
                        color = Color.White,
                        fontSize = 13.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            PosterBadges(
                status = if (hasNewEpisode) "Новая серия" else item.availabilityLabel,
                isWatched = item.isWatched,
                isFocused = isFocused,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
    }
}

@Composable
private fun PosterBadges(
    status: String?,
    isWatched: Boolean,
    isFocused: Boolean,
    modifier: Modifier = Modifier,
) {
    if (status.isNullOrBlank() && !isWatched) return
    val appearance = LocalAppearance.current.value
    val palette = LocalLostFilmPalette.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.weight(1f).padding(start = 6.dp, top = 6.dp)) {
            if (!status.isNullOrBlank()) {
                Text(
                    text = status,
                    color = if (appearance == LostFilmAppearance.CLASSIC) HomeAccentGoldGlow else Color.White,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.background(BadgeSurface, RoundedCornerShape(if (appearance == LostFilmAppearance.RED_LABEL) 4.dp else 999.dp))
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                )
            }
        }
        if (isWatched) {
            val badgeColor = when {
                appearance != LostFilmAppearance.CLASSIC -> palette.watched
                isFocused -> HomeAccentGoldGlow
                else -> HomePanelSurfaceStrong
            }
            Text(
                text = "✓",
                color = when {
                    appearance != LostFilmAppearance.CLASSIC -> Color.White
                    isFocused -> Color(0xFF0D1930)
                    else -> HomeAccentGoldGlow
                },
                fontSize = 8.25.sp,
                lineHeight = 8.25.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .padding(top = 6.dp, end = 6.dp)
                    .background(badgeColor.copy(alpha = 0.86f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 4.5.dp, vertical = 2.25.dp),
            )
        }
    }
}

internal data class PosterSource(
    val url: String,
    val preferSeriesPortrait: Boolean,
    val detailsUrl: String? = null,
    val preferLostFilm: Boolean = false,
) {
    fun lostFilmPreviewRequest(context: android.content.Context): ImageRequest? {
        if (!preferSeriesPortrait) return null
        val thumbnail = lostFilmPlaybackThumbnailUrl(url) ?: return null
        return ImageRequest.Builder(context).data(thumbnail).size(120, 160).build()
    }
}

internal fun ReleaseSummary.posterSource(preferLostFilm: Boolean = false): PosterSource? {
    val catalogUrl = catalogArtworkUrl(detailsUrl, kind)
    val source = posterUrl.ifBlank { catalogUrl }.takeIf(String::isNotBlank) ?: return null
    return PosterSource(
        url = source,
        preferSeriesPortrait = kind == ReleaseKind.SERIES,
        detailsUrl = catalogUrl,
        preferLostFilm = preferLostFilm,
    )
}

@Composable
internal fun rememberPosterRequestFactory(): (PosterSource) -> ImageRequest {
    val context = LocalContext.current
    val density = LocalDensity.current
    val targetWidthPx = with(density) { (POSTER_CARD_WIDTH.toPx() * POSTER_FOCUSED_SCALE).roundToInt().coerceAtLeast(1) }
    val targetHeightPx = with(density) { (POSTER_CARD_HEIGHT.toPx() * POSTER_FOCUSED_SCALE).roundToInt().coerceAtLeast(1) }
    val windowWidthPx = LocalWindowInfo.current.containerSize.width
    val view = LocalView.current
    val outputWidthPx = remember(view, windowWidthPx) { view.display?.mode?.physicalWidth ?: 0 }
    val displayWidthPx = maxOf(windowWidthPx, outputWidthPx)

    return remember(context, targetWidthPx, targetHeightPx, displayWidthPx) {
        { poster: PosterSource -> poster.request(context, targetWidthPx, targetHeightPx, displayWidthPx) }
    }
}

private fun PosterSource.request(
    context: Context,
    targetWidthPx: Int,
    targetHeightPx: Int,
    displayWidthPx: Int,
): ImageRequest = ImageRequest.Builder(context)
    .data(TmdbImageInterceptor.thumbnailUrl(url, targetWidthPx, displayWidthPx))
    .size(targetWidthPx, targetHeightPx)
    .scale(Scale.FILL)
    .apply { extras.set(LOSTFILM_COMPACT_ARTWORK, !preferLostFilm && displayWidthPx <= 1920) }
    .apply { extras.set(LOSTFILM_SERIES_PORTRAIT, preferSeriesPortrait) }
    .apply {
        extras.set(PREFER_LOSTFILM_PORTRAIT, preferLostFilm)
        extras.set(RAIL_POSTER, true)
    }
    .artworkDetailsUrl(detailsUrl)
    .portraitRequest()
    .build()

// Begin decoding as soon as the first page arrives, before the first LazyRow layout.
// The same URL, dimensions and extras as PosterCard make these memory-cache hits.
@OptIn(coil3.annotation.ExperimentalCoilApi::class)
internal suspend fun warmFirstPosters(
    context: Context,
    items: List<ReleaseSummary>,
    startedAt: Long,
) = coroutineScope {
    val metrics = context.resources.displayMetrics
    val width = (POSTER_CARD_WIDTH.value * metrics.density * POSTER_FOCUSED_SCALE).roundToInt()
    val height = (POSTER_CARD_HEIGHT.value * metrics.density * POSTER_FOCUSED_SCALE).roundToInt()
    val loader = context.imageLoader
    val first = items.firstOrNull()
    val fallback = first?.posterUrl?.let(::lostFilmBackdropUrl)
    val backdrop = first?.backdropUrl?.takeIf(String::isNotBlank) ?: fallback
    if (backdrop != null) launch {
        val request = backdropImageRequest(
            context, backdrop, metrics.widthPixels.coerceIn(1, 1920), metrics.heightPixels.coerceIn(1, 1080),
            fallbackUrl = fallback,
        )
        // Decode just the first background. Home reads it from the same bounded memory
        // cache, but subsequent backgrounds are disk-only while moving through the rail.
        loader.execute(request)
    }
    items.take(6).forEach { item ->
        val poster = item.posterSource(preferLostFilm = true) ?: return@forEach
        // A live page has already spent part of the launch budget waiting for HTML.
        // Start its small cover immediately. Room and the bundled row use the final image.
        val preview = if (item.fetchedAt >= startedAt) poster.lostFilmPreviewRequest(context) else null
        launch { loader.execute(preview ?: poster.request(context, width, height, metrics.widthPixels)) }
    }
}

private fun seasonEpisodeLabel(item: ReleaseSummary): String? {
    if (item.kind != ReleaseKind.SERIES) return null
    val seasonNumber = item.seasonNumber ?: return null
    val episodeNumber = item.episodeNumber ?: return null
    return "Сезон $seasonNumber, серия $episodeNumber"
}
