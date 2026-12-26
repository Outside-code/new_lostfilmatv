package com.kraat.lostfilmnewtv.data.repository

import com.kraat.lostfilmnewtv.data.parser.LostFilmBaseUrl
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async

/** Only public HTML is speculative. Room and the UI still consume pages in order. */
class NewReleaseWindow internal constructor(private val scope: CoroutineScope) {
    private val pending = mutableMapOf<Int, Deferred<String?>>()
    private var mirror = LostFilmBaseUrl.selection
    private var lastKnownPage = 1
    private var lastPosition = -1
    private var depth = 0
    private var movingBack = false

    @Synchronized
    internal fun shortFirstPage() {
        // With only one row, start two more public lists alongside page two.
        if (lastPosition < 0) depth = 2
    }

    @Synchronized
    internal fun focus(position: Int) {
        if (position < 0) return
        if (position != lastPosition) movingBack = position < lastPosition
        depth = when {
            position < lastPosition -> 0
            position == lastPosition -> depth
            lastPosition < 0 -> maxOf(depth, 1)
            else -> 3
        }
        lastPosition = position
    }

    @Synchronized
    internal fun reset() {
        pending.values.forEach { it.cancel() }
        pending.clear()
        mirror = LostFilmBaseUrl.selection
        lastKnownPage = 1
        lastPosition = -1
        movingBack = false
        depth = 0
    }

    @Synchronized
    internal fun recordLimit(selection: LostFilmBaseUrl.Selection, highestPage: Int?) {
        if (selection !== LostFilmBaseUrl.selection) return
        if (mirror !== selection) reset()
        if (highestPage != null) lastKnownPage = highestPage
    }

    @Synchronized
    internal fun stillNeeded(selection: LostFilmBaseUrl.Selection): Boolean =
        selection === mirror && selection === LostFilmBaseUrl.selection && !movingBack

    @Synchronized
    internal fun take(page: Int): Deferred<String?>? {
        if (mirror !== LostFilmBaseUrl.selection) reset()
        pending.keys.filter { it < page }.forEach { pending.remove(it)?.cancel() }
        return pending.remove(page)
    }

    @Synchronized
    internal fun prepareAfter(
        page: Int,
        selection: LostFilmBaseUrl.Selection,
        load: suspend (Int) -> String?,
    ) {
        if (selection !== mirror || selection !== LostFilmBaseUrl.selection) return
        for (next in (page + 1)..minOf(page + depth, lastKnownPage)) {
            if (next in pending) continue
            pending[next] = scope.async(Dispatchers.IO) {
                if (selection !== LostFilmBaseUrl.selection) return@async null
                try {
                    load(next)
                } catch (_: IOException) {
                    // Only the foreground request can retry or switch mirrors.
                    null
                }
            }
        }
    }
}
