package com.kraat.lostfilmnewtv.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kraat.lostfilmnewtv.data.db.FavoriteReleaseCacheEntity
import com.kraat.lostfilmnewtv.data.db.FavoriteReleaseCacheMetadataEntity
import com.kraat.lostfilmnewtv.data.db.LostFilmDatabase
import com.kraat.lostfilmnewtv.data.db.PageCacheMetadataEntity
import com.kraat.lostfilmnewtv.data.db.ReleaseDao
import com.kraat.lostfilmnewtv.data.db.ReleaseSummaryEntity
import com.kraat.lostfilmnewtv.data.db.ReleaseDetailsEntity
import com.kraat.lostfilmnewtv.data.db.TmdbPosterDao
import com.kraat.lostfilmnewtv.data.db.TmdbPosterMappingEntity
import com.kraat.lostfilmnewtv.data.model.CatalogSort
import com.kraat.lostfilmnewtv.data.model.FavoriteMutationResult
import com.kraat.lostfilmnewtv.data.model.FavoriteReleasesResult
import com.kraat.lostfilmnewtv.data.model.FavoriteSeriesResult
import com.kraat.lostfilmnewtv.data.model.LostFilmSearchItem
import com.kraat.lostfilmnewtv.data.model.FavoriteTargetKind
import com.kraat.lostfilmnewtv.data.model.FavoriteToggleNetworkResult
import com.kraat.lostfilmnewtv.data.model.PageState
import com.kraat.lostfilmnewtv.data.model.ReleaseDetails
import com.kraat.lostfilmnewtv.data.model.ReleaseKind
import com.kraat.lostfilmnewtv.data.model.SeriesGuide
import com.kraat.lostfilmnewtv.data.model.TmdbImageUrls
import com.kraat.lostfilmnewtv.data.network.LostFilmHttpClient
import com.kraat.lostfilmnewtv.data.network.TmdbPosterClient
import com.kraat.lostfilmnewtv.data.parser.BASE_URL
import com.kraat.lostfilmnewtv.data.parser.LostFilmDetailsParser
import com.kraat.lostfilmnewtv.data.parser.LostFilmFavoriteSeriesParser
import com.kraat.lostfilmnewtv.data.parser.LostFilmListParser
import com.kraat.lostfilmnewtv.data.parser.LostFilmSeasonEpisodesParser
import com.kraat.lostfilmnewtv.data.parser.fixture
import com.kraat.lostfilmnewtv.data.poster.CatalogPosterIndex
import com.kraat.lostfilmnewtv.data.model.SeriesStatus
import com.kraat.lostfilmnewtv.data.poster.TmdbPosterResolver
import com.kraat.lostfilmnewtv.data.poster.TmdbPosterResolverImpl
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.take
import com.kraat.lostfilmnewtv.data.repository.FavoritesRepository
import com.kraat.lostfilmnewtv.data.repository.FavoritesRepositoryImpl
import com.kraat.lostfilmnewtv.data.poster.TmdbEnrichmentService
import com.kraat.lostfilmnewtv.data.poster.TmdbEnrichmentServiceImpl
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val NOW = 1_773_576_000_000L
private const val SIX_HOURS_MS = 6 * 60 * 60 * 1000L
private const val SEVEN_DAYS_MS = 7 * 24 * 60 * 60 * 1000L

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LostFilmRepositoryTest {
    @Test
    fun previewNewReleasesFilterMoviesAndOpenSelectedEpisodeWithoutNetwork() = runTest {
        val repo = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = { kotlinx.coroutines.awaitCancellation() },
        )
        val preview = com.kraat.lostfilmnewtv.SERIES_ONLY
        val page = repo.observePage(1).first() as PageState.Content
        assertEquals(!preview, page.items.any { it.kind == ReleaseKind.MOVIE })
        val selected = page.items.first { "/9-1-1/" in it.detailsUrl }
        val root = selected.detailsUrl.substringBefore("season_")
        val expected = checkNotNull(null.forRelease(root, selected))
        assertEquals(9, expected.seasons.single().seasonNumber)
        assertEquals(13, expected.seasons.single().episodes.single().episodeNumber)
        assertEquals(expected, expected.forRelease(root, selected))
        if (preview) {
            val result = withContext(Dispatchers.IO) {
                kotlinx.coroutines.withTimeout(1500L) { repo.observeSeriesGuide(selected.detailsUrl).first() }
            }
            assertEquals(expected, (result as SeriesGuideResult.Success).guide)
            val cached = repo.observePage(1).first() as PageState.Content
            assertTrue(cached.items.all { it.kind == ReleaseKind.SERIES })
        }
    }

    @Test
    fun previewReleaseDoesNotMixShowsOrSeasonPacks() = runTest {
        val repo = createRepository(pageHandler = { fixture("new-page-1.html") })
        val page = repo.observePage(1).first() as PageState.Content
        val item = page.items.first { "/9-1-1/" in it.detailsUrl }
        val root = item.detailsUrl.substringBefore("season_")
        assertNull(null.forRelease(root, item.copy(availabilityLabel = "Скоро")))
        assertNull(null.forRelease(root, item.copy(kind = ReleaseKind.MOVIE)))
        assertNull(null.forRelease(root + "other/", item))
        assertNull(null.forRelease(root, item.copy(detailsUrl = root + "season_9/episode_999/", episodeNumber = 999)))
    }

    private lateinit var database: LostFilmDatabase
    private lateinit var releaseDao: ReleaseDao
    private lateinit var tmdbPosterDao: TmdbPosterDao
    private lateinit var favoritesRepository: FavoritesRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            LostFilmDatabase::class.java,
        )
            .allowMainThreadQueries()
            .build()
        releaseDao = database.releaseDao()
        tmdbPosterDao = database.tmdbPosterDao()
    }

    @After
    fun tearDown() {
        if (this::database.isInitialized) {
            database.close()
        }
    }

    @Test
    fun observeMovies_reopensSavedCardsBeforeNetworkAndThenRefreshesTheCatalog() = runTest {
        val html = fixture("movies-rail.html")
        val cache = CatalogPageCache(ApplicationProvider.getApplicationContext())
        cache.clear()
        val firstVisit = createRepository(
            pageHandler = { error("Unexpected new releases request") },
            detailsHandler = { html },
            catalogPageCache = cache,
        )
        val stored = firstVisit.observeMovies(1).toList().filterIsInstance<PageState.Content>().last()
        val previousTitle = stored.items.first().titleRu
        val updatedTitle = "Обновлённое название"
        var networkCalls = 0
        val repeatVisit = createRepository(
            pageHandler = { error("Unexpected new releases request") },
            detailsHandler = {
                networkCalls++
                html.replace(previousTitle, updatedTitle)
            },
            catalogPageCache = CatalogPageCache(ApplicationProvider.getApplicationContext()),
        )
        val immediate = repeatVisit.observeMovies(1).first() as PageState.Content

        assertEquals(0, networkCalls)
        assertTrue(immediate.isStale)
        assertFalse(immediate.hasNextPage)
        assertEquals(stored.items, immediate.items)

        val emissions = repeatVisit.observeMovies(1).toList().filterIsInstance<PageState.Content>()
        assertEquals(1, networkCalls)
        assertEquals(previousTitle, emissions.first().items.first().titleRu)
        assertEquals(updatedTitle, emissions.last().items.first().titleRu)
        assertFalse(emissions.last().isStale)

        val alternateSort = repeatVisit.observeMovies(1, CatalogSort.Alphabetical).first() as PageState.Content
        assertFalse(alternateSort.isStale)
    }

    @Test
    fun seriesCatalogUsesVerticalOverrideInSavedAndFreshCards() = runTest {
        val cache = CatalogPageCache(ApplicationProvider.getApplicationContext())
        cache.clear()
        val json = """{"data":[{"title":"Бухта вдов","link":"/series/Widows_Bay","has_image":true,"img":"/Static/Images/1133/Posters/image.jpg"}]}"""
        val firstVisit = createRepository(
            pageHandler = { error("Unexpected new releases request") },
            detailsHandler = { json },
            catalogPageCache = cache,
        )
        firstVisit.observeSeriesCatalog(1).toList()
        val oldCard = requireNotNull(cache.read(ReleaseKind.SERIES, BASE_URL, NOW)).items.single()
        assertTrue(oldCard.posterUrl.endsWith("/Posters/image.jpg"))

        val portrait = "https://is1-ssl.mzstatic.com/image/thumb/widows/400x710nr-60.jpg"
        val reopened = createRepository(
            pageHandler = { error("Unexpected new releases request") },
            detailsHandler = { json },
            catalogPageCache = cache,
            catalogPosterIndex = CatalogPosterIndex {
                """{"entries":{"/series/Widows_Bay":{"tmdbId":1,"posterPath":"/poster.jpg","alternatePortraitUrl":"$portrait"}}}"""
            },
        )
        val pages = reopened.observeSeriesCatalog(1).toList().filterIsInstance<PageState.Content>()
        assertTrue(pages.first().isStale)
        assertFalse(pages.last().isStale)
        assertTrue(pages.all { it.items.single().posterUrl == portrait })
    }

    @Test
    fun catalogCacheSeparatesMirrorsAndExpiresAndDoesNotRestoreClearedRequests() = runTest {
        val cache = CatalogPageCache(ApplicationProvider.getApplicationContext())
        cache.clear()
        val items = LostFilmListParser().parse(fixture("movies-rail.html"), 1, NOW)
        val snapshot = CatalogPageCache.Snapshot(BASE_URL, NOW, items)
        val generation = cache.generation()
        cache.write(ReleaseKind.MOVIE, snapshot, generation)

        assertEquals(snapshot, cache.read(ReleaseKind.MOVIE, BASE_URL, NOW))
        assertEquals(null, cache.read(ReleaseKind.SERIES, BASE_URL, NOW))
        assertEquals(null, cache.read(ReleaseKind.MOVIE, "https://other.example.test", NOW))
        assertEquals(null, cache.read(ReleaseKind.MOVIE, BASE_URL, NOW + SEVEN_DAYS_MS))

        cache.clear()
        cache.write(ReleaseKind.MOVIE, snapshot, generation)
        assertEquals(null, cache.read(ReleaseKind.MOVIE, BASE_URL, NOW))
    }

    @Test
    fun observeMovies_firstEmissionIncludesRecentPosterMappingsInCatalogOrder() = runTest {
        val html = fixture("movies-rail.html").withoutNativeArtwork()
        val date = 1_790_000_000_000L
        val parsed = LostFilmListParser().parse(html, pageNumber = 1, fetchedAt = date)
        val poster = "https://image.tmdb.org/t/p/w780/cached-poster.jpg"
        for ((index, fetchedAt) in listOf(0 to date, 1 to date - SEVEN_DAYS_MS - 1)) {
            tmdbPosterDao.upsert(TmdbPosterMappingEntity.create(
                detailsUrl = parsed[index].detailsUrl.trimEnd('/'),
                tmdbId = index + 1,
                tmdbType = "MOVIE",
                posterUrl = poster,
                backdropUrl = "https://image.tmdb.org/t/p/w1280/cached-backdrop.jpg",
                fetchedAt = fetchedAt,
            ))
        }
        val client = TmdbPosterClient(
            OkHttpClient.Builder().addInterceptor { error("The first page should not wait for TMDB") }.build(),
            "test",
        )
        val repository = createRepository(
            pageHandler = { error("Unexpected new releases request") },
            detailsHandler = { html },
            tmdbResolver = TmdbPosterResolverImpl(client, tmdbPosterDao, clock = { date }),
        )

        val firstPage = repository.observeMovies(1).first() as PageState.Content

        assertEquals(parsed.map { it.detailsUrl }, firstPage.items.map { it.detailsUrl })
        assertEquals(poster, firstPage.items[0].posterUrl)
        assertEquals("", firstPage.items[1].posterUrl)
    }

    @Test
    fun observeMovies_showsBundledCardsBeforeLoadingLivePosters() = runTest {
        var fetched = false
        val html = fixture("movies-rail.html")
        val repository = createRepository(
            pageHandler = { error("Unexpected new releases request") },
            detailsHandler = {
                fetched = true
                html
            },
            catalogPosterIndex = CatalogPosterIndex {
                """{"generatedAt":$NOW,"movies":[{"path":"/movies/Bundled","title":"Снимок"}],"entries":{"/movies/Bundled":{"tmdbId":12,"posterPath":"/poster.jpg"}}}"""
            },
        )

        val snapshot = repository.observeMovies(1).first() as PageState.Content

        assertFalse(fetched)
        assertTrue(snapshot.isStale)
        assertFalse(snapshot.hasNextPage)
        assertEquals("Снимок", snapshot.items.single().titleRu)
        assertEquals("https://image.tmdb.org/t/p/w780/poster.jpg", snapshot.items.single().posterUrl)

        val live = repository.observeMovies(1).take(2).toList().last() as PageState.Content
        assertTrue(fetched)
        assertFalse(live.isStale)
        assertEquals(LostFilmListParser().parse(html, 1).map { it.posterUrl }, live.items.map { it.posterUrl })
        assertTrue(live.items.all { it.posterUrl.contains("/Static/Images/") })
    }

    @Test
    fun observeSeries_showsBundledCardsBeforeLoadingOnlyTheDefaultFirstPage() = runTest {
        var fetches = 0
        val repository = createRepository(
            pageHandler = { error("Unexpected new releases request") },
            detailsHandler = {
                fetches++
                """{"result":"ok","data":[{"title":"Свежий сериал","link":"/series/Live"}]}"""
            },
            catalogPosterIndex = CatalogPosterIndex {
                """{"generatedAt":$NOW,"series":[{"path":"/series/Bundled","title":"Снимок"}]}"""
            },
        )

        val snapshot = repository.observeSeriesCatalog(1, CatalogSort.Added, SeriesStatus.All).first() as PageState.Content
        assertEquals(0, fetches)
        assertTrue(snapshot.isStale)
        assertEquals("Снимок", snapshot.items.single().titleRu)

        val live = repository.observeSeriesCatalog(1, CatalogSort.Added, SeriesStatus.All)
            .take(2).toList().last() as PageState.Content
        assertFalse(live.isStale)
        assertEquals("Свежий сериал", live.items.single().titleRu)

        val filtered = repository.observeSeriesCatalog(1, CatalogSort.Added, SeriesStatus.Ongoing).first() as PageState.Content
        val next = repository.observeSeriesCatalog(2, CatalogSort.Added, SeriesStatus.All).first() as PageState.Content
        assertFalse(filtered.isStale)
        assertFalse(next.isStale)
        assertEquals(3, fetches)
    }

    @Test
    fun expiredSeriesSnapshotStartsWithoutNetworkThenYieldsToLiveCatalog() = runTest {
        val old = NOW - 3 * SEVEN_DAYS_MS
        var requests = 0
        val repository = createRepository(
            pageHandler = { error("Unexpected new releases request") },
            detailsHandler = {
                requests++
                """{"result":"ok","data":[{"title":"Новый","link":"/series/Live"}]}"""
            },
            catalogPosterIndex = CatalogPosterIndex {
                """{"generatedAt":$old,"series":[{"path":"/series/Old","title":"Сериал","imageId":42,"availability":"Скоро"}]}"""
            },
        )

        val preview = repository.observeSeriesCatalog(1).first() as PageState.Content
        assertEquals(0, requests)
        assertTrue(preview.isStale)
        assertFalse(preview.hasNextPage)
        val item = preview.items.single()
        assertEquals("$BASE_URL/Static/Images/42/Posters/image.jpg", item.posterUrl)
        assertEquals("$BASE_URL/Static/Images/42/Posters/poster.jpg", item.backdropUrl)
        assertEquals(old, item.fetchedAt)
        assertNull(item.availabilityLabel)

        val fresh = repository.observeSeriesCatalog(1).take(2).toList().last() as PageState.Content
        assertEquals(1, requests)
        assertFalse(fresh.isStale)
        assertEquals("Новый", fresh.items.single().titleRu)
    }

    @Test
    fun observeMovies_emitsRefreshErrorAfterBundledCardsWhenOffline() = runTest {
        val repository = createRepository(
            pageHandler = { error("Unexpected new releases request") },
            detailsHandler = { throw IOException("offline") },
            catalogPosterIndex = CatalogPosterIndex {
                """{"generatedAt":$NOW,"movies":[{"path":"/movies/Bundled","title":"Снимок"}]}"""
            },
        )

        val emissions = repository.observeMovies(1).toList()
        assertTrue((emissions.first() as PageState.Content).isStale)
        assertEquals("offline", (emissions.last() as PageState.Error).message)
    }

    @Test
    fun observeMovies_prefersAnIndexedPortraitAndKeepsTheBackdrop() = runTest {
        val html = fixture("movies-rail.html")
        val parsed = LostFilmListParser().parse(html, pageNumber = 1, fetchedAt = NOW)
        val index = CatalogPosterIndex {
            """{"entries":{"/movies/Hopeu":{"tmdbId":12,"posterPath":"/hope-portrait.jpg"}}}"""
        }
        val repository = createRepository(
            pageHandler = { error("Unexpected new releases request") },
            detailsHandler = { html },
            tmdbResolver = TmdbPosterResolverImpl(null, tmdbPosterDao, catalogPosterIndex = index),
            catalogPosterIndex = index,
        )

        val page = repository.observeMovies(1).first() as PageState.Content

        assertEquals("https://image.tmdb.org/t/p/w780/hope-portrait.jpg", page.items.first().posterUrl)
        assertEquals(parsed.first().backdropUrl, page.items.first().backdropUrl)
        assertEquals(parsed[1].posterUrl, page.items[1].posterUrl)
    }

    @Test
    fun staleCacheWithinRetention_isReturnedWithStaleFlag() = runTest {
        seedPage(pageNumber = 1, fetchedAt = NOW - SIX_HOURS_MS - 2_000L)
        val repository = createRepository(
            pageHandler = { throw IOException("offline") },
            tmdbResolver = PosterTmdbResolver(),
        )

        val result = repository.loadPage(1)

        assertTrue(result is PageState.Content)
        result as PageState.Content
        assertTrue(result.isStale)
        assertEquals("9-1-1", result.items.first().titleRu)
        assertTrue(
            "loadPage обогащает кэш перед возвратом",
            result.items.all { it.posterUrl.isNotBlank() },
        )
    }

    @Test
    fun expiredCacheOlderThanSevenDays_isDeletedAndNotReturned() = runTest {
        seedPage(pageNumber = 1, fetchedAt = NOW - SEVEN_DAYS_MS - 2_000L)
        val repository = createRepository(
            pageHandler = { throw IOException("offline") },
        )

        val result = repository.loadPage(1)

        assertTrue(result is PageState.Error)
        assertTrue(releaseDao.getPageSummaries(1).isEmpty())
        assertTrue(releaseDao.getPageMetadata(1) == null)
    }

    @Test
    fun expiredTmdbPosterMappingsAreSweptAlongWithReleaseCache() = runTest {
        // Маппинги TMDB живут в отдельной таблице, и про TTL у них свой: запись
        // просела по own isExpired и в сеть бы уже не пошла. Но чистка касалась
        // только таблиц релизов, поэтому строки копились месяцами.
        // Ключ маппинга — season-level URL, а не адрес страницы, так что
        // удалить их иначе, чем по fetchedAt, нечем.
        val expiredKey = "https://www.lostfilm.today/series/Expired/season_1/"
        val freshKey = "https://www.lostfilm.today/series/Fresh/season_1/"
        tmdbPosterDao.upsert(
            TmdbPosterMappingEntity.create(
                detailsUrl = expiredKey,
                tmdbId = 1,
                tmdbType = "TV",
                posterUrl = "https://image.tmdb.org/expired.jpg",
                backdropUrl = "https://image.tmdb.org/expired-backdrop.jpg",
                fetchedAt = NOW - SEVEN_DAYS_MS - 2_000L,
            ),
        )
        tmdbPosterDao.upsert(
            TmdbPosterMappingEntity.create(
                detailsUrl = freshKey,
                tmdbId = 2,
                tmdbType = "TV",
                posterUrl = "https://image.tmdb.org/fresh.jpg",
                backdropUrl = "https://image.tmdb.org/fresh-backdrop.jpg",
                fetchedAt = NOW - SIX_HOURS_MS,
            ),
        )
        val repository = createRepository(
            pageHandler = { throw IOException("offline") },
        )

        repository.loadPage(1)

        assertTrue("Просроченный маппинг должен быть удалён", tmdbPosterDao.getByDetailsUrl(expiredKey) == null)
        assertTrue("Свежий маппинг нельзя трогать", tmdbPosterDao.getByDetailsUrl(freshKey) != null)
    }

    private fun previewIndex(at: Long = NOW): CatalogPosterIndex {
        val guest = LostFilmListParser().parse(fixture("new-page-1.html"), 1, at)
            .first { "/series/9-1-1/" in it.detailsUrl }
            .copy(titleRu = "Local", isWatched = true)
        return CatalogPosterIndex(readRow = {
            kotlinx.serialization.json.Json.encodeToString(listOf(guest))
        }) { "{}" }
    }

    @Test
    fun recentTailNeedsAnOrderedOverlapAndCannotSupplyWatchedMarksOrDuplicates() {
        val template = LostFilmListParser().parse(fixture("new-page-1.html"), 1, NOW)
            .first { "/series/9-1-1/" in it.detailsUrl }
        fun episode(show: String, number: Int = 1) = template.copy(
            detailsUrl = "https://www.lostfilm.tv/series/$show/season_1/episode_$number/",
            isWatched = true,
        )
        val rows = listOf(episode("A"), episode("B"), episode("C"), episode("D"), episode("A", 2))
        val index = CatalogPosterIndex(readRecent = {
            kotlinx.serialization.json.Json.encodeToString(rows)
        }) { "{}" }
        val live = rows.take(3).map { it.copy(detailsUrl = it.detailsUrl.replace(".tv/", ".today/")) }
        val item = index.recentTail(live, NOW).single()
        assertTrue(item.detailsUrl.endsWith("/series/D/season_1/episode_1/"))
        assertTrue(item.detailsUrl.startsWith(com.kraat.lostfilmnewtv.data.parser.LostFilmBaseUrl.get() + "/"))
        assertEquals(item.detailsUrl, item.id)
        assertFalse(item.isWatched)
        assertTrue(index.recentTail(live.takeLast(2), NOW).isEmpty())
        assertTrue(index.recentTail(listOf(live[1], live[0], live[2]), NOW).isEmpty())
        assertTrue(index.recentTail(live, NOW - 1).isEmpty())
        assertTrue(index.recentTail(live, NOW + 15L * 86400000).isEmpty())
        assertTrue(index.recentTail(rows, NOW).isEmpty())
        assertTrue(CatalogPosterIndex(readRecent = { "broken" }) { "{}" }.recentTail(live, NOW).isEmpty())
    }

    @Test
    fun firstRowIsOnlyAPreviewAndCannotReplaceOrMarkTheLiveFeed() = runTest {
        var requests = 0
        val repository = createRepository(
            pageHandler = { requests++; fixture("new-page-1.html") },
            catalogPosterIndex = previewIndex(),
        )
        val preview = repository.observePage(1).first() as PageState.Content
        assertTrue(preview.isStale)
        assertFalse(preview.hasNextPage)
        assertEquals("Local", preview.items.single().titleRu)
        assertFalse(preview.items.single().isWatched)
        assertTrue(releaseDao.getSummariesUpToPage(1).isEmpty())
        assertEquals(0, requests)
        val live = repository.observePage(1).take(2).toList().last() as PageState.Content
        assertFalse(live.isStale)
        assertTrue(live.items.none { it.titleRu == "Local" })
        val cached = repository.observePage(1).first() as PageState.Content
        assertFalse(cached.isStale)
        assertEquals(live.items.first().detailsUrl, cached.items.first().detailsUrl)
        assertEquals(1, requests)
    }

    @Test
    fun firstRowSkipsExpiredFutureMalformedAndSignedInPreviews() = runTest {
        assertTrue(previewIndex(NOW - 49L * 3600000).newReleasePreview(NOW).isEmpty())
        assertTrue(previewIndex(NOW + 1).newReleasePreview(NOW).isEmpty())
        assertTrue(CatalogPosterIndex(readRow = { "broken" }) { "{}" }.newReleasePreview(NOW).isEmpty())
        val repo = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            catalogPosterIndex = previewIndex(),
            isAuthenticated = true,
        )
        val result = repo.observePage(1).first() as PageState.Content
        assertFalse(result.isStale)
        assertTrue(result.items.none { it.titleRu == "Local" })
    }

    @Test
    fun observePage_skipsNetwork_whenRoomCacheIsFresh() = runTest {
        // Seed Room with cache fetched 5 minutes ago — within 10-min TTL.
        seedPage(pageNumber = 1, fetchedAt = NOW - 5 * 60 * 1000L)
        val repository = createRepository(
            // Network handler would error if called.
            pageHandler = { error("Fresh Room cache should prevent network request") },
        )

        val emissions = repository.observePage(1).toList()

        assertEquals(1, emissions.size)
        val result = emissions.single() as PageState.Content
        assertFalse(result.isStale)
        assertEquals("9-1-1", result.items.first().titleRu)
    }

    @Test
    fun observePage_usesIndexedPortraitOnFirstEmissionFromFreshRoomCache() = runTest {
        val fetchedAt = NOW - 60_000
        val episode = LostFilmListParser().parse(fixture("new-page-1.html"), 1, fetchedAt)
            .first { "/series/9-1-1/" in it.detailsUrl }
            .copy(posterUrl = "", backdropUrl = "https://www.lostfilm.today/Static/Images/362/Posters/poster.jpg")
        releaseDao.replacePage(
            pageNumber = 1,
            summaries = listOf(ReleaseSummaryEntity.fromModel(episode)),
            metadata = PageCacheMetadataEntity(1, fetchedAt, 1, false),
        )
        val index = CatalogPosterIndex {
            """{"entries":{"/series/9-1-1":{"tmdbId":12,"posterPath":"/hope-portrait.jpg"}}}"""
        }
        val repository = createRepository(
            pageHandler = { error("Fresh Room cache should prevent a LostFilm request") },
            catalogPosterIndex = index,
        )

        val episodeFromCache = (repository.observePage(1).first() as PageState.Content).items.single()

        assertEquals("https://image.tmdb.org/t/p/w780/hope-portrait.jpg", episodeFromCache.posterUrl)
        assertEquals(episode.backdropUrl, episodeFromCache.backdropUrl)
    }

    @Test
    fun observePage_replacesCachedLostFilmBannerWithIndexedTmdbFrame() = runTest {
        val fetchedAt = NOW - 60_000
        val episode = LostFilmListParser().parse(fixture("new-page-1.html"), 1, fetchedAt)
            .first { "/series/9-1-1/" in it.detailsUrl }
            .copy(posterUrl = "", backdropUrl = "https://www.lostfilm.today/Static/Images/362/Posters/poster.jpg")
        releaseDao.replacePage(
            pageNumber = 1,
            summaries = listOf(ReleaseSummaryEntity.fromModel(episode)),
            metadata = PageCacheMetadataEntity(1, fetchedAt, 1, false),
        )
        val index = CatalogPosterIndex {
            """{"entries":{"/series/9-1-1":{"tmdbId":12,"posterPath":"/hope-portrait.jpg","backdropPath":"/hope-frame.jpg"}}}"""
        }
        val repository = createRepository(
            pageHandler = { error("Fresh Room cache should prevent a LostFilm request") },
            catalogPosterIndex = index,
        )

        val episodeFromCache = (repository.observePage(1).first() as PageState.Content).items.single()

        assertEquals("https://image.tmdb.org/t/p/w1280/hope-frame.jpg", episodeFromCache.backdropUrl)
    }

    @Test
    fun observePage_hitsNetwork_whenRoomCacheIsStale() = runTest {
        // Seed Room with cache fetched 15 minutes ago — outside 10-min TTL.
        seedPage(pageNumber = 1, fetchedAt = NOW - 15 * 60 * 1000L)
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
        )

        val emissions = repository.observePage(1).toList()

        // Expect 2 emissions: stale Room cache, then fresh network result.
        assertEquals(2, emissions.size)
        assertTrue((emissions[0] as PageState.Content).isStale)
        assertFalse((emissions[1] as PageState.Content).isStale)
    }

    @Test
    fun observePage_unrecognizedResponsePreservesStoredPage() = runTest {
        seedPage(pageNumber = 1, fetchedAt = NOW - SEVEN_DAYS_MS / 2)
        val cached = releaseDao.getPageSummaries(1)
        val metadata = releaseDao.getPageMetadata(1)
        val repository = createRepository(pageHandler = { "<html><title>Try again</title></html>" })

        val result = repository.observePage(1).toList().last() as PageState.Content

        assertTrue(result.isStale)
        assertEquals(cached, releaseDao.getPageSummaries(1))
        assertEquals(metadata, releaseDao.getPageMetadata(1))
    }

    @Test
    fun loadsNextPage_andAppendsWithoutLosingExistingItems() = runTest {
        val repository = createRepository(
            pageHandler = { pageNumber ->
                when (pageNumber) {
                    1 -> fixture("new-page-1.html")
                    2 -> fixture("new-page-2.html")
                    else -> error("Unexpected page: $pageNumber")
                }
            },
        )

        val firstPage = repository.loadPage(1) as PageState.Content
        val secondPage = repository.loadPage(2) as PageState.Content

        assertTrue(secondPage.items.size > firstPage.items.size)
        assertEquals(firstPage.items.first().detailsUrl, secondPage.items.first().detailsUrl)
        assertTrue(secondPage.items.any { it.pageNumber == 2 })
        assertEquals(secondPage.items.map { it.detailsUrl }.distinct().size, secondPage.items.size)
    }

    @Test
    fun loadPage_enrichesOnlyFreshlyFetchedPage_whenAppendingNextPage() = runTest {
        val tmdbResolvedDetailsUrls = mutableListOf<String>()
        val repository = createRepository(
            pageHandler = { pageNumber ->
                when (pageNumber) {
                    1 -> fixture("new-page-1.html").withoutNativeArtwork()
                    2 -> fixture("new-page-2.html").withoutNativeArtwork()
                    else -> error("Unexpected page: $pageNumber")
                }
            },
            tmdbResolver = createCountingTmdbResolver(tmdbResolvedDetailsUrls),
        )

        val firstPage = repository.loadPage(1) as PageState.Content
        val secondPage = repository.loadPage(2) as PageState.Content

        val firstPageUrls = firstPage.items.map { it.detailsUrl }.toSet()
        val secondPageUrls = secondPage.items
            .filter { it.pageNumber == 2 }
            .map { it.detailsUrl }
            .toSet()
        val resolveCounts = tmdbResolvedDetailsUrls.groupingBy { it }.eachCount()

        // Reusing cached page-one rows avoids repeating TMDB work when page two is appended.
        assertTrue(firstPageUrls.isNotEmpty())
        assertTrue(secondPageUrls.isNotEmpty())
        assertEquals(firstPageUrls.size + secondPageUrls.size, tmdbResolvedDetailsUrls.size)
        firstPageUrls.forEach { detailsUrl ->
            assertEquals(1, resolveCounts[detailsUrl])
        }
        secondPageUrls.forEach { detailsUrl ->
            assertEquals(1, resolveCounts[detailsUrl])
        }
    }

    @Test
    fun loadPage_withoutAuthenticatedSession_preservesExistingWatchedStateForMatchingItems() = runTest {
        val watchedDetailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
        releaseDao.upsertSummaries(
            listOf(
                ReleaseSummaryEntity(
                    detailsUrl = watchedDetailsUrl,
                    kind = "SERIES",
                    titleRu = "9-1-1",
                    episodeTitleRu = "Маменькин сынок",
                    seasonNumber = 9,
                    episodeNumber = 13,
                    releaseDateRu = "14.03.2026",
                    posterUrl = "https://www.lostfilm.today/Static/Images/362/Posters/image_s9.jpg",
                    pageNumber = 1,
                    positionInPage = 0,
                    fetchedAt = NOW - 10_000L,
                    isWatched = true,
                ),
            ),
        )
        releaseDao.upsertPageMetadata(
            PageCacheMetadataEntity(
                pageNumber = 1,
                fetchedAt = NOW - 10_000L,
                itemCount = 1,
            ),
        )
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            isAuthenticated = false,
        )

        val result = repository.loadPage(1) as PageState.Content

        assertTrue(result.items.first { it.detailsUrl == watchedDetailsUrl }.isWatched)
        assertTrue(releaseDao.getSummary(watchedDetailsUrl)?.isWatched == true)
    }

    @Test
    fun loadPage_withAuthenticatedSession_marksWatchedItemsFromSeasonMarksResponse() = runTest {
        val watchedMarksRequests = mutableListOf<String>()
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            watchedEpisodeMarksHandler = { serialId ->
                watchedMarksRequests += serialId
                when (serialId) {
                    "362" -> """["362009013"]"""
                    "1080" -> """["1080001001"]"""
                    else -> "[]"
                }
            },
            isAuthenticated = true,
        )

        val result = repository.loadPage(1) as PageState.Content

        assertTrue(result.items.first { it.detailsUrl.endsWith("/series/9-1-1/season_9/episode_13/") }.isWatched)
        if (com.kraat.lostfilmnewtv.SERIES_ONLY) {
            assertFalse(result.items.any { it.detailsUrl.contains("/movies/") })
        } else {
            assertTrue(result.items.first { it.detailsUrl.endsWith("/movies/Irreversible") }.isWatched)
        }
        assertFalse(result.items.first { it.detailsUrl.endsWith("/series/Love_Story/season_1/episode_7/") }.isWatched)
        assertTrue(watchedMarksRequests.contains("362"))
        assertEquals(!com.kraat.lostfilmnewtv.SERIES_ONLY, watchedMarksRequests.contains("1080"))
    }

    @Test
    fun loadPage_withAuthenticatedSession_usesRemoteWatchedStateInsteadOfStaleCache() = runTest {
        val watchedDetailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
        releaseDao.upsertSummaries(
            listOf(
                ReleaseSummaryEntity(
                    detailsUrl = watchedDetailsUrl,
                    kind = "SERIES",
                    titleRu = "9-1-1",
                    episodeTitleRu = "Маменькин сынок",
                    seasonNumber = 9,
                    episodeNumber = 13,
                    releaseDateRu = "14.03.2026",
                    posterUrl = "https://www.lostfilm.today/Static/Images/362/Posters/image_s9.jpg",
                    pageNumber = 1,
                    positionInPage = 0,
                    fetchedAt = NOW - 10_000L,
                    isWatched = true,
                ),
            ),
        )
        releaseDao.upsertPageMetadata(
            PageCacheMetadataEntity(
                pageNumber = 1,
                fetchedAt = NOW - 10_000L,
                itemCount = 1,
            ),
        )
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            watchedEpisodeMarksHandler = { "[]" },
            isAuthenticated = true,
        )

        val result = repository.loadPage(1) as PageState.Content

        assertFalse(result.items.first { it.detailsUrl == watchedDetailsUrl }.isWatched)
        assertFalse(releaseDao.getSummary(watchedDetailsUrl)?.isWatched == true)
    }

    @Test
    fun loadPage_persistsTmdbEnrichedPosterIntoSummaryCache() = runTest {
        val targetDetailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
        val targetMovieDetailsUrl = "https://www.lostfilm.today/movies/Irreversible"
        val tmdbPosterUrl = "https://image.tmdb.org/t/p/w780/tmdb-poster.jpg"
        val tmdbSeriesOverview = "Описание сериала 9-1-1 из TMDB."
        val tmdbMovieOverview = "Описание фильма Необратимость из TMDB."
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html").withoutNativeArtwork() },
            tmdbResolver = object : TmdbPosterResolver {
                override suspend fun resolve(
                    detailsUrl: String,
                    titleRu: String,
                    kind: com.kraat.lostfilmnewtv.data.model.ReleaseKind,
                    originalReleaseYear: Int?,
                ): TmdbImageUrls? {
                    return if (detailsUrl == targetDetailsUrl) {
                        TmdbImageUrls(
                            posterUrl = tmdbPosterUrl,
                            backdropUrl = "https://image.tmdb.org/t/p/original/tmdb-backdrop.jpg",
                            seriesOverviewRu = tmdbSeriesOverview,
                        )
                    } else if (detailsUrl == targetMovieDetailsUrl) {
                        TmdbImageUrls(
                            posterUrl = tmdbPosterUrl,
                            backdropUrl = "https://image.tmdb.org/t/p/original/tmdb-backdrop.jpg",
                            movieOverviewRu = tmdbMovieOverview,
                        )
                    } else {
                        null
                    }
                }
            },
        )

        val result = repository.loadPage(1) as PageState.Content

        assertEquals(tmdbPosterUrl, result.items.first { it.detailsUrl == targetDetailsUrl }.posterUrl)
        assertEquals(tmdbSeriesOverview, result.items.first { it.detailsUrl == targetDetailsUrl }.seriesOverviewRu)
        assertFalse(result.items.any { it.detailsUrl == targetMovieDetailsUrl })
        assertEquals(tmdbPosterUrl, releaseDao.getSummary(targetDetailsUrl)?.posterUrl)
        assertEquals(tmdbSeriesOverview, releaseDao.getSummary(targetDetailsUrl)?.seriesOverviewRu)
        assertNull(releaseDao.getSummary(targetMovieDetailsUrl))
    }

    @Test
    fun loadSeriesOverview_usesTmdbDescriptionWhenLostFilmDescriptionIsMissing() = runTest {
        val tmdbSeriesOverview = "Описание сериала из TMDB."
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = {
                """
                <html>
                    <body>
                        <div class="title-block">
                            <div class="header">
                                <h1 class="title-ru">9-1-1</h1>
                                <h2 class="title-en">9-1-1</h2>
                            </div>
                        </div>
                    </body>
                </html>
                """.trimIndent()
            },
            tmdbResolver = object : TmdbPosterResolver {
                override suspend fun resolve(
                    detailsUrl: String,
                    titleRu: String,
                    kind: ReleaseKind,
                    originalReleaseYear: Int?,
                ): TmdbImageUrls? {
                    return TmdbImageUrls(
                        posterUrl = "",
                        backdropUrl = "",
                        seriesOverviewRu = tmdbSeriesOverview,
                    )
                }
            },
        )

        val result = repository.observeSeriesOverview(
            "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/",
        ).last()

        assertTrue(result is SeriesOverviewResult.Success)
        result as SeriesOverviewResult.Success
        assertEquals(tmdbSeriesOverview, result.overview.descriptionRu)
    }

    @Test
    fun loadDetails_doesNotExposeRedirectWhenOptionsFail() = runTest {
        val repository = createRepository(
            isAuthenticated = true,
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = { requestedUrl ->
                when (requestedUrl) {
                    "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/" -> fixture("series-details.html")
                    "https://www.lostfilm.today/series/9-1-1/" -> seriesRootPageWithStatusHtml()
                    else -> error("Unexpected details request: $requestedUrl")
                }
            },
            torrentHandler = { episodeId ->
                assertEquals("362009013", episodeId)
                fixture("torrent-redirect.html")
            },
            torrentPageHandler = { throw IOException("options page unavailable") },
        )

        val result = repository.loadDetails("/series/9-1-1/season_9/episode_13/") as DetailsResult.Success

        assertTrue(result.details.torrentLinks.isEmpty())
    }

    @Test
    fun loadDetails_enrichesSeriesWithStatusFromSeriesRoot() = runTest {
        val detailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = { requestedUrl ->
                when (requestedUrl) {
                    detailsUrl -> fixture("series-details.html")
                    "https://www.lostfilm.today/series/9-1-1/" -> seriesRootPageWithStatusHtml()
                    else -> error("Unexpected details request: $requestedUrl")
                }
            },
            torrentHandler = { fixture("torrent-redirect.html") },
            torrentPageHandler = { throw IOException("options page unavailable") },
        )

        val result = repository.loadDetails(detailsUrl) as DetailsResult.Success

        assertEquals(
            "Идет 9 сезон. Следующая серия: 21 марта 2026 года",
            result.details.seriesStatusRu,
        )
        assertEquals(
            "Идет 9 сезон. Следующая серия: 21 марта 2026 года",
            releaseDao.getReleaseDetails(detailsUrl)?.toModel()?.seriesStatusRu,
        )
    }

    @Test
    fun loadDetails_enrichesSeriesWithMultipleTorrentQualities() = runTest {
        seedPage(pageNumber = 1, fetchedAt = NOW - 1_000L)
        val repository = createRepository(
            isAuthenticated = true,
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = { fixture("series-details.html") },
            torrentHandler = { fixture("torrent-redirect.html") },
            torrentPageHandler = { fixture("torrent-options-page.html") },
        )

        val result = repository.loadDetails("/series/9-1-1/season_9/episode_13/") as DetailsResult.Success

        assertEquals("Маменькин сынок", result.details.episodeTitleRu)
        assertEquals(listOf("SD", "1080p", "720p"), result.details.torrentLinks.map { it.label })
        assertEquals(3, result.details.torrentLinks.size)
    }

    @Test
    fun loadDetails_refreshesFreshCachedDetailsWithTorrentLinkAfterLogin() = runTest {
        val detailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
        val favoritePageUrl = "https://www.lostfilm.today/series/9-1-1/"
        seedDetails(detailsUrl = detailsUrl, fetchedAt = NOW - 1_000L)
        val detailsRequests = mutableListOf<String>()
        var torrentRequests = 0
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = { requestedUrl ->
                detailsRequests += requestedUrl
                when (requestedUrl) {
                    favoritePageUrl -> seriesFavoritePageHtml(isFavorite = false, includeSessionToken = false)
                    else -> error("Fresh cached details should not refetch episode HTML: $requestedUrl")
                }
            },
            torrentHandler = { episodeId ->
                torrentRequests += 1
                assertEquals("362009013", episodeId)
                fixture("torrent-redirect.html")
            },
            torrentPageHandler = { fixture("torrent-options-page.html") },
            isAuthenticated = true,
        )

        val result = repository.loadDetails(detailsUrl) as DetailsResult.Success

        assertEquals(listOf(favoritePageUrl), detailsRequests)
        assertEquals(1, torrentRequests)
        assertEquals(listOf("SD", "1080p", "720p"), result.details.torrentLinks.map { it.label })
        assertEquals(null, releaseDao.getReleaseDetails(detailsUrl)?.torrentLinksJson)
    }

    @Test
    fun loadDetails_refreshesFreshCachedDetailsWithFavoriteMetadataAfterLogin() = runTest {
        val detailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
        val favoritePageUrl = "https://www.lostfilm.today/series/9-1-1/"
        seedDetails(detailsUrl = detailsUrl, fetchedAt = NOW - 1_000L)
        val detailsRequests = mutableListOf<String>()
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = { requestedUrl ->
                detailsRequests += requestedUrl
                when (requestedUrl) {
                    favoritePageUrl -> seriesFavoritePageHtml(isFavorite = false, includeSessionToken = false)
                    else -> error("Fresh cached details should not refetch episode HTML: $requestedUrl")
                }
            },
            torrentHandler = { fixture("torrent-redirect.html") },
            torrentPageHandler = { fixture("torrent-options-page.html") },
            isAuthenticated = true,
        )

        val result = repository.loadDetails(detailsUrl) as DetailsResult.Success

        assertEquals(listOf(favoritePageUrl), detailsRequests)
        assertEquals(915, result.details.favoriteTargetId)
        assertEquals(true, releaseDao.getReleaseDetails(detailsUrl)?.toModel()?.favoriteTargetId == 915)
        assertEquals(false, result.details.isFavorite)
    }

    @Test
    fun loadDetails_reusesFreshCachedArtwork_withoutTmdbResolve() = runTest {
        val detailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
        releaseDao.upsertDetails(
            ReleaseDetailsEntity.fromModel(
                ReleaseDetails(
                    detailsUrl = detailsUrl,
                    kind = ReleaseKind.SERIES,
                    titleRu = "9-1-1",
                    seasonNumber = 9,
                    episodeNumber = 13,
                    releaseDateRu = "14.03.2026",
                    posterUrl = "https://image.tmdb.org/t/p/w780/cached-poster.jpg",
                    backdropUrl = "https://image.tmdb.org/t/p/original/cached-backdrop.jpg",
                    fetchedAt = NOW - 1_000L,
                    playEpisodeId = null,
                    seriesStatusRu = "Идет 9 сезон",
                    episodeOverviewRu = "Cached TMDB overview.",
                ),
            ),
        )
        val tmdbResolvedDetailsUrls = mutableListOf<String>()
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = { error("Fresh cached details should not fetch HTML: $it") },
            tmdbResolver = createCountingTmdbResolver(tmdbResolvedDetailsUrls),
        )

        val result = repository.loadDetails(detailsUrl) as DetailsResult.Success

        assertEquals("https://image.tmdb.org/t/p/w780/cached-poster.jpg", result.details.posterUrl)
        assertEquals("https://image.tmdb.org/t/p/original/cached-backdrop.jpg", result.details.backdropUrl)
        assertTrue(tmdbResolvedDetailsUrls.isEmpty())
    }

    @Test
    fun loadDetails_upgradesCachedEpisodeBackdropFromTheSeriesIndex() = runTest {
        val url = "$BASE_URL/series/9-1-1/season_9/episode_13/"
        val poster = "$BASE_URL/Static/Images/362/Posters/image_s9.jpg"
        releaseDao.upsertDetails(ReleaseDetailsEntity.fromModel(
            ReleaseDetails(
                detailsUrl = url,
                kind = ReleaseKind.SERIES,
                titleRu = "9-1-1",
                seasonNumber = 9,
                episodeNumber = 13,
                releaseDateRu = "14.03.2026",
                originalReleaseYear = 2026,
                posterUrl = poster,
                backdropUrl = "$BASE_URL/Static/Images/362/Posters/poster.jpg",
                fetchedAt = NOW - 1_000L,
                seriesStatusRu = "Идет 9 сезон",
                episodeOverviewRu = "Описание эпизода.",
            ),
        ))
        val requests = mutableListOf<String>()
        val repository = createRepository(
            pageHandler = { error("Unexpected catalog request") },
            detailsHandler = { error("The details are cached") },
            tmdbResolver = createCountingTmdbResolver(requests),
            catalogPosterIndex = CatalogPosterIndex {
                """{"entries":{"/series/9-1-1":{"tmdbId":75219,"posterPath":"/cover.jpg","backdropPath":"/frame.jpg","year":2018}}}"""
            },
        )

        val details = (repository.loadDetails(url) as DetailsResult.Success).details

        assertEquals("https://image.tmdb.org/t/p/w1280/frame.jpg", details.backdropUrl)
        assertEquals(poster, details.posterUrl)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun loadDetails_refreshesFreshCachedSeriesEpisodeOverviewFromTmdb() = runTest {
        val detailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
        val tmdbOverview = "Описание эпизода из TMDB."
        releaseDao.upsertDetails(
            ReleaseDetailsEntity.fromModel(
                ReleaseDetails(
                    detailsUrl = detailsUrl,
                    kind = ReleaseKind.SERIES,
                    titleRu = "9-1-1",
                    seasonNumber = 9,
                    episodeNumber = 13,
                    releaseDateRu = "14.03.2026",
                    posterUrl = "https://image.tmdb.org/t/p/w780/cached-poster.jpg",
                    backdropUrl = "https://image.tmdb.org/t/p/original/cached-backdrop.jpg",
                    fetchedAt = NOW - 1_000L,
                    seriesStatusRu = "Идет 9 сезон",
                    episodeOverviewRu = null,
                ),
            ),
        )
        val tmdbResolvedDetailsUrls = mutableListOf<String>()
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = { error("Fresh cached details should not fetch HTML: $it") },
            tmdbResolver = object : TmdbPosterResolver {
                override suspend fun resolve(
                    detailsUrl: String,
                    titleRu: String,
                    kind: ReleaseKind,
                    originalReleaseYear: Int?,
                ): TmdbImageUrls {
                    tmdbResolvedDetailsUrls += detailsUrl
                    return TmdbImageUrls(
                        posterUrl = "https://image.tmdb.org/t/p/w780/cached-poster.jpg",
                        backdropUrl = "https://image.tmdb.org/t/p/original/cached-backdrop.jpg",
                        episodeOverviewRu = tmdbOverview,
                    )
                }
            },
        )

        val result = repository.loadDetails(detailsUrl) as DetailsResult.Success

        assertEquals(listOf(detailsUrl), tmdbResolvedDetailsUrls)
        assertEquals(tmdbOverview, result.details.episodeOverviewRu)
        assertEquals(tmdbOverview, releaseDao.getReleaseDetails(detailsUrl)?.episodeOverviewRu)
    }

    @Test
    fun loadDetails_refreshesOlderCachedMovieArtworkWithOriginalReleaseYear() = runTest {
        val detailsUrl = "https://www.lostfilm.today/movies/Casino"
        releaseDao.upsertDetails(
            ReleaseDetailsEntity.fromModel(
                ReleaseDetails(
                    detailsUrl = detailsUrl,
                    kind = ReleaseKind.MOVIE,
                    titleRu = "Казино",
                    seasonNumber = null,
                    episodeNumber = null,
                    releaseDateRu = "05.04.2026",
                    posterUrl = "https://image.tmdb.org/t/p/w780/wrong-casino-poster.jpg",
                    backdropUrl = "https://image.tmdb.org/t/p/original/wrong-casino-backdrop.jpg",
                    fetchedAt = NOW - 1_000L,
                    playEpisodeId = null,
                ),
            ),
        )
        val detailsRequests = mutableListOf<String>()
        var resolvedOriginalYear: Int? = null
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html").withoutNativeArtwork() },
            detailsHandler = { requestedUrl ->
                detailsRequests += requestedUrl
                casinoDetailsHtml().withoutNativeArtwork()
            },
            tmdbResolver = object : TmdbPosterResolver {
                override suspend fun resolve(
                    detailsUrl: String,
                    titleRu: String,
                    kind: ReleaseKind,
                    originalReleaseYear: Int?,
                ): TmdbImageUrls? {
                    resolvedOriginalYear = originalReleaseYear
                    return TmdbImageUrls(
                        posterUrl = "https://image.tmdb.org/t/p/w780/casino-1995-poster.jpg",
                        backdropUrl = "https://image.tmdb.org/t/p/original/casino-1995-backdrop.jpg",
                    )
                }
            },
        )

        val result = repository.loadDetails(detailsUrl) as DetailsResult.Success

        assertEquals(listOf(detailsUrl), detailsRequests)
        assertEquals(1995, resolvedOriginalYear)
        assertEquals("https://image.tmdb.org/t/p/w780/casino-1995-poster.jpg", result.details.posterUrl)
        assertEquals(
            "https://image.tmdb.org/t/p/w780/casino-1995-poster.jpg",
            releaseDao.getReleaseDetails(detailsUrl)?.posterUrl,
        )
    }

    @Test
    fun loadSeriesGuide_normalizesEpisodeUrl_fetchesSeriesRootAndSeasons_andMergesWatchedIds() = runTest {
        val detailsRequests = mutableListOf<String>()
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = { requestedUrl ->
                detailsRequests += requestedUrl
                when (requestedUrl) {
                    "https://www.lostfilm.today/series/Ted/" -> fixture("series-guide-ted-seasons.html")
                    "https://www.lostfilm.today/series/Ted/seasons" -> fixture("series-guide-ted-seasons.html")
                    else -> error("Unexpected details request: $requestedUrl")
                }
            },
            watchedEpisodeMarksHandler = { serialId ->
                assertEquals("810", serialId)
                """["810002007"]"""
            },
            isAuthenticated = true,
        )

        val result = repository.loadSeriesGuide("https://www.lostfilm.today/series/Ted/season_2/episode_8/")

        assertTrue(result is SeriesGuideResult.Success)
        result as SeriesGuideResult.Success
        assertEquals(
            listOf(
                "https://www.lostfilm.today/series/Ted/",
                "https://www.lostfilm.today/series/Ted/seasons",
            ),
            detailsRequests,
        )
        assertEquals(expectedTedGuide(), result.guide)
    }

    @Test
    fun seriesEpisodesCanRenderBeforeArtworkLookupAndBothPagesLoadTogether() = runTest {
        val root = "https://www.lostfilm.today/series/Ted/"
        val pagesStarted = mutableSetOf<String>()
        val bothStarted = CompletableDeferred<Unit>()
        var artworkRequests = 0
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = { url ->
                pagesStarted += url
                if (pagesStarted.size == 2) bothStarted.complete(Unit)
                bothStarted.await()
                fixture("series-guide-ted-seasons.html")
            },
            tmdbResolver = object : TmdbPosterResolver {
                override suspend fun resolve(
                    detailsUrl: String,
                    titleRu: String,
                    kind: ReleaseKind,
                    originalReleaseYear: Int?,
                ): TmdbImageUrls? {
                    artworkRequests++
                    return null
                }
            },
        )

        val first = withTimeoutOrNull(1_000) { repository.observeSeriesGuide(root).first() } as? SeriesGuideResult.Success
        assertNotNull(first)
        assertTrue(first!!.guide.seasons.isNotEmpty())
        assertEquals(setOf(root, "${root}seasons"), pagesStarted)
        assertEquals(0, artworkRequests)
    }

    @Test
    fun bundledGuideOpensBeforeEitherNetworkResponse() = runTest {
        val root = "https://www.lostfilm.today/series/The_Audacity/"
        val cache = CatalogPageCache(ApplicationProvider.getApplicationContext())
        cache.clear()
        val repository = createRepository(
            pageHandler = { error("unexpected feed") },
            detailsHandler = { kotlinx.coroutines.awaitCancellation() },
            catalogPageCache = cache,
        )
        val result = withTimeoutOrNull(500) { repository.observeSeriesGuide(root).first() }
        val guide = (result as SeriesGuideResult.Success).guide
        assertEquals("Дерзость", guide.seriesTitleRu)
        assertTrue(guide.seasons.first().episodes.any { it.isAvailable && it.detailsUrl == "${root}season_1/episode_1/" })
    }

    @Test
    fun guideCacheDropsPersonalDataAndClearingRejectsPendingWrites() {
        val cache = CatalogPageCache(ApplicationProvider.getApplicationContext())
        val key = "https://www.lostfilm.today/series/CacheFixture/"
        val snapshot = GuideSnapshot.from(expectedTedGuide().copy(isFavorite = true))
        val generation = cache.generation()
        cache.writeGuide(key, snapshot, generation)
        val restored = requireNotNull(cache.readGuide(key)).guide(key, key)
        assertTrue(restored.seasons.flatMap { it.episodes }.all { !it.isWatched && it.detailsUrl.startsWith(key) })
        assertEquals(null, restored.isFavorite)
        cache.clear()
        cache.writeGuide(key, snapshot, generation)
        assertEquals(null, cache.readGuide(key))
    }

    @Test
    fun guideShowsWarmSeasonsWithoutWaitingForRootOrReFetchingTheList() = runTest {
        val root = "https://www.lostfilm.today/series/Ted/"
        var reads = 0
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = { url ->
                if (url == root) kotlinx.coroutines.awaitCancellation()
                reads++
                fixture("series-guide-ted-seasons.html")
            },
        )
        repository.prefetchSeriesGuide(root)
        val first = withTimeoutOrNull(1000) { repository.observeSeriesGuide(root).first() }
        assertTrue(first is SeriesGuideResult.Success)
        assertEquals(1, reads)
    }

    @Test
    fun loadSeriesGuide_returnsError_whenSeasonsPageFails() = runTest {
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = { requestedUrl ->
                when (requestedUrl) {
                    "https://www.lostfilm.today/series/Ted/" -> fixture("series-guide-ted-seasons.html")
                    "https://www.lostfilm.today/series/Ted/seasons" -> throw IOException("offline")
                    else -> error("Unexpected details request: $requestedUrl")
                }
            },
            isAuthenticated = true,
        )

        val result = repository.loadSeriesGuide("https://www.lostfilm.today/series/Ted/season_2/episode_8/")

        assertEquals(SeriesGuideResult.Error("offline"), result)
    }

    @Test
    fun search_normalizesQuery_fetchesLostFilmSearchPage_andParsesResults() = runTest {
        val detailsRequests = mutableListOf<String>()
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = { requestedUrl ->
                detailsRequests += requestedUrl
                when (requestedUrl) {
                    "https://www.lostfilm.today/search/?q=house%20dragon" -> fixture("search-dragon.html")
                    else -> error("Unexpected details request: $requestedUrl")
                }
            },
        )

        val result = repository.search("  house   dragon ")

        assertEquals(
            listOf("https://www.lostfilm.today/search/?q=house%20dragon"),
            detailsRequests,
        )
        assertEquals(
            SearchResultsResult.Success(
                query = "house dragon",
                items = expectedSearchItems().filter { it.kind == ReleaseKind.SERIES },
            ),
            result,
        )
    }

    @Test
    fun search_returnsError_whenLostFilmSearchFails() = runTest {
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = { requestedUrl ->
                when (requestedUrl) {
                    "https://www.lostfilm.today/search/?q=dragon" -> throw IOException("offline")
                    else -> error("Unexpected details request: $requestedUrl")
                }
            },
        )

        val result = repository.search("dragon")

        assertEquals(
            SearchResultsResult.Error(
                query = "dragon",
                message = "offline",
            ),
            result,
        )
    }

    @Test
    fun loadDetails_refreshesFreshCachedDetailsWhenFavoriteStateIsUnknown() = runTest {
        val detailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
        val favoritePageUrl = "https://www.lostfilm.today/series/9-1-1/"
        seedDetails(detailsUrl = detailsUrl, fetchedAt = NOW - 1_000L)
        val cachedDetails = checkNotNull(releaseDao.getReleaseDetails(detailsUrl))
        releaseDao.upsertDetails(
            cachedDetails.copy(
                favoriteTargetId = 915,
                favoriteTargetKind = FavoriteTargetKind.SERIES.name,
                isFavorite = null,
            ),
        )
        val detailsRequests = mutableListOf<String>()
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = { requestedUrl ->
                detailsRequests += requestedUrl
                when (requestedUrl) {
                    favoritePageUrl -> seriesFavoritePageHtml(isFavorite = false, includeSessionToken = false)
                    else -> error("Fresh cached details should not refetch episode HTML: $requestedUrl")
                }
            },
            torrentHandler = { fixture("torrent-redirect.html") },
            torrentPageHandler = { fixture("torrent-options-page.html") },
            isAuthenticated = true,
        )

        val result = repository.loadDetails(detailsUrl) as DetailsResult.Success

        assertEquals(listOf(favoritePageUrl), detailsRequests)
        assertEquals(915, result.details.favoriteTargetId)
        assertEquals(false, result.details.isFavorite)
    }

    @Test
    fun loadDetails_forSeriesWithoutEpisodeFavoriteMetadata_enrichesFromSeriesRootPage() = runTest {
        val detailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
        val favoritePageUrl = "https://www.lostfilm.today/series/9-1-1/"
        val detailsRequests = mutableListOf<String>()
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = { requestedUrl ->
                detailsRequests += requestedUrl
                when (requestedUrl) {
                    detailsUrl -> fixture("series-details.html")
                    favoritePageUrl -> seriesFavoritePageHtml(isFavorite = false, includeSessionToken = false)
                    else -> error("Unexpected details request: $requestedUrl")
                }
            },
            torrentHandler = { fixture("torrent-redirect.html") },
            torrentPageHandler = { fixture("torrent-options-page.html") },
            isAuthenticated = true,
        )

        val result = repository.loadDetails(detailsUrl) as DetailsResult.Success

        assertEquals(listOf(detailsUrl, favoritePageUrl), detailsRequests)
        assertEquals(915, result.details.favoriteTargetId)
        assertEquals(false, result.details.isFavorite)
    }

    @Test
    fun playbackIsIsolatedFromLegacyRoomLinksAndExpiresPerSession() = runTest {
        val url = "$BASE_URL/series/9-1-1/season_9/episode_13/"
        seedDetails(detailsUrl = url, fetchedAt = NOW - 1_000L)
        val old = releaseDao.getReleaseDetails(url)!!.copy(
            torrentLinksJson = """[{"label":"720p","url":"https://example.com/previous-user"}]""",
        )
        releaseDao.upsertDetails(old)
        var account = "A"
        var time = NOW
        var requests = 0
        val repository = createRepository(
            pageHandler = { error("Unexpected catalog request") },
            torrentHandler = { requests++; fixture("torrent-redirect.html") },
            torrentPageHandler = { fixture("torrent-options-page.html").replace("fullhd-token", account) },
            isAuthenticated = true,
            activeSessionKey = { account },
            repositoryClock = { time },
        )
        val preview = repository.loadDetailsPreview(url) as DetailsResult.Success
        assertTrue(preview.details.torrentLinks.isEmpty())
        suspend fun checkAccount() {
            val result = repository.observeDetailsExtras(preview.details).first() as DetailsResult.Success
            assertTrue(result.details.torrentLinks.single { it.label == "1080p" }.url.endsWith("s=$account"))
        }
        checkAccount()
        checkAccount()
        assertEquals(1, requests)
        account = "B"
        checkAccount()
        assertEquals(2, requests)
        time += 11 * 60 * 1000
        checkAccount()
        assertEquals(3, requests)
    }

    @Test
    fun regionNoticeIsNotAnExpiredLinkOrMissingQuality() = runTest {
        val url = "$BASE_URL/series/Westworld/season_1/episode_1/"
        var pages = 0
        val repository = createRepository(
            isAuthenticated = true,
            pageHandler = { error("Unexpected catalog request") },
            detailsHandler = { fixture("series-details.html") },
            torrentHandler = { fixture("torrent-redirect.html") },
            torrentPageHandler = {
                pages++
                "<p>Контент недоступен на территории Российской Федерации</p>"
            },
        )
        val preview = repository.loadDetailsPreview(url) as DetailsResult.Success
        val error = repository.observeDetailsExtras(preview.details).first() as DetailsResult.Error
        assertEquals("Недоступно в регионе", error.message)
        assertEquals(1, pages)
    }

    @Test
    fun westworldExpiredOptionsRetryOnceAndNeverExposeRedirectAsQuality() = runTest {
        val url = "$BASE_URL/series/Westworld/season_1/episode_1/"
        var redirects = 0
        val repository = createRepository(
            isAuthenticated = true,
            pageHandler = { error("Unexpected catalog request") },
            detailsHandler = { """<div class="external-btn" onClick="PlayEpisode('670001001')"></div>""" },
            torrentHandler = {
                assertEquals("670001001", it)
                """<a href="/V/?id=${++redirects}">скачать</a>"""
            },
            torrentPageHandler = {
                if (it.endsWith("id=1")) "<html>expired</html>" else fixture("torrent-options-page.html")
            },
        )
        val preview = repository.loadDetailsPreview(url) as DetailsResult.Success
        val result = repository.observeDetailsExtras(preview.details).first() as DetailsResult.Success
        assertEquals(listOf("SD", "1080p", "720p"), result.details.torrentLinks.map { it.label })
        assertEquals(2, redirects)
    }

    @Test
    fun failedOptionsAreRetryableAndNotCachedAsQuality() = runTest {
        var requests = 0
        val repository = createRepository(
            isAuthenticated = true,
            pageHandler = { error("Unexpected catalog request") },
            detailsHandler = { fixture("series-details.html") },
            torrentHandler = { fixture("torrent-redirect.html") },
            torrentPageHandler = {
                requests++
                throw IOException("offline")
            },
        )
        val url = "$BASE_URL/series/9-1-1/season_9/episode_13/"
        val preview = repository.loadDetailsPreview(url) as DetailsResult.Success
        assertTrue(repository.observeDetailsExtras(preview.details).first() is DetailsResult.Error)
        assertTrue(releaseDao.getReleaseDetails(url)!!.toModel().torrentLinks.isEmpty())
        assertTrue(requests in 1..2)
    }

    @Test
    fun openingCardSharesPrefetchedPageAndPlaybackRequests() = runTest {
        val url = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
        val pageStarted = CompletableDeferred<Unit>()
        val allowPage = CompletableDeferred<Unit>()
        val optionsStarted = CompletableDeferred<Unit>()
        val allowOptions = CompletableDeferred<Unit>()
        var pages = 0
        var redirects = 0
        var options = 0
        val repository = createRepository(
            pageHandler = { error("Unexpected catalog request") },
            detailsHandler = {
                assertEquals(url, it)
                pages++
                pageStarted.complete(Unit)
                allowPage.await()
                fixture("series-details.html")
            },
            torrentHandler = {
                redirects++
                fixture("torrent-redirect.html")
            },
            torrentPageHandler = {
                options++
                optionsStarted.complete(Unit)
                allowOptions.await()
                fixture("torrent-options-page.html")
            },
            isAuthenticated = true,
        )

        val prefetch = launch { repository.prefetchCardPlayback(url) }
        pageStarted.await()
        val preview = CompletableDeferred<ReleaseDetails>()
        val opened = launch {
            val page = repository.loadDetailsPreview(url) as DetailsResult.Success
            preview.complete(page.details)
            val playable = repository.observeDetailsExtras(page.details).first() as DetailsResult.Success
            assertEquals(listOf("SD", "1080p", "720p"), playable.details.torrentLinks.map { it.label })
        }
        allowPage.complete(Unit)
        optionsStarted.await()
        assertEquals("9-1-1", preview.await().titleRu)
        allowOptions.complete(Unit)
        prefetch.join()
        opened.join()
        assertEquals(listOf(1, 1, 1), listOf(pages, redirects, options))
    }

    @Test
    fun refreshDetailsExtras_keepsTorrentLinksWhenTmdbResolveFails() = runTest {
        val detailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
        val previewDetails = LostFilmDetailsParser().parseSeries(
            html = fixture("series-details.html"),
            detailsUrl = detailsUrl,
            fetchedAt = NOW - 1_000L,
        )
        var artworkRequests = 0
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = { requestedUrl ->
                when (requestedUrl) {
                    "https://www.lostfilm.today/series/9-1-1/" -> seriesRootPageWithStatusHtml()
                    else -> error("Unexpected details request: $requestedUrl")
                }
            },
            torrentHandler = { episodeId ->
                assertEquals("362009013", episodeId)
                fixture("torrent-redirect.html")
            },
            torrentPageHandler = { fixture("torrent-options-page.html") },
            isAuthenticated = true,
            tmdbResolver = object : TmdbPosterResolver {
                override suspend fun resolve(
                    detailsUrl: String,
                    titleRu: String,
                    kind: ReleaseKind,
                    originalReleaseYear: Int?,
                ): TmdbImageUrls? {
                    artworkRequests++
                    throw IOException("tmdb offline")
                }
            },
        )

        val first = repository.observeDetailsExtras(previewDetails.copy(posterUrl = "")).first() as DetailsResult.Success
        assertEquals(listOf("SD", "1080p", "720p"), first.details.torrentLinks.map { it.label })
        assertEquals(0, artworkRequests)

        val result = repository.refreshDetailsExtras(previewDetails.copy(posterUrl = "")) as DetailsResult.Success

        assertEquals(listOf("SD", "1080p", "720p"), result.details.torrentLinks.map { it.label })
    }

    @Test
    fun markEpisodeWatched_updatesCachedSummaryWhenRemoteMarkSucceeds() = runTest {
        val detailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
        seedPage(pageNumber = 1, fetchedAt = NOW - 1_000L)
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = {
                fixture("series-details.html").replace(
                    oldValue = "let UserData = {};",
                    newValue = """
                        let UserData = {};
                        UserData.id = 42;
                        UserData.session = 'ajax-session-token';
                    """.trimIndent(),
                )
            },
            markEpisodeHandler = { markedDetailsUrl, playEpisodeId, ajaxSessionToken, targetWatched ->
                assertEquals(detailsUrl, markedDetailsUrl)
                assertEquals("362009013", playEpisodeId)
                assertEquals("ajax-session-token", ajaxSessionToken)
                assertTrue(targetWatched)
                true
            },
            isAuthenticated = true,
        )

        val marked = repository.setEpisodeWatched(
            detailsUrl = detailsUrl,
            playEpisodeId = "362009013",
            targetWatched = true,
        )

        assertTrue(marked == true)
        assertTrue(releaseDao.getSummary(detailsUrl)?.isWatched == true)
    }

    @Test
    fun markEpisodeWatched_treatsRefetchedWatchedPageAsSuccessWhenAjaxResponseIsEmpty() = runTest {
        val detailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
        seedPage(pageNumber = 1, fetchedAt = NOW - 1_000L)
        var detailsRequestCount = 0
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = {
                detailsRequestCount += 1
                when (detailsRequestCount) {
                    1 -> fixture("series-details.html").replace(
                        oldValue = "let UserData = {};",
                        newValue = """
                            let UserData = {};
                            UserData.id = 42;
                            UserData.session = 'ajax-session-token';
                        """.trimIndent(),
                    )

                    2 -> fixture("series-details.html")
                        .replace(
                            oldValue = """<div class="isawthat-btn " title="Пометить серию как просмотренную"""",
                            newValue = """<div class="isawthat-btn checked" title="Серия просмотрена"""",
                        )
                        .replace(
                            oldValue = "Серия не просмотрена</div>",
                            newValue = "Серия просмотрена</div>",
                        )

                    else -> error("Unexpected details request #$detailsRequestCount")
                }
            },
            markEpisodeHandler = { _, _, _, _ -> false },
            isAuthenticated = true,
        )

        val marked = repository.setEpisodeWatched(
            detailsUrl = detailsUrl,
            playEpisodeId = "362009013",
            targetWatched = true,
        )

        assertTrue(marked == true)
        assertTrue(releaseDao.getSummary(detailsUrl)?.isWatched == true)
    }

    @Test
    fun setEpisodeWatched_updatesCachedSummaryWhenRemoteUnmarkSucceeds() = runTest {
        val detailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
        seedPage(pageNumber = 1, fetchedAt = NOW - 1_000L)
        releaseDao.updateSummaryWatched(detailsUrl, true)
        var detailsRequestCount = 0
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = {
                detailsRequestCount += 1
                when (detailsRequestCount) {
                    1 -> fixture("series-details.html")
                        .replace(
                            oldValue = "let UserData = {};",
                            newValue = """
                                let UserData = {};
                                UserData.id = 42;
                                UserData.session = 'ajax-session-token';
                            """.trimIndent(),
                        )
                        .replace(
                            oldValue = """<div class="isawthat-btn " title="Пометить серию как просмотренную"""",
                            newValue = """<div class="isawthat-btn checked" title="Серия просмотрена"""",
                        )
                        .replace(
                            oldValue = "Серия не просмотрена</div>",
                            newValue = "Серия просмотрена</div>",
                        )

                    2 -> fixture("series-details.html").replace(
                        oldValue = "let UserData = {};",
                        newValue = """
                            let UserData = {};
                            UserData.id = 42;
                            UserData.session = 'ajax-session-token';
                        """.trimIndent(),
                    )

                    else -> error("Unexpected details request #$detailsRequestCount")
                }
            },
            markEpisodeHandler = { _, _, _, targetWatched ->
                assertFalse(targetWatched)
                true
            },
            isAuthenticated = true,
        )

        val watched = repository.setEpisodeWatched(
            detailsUrl = detailsUrl,
            playEpisodeId = "362009013",
            targetWatched = false,
        )

        assertFalse(watched!!)
        assertTrue(releaseDao.getSummary(detailsUrl)?.isWatched == false)
    }

    @Test
    fun loadWatchedState_readsCurrentStateFromSiteAndUpdatesCache() = runTest {
        val detailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
        seedPage(pageNumber = 1, fetchedAt = NOW - 1_000L)
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = {
                fixture("series-details.html")
                    .replace(
                        oldValue = """<div class="isawthat-btn " title="Пометить серию как просмотренную"""",
                        newValue = """<div class="isawthat-btn checked" title="Серия просмотрена"""",
                    )
                    .replace(
                        oldValue = "Серия не просмотрена</div>",
                        newValue = "Серия просмотрена</div>",
                    )
            },
            isAuthenticated = true,
        )

        val watched = repository.loadWatchedState(detailsUrl)

        assertTrue(watched == true)
        assertTrue(releaseDao.getSummary(detailsUrl)?.isWatched == true)
    }

    @Test
    fun setFavorite_returnsNoOp_whenCurrentStateAlreadyMatchesTarget() = runTest {
        val detailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
        var toggleCalls = 0
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = { seriesDetailsWithFavoriteState(isFavorite = true, includeSessionToken = true) },
            favoriteToggleHandler = { _, _, _ ->
                toggleCalls += 1
                FavoriteToggleNetworkResult.ToggledOn
            },
            isAuthenticated = true,
        )

        val result = favoritesRepository.setFavorite(detailsUrl = detailsUrl, targetFavorite = true)

        assertEquals(FavoriteMutationResult.NoOp, result)
        assertEquals(0, toggleCalls)
    }

    @Test
    fun setFavorite_updatesCachedDetailsWhenRemoteToggleSucceeds() = runTest {
        val detailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
        val favoritePageUrl = "https://www.lostfilm.today/series/9-1-1/"
        seedDetails(detailsUrl = detailsUrl, fetchedAt = NOW - 1_000L)
        var detailsRequestCount = 0
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = { requestedUrl ->
                assertEquals(favoritePageUrl, requestedUrl)
                detailsRequestCount += 1
                seriesFavoritePageHtml(isFavorite = false, includeSessionToken = true)
            },
            favoriteToggleHandler = { refererUrl, favoriteTargetId, ajaxSessionToken ->
                assertEquals(favoritePageUrl, refererUrl)
                assertEquals(915, favoriteTargetId)
                assertEquals("ajax-session-token", ajaxSessionToken)
                FavoriteToggleNetworkResult.ToggledOn
            },
            isAuthenticated = true,
        )

        val result = favoritesRepository.setFavorite(detailsUrl = detailsUrl, targetFavorite = true)

        assertEquals(FavoriteMutationResult.Updated, result)
        assertTrue(releaseDao.getReleaseDetails(detailsUrl)?.toModel()?.isFavorite == true)
    }

    @Test
    fun setFavorite_forSeries_readsAndTogglesAgainstSeriesRootPage() = runTest {
        val detailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
        val favoritePageUrl = "https://www.lostfilm.today/series/9-1-1/"
        seedDetails(detailsUrl = detailsUrl, fetchedAt = NOW - 1_000L)
        var detailsRequestCount = 0
        val detailsRequests = mutableListOf<String>()
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = { requestedUrl ->
                detailsRequests += requestedUrl
                assertEquals(favoritePageUrl, requestedUrl)
                detailsRequestCount += 1
                seriesFavoritePageHtml(isFavorite = false, includeSessionToken = true)
            },
            favoriteToggleHandler = { refererUrl, favoriteTargetId, ajaxSessionToken ->
                assertEquals(favoritePageUrl, refererUrl)
                assertEquals(915, favoriteTargetId)
                assertEquals("ajax-session-token", ajaxSessionToken)
                FavoriteToggleNetworkResult.ToggledOn
            },
            isAuthenticated = true,
        )

        val result = favoritesRepository.setFavorite(detailsUrl = detailsUrl, targetFavorite = true)

        assertEquals(FavoriteMutationResult.Updated, result)
        assertEquals(listOf(favoritePageUrl), detailsRequests)
        assertTrue(releaseDao.getReleaseDetails(detailsUrl)?.toModel()?.isFavorite == true)
        assertTrue(releaseDao.getReleaseDetails(detailsUrl)?.toModel()?.favoriteTargetId == 915)
    }

    @Test
    fun setFavorite_forSeriesFallsBackToEpisodePage_whenRootHasNoFavoriteButton() = runTest {
        val detailsUrl = "https://www.lostfilm.today/series/New_Show/season_1/episode_1/"
        val favoritePageUrl = "https://www.lostfilm.today/series/New_Show/"
        seedDetails(detailsUrl = detailsUrl, fetchedAt = NOW - 1_000L)
        val detailsRequests = mutableListOf<String>()
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = { requestedUrl ->
                detailsRequests += requestedUrl
                when (requestedUrl) {
                    favoritePageUrl -> seriesRootPageWithStatusHtml()
                    detailsUrl -> seriesDetailsWithFavoriteState(isFavorite = false, includeSessionToken = true)
                    else -> error("Unexpected details request: $requestedUrl")
                }
            },
            favoriteToggleHandler = { refererUrl, favoriteTargetId, ajaxSessionToken ->
                assertEquals(detailsUrl, refererUrl)
                assertEquals(915, favoriteTargetId)
                assertEquals("ajax-session-token", ajaxSessionToken)
                FavoriteToggleNetworkResult.ToggledOn
            },
            isAuthenticated = true,
        )

        val result = favoritesRepository.setFavorite(detailsUrl = detailsUrl, targetFavorite = true)

        assertEquals(FavoriteMutationResult.Updated, result)
        assertEquals(listOf(favoritePageUrl, detailsUrl), detailsRequests)
        assertTrue(releaseDao.getReleaseDetails(detailsUrl)?.toModel()?.isFavorite == true)
    }

    @Test
    fun setFavorite_returnsRequiresLogin_whenSessionMissing() = runTest {
        val detailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            isAuthenticated = false,
        )

        val result = favoritesRepository.setFavorite(detailsUrl = detailsUrl, targetFavorite = true)

        assertEquals(FavoriteMutationResult.RequiresLogin(), result)
    }

    @Test
    fun loadFavoriteReleases_returnsEmptySuccess_whenFavoriteSeriesPageHasNoActiveFavorites() = runTest {
        val accountRequests = mutableListOf<String>()
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            accountPageHandler = { path ->
                accountRequests += path
                when (path) {
                    "/my/type_1" -> """
                        <html>
                            <body>
                                <div class="serials-list-box">
                                    <div class="serial-box">
                                        <div class="subscribe-box" title="Добавить сериал в избранное" id="fav_1"></div>
                                        <a class="body" href="/series/example_show">
                                            <div class="title-ru">Пример шоу</div>
                                        </a>
                                    </div>
                                </div>
                            </body>
                        </html>
                    """.trimIndent()
                    else -> error("Unexpected account path $path")
                }
            },
            isAuthenticated = true,
        )

        val result = favoritesRepository.observeFavoriteReleases().last()

        assertTrue(result is FavoriteReleasesResult.Success)
        result as FavoriteReleasesResult.Success
        assertTrue(result.items.isEmpty())
        assertEquals(0, result.favoriteSeriesCount)
        assertEquals(listOf("/my/type_1"), accountRequests)
    }

    @Test
    fun loadFavoriteSeries_returnsSeriesRootsFromAccountPage() = runTest {
        val accountRequests = mutableListOf<String>()
        val tmdbRequests = mutableListOf<String>()
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            accountPageHandler = { path ->
                accountRequests += path
                when (path) {
                    "/my/type_1" -> favoriteSeriesAccountPageHtml()
                    else -> error("Unexpected account path $path")
                }
            },
            isAuthenticated = true,
            tmdbResolver = object : TmdbPosterResolver {
                override suspend fun resolve(
                    detailsUrl: String,
                    titleRu: String,
                    kind: ReleaseKind,
                    originalReleaseYear: Int?,
                ): TmdbImageUrls? {
                    tmdbRequests += detailsUrl
                    return TmdbImageUrls(
                        posterUrl = "https://image.tmdb.org/t/p/w500/${titleRu.lowercase()}-poster.jpg",
                        backdropUrl = "https://image.tmdb.org/t/p/w780/${titleRu.lowercase()}-backdrop.jpg",
                        seriesOverviewRu = "Описание $titleRu из TMDB.",
                    )
                }
            },
        )

        val result = favoritesRepository.loadFavoriteSeries()

        assertTrue(result is FavoriteSeriesResult.Success)
        result as FavoriteSeriesResult.Success
        assertEquals(listOf("/my/type_1"), accountRequests)
        assertEquals(
            listOf(
                "https://www.lostfilm.today/series/alpha",
                "https://www.lostfilm.today/series/beta",
            ),
            result.items.map { it.detailsUrl },
        )
        assertEquals(listOf("Alpha", "Beta"), result.items.map { it.titleRu })
        assertTrue(tmdbRequests.isEmpty())
        assertEquals(
            listOf(
                "https://www.lostfilm.today/Static/Images/1/Posters/icon.jpg",
                "https://www.lostfilm.today/Static/Images/2/Posters/icon.jpg",
            ),
            result.items.map { it.posterUrl },
        )
        assertEquals(
            listOf(null, null),
            result.items.map { it.seriesOverviewRu },
        )
        assertEquals(listOf(0, 1), result.items.map { it.positionInPage })
        assertTrue(result.items.all { it.fetchedAt == NOW && it.kind == ReleaseKind.SERIES })
    }

    @Test
    fun favoriteSeriesReopensFromDiskBeforeNetworkAndKeepsTheListOffline() = runTest {
        var accountRequests = 0
        var now = NOW
        var sessionKey: String? = "first-session"
        fun setUpRepository() = createRepository(
            pageHandler = { error("Unexpected release page request") },
            accountPageHandler = {
                accountRequests++
                if (accountRequests > 1) throw IOException("Offline")
                favoriteSeriesAccountPageHtml()
            },
            isAuthenticated = true,
            favoriteSeriesCache = FavoriteSeriesCache(ApplicationProvider.getApplicationContext()),
            activeSessionKey = { sessionKey },
            favoriteSeriesClock = { now },
        )

        setUpRepository()
        val original = favoritesRepository.loadFavoriteSeries() as FavoriteSeriesResult.Success
        assertEquals(listOf("Alpha", "Beta"), original.items.map { it.titleRu })
        assertEquals(1, accountRequests)

        now += SIX_HOURS_MS
        setUpRepository()
        val fromDisk = favoritesRepository.observeFavoriteSeries().first()
        assertEquals(original, fromDisk)
        assertEquals(1, accountRequests)
        assertEquals(original, favoritesRepository.loadFavoriteSeries())
        assertEquals(2, accountRequests)

        sessionKey = "different-session"
        assertEquals(FavoriteSeriesResult.Unavailable(), favoritesRepository.loadFavoriteSeries())
        sessionKey = null
        assertEquals(FavoriteSeriesResult.Unavailable("Войдите в LostFilm"), favoritesRepository.loadFavoriteSeries())
    }

    @Test
    fun favoriteSeriesShowsPostersProgressivelyAndWritesOnlyTheFinishedArtworkSnapshot() = runTest {
        val cache = FavoriteSeriesCache(ApplicationProvider.getApplicationContext())
        val session = "favorite-series-artwork"
        createRepository(
            pageHandler = { error("Unexpected release page request") },
            accountPageHandler = { favoriteSeriesAccountPageHtml().withoutNativeArtwork() },
            isAuthenticated = true,
            favoriteSeriesCache = cache,
            activeSessionKey = { session },
            tmdbResolver = object : TmdbPosterResolver {
                override suspend fun resolve(
                    detailsUrl: String,
                    titleRu: String,
                    kind: ReleaseKind,
                    originalReleaseYear: Int?,
                ) = TmdbImageUrls(
                    posterUrl = "https://image.tmdb.org/t/p/w500/$titleRu.jpg",
                    backdropUrl = "",
                )
            },
        )

        val cachedPosterCounts = mutableListOf<Int>()
        val emissions = favoritesRepository.observeFavoriteSeries()
            .onEach { cachedPosterCounts += cache.read(session)!!.items.count { it.posterUrl.isNotBlank() } }
            .toList()
            .filterIsInstance<FavoriteSeriesResult.Success>()

        assertEquals(listOf(0, 1, 2), emissions.map { result -> result.items.count { it.posterUrl.isNotBlank() } })
        assertEquals(listOf(0, 0, 0), cachedPosterCounts)
        assertEquals(emissions.last().items, cache.read(session)?.items)
    }

    @Test
    fun favoriteSeriesUseIndexedArtInTheFirstVisibleList() = runTest {
        createRepository(
            pageHandler = { error("Unexpected release page request") },
            accountPageHandler = { favoriteSeriesAccountPageHtml().withoutNativeArtwork() },
            isAuthenticated = true,
            catalogPosterIndex = CatalogPosterIndex {
                """{"entries":{"/series/alpha":{"tmdbId":1,"posterPath":"/alpha.jpg","backdropPath":"/frame.jpg"}}}"""
            },
        )

        val first = favoritesRepository.observeFavoriteSeries().first() as FavoriteSeriesResult.Success
        assertEquals("https://image.tmdb.org/t/p/w780/alpha.jpg", first.items[0].posterUrl)
        assertEquals("https://image.tmdb.org/t/p/w1280/frame.jpg", first.items[0].backdropUrl)
        assertEquals("", first.items[1].posterUrl)
    }

    @Test
    fun favoriteSeriesReplacesWideLostFilmArtworkOnFreshAndCachedCards() = runTest {
        val cache = FavoriteSeriesCache(ApplicationProvider.getApplicationContext())
        val session = "widows-bay-artwork"
        val widePoster = "https://www.lostfilm.today/Static/Images/1133/Posters/shmoster_s1.jpg"
        val portrait = "https://is1-ssl.mzstatic.com/image/thumb/widows-bay/400x710nr-60.jpg"
        val index = CatalogPosterIndex {
            """{"entries":{"/series/Widows_Bay":{"tmdbId":1,"posterPath":"/poster.jpg","rating":"8.1","alternatePortraitUrl":"$portrait"}}}"""
        }
        val html = favoriteSeriesAccountPageHtml()
            .replace("/series/alpha", "/series/Widows_Bay")
            .replace("/Static/Images/1/Posters/icon.jpg", widePoster)
        createRepository(
            pageHandler = { error("Unexpected release page request") },
            accountPageHandler = { html },
            isAuthenticated = true,
            catalogPosterIndex = index,
            favoriteSeriesCache = cache,
            activeSessionKey = { session },
        )

        val fresh = favoritesRepository.observeFavoriteSeries().first() as FavoriteSeriesResult.Success
        assertEquals(portrait, fresh.items.first().posterUrl)
        assertEquals("8.1", fresh.items.first().tmdbRating)
        val snapshot = requireNotNull(cache.read(session))
        cache.write(snapshot.copy(items = listOf(fresh.items.first().copy(posterUrl = widePoster))))

        val cached = favoritesRepository.observeFavoriteSeries().first() as FavoriteSeriesResult.Success
        assertEquals(portrait, cached.items.single().posterUrl)
        assertEquals("8.1", cached.items.single().tmdbRating)
    }

    @Test
    fun loadFavoriteSeries_returnsUnavailable_withoutSession() = runTest {
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            isAuthenticated = false,
        )

        val result = favoritesRepository.loadFavoriteSeries()

        assertEquals(FavoriteSeriesResult.Unavailable("Войдите в LostFilm"), result)
    }

    @Test
    fun loadFavoriteReleases_buildsFeedFromFavoriteSeriesSeasons_insteadOfGenericMyNewMoviesBlock() = runTest {
        val accountRequests = mutableListOf<String>()
        val detailsRequests = mutableListOf<String>()
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            accountPageHandler = { path ->
                accountRequests += path
                when (path) {
                    "/my/type_1" -> favoriteSeriesAccountPageHtml()
                    else -> error("Unexpected account path $path")
                }
            },
            detailsHandler = { requestedUrl ->
                detailsRequests += requestedUrl
                when (requestedUrl) {
                    "https://www.lostfilm.today/series/alpha" -> "<html><body></body></html>"

                    "https://www.lostfilm.today/series/alpha/seasons" -> favoriteSeriesSeasonsPageHtml(
                        seriesSlug = "alpha",
                        serialId = "1001",
                        episodes = listOf(
                            SeasonEpisodeRow(
                                seasonNumber = 1,
                                episodeNumber = 2,
                                episodeTitle = "Alpha Episode",
                                releaseDateRu = "15.03.2026",
                                episodeId = "1001001002",
                            ),
                        ),
                    )
                    "https://www.lostfilm.today/series/alpha/season_1/episode_2/" -> seriesEpisodeDetailsHtml(playEpisodeId = "1001001002")

                    "https://www.lostfilm.today/series/beta" -> "<html><body></body></html>"

                    "https://www.lostfilm.today/series/beta/seasons" -> favoriteSeriesSeasonsPageHtml(
                        seriesSlug = "beta",
                        serialId = "2003",
                        episodes = listOf(
                            SeasonEpisodeRow(
                                seasonNumber = 3,
                                episodeNumber = 1,
                                episodeTitle = "Beta Episode",
                                releaseDateRu = "14.03.2026",
                                episodeId = "2003003001",
                            ),
                        ),
                    )

                    else -> error("Unexpected details request: $requestedUrl")
                }
            },
            isAuthenticated = true,
        )

        val result = favoritesRepository.observeFavoriteReleases().last()

        assertTrue(result is FavoriteReleasesResult.Success)
        result as FavoriteReleasesResult.Success
        assertEquals(listOf("/my/type_1"), accountRequests)
        assertEquals(
            setOf(
                "https://www.lostfilm.today/series/alpha/seasons",
                "https://www.lostfilm.today/series/alpha",
                "https://www.lostfilm.today/series/beta/seasons",
                "https://www.lostfilm.today/series/beta",
                "https://www.lostfilm.today/series/alpha/season_1/episode_2/",
            ),
            detailsRequests.toSet(),
        )
        val feedDetails = result.items.map { it.detailsUrl }
        assertEquals(2, feedDetails.size)
        assertEquals(2, result.favoriteSeriesCount)
        assertTrue(feedDetails.contains("https://www.lostfilm.today/series/alpha/season_1/episode_2/"))
        assertTrue(feedDetails.contains("https://www.lostfilm.today/series/beta/season_3/episode_1/"))
        assertEquals(listOf("Alpha", "Beta"), result.items.map { it.titleRu })
    }

    @Test
    fun loadFavoriteReleases_ignoresEpisodesWithFutureReleaseDate() = runTest {
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            accountPageHandler = { path ->
                when (path) {
                    "/my/type_1" -> favoriteSeriesAccountPageHtml()
                    else -> error("Unexpected account path $path")
                }
            },
            detailsHandler = { requestedUrl ->
                when (requestedUrl) {
                    "https://www.lostfilm.today/series/alpha" -> "<html><body></body></html>"

                    "https://www.lostfilm.today/series/alpha/seasons" -> favoriteSeriesSeasonsPageHtml(
                        seriesSlug = "alpha",
                        serialId = "1001",
                        episodes = listOf(
                            SeasonEpisodeRow(
                                seasonNumber = 1,
                                episodeNumber = 3,
                                episodeTitle = "Future Episode",
                                releaseDateRu = "16.03.2026",
                                episodeId = "1001001003",
                            ),
                            SeasonEpisodeRow(
                                seasonNumber = 1,
                                episodeNumber = 2,
                                episodeTitle = "Released Episode",
                                releaseDateRu = "15.03.2026",
                                episodeId = "1001001002",
                            ),
                        ),
                    )
                    "https://www.lostfilm.today/series/alpha/season_1/episode_2/" -> seriesEpisodeDetailsHtml(playEpisodeId = "1001001002")

                    "https://www.lostfilm.today/series/beta" -> "<html><body></body></html>"

                    "https://www.lostfilm.today/series/beta/seasons" -> favoriteSeriesSeasonsPageHtml(
                        seriesSlug = "beta",
                        serialId = "2003",
                        episodes = listOf(
                            SeasonEpisodeRow(
                                seasonNumber = 3,
                                episodeNumber = 1,
                                episodeTitle = "Beta Episode",
                                releaseDateRu = "14.03.2026",
                                episodeId = "2003003001",
                            ),
                        ),
                    )

                    else -> error("Unexpected details request: $requestedUrl")
                }
            },
            isAuthenticated = true,
        )

        val result = favoritesRepository.observeFavoriteReleases().last()

        assertTrue(result is FavoriteReleasesResult.Success)
        result as FavoriteReleasesResult.Success
        val futureDetails = result.items.map { it.detailsUrl }
        assertEquals(2, futureDetails.size)
        assertTrue(futureDetails.contains("https://www.lostfilm.today/series/alpha/season_1/episode_2/"))
        assertTrue(futureDetails.contains("https://www.lostfilm.today/series/beta/season_3/episode_1/"))
    }

    @Test
    fun loadFavoriteReleases_ignoresEpisodesWithUnparseableReleaseDate() = runTest {
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            accountPageHandler = { path ->
                when (path) {
                    "/my/type_1" -> favoriteSeriesAccountPageHtml()
                    else -> error("Unexpected account path $path")
                }
            },
            detailsHandler = { requestedUrl ->
                when (requestedUrl) {
                    "https://www.lostfilm.today/series/alpha" -> "<html><body></body></html>"
                    "https://www.lostfilm.today/series/alpha/seasons" -> favoriteSeriesSeasonsPageHtml(
                        seriesSlug = "alpha",
                        serialId = "1001",
                        episodes = listOf(
                            SeasonEpisodeRow(
                                seasonNumber = 1,
                                episodeNumber = 2,
                                episodeTitle = "Unknown Date Episode",
                                releaseDateRu = "скоро",
                                episodeId = "1001001002",
                            ),
                        ),
                    )
                    "https://www.lostfilm.today/series/beta" -> "<html><body></body></html>"
                    "https://www.lostfilm.today/series/beta/seasons" -> favoriteSeriesSeasonsPageHtml(
                        seriesSlug = "beta",
                        serialId = "2003",
                        episodes = listOf(
                            SeasonEpisodeRow(
                                seasonNumber = 3,
                                episodeNumber = 1,
                                episodeTitle = "Beta Episode",
                                releaseDateRu = "14.03.2026",
                                episodeId = "2003003001",
                            ),
                        ),
                    )
                    else -> error("Unexpected details request: $requestedUrl")
                }
            },
            isAuthenticated = true,
        )

        val result = favoritesRepository.observeFavoriteReleases().last()

        assertTrue(result is FavoriteReleasesResult.Success)
        result as FavoriteReleasesResult.Success
        assertEquals(
            listOf("https://www.lostfilm.today/series/beta/season_3/episode_1/"),
            result.items.map { it.detailsUrl },
        )
    }

    @Test
    fun loadFavoriteReleases_ignoresSameDayEpisodesWithoutPlayEpisodeId() = runTest {
        val detailsRequests = mutableListOf<String>()
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            accountPageHandler = { path ->
                when (path) {
                    "/my/type_1" -> favoriteSeriesAccountPageHtml()
                    else -> error("Unexpected account path $path")
                }
            },
            detailsHandler = { requestedUrl ->
                detailsRequests += requestedUrl
                when (requestedUrl) {
                    "https://www.lostfilm.today/series/alpha" -> "<html><body></body></html>"
                    "https://www.lostfilm.today/series/alpha/seasons" -> favoriteSeriesSeasonsPageHtml(
                        seriesSlug = "alpha",
                        serialId = "1001",
                        episodes = listOf(
                            SeasonEpisodeRow(
                                seasonNumber = 1,
                                episodeNumber = 2,
                                episodeTitle = "Not Yet Released Today",
                                releaseDateRu = "15.03.2026",
                                episodeId = "1001001002",
                            ),
                        ),
                    )
                    "https://www.lostfilm.today/series/alpha/season_1/episode_2/" -> seriesEpisodeDetailsHtml(playEpisodeId = null)
                    "https://www.lostfilm.today/series/beta" -> "<html><body></body></html>"
                    "https://www.lostfilm.today/series/beta/seasons" -> favoriteSeriesSeasonsPageHtml(
                        seriesSlug = "beta",
                        serialId = "2003",
                        episodes = listOf(
                            SeasonEpisodeRow(
                                seasonNumber = 3,
                                episodeNumber = 1,
                                episodeTitle = "Released Episode",
                                releaseDateRu = "14.03.2026",
                                episodeId = "2003003001",
                            ),
                        ),
                    )
                    else -> error("Unexpected details request: $requestedUrl")
                }
            },
            isAuthenticated = true,
        )

        val result = favoritesRepository.observeFavoriteReleases().last()

        assertTrue(result is FavoriteReleasesResult.Success)
        result as FavoriteReleasesResult.Success
        assertEquals(
            listOf("https://www.lostfilm.today/series/beta/season_3/episode_1/"),
            result.items.map { it.detailsUrl },
        )
        assertTrue(detailsRequests.contains("https://www.lostfilm.today/series/alpha/season_1/episode_2/"))
        assertFalse(detailsRequests.contains("https://www.lostfilm.today/series/beta/season_3/episode_1/"))
    }

    @Test
    fun loadFavoriteReleases_keepsSameDayEpisodesWithPlayEpisodeId() = runTest {
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            accountPageHandler = { path ->
                when (path) {
                    "/my/type_1" -> favoriteSeriesAccountPageHtml()
                    else -> error("Unexpected account path $path")
                }
            },
            detailsHandler = { requestedUrl ->
                when (requestedUrl) {
                    "https://www.lostfilm.today/series/alpha" -> "<html><body></body></html>"
                    "https://www.lostfilm.today/series/alpha/seasons" -> favoriteSeriesSeasonsPageHtml(
                        seriesSlug = "alpha",
                        serialId = "1001",
                        episodes = listOf(
                            SeasonEpisodeRow(
                                seasonNumber = 1,
                                episodeNumber = 2,
                                episodeTitle = "Released Today",
                                releaseDateRu = "15.03.2026",
                                episodeId = "1001001002",
                            ),
                        ),
                    )
                    "https://www.lostfilm.today/series/alpha/season_1/episode_2/" -> seriesEpisodeDetailsHtml(playEpisodeId = "1001001002")
                    "https://www.lostfilm.today/series/beta" -> "<html><body></body></html>"
                    "https://www.lostfilm.today/series/beta/seasons" -> favoriteSeriesSeasonsPageHtml(
                        seriesSlug = "beta",
                        serialId = "2003",
                        episodes = listOf(
                            SeasonEpisodeRow(
                                seasonNumber = 3,
                                episodeNumber = 1,
                                episodeTitle = "Released Earlier",
                                releaseDateRu = "14.03.2026",
                                episodeId = "2003003001",
                            ),
                        ),
                    )
                    else -> error("Unexpected details request: $requestedUrl")
                }
            },
            isAuthenticated = true,
        )

        val result = favoritesRepository.observeFavoriteReleases().last()

        assertTrue(result is FavoriteReleasesResult.Success)
        result as FavoriteReleasesResult.Success
        assertEquals(
            listOf(
                "https://www.lostfilm.today/series/alpha/season_1/episode_2/",
                "https://www.lostfilm.today/series/beta/season_3/episode_1/",
            ),
            result.items.map { it.detailsUrl },
        )
    }

    @Test
    fun loadFavoriteReleases_marksWatchedEpisodesFromSeasonMarksResponse() = runTest {
        val watchedMarksRequests = mutableListOf<String>()
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            accountPageHandler = { path ->
                when (path) {
                    "/my/type_1" -> favoriteSeriesAccountPageHtml()
                    else -> error("Unexpected account path $path")
                }
            },
            detailsHandler = { requestedUrl ->
                when (requestedUrl) {
                    "https://www.lostfilm.today/series/alpha" -> "<html><body></body></html>"

                    "https://www.lostfilm.today/series/alpha/seasons" -> favoriteSeriesSeasonsPageHtml(
                        seriesSlug = "alpha",
                        serialId = "1072",
                        episodes = listOf(
                            SeasonEpisodeRow(
                                seasonNumber = 1,
                                episodeNumber = 2,
                                episodeTitle = "Alpha Episode",
                                releaseDateRu = "15.03.2026",
                                episodeId = "1072001002",
                            ),
                            SeasonEpisodeRow(
                                seasonNumber = 1,
                                episodeNumber = 1,
                                episodeTitle = "Pilot",
                                releaseDateRu = "14.03.2026",
                                episodeId = "1072001001",
                            ),
                        ),
                    )
                    "https://www.lostfilm.today/series/alpha/season_1/episode_2/" -> seriesEpisodeDetailsHtml(playEpisodeId = "1072001002")

                    "https://www.lostfilm.today/series/beta" -> "<html><body></body></html>"

                    "https://www.lostfilm.today/series/beta/seasons" -> favoriteSeriesSeasonsPageHtml(
                        seriesSlug = "beta",
                        serialId = "2088",
                        episodes = listOf(
                            SeasonEpisodeRow(
                                seasonNumber = 3,
                                episodeNumber = 1,
                                episodeTitle = "Beta Episode",
                                releaseDateRu = "13.03.2026",
                                episodeId = "2088003001",
                            ),
                        ),
                    )

                    else -> error("Unexpected details request: $requestedUrl")
                }
            },
            watchedEpisodeMarksHandler = { serialId ->
                watchedMarksRequests += serialId
                when (serialId) {
                    "1072" -> """["1072001002"]"""
                    "2088" -> "[]"
                    else -> error("Unexpected serial id $serialId")
                }
            },
            isAuthenticated = true,
        )

        val result = favoritesRepository.observeFavoriteReleases().last()

        assertTrue(result is FavoriteReleasesResult.Success)
        result as FavoriteReleasesResult.Success
        assertEquals(setOf("1072", "2088"), watchedMarksRequests.toSet())
        assertTrue(result.items.first { it.detailsUrl.endsWith("/season_1/episode_2/") }.isWatched)
        assertFalse(result.items.first { it.detailsUrl.endsWith("/season_1/episode_1/") }.isWatched)
        assertFalse(result.items.first { it.detailsUrl.endsWith("/season_3/episode_1/") }.isWatched)
        assertTrue(result.items.any { it.detailsUrl.endsWith("/season_1/episode_1/") })
    }

    @Test
    fun loadFavoriteReleases_skipsSeriesRootRequest_whenSeasonMarksAreAvailable() = runTest {
        val detailsRequests = mutableListOf<String>()
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            accountPageHandler = { path ->
                when (path) {
                    "/my/type_1" -> """
                        <html>
                            <body>
                                <div class="serials-list-box">
                                    <div class="serial-box">
                                        <img src="/Static/Images/1/Posters/icon.jpg" class="avatar" />
                                        <div class="subscribe-box active" id="fav_1"></div>
                                        <a class="body" href="/series/marshals">
                                            <div class="title-ru">Маршалы</div>
                                        </a>
                                    </div>
                                </div>
                            </body>
                        </html>
                    """.trimIndent()
                    else -> error("Unexpected account path $path")
                }
            },
            detailsHandler = { requestedUrl ->
                detailsRequests += requestedUrl
                when (requestedUrl) {
                    "https://www.lostfilm.today/series/marshals/seasons" -> favoriteSeriesSeasonsPageHtml(
                        seriesSlug = "marshals",
                        serialId = "1072",
                        episodes = listOf(
                            SeasonEpisodeRow(
                                seasonNumber = 1,
                                episodeNumber = 4,
                                episodeTitle = "The Gathering Storm",
                                releaseDateRu = "15.03.2026",
                                episodeId = "1072001004",
                            ),
                        ),
                    )
                    "https://www.lostfilm.today/series/marshals/season_1/episode_4/" -> seriesEpisodeDetailsHtml(playEpisodeId = "1072001004")
                    "https://www.lostfilm.today/series/marshals" -> error("Series root request should be skipped when marks exist")
                    else -> error("Unexpected details request: $requestedUrl")
                }
            },
            watchedEpisodeMarksHandler = { serialId ->
                assertEquals("1072", serialId)
                """["1072001004"]"""
            },
            isAuthenticated = true,
        )

        val result = favoritesRepository.observeFavoriteReleases().last()

        assertTrue(result is FavoriteReleasesResult.Success)
        result as FavoriteReleasesResult.Success
        assertEquals(
            listOf(
                "https://www.lostfilm.today/series/marshals/seasons",
                "https://www.lostfilm.today/series/marshals/season_1/episode_4/",
            ),
            detailsRequests,
        )
        assertTrue(result.items.single().isWatched)
    }

    @Test
    fun loadFavoriteReleases_marksWatchedEpisodesFromSeriesRootGuide_whenSeasonMarksAreEmpty() = runTest {
        val detailsRequests = mutableListOf<String>()
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            accountPageHandler = { path ->
                when (path) {
                    "/my/type_1" -> """
                        <html>
                            <body>
                                <div class="serials-list-box">
                                    <div class="serial-box">
                                        <img src="/Static/Images/1/Posters/icon.jpg" class="avatar" />
                                        <div class="subscribe-box active" id="fav_1"></div>
                                        <a class="body" href="/series/marshals">
                                            <div class="title-ru">Маршалы</div>
                                        </a>
                                    </div>
                                </div>
                            </body>
                        </html>
                    """.trimIndent()

                    else -> error("Unexpected account path $path")
                }
            },
        detailsHandler = { requestedUrl ->
            detailsRequests += requestedUrl
            when (requestedUrl) {
                "https://www.lostfilm.today/series/marshals" -> favoriteSeriesRootPageHtml(
                    seriesSlug = "marshals",
                    watchedEpisodeIds = setOf(
                        "1072001004",
                        "1072001003",
                        "1072001002",
                        "1072001001",
                    ),
                )

                "https://www.lostfilm.today/series/marshals/seasons" -> favoriteSeriesSeasonsPageHtml(
                    seriesSlug = "marshals",
                    serialId = "1072",
                    episodes = listOf(
                        SeasonEpisodeRow(
                            seasonNumber = 1,
                            episodeNumber = 4,
                            episodeTitle = "The Gathering Storm",
                            releaseDateRu = "15.03.2026",
                            episodeId = "1072001004",
                        ),
                        SeasonEpisodeRow(
                            seasonNumber = 1,
                            episodeNumber = 3,
                            episodeTitle = "Road to Nowhere",
                            releaseDateRu = "14.03.2026",
                            episodeId = "1072001003",
                        ),
                        SeasonEpisodeRow(
                            seasonNumber = 1,
                            episodeNumber = 2,
                            episodeTitle = "Zone of Death",
                            releaseDateRu = "10.03.2026",
                            episodeId = "1072001002",
                        ),
                        SeasonEpisodeRow(
                            seasonNumber = 1,
                            episodeNumber = 1,
                            episodeTitle = "Riya Wicioni",
                            releaseDateRu = "04.03.2026",
                            episodeId = "1072001001",
                        ),
                        ),
                    )

                "https://www.lostfilm.today/series/marshals/season_1/episode_4/" -> seriesEpisodeDetailsHtml(playEpisodeId = "1072001004")
                else -> error("Unexpected details request: $requestedUrl")
            }
        },
        watchedEpisodeMarksHandler = { "[]" },
        isAuthenticated = true,
    )

    val result = favoritesRepository.observeFavoriteReleases().last()

        assertTrue(result is FavoriteReleasesResult.Success)
        result as FavoriteReleasesResult.Success
        assertEquals(
            listOf(
                "https://www.lostfilm.today/series/marshals/seasons",
                "https://www.lostfilm.today/series/marshals",
                "https://www.lostfilm.today/series/marshals/season_1/episode_4/",
            ),
            detailsRequests,
        )
        assertEquals(
            listOf(
                "https://www.lostfilm.today/series/marshals/season_1/episode_4/",
                "https://www.lostfilm.today/series/marshals/season_1/episode_3/",
                "https://www.lostfilm.today/series/marshals/season_1/episode_2/",
                "https://www.lostfilm.today/series/marshals/season_1/episode_1/",
            ),
            result.items.map { it.detailsUrl },
        )
        assertTrue(result.items.all { it.isWatched })
    }

    @Test
    fun loadFavoriteReleases_keepsOnlyLatestSeasonPerSeriesBeforeTmdbEnrichment() = runTest {
        val tmdbResolvedDetailsUrls = mutableListOf<String>()
        val tmdbResolver = createCountingTmdbResolver(tmdbResolvedDetailsUrls)
        val dateFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")
        val alphaEpisodes = buildList {
            addAll((1..5).map { episodeNumber ->
                SeasonEpisodeRow(
                    seasonNumber = 1,
                    episodeNumber = episodeNumber,
                    episodeTitle = "Alpha Season 1 Episode $episodeNumber",
                    releaseDateRu = LocalDate.of(2026, 1, episodeNumber).format(dateFormatter),
                    episodeId = "1001001${episodeNumber.toString().padStart(3, '0')}",
                )
            })
            addAll((1..5).map { episodeNumber ->
                SeasonEpisodeRow(
                    seasonNumber = 2,
                    episodeNumber = episodeNumber,
                    episodeTitle = "Alpha Season 2 Episode $episodeNumber",
                    releaseDateRu = LocalDate.of(2026, 2, episodeNumber).format(dateFormatter),
                    episodeId = "1001002${episodeNumber.toString().padStart(3, '0')}",
                )
            })
        }
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            accountPageHandler = { path ->
                when (path) {
                    "/my/type_1" -> favoriteSeriesAccountPageHtml()
                    else -> error("Unexpected account path $path")
                }
            },
            detailsHandler = { requestedUrl ->
                when (requestedUrl) {
                    "https://www.lostfilm.today/series/alpha" -> "<html><body></body></html>"
                    "https://www.lostfilm.today/series/alpha/seasons" -> favoriteSeriesSeasonsPageHtml(
                        seriesSlug = "alpha",
                        serialId = "1001",
                        episodes = alphaEpisodes,
                    )
                    "https://www.lostfilm.today/series/beta" -> "<html><body></body></html>"
                    "https://www.lostfilm.today/series/beta/seasons" -> favoriteSeriesSeasonsPageHtml(
                        seriesSlug = "beta",
                        serialId = "2003",
                        episodes = emptyList(),
                    )
                    else -> error("Unexpected details request: $requestedUrl")
                }
            },
            isAuthenticated = true,
            tmdbResolver = tmdbResolver,
        )

        val result = favoritesRepository.observeFavoriteReleases().last()

        assertTrue(result is FavoriteReleasesResult.Success)
        result as FavoriteReleasesResult.Success
        assertEquals(
            listOf(
                "https://www.lostfilm.today/series/alpha/season_2/episode_5/",
                "https://www.lostfilm.today/series/alpha/season_2/episode_4/",
                "https://www.lostfilm.today/series/alpha/season_2/episode_3/",
                "https://www.lostfilm.today/series/alpha/season_2/episode_2/",
                "https://www.lostfilm.today/series/alpha/season_2/episode_1/",
            ),
            result.items.map { it.detailsUrl },
        )
        assertEquals(listOf(0, 1, 2, 3, 4), result.items.map { it.positionInPage })
        assertTrue(tmdbResolvedDetailsUrls.isEmpty())
    }

    @Test
    fun loadFavoriteReleases_limitsMostRecentItemsBeforeTmdbEnrichment() = runTest {
        val tmdbResolvedDetailsUrls = mutableListOf<String>()
        val tmdbResolver = createCountingTmdbResolver(tmdbResolvedDetailsUrls)
        val favoritesLimit = 30
        val totalSeries = favoritesLimit + 5
        val dateFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")
        val startDate = LocalDate.of(2026, 2, 1)
        val accountPageHtml = buildString {
            appendLine("<html>")
            appendLine("  <body>")
            appendLine("    <div class=\"serials-list-box\">")
            repeat(totalSeries) { index ->
                appendLine("      <div class=\"serial-box\">")
                appendLine("        <img src=\"/Static/Images/$index/Posters/icon.jpg\" class=\"avatar\" />")
                appendLine("        <div class=\"subscribe-box active\" title=\"Сериал добавлен в избранное\" id=\"fav_$index\"></div>")
                appendLine("        <a class=\"body\" href=\"/series/series$index\">")
                appendLine("          <div class=\"title-ru\">Series $index</div>")
                appendLine("        </a>")
                appendLine("      </div>")
            }
            appendLine("    </div>")
            appendLine("  </body>")
            appendLine("</html>")
        }
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            accountPageHandler = { path ->
                when (path) {
                    "/my/type_1" -> accountPageHtml
                    else -> error("Unexpected account path $path")
                }
            },
            detailsHandler = { requestedUrl ->
                when {
                    requestedUrl.startsWith("https://www.lostfilm.today/series/series") &&
                        requestedUrl.endsWith("/seasons") -> {
                        val slug = requestedUrl
                            .removePrefix("https://www.lostfilm.today/series/")
                            .removeSuffix("/seasons")
                        val index = slug.removePrefix("series").toInt()
                        favoriteSeriesSeasonsPageHtml(
                            seriesSlug = slug,
                            serialId = "serialId$index",
                            episodes = listOf(
                                SeasonEpisodeRow(
                                    seasonNumber = 1,
                                    episodeNumber = 1,
                                    episodeTitle = "Series $index Episode 1",
                                    releaseDateRu = startDate.plusDays(index.toLong()).format(dateFormatter),
                                    episodeId = "series${index}001",
                                ),
                            ),
                        )
                    }
                    requestedUrl.startsWith("https://www.lostfilm.today/series/series") -> "<html><body></body></html>"
                    else -> error("Unexpected details request: $requestedUrl")
                }
            },
            watchedEpisodeMarksHandler = { serialId -> """["$serialId"]""" },
            isAuthenticated = true,
            tmdbResolver = tmdbResolver,
        )

        val result = favoritesRepository.observeFavoriteReleases().last()

        assertTrue(result is FavoriteReleasesResult.Success)
        result as FavoriteReleasesResult.Success
        assertEquals(favoritesLimit, result.items.size)
        val latestIndex = totalSeries - 1
        val oldestIndex = totalSeries - favoritesLimit
        assertEquals(
            "https://www.lostfilm.today/series/series$latestIndex/season_1/episode_1/",
            result.items.first().detailsUrl,
        )
        assertEquals(
            "https://www.lostfilm.today/series/series$oldestIndex/season_1/episode_1/",
            result.items.last().detailsUrl,
        )
        assertFalse(result.items.any { it.detailsUrl.endsWith("/series${oldestIndex - 1}/season_1/episode_1/") })
        assertTrue(tmdbResolvedDetailsUrls.isEmpty())
    }

    @Test
    fun loadFavoriteReleases_returnsUnavailable_whenFavoriteSeriesPageFails() = runTest {
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            accountPageHandler = { throw IOException("offline") },
            isAuthenticated = true,
        )

        val result = favoritesRepository.observeFavoriteReleases().last()

        assertTrue(result is FavoriteReleasesResult.Unavailable)
    }

    @Test
    fun loadFavoriteReleases_servesFromRoomCache_whenCacheIsFresh() = runTest {
        // Seed Room with cached favorite releases (fetched 5 minutes ago — within 15-min TTL).
        val cachedFetchedAt = NOW - 5 * 60 * 1000L
        releaseDao.replaceFavoriteReleasesCache(
            items = listOf(
                FavoriteReleaseCacheEntity(
                    detailsUrl = "https://www.lostfilm.today/series/alpha/season_1/episode_2/",
                    kind = "SERIES",
                    titleRu = "Alpha",
                    episodeTitleRu = "Alpha Episode",
                    seasonNumber = 1,
                    episodeNumber = 2,
                    releaseDateRu = "14.03.2026",
                    posterUrl = "",
                    positionInList = 0,
                    fetchedAt = cachedFetchedAt,
                    isWatched = false,
                ),
            ),
            metadata = FavoriteReleaseCacheMetadataEntity(
                fetchedAt = cachedFetchedAt,
                favoriteSeriesCount = 1,
                itemCount = 1,
            ),
        )
        // Network should NOT be touched — account page handler would error if called.
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            accountPageHandler = { error("Room cache should prevent network fan-out") },
            isAuthenticated = true,
        )

        val result = favoritesRepository.observeFavoriteReleases().last()

        assertTrue(result is FavoriteReleasesResult.Success)
        result as FavoriteReleasesResult.Success
        assertEquals(1, result.items.size)
        assertEquals("Alpha", result.items.first().titleRu)
        assertEquals(1, result.favoriteSeriesCount)
    }

    @Test
    fun favoriteReleasesDoNotReuseRoomRowsOrWatchedMarksAfterSwitchingAccount() = runTest {
        val storage = FavoriteSeriesCache(ApplicationProvider.getApplicationContext())
        var account: String? = "account-a"
        var offline = false
        fun openRepository() {
            createRepository(
                pageHandler = { error("Unexpected release page request") },
                accountPageHandler = {
                    if (offline) throw IOException("Offline")
                    val page = favoriteSeriesAccountPageHtml()
                    if (account == "account-a") page else page.replace(
                        """class="subscribe-box active" title="Сериал добавлен в избранное. Удалить из избранного?" id="fav_2"""",
                        """class="subscribe-box" title="Добавить сериал в избранное" id="fav_2"""",
                    )
                },
                detailsHandler = { url ->
                    if (!url.endsWith("/seasons")) "<html></html>" else {
                        val slug = url.substringBeforeLast('/').substringAfterLast('/')
                        val serialId = if (slug == "alpha") "1072" else "2088"
                        favoriteSeriesSeasonsPageHtml(slug, serialId, listOf(
                            SeasonEpisodeRow(1, 1, "Pilot", "14.03.2026", "${serialId}001001"),
                        ))
                    }
                },
                watchedEpisodeMarksHandler = { id ->
                    if (account == "account-a" && id == "1072") """["1072001001"]""" else "[]"
                },
                isAuthenticated = true,
                favoriteSeriesCache = storage,
                activeSessionKey = { account },
            )
        }

        openRepository()
        val a = favoritesRepository.observeFavoriteReleases().last() as FavoriteReleasesResult.Success
        assertEquals(setOf("Alpha", "Beta"), a.items.map { it.titleRu }.toSet())
        assertTrue(a.items.single { it.titleRu == "Alpha" }.isWatched)
        account = null
        assertTrue(favoritesRepository.observeFavoriteReleases().last() is FavoriteReleasesResult.Unavailable)

        account = "account-b"
        offline = true
        val whileOffline = favoritesRepository.observeFavoriteReleases().toList()
        assertTrue(whileOffline.single() is FavoriteReleasesResult.Unavailable)
        offline = false
        val b = favoritesRepository.observeFavoriteReleases().last() as FavoriteReleasesResult.Success
        assertEquals("Alpha", b.items.single().titleRu)
        assertFalse(b.items.single().isWatched)

        openRepository()
        offline = true
        val restored = favoritesRepository.observeFavoriteReleases().last() as FavoriteReleasesResult.Success
        assertEquals(b.items, restored.items)
        account = "account-a"
        assertTrue(favoritesRepository.observeFavoriteReleases().toList().single() is FavoriteReleasesResult.Unavailable)
    }

    @Test
    fun loadFavoriteReleases_persistsToRoomCache_afterSuccessfulFanOut() = runTest {
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            accountPageHandler = { path ->
                when (path) {
                    "/my/type_1" -> favoriteSeriesAccountPageHtml()
                    else -> error("Unexpected account path $path")
                }
            },
            detailsHandler = { requestedUrl ->
                when (requestedUrl) {
                    "https://www.lostfilm.today/series/alpha" -> "<html><body></body></html>"
                    "https://www.lostfilm.today/series/alpha/seasons" -> favoriteSeriesSeasonsPageHtml(
                        seriesSlug = "alpha",
                        serialId = "1001",
                        episodes = listOf(
                            SeasonEpisodeRow(
                                seasonNumber = 1,
                                episodeNumber = 2,
                                episodeTitle = "Alpha Episode",
                                releaseDateRu = "14.03.2026",
                                episodeId = "1001001002",
                            ),
                        ),
                    )
                    "https://www.lostfilm.today/series/beta" -> "<html><body></body></html>"
                    "https://www.lostfilm.today/series/beta/seasons" -> favoriteSeriesSeasonsPageHtml(
                        seriesSlug = "beta",
                        serialId = "2003",
                        episodes = listOf(
                            SeasonEpisodeRow(
                                seasonNumber = 3,
                                episodeNumber = 1,
                                episodeTitle = "Beta Episode",
                                releaseDateRu = "13.03.2026",
                                episodeId = "2003003001",
                            ),
                        ),
                    )
                    else -> error("Unexpected details request: $requestedUrl")
                }
            },
            isAuthenticated = true,
        )

        favoritesRepository.observeFavoriteReleases().last()

        // Verify data was persisted to Room.
        val roomMetadata = releaseDao.getFavoriteReleaseCacheMetadata()
        assertNotNull(roomMetadata)
        assertEquals(2, roomMetadata!!.favoriteSeriesCount)
        assertEquals(2, roomMetadata.itemCount)
        val roomItems = releaseDao.getFavoriteReleasesCache()
        assertEquals(2, roomItems.size)
        assertEquals(
            listOf(
                "https://www.lostfilm.today/series/alpha/season_1/episode_2/",
                "https://www.lostfilm.today/series/beta/season_3/episode_1/",
            ),
            roomItems.map { it.detailsUrl },
        )
    }

    @Test
    fun setFavorite_invalidatesRoomFavoriteReleasesCache() = runTest {
        // Seed Room cache.
        val cachedFetchedAt = NOW - 1_000L
        releaseDao.replaceFavoriteReleasesCache(
            items = listOf(
                FavoriteReleaseCacheEntity(
                    detailsUrl = "https://www.lostfilm.today/series/alpha/season_1/episode_2/",
                    kind = "SERIES",
                    titleRu = "Alpha",
                    episodeTitleRu = null,
                    seasonNumber = 1,
                    episodeNumber = 2,
                    releaseDateRu = "14.03.2026",
                    posterUrl = "",
                    positionInList = 0,
                    fetchedAt = cachedFetchedAt,
                    isWatched = false,
                ),
            ),
            metadata = FavoriteReleaseCacheMetadataEntity(
                fetchedAt = cachedFetchedAt,
                favoriteSeriesCount = 1,
                itemCount = 1,
            ),
        )
        val detailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
        val favoritePageUrl = "https://www.lostfilm.today/series/9-1-1/"
        seedDetails(detailsUrl = detailsUrl, fetchedAt = NOW - 1_000L)
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = { requestedUrl ->
                assertEquals(favoritePageUrl, requestedUrl)
                seriesFavoritePageHtml(isFavorite = false, includeSessionToken = true)
            },
            favoriteToggleHandler = { _, _, _ ->
                FavoriteToggleNetworkResult.ToggledOn
            },
            isAuthenticated = true,
        )

        val result = favoritesRepository.setFavorite(detailsUrl = detailsUrl, targetFavorite = true)

        assertEquals(FavoriteMutationResult.Updated, result)
        // Room cache should have been cleared.
        assertTrue(releaseDao.getFavoriteReleasesCache().isEmpty())
        assertTrue(releaseDao.getFavoriteReleaseCacheMetadata() == null)
    }

    @Test
    fun setEpisodeWatched_invalidatesRoomFavoriteReleasesCache() = runTest {
        // Seed Room cache.
        val cachedFetchedAt = NOW - 1_000L
        releaseDao.replaceFavoriteReleasesCache(
            items = listOf(
                FavoriteReleaseCacheEntity(
                    detailsUrl = "https://www.lostfilm.today/series/alpha/season_1/episode_2/",
                    kind = "SERIES",
                    titleRu = "Alpha",
                    episodeTitleRu = null,
                    seasonNumber = 1,
                    episodeNumber = 2,
                    releaseDateRu = "14.03.2026",
                    posterUrl = "",
                    positionInList = 0,
                    fetchedAt = cachedFetchedAt,
                    isWatched = false,
                ),
            ),
            metadata = FavoriteReleaseCacheMetadataEntity(
                fetchedAt = cachedFetchedAt,
                favoriteSeriesCount = 1,
                itemCount = 1,
            ),
        )
        val detailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
        seedPage(pageNumber = 1, fetchedAt = NOW - 1_000L)
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            detailsHandler = {
                fixture("series-details.html").replace(
                    oldValue = "let UserData = {};",
                    newValue = """
                        let UserData = {};
                        UserData.id = 42;
                        UserData.session = 'ajax-session-token';
                    """.trimIndent(),
                )
            },
            markEpisodeHandler = { _, _, _, _ -> true },
            isAuthenticated = true,
        )

        repository.setEpisodeWatched(
            detailsUrl = detailsUrl,
            playEpisodeId = "362009013",
            targetWatched = true,
        )

        // Room cache should have been cleared.
        assertTrue(releaseDao.getFavoriteReleasesCache().isEmpty())
        assertTrue(releaseDao.getFavoriteReleaseCacheMetadata() == null)
    }

    @Test
    fun newPagesFetchInParallelButBecomeVisibleInOrderWithoutRepeatingHttp() = runTest {
        val window = NewReleaseWindow(this)
        val third = CompletableDeferred<Unit>()
        val normal = mutableListOf<Int>()
        val ahead = java.util.concurrent.ConcurrentLinkedQueue<Int>()
        val repository = createRepository(
            pageHandler = { number ->
                normal.add(number)
                if (number == 2) withContext(Dispatchers.IO) {
                    check(withTimeoutOrNull(5_000) { third.await() } != null)
                }
                fixture("new-page-$number.html")
            },
            previewHandler = { number ->
                ahead.add(number)
                third.complete(Unit)
                fixture("new-page-2.html").replace("/series/", "/series/next_")
            },
        )
        repository.observePage(1, window).first()
        window.focus(0)
        val second = repository.observePage(2, window).first { it is PageState.Content && !it.isStale }
        assertEquals(2, (second as PageState.Content).pageNumber)
        assertTrue(second.items.all { it.pageNumber <= 2 })
        assertTrue(releaseDao.getPageMetadata(3) == null)
        window.focus(1)
        window.focus(0)
        val result = repository.observePage(3, window).first { it is PageState.Content && !it.isStale }
        assertTrue((result as PageState.Content).items.any { it.pageNumber == 3 })
        assertEquals(listOf(1, 2), normal)
        assertEquals(listOf(3), ahead.toList())
    }

    @Test
    fun newPagesDoNotPrefetchAFreshRoomPage() = runTest {
        val window = NewReleaseWindow(this)
        val previews = java.util.concurrent.ConcurrentLinkedQueue<Int>()
        val repository = createRepository(
            pageHandler = { fixture("new-page-$it.html") },
            previewHandler = { previews.add(it); null },
        )
        repository.observePage(1, window).first()
        seedPage(pageNumber = 3, fetchedAt = NOW)
        window.focus(0)
        repository.observePage(2, window).first { it is PageState.Content && !it.isStale }
        window.take(3)?.await()
        assertTrue(previews.isEmpty())
    }

    @Test
    fun observeNextPageShowsCardsWhileWatchingMarksAreStillLoading() = runTest {
        val gate = CompletableDeferred<Unit>()
        val marksStarted = CompletableDeferred<Unit>()
        val freshPage = CompletableDeferred<PageState.Content>()
        val detailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
            watchedEpisodeMarksHandler = { serialId ->
                marksStarted.complete(Unit)
                gate.await()
                if (serialId == "362") """["362009013"]""" else "[]"
            },
            isAuthenticated = true,
        )

        val emissions = mutableListOf<PageState.Content>()
        val job = launch(Dispatchers.Default) {
            repository.observePage(2).collect { state ->
                if (state is PageState.Content) {
                    emissions += state
                    freshPage.complete(state)
                }
            }
        }
        val first = withContext(Dispatchers.IO) {
            withTimeoutOrNull(5_000) {
                marksStarted.await()
                freshPage.await()
            }
        }
        try {
            assertFalse(requireNotNull(first).items.single { it.detailsUrl == detailsUrl }.isWatched)
        } finally {
            gate.complete(Unit)
        }
        job.joinWithin5s()
        assertTrue(emissions.last().items.single { it.detailsUrl == detailsUrl }.isWatched)
        assertTrue(releaseDao.getSummary(detailsUrl)?.isWatched == true)
    }

    @Test
    fun observeNextPageFinishesMarksInterruptedByPaging() = runTest {
        val detailsUrl = "https://www.lostfilm.today/series/9-1-1/season_9/episode_13/"
        val repository = createRepository(
            pageHandler = { page -> fixture("new-page-$page.html") },
            watchedEpisodeMarksHandler = { serialId ->
                if (serialId == "362") """["362009013"]""" else "[]"
            },
            isAuthenticated = true,
        )

        val pageOne = repository.observePage(1).first() as PageState.Content
        assertFalse(pageOne.items.single { it.detailsUrl == detailsUrl }.isWatched)
        val pageTwo = repository.observePage(2).toList().filterIsInstance<PageState.Content>().last()
        assertTrue(pageTwo.items.any { it.pageNumber == 2 })
        assertTrue(pageTwo.items.single { it.detailsUrl == detailsUrl }.isWatched)
    }

    @Test
    fun observePage_emitsFreshPageBeforeEnrichmentCompletes() = runTest {
        val releaseGate = CompletableDeferred<Unit>()

        val observation = observePageWithGatedEnrichment(releaseGate)

        val fresh = observation.fresh
        assertTrue(fresh.items.isNotEmpty())
        assertTrue(fresh.items.all { it.posterUrl.isBlank() })

        releaseGate.complete(Unit)
        observation.job.joinWithin5s()

        val enriched = observation.emissions.filterIsInstance<PageState.Content>().last()
        assertTrue(enriched.items.any { it.posterUrl.isNotBlank() })
    }

    @Test
    fun observePage_persistsArtworkIntoRoomAsItResolves() = runTest {
        val releaseGate = CompletableDeferred<Unit>()

        val observation = observePageWithGatedEnrichment(releaseGate)

        val whileGated = releaseDao.getSummariesUpToPage(1)
        assertTrue(whileGated.isNotEmpty())
        assertTrue(
            "Пока постеры не пришли, в Room должен лежать пустой арт",
            whileGated.all { it.posterUrl.isBlank() },
        )

        releaseGate.complete(Unit)
        observation.job.joinWithin5s()

        val afterGate = releaseDao.getSummariesUpToPage(1)
        assertTrue("Арт должен быть записан в Room", afterGate.any { it.posterUrl.isNotBlank() })
    }

    @Test
    fun observePage_keepsWatchedFlagSetDuringEnrichment() = runTest {
        val releaseGate = CompletableDeferred<Unit>()

        val observation = observePageWithGatedEnrichment(releaseGate)
        val targetUrl = observation.fresh.items.first().detailsUrl

        releaseDao.updateSummaryWatched(targetUrl, true)
        releaseGate.complete(Unit)
        observation.job.joinWithin5s()

        val stored = releaseDao.getSummary(targetUrl)
        requireNotNull(stored)
        assertTrue("Прогрессивное обогащение не должно сбрасывать isWatched", stored.isWatched)
    }

    @Test
    fun observePage_keepsWatchedFlagChangedAfterFetch_inEmittedItems() = runTest {
        val releaseGate = CompletableDeferred<Unit>()

        val observation = observePageWithGatedEnrichment(releaseGate)
        val targetUrl = observation.fresh.items.first().detailsUrl

        releaseDao.updateSummaryWatched(targetUrl, true)
        releaseGate.complete(Unit)
        observation.job.joinWithin5s()

        val lastEmission = observation.emissions.filterIsInstance<PageState.Content>().last()
        val target = lastEmission.items.first { it.detailsUrl == targetUrl }
        assertTrue("Прогрессивная эмиссия не должна откатывать отметку просмотра", target.isWatched)
    }

    @Test
    fun observePage_emitsError_whenNetworkFailsWithoutCache() = runTest {
        val repository = createRepository(
            pageHandler = { throw IOException("offline") },
        )

        val emissions = repository.observePage(1).toList()

        assertEquals(1, emissions.size)
        val error = emissions.single() as PageState.Error
        assertEquals("offline", error.message)
    }

    @Test
    fun observePage_propagatesCancellation_midEnrichment() = runTest {
        val releaseGate = CompletableDeferred<Unit>()

        val observation = observePageWithGatedEnrichment(releaseGate)

        observation.job.cancel()
        observation.job.joinWithin5s()

        assertFalse(
            "Отмена коллектора должна пробрасываться, а не проглатываться",
            observation.completedNormally.await(),
        )
    }

    @Test
    fun observePage_sweepsExpiredCache_onFreshInstallPath() = runTest {
        seedPage(pageNumber = 1, fetchedAt = NOW - 5 * 60 * 1000L)
        // Протухшая вторая страница: её не трогает replacePage первой, видно только
        // результат cleanupExpiredDataIfNeeded.
        seedPage(pageNumber = 2, fetchedAt = NOW - SEVEN_DAYS_MS - 2_000L)
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html") },
        )

        repository.observePage(1).toList()

        assertTrue("Свежая страница должна остаться", releaseDao.getPageSummaries(1).isNotEmpty())
        assertTrue("Протухшая страница должна быть вычищена", releaseDao.getPageSummaries(2).isEmpty())
        assertTrue("Метаданные протухшей страницы должны быть вычищены", releaseDao.getPageMetadata(2) == null)
    }

    @Test
    fun observePage_emitsOnlyStaleContent_whenNetworkFailsWithCache() = runTest {
        seedPage(pageNumber = 1, fetchedAt = NOW - SEVEN_DAYS_MS / 2)
        val repository = createRepository(
            pageHandler = { throw IOException("offline") },
            tmdbResolver = PosterTmdbResolver(),
        )

        val emissions = repository.observePage(1).toList()

        val contents = emissions.filterIsInstance<PageState.Content>()
        assertEquals(2, contents.size)
        assertTrue(contents.all { it.isStale })
        assertTrue(
            "Путь ленты не должен блокироваться на обогащении кэша",
            contents.all { content -> content.items.all { it.posterUrl.contains("/Static/Images/") } },
        )
    }

    private class GatedObservation(
        val emissions: MutableList<PageState>,
        val fresh: PageState.Content,
        val completedNormally: Deferred<Boolean>,
        val job: Job,
    )

    /**
     * Собирает [LostFilmRepository.observePage] с резолвером, который висит на гейте:
     * возвращает управление сразу после свежей эмиссии, до того как пришёл хоть один постер.
     * Таймауты ждём на реальном диспетчере: executor запросов Room невидим для
     * TestCoroutineScheduler, и runTest на нём прокрутит виртуальное время до таймаута
     * и отменит сбор корректного flow.
     */
    private suspend fun TestScope.observePageWithGatedEnrichment(
        gate: CompletableDeferred<Unit>,
    ): GatedObservation {
        val repository = createRepository(
            pageHandler = { fixture("new-page-1.html").withoutNativeArtwork() },
            tmdbResolver = GatedTmdbResolver(gate),
        )
        val emissions = mutableListOf<PageState>()
        val freshEmission = CompletableDeferred<PageState.Content>()
        val completedNormally = CompletableDeferred<Boolean>()
        val job = launch(Dispatchers.Default) {
            try {
                repository.observePage(1).collect { state ->
                    emissions += state
                    if (state is PageState.Content && !state.isStale && !freshEmission.isCompleted) {
                        freshEmission.complete(state)
                    }
                }
                completedNormally.complete(true)
            } catch (exception: CancellationException) {
                completedNormally.complete(false)
            }
        }
        val fresh = requireNotNull(
            withContext(Dispatchers.IO) {
                withTimeoutOrNull(5_000) { freshEmission.await() }
            },
        ) { "Свежая страница должна прийти до того, как резолвер что-то отдаст" }
        return GatedObservation(
            emissions = emissions,
            fresh = fresh,
            completedNormally = completedNormally,
            job = job,
        )
    }

    @Test
    fun loadSchedule_doesNotFetchDetailsForMissingPosters() = runTest {
        // Постеры в расписании берём из разметки страницы расписания или из TMDB.
        // Заведомо пустой разбор страницы деталей не может дать адрес картинки, но
        // раньше на каждый пункт без постера всё равно уходил сетевой запрос:
        // при 20–40 пунктах в месяц это заметный трафик впустую.
        val requestedDetailsUrls = mutableListOf<String>()
        val repository = createRepository(
            pageHandler = { throw IOException("Лента не должна запрашиваться") },
            detailsHandler = { detailsUrl ->
                requestedDetailsUrls += detailsUrl
                // Табличная фикстура: в ней у всех пунктов posterUrl == null,
                // то есть ровно тот случай, что раньше уходил в сетевой запрос.
                fixture("schedule.html")
            },
        )

        val result = repository.loadSchedule()

        assertTrue(result is ScheduleResult.Success)
        val items = (result as ScheduleResult.Success).schedule.days.flatMap { it.items }
        assertTrue("Фикстура расписания должна содержать пункты", items.isNotEmpty())
        assertTrue(
            "Расписание не должно ходить за постерами на страницу деталей: $requestedDetailsUrls",
            requestedDetailsUrls == listOf("https://www.lostfilm.today/schedule/my_0/type_0"),
        )
    }

    @Test
    fun observeSchedule_keepsSiteThumbnailsWithoutFetchingDetails() = runTest {
        val requestedUrls = mutableListOf<String>()
        val repository = createRepository(
            pageHandler = { error("Unexpected feed request") },
            detailsHandler = { url -> requestedUrls += url; fixture("schedule-list.html") },
            tmdbResolver = PosterTmdbResolver(),
        )
        val results = repository.observeSchedule().toList().filterIsInstance<ScheduleResult.Success>()
        assertTrue(results.first().schedule.days.flatMap { it.items }.any {
            it.posterUrl?.contains("/Static/Images/") == true
        })
        assertEquals(listOf("https://www.lostfilm.today/schedule/my_0/type_0"), requestedUrls)
    }

    @Test
    fun observeSchedule_reopensFromDiskWithPostersAndRefreshesWithoutBlocking() = runTest {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        var now = NOW
        var requests = 0
        val initial = createRepository(
            pageHandler = { error("Unexpected feed request") },
            detailsHandler = { requests++; fixture("schedule-list.html") },
            tmdbResolver = PosterTmdbResolver(),
            scheduleCache = ScheduleCache(context),
            repositoryClock = { now },
        )
        val populated = initial.observeSchedule().toList().last() as ScheduleResult.Success
        assertTrue(populated.schedule.days.flatMap { it.items }.all { it.posterUrl != null })

        val reopened = createRepository(
            pageHandler = { error("Unexpected feed request") },
            detailsHandler = { requests++; throw IOException("No connection") },
            scheduleCache = ScheduleCache(context),
            repositoryClock = { now },
        )
        assertEquals(listOf(populated), reopened.observeSchedule().toList())
        assertEquals(1, requests)

        now += 6 * 60 * 1000L
        assertEquals(listOf(populated), reopened.observeSchedule().toList())
        assertEquals(2, requests)
    }

    private suspend fun Job.joinWithin5s() {
        assertTrue(
            "Коллектор observePage не завершился за 5 секунд",
            withContext(Dispatchers.IO) {
                withTimeoutOrNull(5_000) { this@joinWithin5s.join() }
            } != null,
        )
    }

    private suspend fun seedPage(pageNumber: Int, fetchedAt: Long) {
        val parsed = LostFilmListParser().parse(
            html = fixture("new-page-1.html"),
            pageNumber = pageNumber,
            fetchedAt = fetchedAt,
        )

        releaseDao.replacePage(
            pageNumber = pageNumber,
            summaries = parsed.map(ReleaseSummaryEntity::fromModel),
            metadata = PageCacheMetadataEntity(
                pageNumber = pageNumber,
                fetchedAt = fetchedAt,
                itemCount = parsed.size,
            ),
        )
    }

    private suspend fun seedDetails(detailsUrl: String, fetchedAt: Long) {
        val parsed = LostFilmDetailsParser().parseSeries(
            html = fixture("series-details.html"),
            detailsUrl = detailsUrl,
            fetchedAt = fetchedAt,
        )

        releaseDao.upsertDetails(ReleaseDetailsEntity.fromModel(parsed))
    }

    private fun createRepository(
        pageHandler: suspend (Int) -> String,
        detailsHandler: suspend (String) -> String = { error("Unexpected details request: $it") },
        torrentHandler: suspend (String) -> String = { error("Unexpected torrent request: $it") },
        torrentPageHandler: suspend (String) -> String = { error("Unexpected torrent page request: $it") },
        markEpisodeHandler: suspend (String, String, String, Boolean) -> Boolean = { _, _, _, _ ->
            error("Unexpected mark episode request")
        },
        watchedEpisodeMarksHandler: suspend (String) -> String = { "[]" },
        favoriteToggleHandler: suspend (String, Int, String) -> FavoriteToggleNetworkResult = { _, _, _ ->
            error("Unexpected favorite toggle request")
        },
        accountPageHandler: suspend (String) -> String = { error("Unexpected account page request: $it") },
        isAuthenticated: Boolean = false,
        tmdbResolver: TmdbPosterResolver = createFakeTmdbResolver(),
        catalogPosterIndex: CatalogPosterIndex? = null,
        favoriteSeriesCache: FavoriteSeriesCache? = null,
        activeSessionKey: suspend () -> String? = { null },
        favoriteSeriesClock: () -> Long = { NOW },
        scheduleCache: ScheduleCache? = null,
        catalogPageCache: CatalogPageCache? = null,
        repositoryClock: () -> Long = { NOW },
        previewHandler: suspend (Int) -> String? = { null },
    ): LostFilmRepository {
        val fakeHttpClient = FakeLostFilmHttpClient(
            pageHandler = pageHandler,
            previewHandler = previewHandler,
            detailsHandler = detailsHandler,
            torrentHandler = torrentHandler,
            torrentPageHandler = torrentPageHandler,
            markEpisodeHandler = markEpisodeHandler,
            watchedEpisodeMarksHandler = watchedEpisodeMarksHandler,
            favoriteToggleHandler = favoriteToggleHandler,
            accountPageHandler = accountPageHandler,
        )
        val tmdbEnrichmentService = TmdbEnrichmentServiceImpl(
            tmdbResolver = tmdbResolver,
            releaseDao = releaseDao
        )
        favoritesRepository = FavoritesRepositoryImpl(
            httpClient = fakeHttpClient,
            releaseDao = releaseDao,
            tmdbEnrichmentService = tmdbEnrichmentService,
            hasAuthenticatedSession = { isAuthenticated },
            clock = favoriteSeriesClock,
            favoriteSeriesCache = favoriteSeriesCache,
            catalogPosterIndex = catalogPosterIndex,
            activeSessionKey = activeSessionKey,
        )
        return LostFilmRepositoryImpl(
            httpClient = fakeHttpClient,
            releaseDao = releaseDao,
            tmdbPosterDao = tmdbPosterDao,
            listParser = LostFilmListParser(),
            detailsParser = LostFilmDetailsParser(),
            favoriteSeriesParser = LostFilmFavoriteSeriesParser(),
            seasonEpisodesParser = LostFilmSeasonEpisodesParser(),
            hasAuthenticatedSession = { isAuthenticated },
            tmdbResolver = tmdbResolver,
            tmdbEnrichmentService = tmdbEnrichmentService,
            favoritesRepository = dagger.internal.DoubleCheck.lazy { favoritesRepository },
            clock = repositoryClock,
            feedSessionKey = activeSessionKey,
            catalogPosterIndex = catalogPosterIndex,
            scheduleCache = scheduleCache,
            catalogPageCache = catalogPageCache,
        )
    }
}

private class PosterTmdbResolver : TmdbPosterResolver {
    override suspend fun resolve(
        detailsUrl: String,
        titleRu: String,
        kind: com.kraat.lostfilmnewtv.data.model.ReleaseKind,
        originalReleaseYear: Int?,
    ): TmdbImageUrls = TmdbImageUrls(
        posterUrl = "https://image.tmdb.org/t/p/w780/$detailsUrl.jpg",
        backdropUrl = "https://image.tmdb.org/t/p/w1280/$detailsUrl.jpg",
    )
}

private class GatedTmdbResolver(
    private val gate: CompletableDeferred<Unit>,
) : TmdbPosterResolver {
    override suspend fun resolve(
        detailsUrl: String,
        titleRu: String,
        kind: com.kraat.lostfilmnewtv.data.model.ReleaseKind,
        originalReleaseYear: Int?,
    ): TmdbImageUrls {
        gate.await()
        return TmdbImageUrls(
            posterUrl = "https://image.tmdb.org/t/p/w780/$detailsUrl.jpg",
            backdropUrl = "https://image.tmdb.org/t/p/w1280/$detailsUrl.jpg",
        )
    }
}

private class FakeLostFilmHttpClient(
    private val previewHandler: suspend (Int) -> String? = { null },
    private val pageHandler: suspend (Int) -> String,
    private val detailsHandler: suspend (String) -> String,
    private val torrentHandler: suspend (String) -> String,
    private val torrentPageHandler: suspend (String) -> String,
    private val markEpisodeHandler: suspend (String, String, String, Boolean) -> Boolean,
    private val watchedEpisodeMarksHandler: suspend (String) -> String,
    private val favoriteToggleHandler: suspend (String, Int, String) -> FavoriteToggleNetworkResult,
    private val accountPageHandler: suspend (String) -> String,
) : LostFilmHttpClient {
    override suspend fun fetchNewPage(pageNumber: Int): String = pageHandler(pageNumber)

    override suspend fun prefetchNewPage(server: String, pageNumber: Int): String? = previewHandler(pageNumber)

    override suspend fun fetchDetails(detailsUrl: String): String {
        return detailsHandler(detailsUrl)
    }

    override suspend fun fetchSeasonWatchedEpisodeMarks(refererUrl: String, serialId: String): String {
        return watchedEpisodeMarksHandler(serialId)
    }

    override suspend fun fetchTorrentRedirect(playEpisodeId: String): String = torrentHandler(playEpisodeId)

    override suspend fun fetchTorrentPage(url: String): String = torrentPageHandler(url)

    override suspend fun setEpisodeWatched(
        detailsUrl: String,
        playEpisodeId: String,
        ajaxSessionToken: String,
        targetWatched: Boolean,
    ): Boolean {
        return markEpisodeHandler(detailsUrl, playEpisodeId, ajaxSessionToken, targetWatched)
    }

    override suspend fun toggleFavorite(
        refererUrl: String,
        favoriteTargetId: Int,
        ajaxSessionToken: String,
    ): FavoriteToggleNetworkResult {
        return favoriteToggleHandler(refererUrl, favoriteTargetId, ajaxSessionToken)
    }

    override suspend fun fetchAccountPage(path: String): String = accountPageHandler(path)
}

private fun seriesDetailsWithFavoriteState(
    isFavorite: Boolean,
    includeSessionToken: Boolean,
): String {
    val favoriteBlock = if (isFavorite) {
        """
        <div class="favorites-btn" title="Сериал в избранном" onClick="FollowSerial(915, false)">
            <div class="icon"></div>убрать из избранного
        </div>
        """.trimIndent()
    } else {
        """
        <div class="favorites-btn2" title="Добавить сериал в избранное" onClick="FollowSerial(915, false)">
            <div class="icon"></div>добавить в избранное
        </div>
        """.trimIndent()
    }
    val withFavoriteButton = fixture("series-details.html").replace(
        oldValue = """<div class="breadcrumbs-pane">""",
        newValue = "$favoriteBlock\n\t\t<div class=\"breadcrumbs-pane\">",
    )

    if (!includeSessionToken) {
        return withFavoriteButton
    }

    return withFavoriteButton.replace(
        oldValue = "let UserData = {};",
        newValue = """
            let UserData = {};
            UserData.id = 42;
            UserData.session = 'ajax-session-token';
        """.trimIndent(),
    )
}

private fun seriesEpisodeDetailsHtml(playEpisodeId: String?): String {
    val playButton = playEpisodeId?.let {
        """<div title="" class="external-btn" onClick="PlayEpisode('$it')"></div>"""
    }.orEmpty()
    return fixture("series-details.html").replace(
        oldValue = """<div title="" class="external-btn" onClick="PlayEpisode('362009013')"></div>""",
        newValue = playButton,
    )
}

private fun seriesFavoritePageHtml(
    isFavorite: Boolean,
    includeSessionToken: Boolean,
): String {
    val favoriteBlock = if (isFavorite) {
        """
        <div class="favorites-btn" title="Сериал в избранном" onClick="FollowSerial(915, false)">
            <div class="icon"></div>убрать из избранного
        </div>
        """.trimIndent()
    } else {
        """
        <div class="favorites-btn2" title="Добавить сериал в избранное" onClick="FollowSerial(915, false)">
            <div class="icon"></div>добавить в избранное
        </div>
        """.trimIndent()
    }

    val userData = if (includeSessionToken) {
        """
        <script>
            let UserData = {};
            UserData.id = 42;
            UserData.session = 'ajax-session-token';
        </script>
        """.trimIndent()
    } else {
        "<script>let UserData = {};</script>"
    }

    return """
        <html>
            <body>
                $favoriteBlock
                $userData
            </body>
        </html>
    """.trimIndent()
}

private fun seriesRootPageWithStatusHtml(): String = """
    <html>
        <body>
            <div class="title-block">
                <div class="status">
                    Статус:
                    Идет 9 сезон. Следующая серия: 21 марта 2026 года
                </div>
            </div>
        </body>
    </html>
""".trimIndent()

private fun expectedTedGuide(): SeriesGuide = SeriesGuide(
    artworkId = "810",
    seriesUrl = "https://www.lostfilm.today/series/Ted/",
    seriesTitleRu = "Третий лишний",
    posterUrl = "https://www.lostfilm.today/Static/Images/810/Posters/image.jpg",
    selectedEpisodeDetailsUrl = "https://www.lostfilm.today/series/Ted/season_2/episode_8/",
    seasons = listOf(
        com.kraat.lostfilmnewtv.data.model.SeriesGuideSeason(
            seasonNumber = 2,
            episodes = listOf(
                com.kraat.lostfilmnewtv.data.model.SeriesGuideEpisode(
                    detailsUrl = "https://www.lostfilm.today/series/Ted/season_2/episode_8/",
                    episodeId = "810002008",
                    seasonNumber = 2,
                    episodeNumber = 8,
                    episodeTitleRu = "Левые новости",
                    releaseDateRu = "24.03.2026",
                    isWatched = false,
                ),
                com.kraat.lostfilmnewtv.data.model.SeriesGuideEpisode(
                    detailsUrl = "https://www.lostfilm.today/series/Ted/season_2/episode_7/",
                    episodeId = "810002007",
                    seasonNumber = 2,
                    episodeNumber = 7,
                    episodeTitleRu = "Сьюзен мотает срок",
                    releaseDateRu = "21.03.2026",
                    isWatched = true,
                ),
            ),
        ),
        com.kraat.lostfilmnewtv.data.model.SeriesGuideSeason(
            seasonNumber = 1,
            episodes = listOf(
                com.kraat.lostfilmnewtv.data.model.SeriesGuideEpisode(
                    detailsUrl = "https://www.lostfilm.today/series/Ted/season_1/episode_3/",
                    episodeId = "810001003",
                    seasonNumber = 1,
                    episodeNumber = 3,
                    episodeTitleRu = "Эяктильная дисфункция",
                    releaseDateRu = "27.01.2024",
                    isWatched = true,
                ),
                com.kraat.lostfilmnewtv.data.model.SeriesGuideEpisode(
                    detailsUrl = "https://www.lostfilm.today/series/Ted/season_1/episode_1/",
                    episodeId = "810001001",
                    seasonNumber = 1,
                    episodeNumber = 1,
                    episodeTitleRu = "Просто скажи «да»",
                    releaseDateRu = "15.01.2024",
                    isWatched = false,
                ),
            ),
        ),
    ),
)

private fun redirectWrapperHtml(): String = """
    <html>
        <head>
            <script type="text/javascript">
                top.location.replace("/");
            </script>
        </head>
        <body></body>
    </html>
""".trimIndent()

private fun partialFavoriteFeedHtml(): String = """
    <html>
        <body>
            <a class="new-movie" href="/series/example_show/season_4/episode_7/" title="Пример шоу">
                <div class="title">4 сезон 7 серия</div>
            </a>
        </body>
    </html>
""".trimIndent()

private fun favoriteSeriesAccountPageHtml(): String = """
    <html>
        <body>
            <div class="serials-list-box">
                <div class="serial-box">
                    <img src="/Static/Images/1/Posters/icon.jpg" class="avatar" />
                    <div class="subscribe-box active" title="Сериал добавлен в избранное. Удалить из избранного?" id="fav_1"></div>
                    <a class="body" href="/series/alpha">
                        <div class="title-ru">Alpha</div>
                    </a>
                </div>
                <div class="serial-box">
                    <img src="/Static/Images/2/Posters/icon.jpg" class="avatar" />
                    <div class="subscribe-box active" title="Сериал добавлен в избранное. Удалить из избранного?" id="fav_2"></div>
                    <a class="body" href="/series/beta">
                        <div class="title-ru">Beta</div>
                    </a>
                </div>
                <div class="serial-box">
                    <img src="/Static/Images/3/Posters/icon.jpg" class="avatar" />
                    <div class="subscribe-box" title="Добавить сериал в избранное" id="fav_3"></div>
                    <a class="body" href="/series/outsider">
                        <div class="title-ru">Outsider</div>
                    </a>
                </div>
            </div>
            <div class="new_episodes">
                <a class="new-movie" href="/series/outsider/season_9/episode_9/" title="Outsider">
                    <div class="date">17.03.2026</div>
                    <img src="/Static/Images/3/Posters/image_s9.jpg" />
                </a>
            </div>
        </body>
    </html>
""".trimIndent()

private fun favoriteSeriesSeasonsPageHtml(
    seriesSlug: String,
    serialId: String,
    episodes: List<SeasonEpisodeRow>,
): String {
    val rows = episodes.joinToString(separator = "\n") { episode ->
        """
        <tr>
            <td class="alpha">
                <div class="haveseen-btn" data-episode="${episode.episodeId}"></div>
            </td>
            <td class="beta" onClick="goTo('/series/$seriesSlug/season_${episode.seasonNumber}/episode_${episode.episodeNumber}/',false)">
                ${episode.seasonNumber} сезон ${episode.episodeNumber} серия
            </td>
            <td class="gamma" onClick="goTo('/series/$seriesSlug/season_${episode.seasonNumber}/episode_${episode.episodeNumber}/',false)">
                ${episode.episodeTitle}
            </td>
            <td class="delta">
                Ru: ${episode.releaseDateRu}<br />
            </td>
        </tr>
        """.trimIndent()
    }

    return """
        <html>
            <head>
                <script>
                    var serial_id = '$serialId';
                </script>
            </head>
            <body>
                <table class="movie-details-block">
                    $rows
                </table>
            </body>
        </html>
    """.trimIndent()
}

private fun favoriteSeriesRootPageHtml(
    seriesSlug: String,
    watchedEpisodeIds: Set<String>,
): String {
    val rows = listOf(
        Triple("1072001004", "1 сезон 4 серия", false),
        Triple("1072001003", "1 сезон 3 серия", true),
        Triple("1072001002", "1 сезон 2 серия", true),
        Triple("1072001001", "1 сезон 1 серия", true),
    ).joinToString(separator = "\n") { (episodeId, label, available) ->
        val checkedClass = if (watchedEpisodeIds.contains(episodeId)) " checked" else ""
        val title = when {
            !available -> "Пометить серию как просмотренную можно только после выхода серии"
            watchedEpisodeIds.contains(episodeId) -> "Серия просмотрена"
            else -> "Пометить серию как просмотренную"
        }
        val rowClass = if (available) "" else """ class="not-available""""
        """
        <tr$rowClass>
            <td class="alpha">
                <div class="haveseen-btn$checkedClass" title="$title" data-episode="$episodeId"></div>
            </td>
            <td class="beta" onClick="goTo('/series/$seriesSlug/season_1/episode_${episodeId.takeLast(1)}/',false)">$label</td>
        </tr>
        """.trimIndent()
    }

    return """
        <html>
            <body>
                <table class="movie-parts-list">
                    $rows
                </table>
            </body>
        </html>
    """.trimIndent()
}

private fun expectedSearchItems(): List<LostFilmSearchItem> = listOf(
    LostFilmSearchItem(
        titleRu = "Дом дракона",
        titleEn = "House of the Dragon",
        subtitle = "Статус: Идет • Год выхода: 2022 • Канал: HBO",
        posterUrl = "https://www.lostfilm.today/Static/Images/676/Posters/image.jpg",
        targetUrl = "https://www.lostfilm.today/series/House_of_the_Dragon",
        kind = ReleaseKind.SERIES,
    ),
    LostFilmSearchItem(
        titleRu = "Путь дракона",
        titleEn = "The Way of the Dragon",
        subtitle = "Год выхода: 1972 • Жанр: Боевик",
        posterUrl = "https://www.lostfilm.today/Static/Images/1112/Posters/image.jpg",
        targetUrl = "https://www.lostfilm.today/movies/The_Way_of_the_Dragon",
        kind = ReleaseKind.MOVIE,
    ),
)

private data class SeasonEpisodeRow(
    val seasonNumber: Int,
    val episodeNumber: Int,
    val episodeTitle: String,
    val releaseDateRu: String,
    val episodeId: String,
)

private fun createFakeTmdbResolver(): TmdbPosterResolver {
    val fakeDao = object : TmdbPosterDao {
        override suspend fun getByDetailsUrl(detailsUrl: String) = null
        override suspend fun getByDetailsUrls(detailsUrls: List<String>): List<TmdbPosterMappingEntity> =
            detailsUrls.mapNotNull { getByDetailsUrl(it) }
        override suspend fun upsert(entity: com.kraat.lostfilmnewtv.data.db.TmdbPosterMappingEntity) {}
override suspend fun deleteExpired(threshold: Long) {}
        override suspend fun deleteSeasonMappingsUnder(seriesPrefix: String) {}
        override suspend fun deleteAll() {}
    }
    val fakeClient = FakeTmdbPosterClient()
    return TmdbPosterResolverImpl(fakeClient, fakeDao)
}

private fun createCountingTmdbResolver(
    resolvedDetailsUrls: MutableList<String>,
): TmdbPosterResolver {
    return object : TmdbPosterResolver {
        override suspend fun resolve(
            detailsUrl: String,
            titleRu: String,
            kind: com.kraat.lostfilmnewtv.data.model.ReleaseKind,
            originalReleaseYear: Int?,
        ): TmdbImageUrls? {
            resolvedDetailsUrls += detailsUrl
            return null
        }
    }
}

private fun casinoDetailsHtml(): String = """
    <html>
        <body>
            <h1 class="title-ru">Казино</h1>
            <div class="main_poster">
                <img rel="image_src" src="/Static/Images/999/Posters/poster.jpg" />
            </div>
            <div class="details-pane">
                <div class="left-box">
                    Дата выхода ru: <span data-released="5 апреля 2026">5 апреля 2026</span> г.<br/>
                    Дата выхода eng: 22 ноября 1995 г.<br/>
                </div>
            </div>
        </body>
    </html>
""".trimIndent()

private class FakeTmdbPosterClient : com.kraat.lostfilmnewtv.data.network.TmdbPosterClient(
    okHttpClient = okhttp3.OkHttpClient.Builder().build(),
    apiKey = "fake",
) {
    override suspend fun searchByTitle(query: String, year: Int?, type: com.kraat.lostfilmnewtv.data.model.TmdbMediaType, page: Int, language: String?) =
        com.kraat.lostfilmnewtv.data.model.TmdbSearchPage(emptyList())

    override suspend fun getPosterAndBackdrop(tmdbId: Int, type: com.kraat.lostfilmnewtv.data.model.TmdbMediaType) =
        null
}


private fun String.withoutNativeArtwork(): String =
    org.jsoup.Jsoup.parse(this).apply { select("img").removeAttr("src") }.outerHtml()
