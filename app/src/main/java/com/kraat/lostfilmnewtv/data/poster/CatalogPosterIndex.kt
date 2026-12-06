package com.kraat.lostfilmnewtv.data.poster

import android.content.Context
import android.util.Log
import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import com.kraat.lostfilmnewtv.data.model.ReleaseSummary
import com.kraat.lostfilmnewtv.data.model.TmdbImageUrls
import com.kraat.lostfilmnewtv.data.network.TmdbImageInterceptor.Companion.TMDB_DIRECT_IMAGE_PREFIX
import com.kraat.lostfilmnewtv.data.parser.resolveUrl
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val seriesEpisodePath = Regex("""^(/series/[^/]+)/(?:season_\d+|additional)(?:/.*)?$""")

internal fun String.isOfficialAppleTvArtwork(): Boolean = toHttpUrlOrNull()?.let {
    it.isHttps && it.host == "is1-ssl.mzstatic.com" && it.encodedPath.startsWith("/image/thumb/")
} == true

internal fun catalogArtworkUrl(detailsUrl: String, kind: ReleaseKind): String {
    if (kind != ReleaseKind.SERIES) return detailsUrl
    val url = detailsUrl.toHttpUrlOrNull() ?: return detailsUrl
    val seriesPath = seriesEpisodePath.matchEntire(url.encodedPath)?.groupValues?.get(1) ?: return detailsUrl
    return url.newBuilder().encodedPath(seriesPath).query(null).fragment(null).build().toString()
}

@Singleton
class CatalogPosterIndex internal constructor(read: () -> String) {
    @Inject
    constructor(@ApplicationContext context: Context) : this({
        context.assets.open(FILE_NAME).bufferedReader().use { it.readText() }
    })

    private val snapshot by lazy {
        try {
            Json.decodeFromString<Snapshot>(read())
        } catch (error: Exception) {
            Log.w("CatalogPosterIndex", "Unable to load bundled poster index", error)
            Snapshot()
        }
    }

    internal fun entry(detailsUrl: String, year: Int?): Entry? {
        val path = key(detailsUrl) ?: return null
        return snapshot.entries[path]?.takeIf {
            it.tmdbId > 0 && IMAGE_PATH.matches(it.posterPath) &&
                (year == null || it.year == null || it.year == year)
        }
    }

    internal fun releaseEntry(detailsUrl: String, kind: ReleaseKind, year: Int?): Entry? {
        val catalogUrl = catalogArtworkUrl(detailsUrl, kind)
        // The episode's release year can differ from the series premiere year.
        return entry(catalogUrl, year.takeIf { catalogUrl == detailsUrl })
    }

    internal fun firstPage(kind: ReleaseKind, now: Long): List<ReleaseSummary> {
        if (now - snapshot.generatedAt !in 0..SNAPSHOT_MAX_AGE_MS) return emptyList()
        val cards = if (kind == ReleaseKind.MOVIE) snapshot.movies else snapshot.series
        return cards.mapIndexedNotNull { position, card ->
            val url = resolveUrl(card.path)
            val artwork = entry(url, card.year)?.artwork()
            if (key(url) == null) return@mapIndexedNotNull null
            ReleaseSummary(
                id = url,
                kind = kind,
                titleRu = card.title,
                episodeTitleRu = card.originalTitle,
                seasonNumber = null,
                episodeNumber = null,
                releaseDateRu = card.releaseDate,
                posterUrl = artwork?.posterUrl.orEmpty(),
                detailsUrl = url,
                pageNumber = 1,
                positionInPage = position,
                fetchedAt = snapshot.generatedAt,
                availabilityLabel = card.availability,
                originalReleaseYear = card.year,
                backdropUrl = artwork?.backdropUrl,
                tmdbRating = artwork?.rating,
            )
        }
    }

    @Serializable
    internal data class Snapshot(
        val entries: Map<String, Entry> = emptyMap(),
        val generatedAt: Long = 0,
        val movies: List<Card> = emptyList(),
        val series: List<Card> = emptyList(),
    )

    @Serializable
    internal data class Card(
        val path: String,
        val title: String,
        val originalTitle: String? = null,
        val releaseDate: String = "",
        val availability: String? = null,
        val year: Int? = null,
    )

    @Serializable
    internal data class Entry(
        val tmdbId: Int,
        val posterPath: String,
        val backdropPath: String? = null,
        val rating: String? = null,
        val year: Int? = null,
        val alternatePortraitUrl: String? = null,
    ) {
        fun alternatePortrait(): String? = alternatePortraitUrl?.takeIf(String::isOfficialAppleTvArtwork)

        fun tmdbPosterUrl() = "${TMDB_DIRECT_IMAGE_PREFIX}w780$posterPath"

        fun artwork() = TmdbImageUrls(
            posterUrl = alternatePortrait() ?: tmdbPosterUrl(),
            backdropUrl = backdropPath?.takeIf(IMAGE_PATH::matches)
                ?.let { "${TMDB_DIRECT_IMAGE_PREFIX}w1280$it" }.orEmpty(),
            rating = rating,
        )
    }

    companion object {
        internal const val FILE_NAME = "catalog-posters.json"
        private const val SNAPSHOT_MAX_AGE_MS = 14L * 24 * 60 * 60 * 1000
        private val CATALOG_PATH = Regex("/(?:movies|series)/[^/]+")
        internal val IMAGE_PATH = Regex("/[A-Za-z0-9_.-]+\\.(?:jpg|png|webp)")

        internal fun key(detailsUrl: String): String? =
            detailsUrl.toHttpUrlOrNull()?.encodedPath?.trimEnd('/')?.takeIf(CATALOG_PATH::matches)
    }
}
