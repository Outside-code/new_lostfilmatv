package com.kraat.lostfilmnewtv.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.allowRgb565
import coil3.request.crossfade
import coil3.size.Precision
import coil3.size.Scale
import com.kraat.lostfilmnewtv.data.network.TmdbImageInterceptor
import com.kraat.lostfilmnewtv.data.network.backdropRequest
import com.kraat.lostfilmnewtv.data.parser.lostFilmBackdropUrl
import com.kraat.lostfilmnewtv.ui.theme.BackgroundPrimary

private val tmdbBackdropSize = Regex("/t/p/(?:[wh][0-9]+|original)/")

internal fun backdropUrlForDisplay(url: String, width: Int, height: Int): String {
    lostFilmBackdropUrl(url)?.let { return it }
    if (!TmdbImageInterceptor.isTmdbArtworkUrl(url)) return url
    val size = if (width <= 1280 && height <= 720) "w1280" else "w1920"
    return url.replaceFirst(tmdbBackdropSize, "/t/p/$size/")
}

@Composable
internal fun rememberBackdropImageRequest(
    url: String?,
    crossfadeMillis: Int = 0,
    cacheInMemory: Boolean = true,
    fallbackUrl: String? = null,
): ImageRequest {
    val context = LocalContext.current
    val window = LocalWindowInfo.current.containerSize
    val view = LocalView.current
    val displayMode = remember(view, window) { view.display?.mode }
    // Cap backdrop decoding at Full HD, even on a 4K display.
    val width = maxOf(window.width, displayMode?.physicalWidth ?: 0)
        .coerceIn(1, 1920)
    val height = maxOf(window.height, displayMode?.physicalHeight ?: 0)
        .coerceIn(1, 1080)
    return remember(context, url, width, height, crossfadeMillis, cacheInMemory, fallbackUrl) {
        backdropImageRequest(context, url, width, height, crossfadeMillis, cacheInMemory, fallbackUrl)
    }
}

internal fun backdropImageRequest(
    context: android.content.Context,
    url: String?,
    width: Int,
    height: Int,
    crossfadeMillis: Int = 0,
    cacheInMemory: Boolean = true,
    fallbackUrl: String? = null,
): ImageRequest =
    ImageRequest.Builder(context)
        .data(url?.let { backdropUrlForDisplay(it, width, height) })
        .backdropRequest(fallbackUrl?.let { backdropUrlForDisplay(it, width, height) })
        // FIT caps both decoded dimensions even for wide episode stills. The view
        // still crops to fill its bounds at draw time.
        .size(width, height)
        .scale(Scale.FIT)
        .precision(Precision.EXACT)
        .allowRgb565(false)
        .memoryCachePolicy(if (cacheInMemory) CachePolicy.ENABLED else CachePolicy.READ_ONLY)
        .crossfade(crossfadeMillis)
        .build()

@Composable
internal fun TvBackdrop(
    url: String?,
    wideText: Boolean = false,
    crossfadeMillis: Int = 0,
    cacheInMemory: Boolean = true,
    fallbackUrl: String? = null,
    onSettled: (() -> Unit)? = null,
) {
    if (url.isNullOrBlank()) return
    val backgroundColor = BackgroundPrimary
    Box(Modifier.fillMaxSize()) {
        BackdropImage(
            request = rememberBackdropImageRequest(url, crossfadeMillis, cacheInMemory, fallbackUrl),
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxWidth(0.68f).fillMaxHeight(),
            onSettled = onSettled,
        )
        Box(Modifier.fillMaxSize().drawWithCache {
            val leftFade = if (wideText) {
                Brush.horizontalGradient(
                    0.32f to backgroundColor,
                    0.58f to backgroundColor.copy(alpha = 0.74f),
                    0.87f to backgroundColor.copy(alpha = 0.55f),
                    1f to backgroundColor.copy(alpha = 0.22f),
                )
            } else {
                Brush.horizontalGradient(
                    0.32f to backgroundColor,
                    0.45f to backgroundColor.copy(alpha = 0.70f),
                    0.61f to backgroundColor.copy(alpha = 0.18f),
                    0.77f to Color.Transparent,
                )
            }
            val bottomFade = Brush.verticalGradient(
                0.45f to Color.Transparent,
                0.76f to backgroundColor.copy(alpha = 0.62f),
                1f to backgroundColor,
            )
            onDrawBehind {
                drawRect(leftFade)
                drawRect(bottomFade)
            }
        })
    }
}

@Composable
internal fun BackdropImage(
    request: ImageRequest,
    modifier: Modifier = Modifier,
    onSettled: (() -> Unit)? = null,
) {
    var previous by remember { mutableStateOf<Painter?>(null) }
    AsyncImage(
        model = request,
        contentDescription = null,
        placeholder = previous,
        error = previous,
        contentScale = ContentScale.Crop,
        modifier = modifier,
        onSuccess = {
            previous = it.painter
            onSettled?.invoke()
        },
        onError = { onSettled?.invoke() },
    )
}
