package com.kraat.lostfilmnewtv.playback.season

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.kraat.lostfilmnewtv.data.repository.LostFilmRepository
import com.kraat.lostfilmnewtv.playback.PlaybackPreferencesStore
import com.kraat.lostfilmnewtv.playback.WatchedMarkingMode
import com.kraat.lostfilmnewtv.playback.history.PlaybackHistoryEntry
import com.kraat.lostfilmnewtv.playback.history.PlaybackHistoryStore
import com.kraat.lostfilmnewtv.ui.theme.ClassicPalette
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal fun canSendTorrServeHeaders(isTrailer: Boolean, baseUrl: String, urls: List<String>): Boolean {
    if (isTrailer || urls.isEmpty()) return false
    val server = baseUrl.toHttpUrlOrNull() ?: return false
    return urls.all { url ->
        val stream = url.toHttpUrlOrNull() ?: return@all false
        stream.scheme == server.scheme && stream.host == server.host && stream.port == server.port &&
            stream.encodedPath.startsWith(server.encodedPath.trimEnd('/') + "/stream/")
    }
}

@AndroidEntryPoint
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class SeasonPlayerActivity : ComponentActivity() {
    @Inject lateinit var repository: LostFilmRepository
    @Inject lateinit var preferences: PlaybackPreferencesStore
    @Inject lateinit var history: PlaybackHistoryStore
    @Inject lateinit var playback: SeasonPlaybackCoordinator
    private lateinit var view: PlayerView
    private lateinit var caption: TextView
    private var player: ExoPlayer? = null
    private var index = 0
    private var position = 0L
    private var resumePlayback = true
    private var resolution = ""
    private val completed = mutableSetOf<Int>()
    private var lastPlayingIndex: Int? = null
    private var autoAdvanceJob: Job? = null
    private val autoAdvance by lazy { intent.getBooleanExtra("autoAdvance", false) }
    private val urls by lazy { intent.getStringArrayListExtra("urls").orEmpty() }
    private val titles by lazy { intent.getStringArrayListExtra("titles").orEmpty() }
    private val episodeLabels by lazy { intent.getStringArrayListExtra("episodeLabels").orEmpty() }
    private val seriesTitle by lazy { intent.getStringExtra("seriesTitle").orEmpty() }
    private val detailsUrls by lazy { intent.getStringArrayListExtra("detailsUrls").orEmpty() }
    private val episodeIds by lazy { intent.getStringArrayListExtra("episodeIds").orEmpty() }

    private val isTrailer by lazy { intent.getBooleanExtra("isTrailer", false) }
    private var waitingForViMu = false
    private var attemptedViMu = false
    private val viMuLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        when (val outcome = ViMuPlayback.playbackResult(result.resultCode, result.data)) {
            ViMuPlayback.Result.Completed -> onViMuEpisodeCompleted()
            ViMuPlayback.Result.Failed -> {
                waitingForViMu = false
                lastPlayingIndex = null
                startBuiltInPlayer()
            }
            is ViMuPlayback.Result.Interrupted -> {
                val url = detailsUrls.getOrNull(index)
                if (url != null && outcome.positionMs != null) history.savePosition(url, outcome.positionMs)
                finish()
            }
        }
    }

    private fun onViMuEpisodeCompleted() {
        markCompleted(index)
        when {
            index < urls.lastIndex -> {
                index++
                position = 0L
                waitingForViMu = false
                if (!launchViMu()) startBuiltInPlayer()
            }
            autoAdvance -> playNextEpisode(index)
            else -> finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (urls.isEmpty()) { finish(); return }
        index = savedInstanceState?.getInt("index") ?: 0
        waitingForViMu = savedInstanceState?.getBoolean("waitingForViMu") ?: false
        attemptedViMu = savedInstanceState?.getBoolean("attemptedViMu") ?: false
        position = savedInstanceState?.getLong("position") ?: intent.getLongExtra("startPositionMs", 0L)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        view = PlayerView(this).apply {
            tag = "season-player"
            useController = true
            setShowNextButton(true)
            setShowPreviousButton(true)
            setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
        }
        root.addView(view, FrameLayout.LayoutParams(-1, -1))
        caption = TextView(this).apply {
            setTextColor(ClassicPalette.text.toArgb())
            textSize = 18f
            setShadowLayer(6f, 0f, 2f, Color.BLACK)
            setPadding(32, 20, 32, 20)
            setBackgroundColor(ClassicPalette.background.copy(alpha = 0.86f).toArgb())
        }
        root.addView(caption, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        view.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { caption.visibility = it })
        setContentView(root)
        view.requestFocus()
    }

    override fun onStart() {
        super.onStart()
        if (urls.isEmpty() || isFinishing || waitingForViMu) return
        if (!isTrailer && !attemptedViMu && launchViMu()) return
        startBuiltInPlayer()
    }

    private fun launchViMu(): Boolean {
        attemptedViMu = true
        val streamUrl = urls.getOrNull(index) ?: return false
        for (playerPackage in ViMuPlayback.packages) {
            val playerIntent = ViMuPlayback.intent(streamUrl, titles.getOrNull(index).orEmpty(), playerPackage) ?: return false
            if (playerIntent.resolveActivity(packageManager) == null) continue
            try {
                viMuLauncher.launch(playerIntent)
            } catch (_: ActivityNotFoundException) {
                continue
            }
            waitingForViMu = true
            recordPlayingEpisode(index, positionMs = null)
            return true
        }
        return false
    }

    private fun startBuiltInPlayer() {
        if (player != null || urls.isEmpty() || isFinishing) return
        val http = androidx.media3.datasource.DefaultHttpDataSource.Factory()
        if (canSendTorrServeHeaders(isTrailer, preferences.readTorrServeBaseUrl(), urls)) {
            http.setDefaultRequestProperties(preferences.torrServeHeaders())
        }
        val sources = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
            androidx.media3.datasource.DefaultDataSource.Factory(this, http),
        )
        val current = ExoPlayer.Builder(this).setMediaSourceFactory(sources).build()
        player = current
        view.player = current
        current.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                resolution = ""
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) markCompleted(current.currentMediaItemIndex - 1)
                updateCaption()
            }
            override fun onEvents(player: Player, events: Player.Events) {
                if (player.isPlaying) recordPlayingEpisode(player.currentMediaItemIndex, player.currentPosition)
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (oldPosition.mediaItemIndex != newPosition.mediaItemIndex &&
                    reason != Player.DISCONTINUITY_REASON_AUTO_TRANSITION &&
                    lastPlayingIndex == oldPosition.mediaItemIndex
                ) {
                    detailsUrls.getOrNull(oldPosition.mediaItemIndex)?.let { url ->
                        history.savePosition(url, oldPosition.positionMs)
                    }
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                resolution = "${videoSize.width}×${videoSize.height}"
                updateCaption()
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState != Player.STATE_ENDED || lastPlayingIndex != current.currentMediaItemIndex) return
                markCompleted(current.currentMediaItemIndex)
                if (autoAdvance) playNextEpisode(current.currentMediaItemIndex)
            }
            override fun onPlayerError(error: PlaybackException) {
                android.app.AlertDialog.Builder(this@SeasonPlayerActivity)
                    .setPositiveButton("Повторить") { _, _ -> current.prepare(); current.play() }
                    .apply {
                        if (isTrailer) {
                            setTitle("Не удалось воспроизвести трейлер")
                            setMessage("Проверьте подключение к интернету и попробуйте ещё раз.")
                        } else {
                            setTitle("Не удалось воспроизвести серию")
                            setMessage("Проверьте подключение к TorrServe. Можно повторить загрузку или перейти к следующей серии.")
                            setNeutralButton("Следующая серия") { _, _ ->
                                if (current.hasNextMediaItem()) {
                                    current.seekToNextMediaItem()
                                    current.prepare()
                                    current.play()
                                }
                            }
                        }
                    }
                    .setNegativeButton("Закрыть") { _, _ -> finish() }.show()
            }
        })
        current.setMediaItems(urls.mapIndexed { i, url ->
            MediaItem.Builder().setUri(url).setMediaId(detailsUrls.getOrElse(i) { i.toString() })
                .setMediaMetadata(MediaMetadata.Builder().setTitle(titles.getOrElse(i) { "Серия ${i + 1}" }).build()).build()
        }, index.coerceIn(urls.indices), position)
        current.repeatMode = Player.REPEAT_MODE_OFF
        current.shuffleModeEnabled = false
        current.prepare()
        current.playWhenReady = resumePlayback
        updateCaption()
    }

    private fun updateCaption() {
        val i = player?.currentMediaItemIndex ?: index
        caption.text = listOfNotNull(
            "${i + 1}/${urls.size} · ${titles.getOrElse(i) { "Серия ${i + 1}" }}",
            resolution.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
    }

    private fun recordPlayingEpisode(index: Int, positionMs: Long?) {
        if (lastPlayingIndex == index) return
        val url = detailsUrls.getOrNull(index)?.takeIf { it.isNotBlank() } ?: return
        val title = seriesTitle.ifBlank { titles.getOrNull(index).orEmpty() }
        lastPlayingIndex = index
        history.recordLaunch(PlaybackHistoryEntry(
            detailsUrl = url,
            title = title,
            subtitle = episodeLabels.getOrNull(index).orEmpty(),
            posterUrl = intent.getStringExtra("posterUrl").orEmpty(),
            startedAt = System.currentTimeMillis(),
            positionMs = positionMs?.coerceAtLeast(0L),
        ))
    }

    private fun markCompleted(i: Int) {
        detailsUrls.getOrNull(i)?.let(history::markCompleted)
        if (i !in urls.indices || !completed.add(i) || preferences.readWatchedMarkingMode() != WatchedMarkingMode.AUTO) return
        val id = episodeIds.getOrNull(i)?.takeIf { it.isNotBlank() } ?: return
        val url = detailsUrls.getOrNull(i)?.takeIf { it.isNotBlank() } ?: return
        lifecycleScope.launch(Dispatchers.IO) { runCatching { repository.setEpisodeWatched(url, id, true) } }
    }

    private fun playNextEpisode(index: Int) {
        val url = detailsUrls.getOrNull(index) ?: return
        if (autoAdvanceJob?.isActive == true) return
        Toast.makeText(this, "Загружаем следующую серию…", Toast.LENGTH_SHORT).show()
        autoAdvanceJob = lifecycleScope.launch {
            try {
                val next = playback.prepareNextEpisode(url, history.entries.value)
                if (next == null) {
                    Toast.makeText(this@SeasonPlayerActivity, "Следующей доступной серии пока нет", Toast.LENGTH_LONG).show()
                    if (waitingForViMu) finish()
                    return@launch
                }
                startActivity(createIntent(this@SeasonPlayerActivity, next, autoAdvance = true))
                finish()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                Toast.makeText(this@SeasonPlayerActivity, "Не удалось запустить следующую серию", Toast.LENGTH_LONG).show()
                if (waitingForViMu) finish()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("index", player?.currentMediaItemIndex ?: index)
        outState.putLong("position", player?.currentPosition ?: position)
        outState.putBoolean("waitingForViMu", waitingForViMu)
        outState.putBoolean("attemptedViMu", attemptedViMu)
        super.onSaveInstanceState(outState)
    }

    private fun saveInterruptedPosition(current: Player) {
        val playingIndex = current.currentMediaItemIndex
        if (lastPlayingIndex == playingIndex && current.playbackState != Player.STATE_ENDED) {
            detailsUrls.getOrNull(playingIndex)?.let { history.savePosition(it, current.currentPosition) }
        }
    }

    override fun onPause() {
        player?.let(::saveInterruptedPosition)
        super.onPause()
    }

    override fun onStop() {
        autoAdvanceJob?.cancel()
        player?.let { current ->
            index = current.currentMediaItemIndex
            position = current.currentPosition
            resumePlayback = current.playWhenReady
            saveInterruptedPosition(current)
            current.release()
        }
        player = null
        if (::view.isInitialized) view.player = null
        super.onStop()
    }

    companion object {
        fun createTrailerIntent(context: Context, url: String, seriesTitle: String): Intent =
            createIntent(
                context,
                SeasonPlaylist(
                    items = listOf(SeasonMediaItem(url, seriesTitle, detailsUrl = "", episodeId = null)),
                    seriesTitle = seriesTitle,
                ),
            ).putExtra("isTrailer", true)

        fun createIntent(
            context: Context,
            playlist: SeasonPlaylist,
            startPositionMs: Long = 0L,
            autoAdvance: Boolean = false,
        ): Intent = Intent(context, SeasonPlayerActivity::class.java).apply {
            putExtra("startPositionMs", startPositionMs.coerceAtLeast(0L))
            putExtra("autoAdvance", autoAdvance)
            putStringArrayListExtra("urls", ArrayList(playlist.items.map { it.url }))
            putStringArrayListExtra("titles", ArrayList(playlist.items.map { it.title }))
            putStringArrayListExtra("episodeLabels", ArrayList(playlist.items.map { it.episodeLabel }))
            putExtra("seriesTitle", playlist.seriesTitle)
            putStringArrayListExtra("detailsUrls", ArrayList(playlist.items.map { it.detailsUrl }))
            putStringArrayListExtra("episodeIds", ArrayList(playlist.items.map { it.episodeId.orEmpty() }))
            putExtra("posterUrl", playlist.posterUrl)
        }
    }
}
