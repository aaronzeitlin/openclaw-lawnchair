package com.zeitlinfamily.openclawlauncher.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.runtime.Route
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors

// This describes Android's default network, not the path taken by an individual SSH socket.
internal val Route.label: String
    get() = when {
        vpn -> "VPN"
        wifi -> "Wi-Fi"
        cellular -> "Mobile"
        else -> "Network"
    }

internal fun recentRowsLabel(alternate: Boolean) =
    if (alternate) "Visible screen · up to 50 rows" else "Last 50 rows"

@Composable
internal fun rememberNetworkShortcut(): () -> Unit {
    val context = LocalContext.current
    return {
        val opened = try {
            context.packageManager.getLaunchIntentForPackage("com.tailscale.ipn")?.let {
                context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } ?: false
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
        if (!opened) Toast.makeText(context, "Couldn’t open Tailscale", Toast.LENGTH_SHORT).show()
    }
}

@Composable
internal fun TerminalHeader(target: String, route: Route?, onHome: () -> Unit,
    onLatest: (() -> Unit)?, onPreview: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onHome) {
            Icon(Icons.Rounded.Home, "Return to Home", Modifier.size(19.dp), tint = LauncherColors.TextSecondary)
        }
        Text(target, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace,
            color = LauncherColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (route != null) {
            TextButton(onClick = rememberNetworkShortcut()) {
                Text(route.label, color = if (route.vpn) LauncherColors.HomeEmerald else LauncherColors.TextSecondary,
                    style = MaterialTheme.typography.labelMedium)
            }
        }
        if (onLatest != null) {
            IconButton(onClick = onLatest) {
                Icon(Icons.Rounded.ArrowDownward, "Jump to live output", Modifier.size(20.dp),
                    tint = LauncherColors.WarmAmber)
            }
        }
        if (onPreview != null) {
            IconButton(onClick = onPreview) {
                Icon(Icons.Rounded.Forum, "Preview up to 50 terminal rows for OpenClaw", Modifier.size(19.dp),
                    tint = LauncherColors.OpenClawCyan)
            }
        }
    }
}
