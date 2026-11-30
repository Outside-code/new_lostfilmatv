package com.kraat.lostfilmnewtv.ui.settings

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

internal fun Context.settingsBackupPicker(action: String, mimeType: String): Intent? {
    val intent = Intent(action).addCategory(Intent.CATEGORY_OPENABLE).setType(mimeType)
    val picker = packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        .firstOrNull { !it.activityInfo.packageName.endsWith(".frameworkpackagestubs") }
        ?: return null
    return intent.setPackage(picker.activityInfo.packageName)
}
