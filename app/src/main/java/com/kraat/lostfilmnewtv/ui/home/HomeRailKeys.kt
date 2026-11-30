package com.kraat.lostfilmnewtv.ui.home

const val HOME_RAIL_ALL_NEW = "all-new"
const val HOME_RAIL_FAVORITES = "favorites"
const val HOME_RAIL_FAVORITE_SERIES = "favorite-series"
const val HOME_RAIL_MOVIES = "movies"
const val HOME_RAIL_SERIES = "series"

private const val HOME_ITEM_KEY_SEPARATOR = "::"

fun homeItemKey(railId: String, detailsUrl: String): String {
    return "$railId$HOME_ITEM_KEY_SEPARATOR$detailsUrl"
}

internal fun railIdFromItemKey(itemKey: String?): String? {
    if (itemKey.isNullOrBlank() || !itemKey.contains(HOME_ITEM_KEY_SEPARATOR)) return null
    return itemKey.substringBefore(HOME_ITEM_KEY_SEPARATOR)
}
