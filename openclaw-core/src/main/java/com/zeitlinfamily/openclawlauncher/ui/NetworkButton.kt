package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.openclaw.GatewayConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.tmux.TerminalConnectionStatus
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import com.zeitlinfamily.openclawlauncher.runtime.Route
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors

internal fun Route?.networkDetails(): String {
    if (this == null) return "Waiting for Android to report a network"
    val link = when {
        wifi && cellular -> "Wi-Fi and mobile"
        wifi -> "Wi-Fi"
        cellular -> "Mobile data"
        else -> null
    }
    return listOfNotNull(link, "VPN".takeIf { vpn },
        if (validated) "Internet available" else "Internet unverified").joinToString(" · ")
}

// A system VPN flag does not tell us which app owns it or which path an SSH socket uses.
@Composable
internal fun NetworkButton(runtime: OpenClawRuntime, active: Boolean = true) {
    val route by runtime.deviceRoute.collectAsState()
    var details by remember(active) { mutableStateOf(false) }
    val label = route?.label ?: "Network"
    val icon = when {
        route?.vpn == true -> Icons.Rounded.VpnKey
        route?.wifi == true -> Icons.Rounded.Wifi
        route?.cellular == true -> Icons.Rounded.SignalCellularAlt
        else -> Icons.Rounded.NetworkCheck
    }
    val color = if (route?.validated == true) LauncherColors.TextSecondary else LauncherColors.WarmAmber
    TextButton(
        onClick = { details = true },
        modifier = Modifier.semantics { contentDescription = "Network and service status" },
        contentPadding = PaddingValues(horizontal = 8.dp)
    ) {
        Surface(shape = CircleShape, color = LauncherColors.GlassPillActive) {
            Row(Modifier.padding(horizontal = 9.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Icon(icon, null, Modifier.size(15.dp), tint = color)
                Text(label, style = MaterialTheme.typography.labelMedium, color = color)
            }
        }
    }
    if (!details || !active) return
    val ha by runtime.haConnection.collectAsState()
    val chat by runtime.openClawConnection.collectAsState()
    val showSsh by runtime.showSshTerminal.collectAsState()
    val ssh = if (showSsh) runtime.sshTerminal?.connectionState?.collectAsState()?.value else null
    val open = rememberNetworkShortcut()
    AlertDialog(
        onDismissRequest = { details = false },
        title = { Text("Connections") },
        containerColor = LauncherColors.SolidObsidian,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(route.networkDetails(), color = LauncherColors.TextSecondary)
                HorizontalDivider(color = LauncherColors.Border)
                ServiceLine("OpenClaw", when {
                    chat.isDemoMode -> "Preview"
                    chat.requiresSignIn -> "Sign in"
                    chat.syncingSessions -> "Syncing"
                    chat.status == GatewayConnectionStatus.CONNECTED -> "Connected"
                    chat.status == GatewayConnectionStatus.CONNECTING -> "Connecting"
                    else -> "Offline"
                })
                ServiceLine("Home Assistant", when {
                    ha.isDemoMode -> "Preview"
                    ha.requiresSignIn -> "Sign in"
                    ha.status == HaConnectionStatus.CONNECTED -> "Connected"
                    ha.status == HaConnectionStatus.CONNECTING -> "Connecting"
                    else -> "Offline"
                })
                ServiceLine("SSH", when {
                    ssh?.untrustedHostKey != null -> "Verify host"
                    ssh?.status == TerminalConnectionStatus.CONNECTED -> "Connected"
                    ssh?.status == TerminalConnectionStatus.CONNECTING -> "Connecting"
                    ssh == null -> "Idle"
                    else -> "Disconnected"
                })
            }
        },
        confirmButton = { TextButton(onClick = { details = false; open() }) { Text("Open Tailscale") } },
        dismissButton = { TextButton(onClick = { details = false }) { Text("Done") } }
    )
}

@Composable
private fun ServiceLine(name: String, status: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(name, Modifier.weight(1f), color = LauncherColors.TextPrimary)
        Text(status, color = if (status == "Connected") LauncherColors.HomeEmerald else LauncherColors.TextSecondary)
    }
}
