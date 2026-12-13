package com.kraat.lostfilmnewtv.ui.details

import com.kraat.lostfilmnewtv.playback.PlaybackQualityPreference
import com.kraat.lostfilmnewtv.playback.playbackQuality

fun resolvePreferredTorrentRow(
    preference: PlaybackQualityPreference,
    rows: List<DetailsTorrentRowUiModel>,
): DetailsTorrentRowUiModel? =
    rows.firstOrNull { it.isTorrServeSupported && playbackQuality(it.label) == preference }
