package com.kraat.lostfilmnewtv.playback

import com.kraat.lostfilmnewtv.data.repository.LostFilmRepository
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class CardPlaybackPrefetch(
    private val scope: CoroutineScope,
    private val repository: LostFilmRepository,
    private val dispatcher: CoroutineDispatcher,
) {
    private var selectedUrl: String? = null
    private var job: Job? = null

    fun select(url: String?) {
        if (url == selectedUrl) return
        selectedUrl = url
        job?.cancel()
        job = url?.let { target ->
            scope.launch(dispatcher) {
                delay(300)
                try {
                    repository.prefetchCardPlayback(target)
                } catch (_: IOException) {
                    // The details screen retries on open and reports network problems there.
                }
            }
        }
    }
}
