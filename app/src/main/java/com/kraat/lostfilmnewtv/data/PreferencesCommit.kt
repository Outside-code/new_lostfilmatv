package com.kraat.lostfilmnewtv.data

import android.content.SharedPreferences

// KTX edit(commit = true) returns Unit. These callers must handle a failed write.
internal inline fun SharedPreferences.commitChanges(
    change: SharedPreferences.Editor.() -> Unit,
): Boolean {
    return edit().run {
        change()
        commit()
    }
}
