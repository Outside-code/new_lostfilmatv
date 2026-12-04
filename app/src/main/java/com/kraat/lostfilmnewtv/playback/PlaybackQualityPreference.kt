package com.kraat.lostfilmnewtv.playback

enum class PlaybackQualityPreference(
    val storageValue: String,
) {
    Q480("480"),
    Q720("720"),
    Q1080("1080"),
    ;

    companion object {
        fun fromStorageValue(raw: String?): PlaybackQualityPreference {
            return entries.firstOrNull { it.storageValue == raw } ?: Q1080
        }
    }
}
