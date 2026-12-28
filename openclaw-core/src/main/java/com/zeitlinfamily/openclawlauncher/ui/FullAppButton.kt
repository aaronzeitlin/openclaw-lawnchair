package com.zeitlinfamily.openclawlauncher.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors
import java.net.URI

internal enum class FullApp(val label: String, val packageName: String? = null) {
    HOME_ASSISTANT("Home Assistant", "io.homeassistant.companion.android"),
    OPENCLAW("OpenClaw")
}

// Only hand the service origin to Android. Gateway paths, query strings and fragments
// may be connection details, not links intended for a browser or installed web app.
internal fun fullAppOrigin(endpoint: String): String? {
    val raw = endpoint.trim()
    if (raw.isBlank() || raw.startsWith('/') || '\\' in raw) return null
    val uri = runCatching { URI(if ("://" in raw) raw else "https://$raw") }.getOrNull() ?: return null
    val scheme = when (uri.scheme?.lowercase()) {
        "wss", "https" -> "https"
        "ws", "http" -> "http"
        else -> return null
    }
    if (uri.host == null || uri.rawUserInfo != null || uri.port == 0 || uri.port > 65535) return null
    return URI(scheme, null, uri.host, uri.port, "/", null, null).toASCIIString()
}

private fun Context.tryLaunch(intent: Intent): Boolean = try {
    startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

@Composable
internal fun FullAppButton(
    app: FullApp,
    endpoint: String,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    TextButton(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 8.dp),
        onClick = {
            val native = app.packageName?.let { context.packageManager.getLaunchIntentForPackage(it) }
            if (native != null && context.tryLaunch(native)) return@TextButton
            val address = fullAppOrigin(endpoint)
            if (address == null) {
                onError("Check the ${app.label} address in launcher settings")
            } else {
                val view = Intent(Intent.ACTION_VIEW, Uri.parse(address)).addCategory(Intent.CATEGORY_BROWSABLE)
                if (!context.tryLaunch(view)) onError("No app could open ${app.label}")
            }
        }
    ) {
        Text(if (app == FullApp.HOME_ASSISTANT) "HA app" else "Web",
            style = MaterialTheme.typography.labelMedium, color = LauncherColors.TextSecondary)
        Icon(
            Icons.AutoMirrored.Rounded.OpenInNew,
            contentDescription = "Open full ${app.label}",
            modifier = Modifier.padding(start = 5.dp).size(15.dp),
            tint = LauncherColors.TextSecondary
        )
    }
}
