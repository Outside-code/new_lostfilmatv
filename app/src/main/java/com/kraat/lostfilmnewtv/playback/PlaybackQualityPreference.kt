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

private val explicitQuality = Regex(
    """(?i)(?<![a-z0-9])(?:(1080|720|480)[pр]|(?:1920|1280|854)\s*[xх×]\s*(1080|720|480)|full[ ._-]*hd|fhd)(?![a-z0-9])""",
)

internal fun playbackQuality(label: String): PlaybackQualityPreference? {
    val value = label.trim().lowercase()
    return when (value) {
        "sd", "480" -> PlaybackQualityPreference.Q480
        "mp4", "720" -> PlaybackQualityPreference.Q720
        "1080" -> PlaybackQualityPreference.Q1080
        else -> {
            val match = explicitQuality.find(value) ?: return null
            when (match.groups[1]?.value ?: match.groups[2]?.value) {
                "480" -> PlaybackQualityPreference.Q480
                "720" -> PlaybackQualityPreference.Q720
                else -> PlaybackQualityPreference.Q1080
            }
        }
    }
}
