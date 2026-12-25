package com.zeitlinfamily.openclawlauncher.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Login
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.openclaw.GatewayConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.update.UpdateState
import com.zeitlinfamily.openclawlauncher.model.LauncherAppRef
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawDeckTab
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors
import com.zeitlinfamily.openclawlauncher.ui.theme.OpenClawLauncherTheme

private val KnownTerminalPackagesForDeck = listOf(
    "com.termux",
    "com.server.auditor.ssh.client",
    "com.sonelli.juicessh",
    "org.connectbot",
    "com.termux.styling",
    "com.offsec.nethunter"
)

/**
 * Tabbed `-1` overlay deck hosting OpenClaw, Home Assistant, and tmux plus sign-in
 * overlays, status banner, and OTA update banner.
 *
 * Intentionally ViewModel-free and `BackHandler`-free so it can run cleanly inside
 * Lawnchair's `BaseActivity` (`android.app.Activity`, not `ComponentActivity`).
 */
@Composable
fun OpenClawDeckScreen(
    runtime: OpenClawRuntime,
    onLaunchPackage: (String) -> Unit,
    onCloseOverlay: () -> Unit,
    onOpenSettings: () -> Unit,
    installedApps: List<LauncherAppRef> = emptyList(),
    onVoiceInput: () -> Unit = {}
) {
    val context = LocalContext.current

    val config by runtime.config.collectAsState()
    val activeTab by runtime.activeDeckTab.collectAsState()
    val openClawConnection by runtime.openClawConnection.collectAsState()
    val agents by runtime.agents.collectAsState()
    val selectedAgentId by runtime.selectedAgentId.collectAsState()
    val sessions by runtime.sessions.collectAsState()
    val activeSessionKey by runtime.activeSessionKey.collectAsState()
    val messagesBySession by runtime.messagesBySession.collectAsState()
    val streamingBySession by runtime.streamingBySession.collectAsState()
    val pendingApprovals by runtime.pendingApprovals.collectAsState()

    val haConnection by runtime.haConnection.collectAsState()
    val haSummary by runtime.haSummary.collectAsState()
    val haEntities by runtime.haEntities.collectAsState()
    val haFilter by runtime.haFilter.collectAsState()
    val haTodoItems by runtime.haTodoItems.collectAsState()
    val lastAssistResult by runtime.lastAssistResult.collectAsState()

    val statusBanner by runtime.statusBanner.collectAsState()
    val updateState by runtime.updateState.collectAsState()

    var showOpenClawSignIn by remember { mutableStateOf(false) }
    var showHaSignIn by remember { mutableStateOf(false) }

    val resolvedTerminalApps = remember(installedApps) {
        if (installedApps.isNotEmpty()) {
            installedApps
        } else {
            val pm = context.packageManager
            KnownTerminalPackagesForDeck.mapNotNull { pkg ->
                runCatching {
                    val info = pm.getApplicationInfo(pkg, 0)
                    LauncherAppRef(
                        label = pm.getApplicationLabel(info).toString(),
                        packageName = pkg
                    )
                }.getOrNull()
            }
        }
    }

    fun launchOpenClawSignIn() {
        val clientId = config.openClawOidcClientId.trim()
        if (clientId.isNotEmpty()) {
            val authUrl = runtime.startOpenClawPkceSignIn(config.openClawOidcIssuer, clientId)
            if (authUrl != null) {
                runCatching {
                    val customTabsIntent = CustomTabsIntent.Builder().build()
                    customTabsIntent.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    customTabsIntent.launchUrl(context, Uri.parse(authUrl))
                }.onFailure {
                    showOpenClawSignIn = true
                }
                return
            }
        }
        showOpenClawSignIn = true
    }

    val needsOpenClawSignIn = activeTab == OpenClawDeckTab.OPENCLAW && (
        config.demoMode ||
            openClawConnection.status == GatewayConnectionStatus.ERROR ||
            openClawConnection.status == GatewayConnectionStatus.DISCONNECTED
        )

    val needsHaSignIn = activeTab == OpenClawDeckTab.HOME_ASSISTANT && (
        config.demoMode ||
            haConnection.status == HaConnectionStatus.ERROR ||
            haConnection.status == HaConnectionStatus.DISCONNECTED
        )

    OpenClawLauncherTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(LauncherColors.SecondaryPageScrim)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top deck navigation bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OpenClawDeckTab.entries.forEach { tab ->
                            val selected = tab == activeTab
                            val accent = when (tab) {
                                OpenClawDeckTab.OPENCLAW -> LauncherColors.OpenClawCyan
                                OpenClawDeckTab.HOME_ASSISTANT -> LauncherColors.HomeEmerald
                                OpenClawDeckTab.TMUX -> LauncherColors.WarmAmber
                            }
                            val icon = when (tab) {
                                OpenClawDeckTab.OPENCLAW -> Icons.Rounded.AutoAwesome
                                OpenClawDeckTab.HOME_ASSISTANT -> Icons.Rounded.Home
                                OpenClawDeckTab.TMUX -> Icons.Rounded.Terminal
                            }
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) accent.copy(alpha = 0.2f) else LauncherColors.GlassPill,
                                border = BorderStroke(
                                    width = if (selected) 1.dp else 0.75.dp,
                                    color = if (selected) accent else LauncherColors.BorderSubtle
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { runtime.selectDeckTab(tab) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = tab.label,
                                        tint = if (selected) accent else LauncherColors.TextSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.size(5.dp))
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) accent else LauncherColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    IconButton(onClick = onOpenSettings, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "OpenClaw Settings",
                            tint = LauncherColors.TextSecondary
                        )
                    }
                    IconButton(onClick = onCloseOverlay, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close Deck",
                            tint = LauncherColors.TextSecondary
                        )
                    }
                }

                // OTA Update Banner
                DeckUpdateBanner(
                    updateState = updateState,
                    onDownload = { manifest -> runtime.downloadAndInstallUpdate(context, manifest) },
                    onInstall = { apkFile -> runtime.installDownloadedUpdate(context, apkFile) }
                )

                // Quick Sign-In Prompt in demo mode or when disconnected
                if (needsOpenClawSignIn || needsHaSignIn) {
                    val accent = if (needsOpenClawSignIn) LauncherColors.OpenClawCyan else LauncherColors.HomeEmerald
                    val label = when {
                        config.demoMode && needsOpenClawSignIn -> "Preview mode · Sign in to OpenClaw"
                        config.demoMode && needsHaSignIn -> "Preview mode · Sign in to Home Assistant"
                        needsOpenClawSignIn -> "Sign in to OpenClaw"
                        else -> "Sign in to Home Assistant"
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = accent.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clickable {
                                if (needsOpenClawSignIn) launchOpenClawSignIn()
                                else showHaSignIn = true
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Login,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = LauncherColors.TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "Reconnect",
                                style = MaterialTheme.typography.labelMedium,
                                color = accent,
                                modifier = Modifier
                                    .clickable { runtime.reconnectAll() }
                                    .padding(horizontal = 4.dp)
                            )
                        }
                    }
                }

                // Active Status Banner
                if (!statusBanner.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = LauncherColors.SurfaceElevated,
                        border = BorderStroke(0.75.dp, LauncherColors.OpenClawCyan.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clickable { runtime.dismissBanner() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = statusBanner.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = LauncherColors.TextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Dismiss",
                                tint = LauncherColors.TextMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                // Active Tab Surface
                Box(modifier = Modifier.weight(1f)) {
                    when (activeTab) {
                        OpenClawDeckTab.OPENCLAW -> {
                            val messages = activeSessionKey?.let { messagesBySession[it] }.orEmpty()
                            val streaming = activeSessionKey?.let { streamingBySession[it] }
                            OpenClawScreen(
                                connection = openClawConnection,
                                agents = agents,
                                selectedAgentId = selectedAgentId,
                                sessions = sessions,
                                activeSessionKey = activeSessionKey,
                                messages = messages,
                                streamingText = streaming,
                                pendingApprovals = pendingApprovals,
                                onResolveApproval = runtime::resolveApproval,
                                onSelectAgent = runtime::selectAgent,
                                onSelectSession = runtime::selectSession,
                                onNewSession = { runtime.startNewSession() },
                                onSendMessage = { prompt -> runtime.submitCommand(prompt) },
                                onAbort = runtime::abortActiveChat,
                                onVoiceInput = onVoiceInput
                            )
                        }

                        OpenClawDeckTab.HOME_ASSISTANT -> {
                            HomeAssistantScreen(
                                connection = haConnection,
                                summary = haSummary,
                                entities = haEntities,
                                pinnedEntityIds = config.pinnedEntityIds.toSet(),
                                selectedFilter = haFilter,
                                todoItems = haTodoItems,
                                lastAssistResult = lastAssistResult,
                                onSelectFilter = runtime::setHaFilter,
                                onToggleEntity = runtime::toggleHaEntity,
                                onSetLightBrightness = runtime::setLightBrightness,
                                onSetClimateTemp = runtime::setClimateTemp,
                                onTogglePin = runtime::togglePinnedEntity,
                                onAddTodoItem = runtime::addTodoItem,
                                onSendAssist = runtime::sendHaAssist,
                                onReconnect = runtime::reconnectAll
                            )
                        }

                        OpenClawDeckTab.TMUX -> {
                            TmuxScreen(
                                installedApps = resolvedTerminalApps,
                                onLaunchApp = { app -> onLaunchPackage(app.packageName) },
                                onShowToast = runtime::showBanner
                            )
                        }
                    }
                }
            }

            if (showOpenClawSignIn) {
                OpenClawSignInOverlay(
                    openClawUrl = config.openClawUrl,
                    onSignedIn = { cookie ->
                        showOpenClawSignIn = false
                        runtime.onOpenClawSignedIn(cookie)
                    },
                    onDismiss = { showOpenClawSignIn = false }
                )
            }

            if (showHaSignIn) {
                HomeAssistantSignInOverlay(
                    authorizeUrl = runtime.buildHomeAssistantAuthorizeUrl(),
                    onAuthCode = { code ->
                        showHaSignIn = false
                        runtime.handleHomeAssistantAuthCode(code)
                    },
                    onDismiss = { showHaSignIn = false }
                )
            }
        }
    }
}

@Composable
private fun DeckUpdateBanner(
    updateState: UpdateState,
    onDownload: (com.zeitlinfamily.openclawlauncher.data.update.UpdateManifest) -> Unit,
    onInstall: (java.io.File) -> Unit
) {
    val bannerText: String
    val actionLabel: String
    val onClick: () -> Unit

    when (updateState) {
        is UpdateState.Available -> {
            bannerText = "OpenClaw update v${updateState.manifest.versionName} available"
            actionLabel = "Download"
            onClick = { onDownload(updateState.manifest) }
        }
        is UpdateState.Downloading -> {
            bannerText = "Downloading v${updateState.manifest.versionName}… ${updateState.progressPct}%"
            actionLabel = "${updateState.progressPct}%"
            onClick = {}
        }
        is UpdateState.ReadyToInstall -> {
            bannerText = "Update v${updateState.manifest.versionName} ready to install"
            actionLabel = "Install"
            onClick = { onInstall(updateState.apkFile) }
        }
        else -> return
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = LauncherColors.OpenClawCyan.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, LauncherColors.OpenClawCyan.copy(alpha = 0.65f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.SystemUpdate,
                contentDescription = null,
                tint = LauncherColors.OpenClawCyan,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = bannerText,
                style = MaterialTheme.typography.bodyMedium,
                color = LauncherColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelMedium,
                color = LauncherColors.OpenClawCyan
            )
        }
    }
}
