package com.kraat.lostfilmnewtv.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal fun Context.hasLocalNetworkAccess(): Boolean =
    Build.VERSION.SDK_INT < 37 ||
        checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

internal const val TORRSERVE_LAN_DENIED = "Разрешите доступ к локальной сети для подключения к TorrServe."

// Only resolve a host when permission is missing. A public VPS or loopback needs no prompt.
internal fun isLanServer(
    url: String,
    resolve: (String) -> Array<InetAddress> = InetAddress::getAllByName,
): Boolean {
    val host = url.toHttpUrlOrNull()?.host?.trimEnd('.') ?: return false
    if (host == "localhost" || host.endsWith(".localhost")) return false
    if (host.endsWith(".local")) return true
    return try {
        resolve(host).any { ip ->
            ip.isSiteLocalAddress || ip.isLinkLocalAddress ||
                (ip is Inet6Address && (ip.address[0].toInt() and 0xfe) == 0xfc)
        }
    } catch (_: UnknownHostException) {
        false
    }
}

// A null endpoint means the incoming connection from the phone.
@Composable
internal fun rememberLocalNetworkAccess(): suspend (String?) -> Boolean {
    if (Build.VERSION.SDK_INT < 37) return { true }
    val context = LocalContext.current
    var pending by remember { mutableStateOf<CompletableDeferred<Boolean>?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        pending?.complete(granted)
        pending = null
    }
    DisposableEffect(Unit) {
        onDispose { pending?.cancel() }
    }
    return { endpoint ->
        when {
            context.hasLocalNetworkAccess() -> true
            endpoint != null && !withContext(Dispatchers.IO) { isLanServer(endpoint) } -> true
            else -> withContext(Dispatchers.Main.immediate) {
                val result = pending ?: CompletableDeferred<Boolean>().also {
                    pending = it
                    launcher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
                }
                result.await()
            }
        }
    }
}
