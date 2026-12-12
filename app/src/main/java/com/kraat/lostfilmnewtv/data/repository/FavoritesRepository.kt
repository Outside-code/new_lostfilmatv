package com.kraat.lostfilmnewtv.data.repository

import android.util.Log
import com.kraat.lostfilmnewtv.data.db.FavoriteReleaseCacheEntity
import com.kraat.lostfilmnewtv.data.db.FavoriteReleaseCacheMetadataEntity
import com.kraat.lostfilmnewtv.data.db.ReleaseDao
import com.kraat.lostfilmnewtv.data.model.FavoriteMetadata
import com.kraat.lostfilmnewtv.data.model.FavoriteMutationResult
import com.kraat.lostfilmnewtv.data.model.FavoriteReleasesResult
import com.kraat.lostfilmnewtv.data.model.FavoriteSeriesResult
import com.kraat.lostfilmnewtv.data.model.FavoriteToggleNetworkResult
import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import com.kraat.lostfilmnewtv.data.model.ReleaseSummary
import com.kraat.lostfilmnewtv.data.model.ReleaseDetails
import com.kraat.lostfilmnewtv.data.network.LostFilmConcurrencyLimits.FAVORITE_PUBLISH_CHECK_CONCURRENCY
import com.kraat.lostfilmnewtv.data.network.LostFilmConcurrencyLimits.FAVORITE_SERIES_LOAD_CONCURRENCY
import com.kraat.lostfilmnewtv.data.network.LostFilmHttpClient
import com.kraat.lostfilmnewtv.data.parser.BASE_URL
import com.kraat.lostfilmnewtv.data.parser.FavoriteSeriesRef
import com.kraat.lostfilmnewtv.data.parser.LostFilmDetailsParser
import com.kraat.lostfilmnewtv.data.parser.LostFilmFavoriteSeriesParser
import com.kraat.lostfilmnewtv.data.parser.LostFilmSeasonEpisodesParser
import com.kraat.lostfilmnewtv.data.parser.lostFilmBackdropUrl
import com.kraat.lostfilmnewtv.data.parser.resolveUrl
import com.kraat.lostfilmnewtv.data.parser.toEntity
import com.kraat.lostfilmnewtv.data.poster.CatalogPosterIndex
import com.kraat.lostfilmnewtv.data.poster.TmdbEnrichmentService
import com.kraat.lostfilmnewtv.data.poster.TmdbPosterEnricher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "FavoritesRepository"
private const val FAVORITE_RELEASES_PAGE_SIZE = 30
private const val FAVORITE_RELEASES_MAX_SEASONS_PER_SERIES = 1
private const val FAVORITE_RELEASES_CACHE_TTL_MS = 2 * 60 * 1000L
private const val FAVORITE_SERIES_CACHE_TTL_MS = 2 * 60 * 1000L
private const val FAVORITE_RELEASES_ROOM_FRESH_MS = 15 * 60 * 1000L
private val LOSTFILM_ZONE: ZoneId = ZoneId.of("Europe/Moscow")

interface FavoritesRepository {
    fun observeAccountChanges(): Flow<Unit> = emptyFlow()
    fun observeFavoriteReleases(pageNumber: Int = 1): Flow<FavoriteReleasesResult>
    suspend fun loadFavoriteSeries(): FavoriteSeriesResult
    fun observeFavoriteSeries(): Flow<FavoriteSeriesResult> = flow { emit(loadFavoriteSeries()) }
    suspend fun setFavorite(detailsUrl: String, targetFavorite: Boolean): FavoriteMutationResult
    suspend fun invalidateCache()
}

class FavoritesRepositoryImpl(
    private val httpClient: LostFilmHttpClient,
    private val releaseDao: ReleaseDao,
    private val tmdbEnrichmentService: TmdbEnrichmentService,
    private val hasAuthenticatedSession: suspend () -> Boolean,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val favoriteSeriesCache: FavoriteSeriesCache? = null,
    private val activeSessionKey: suspend () -> String? = { null },
    private val catalogPosterIndex: CatalogPosterIndex? = null,
    private val accountChanges: Flow<Unit> = emptyFlow(),
) : FavoritesRepository {
    override fun observeAccountChanges(): Flow<Unit> = accountChanges

    private val favoriteSeriesParser = LostFilmFavoriteSeriesParser()
    private val seasonEpisodesParser = LostFilmSeasonEpisodesParser()
    private val detailsParser = LostFilmDetailsParser()

    private val favoriteReleasesCacheMutex = Mutex()
    private var favoriteReleasesCache: FavoriteReleasesCache? = null

    private val favoriteSeriesMutex = Mutex()
    private var favoriteSeriesRevision = 0L

    private val favoriteSeriesRoute = "/my/type_1"
    private fun seriesFavoritePageRegex() = Regex("""${Regex.escape(BASE_URL)}/series/([^/]+)/season_\d+/episode_\d+/?""")
    private fun seriesRootUrlRegex() = Regex("""${Regex.escape(BASE_URL)}/series/([^/]+)(?:/.*)?/?""")
    private val favoriteReleaseDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")

    // Watched marks cache in memory to avoid repetitive AJAX network hits
    private val watchedMarksCache = ConcurrentHashMap<String, WatchedMarksCacheEntry>()

    private data class WatchedMarksCacheEntry(
        val sessionKey: String?,
        val watchedIds: Set<String>,
        val fetchedAt: Long,
    )

    private data class FavoriteReleasesCache(
        val sessionKey: String?,
        val allItems: List<ReleaseSummary>,
        val favoriteSeriesCount: Int,
        val fetchedAt: Long,
    )

    private suspend fun isCurrentAccount(sessionKey: String?): Boolean =
        hasAuthenticatedSession() && activeSessionKey() == sessionKey

    private data class FavoriteMetadataPage(
        val url: String,
        val html: String,
        val metadata: FavoriteMetadata,
    )

    private data class AllFavoriteReleasesFetch(
        val allItems: List<ReleaseSummary>,
        val favoriteSeriesCount: Int,
        // false, если часть сериалов не загрузилась: такой список нельзя считать свежим.
        val isComplete: Boolean = true,
    )

    override fun observeFavoriteReleases(pageNumber: Int): Flow<FavoriteReleasesResult> = channelFlow {
        val sessionKey = activeSessionKey()
        if (!hasAuthenticatedSession() || favoriteSeriesCache != null && sessionKey == null) {
            send(FavoriteReleasesResult.Unavailable("Войдите в LostFilm"))
            return@channelFlow
        }

        val normalizedPageNumber = pageNumber.coerceAtLeast(1)
        suspend fun accountChanged(): Boolean {
            if (isCurrentAccount(sessionKey)) return false
            send(FavoriteReleasesResult.Unavailable())
            return true
        }

        val pageOffset = (normalizedPageNumber - 1) * FAVORITE_RELEASES_PAGE_SIZE
        var cachedPage: FavoriteReleasesResult.Partial? = null
        try {
            val cached = favoriteReleasesCacheMutex.withLock {
                favoriteReleasesCache?.takeIf { it.sessionKey == sessionKey }
            }
            val canReuseInMemoryCache = normalizedPageNumber > 1 &&
                cached != null &&
                (clock() - cached.fetchedAt) < FAVORITE_RELEASES_CACHE_TTL_MS

            var fetchIsComplete = true
            val (allItems, favoriteSeriesCount) = if (canReuseInMemoryCache) {
                cached.allItems to cached.favoriteSeriesCount
            } else {
                val roomSnapshot = favoriteReleasesCacheMutex.withLock {
                    if (favoriteSeriesCache != null && favoriteSeriesCache.releaseOwner() != sessionKey) {
                        null
                    } else {
                        releaseDao.getFavoriteReleaseCacheMetadata()?.let { metadata ->
                            FavoriteReleasesCache(
                                sessionKey,
                                releaseDao.getFavoriteReleasesCache().map { it.toModel() },
                                metadata.favoriteSeriesCount,
                                metadata.fetchedAt,
                            )
                        }
                    }
                }
                if (roomSnapshot != null) {
                    val roomItems = roomSnapshot.allItems
                    val roomCacheFresh = roomSnapshot.fetchedAt > 0 &&
                        clock() - roomSnapshot.fetchedAt < FAVORITE_RELEASES_ROOM_FRESH_MS
                    val pageItems = roomItems
                        .drop(pageOffset)
                        .take(FAVORITE_RELEASES_PAGE_SIZE)
                        .mapIndexed { index, item -> item.copy(positionInPage = pageOffset + index) }
                    val enrichedPageItems = tmdbEnrichmentService.enrichSummaries(pageItems)
                        .mapIndexed { index, item -> item.copy(positionInPage = pageOffset + index) }

                    if (accountChanged()) return@channelFlow
                    favoriteReleasesCacheMutex.withLock {
                        if (isCurrentAccount(sessionKey)) favoriteReleasesCache = roomSnapshot
                    }

                    if (roomCacheFresh) {
                        send(FavoriteReleasesResult.Success(
                            items = enrichedPageItems,
                            pageNumber = normalizedPageNumber,
                            hasNextPage = roomItems.size > pageOffset + FAVORITE_RELEASES_PAGE_SIZE,
                            favoriteSeriesCount = roomSnapshot.favoriteSeriesCount,
                        ))
                        return@channelFlow
                    }

                    if (enrichedPageItems.isNotEmpty()) {
                        val fallback = FavoriteReleasesResult.Partial(enrichedPageItems, roomSnapshot.favoriteSeriesCount)
                        cachedPage = fallback
                        send(fallback)
                    }
                }

                val fetched = fetchAllFavoriteReleasesStreaming(sessionKey) { partialItems, total ->
                    if (isCurrentAccount(sessionKey)) {
                        val merged = mergePartialFavorites(partialItems, roomSnapshot?.allItems.orEmpty())
                            .drop(pageOffset).take(FAVORITE_RELEASES_PAGE_SIZE)
                        if (merged.isNotEmpty()) send(FavoriteReleasesResult.Partial(merged, total))
                    }
                } ?: run {
                    if (!accountChanged() && cachedPage == null) send(FavoriteReleasesResult.Unavailable())
                    return@channelFlow
                }
                val mergedItems = if (fetched.isComplete) fetched.allItems else
                    mergePartialFavorites(fetched.allItems, roomSnapshot?.allItems.orEmpty())
                val now = clock()
                fetchIsComplete = fetched.isComplete
                favoriteReleasesCacheMutex.withLock {
                    if (accountChanged()) return@channelFlow
                    favoriteReleasesCache = FavoriteReleasesCache(
                        sessionKey = sessionKey,
                        allItems = mergedItems,
                        favoriteSeriesCount = fetched.favoriteSeriesCount,
                        // Неполный список помечаем устаревшим, чтобы он не жил в кэше как свежий.
                        fetchedAt = if (fetched.isComplete) now else 0L,
                    )
                }
                mergedItems to fetched.favoriteSeriesCount
            }

            val items = allItems
                .drop(pageOffset)
                .take(FAVORITE_RELEASES_PAGE_SIZE)
                .mapIndexed { index, item -> item.copy(positionInPage = pageOffset + index) }

            val enrichedItems = tmdbEnrichmentService.enrichSummaries(items)
                .mapIndexed { index, item -> item.copy(positionInPage = pageOffset + index) }

            if (accountChanged()) return@channelFlow
            persistFavoriteReleasesToRoom(
                sessionKey = sessionKey,
                allItems = allItems,
                favoriteSeriesCount = favoriteSeriesCount,
                isComplete = fetchIsComplete,
            )

            if (accountChanged()) return@channelFlow
            if (!fetchIsComplete && enrichedItems.isNotEmpty()) {
                send(FavoriteReleasesResult.Partial(enrichedItems, favoriteSeriesCount))
                return@channelFlow
            }
            send(FavoriteReleasesResult.Success(
                items = enrichedItems,
                pageNumber = normalizedPageNumber,
                hasNextPage = allItems.size > pageOffset + FAVORITE_RELEASES_PAGE_SIZE,
                favoriteSeriesCount = favoriteSeriesCount,
            ))
        } catch (exception: CancellationException) {
            throw exception
        } catch (e: IOException) {
            Log.w(TAG, "Failed to load favorite releases", e)
            if (isCurrentAccount(sessionKey) && cachedPage == null) send(FavoriteReleasesResult.Unavailable())
        }
    }

    private fun mergePartialFavorites(fresh: List<ReleaseSummary>, cached: List<ReleaseSummary>): List<ReleaseSummary> =
        (fresh + cached).distinctBy { it.detailsUrl }
            .sortedByDescending { parseFavoriteReleaseDate(it.releaseDateRu) ?: LocalDate.MIN }

    private suspend fun getOrFetchWatchedMarks(sessionKey: String?, serialId: String, refererUrl: String): Set<String> {
        val now = clock()
        val cacheEntry = watchedMarksCache[serialId]?.takeIf { it.sessionKey == sessionKey }
        if (cacheEntry != null && (now - cacheEntry.fetchedAt) < 30 * 60 * 1000L) { // 30 min cache TTL
            return cacheEntry.watchedIds
        }
        return try {
            val marksJson = httpClient.fetchSeasonWatchedEpisodeMarks(refererUrl, serialId)
            val parsedIds = seasonEpisodesParser.parseWatchedEpisodeIds(marksJson)
                ?: return cacheEntry?.watchedIds.orEmpty()
            if (isCurrentAccount(sessionKey)) {
                watchedMarksCache[serialId] = WatchedMarksCacheEntry(sessionKey, parsedIds, now)
            }
            parsedIds
        } catch (e: IOException) {
            Log.w(TAG, "Failed to fetch watched marks for serialId=$serialId", e)
            cacheEntry?.watchedIds ?: emptySet()
        }
    }

    private suspend fun fetchAllFavoriteReleasesStreaming(
        sessionKey: String?,
        onPartial: suspend (items: List<ReleaseSummary>, favoriteSeriesCount: Int) -> Unit,
    ): AllFavoriteReleasesFetch? {
        val favoritesHtml = httpClient.fetchAccountPage(favoriteSeriesRoute)
        val favoriteSeries = favoriteSeriesParser.parse(favoritesHtml)
        if (favoriteSeries.isEmpty()) {
            return AllFavoriteReleasesFetch(allItems = emptyList(), favoriteSeriesCount = 0)
        }

        val fetchedAt = clock()
        val today = currentFavoriteReleaseDate()
        val totalSeriesCount = favoriteSeries.size

        val favoriteSeriesSemaphore = Semaphore(FAVORITE_SERIES_LOAD_CONCURRENCY)
        data class SeriesLoadResult(
            val items: List<ReleaseSummary>,
            val loaded: Boolean,
        )

        val accumulatedMutex = Mutex()
        var accumulatedItems: List<ReleaseSummary> = emptyList()

        val seriesResults = coroutineScope {
            favoriteSeries.map { series ->
                async {
                    favoriteSeriesSemaphore.withPermit {
                        val seasonsUrl = "${series.seriesUrl.trimEnd('/')}/seasons"
                        val seasonsHtml = try {
                            httpClient.fetchDetails(seasonsUrl)
                        } catch (e: IOException) {
                            Log.w(TAG, "Failed to fetch seasons page for favorite series", e)
                            return@withPermit SeriesLoadResult(emptyList(), loaded = false)
                        }

                        val serialId = seasonEpisodesParser.parseSerialId(seasonsHtml)

                        // Optimize watched marks: Only fetch AJAX marks if this series has a new release within the last 14 days,
                        // otherwise we fallback on seasonsHtml's checked buttons or local DB cache.
                        val parsedUncheckedEpisodes = withContext(Dispatchers.Default) {
                            seasonEpisodesParser.parse(
                                html = seasonsHtml,
                                series = series,
                                fetchedAt = fetchedAt,
                                watchedEpisodeIds = emptySet(),
                                maxSeasons = FAVORITE_RELEASES_MAX_SEASONS_PER_SERIES,
                            )
                        }

                        val recentSeriesId = serialId?.takeIf { parsedUncheckedEpisodes.hasRecentRelease() }
                        var watchedEpisodeIds = recentSeriesId?.let { getOrFetchWatchedMarks(sessionKey, it, seasonsUrl) }.orEmpty()

                        if (watchedEpisodeIds.isEmpty() && recentSeriesId != null) {
                            try {
                                val rootHtml = httpClient.fetchDetails(series.seriesUrl)
                                watchedEpisodeIds = seasonEpisodesParser.parseWatchedEpisodeIdsFromPage(rootHtml)
                            } catch (e: IOException) {
                                Log.w(TAG, "Failed to fetch watched state from series root page", e)
                            }
                        }

                        val seriesItems = if (watchedEpisodeIds.isNotEmpty()) {
                            withContext(Dispatchers.Default) {
                                seasonEpisodesParser.parse(
                                    html = seasonsHtml,
                                    series = series,
                                    fetchedAt = fetchedAt,
                                    watchedEpisodeIds = watchedEpisodeIds,
                                    maxSeasons = FAVORITE_RELEASES_MAX_SEASONS_PER_SERIES,
                                )
                            }
                        } else {
                            parsedUncheckedEpisodes
                        }

                        if (seriesItems.isNotEmpty()) {
                            val snapshot = accumulatedMutex.withLock {
                                accumulatedItems = (accumulatedItems + seriesItems).distinctBy { it.detailsUrl }
                                accumulatedItems
                            }
                            onPartial(snapshot, totalSeriesCount)
                        }

                        SeriesLoadResult(items = seriesItems, loaded = true)
                    }
                }
            }.awaitAll()
        }

        val loadedAnySeasonPage = seriesResults.any { it.loaded }
        val rawItems = seriesResults
            .flatMap { it.items }
            .distinctBy { it.detailsUrl }

        val publishCheckSemaphore = Semaphore(FAVORITE_PUBLISH_CHECK_CONCURRENCY)
        val allItems = coroutineScope {
            rawItems.map { item ->
                async {
                    publishCheckSemaphore.withPermit {
                        val releaseDate = parseFavoriteReleaseDate(item.releaseDateRu) ?: return@withPermit null
                        when {
                            releaseDate.isBefore(today) -> item
                            releaseDate.isAfter(today) -> null
                            isFavoriteReleasePublishedToday(item.detailsUrl) -> item
                            else -> null
                        }
                    }
                }
            }.awaitAll()
        }
            .filterNotNull()
            .sortedByDescending { parseFavoriteReleaseDate(it.releaseDateRu) ?: LocalDate.MIN }
            .mapIndexed { index, item -> item.copy(positionInPage = index) }

        if (allItems.isEmpty() && !loadedAnySeasonPage) {
            return null
        }

        return AllFavoriteReleasesFetch(
            allItems = allItems,
            favoriteSeriesCount = favoriteSeries.size,
            isComplete = seriesResults.all { it.loaded },
        )
    }

    private suspend fun invalidateFavoriteReleasesCache() {
        favoriteReleasesCacheMutex.withLock {
            favoriteReleasesCache = null
            releaseDao.deleteAllFavoriteReleasesCacheMetadata()
            releaseDao.deleteAllFavoriteReleasesCache()
        }
    }

    override suspend fun invalidateCache() {
        invalidateFavoriteReleasesCache()
    }

    private suspend fun persistFavoriteReleasesToRoom(
        sessionKey: String?,
        allItems: List<ReleaseSummary>,
        favoriteSeriesCount: Int,
        isComplete: Boolean = true,
    ) {
        // fetchedAt = 0 делает кэш устаревшим: список всё равно покажется сразу,
        // но при следующем открытии будет загружен заново.
        val now = if (isComplete) clock() else 0L
        val cacheEntities = allItems.mapIndexed { index, item ->
            FavoriteReleaseCacheEntity.fromModel(item, positionInList = index)
        }
        val metadata = FavoriteReleaseCacheMetadataEntity(
            fetchedAt = now,
            favoriteSeriesCount = favoriteSeriesCount,
            itemCount = allItems.size,
        )
        withContext(Dispatchers.IO) {
            favoriteReleasesCacheMutex.withLock {
                if (!isCurrentAccount(sessionKey)) return@withLock
                val changesOwner = favoriteSeriesCache != null && favoriteSeriesCache.releaseOwner() != sessionKey
                // Invalidate ownership before replacing rows so an interrupted write cannot expose another account's data.
                if (changesOwner && favoriteSeriesCache?.writeReleaseOwner(null) != true) return@withLock
                releaseDao.replaceFavoriteReleasesCache(cacheEntities, metadata)
                if (changesOwner) favoriteSeriesCache?.writeReleaseOwner(sessionKey)
            }
        }
    }

    override suspend fun loadFavoriteSeries(): FavoriteSeriesResult = observeFavoriteSeries().last()

    override fun observeFavoriteSeries(): Flow<FavoriteSeriesResult> = flow {
        val sessionKey = activeSessionKey()
        if (sessionKey == null && (favoriteSeriesCache != null || !hasAuthenticatedSession())) {
            emit(FavoriteSeriesResult.Unavailable("Войдите в LostFilm"))
            return@flow
        }

        val (cached, revision) = favoriteSeriesMutex.withLock {
            sessionKey?.let { favoriteSeriesCache?.read(it) } to favoriteSeriesRevision
        }

        suspend fun sessionAndRevisionMatch(): Boolean =
            favoriteSeriesRevision == revision && activeSessionKey() == sessionKey

        suspend fun saveSnapshot(items: List<ReleaseSummary>, fetchedAt: Long): Boolean =
            favoriteSeriesMutex.withLock {
                if (!sessionAndRevisionMatch()) return@withLock false
                if (sessionKey != null && favoriteSeriesCache != null) {
                    val storedAt = favoriteSeriesCache.read(sessionKey)?.fetchedAt
                    if (storedAt != null && storedAt > fetchedAt) return@withLock false
                    favoriteSeriesCache.write(FavoriteSeriesCache.Snapshot(sessionKey, fetchedAt, items))
                }
                true
            }

        val savedCards = cached?.items?.withLocalSeriesArtwork()
        if (!favoriteSeriesMutex.withLock { sessionAndRevisionMatch() }) {
            emit(FavoriteSeriesResult.Unavailable())
            return@flow
        }
        if (savedCards != null) emit(FavoriteSeriesResult.Success(savedCards))
        var hasSnapshot = cached != null
        try {
            val now = clock()
            val isFresh = cached != null && cached.fetchedAt > 0 &&
                now - cached.fetchedAt in 0 until FAVORITE_SERIES_CACHE_TTL_MS
            val items = if (cached != null && isFresh) {
                savedCards.orEmpty()
            } else {
                val previous = savedCards.orEmpty().associateBy { it.id }
                favoriteSeriesParser.parse(httpClient.fetchAccountPage(favoriteSeriesRoute))
                    .mapIndexed { index, series ->
                        val old = previous[series.seriesUrl]
                        old?.copy(
                            titleRu = series.titleRu,
                            posterUrl = old.posterUrl.ifBlank { series.posterUrl },
                            positionInPage = index,
                            fetchedAt = now,
                        ) ?: series.toFavoriteSeriesSummary(index, now)
                    }.withLocalSeriesArtwork()
            }
            val fetchedAt = if (cached != null && isFresh) cached.fetchedAt else now
            if (!isFresh) {
                if (!saveSnapshot(items, fetchedAt)) {
                    if (cached == null) emit(FavoriteSeriesResult.Unavailable())
                    return@flow
                }
                emit(FavoriteSeriesResult.Success(items))
            }

            hasSnapshot = true
            val updated = items.associateByTo(LinkedHashMap()) { it.detailsUrl }
            var artworkChanged = false
            tmdbEnrichmentService.enrichCatalogProgressively(items)
                .takeWhile { favoriteSeriesMutex.withLock { sessionAndRevisionMatch() } }
                .collect { item ->
                    if (updated[item.detailsUrl] == item) return@collect
                    updated[item.detailsUrl] = item
                    artworkChanged = true
                    emit(FavoriteSeriesResult.Success(updated.values.toList()))
                }
            if (artworkChanged) saveSnapshot(updated.values.toList(), fetchedAt)
        } catch (e: IOException) {
            Log.w(TAG, "Failed to refresh favorite series list", e)
            if (!hasSnapshot) emit(FavoriteSeriesResult.Unavailable())
        }
    }

    private suspend fun List<ReleaseSummary>.withLocalSeriesArtwork(): List<ReleaseSummary> =
        withContext(Dispatchers.IO) {
            map { item ->
                val artwork = catalogPosterIndex?.entry(item.detailsUrl, null)?.artwork()
                val enriched = TmdbPosterEnricher.enrichSummary(item, artwork)
                enriched.copy(backdropUrl = enriched.backdropUrl ?: lostFilmBackdropUrl(item.posterUrl))
            }
        }

    private suspend fun updateFavoriteSeriesCache(detailsUrl: String, isFavorite: Boolean) {
        val seriesUrl = seriesRootUrlRegex().matchEntire(resolveUrl(detailsUrl))?.groupValues?.get(1) ?: return
        favoriteSeriesMutex.withLock {
            favoriteSeriesRevision++
            val sessionKey = activeSessionKey() ?: return
            val cached = favoriteSeriesCache?.read(sessionKey) ?: return
            val items = if (isFavorite) cached.items else cached.items.filterNot {
                seriesRootUrlRegex().matchEntire(resolveUrl(it.detailsUrl))?.groupValues?.get(1) == seriesUrl
            }
            favoriteSeriesCache.write(cached.copy(fetchedAt = 0, items = items))
        }
    }

    override suspend fun setFavorite(
        detailsUrl: String,
        targetFavorite: Boolean,
    ): FavoriteMutationResult {
        if (!hasAuthenticatedSession()) {
            return FavoriteMutationResult.RequiresLogin()
        }

        val sessionKey = activeSessionKey()
        val normalizedDetailsUrl = resolveUrl(detailsUrl)
        return try {
            val favoritePage = fetchFavoriteMetadataPage(normalizedDetailsUrl)
                ?: return FavoriteMutationResult.Error("Не удалось обновить избранное")
            if (!isCurrentAccount(sessionKey)) return FavoriteMutationResult.RequiresLogin()
            val favoriteMetadata = favoritePage.metadata
            persistFavoriteMetadata(normalizedDetailsUrl, favoriteMetadata)

            if (favoriteMetadata.isFavorite == targetFavorite) {
                return FavoriteMutationResult.NoOp
            }

            val ajaxSessionToken = detailsParser.parseAjaxSessionToken(favoritePage.html)
                ?: return FavoriteMutationResult.Error("Войдите в LostFilm")
            val toggleResult = httpClient.toggleFavorite(
                refererUrl = favoritePage.url,
                favoriteTargetId = favoriteMetadata.targetId,
                ajaxSessionToken = ajaxSessionToken,
            )

            val effectiveFavoriteState = when (toggleResult) {
                FavoriteToggleNetworkResult.ToggledOn -> true
                FavoriteToggleNetworkResult.ToggledOff -> false
                FavoriteToggleNetworkResult.Unknown -> {
                    val refreshedHtml = httpClient.fetchDetails(favoritePage.url)
                    detailsParser.parseFavoriteMetadata(refreshedHtml)?.isFavorite
                }
            }
            if (!isCurrentAccount(sessionKey)) return FavoriteMutationResult.RequiresLogin()
            effectiveFavoriteState?.let { state ->
                persistFavoriteMetadata(normalizedDetailsUrl, favoriteMetadata.copy(isFavorite = state))
            }

            if (effectiveFavoriteState == targetFavorite) {
                updateFavoriteSeriesCache(normalizedDetailsUrl, targetFavorite)
                invalidateFavoriteReleasesCache()
                FavoriteMutationResult.Updated
            } else {
                FavoriteMutationResult.Error("Не удалось обновить избранное")
            }
        } catch (e: IOException) {
            Log.w(TAG, "Failed to toggle favorite", e)
            FavoriteMutationResult.Error("Не удалось обновить избранное")
        }
    }

    private fun List<ReleaseSummary>.hasRecentRelease(): Boolean {
        val fourteenDaysAgo = Instant.ofEpochMilli(clock())
            .atZone(LOSTFILM_ZONE)
            .toLocalDate()
            .minusDays(14)
        return any { item ->
            val releaseDate = parseFavoriteReleaseDate(item.releaseDateRu)
            releaseDate != null && !releaseDate.isBefore(fourteenDaysAgo)
        }
    }

    private suspend fun persistFavoriteMetadata(
        detailsUrl: String,
        favoriteMetadata: FavoriteMetadata,
    ) {
        val cachedDetails = releaseDao.getReleaseDetails(detailsUrl)?.toModel() ?: return
        releaseDao.upsertDetails(
            cachedDetails.withFavoriteMetadata(favoriteMetadata).toEntity(),
        )
    }

    private fun favoriteMetadataPageUrl(detailsUrl: String): String {
        val normalizedDetailsUrl = resolveUrl(detailsUrl)
        val seriesMatch = seriesFavoritePageRegex().matchEntire(normalizedDetailsUrl)
        return if (seriesMatch != null) {
            "$BASE_URL/series/${seriesMatch.groupValues[1]}/"
        } else {
            normalizedDetailsUrl
        }
    }

    private fun favoriteMetadataPageUrls(
        detailsUrl: String,
        kind: ReleaseKind? = null,
    ): List<String> {
        val normalizedDetailsUrl = resolveUrl(detailsUrl)
        val primaryUrl = when (kind) {
            ReleaseKind.SERIES -> seriesRootUrl(normalizedDetailsUrl) ?: favoriteMetadataPageUrl(normalizedDetailsUrl)
            ReleaseKind.MOVIE -> favoriteMetadataPageUrl(normalizedDetailsUrl)
            null -> favoriteMetadataPageUrl(normalizedDetailsUrl)
        }
        return listOf(primaryUrl, normalizedDetailsUrl).distinct()
    }

    private suspend fun fetchFavoriteMetadataPage(detailsUrl: String): FavoriteMetadataPage? {
        var lastException: IOException? = null
        for (candidateUrl in favoriteMetadataPageUrls(detailsUrl)) {
            try {
                val html = httpClient.fetchDetails(candidateUrl)
                val metadata = detailsParser.parseFavoriteMetadata(html) ?: continue
                return FavoriteMetadataPage(
                    url = candidateUrl,
                    html = html,
                    metadata = metadata,
                )
            } catch (exception: IOException) {
                lastException = exception
            }
        }
        lastException?.let { throw it }
        return null
    }

    private fun ReleaseDetails.withFavoriteMetadata(
        favoriteMetadata: FavoriteMetadata,
    ): ReleaseDetails {
        return copy(
            favoriteTargetId = favoriteMetadata.targetId,
            favoriteTargetKind = favoriteMetadata.targetKind,
            isFavorite = favoriteMetadata.isFavorite,
        )
    }

    private fun seriesRootUrl(detailsUrl: String): String? {
        val normalizedDetailsUrl = resolveUrl(detailsUrl).trimEnd('/')
        val match = seriesRootUrlRegex().matchEntire(normalizedDetailsUrl) ?: return null
        return "$BASE_URL/series/${match.groupValues[1]}/"
    }

    private fun parseFavoriteReleaseDate(value: String): LocalDate? {
        return try {
            LocalDate.parse(value, favoriteReleaseDateFormatter)
        } catch (e: DateTimeParseException) {
            Log.w(TAG, "Failed to parse favorite release date", e)
            null
        }
    }

    private fun currentFavoriteReleaseDate(): LocalDate {
        return Instant.ofEpochMilli(clock())
            .atZone(LOSTFILM_ZONE)
            .toLocalDate()
    }

    private suspend fun isFavoriteReleasePublishedToday(detailsUrl: String): Boolean {
        return try {
            val detailsHtml = httpClient.fetchDetails(resolveUrl(detailsUrl))
            detailsParser.parsePlayEpisodeId(detailsHtml) != null
        } catch (e: IOException) {
            Log.w(TAG, "Failed to check if favorite release is published today", e)
            false
        }
    }

    private fun FavoriteSeriesRef.toFavoriteSeriesSummary(
        positionInPage: Int,
        fetchedAt: Long,
    ): ReleaseSummary = ReleaseSummary(
        id = seriesUrl,
        kind = ReleaseKind.SERIES,
        titleRu = titleRu,
        episodeTitleRu = null,
        seasonNumber = null,
        episodeNumber = null,
        releaseDateRu = "",
        posterUrl = posterUrl,
        detailsUrl = seriesUrl,
        pageNumber = 1,
        positionInPage = positionInPage,
        fetchedAt = fetchedAt,
    )
}
