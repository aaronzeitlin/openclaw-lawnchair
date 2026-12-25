package com.zeitlinfamily.openclawlauncher.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zeitlinfamily.openclawlauncher.model.LauncherAppRef
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors

private val KnownTerminalPackages = listOf(
    "com.termux",
    "com.server.auditor.ssh.client",
    "com.sonelli.juicessh",
    "org.connectbot",
    "com.termux.styling",
    "com.offsec.nethunter"
)

private data class TmuxQuickTarget(
    val title: String,
    val subtitle: String,
    val command: String
)

private val QuickTargets = listOf(
    TmuxQuickTarget(
        title = "nacho-idea · desk",
        subtitle = "Attach to your main laptop desk tmux session",
        command = "ssh -t nacho-idea \"tmux new-session -A -s desk\""
    ),
    TmuxQuickTarget(
        title = "nacho-idea · phone",
        subtitle = "Open a clean standalone tmux session on nacho-idea",
        command = "ssh -t nacho-idea \"tmux new-session -A -s phone\""
    ),
    TmuxQuickTarget(
        title = "nacho-server",
        subtitle = "SSH directly into your home server",
        command = "ssh nacho-server"
    )
)

@Composable
fun TmuxScreen(
    installedApps: List<LauncherAppRef>,
    onLaunchApp: (LauncherAppRef) -> Unit,
    onShowToast: (String) -> Unit
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current

    val terminalApps = remember(installedApps) {
        val byPkg = installedApps.associateBy { it.packageName }
        val prioritized = KnownTerminalPackages.mapNotNull { byPkg[it] }
        val extras = installedApps.filter { app ->
            app.packageName !in KnownTerminalPackages &&
                (app.label.contains("term", ignoreCase = true) ||
                    app.label.contains("ssh", ignoreCase = true) ||
                    app.label.contains("tmux", ignoreCase = true) ||
                    app.label.contains("shell", ignoreCase = true))
        }
        (prioritized + extras).distinctBy { it.packageName }
    }

    val primaryTerminal = terminalApps.firstOrNull()

    fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    fun launchWithCommand(target: TmuxQuickTarget) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        copyToClipboard(target.title, target.command)

        // If Termux is installed, attempt Termux RUN_COMMAND first (works when allow-external-apps=true),
        // and always fall back cleanly to launching the user's primary terminal app with command copied.
        val termux = terminalApps.firstOrNull { it.packageName == "com.termux" }
        if (termux != null) {
            val runIntent = Intent("com.termux.RUN_COMMAND").apply {
                setClassName("com.termux", "com.termux.app.RunCommandService")
                putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
                putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-lc", target.command))
                putExtra("com.termux.RUN_COMMAND_BACKGROUND", false)
            }
            val started = runCatching { context.startService(runIntent) != null }.getOrDefault(false)
            if (started) {
                onLaunchApp(termux)
                return
            }
        }

        if (primaryTerminal != null) {
            onShowToast("Copied command — opening ${primaryTerminal.label}")
            onLaunchApp(primaryTerminal)
        } else {
            onShowToast("Copied: ${target.command}")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Text(
            text = "tmux & SSH",
            style = MaterialTheme.typography.headlineSmall,
            color = LauncherColors.TextPrimary
        )
        Text(
            text = primaryTerminal?.let { "Using ${it.label} · tap any session to launch" }
                ?: "Install Termux, Termius, or JuiceSSH for 1-tap SSH",
            style = MaterialTheme.typography.labelMedium,
            color = LauncherColors.WarmAmber
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Primary 1-tap launch button for the user's installed terminal app
        if (primaryTerminal != null) {
            Button(
                onClick = { launchWithCommand(QuickTargets.first()) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = LauncherColors.WarmAmber,
                    contentColor = LauncherColors.SolidObsidian
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Terminal,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text("Open ${primaryTerminal.label} · nacho-idea")
            }
            Spacer(modifier = Modifier.height(16.dp))
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            item(key = "sessions_header") {
                Text(
                    text = "QUICK SESSIONS",
                    style = MaterialTheme.typography.labelMedium,
                    color = LauncherColors.TextMuted
                )
            }

            items(QuickTargets, key = { it.title }) { target ->
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = LauncherColors.Surface,
                    border = BorderStroke(0.75.dp, LauncherColors.BorderSubtle),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { launchWithCommand(target) }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = target.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = LauncherColors.TextPrimary
                            )
                            Text(
                                text = target.subtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = LauncherColors.TextSecondary
                            )
                            Text(
                                text = target.command,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = LauncherColors.WarmAmber.copy(alpha = 0.85f)
                            )
                        }
                        IconButton(
                            onClick = {
                                copyToClipboard(target.title, target.command)
                                onShowToast("Copied command")
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "Copy command",
                                tint = LauncherColors.TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Launch",
                            tint = LauncherColors.WarmAmber
                        )
                    }
                }
            }

            if (terminalApps.isNotEmpty()) {
                item(key = "apps_header") {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "TERMINAL & SSH APPS ON THIS PHONE",
                        style = MaterialTheme.typography.labelMedium,
                        color = LauncherColors.TextMuted
                    )
                }

                items(terminalApps, key = { it.packageName }) { app ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = LauncherColors.Surface,
                        border = BorderStroke(0.75.dp, LauncherColors.BorderSubtle),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onLaunchApp(app)
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (app.icon != null) {
                                Image(
                                    bitmap = app.icon,
                                    contentDescription = app.label,
                                    modifier = Modifier.size(34.dp)
                                )
                            } else {
                                Surface(
                                    shape = CircleShape,
                                    color = LauncherColors.GlassPill,
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.Terminal,
                                            contentDescription = null,
                                            tint = LauncherColors.WarmAmber,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = app.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = LauncherColors.TextPrimary
                                )
                                Text(
                                    text = app.packageName,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = LauncherColors.TextMuted
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
