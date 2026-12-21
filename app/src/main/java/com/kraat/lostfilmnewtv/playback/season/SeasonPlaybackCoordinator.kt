package com.kraat.lostfilmnewtv.playback.season

import android.content.Context
import com.kraat.lostfilmnewtv.SERIES_ONLY
import com.kraat.lostfilmnewtv.data.network.TmdbImageInterceptor
import com.kraat.lostfilmnewtv.data.model.ReleaseDetails
import com.kraat.lostfilmnewtv.data.model.SeriesGuideSeason
import com.kraat.lostfilmnewtv.data.model.SeriesGuideEpisode
import com.kraat.lostfilmnewtv.data.auth.EncryptedSessionStore
import com.kraat.lostfilmnewtv.playback.history.watchOwner
import com.kraat.lostfilmnewtv.playback.history.ContinueWatchingResult
import com.kraat.lostfilmnewtv.playback.history.nextInSequence
import com.kraat.lostfilmnewtv.playback.history.prepareEpisodeResume
import com.kraat.lostfilmnewtv.platform.torrserve.TorrServeLinkBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.kraat.lostfilmnewtv.data.repository.LostFilmRepository
import com.kraat.lostfilmnewtv.data.repository.SeriesGuideResult
import com.kraat.lostfilmnewtv.platform.torrserve.TorrServeTorrentDownloader
import com.kraat.lostfilmnewtv.playback.PlaybackPreferencesStore
import com.kraat.lostfilmnewtv.playback.history.PlaybackHistoryEntry
import com.kraat.lostfilmnewtv.playback.history.nextUnwatchedEpisode
import com.kraat.lostfilmnewtv.ui.details.DetailsTorrentRowUiModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrl

// Only these messages can be shown on TV. Network exceptions may contain private URLs.
internal class EpisodePlaybackFailure(val displayText: String) : IOException(displayText)

internal fun torrServeFailure(code: Int, hasLogin: Boolean): EpisodePlaybackFailure =
    EpisodePlaybackFailure(when {
        code != 401 && code != 403 -> "TorrServe вернул ошибку HTTP $code"
        hasLogin -> "TorrServe отклонил логин или пароль. Проверьте их в настройках."
        else -> "Введите логин и пароль в разделе «Настройки → TorrServe»."
    })

data class SeasonMediaItem(
    val url: String,
    val title: String,
    val detailsUrl: String,
    val episodeId: String?,
    val episodeLabel: String = "",
)

data class SeasonPlaylist(
    val items: List<SeasonMediaItem>,
    val posterUrl: String = "",
    val seriesTitle: String = "",
    val watchOwner: String? = null,
)

internal fun SeriesGuideSeason.playbackEpisodes(): List<SeriesGuideEpisode> = episodes
    .filter { it.isAvailable && it.episodeNumber != 999 }
    .distinctBy { it.episodeNumber }
    .sortedBy { it.episodeNumber }

@Singleton
class SeasonPlaybackCoordinator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: LostFilmRepository,
    private val preferences: PlaybackPreferencesStore,
    private val downloader: TorrServeTorrentDownloader,
    private val client: OkHttpClient,
    private val sessions: EncryptedSessionStore,
    private val links: TorrServeLinkBuilder,
) {
    // Let the request finish even if the player Activity closes immediately after the mark.
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    internal fun syncWatched(url: String, episodeId: String, owner: String) {
        syncScope.launch {
            try {
                if (sessions.read()?.watchOwner() == owner && !sessions.isExpired()) {
                    repository.setEpisodeWatched(url, episodeId, true)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                android.util.Log.w("Playback", "Could not sync watched state")
            }
        }
    }

    suspend fun prepareEpisode(
        details: ReleaseDetails,
        torrent: DetailsTorrentRowUiModel,
    ): SeasonPlaylist = withContext(Dispatchers.IO) {
        val owner = sessions.read()?.watchOwner()
        val item = prepareItem(
            details = details,
            torrent = torrent,
            title = details.titleRu,
            poster = details.posterUrl,
            baseUrl = preferences.readTorrServeBaseUrl().trimEnd('/'),
            headers = preferences.torrServeHeaders(),
        )
        SeasonPlaylist(listOf(item), posterUrl = details.posterUrl, seriesTitle = details.titleRu, watchOwner = owner)
    }

    suspend fun prepareNextEpisode(
        previousDetailsUrl: String,
        history: List<PlaybackHistoryEntry>,
    ): SeasonPlaylist? = withContext(Dispatchers.IO) {
        val next = if (SERIES_ONLY) {
            repository.observeSeriesGuide(previousDetailsUrl).nextInSequence(previousDetailsUrl)
        } else {
            val guide = when (val result = repository.loadSeriesGuide(previousDetailsUrl)) {
                is SeriesGuideResult.Success -> result.guide
                is SeriesGuideResult.Error -> throw IOException("Не удалось загрузить список серий")
            }
            guide.nextUnwatchedEpisode(previousDetailsUrl, history)
        } ?: return@withContext null
        val entry = PlaybackHistoryEntry(detailsUrl = next.detailsUrl, title = "", startedAt = 0)
        when (val result = repository.prepareEpisodeResume(entry, preferences, links::supportsSource)) {
            is ContinueWatchingResult.Ready -> prepareEpisode(result.details, result.torrent)
            is ContinueWatchingResult.Unavailable -> throw EpisodePlaybackFailure(result.message)
        }
    }

    private suspend fun prepareItem(
        details: ReleaseDetails,
        torrent: DetailsTorrentRowUiModel,
        title: String,
        poster: String,
        baseUrl: String,
        headers: Map<String, String>,
    ): SeasonMediaItem {
        val seasonNumber = (details.seasonNumber ?: 0).toString().padStart(2, '0')
        val episodeNumber = (details.episodeNumber ?: 0).toString().padStart(2, '0')
        val episodeLabel = "S${seasonNumber}E$episodeNumber"
        val episodeTitle = "$title · $episodeLabel · ${torrent.label}"
        val artwork = TmdbImageInterceptor.directImageUrl(poster)
        val directUpload = SERIES_ONLY && (torrent.url.startsWith("http://", true) ||
            torrent.url.startsWith("https://", true))
        val prepared = if (directUpload) torrent.url else downloader.prepare(context, torrent.url)
            ?: throw IOException("Не удалось скачать торрент")
        val upload = directUpload || prepared.startsWith("content://")
        val body = if (upload) {
            val bytes = try {
                if (directUpload) downloader.downloadBytes(prepared) else
                    context.contentResolver.openInputStream(android.net.Uri.parse(prepared))?.use { it.readBytes() }
                        ?: throw IOException("Не удалось прочитать торрент")
            } catch (_: IOException) {
                throw EpisodePlaybackFailure("Не удалось получить торрент выбранной серии с LostFilm.")
            }
            MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("file1", "episode.torrent", bytes.toRequestBody("application/x-bittorrent".toMediaType()))
                .addFormDataPart("title", episodeTitle).addFormDataPart("poster", artwork)
                .addFormDataPart("category", "tv").addFormDataPart("save", "true").build()
        } else {
            buildJsonObject {
                put("action", "add"); put("link", prepared); put("title", episodeTitle)
                put("poster", artwork); put("category", "tv"); put("save_to_db", true)
            }.toString().toRequestBody("application/json".toMediaType())
        }
        val endpoint = if (upload) "/torrent/upload" else "/torrents"
        val result = postTorrServe(baseUrl + endpoint, body, headers)
        val streamUrl = awaitTorrentStreamUrl(baseUrl, result, details.seasonNumber, details.episodeNumber) { hash ->
            val request = buildJsonObject {
                put("action", "get")
                put("hash", hash)
            }.toString().toRequestBody("application/json".toMediaType())
            postTorrServe("$baseUrl/torrents", request, headers)
        }
        return SeasonMediaItem(
            url = streamUrl, title = episodeTitle,
            detailsUrl = details.detailsUrl, episodeId = details.playEpisodeId,
            episodeLabel = episodeLabel,
        )
    }

    private fun postTorrServe(url: String, body: okhttp3.RequestBody, headers: Map<String, String>): String {
        val request = Request.Builder().url(url).post(body)
            .apply { headers.forEach { (key, value) -> header(key, value) } }.build()
        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw torrServeFailure(response.code, headers.containsKey("Authorization"))
                response.body?.string() ?: throw EpisodePlaybackFailure("TorrServe вернул пустой ответ")
            }
        } catch (failure: EpisodePlaybackFailure) {
            throw failure
        } catch (_: IOException) {
            throw EpisodePlaybackFailure("Нет связи с TorrServe. Проверьте адрес и порт в настройках.")
        }
    }
}

internal suspend fun awaitTorrentStreamUrl(
    baseUrl: String,
    response: String,
    season: Int? = null,
    episode: Int? = null,
    loadStatus: suspend (String) -> String,
): String {
    val initial = parseTorrentStatus(response)
    initial.streamUrl(baseUrl, season, episode)?.let { return it }
    val hash = initial.torrentHash()
    val waits = if (SERIES_ONLY) longArrayOf(100, 250, 450, 800, 1400) else longArrayOf(500, 1000, 1500)
    for (wait in waits) {
        delay(wait)
        parseTorrentStatus(loadStatus(hash)).streamUrl(baseUrl, season, episode)?.let { return it }
    }
    throw EpisodePlaybackFailure("TorrServe пока не вернул видеофайл. Повторите запуск.")
}

private fun parseTorrentStatus(response: String): JsonObject =
    when (val body = Json.parseToJsonElement(response)) {
        is JsonObject -> body
        is JsonArray -> body.singleOrNull() as? JsonObject
        else -> null
    } ?: throw IOException("TorrServe не вернул данные торрента")

private fun JsonObject.torrentHash(): String =
    this["hash"]?.jsonPrimitive?.content?.takeIf { it.matches(Regex("[a-fA-F0-9]{40}")) }
        ?: throw IOException("TorrServe не вернул хеш торрента")

private val episodeMarker = Regex("""(?i)(?:s(\d{1,3})[ ._-]*e|(?<!\d)(\d{1,2})x)(\d{1,3})(?!\d)""")

private val samplePath = Regex("""(?i)(?:^|[ ./_-])(?:sample|trailer)(?:[ ./_-]|$)""")
private val episodeOnly = Regex("""(?i)(?:^|[ ._-])(?:ep?|episode)[ ._-]*(\d{1,3})(?!\d)|^(\d{1,3})[ ._-]""")
private val seasonFolder = Regex("""(?i)(?:^|[/ ._-])(?:s|season)[ ._-]*(\d{1,3})(?:/|$)""")
private val videoExtensions = setOf("mkv", "mp4", "m4v", "avi", "ts", "webm", "mov")
private fun JsonObject.videoPath() = this["path"]?.jsonPrimitive?.content.orEmpty().replace('\\', '/')

private fun JsonObject.streamUrl(baseUrl: String, season: Int?, episode: Int?): String? {
    val hash = torrentHash()
    val videos = (this["file_stats"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().filter {
        val path = it.videoPath()
        path.substringAfterLast('.').lowercase() in videoExtensions && (!SERIES_ONLY || !samplePath.containsMatchIn(path))
    }
    if (videos.isEmpty()) return null
    val candidates = if (SERIES_ONLY && episode != null) {
        videos.filter { file ->
            val path = file.videoPath()
            val name = path.substringAfterLast('/')
            val marker = episodeMarker.find(name)
            val fileSeason = marker?.let { it.groupValues[1].ifEmpty { it.groupValues[2] }.toInt() }
                ?: seasonFolder.find(path.substringBeforeLast('/', ""))?.groupValues?.get(1)?.toInt()
            val fileEpisode = marker?.groupValues?.get(3)?.toInt()
                ?: episodeOnly.find(name)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] }.toInt() }
            (season == null || fileSeason == null || season == fileSeason) &&
                (episode == fileEpisode || (fileEpisode == null && videos.size == 1))
        }
    } else {
        val numbered = videos.mapNotNull { file ->
            val match = episodeMarker.find(file.videoPath().substringAfterLast('/')) ?: return@mapNotNull null
            val seasonNo = match.groupValues[1].ifEmpty { match.groupValues[2] }.toInt()
            file to (seasonNo to match.groupValues[3].toInt())
        }
        if (season != null && episode != null && numbered.isNotEmpty()) {
            numbered.filter { it.second == (season to episode) }.map { it.first }
        } else videos
    }
    val video = if (SERIES_ONLY) {
        candidates.singleOrNull() ?: throw EpisodePlaybackFailure("В раздаче не удалось определить файл выбранной серии.")
    } else candidates.maxByOrNull { it["length"]?.jsonPrimitive?.longOrNull ?: 0L } ?: return null
    val id = video["id"]?.jsonPrimitive?.intOrNull ?: throw IOException("TorrServe не вернул номер файла")
    val name = video.videoPath().substringAfterLast('/')
    return baseUrl.toHttpUrl().newBuilder().addPathSegment("stream").addPathSegment(name)
        .addQueryParameter("link", hash).addQueryParameter("index", id.toString())
        .addQueryParameter("play", "").build().toString()
}
