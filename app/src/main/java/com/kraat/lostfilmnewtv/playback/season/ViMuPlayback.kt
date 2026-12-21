package com.kraat.lostfilmnewtv.playback.season

import androidx.core.net.toUri
import android.app.Activity
import android.content.Intent
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal object ViMuPlayback {
    val packages = listOf("net.gtvbox.videoplayer", "net.gtvbox.vimuhd")
    private const val RESULT_ENDED = 2
    private const val RESULT_STARTED = 3
    private const val RESULT_FAILED = 4
    private const val END_POSITION_TOLERANCE_MS = 2_000
    private val resultActions = packages.mapTo(mutableSetOf()) { "$it.result" }

    fun intent(url: String, title: String, playerPackage: String): Intent? {
        val source = url.toHttpUrlOrNull() ?: return null
        if (source.username.isNotEmpty() || source.password.isNotEmpty()) return null
        // Keep the same stream identifier TorrServe hands to ViMu, including the bare play flag.
        val playbackUrl = source.newBuilder().removeAllQueryParameters("play")
            .addQueryParameter("play", null).build()
        return Intent(Intent.ACTION_VIEW).apply {
            setPackage(playerPackage)
            setDataAndType(playbackUrl.toString().toUri(), "video/*")
            putExtra("forcename", title)
            putExtra("forcedirect", true)
            putExtra("forceresume", true)
        }
    }

    sealed interface Result {
        data object Completed : Result
        data object Failed : Result
        data class Interrupted(val positionMs: Long? = null) : Result
    }

    // A cached TV process can miss the audio callbacks. Neither a seek alone nor
    // leaving ViMu open on the resume prompt is sufficient evidence of a minute.
    fun confirmsMinuteOnReturn(elapsedMs: Long, priorMs: Long, positionMs: Long): Boolean =
        elapsedMs >= EpisodeWatchClock.THRESHOLD_MS &&
            positionMs - priorMs.coerceAtLeast(0L) >= EpisodeWatchClock.THRESHOLD_MS

    fun playbackResult(resultCode: Int, data: Intent?): Result {
        if (data?.action != null && data.action !in resultActions) return Result.Interrupted()
        if (resultCode == Activity.RESULT_FIRST_USER) return Result.Completed
        if (resultCode == RESULT_FAILED) return Result.Failed
        if (resultCode !in setOf(Activity.RESULT_CANCELED, RESULT_ENDED, RESULT_STARTED)) {
            return Result.Interrupted()
        }

        val position = data?.getIntExtra("position", -1)?.takeIf { it >= 0 }
        val duration = data?.getIntExtra("duration", -1)?.takeIf { it > 0 }
        // Some ViMu versions use result 2 when the player closes; a reported early position still means Back.
        if (resultCode == RESULT_ENDED &&
            (position == null || duration == null || duration - position in 0..END_POSITION_TOLERANCE_MS)
        ) {
            return Result.Completed
        }
        if (position != null && duration != null && position == duration) return Result.Completed
        return Result.Interrupted(position?.takeIf { duration == null || it <= duration }?.toLong())
    }
}
