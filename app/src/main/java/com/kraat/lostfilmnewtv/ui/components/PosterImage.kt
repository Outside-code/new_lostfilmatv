package com.kraat.lostfilmnewtv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.kraat.lostfilmnewtv.data.network.TmdbImageInterceptor
import com.kraat.lostfilmnewtv.data.network.LOSTFILM_SERIES_PORTRAIT
import com.kraat.lostfilmnewtv.data.network.artworkDetailsUrl
import com.kraat.lostfilmnewtv.data.network.hasPosterAspectRatio
import com.kraat.lostfilmnewtv.data.network.portraitRequest
import com.kraat.lostfilmnewtv.data.parser.lostFilmArtworkUrl
import com.kraat.lostfilmnewtv.R
import com.kraat.lostfilmnewtv.ui.theme.TextPrimary
import com.kraat.lostfilmnewtv.ui.theme.HomePanelBorder
import kotlinx.coroutines.delay

private const val PREVIEW_HEAD_START_MS = 450L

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
    preview: ImageRequest? = null,
) {
    val context = LocalContext.current
    val effectiveModel = remember(context, model) {
        when (model) {
            is String -> model.takeIf(String::isNotBlank)?.let {
                ImageRequest.Builder(context).data(it).portraitRequest().build()
            }
            is ImageRequest -> {
                if ((model.data as? String)?.isBlank() == true) null
                else model.newBuilder().portraitRequest().build()
            }
            else -> model
        }
    }

    var state by remember(effectiveModel, allowSquare) {
        mutableStateOf(if (effectiveModel == null) PosterState.UNAVAILABLE else PosterState.LOADING)
    }
    var canStartFullImage by remember(preview) { mutableStateOf(preview == null) }
    LaunchedEffect(preview) {
        if (preview != null) {
            delay(PREVIEW_HEAD_START_MS)
            canStartFullImage = true
        }
    }
    val posterOnly: (AsyncImagePainter.State) -> AsyncImagePainter.State = remember(allowSquare) {
        { state ->
            when (state) {
                is AsyncImagePainter.State.Success -> {
                    if (state.result.image.hasPosterAspectRatio(allowSquare)) state else AsyncImagePainter.State.Empty
                }
                // Validate cached placeholders too, via the separate thumbnail request.
                is AsyncImagePainter.State.Loading -> state.copy(painter = null)
                else -> state
            }
        }
    }

    Box(modifier) {
        if (state != PosterState.READY) {
            if (state == PosterState.LOADING) PosterSkeleton(Modifier.fillMaxSize())
            PosterPlaceholder(Modifier.fillMaxSize(), placeholderTitle)
            val thumbnail = preview ?: cachedThumbnail
            if (thumbnail != null) {
                AsyncImage(
                    model = thumbnail,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = contentScale,
                    alpha = alpha,
                    transform = posterOnly,
                    onState = { result ->
                        if (result is AsyncImagePainter.State.Success || result is AsyncImagePainter.State.Error) {
                            canStartFullImage = true
                        }
                    },
                )
            }
        }
        if (effectiveModel != null && canStartFullImage) {
            key(effectiveModel, allowSquare) {
                AsyncImage(
                    model = effectiveModel,
                    contentDescription = contentDescription,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = contentScale,
                    alpha = alpha,
                    transform = posterOnly,
                    onState = {
                        state = when (it) {
                            is AsyncImagePainter.State.Success -> PosterState.READY
                            is AsyncImagePainter.State.Loading -> PosterState.LOADING
                            else -> PosterState.UNAVAILABLE
                        }
                    },
                )
            }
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
    detailsUrl: String? = null,
) {
    val posterUrl = url?.takeIf(String::isNotBlank) ?: detailsUrl
    val context = LocalContext.current
    val catalogRequestFactory = rememberPosterRequestFactory()
    val thumbnail = remember(posterUrl, catalogRequestFactory, preferSeriesPortrait, detailsUrl) {
        posterUrl?.takeIf(String::isNotBlank)?.let {
            catalogRequestFactory(PosterSource(it, preferSeriesPortrait, detailsUrl))
        }
    }
    val fullPoster = remember(context, posterUrl, widthPx, heightPx, thumbnail, preferSeriesPortrait, detailsUrl) {
        posterUrl?.takeIf(String::isNotBlank)?.let { source ->
            val catalogUrl = thumbnail?.data as? String ?: source
            val imageUrl = if (widthPx <= TmdbImageInterceptor.imageWidth(catalogUrl)) catalogUrl else source
            ImageRequest.Builder(context)
                .data(imageUrl)
                .size(widthPx, heightPx)
                .apply { extras.set(LOSTFILM_SERIES_PORTRAIT, preferSeriesPortrait) }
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

private enum class PosterState { LOADING, READY, UNAVAILABLE }

@Composable
private fun PosterSkeleton(modifier: Modifier) {
    Box(modifier.testTag("poster-loading")) {
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
                .fillMaxWidth(0.7f)
                .height(5.dp)
                .background(HomePanelBorder, RoundedCornerShape(3.dp)),
        )
    }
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
