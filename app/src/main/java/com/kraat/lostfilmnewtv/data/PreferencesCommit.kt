package com.kraat.lostfilmnewtv.data

import android.annotation.SuppressLint
import android.content.SharedPreferences

// KTX edit(commit = true) returns Unit. These callers must handle a failed write.
@SuppressLint("UseKtx")
internal inline fun SharedPreferences.commitChanges(
    change: SharedPreferences.Editor.() -> Unit,
): Boolean {
    return edit().apply(change).commit()
}
