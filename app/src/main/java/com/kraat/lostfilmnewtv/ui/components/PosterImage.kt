package com.kraat.lostfilmnewtv.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.kraat.lostfilmnewtv.data.network.TmdbImageInterceptor
import com.kraat.lostfilmnewtv.data.network.LOSTFILM_SERIES_PORTRAIT
import com.kraat.lostfilmnewtv.data.network.artworkDetailsUrl
import com.kraat.lostfilmnewtv.data.parser.isLostFilmCatalogPreview
import com.kraat.lostfilmnewtv.data.parser.lostFilmArtworkUrl
import com.kraat.lostfilmnewtv.R
import com.kraat.lostfilmnewtv.ui.theme.TextPrimary

@Composable
fun PosterImage(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    alpha: Float = 1f,
    placeholderTitle: String? = null,
    cachedThumbnail: ImageRequest? = null,
    allowSquare: Boolean = false,
) {
    val effectiveModel = when (model) {
        is String -> model.takeIf { it.isNotBlank() }
        is ImageRequest -> {
            val data = model.data
            if (data is String && data.isBlank()) null else model
        }
        null -> null
        else -> model
    }

    var posterReady by remember(effectiveModel, allowSquare) { mutableStateOf(false) }
    val posterOnly: (AsyncImagePainter.State) -> AsyncImagePainter.State = remember(allowSquare) {
        { state ->
            when (state) {
                is AsyncImagePainter.State.Success -> {
                    val width = state.result.drawable.intrinsicWidth
                    val height = state.result.drawable.intrinsicHeight
                    val permitted = width > 0 && (width < height || allowSquare && width == height)
                    if (permitted) state else AsyncImagePainter.State.Empty
                }
                // Validate cached placeholders too, via the separate thumbnail request.
                is AsyncImagePainter.State.Loading -> AsyncImagePainter.State.Empty
                else -> state
            }
        }
    }

    Box(modifier) {
        if (!posterReady) {
            PosterPlaceholder(Modifier.fillMaxSize(), placeholderTitle)
            if (cachedThumbnail != null) {
                AsyncImage(
                    model = cachedThumbnail,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = contentScale,
                    alpha = alpha,
                    transform = posterOnly,
                )
            }
        }
        if (effectiveModel != null) {
            AsyncImage(
                model = effectiveModel,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = contentScale,
                alpha = alpha,
                transform = posterOnly,
                onState = { posterReady = it is AsyncImagePainter.State.Success },
            )
        }
    }
}

@Composable
internal fun DetailPosterImage(
    url: String?,
    widthPx: Int,
    heightPx: Int,
    contentDescription: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    alpha: Float = 1f,
    preferSeriesPortrait: Boolean = false,
    isMovie: Boolean = false,
    detailsUrl: String? = null,
) {
    val posterUrl = url.takeUnless { isMovie && isLostFilmCatalogPreview(it) }
    val context = LocalContext.current
    val catalogRequestFactory = rememberPosterRequestFactory()
    val thumbnail = remember(posterUrl, catalogRequestFactory, preferSeriesPortrait, detailsUrl) {
        posterUrl?.takeIf(String::isNotBlank)?.let {
            catalogRequestFactory(PosterSource(it, preferSeriesPortrait, detailsUrl))
        }
    }
    val fullPoster = remember(context, posterUrl, widthPx, heightPx, thumbnail, preferSeriesPortrait) {
        posterUrl?.takeIf(String::isNotBlank)?.let { source ->
            val catalogUrl = thumbnail?.data as? String ?: source
            val imageUrl = if (widthPx <= TmdbImageInterceptor.imageWidth(catalogUrl)) catalogUrl else source
            ImageRequest.Builder(context)
                .data(imageUrl)
                .size(widthPx, heightPx)
                .setParameter(LOSTFILM_SERIES_PORTRAIT, preferSeriesPortrait)
                .artworkDetailsUrl(detailsUrl)
                .build()
        }
    }
    val cachedThumbnail = remember(thumbnail, fullPoster) {
        thumbnail?.takeIf { it.data != fullPoster?.data || lostFilmArtworkUrl(posterUrl) != null }
            ?.newBuilder()
            ?.networkCachePolicy(CachePolicy.DISABLED)
            ?.build()
    }

    PosterImage(
        model = fullPoster,
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = contentScale,
        alpha = alpha,
        cachedThumbnail = cachedThumbnail,
    )
}

@Composable
private fun PosterPlaceholder(modifier: Modifier, title: String?) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        if (title == null) {
            Image(
                painter = painterResource(R.drawable.ic_lf_logo),
                contentDescription = null,
                modifier = Modifier.size(48.dp).alpha(0.3f),
            )
        } else {
            Text(
                text = title,
                modifier = Modifier.align(Alignment.BottomCenter).padding(10.dp).clearAndSetSemantics { },
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
