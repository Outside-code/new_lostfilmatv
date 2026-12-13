package com.kraat.lostfilmnewtv.ui.details

import com.kraat.lostfilmnewtv.playback.PlaybackQualityPreference
import com.kraat.lostfilmnewtv.playback.playbackQuality
import kotlin.math.abs

fun resolvePreferredTorrentRow(
    preference: PlaybackQualityPreference,
    rows: List<DetailsTorrentRowUiModel>,
): DetailsTorrentRowUiModel? {
    val supported = rows.filter { it.isTorrServeSupported && !it.url.contains("/V/?") }
    val known = supported.mapNotNull { row -> playbackQuality(row.label)?.let { it to row } }
    return known.minWithOrNull(
        compareBy<Pair<PlaybackQualityPreference, DetailsTorrentRowUiModel>> {
            abs(it.first.ordinal - preference.ordinal)
        }.thenByDescending { it.first.ordinal },
    )?.second ?: supported.firstOrNull()
}
