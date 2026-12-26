package com.kraat.lostfilmnewtv.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import coil3.imageLoader
import coil3.request.ImageRequest
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Keep the next two items and one on the opposite edge. Never scan a whole season or day.
internal fun adjacentArtwork(first: Int, last: Int, count: Int, reverse: Boolean): List<Int> {
    if (first < 0 || last < first || last >= count) return emptyList()
    val next = if (reverse) listOf(first - 1, first - 2, last + 1)
        else listOf(last + 1, last + 2, first - 1)
    return next.filter { it in 0 until count }
}

@Composable
internal fun <T> PrefetchArtwork(
    state: LazyListState,
    items: List<T>,
    request: (T) -> ImageRequest?,
) {
    val loader = LocalContext.current.imageLoader
    val currentRequest by rememberUpdatedState(request)
    LaunchedEffect(state, items, loader) {
        val window = mutableMapOf<Int, Job>()
        delay(400) // Give the first visible batch time to start receiving the large episode frames.
        var previous = 0
        var reverse = false
        snapshotFlow {
            val visible = state.layoutInfo.visibleItemsInfo
            if (visible.isEmpty()) null else visible.first().index to visible.last().index
        }.collect { edges ->
            val (first, last) = edges ?: return@collect
            if (first != previous) reverse = first < previous
            previous = first
            val pending = adjacentArtwork(first, last, items.size, reverse)
            window.entries.removeAll { (index, job) ->
                // Keep the leader while Coil attaches the on-screen request to it.
                if (index in first..last || index in pending) false else {
                    job.cancel()
                    true
                }
            }
            for (index in pending) {
                if (index in window) continue
                val image = currentRequest(items[index]) ?: continue
                window[index] = launch { loader.execute(image) }
            }
        }
    }
}
