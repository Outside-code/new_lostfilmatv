package com.kraat.lostfilmnewtv.playback

enum class WatchedMarkingMode(val storageValue: String) {
    /** Автоматически отмечать просмотренным после 60 секунд просмотра серии. */
    AUTO("auto"),

    /** Никогда не отмечать просмотренным автоматически. */
    DISABLED("disabled"),
    ;

    companion object {
        fun fromStorageValue(value: String?): WatchedMarkingMode =
            entries.firstOrNull { it.storageValue == value } ?: AUTO
    }
}
