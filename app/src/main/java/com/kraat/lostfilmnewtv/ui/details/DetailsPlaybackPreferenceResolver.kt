package com.kraat.lostfilmnewtv.ui.details

import com.kraat.lostfilmnewtv.playback.PlaybackQualityPreference

fun resolvePreferredTorrentRow(
    preference: PlaybackQualityPreference,
    rows: List<DetailsTorrentRowUiModel>,
): DetailsTorrentRowUiModel? =
    rows.firstOrNull { normalizePlaybackQuality(it.label) == preference }

private fun normalizePlaybackQuality(label: String): PlaybackQualityPreference? {
    val normalized = label.trim().lowercase()
    return when {
        "1080" in normalized -> PlaybackQualityPreference.Q1080
        "720" in normalized -> PlaybackQualityPreference.Q720
        normalized == "mp4" -> PlaybackQualityPreference.Q720
        "480" in normalized -> PlaybackQualityPreference.Q480
        normalized == "sd" -> PlaybackQualityPreference.Q480
        else -> null
    }
}
