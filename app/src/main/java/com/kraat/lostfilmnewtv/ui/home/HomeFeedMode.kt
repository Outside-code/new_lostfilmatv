package com.kraat.lostfilmnewtv.ui.home

import com.kraat.lostfilmnewtv.SERIES_ONLY

enum class HomeFeedMode(
    val storageValue: String,
) {
    AllNew("all_new"),
    Favorites("favorites"),
    FavoriteSeries("favorite_series"),
    Movies("movies"),
    Series("series");

    internal fun opensGuide() = this == Series || this == FavoriteSeries || (SERIES_ONLY && this == AllNew)

    companion object {
        fun fromStorageValue(value: String?): HomeFeedMode {
            return entries.firstOrNull { it.storageValue == value } ?: AllNew
        }
    }
}
