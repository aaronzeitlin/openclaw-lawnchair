package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Badge
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.openclaw.GatewayConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.tmux.TerminalConnectionStatus
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawDeckTab
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors

/** Page zero surfaces counts only. Commands, private chats and camera content stay in their panels. */
@Composable
fun HomeShortcuts(
    runtime: OpenClawRuntime,
    showBriefing: () -> Unit,
    openDesk: () -> Unit,
    terminalModifier: Modifier,
    open: (OpenClawDeckTab) -> Unit
) {
    BoxWithConstraints {
        HomeShortcutRow(runtime, showBriefing.takeIf { maxWidth >= 190.dp }, openDesk, terminalModifier, open)
    }
}

@Composable
private fun HomeShortcutRow(
    runtime: OpenClawRuntime,
    showBriefing: (() -> Unit)?,
    openDesk: () -> Unit,
    terminalModifier: Modifier,
    open: (OpenClawDeckTab) -> Unit
) {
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
        if (showBriefing != null) {
            Shortcut(Icons.Rounded.Newspaper, "Morning briefing", LauncherColors.TextPrimary, onClick = showBriefing)
        }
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
            modifier = terminalModifier,
            onLongClick = openDesk,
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

internal object HomeShortcutLayout {
    val targetSize = 48.dp
    val iconSize = 22.dp
    val badgeAlignment = Alignment.TopEnd
    val badgeMaxHeight = 20.dp
    val countedIconOffset = badgeMaxHeight - (targetSize - iconSize) / 2

    fun badgeText(count: Int): String? = when {
        count <= 0 -> null
        count > 99 -> "99+"
        else -> count.toString()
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
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val text = HomeShortcutLayout.badgeText(count)
    Box(modifier.size(HomeShortcutLayout.targetSize)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.matchParentSize().clip(CircleShape).combinedClickable(
                role = Role.Button,
                onLongClickLabel = if (onLongClick == null) null else "Open tmux desk",
                onLongClick = onLongClick,
                onClick = onClick
            ).semantics {
                contentDescription = label
                if (status != null) stateDescription = status
            }
        ) {
            Icon(
                icon, contentDescription = null, tint = tint,
                modifier = Modifier.size(HomeShortcutLayout.iconSize)
                    .offset(y = if (text == null) 0.dp else HomeShortcutLayout.countedIconOffset)
            )
        }
        // Grow inward from the target's end, outside the button’s circular clip.
        // Only the button announces the full count and its meaning.
        val badge = Modifier.align(HomeShortcutLayout.badgeAlignment).clearAndSetSemantics {}
        if (text != null) {
            Badge(
                modifier = badge.heightIn(max = HomeShortcutLayout.badgeMaxHeight),
                containerColor = if (attention) LauncherColors.AlertCoral else tint,
                contentColor = Color.Black
            ) {
                Text(
                    text,
                    style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                    maxLines = 1,
                    lineHeight = 1.2.em,
                    autoSize = TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = 11.sp)
                )
            }
        } else if (attention) {
            Badge(modifier = badge.padding(top = 10.dp, end = 10.dp), containerColor = LauncherColors.AlertCoral)
        }
    }
}
