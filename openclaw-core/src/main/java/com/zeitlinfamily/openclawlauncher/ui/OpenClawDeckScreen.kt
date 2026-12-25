package com.zeitlinfamily.openclawlauncher.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Login
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
 * Opaque local-only quick-access action supplied by the launcher host (e.g., Bitwarden,
 * Microsoft Authenticator). Keeps utility metadata and intents completely outside
 * [OpenClawRuntime], Gateway, and agent context.
 */
@Immutable
data class QuickUtilityAction(
    val id: String,
    val label: String,
    val onClick: () -> Unit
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
    onVoiceInput: () -> Unit = {},
    quickUtilities: List<QuickUtilityAction> = emptyList()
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

    LaunchedEffect(statusBanner) {
        if (!statusBanner.isNullOrBlank()) {
            delay(3_000L)
            runtime.dismissBanner()
        }
    }

    val openClawSignedOut = !config.demoMode &&
        activeTab == OpenClawDeckTab.OPENCLAW &&
        openClawConnection.status != GatewayConnectionStatus.CONNECTED &&
        openClawConnection.status != GatewayConnectionStatus.CONNECTING

    val haSignedOut = !config.demoMode &&
        activeTab == OpenClawDeckTab.HOME_ASSISTANT &&
        haConnection.status != HaConnectionStatus.CONNECTED &&
        haConnection.status != HaConnectionStatus.CONNECTING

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

                // Local-only native utility quick-access chips (e.g., Bitwarden, Authenticator)
                if (quickUtilities.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        quickUtilities.forEach { utility ->
                            Surface(
                                shape = CircleShape,
                                color = LauncherColors.GlassPill,
                                border = BorderStroke(0.75.dp, LauncherColors.BorderSubtle),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { utility.onClick() }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Key,
                                        contentDescription = null,
                                        tint = LauncherColors.TextSecondary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = utility.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = LauncherColors.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // Quiet 1-line preview sign-in pill only in Demo Mode
                if (config.demoMode && (activeTab == OpenClawDeckTab.OPENCLAW || activeTab == OpenClawDeckTab.HOME_ASSISTANT)) {
                    val accent = if (activeTab == OpenClawDeckTab.OPENCLAW) LauncherColors.OpenClawCyan else LauncherColors.HomeEmerald
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = accent.copy(alpha = 0.12f),
                        border = BorderStroke(0.75.dp, accent.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clickable {
                                if (activeTab == OpenClawDeckTab.OPENCLAW) launchOpenClawSignIn()
                                else showHaSignIn = true
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Preview mode",
                                style = MaterialTheme.typography.labelMedium,
                                color = LauncherColors.TextSecondary
                            )
                            Text(
                                text = if (activeTab == OpenClawDeckTab.OPENCLAW && config.openClawOidcClientId.isNotBlank()) {
                                    "Sign in with Passkey →"
                                } else {
                                    "Sign in →"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = accent
                            )
                        }
                    }
                }

                // Active Tab Surface (clean 1-button sign-in gate when signed out in live mode)
                Box(modifier = Modifier.weight(1f)) {
                    when {
                        openClawSignedOut -> CleanSignInGate(
                            title = "OpenClaw",
                            subtitle = openClawConnection.detail.takeIf { it.isNotBlank() && it != "Disconnected" }
                                ?: "Sign in to chat with your household agents",
                            buttonLabel = if (config.openClawOidcClientId.isNotBlank()) "Sign in with Passkey" else "Sign in",
                            accent = LauncherColors.OpenClawCyan,
                            onSignIn = ::launchOpenClawSignIn
                        )

                        haSignedOut -> CleanSignInGate(
                            title = "Home Assistant",
                            subtitle = haConnection.detail.takeIf { it.isNotBlank() && it != "Disconnected" }
                                ?: "Sign in to control lights, locks, climate, and lists",
                            buttonLabel = "Sign in to Home Assistant",
                            accent = LauncherColors.HomeEmerald,
                            onSignIn = { showHaSignIn = true }
                        )

                        activeTab == OpenClawDeckTab.OPENCLAW -> {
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

                        activeTab == OpenClawDeckTab.HOME_ASSISTANT -> {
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

                        else -> {
                            TmuxScreen(
                                installedApps = resolvedTerminalApps,
                                onLaunchApp = { app -> onLaunchPackage(app.packageName) },
                                onShowToast = runtime::showBanner
                            )
                        }
                    }
                }
            }

            // Floating auto-dismissing toast pill
            if (!statusBanner.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = LauncherColors.SurfaceElevated,
                    border = BorderStroke(0.75.dp, LauncherColors.Border),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 24.dp, vertical = 20.dp)
                        .clickable { runtime.dismissBanner() }
                ) {
                    Text(
                        text = statusBanner.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        color = LauncherColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                    )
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
private fun CleanSignInGate(
    title: String,
    subtitle: String,
    buttonLabel: String,
    accent: Color,
    onSignIn: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = LauncherColors.Surface,
            border = BorderStroke(0.75.dp, LauncherColors.BorderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = LauncherColors.TextPrimary
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = LauncherColors.TextSecondary
                )
                Button(
                    onClick = onSignIn,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = LauncherColors.SolidObsidian
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(buttonLabel)
                }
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
    val notes: String
    val onClick: () -> Unit

    when (updateState) {
        is UpdateState.Available -> {
            bannerText = "OpenClaw update v${updateState.manifest.versionName} available"
            actionLabel = "Download"
            notes = updateState.manifest.notes.trim()
            onClick = { onDownload(updateState.manifest) }
        }
        is UpdateState.Downloading -> {
            bannerText = "Downloading v${updateState.manifest.versionName}… ${updateState.progressPct}%"
            actionLabel = "${updateState.progressPct}%"
            notes = updateState.manifest.notes.trim()
            onClick = {}
        }
        is UpdateState.ReadyToInstall -> {
            bannerText = "Update v${updateState.manifest.versionName} ready to install"
            actionLabel = "Install"
            notes = updateState.manifest.notes.trim()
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
            .clickable(enabled = updateState !is UpdateState.Downloading, onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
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
            if (notes.isNotBlank()) {
                Text(
                    text = notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = LauncherColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 28.dp)
                )
            }
        }
    }
}
