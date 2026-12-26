package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.openclaw.GatewayConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.tmux.TerminalConnectionStatus
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawDeckTab
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors

/** Page zero surfaces counts only. Commands, private chats and camera content stay in their panels. */
@Composable
fun HomeShortcuts(runtime: OpenClawRuntime, open: (OpenClawDeckTab) -> Unit) {
    val approvals by runtime.pendingApprovals.collectAsState()
    val sessions by runtime.sessions.collectAsState()
    val home by runtime.haSummary.collectAsState()
    val gateway by runtime.openClawConnection.collectAsState()
    val ha by runtime.haConnection.collectAsState()
    val showSsh by runtime.showSshTerminal.collectAsState()
    val ssh = if (showSsh) runtime.sshTerminal?.connectionState?.collectAsState()?.value else null
    val chatLive = gateway.status == GatewayConnectionStatus.CONNECTED
    val homeLive = ha.status == HaConnectionStatus.CONNECTED
    val review = if (chatLive) approvals.size else 0
    val unread = if (chatLive) sessions.count { it.unread } else 0
    Row(Modifier.background(LauncherColors.Obsidian, CircleShape)) {
        Shortcut(
            Icons.Rounded.Forum, "OpenClaw agents", LauncherColors.OpenClawCyan,
            if (review > 0) review else unread, review > 0,
            when {
                review == 1 -> "1 pending approval"
                review > 1 -> "$review pending approvals"
                unread == 1 -> "1 unread chat"
                unread > 1 -> "$unread unread chats"
                else -> null
            }
        ) { open(OpenClawDeckTab.OPENCLAW) }
        Shortcut(
            Icons.Rounded.Home, "Home Assistant", LauncherColors.HomeEmerald,
            if (homeLive) home.lightsOnCount else 0, homeLive && home.hasAttentionAlerts,
            when {
                !homeLive -> null
                home.lightsTotalCount > 0 -> {
                    val lights = if (home.lightsOnCount == 1) "1 light on" else "${home.lightsOnCount} lights on"
                    if (home.hasAttentionAlerts) "$lights, needs attention" else lights
                }
                home.hasAttentionAlerts -> "Needs attention"
                else -> null
            }
        ) { open(OpenClawDeckTab.HOME_ASSISTANT) }
        Shortcut(
            Icons.Rounded.Terminal,
            if (ssh?.status == TerminalConnectionStatus.CONNECTED) "Resume SSH terminal" else "Terminal",
            LauncherColors.WarmAmber,
            status = when {
                ssh?.untrustedHostKey != null -> "Verify SSH host"
                ssh?.status == TerminalConnectionStatus.CONNECTING -> "Connecting to SSH"
                ssh?.status == TerminalConnectionStatus.DISCONNECTED || ssh?.status == TerminalConnectionStatus.ERROR ->
                    "SSH disconnected"
                else -> null
            }
        ) { open(OpenClawDeckTab.TMUX) }
    }
}

@Composable
private fun Shortcut(
    icon: ImageVector,
    label: String,
    tint: Color,
    count: Int = 0,
    attention: Boolean = false,
    status: String? = null,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        BadgedBox(modifier = Modifier.clearAndSetSemantics {
            contentDescription = label
            if (status != null) stateDescription = status
        }, badge = {
            if (count > 0) {
                Badge(
                    modifier = Modifier.offset(x = 2.dp, y = (-4).dp),
                    containerColor = if (attention) LauncherColors.AlertCoral else tint,
                    contentColor = Color.Black
                ) {
                    Text(if (count > 99) "99+" else count.toString())
                }
            } else if (attention) Badge(containerColor = LauncherColors.AlertCoral)
        }) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        }
    }
}
