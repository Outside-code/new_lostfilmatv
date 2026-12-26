package com.kraat.lostfilmnewtv.data.repository

import com.kraat.lostfilmnewtv.data.model.CatalogSort
import com.kraat.lostfilmnewtv.data.model.SeriesStatus
import com.kraat.lostfilmnewtv.data.model.LostFilmSearchItem
import com.kraat.lostfilmnewtv.data.model.PageState
import com.kraat.lostfilmnewtv.data.model.ReleaseDetails
import com.kraat.lostfilmnewtv.data.model.ScheduleMonth
import com.kraat.lostfilmnewtv.data.model.SeriesGuide
import com.kraat.lostfilmnewtv.data.model.SeriesOverview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

sealed interface DetailsResult {
    data class Success(
        val details: ReleaseDetails,
        val isStale: Boolean,
    ) : DetailsResult

    data class Error(
        val detailsUrl: String,
        val message: String,
    ) : DetailsResult
}

sealed interface SeriesGuideResult {
    data class Success(
        val guide: SeriesGuide,
    ) : SeriesGuideResult

    data class Error(
        val message: String,
    ) : SeriesGuideResult
}

sealed interface SeriesOverviewResult {
    data class Success(
        val overview: SeriesOverview,
    ) : SeriesOverviewResult

    data class Error(
        val message: String,
    ) : SeriesOverviewResult
}

sealed interface SearchResultsResult {
    data class Success(
        val query: String,
        val items: List<LostFilmSearchItem>,
    ) : SearchResultsResult

    data class Error(
        val query: String,
        val message: String,
    ) : SearchResultsResult
}

sealed interface ScheduleResult {
    data class Success(
        val schedule: ScheduleMonth,
    ) : ScheduleResult

    data class Error(
        val message: String,
    ) : ScheduleResult
}

interface LostFilmRepository {
    suspend fun loadPage(pageNumber: Int): PageState

    /**
     * Источник страницы ленты «Все новое».
     *
     * Последовательность эмиссий: кэш из Room, если он есть; затем, если кэш протух,
     * свежая страница без артов; затем по одному постеру на каждый обогащённый item.
     * `isStale` отражает свежесть кэша: для свежего кэша он `false`, и тогда кэш —
     * единственная эмиссия, поток завершается без сетевого запроса.
     *
     * Каждая эмиссия `PageState.Content` — полная замена списка (страницы 1..N),
     * а не дельта: вызывающий код присваивает `items` целиком.
     *
     * [PageState.Error] возможен только когда кэша нет — иначе отдаётся кэш, пусть и
     * протухший. Ошибка обогащения постерами логируется и завершает поток, лента при
     * этом уже на экране; отмена коллектора пробрасывается.
     *
     * Реализация по умолчанию эмитит только свежий результат [loadPage] —
     * перекрывается в реальной реализации.
     */
    fun observePage(pageNumber: Int = 1): Flow<PageState> = flow {
        emit(loadPage(pageNumber))
    }

    fun observePage(pageNumber: Int, window: NewReleaseWindow?): Flow<PageState> = observePage(pageNumber)

    fun observeMovies(pageNumber: Int, sort: CatalogSort): Flow<PageState> = observeMovies(pageNumber)

    fun observeSeriesCatalog(pageNumber: Int, sort: CatalogSort, status: SeriesStatus): Flow<PageState> =
        observeSeriesCatalog(pageNumber)

    fun observeMovies(pageNumber: Int): Flow<PageState> = flow {
        emit(PageState.Error(pageNumber = pageNumber, message = "Фильмы недоступны"))
    }

    fun observeSeriesCatalog(pageNumber: Int): Flow<PageState> = flow {
        emit(PageState.Error(pageNumber = pageNumber, message = "Каталог сериалов недоступен"))
    }

    suspend fun loadDetails(detailsUrl: String): DetailsResult

    suspend fun loadDetailsPreview(detailsUrl: String): DetailsResult =
        loadDetails(detailsUrl)

    suspend fun restoreCardPreview(detailsUrl: String): ReleaseDetails? = null

    suspend fun prefetchCardPlayback(detailsUrl: String) = Unit
    suspend fun prefetchEpisodePlayback(details: ReleaseDetails) = prefetchCardPlayback(details.detailsUrl)

    suspend fun enrichCardArtwork(details: ReleaseDetails): ReleaseDetails = details

    suspend fun refreshDetailsExtras(details: ReleaseDetails): DetailsResult =
        DetailsResult.Success(details = details, isStale = false)

    fun observeDetailsExtras(details: ReleaseDetails): Flow<DetailsResult> = flow {
        emit(refreshDetailsExtras(details))
    }

    suspend fun prefetchSeriesGuide(detailsUrl: String) = Unit

    suspend fun loadSeriesGuide(detailsUrl: String): SeriesGuideResult

    fun observeSeriesGuide(detailsUrl: String): Flow<SeriesGuideResult> = flow { emit(loadSeriesGuide(detailsUrl)) }

    fun observeSeriesOverview(detailsUrl: String): Flow<SeriesOverviewResult> =
        flow { emit(SeriesOverviewResult.Error("Обзор недоступен")) }

    suspend fun loadSeriesTrailer(detailsUrl: String): String? = null

    suspend fun search(query: String): SearchResultsResult =
        SearchResultsResult.Error(query, "Поиск недоступен")

    fun observeSchedule(): Flow<ScheduleResult> = flow { emit(loadSchedule()) }

    suspend fun loadSchedule(): ScheduleResult =
        ScheduleResult.Error("Расписание недоступно")

    suspend fun loadWatchedState(detailsUrl: String): Boolean?

    suspend fun setEpisodeWatched(detailsUrl: String, playEpisodeId: String, targetWatched: Boolean): Boolean?
}
