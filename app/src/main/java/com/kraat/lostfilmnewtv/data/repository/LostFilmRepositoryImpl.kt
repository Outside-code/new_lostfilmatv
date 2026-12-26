package com.kraat.lostfilmnewtv.data.repository

import com.kraat.lostfilmnewtv.SERIES_ONLY
import com.kraat.lostfilmnewtv.data.model.CatalogSort
import com.kraat.lostfilmnewtv.playback.PlaybackPreferencesStore
import com.kraat.lostfilmnewtv.data.model.SeriesStatus
import com.kraat.lostfilmnewtv.data.model.needsCatalogPortrait
import com.kraat.lostfilmnewtv.data.model.preferredBackdropUrl
import com.kraat.lostfilmnewtv.data.db.PageCacheMetadataEntity
import com.kraat.lostfilmnewtv.data.db.ReleaseDao
import com.kraat.lostfilmnewtv.data.db.ReleaseDetailsEntity
import com.kraat.lostfilmnewtv.data.db.TmdbPosterDao
import com.kraat.lostfilmnewtv.data.model.FavoriteMetadata
import com.kraat.lostfilmnewtv.data.model.LostFilmSearchItem
import com.kraat.lostfilmnewtv.data.model.PageState
import com.kraat.lostfilmnewtv.data.model.ReleaseDetails
import com.kraat.lostfilmnewtv.data.model.TorrentLink
import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import com.kraat.lostfilmnewtv.data.model.ReleaseSummary
import com.kraat.lostfilmnewtv.data.model.SeriesGuide
import com.kraat.lostfilmnewtv.data.model.ScheduleDay
import com.kraat.lostfilmnewtv.data.model.ScheduleItem
import com.kraat.lostfilmnewtv.data.model.ScheduleMonth
import com.kraat.lostfilmnewtv.data.network.LostFilmConcurrencyLimits.SEARCH_ENRICHMENT_CONCURRENCY
import com.kraat.lostfilmnewtv.data.network.LostFilmConcurrencyLimits.WATCHED_MARKS_LOAD_CONCURRENCY
import com.kraat.lostfilmnewtv.data.network.LostFilmHttpClient
import com.kraat.lostfilmnewtv.data.parser.isLostFilmCatalogPreview
import com.kraat.lostfilmnewtv.data.parser.lostFilmArtworkUrl
import com.kraat.lostfilmnewtv.data.parser.lostFilmImageUrl
import com.kraat.lostfilmnewtv.data.parser.BASE_URL
import com.kraat.lostfilmnewtv.data.parser.LostFilmBaseUrl
import com.kraat.lostfilmnewtv.data.parser.LostFilmDetailsParser
import com.kraat.lostfilmnewtv.data.parser.LostFilmFavoriteSeriesParser
import com.kraat.lostfilmnewtv.data.parser.LostFilmListParser
import com.kraat.lostfilmnewtv.data.parser.ReleaseWatchMarker
import com.kraat.lostfilmnewtv.data.parser.LostFilmSearchParser
import com.kraat.lostfilmnewtv.data.parser.LostFilmScheduleParser
import com.kraat.lostfilmnewtv.data.parser.LostFilmSeriesCatalogParser
import com.kraat.lostfilmnewtv.data.parser.LostFilmSeriesOverviewParser
import com.kraat.lostfilmnewtv.data.parser.LostFilmSeasonEpisodesParser
import com.kraat.lostfilmnewtv.data.parser.extractYear
import com.kraat.lostfilmnewtv.data.parser.normalizeText
import com.kraat.lostfilmnewtv.data.parser.resolveUrl
import com.kraat.lostfilmnewtv.data.parser.seriesTrailerUrl
import com.kraat.lostfilmnewtv.data.parser.textOrEmpty
import com.kraat.lostfilmnewtv.data.parser.toEntity
import com.kraat.lostfilmnewtv.data.parser.toSummaryEntities
import com.kraat.lostfilmnewtv.data.parser.toSummaryModels
import com.kraat.lostfilmnewtv.data.poster.CatalogPosterIndex
import com.kraat.lostfilmnewtv.data.poster.CatalogTrailerIndex
import com.kraat.lostfilmnewtv.data.poster.TmdbPosterEnricher
import com.kraat.lostfilmnewtv.data.poster.TmdbPosterResolver
import com.kraat.lostfilmnewtv.data.poster.TmdbEnrichmentService
import dagger.Lazy
import android.util.Log
import android.util.LruCache
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import com.kraat.lostfilmnewtv.data.model.toCardPreview
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup

private class RegionalRestriction : IOException("Недоступно в регионе")

private fun ScheduleItem.seriesOrMovieRoot(): String =
    if (kind == ReleaseKind.SERIES) targetUrl.substringBefore("/season_").trimEnd('/') else targetUrl.trimEnd('/')

private val scheduleDate = java.time.format.DateTimeFormatter.ofPattern("dd.MM.uuuu")
    .withResolverStyle(java.time.format.ResolverStyle.STRICT)

// LostFilm's list and older cache files group several dates under a single week heading.
internal fun ScheduleMonth.seriesCalendar(): ScheduleMonth {
    val today = days.firstOrNull { it.isToday }?.date
    val byDate = sortedMapOf<LocalDate, MutableList<ScheduleItem>>()
    for (day in days) for (item in day.items) {
        if (item.kind != ReleaseKind.SERIES) continue
        val date = item.releaseDateLabel?.takeLast(10)?.let {
            runCatching { LocalDate.parse(it, scheduleDate) }.getOrNull()
        } ?: day.date
        byDate.getOrPut(date) { mutableListOf() }.add(item)
    }
    return copy(days = byDate.map { (date, items) ->
        ScheduleDay(date, date.format(scheduleDate), date == today, items.distinctBy { it.targetUrl to it.episodeLabel })
    })
}

private fun ScheduleMonth.visibleSchedule() = if (SERIES_ONLY) seriesCalendar() else this

private fun List<ReleaseSummary>.visibleReleases() =
    if (SERIES_ONLY) filter { it.kind == ReleaseKind.SERIES } else this

private fun ScheduleMonth.mapScheduleItems(transform: (ScheduleItem) -> ScheduleItem): ScheduleMonth =
    copy(days = days.map { day -> day.copy(items = day.items.map(transform)) })

private const val TAG = "LostFilmRepository"
private const val PLAYBACK_CACHE_MS = 10 * 60 * 1000L
private const val FRESH_WINDOW_MS = 6 * 60 * 60 * 1000L
private const val RETENTION_WINDOW_MS = 7 * 24 * 60 * 60 * 1000L

// How long the Room-persisted page 1 cache stays fresh. While the cache is fresh,
// observePage skips the network request and serves data directly from Room.
private const val NEW_RELEASES_ROOM_FRESH_MS = 10 * 60 * 1000L
private const val SCHEDULE_CACHE_FRESH_MS = 5 * 60 * 1000L
private const val MOVIES_PAGE_SIZE = 20
private const val SERIES_CATALOG_PAGE_SIZE = 20
private const val CLEANUP_INTERVAL_MS = 6 * 60 * 60 * 1000L
private const val YEAR_AWARE_TMDB_MATCHING_MIN_FETCHED_AT_MS = 1777852800000L // 2026-05-04
private fun seriesFavoritePageRegex() = Regex("""${Regex.escape(BASE_URL)}/series/([^/]+)/season_\d+/episode_\d+/?""")
private fun seriesRootUrlRegex() = Regex("""${Regex.escape(BASE_URL)}/series/([^/]+)(?:/.*)?/?""")
private val searchWhitespaceRegex = Regex("""\s+""")

private data class FetchedPage(
    val number: Int,
    val items: List<ReleaseSummary>,
    val hasNextPage: Boolean,
)

private data class FeedWatchBatch(
    val server: String,
    val pageNumber: Int,
    val fetchedAt: Long,
    val markers: List<ReleaseWatchMarker>,
    val sessionKey: String?,
)

private sealed interface FeedUpdate {
    data class Artwork(val item: ReleaseSummary) : FeedUpdate
    data class Watched(val byUrl: Map<String, Boolean>) : FeedUpdate
}

class LostFilmRepositoryImpl(
    private val httpClient: LostFilmHttpClient,
    private val anonymousHttpClient: LostFilmHttpClient = httpClient,
    private val releaseDao: ReleaseDao,
    private val tmdbPosterDao: TmdbPosterDao,
    private val listParser: LostFilmListParser,
    private val detailsParser: LostFilmDetailsParser,
    private val favoriteSeriesParser: LostFilmFavoriteSeriesParser = LostFilmFavoriteSeriesParser(),
    private val seasonEpisodesParser: LostFilmSeasonEpisodesParser = LostFilmSeasonEpisodesParser(),
    private val searchParser: LostFilmSearchParser = LostFilmSearchParser(),
    private val scheduleParser: LostFilmScheduleParser = LostFilmScheduleParser(),
    private val seriesCatalogParser: LostFilmSeriesCatalogParser = LostFilmSeriesCatalogParser(),
    private val seriesOverviewParser: LostFilmSeriesOverviewParser = LostFilmSeriesOverviewParser(),
    private val tmdbResolver: TmdbPosterResolver,
    private val tmdbEnrichmentService: TmdbEnrichmentService,
    private val favoritesRepository: Lazy<FavoritesRepository>,
    private val hasAuthenticatedSession: suspend () -> Boolean,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val catalogPosterIndex: CatalogPosterIndex? = null,
    private val scheduleCache: ScheduleCache? = null,
    private val catalogTrailerIndex: CatalogTrailerIndex? = null,
    private val catalogPageCache: CatalogPageCache? = null,
    private val feedSessionKey: suspend () -> String? = { null },
    private val feedPreferences: PlaybackPreferencesStore? = null,
) : LostFilmRepository {
    private val cleanupMutex = Mutex()
    private val watchedOwnerMutex = Mutex()
    private val cardPageRequests = CardRequestLocks()
    private val cardPlaybackRequests = CardRequestLocks()
    private var lastCleanupAt = 0L
    // Кеш (isWatched, ajaxSessionToken) после последнего loadWatchedState — позволяет
    // setEpisodeWatched не делать повторный fetchDetails ради получения токена.
    private data class SessionPageKey(val url: String, val sessionKey: String?)
    private data class PlaybackKey(val page: SessionPageKey, val episodeId: String)
    private data class PlaybackOptions(val links: List<TorrentLink>, val checkedAt: Long)
    private val playbackOptions = LruCache<PlaybackKey, PlaybackOptions>(48)
    private val watchedPageCache = LruCache<SessionPageKey, Pair<Boolean?, String?>>(64)
    private val pendingFeedWatch = LruCache<Int, FeedWatchBatch>(16)
    private val watchedMarksSlots = Semaphore(WATCHED_MARKS_LOAD_CONCURRENCY)

    private suspend fun ensureWatchedOwner() {
        val preferences = feedPreferences ?: return
        watchedOwnerMutex.withLock {
            val owner = feedSessionKey() ?: "guest"
            if (preferences.readFeedWatchedOwner() == owner) return@withLock
            releaseDao.clearSummaryWatched()
            watchedPageCache.evictAll()
            preferences.writeFeedWatchedOwner(owner)
        }
    }

    /**
     * Блокирующий вариант загрузки страницы: ждёт и сеть, и разбор, и полное
     * обогащение постерами. Используется ручным обновлением первой страницы в
     * настройках и фоновым обновлением домашнего канала: обоим нужен готовый
     * результат в конце задачи, а кэш должен прогреться целиком.
     * Лента использует [observePage].
     */
    override suspend fun loadPage(pageNumber: Int): PageState {
        ensureWatchedOwner()
        cleanupExpiredDataIfNeeded()

        return try {
            val fetchedPage = fetchAndPersistPage(pageNumber)

            // Only enrich the freshly fetched page; previous pages already keep their TMDB posters in Room.
            val enrichedItems = tmdbEnrichmentService.enrichSummaries(
                items = fetchedPage.items.withIndexedArtwork(preferLostFilm = true),
                persistToCache = true,
                preferLostFilm = true,
            )
            val pageItems = if (pageNumber > 1) {
                releaseDao.getSummariesUpToPage(fetchedPage.number).toSummaryModels().visibleReleases()
            } else {
                enrichedItems
            }

            PageState.Content(
                pageNumber = fetchedPage.number,
                items = pageItems,
                hasNextPage = fetchedPage.hasNextPage,
                isStale = false,
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            if (exception is IOException || exception is IllegalStateException) {
                fallbackPageState(pageNumber, exception)
            } else {
                throw exception
            }
        }
    }

    override fun observePage(pageNumber: Int): Flow<PageState> = observePage(pageNumber, null)

    override fun observePage(pageNumber: Int, window: NewReleaseWindow?): Flow<PageState> = flow {
        ensureWatchedOwner()
        cleanupExpiredDataIfNeeded()

        var currentItems = releaseDao.getSummariesUpToPage(pageNumber).toSummaryModels().visibleReleases()
            .withIndexedArtwork(preferLostFilm = true)
        val metadata = releaseDao.getPageMetadata(pageNumber)
        val cacheFresh = currentItems.isNotEmpty() && metadata != null &&
            currentItems.first().detailsUrl == resolveUrl(currentItems.first().detailsUrl) &&
            (clock() - metadata.fetchedAt) < NEW_RELEASES_ROOM_FRESH_MS
        suspend fun previewTail(): List<ReleaseSummary> {
            if (window == null || catalogPosterIndex == null || !SERIES_ONLY) return emptyList()
            return catalogPosterIndex.recentTail(currentItems, clock()).withIndexedArtwork(preferLostFilm = true)
        }
        var preview = if (cacheFresh && metadata.hasNextPage) previewTail() else emptyList()
        if (currentItems.isNotEmpty()) {
            emit(PageState.Content(
                pageNumber = pageNumber,
                items = currentItems,
                hasNextPage = metadata?.hasNextPage ?: true,
                isStale = !cacheFresh,
                previewTail = preview,
            ))
        }

        if (pageNumber == 1 && currentItems.isEmpty() && SERIES_ONLY && !hasAuthenticatedSession()) {
            val preview = catalogPosterIndex?.newReleasePreview(clock()).orEmpty()
                .withIndexedArtwork(preferLostFilm = true)
            if (preview.isNotEmpty()) {
                emit(PageState.Content(1, preview, hasNextPage = false, isStale = true))
            }
        }

        var loadedPage = pageNumber
        val itemsToEnrich: List<ReleaseSummary>
        val hasNextPage: Boolean
        if (cacheFresh) {
            itemsToEnrich = currentItems.filter { it.needsCatalogPortrait() }
            hasNextPage = metadata.hasNextPage
        } else {
            val fetchedPage = try {
                fetchAndPersistPage(pageNumber, deferWatched = true, window = window)
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                if (exception is IOException || exception is IllegalStateException) {
                    emit(fallbackPageState(pageNumber, exception, enrich = false))
                } else {
                    throw exception
                }
                return@flow
            }
            loadedPage = fetchedPage.number
            hasNextPage = fetchedPage.hasNextPage
            currentItems = if (pageNumber == 1) fetchedPage.items else {
                releaseDao.getSummariesUpToPage(loadedPage).toSummaryModels().visibleReleases()
            }
            currentItems = currentItems.withIndexedArtwork(preferLostFilm = true)
            // Paging cancels the previous collector; keep any portraits it did not finish.
            itemsToEnrich = currentItems.filter { it.pageNumber == loadedPage || it.needsCatalogPortrait() }
            preview = if (hasNextPage) previewTail() else emptyList()
            emit(PageState.Content(
                previewTail = preview,
                pageNumber = loadedPage,
                items = currentItems,
                hasNextPage = hasNextPage,
                isStale = false,
            ))
        }

        val artwork = tmdbEnrichmentService.enrichProgressively(itemsToEnrich)
            .map { FeedUpdate.Artwork(it) }
            .catch { error -> Log.w(TAG, "TMDB enrichment failed for page $pageNumber", error) }
        val initialItems = currentItems
        val watched = flow {
            val updates = synchronizePendingFeedWatch(loadedPage, initialItems)
            if (updates.isNotEmpty()) emit(FeedUpdate.Watched(updates))
        }.catch { error -> Log.w(TAG, "Watched marks refresh failed for page $pageNumber", error) }
        merge(artwork, watched).collect { update ->
            currentItems = when (update) {
                is FeedUpdate.Artwork -> {
                    val enriched = update.item
                    val storedIsWatched = releaseDao.getSummary(enriched.detailsUrl)?.isWatched
                    currentItems.map { item ->
                        if (item.detailsUrl == enriched.detailsUrl) {
                            enriched.copy(isWatched = storedIsWatched ?: item.isWatched)
                        } else item
                    }
                }
                is FeedUpdate.Watched -> currentItems.map { item ->
                    update.byUrl[item.detailsUrl]?.let { item.copy(isWatched = it) } ?: item
                }
            }
            emit(PageState.Content(loadedPage, currentItems, hasNextPage, isStale = false, previewTail = preview))
        }
    }

    private suspend fun List<ReleaseSummary>.withIndexedArtwork(
        onlyOverrides: Boolean = false,
        preferLostFilm: Boolean = false,
    ): List<ReleaseSummary> {
        val index = catalogPosterIndex ?: return this
        return withContext(Dispatchers.IO) {
            map { item ->
                val entry = index.releaseEntry(item.detailsUrl, item.kind, item.originalReleaseYear)
                val artwork = entry?.takeIf { !onlyOverrides || it.alternatePortrait() != null }?.artwork()
                TmdbPosterEnricher.enrichSummary(item, artwork, preferLostFilm)
            }
        }
    }

    override fun observeMovies(pageNumber: Int): Flow<PageState> =
        observeMovies(pageNumber, CatalogSort.Added)

    override fun observeSeriesCatalog(pageNumber: Int): Flow<PageState> =
        observeSeriesCatalog(pageNumber, CatalogSort.Added, SeriesStatus.All)

    override fun observeMovies(pageNumber: Int, sort: CatalogSort): Flow<PageState> =
        observeCatalogPage(pageNumber, ReleaseKind.MOVIE, useIndex = sort == CatalogSort.Added) {
            loadMoviesPage(pageNumber, sort)
        }

    override fun observeSeriesCatalog(pageNumber: Int, sort: CatalogSort, status: SeriesStatus): Flow<PageState> =
        observeCatalogPage(pageNumber, ReleaseKind.SERIES, useIndex = sort == CatalogSort.Added && status == SeriesStatus.All) {
            loadSeriesPage(pageNumber, sort, status)
        }

    private fun observeCatalogPage(
        pageNumber: Int,
        kind: ReleaseKind,
        useIndex: Boolean,
        load: suspend () -> PageState,
    ): Flow<PageState> = flow {
        val server = BASE_URL
        val canUseSnapshot = pageNumber == 1 && useIndex
        val cache = catalogPageCache.takeIf { canUseSnapshot }
        val cacheGeneration = cache?.generation()
        if (canUseSnapshot) {
            val snapshot = withContext(Dispatchers.IO) {
                val now = clock()
                cache?.read(kind, server, now)?.items
                    ?: catalogPosterIndex?.firstPage(kind, now).orEmpty()
            }
            if (snapshot.isNotEmpty()) {
                emit(PageState.Content(pageNumber, snapshot.withIndexedArtwork(onlyOverrides = true), hasNextPage = false, isStale = true))
            }
        }

        val page = load()
        if (page !is PageState.Content) {
            emit(page)
            return@flow
        }

        val indexedItems = page.items.withIndexedArtwork(onlyOverrides = true)
        var items = try {
            tmdbResolver.restoreCatalogArtwork(indexedItems)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            Log.w(TAG, "Unable to read cached catalog artwork", exception)
            indexedItems
        }
        emit(page.copy(items = items))
        val fetchedAt = page.items.firstOrNull()?.fetchedAt ?: clock()
        suspend fun storeFirstPage() {
            if (cache == null || cacheGeneration == null || server != BASE_URL) return
            withContext(Dispatchers.IO) {
                cache.write(kind, CatalogPageCache.Snapshot(server, fetchedAt, items), cacheGeneration)
            }
        }
        storeFirstPage()
        // The initial catalog is already visible, so artwork failures leave its cards usable.
        var artworkUpdated = false
        tmdbEnrichmentService.enrichCatalogProgressively(items)
            .catch { error -> Log.w(TAG, "TMDB enrichment failed for catalog page ${page.pageNumber}", error) }
            .collect { enriched ->
                artworkUpdated = true
                items = items.map { if (it.detailsUrl == enriched.detailsUrl) enriched else it }
                emit(page.copy(items = items))
            }
        if (artworkUpdated) storeFirstPage()
    }

    private suspend fun loadMoviesPage(pageNumber: Int, sort: CatalogSort): PageState {
        cleanupExpiredDataIfNeeded()

        return try {
            val fetchedAt = clock()
            val html = anonymousHttpClient.fetchMoviesPage(pageNumber, sort)
            val parsedItems = withContext(Dispatchers.Default) {
                listParser.parse(
                    html = html,
                    pageNumber = pageNumber,
                    fetchedAt = fetchedAt,
                )
            }
            PageState.Content(
                pageNumber = pageNumber,
                items = parsedItems,
                hasNextPage = parsedItems.size >= MOVIES_PAGE_SIZE,
                isStale = false,
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            if (exception is IOException || exception is IllegalStateException) {
                PageState.Error(
                    pageNumber = pageNumber,
                    message = exception.message ?: "Unable to load movies",
                )
            } else {
                throw exception
            }
        }
    }

    private suspend fun loadSeriesPage(pageNumber: Int, sort: CatalogSort, status: SeriesStatus): PageState {
        return try {
            val fetchedAt = clock()
            val favoritesOnly = status == SeriesStatus.Favorites
            if (favoritesOnly && !hasAuthenticatedSession()) {
                return PageState.Error(pageNumber, "Войдите в LostFilm, чтобы увидеть избранные сериалы", loginRequired = true)
            }
            val client = if (favoritesOnly) httpClient else anonymousHttpClient
            val json = client.fetchSeriesCatalogPage(pageNumber, sort, status)
            val parsedItems = withContext(Dispatchers.Default) {
                seriesCatalogParser.parseSearchJson(
                    json = json,
                    pageNumber = pageNumber,
                    fetchedAt = fetchedAt,
                    favoritesOnly = favoritesOnly,
                )
            }
            PageState.Content(
                pageNumber = pageNumber,
                items = parsedItems,
                hasNextPage = parsedItems.size >= SERIES_CATALOG_PAGE_SIZE,
                isStale = false,
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            if (exception is IOException || exception is IllegalStateException) {
                PageState.Error(
                    pageNumber = pageNumber,
                    message = exception.message ?: "Unable to load series catalog",
                )
            } else {
                PageState.Error(
                    pageNumber = pageNumber,
                    message = exception.message ?: "Unable to parse series catalog",
                    retryable = false,
                )
            }
        }
    }

    override suspend fun loadDetails(detailsUrl: String): DetailsResult {
        val normalizedDetailsUrl = resolveUrl(detailsUrl)
        cleanupExpiredDataIfNeeded()
        val cachedDetails = releaseDao.getReleaseDetails(normalizedDetailsUrl)
        val now = clock()

        if (cachedDetails != null && now - cachedDetails.fetchedAt <= FRESH_WINDOW_MS) {
            val cachedModel = enrichWithSummaryEpisodeTitle(
                refreshFavoriteMetadataIfNeeded(
                    refreshCachedTorrentLinksIfNeeded(cachedDetails.toModel()),
                ),
            ).withIndexedArtwork()
            // Fully enriched cached details already include TMDB artwork and LostFilm overview, so avoid touching the resolver.
            // Movie details cached before year-aware TMDB matching can contain a wrong same-title poster.
            if (
                cachedModel.hasCompleteArtwork() &&
                cachedModel.hasDetailsOverview() &&
                cachedModel.hasDetailsHeroOverview() &&
                !cachedDetails.needsYearAwareMovieArtworkRefresh()
            ) {
                return DetailsResult.Success(
                    details = cachedModel,
                    isStale = false,
                )
            }

            if (!cachedDetails.needsYearAwareMovieArtworkRefresh()) {
                val tmdbUrls = tmdbResolver.resolve(
                    detailsUrl = cachedModel.detailsUrl,
                    titleRu = cachedModel.titleRu,
                    kind = cachedModel.kind,
                    originalReleaseYear = cachedModel.originalReleaseYear,
                )
                val enrichedCachedModel = TmdbPosterEnricher.enrichDetails(cachedModel, tmdbUrls)
                releaseDao.upsertDetails(enrichedCachedModel.toEntity())
                return DetailsResult.Success(
                    details = enrichedCachedModel,
                    isStale = false,
                )
            }
        }

        return try {
            val html = httpClient.fetchDetails(normalizedDetailsUrl)
            val parsed = enrichWithSummaryEpisodeTitle(
                refreshFavoriteMetadataIfNeeded(
                    parseDetails(html, normalizedDetailsUrl, now).let {
                        if (hasAuthenticatedSession()) enrichWithTorrentLinks(it) else it
                    },
                ),
            )
            val tmdbUrls = tmdbResolver.resolve(
                detailsUrl = parsed.detailsUrl,
                titleRu = parsed.titleRu,
                kind = parsed.kind,
                originalReleaseYear = parsed.originalReleaseYear,
            )
            val enriched = TmdbPosterEnricher.enrichDetails(parsed, tmdbUrls)
            releaseDao.upsertDetails(enriched.toEntity())

            DetailsResult.Success(
                details = enriched,
                isStale = false,
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            if (exception is IOException || exception is IllegalStateException) {
                if (cachedDetails != null && now - cachedDetails.fetchedAt < RETENTION_WINDOW_MS) {
                    DetailsResult.Success(
                        details = enrichWithSummaryEpisodeTitle(cachedDetails.toModel()),
                        isStale = true,
                    )
                } else {
                    DetailsResult.Error(
                        detailsUrl = normalizedDetailsUrl,
                        message = exception.message ?: "Unable to load details",
                    )
                }
            } else {
                throw exception
            }
        }
    }

    override suspend fun restoreCardPreview(detailsUrl: String): ReleaseDetails? {
        val url = resolveUrl(detailsUrl)
        return releaseDao.getReleaseDetails(url)?.toModel()?.copy(
            torrentLinks = emptyList(),
            playEpisodeId = null,
            favoriteTargetId = null,
            favoriteTargetKind = null,
            isFavorite = null,
        )
            ?: releaseDao.getSummary(url)?.toModel()?.toCardPreview()
    }

    override suspend fun enrichCardArtwork(details: ReleaseDetails): ReleaseDetails {
        val indexed = details.withIndexedArtwork()
        if (details.needsMoviePoster() && !indexed.needsMoviePoster()) return indexed
        if ((lostFilmArtworkUrl(indexed.posterUrl) != null && !indexed.needsMoviePoster() && indexed.hasDetailsOverview()) ||
            (indexed.hasCompleteArtwork() && indexed.hasDetailsOverview() && indexed.hasDetailsHeroOverview())
        ) {
            return indexed
        }
        return TmdbPosterEnricher.enrichDetails(
            indexed,
            resolveCardArtwork(details.detailsUrl, details.titleRu, details.kind, details.originalReleaseYear),
        )
    }

    override suspend fun loadDetailsPreview(detailsUrl: String): DetailsResult {
        val url = resolveUrl(detailsUrl)
        cleanupExpiredDataIfNeeded()
        return cardPageRequests.withLock(url) { loadCardPage(url) }
    }

    override suspend fun prefetchCardPlayback(detailsUrl: String) {
        if (!hasAuthenticatedSession()) return
        val preview = loadDetailsPreview(detailsUrl) as? DetailsResult.Success ?: return
        resolveCardPlayback(preview.details)
    }

    override suspend fun prefetchEpisodePlayback(details: ReleaseDetails) {
        if (hasAuthenticatedSession()) resolveCardPlayback(details)
    }

    private fun ReleaseDetails.needsMoviePoster(): Boolean =
        kind == ReleaseKind.MOVIE && (posterUrl.isBlank() || isLostFilmCatalogPreview(posterUrl))

    private fun ReleaseDetails.withIndexedArtwork(): ReleaseDetails {
        val artwork = catalogPosterIndex?.releaseEntry(detailsUrl, kind, originalReleaseYear)?.artwork() ?: return this
        return TmdbPosterEnricher.enrichDetails(this, artwork)
    }

    private suspend fun loadCardPage(normalizedDetailsUrl: String): DetailsResult {
        val cachedDetails = releaseDao.getReleaseDetails(normalizedDetailsUrl)
        val now = clock()

        if (cachedDetails != null && now - cachedDetails.fetchedAt < RETENTION_WINDOW_MS) {
            return DetailsResult.Success(
                details = enrichWithSummaryEpisodeTitle(cachedDetails.toModel().withIndexedArtwork()),
                isStale = now - cachedDetails.fetchedAt > FRESH_WINDOW_MS,
            )
        }

        return try {
            val html = httpClient.fetchDetails(normalizedDetailsUrl)
            val parsed = enrichWithSummaryEpisodeTitle(parseDetails(html, normalizedDetailsUrl, now).withIndexedArtwork())
            releaseDao.upsertDetails(parsed.toEntity())
            DetailsResult.Success(
                details = parsed,
                isStale = false,
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            if (exception is IOException || exception is IllegalStateException) {
                DetailsResult.Error(
                    detailsUrl = normalizedDetailsUrl,
                    message = exception.message ?: "Unable to load details",
                )
            } else {
                throw exception
            }
        }
    }

    override suspend fun refreshDetailsExtras(details: ReleaseDetails): DetailsResult =
        observeDetailsExtras(details).last()

    private suspend fun resolveCardPlayback(details: ReleaseDetails): ReleaseDetails =
        cardPlaybackRequests.withLock(details.detailsUrl) {
            refreshCachedTorrentLinksIfNeeded(details, reportNetworkFailure = true)
        }

    override fun observeDetailsExtras(details: ReleaseDetails): Flow<DetailsResult> = flow {
        val playback = try {
            resolveCardPlayback(details)
        } catch (error: IOException) {
            val message = if (error is RegionalRestriction) "Недоступно в регионе" else "Не удалось получить ссылки"
            emit(DetailsResult.Error(details.detailsUrl, message))
            return@flow
        }
        // A slow description or image lookup must never hold up a playable release.
        emit(DetailsResult.Success(playback, isStale = false))

        val complete = coroutineScope {
            val favorite = async {
                try {
                    refreshFavoriteMetadataIfNeeded(playback)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Log.w(TAG, "Failed to refresh favorite metadata", error)
                    playback
                }
            }
            val artwork = if (playback.needsMoviePoster() || lostFilmArtworkUrl(playback.posterUrl) == null) {
                resolveCardArtwork(playback.detailsUrl, playback.titleRu, playback.kind, playback.originalReleaseYear)
            } else {
                catalogPosterIndex?.releaseEntry(playback.detailsUrl, playback.kind, playback.originalReleaseYear)?.artwork()
            }
            TmdbPosterEnricher.enrichDetails(favorite.await(), artwork)
        }
        val withSummary = enrichWithSummaryEpisodeTitle(complete)
        if (withSummary != playback) {
            releaseDao.upsertDetails(withSummary.toEntity())
            emit(DetailsResult.Success(withSummary, isStale = false))
        }
    }

    override suspend fun loadSeriesGuide(detailsUrl: String): SeriesGuideResult = guideUpdates(detailsUrl, showPreview = false).last()

    private val seasonsRequests = CardRequestLocks()
    private val warmSeasons = LruCache<SessionPageKey, Pair<Long, SeriesGuide>>(3)

    // Share the parsed list between poster focus and OK, never the HTML or a DOM.
    private suspend fun seasonsPage(key: SessionPageKey): SeriesGuide =
        seasonsRequests.withLock(key.url) {
            val warm = warmSeasons.get(key)
            if (warm != null && clock() - warm.first in 0..30_000L) return@withLock warm.second
            val root = key.url.removeSuffix("seasons")
            val html = anonymousHttpClient.fetchDetails(key.url)
            val doc = Jsoup.parse(html, BASE_URL)
            val guide = SeriesGuide(
                seriesTitleRu = doc.selectFirst(".title-block .title-ru, h1.title-ru, h1")
                    .textOrEmpty().ifBlank { fallbackSeriesTitle(root) },
                seriesUrl = root,
                posterUrl = doc.lostFilmImageUrl(".main_poster img, .title-block img.thumb"),
                selectedEpisodeDetailsUrl = null,
                artworkId = seasonEpisodesParser.parseSerialId(html),
                seasons = seasonEpisodesParser.parseGuide(doc),
            )
            if (guide.seasons.isNotEmpty()) warmSeasons.put(key, clock() to guide)
            guide
        }

    private val recentGuides = LruCache<SessionPageKey, SeriesGuide>(8)

    override suspend fun prefetchSeriesGuide(detailsUrl: String) {
        val root = seriesRootUrl(resolveUrl(detailsUrl)) ?: return
        val owner = feedSessionKey()
        if (recentGuides.get(SessionPageKey(root, owner)) != null || catalogPageCache?.hasGuide(root) == true) return
        seasonsPage(SessionPageKey("${root}seasons", owner))
    }

    override fun observeSeriesGuide(detailsUrl: String): Flow<SeriesGuideResult> =
        guideUpdates(detailsUrl, showPreview = true)

    private fun guideUpdates(detailsUrl: String, showPreview: Boolean) = channelFlow<SeriesGuideResult> {
        val url = resolveUrl(detailsUrl)
        val root = seriesRootUrl(url) ?: throw IOException("Гид по сериям недоступен")
        val key = SessionPageKey(root, feedSessionKey())
        val generation = catalogPageCache?.generation()
        val cached = recentGuides.get(key)?.copy(selectedEpisodeDetailsUrl = url)
        val preview = cached ?: if (showPreview) catalogPageCache?.readGuide(root)?.guide(root, url) else null
        val selected = if (SERIES_ONLY && showPreview && "/episode_" in url) {
            releaseDao.getSummary(url)?.toModel()
        } else null
        val displayed = preview.forRelease(root, selected)
        if (displayed != null) send(SeriesGuideResult.Success(displayed))
        val seasonsUrl = "${root.trimEnd('/')}/seasons"
        val rootRequest = async {
            try {
                httpClient.fetchDetails(root)
            } catch (_: IOException) {
                ""
            }
        }
        val page = try {
            async { runCatching { seasonsPage(SessionPageKey(seasonsUrl, key.sessionKey)) } }.await().getOrThrow()
        } catch (e: IOException) {
            rootRequest.cancel()
            if (displayed != null) return@channelFlow
            throw e
        }
        val initial = page.copy(selectedEpisodeDetailsUrl = url)
        val serialId = initial.artworkId
        val seasons = initial.seasons
        if (displayed != null && seasons.isEmpty()) return@channelFlow
        if (cached == null && seasons.isNotEmpty()) {
            val available = initial.forRelease(root, selected) ?: initial
            if (available != displayed) send(SeriesGuideResult.Success(available))
        }
        if (generation != null && seasons.isNotEmpty() && initial.seasons != preview?.seasons) {
            catalogPageCache.writeGuide(root, GuideSnapshot.from(initial), generation)
        }
        val marks = if (serialId != null && hasAuthenticatedSession()) {
            try {
                seasonEpisodesParser.parseWatchedEpisodeIds(
                    httpClient.fetchSeasonWatchedEpisodeMarks(refererUrl = seasonsUrl, serialId = serialId),
                )
            } catch (_: IOException) {
                emptySet()
            }
        } else emptySet()
        val rootHtml = rootRequest.await()
        if (feedSessionKey() != key.sessionKey) return@channelFlow
        val rootDoc = Jsoup.parse(rootHtml, BASE_URL)
        val watched = marks.orEmpty() + seasonEpisodesParser.parseWatchedEpisodeIdsFromPage(rootDoc)
        val poster = rootDoc.lostFilmImageUrl(".main_poster img, .title-block img.thumb") ?: initial.posterUrl
        val indexed = catalogPosterIndex?.entry(root, null)?.artwork()
        val guide = initial.copy(
            isFavorite = detailsParser.parseFavoriteMetadata(rootDoc)?.isFavorite,
            trailerUrl = rootDoc.seriesTrailerUrl() ?: catalogTrailerIndex?.youtubeUrl(root),
            tmdbRating = indexed?.rating,
            posterUrl = poster ?: indexed?.posterUrl.orEmpty(),
            seasons = seasons.map { season ->
                season.copy(episodes = season.episodes.map { episode ->
                    if (episode.episodeId in watched) episode.copy(isWatched = true) else episode
                })
            },
        )
        if (seasons.isNotEmpty()) recentGuides.put(key, guide)
        send(SeriesGuideResult.Success(guide.forRelease(root, selected) ?: guide))
        if (lostFilmArtworkUrl(guide.posterUrl) == null && (guide.posterUrl.isNullOrBlank() || guide.tmdbRating == null)) {
            val artwork = resolveCardArtwork(url, guide.seriesTitleRu, ReleaseKind.SERIES) ?: return@channelFlow
            val enriched = guide.copy(
                posterUrl = artwork.posterUrl.takeIf(String::isNotBlank) ?: guide.posterUrl,
                tmdbRating = artwork.rating ?: guide.tmdbRating,
            )
            if (enriched != guide) send(SeriesGuideResult.Success(enriched.forRelease(root, selected) ?: enriched))
        }
    }.catch { error -> emit(SeriesGuideResult.Error(error.message ?: "Не удалось загрузить гид по сериям")) }

    override fun observeSeriesOverview(detailsUrl: String): Flow<SeriesOverviewResult> = flow {
        val result = loadSeriesOverviewContent(detailsUrl)
        emit(result)
        if (result !is SeriesOverviewResult.Success) return@flow
        val overview = result.overview
        if (lostFilmArtworkUrl(overview.posterUrl) != null && !overview.descriptionRu.isNullOrBlank()) return@flow
        if (!overview.posterUrl.isNullOrBlank() && !overview.backdropUrl.isNullOrBlank() &&
            !overview.descriptionRu.isNullOrBlank() && overview.tmdbRating != null
        ) return@flow
        val artwork = resolveCardArtwork(resolveUrl(detailsUrl), overview.titleRu, ReleaseKind.SERIES) ?: return@flow
        val enriched = overview.copy(
            posterUrl = lostFilmArtworkUrl(overview.posterUrl) ?: artwork.posterUrl.takeIf(String::isNotBlank) ?: overview.posterUrl,
            backdropUrl = preferredBackdropUrl(overview.backdropUrl, artwork.backdropUrl),
            tmdbRating = artwork.rating ?: overview.tmdbRating,
            descriptionRu = overview.descriptionRu ?: artwork.seriesOverviewRu?.takeIf(String::isNotBlank),
        )
        if (enriched != overview) emit(SeriesOverviewResult.Success(enriched))
    }

    private suspend fun loadSeriesOverviewContent(detailsUrl: String): SeriesOverviewResult {
        val normalizedDetailsUrl = resolveUrl(detailsUrl)
        val seriesRootUrl = seriesRootUrl(normalizedDetailsUrl)
            ?: return SeriesOverviewResult.Error("Обзор недоступен")

        return try {
            val overviewHtml = anonymousHttpClient.fetchDetails(seriesRootUrl)
            val parsedOverview = withContext(Dispatchers.Default) {
                seriesOverviewParser.parse(
                    html = overviewHtml,
                    seriesUrl = seriesRootUrl,
                )
            }
            val tmdbUrls = catalogPosterIndex?.entry(seriesRootUrl, null)?.artwork()

            SeriesOverviewResult.Success(
                overview = parsedOverview.copy(
                    posterUrl = parsedOverview.posterUrl ?: tmdbUrls?.posterUrl?.takeIf { it.isNotBlank() },
                    backdropUrl = tmdbUrls?.backdropUrl?.takeIf { it.isNotBlank() } ?: parsedOverview.backdropUrl,
                    tmdbRating = tmdbUrls?.rating?.takeIf { it.isNotBlank() } ?: parsedOverview.tmdbRating,
                    trailerUrl = parsedOverview.trailerUrl ?: catalogTrailerIndex?.youtubeUrl(seriesRootUrl),
                ),
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            SeriesOverviewResult.Error(exception.message ?: "Не удалось загрузить обзор")
        }
    }

    private suspend fun resolveCardArtwork(
        detailsUrl: String,
        title: String,
        kind: ReleaseKind,
        year: Int? = null,
    ): com.kraat.lostfilmnewtv.data.model.TmdbImageUrls? = try {
        tmdbResolver.resolve(detailsUrl, title, kind, year)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        Log.w(TAG, "Failed to enrich card artwork", error)
        null
    }

    override suspend fun loadSeriesTrailer(detailsUrl: String): String? {
        val root = seriesRootUrl(resolveUrl(detailsUrl)) ?: return null
        val localTrailer = try {
            Jsoup.parse(anonymousHttpClient.fetchDetails(root)).seriesTrailerUrl()
        } catch (_: IOException) {
            null
        }
        return localTrailer ?: catalogTrailerIndex?.youtubeUrl(root)
    }

    override suspend fun search(query: String): SearchResultsResult {
        val normalizedQuery = query.normalizeSearchQuery()
        if (normalizedQuery.length < 2) {
            return SearchResultsResult.Success(
                query = normalizedQuery,
                items = emptyList(),
            )
        }

        return try {
            val encodedQuery = URLEncoder.encode(normalizedQuery, StandardCharsets.UTF_8.toString())
                .replace("+", "%20")
            val html = anonymousHttpClient.fetchDetails("$BASE_URL/search/?q=$encodedQuery")
            val parsedItems = withContext(Dispatchers.Default) {
                val items = searchParser.parse(html)
                if (SERIES_ONLY) items.filter { it.kind == ReleaseKind.SERIES } else items
            }

            SearchResultsResult.Success(
                query = normalizedQuery,
                items = tmdbEnrichmentService.enrichSearchItems(parsedItems),
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            if (exception is IOException || exception is IllegalStateException) {
                SearchResultsResult.Error(
                    query = normalizedQuery,
                    message = exception.message ?: "Не удалось выполнить поиск",
                )
            } else {
                throw exception
            }
        }
    }

    override fun observeSchedule(): Flow<ScheduleResult> = channelFlow {
        val server = BASE_URL
        val today = LocalDate.now()
        val fetchedAt = clock()
        val cached = scheduleCache?.read(server, today)?.let { it.copy(schedule = it.schedule.visibleSchedule()) }
        if (cached != null) send(ScheduleResult.Success(cached.schedule))

        val isFresh = cached != null && fetchedAt - cached.fetchedAt in 0 until SCHEDULE_CACHE_FRESH_MS
        val snapshot = if (isFresh) {
            checkNotNull(cached)
        } else {
            val loaded = loadSchedule()
            if (loaded !is ScheduleResult.Success) {
                if (cached == null) send(loaded)
                return@channelFlow
            }
            if (BASE_URL != server) return@channelFlow
            val savedPosters = cached?.schedule?.days.orEmpty().flatMap { it.items }
                .mapNotNull { item -> item.posterUrl?.let { item.seriesOrMovieRoot() to it } }
                .toMap()
            val fresh = loaded.schedule.mapScheduleItems { item ->
                item.copy(posterUrl = lostFilmArtworkUrl(item.posterUrl) ?: savedPosters[item.seriesOrMovieRoot()])
            }
            ScheduleCache.Snapshot(server, today.toEpochDay(), fetchedAt, fresh).also {
                if (fresh != cached?.schedule) send(ScheduleResult.Success(fresh))
                scheduleCache?.write(it)
            }
        }

        var schedule = snapshot.schedule
        val unique = schedule.days.flatMap { day -> day.items.filter { it.posterUrl == null } }
            .distinctBy(ScheduleItem::seriesOrMovieRoot)
        if (unique.isEmpty()) return@channelFlow
        val semaphore = Semaphore(4)
        val mutex = Mutex()
        coroutineScope {
            unique.map { item -> async {
                val key = item.seriesOrMovieRoot()
                val poster = semaphore.withPermit {
                    try {
                        tmdbResolver.resolve(key, item.title, item.kind, null)?.posterUrl?.takeIf { it.isNotBlank() }
                    } catch (error: CancellationException) { throw error }
                    catch (_: Exception) { null }
                } ?: return@async
                mutex.withLock {
                    schedule = schedule.mapScheduleItems { current ->
                        if (current.seriesOrMovieRoot() == key) current.copy(posterUrl = poster) else current
                    }
                    send(ScheduleResult.Success(schedule))
                }
            } }.awaitAll()
        }
        if (BASE_URL == server && schedule != snapshot.schedule) {
            scheduleCache?.write(snapshot.copy(schedule = schedule))
        }
    }

    override suspend fun loadSchedule(): ScheduleResult {
        return try {
            val html = anonymousHttpClient.fetchSchedulePage()
            val schedule = withContext(Dispatchers.Default) {
                scheduleParser.parse(html).visibleSchedule()
            }
            ScheduleResult.Success(schedule)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            if (exception is IOException || exception is IllegalStateException) {
                ScheduleResult.Error(exception.message ?: "Не удалось загрузить расписание")
            } else {
                throw exception
            }
        }
    }

    override suspend fun loadWatchedState(detailsUrl: String): Boolean? {
        if (!hasAuthenticatedSession()) {
            return null
        }

        val normalizedDetailsUrl = resolveUrl(detailsUrl)
        ensureWatchedOwner()
        val pageKey = SessionPageKey(normalizedDetailsUrl, feedSessionKey())
        return try {
            val detailsHtml = httpClient.fetchDetails(normalizedDetailsUrl)
            val watchedState = detailsParser.parseWatchedState(detailsHtml)
            val ajaxToken = detailsParser.parseAjaxSessionToken(detailsHtml)
            if (!hasAuthenticatedSession() || feedSessionKey() != pageKey.sessionKey) return null
            watchedPageCache.put(pageKey, watchedState to ajaxToken)
            watchedState?.let { isWatched ->
                releaseDao.updateSummaryWatched(
                    detailsUrl = normalizedDetailsUrl,
                    isWatched = isWatched,
                )
            }
            watchedState
        } catch (e: IOException) {
            Log.w(TAG, "Failed to load watched state", e)
            null
        }
    }


    override suspend fun setEpisodeWatched(
        detailsUrl: String,
        playEpisodeId: String,
        targetWatched: Boolean,
    ): Boolean? {
        if (!hasAuthenticatedSession()) {
            return null
        }

        val normalizedDetailsUrl = resolveUrl(detailsUrl)
        ensureWatchedOwner()
        val pageKey = SessionPageKey(normalizedDetailsUrl, feedSessionKey())
        return try {
            val cached = watchedPageCache.get(pageKey)
            val (currentWatched, ajaxSessionToken) = if (cached != null) {
                cached
            } else {
                val detailsHtml = httpClient.fetchDetails(normalizedDetailsUrl)
                val ws = detailsParser.parseWatchedState(detailsHtml)
                val token = detailsParser.parseAjaxSessionToken(detailsHtml)
                Log.d(TAG, "setEpisodeWatched: page fetch ws=$ws hasToken=${token != null} target=$targetWatched")
                val fresh = ws to token
                if (!hasAuthenticatedSession() || feedSessionKey() != pageKey.sessionKey) return null
                watchedPageCache.put(pageKey, fresh)
                fresh
            }
            Log.d(TAG, "setEpisodeWatched: currentWatched=$currentWatched target=$targetWatched")
            if (ajaxSessionToken == null) {
                Log.w(TAG, "setEpisodeWatched: no ajax token — session likely expired, cannot call API")
                return null
            }
            if (currentWatched == targetWatched) {
                Log.d(TAG, "setEpisodeWatched: already at target=$targetWatched, no-op")
                return currentWatched
            }
            if (!hasAuthenticatedSession() || feedSessionKey() != pageKey.sessionKey) return null
            val requestSucceeded = httpClient.setEpisodeWatched(
                detailsUrl = normalizedDetailsUrl,
                playEpisodeId = playEpisodeId,
                ajaxSessionToken = ajaxSessionToken,
                targetWatched = targetWatched,
            )
            Log.d(TAG, "setEpisodeWatched: AJAX requestSucceeded=$requestSucceeded target=$targetWatched")
            val effectiveWatched = if (requestSucceeded) {
                targetWatched
            } else {
                val refreshedDetailsHtml = httpClient.fetchDetails(normalizedDetailsUrl)
                val refreshedWatched = detailsParser.parseWatchedState(refreshedDetailsHtml)
                val refreshedToken = detailsParser.parseAjaxSessionToken(refreshedDetailsHtml)
                Log.d(TAG, "setEpisodeWatched: fallback page refreshedWatched=$refreshedWatched")
                if (!hasAuthenticatedSession() || feedSessionKey() != pageKey.sessionKey) return null
                watchedPageCache.put(pageKey, refreshedWatched to refreshedToken)
                if (refreshedWatched == targetWatched) {
                    refreshedWatched
                } else {
                    refreshedWatched ?: currentWatched
                }
            }
            Log.d(TAG, "setEpisodeWatched: effectiveWatched=$effectiveWatched")
            if (effectiveWatched != null) {
                if (!hasAuthenticatedSession() || feedSessionKey() != pageKey.sessionKey) return null
                watchedPageCache.put(pageKey, effectiveWatched to ajaxSessionToken)
                releaseDao.updateSummaryWatched(
                    detailsUrl = normalizedDetailsUrl,
                    isWatched = effectiveWatched,
                )
                favoritesRepository.get().invalidateCache()
            }
            effectiveWatched
        } catch (e: IOException) {
            Log.w(TAG, "Failed to set episode watched state", e)
            null
        }
    }


    private suspend fun fetchAndPersistPage(
        pageNumber: Int,
        deferWatched: Boolean = false,
        window: NewReleaseWindow? = null,
    ): FetchedPage {
        var result = fetchReleasePage(pageNumber, deferWatched, window)
        // A page consisting entirely of movies must not leave the rail without a paging trigger.
        while (SERIES_ONLY && result.items.isEmpty() && result.hasNextPage && result.number - pageNumber < 4) {
            result = fetchReleasePage(result.number + 1, deferWatched, window)
        }
        return result
    }

    private suspend fun fetchReleasePage(
        pageNumber: Int,
        deferWatched: Boolean,
        window: NewReleaseWindow?,
    ): FetchedPage = coroutineScope {
        val fetchedAt = clock()
        val selection = LostFilmBaseUrl.selection
        val server = selection.url
        val staged = window?.take(pageNumber)
        val htmlRequest = async(start = CoroutineStart.UNDISPATCHED) {
            if (staged != null) {
                val prepared = staged.await()
                if (prepared != null && LostFilmBaseUrl.selection === selection) return@async prepared
                // The user may already be going back by the time a failed speculative
                // request completes. Leave the cursor unchanged for a future forward step.
                if (!window.stillNeeded(selection)) throw CancellationException("Left forward paging")
            }
            anonymousHttpClient.fetchNewPage(pageNumber)
        }
        if (pageNumber > 1) window?.prepareAfter(pageNumber, selection) { next ->
            val cached = releaseDao.getPageMetadata(next)
            if (cached != null && clock() - cached.fetchedAt in 0 until NEW_RELEASES_ROOM_FRESH_MS &&
                releaseDao.getPageSummaries(next).firstOrNull()?.detailsUrl?.startsWith("$server/") == true
            ) null else anonymousHttpClient.prefetchNewPage(server, next)
        }
        val hasAuthenticatedSession = hasAuthenticatedSession()
        val sessionKey = if (hasAuthenticatedSession && deferWatched) feedSessionKey() else null
        val html = htmlRequest.await()
        val page = withContext(Dispatchers.Default) {
            listParser.parseNewReleasesPage(html, pageNumber, fetchedAt, hasAuthenticatedSession)
        }
        if (page.items.isEmpty() && (pageNumber == 1 || !page.hasReleaseList)) {
            throw IOException("Не удалось прочитать список новых релизов")
        }
        window?.recordLimit(selection, page.highestPageNumber)
        val releases = page.items.visibleReleases()
        val markers = if (SERIES_ONLY && page.watchMarkers.isNotEmpty()) {
            val seriesUrls = releases.mapTo(hashSetOf()) { it.detailsUrl }
            page.watchMarkers.filter { it.detailsUrl in seriesUrls }
        } else page.watchMarkers
        val itemsToPersist = if (deferWatched) preserveWatchedState(pageNumber, releases)
            else mergeWatchedState(pageNumber, releases, markers)
        val saved = releaseDao.replacePage(
            pageNumber = pageNumber,
            summaries = itemsToPersist.toSummaryEntities(),
            metadata = PageCacheMetadataEntity(
                pageNumber = pageNumber,
                fetchedAt = fetchedAt,
                itemCount = releases.size,
                hasNextPage = page.hasNextPage,
            ),
        )
        if (deferWatched && markers.isNotEmpty()) {
            pendingFeedWatch.put(pageNumber, FeedWatchBatch(server, pageNumber, fetchedAt, markers, sessionKey))
        }
        FetchedPage(number = pageNumber, items = saved.toSummaryModels(), hasNextPage = page.hasNextPage)
    }

    private suspend fun synchronizePendingFeedWatch(
        pageNumber: Int,
        items: List<ReleaseSummary>,
    ): Map<String, Boolean> {
        val batches = pendingFeedWatch.snapshot().values.filter { it.pageNumber <= pageNumber && it.server == BASE_URL }
        if (batches.isEmpty() || !hasAuthenticatedSession()) return emptyMap()
        val sessionKey = feedSessionKey()
        val current = items.associateBy { it.detailsUrl }
        val changed = mutableMapOf<String, Boolean>()
        // A later page takes over any marks interrupted by fast scrolling.
        for (batch in batches.sortedByDescending { it.pageNumber }) {
            if (batch.sessionKey != sessionKey) continue
            val markers = batch.markers.filter { marker ->
                current[marker.detailsUrl]?.let { item ->
                    item.pageNumber == batch.pageNumber && item.fetchedAt == batch.fetchedAt
                } == true
            }
            val remote = fetchWatchedStateByUrl(batch.pageNumber, markers, batch.server)
            if (batch.server != BASE_URL || !hasAuthenticatedSession() || feedSessionKey() != sessionKey) break
            for ((url, isWatched) in remote) {
                val item = current.getValue(url)
                if (item.isWatched != isWatched &&
                    releaseDao.reconcileSummaryWatched(url, item.fetchedAt, item.isWatched, isWatched) > 0
                ) changed[url] = isWatched
            }
            synchronized(pendingFeedWatch) {
                if (pendingFeedWatch.get(batch.pageNumber) == batch) pendingFeedWatch.remove(batch.pageNumber)
            }
        }
        return changed
    }

    private suspend fun fallbackPageState(
        pageNumber: Int,
        exception: Exception,
        enrich: Boolean = true,
    ): PageState {
        val now = clock()
        val cachedMetadata = releaseDao.getPageMetadata(pageNumber)

        if (cachedMetadata != null && now - cachedMetadata.fetchedAt < RETENTION_WINDOW_MS) {
            val cachedItems = releaseDao.getSummariesUpToPage(pageNumber).toSummaryModels().visibleReleases().withIndexedArtwork(preferLostFilm = true)
            return PageState.Content(
                pageNumber = pageNumber,
                items = cachedItems.enrichUnlessSkipped(enrich),
                hasNextPage = cachedMetadata.itemCount > 0,
                isStale = now - cachedMetadata.fetchedAt > FRESH_WINDOW_MS,
                pagingErrorMessage = if (pageNumber > 1) {
                    exception.message ?: "Unable to load page $pageNumber"
                } else {
                    null
                },
            )
        }

        if (pageNumber > 1) {
            val previousItems = releaseDao.getSummariesUpToPage(pageNumber - 1).toSummaryModels().visibleReleases().withIndexedArtwork(preferLostFilm = true)
            if (previousItems.isNotEmpty()) {
                return PageState.Content(
                    pageNumber = pageNumber - 1,
                    items = previousItems.enrichUnlessSkipped(enrich),
                    hasNextPage = true,
                    isStale = false,
                    pagingErrorMessage = exception.message ?: "Unable to load page $pageNumber",
                )
            }
        }

        return PageState.Error(
            pageNumber = pageNumber,
            message = exception.message ?: "Unable to load page $pageNumber",
        )
    }

    private suspend fun List<ReleaseSummary>.enrichUnlessSkipped(enrich: Boolean): List<ReleaseSummary> =
        if (enrich) {
            tmdbEnrichmentService.enrichSummaries(items = this, persistToCache = true, preferLostFilm = true)
        } else {
            this
        }


    private suspend fun cleanupExpiredDataIfNeeded() {
        val now = clock()
        if (now - lastCleanupAt < CLEANUP_INTERVAL_MS) {
            return
        }

        cleanupMutex.withLock {
            val lockedNow = clock()
            if (lockedNow - lastCleanupAt < CLEANUP_INTERVAL_MS) {
                return
            }
            val threshold = lockedNow - RETENTION_WINDOW_MS
            releaseDao.deleteExpiredData(threshold)
            // Маппинги TMDB лежат в своей таблице и до этого срока не удалялись
            // вообще: ключ там — season-level URL сериала, поэтому строки
            // накапливались месяцами и база росла без ограничения.
            // Собственный TTL маппинга (7 суток) истекает независимо, и просроченная
            // строка уже не переиспользуется — её можно удалять.
            tmdbPosterDao.deleteExpired(threshold)
            lastCleanupAt = lockedNow
        }
    }

    private fun ReleaseDetails.hasCompleteArtwork(): Boolean {
        return !needsMoviePoster() && posterUrl.isNotBlank() && !backdropUrl.isNullOrBlank()
    }

    private fun ReleaseDetails.hasDetailsOverview(): Boolean {
        return when (kind) {
            ReleaseKind.SERIES -> !episodeOverviewRu.isNullOrBlank()
            ReleaseKind.MOVIE -> !episodeOverviewRu.isNullOrBlank()
        }
    }

    private fun ReleaseDetails.hasDetailsHeroOverview(): Boolean {
        return kind != ReleaseKind.MOVIE || !movieOverviewRu.isNullOrBlank()
    }

    private fun ReleaseDetailsEntity.needsYearAwareMovieArtworkRefresh(): Boolean {
        return kind == ReleaseKind.MOVIE.name && fetchedAt < YEAR_AWARE_TMDB_MATCHING_MIN_FETCHED_AT_MS
    }

    private suspend fun mergeWatchedState(
        pageNumber: Int,
        parsedItems: List<com.kraat.lostfilmnewtv.data.model.ReleaseSummary>,
        markers: List<ReleaseWatchMarker>,
    ): List<com.kraat.lostfilmnewtv.data.model.ReleaseSummary> {
        val watchedStateByUrl = fetchWatchedStateByUrl(pageNumber, markers)
        val itemsWithRemoteState = parsedItems.map { item ->
            watchedStateByUrl[item.detailsUrl]
                ?.let { isWatched -> item.copy(isWatched = isWatched) }
                ?: item
        }

        return preserveWatchedState(
            pageNumber = pageNumber,
            parsedItems = itemsWithRemoteState,
            skipDetailsUrls = watchedStateByUrl.keys,
        )
    }

    private suspend fun fetchWatchedStateByUrl(
        pageNumber: Int,
        watchMarkers: List<ReleaseWatchMarker>,
        server: String = BASE_URL,
    ): Map<String, Boolean> {
        if (watchMarkers.isEmpty()) {
            return emptyMap()
        }

        val refererUrl = if (pageNumber <= 1) {
            "$server/new/"
        } else {
            "$server/new/page_$pageNumber"
        }
        // Watched-marker AJAX calls are per serial id, so cap them independently from TMDB work.
        val watchedIdsBySerialId = coroutineScope {
            watchMarkers
                .map { it.serialId }
                .distinct()
                .map { serialId ->
                    async {
                        watchedMarksSlots.withPermit {
                            serialId to try {
                                seasonEpisodesParser.parseWatchedEpisodeIds(
                                    httpClient.fetchSeasonWatchedEpisodeMarks(
                                        refererUrl = refererUrl,
                                        serialId = serialId,
                                    ),
                                )
                            } catch (e: IOException) {
                                Log.w(TAG, "Failed to fetch watched marks for new releases page", e)
                                null
                            }
                        }
                    }
                }
                .awaitAll()
                .toMap()
        }

        return watchMarkers.mapNotNull { marker ->
            watchedIdsBySerialId[marker.serialId]?.let { watchedIds ->
                marker.detailsUrl to watchedIds.contains(marker.episodeId)
            }
        }.toMap()
    }

    private suspend fun preserveWatchedState(
        pageNumber: Int,
        parsedItems: List<com.kraat.lostfilmnewtv.data.model.ReleaseSummary>,
        skipDetailsUrls: Set<String> = emptySet(),
    ): List<com.kraat.lostfilmnewtv.data.model.ReleaseSummary> {
        val existingWatchedByUrl = releaseDao.getPageSummaries(pageNumber)
            .associate { entity -> entity.detailsUrl to entity.isWatched }
        return parsedItems.map { item ->
            if (item.detailsUrl !in skipDetailsUrls && existingWatchedByUrl[item.detailsUrl] == true) {
                item.copy(isWatched = true)
            } else {
                item
            }
        }
    }

    private suspend fun parseDetails(
        html: String,
        detailsUrl: String,
        fetchedAt: Long,
    ): ReleaseDetails {
        val summaryKind = releaseDao.getSummary(detailsUrl)?.kind
        val resolvedKind = when {
            summaryKind != null -> ReleaseKind.valueOf(summaryKind)
            detailsUrl.contains("/movies/") -> ReleaseKind.MOVIE
            else -> ReleaseKind.SERIES
        }

        return withContext(Dispatchers.Default) {
            when (resolvedKind) {
                ReleaseKind.SERIES -> detailsParser.parseSeries(html, detailsUrl, fetchedAt)
                ReleaseKind.MOVIE -> detailsParser.parseMovie(html, detailsUrl, fetchedAt)
            }
        }
    }

    private suspend fun enrichWithTorrentLinks(
        details: ReleaseDetails,
        reportNetworkFailure: Boolean = false,
    ): ReleaseDetails {
        val episodeId = details.playEpisodeId ?: return details
        val key = PlaybackKey(SessionPageKey(details.detailsUrl, feedSessionKey()), episodeId)
        val cached = playbackOptions.get(key)
        if (cached != null && clock() - cached.checkedAt in 0 until PLAYBACK_CACHE_MS) {
            return details.copy(torrentLinks = cached.links)
        }
        val empty = details.copy(torrentLinks = emptyList())
        return try {
            val links = fetchPlaybackOptions(episodeId)
            if (key.page.sessionKey != feedSessionKey()) throw IOException("Playback session changed")
            playbackOptions.put(key, PlaybackOptions(links, clock()))
            empty.copy(torrentLinks = links)
        } catch (e: IOException) {
            if (reportNetworkFailure) throw e
            Log.w(TAG, "Failed to get playback options")
            empty
        }
    }

    private suspend fun fetchPlaybackOptions(episodeId: String): List<TorrentLink> {
        // A signed /V/ page is a short-lived navigation step, never a playable source.
        // Renew it once on a failed or expired options page, without retrying a valid SD-only list.
        repeat(2) { attempt ->
            val html = httpClient.fetchTorrentRedirect(episodeId)
            val links = detailsParser.parseTorrentLinks(html)
            val redirect = links.singleOrNull()?.takeIf {
                it.url.contains("/V/?")
            }
            val options = if (redirect == null) {
                links
            } else {
                val page = try {
                    httpClient.fetchTorrentPage(redirect.url)
                } catch (error: IOException) {
                    if (attempt == 0) return@repeat
                    throw error
                }
                if (page.contains("Контент недоступен на территории", ignoreCase = true)) {
                    throw RegionalRestriction()
                }
                detailsParser.parseTorrentLinks(page)
            }
            val playable = options.filterNot { it.url.contains("/V/?") }
            if (playable.isNotEmpty()) return playable
            if (redirect == null) {
                throw IOException("LostFilm did not return recognizable playback options")
            }
        }
        throw IOException("LostFilm playback options expired")
    }

    private suspend fun refreshCachedTorrentLinksIfNeeded(
        details: ReleaseDetails,
        reportNetworkFailure: Boolean = false,
    ): ReleaseDetails {
        val empty = details.copy(torrentLinks = emptyList())
        if (!hasAuthenticatedSession()) return empty
        val refreshed = if (details.playEpisodeId == null) {
            val html = try {
                httpClient.fetchDetails(resolveUrl(details.detailsUrl))
            } catch (error: IOException) {
                if (reportNetworkFailure) throw error
                return empty
            }
            val episodeId = detailsParser.parsePlayEpisodeId(html) ?: return empty
            empty.copy(playEpisodeId = episodeId).also { releaseDao.upsertDetails(it.toEntity()) }
        } else empty
        return enrichWithTorrentLinks(refreshed, reportNetworkFailure)
    }

    private suspend fun enrichWithSummaryEpisodeTitle(details: ReleaseDetails): ReleaseDetails {
        if (
            details.kind != ReleaseKind.SERIES ||
            (!details.episodeTitleRu.isNullOrBlank() && !details.episodeOverviewRu.isNullOrBlank())
        ) {
            return details
        }

        val summary = releaseDao.getSummary(details.detailsUrl) ?: return details

        return details.copy(
            episodeTitleRu = details.episodeTitleRu
                ?: summary.episodeTitleRu?.takeIf { it.isNotBlank() },
            episodeOverviewRu = details.episodeOverviewRu
                ?: summary.episodeOverviewRu?.takeIf { it.isNotBlank() },
            episodeOverviewSource = details.episodeOverviewSource
                ?: summary.episodeOverviewSource?.takeIf { it.isNotBlank() },
        )
    }

    private suspend fun refreshFavoriteMetadataIfNeeded(details: ReleaseDetails): ReleaseDetails {
        val needsFavoriteMetadata = hasAuthenticatedSession() &&
            (details.favoriteTargetId == null || details.isFavorite == null)
        val needsSeriesStatus = details.kind == ReleaseKind.SERIES && details.seriesStatusRu.isNullOrBlank()

        if (!needsFavoriteMetadata && !needsSeriesStatus) {
            return details
        }

        val metadataPageUrls = favoriteMetadataPageUrls(details.detailsUrl, details.kind)

        var enriched = details
        for (metadataPageUrl in metadataPageUrls) {
            val metadataHtml = try {
                httpClient.fetchDetails(metadataPageUrl)
            } catch (e: IOException) {
                Log.w(TAG, "Failed to fetch favorite metadata page", e)
                continue
            }
            enriched = enriched.withSeriesStatus(detailsParser.parseSeriesStatus(metadataHtml))
            if (needsFavoriteMetadata) {
                val favoriteMetadata = detailsParser.parseFavoriteMetadata(metadataHtml)
                if (favoriteMetadata != null) {
                    enriched = enriched.withFavoriteMetadata(favoriteMetadata)
                    break
                }
            } else {
                break
            }
        }
        if (enriched != details) {
            releaseDao.upsertDetails(enriched.toEntity())
        }
        return enriched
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


    private fun ReleaseDetails.withFavoriteMetadata(
        favoriteMetadata: FavoriteMetadata,
    ): ReleaseDetails {
        return copy(
            favoriteTargetId = favoriteMetadata.targetId,
            favoriteTargetKind = favoriteMetadata.targetKind,
            isFavorite = favoriteMetadata.isFavorite,
        )
    }

    private fun ReleaseDetails.withSeriesStatus(seriesStatusRu: String?): ReleaseDetails {
        return if (seriesStatusRu.isNullOrBlank()) {
            this
        } else {
            copy(seriesStatusRu = seriesStatusRu)
        }
    }

    private fun seriesRootUrl(detailsUrl: String): String? {
        val normalizedDetailsUrl = resolveUrl(detailsUrl).trimEnd('/')
        val match = seriesRootUrlRegex().matchEntire(normalizedDetailsUrl) ?: return null
        return "$BASE_URL/series/${match.groupValues[1]}/"
    }

    private fun fallbackSeriesTitle(seriesRootUrl: String): String {
        return seriesRootUrl
            .removePrefix("$BASE_URL/series/")
            .trim('/')
            .replace('_', ' ')
            .normalizeText()
    }

}

private fun String.normalizeSearchQuery(): String = normalizeText().replace(searchWhitespaceRegex, " ")


private class CardRequestLocks {
    private class Entry(val mutex: Mutex = Mutex(), var callers: Int = 0)

    private val entries = mutableMapOf<String, Entry>()

    suspend fun <T> withLock(url: String, request: suspend () -> T): T {
        val entry = synchronized(entries) {
            entries.getOrPut(url) { Entry() }.also { it.callers++ }
        }
        try {
            return entry.mutex.withLock { request() }
        } finally {
            synchronized(entries) {
                if (--entry.callers == 0) entries.remove(url)
            }
        }
    }
}
