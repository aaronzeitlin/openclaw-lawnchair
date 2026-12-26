package com.zeitlinfamily.openclawlauncher.ui

import com.zeitlinfamily.openclawlauncher.data.tmux.parseSshDestination
import com.zeitlinfamily.openclawlauncher.data.tmux.SshDestination
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import com.zeitlinfamily.openclawlauncher.data.tmux.TerminalConnectionStatus
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.openclaw.GatewayConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.update.UpdateState
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawDeckTab
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors
import com.zeitlinfamily.openclawlauncher.ui.theme.OpenClawLauncherTheme
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Spatial page order inside the right-side (`+1` / `+2`) overlay:
 *   Launcher Home (Page 0) <-> [ 0: Home Assistant (+1) ] <-> [ 1: tmux (+2) ]
 */
internal val RightDeckPagerOrder: List<OpenClawDeckTab> = listOf(
    OpenClawDeckTab.HOME_ASSISTANT,
    OpenClawDeckTab.TMUX
)

internal fun OpenClawDeckTab.toRightPagerIndex(): Int =
    RightDeckPagerOrder.indexOf(this).coerceAtLeast(0)

internal fun Int.toRightDeckTab(): OpenClawDeckTab =
    RightDeckPagerOrder.getOrElse(this) { OpenClawDeckTab.HOME_ASSISTANT }

@Immutable
data class QuickUtilityAction(
    val id: String,
    val label: String,
    val onClick: () -> Unit
)

/**
 * Dedicated `-1` overlay screen for OpenClaw (AI Agents).
 *
 * Swiping right from Home enters this single-screen AI chat directly. Swiping left
 * tracks the finger interactively back to Home (Page 0).
 */
@Composable
fun OpenClawMinusOneScreen(
    runtime: OpenClawRuntime,
    onCloseOverlay: () -> Unit,
    onInteractiveDismissDrag: (deltaPx: Float) -> Unit,
    onInteractiveDismissEnd: (velocityPxPerSec: Float) -> Unit,
    onOpenSettings: () -> Unit,
    onVoiceInput: (() -> Unit)? = null,
    quickUtilities: List<QuickUtilityAction> = emptyList()
) {
    val context = LocalContext.current
    val config by runtime.config.collectAsState()
    val openClawConnection by runtime.openClawConnection.collectAsState()
    val agents by runtime.agents.collectAsState()
    val selectedAgentId by runtime.selectedAgentId.collectAsState()
    val sessions by runtime.sessions.collectAsState()
    val activeSessionKey by runtime.activeSessionKey.collectAsState()
    val messagesBySession by runtime.messagesBySession.collectAsState()
    val streamingBySession by runtime.streamingBySession.collectAsState()
    val pendingApprovals by runtime.pendingApprovals.collectAsState()
    val statusBanner by runtime.statusBanner.collectAsState()
    val updateState by runtime.updateState.collectAsState()

    var showOpenClawSignIn by remember { mutableStateOf(false) }

    val currentAgent = remember(selectedAgentId, agents) {
        agents.firstOrNull { it.id == selectedAgentId } ?: agents.firstOrNull()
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
        openClawConnection.status != GatewayConnectionStatus.CONNECTED &&
        openClawConnection.status != GatewayConnectionStatus.CONNECTING

    val isConnected = openClawConnection.status == GatewayConnectionStatus.CONNECTED
    val statusDotColor = when {
        pendingApprovals.isNotEmpty() -> LauncherColors.AlertCoral
        isConnected -> LauncherColors.OpenClawCyan
        else -> LauncherColors.TextMuted
    }

    OpenClawLauncherTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(LauncherColors.SolidObsidian)
                .pointerInput(onInteractiveDismissDrag, onInteractiveDismissEnd) {
                    val velocityTracker = VelocityTracker()
                    var trackingDismiss = false
                    detectHorizontalDragGestures(
                        onDragStart = {
                            velocityTracker.resetTracking()
                            trackingDismiss = false
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            if (!trackingDismiss && dragAmount < 0f) {
                                trackingDismiss = true
                            }
                            if (trackingDismiss) {
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                onInteractiveDismissDrag(dragAmount)
                            }
                        },
                        onDragEnd = {
                            if (trackingDismiss) {
                                val velocityX = velocityTracker.calculateVelocity().x
                                onInteractiveDismissEnd(velocityX)
                                trackingDismiss = false
                            }
                        },
                        onDragCancel = {
                            if (trackingDismiss) {
                                onInteractiveDismissEnd(0f)
                                trackingDismiss = false
                            }
                        }
                    )
                }
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Slim top header: status dot + agent name on left, Settings + Close on right
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(statusDotColor)
                        )
                        Text(
                            text = currentAgent?.displayName ?: "OpenClaw",
                            style = MaterialTheme.typography.titleMedium,
                            color = LauncherColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = openClawConnection.detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = LauncherColors.TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        IconButton(onClick = onOpenSettings, modifier = Modifier.size(48.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "OpenClaw Settings",
                                tint = LauncherColors.TextSecondary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        IconButton(onClick = onCloseOverlay, modifier = Modifier.size(48.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Return to Home",
                                tint = LauncherColors.TextSecondary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }

                DeckUpdateBanner(
                    updateState = updateState,
                    onDownload = { manifest -> runtime.downloadAndInstallUpdate(context, manifest) },
                    onInstall = { apkFile -> runtime.installDownloadedUpdate(context, apkFile) }
                )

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

                if (config.demoMode) {
                    PreviewSignInPill(
                        accent = LauncherColors.OpenClawCyan,
                        label = if (config.openClawOidcClientId.isNotBlank()) "Sign in with Passkey →" else "Sign in →",
                        onClick = ::launchOpenClawSignIn
                    )
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (openClawSignedOut) {
                        CleanSignInGate(
                            title = "OpenClaw",
                            subtitle = openClawConnection.detail.takeIf { it.isNotBlank() && it != "Disconnected" }
                                ?: "Sign in to chat with your household agents",
                            buttonLabel = if (config.openClawOidcClientId.isNotBlank()) "Sign in with Passkey" else "Sign in",
                            accent = LauncherColors.OpenClawCyan,
                            onSignIn = ::launchOpenClawSignIn
                        )
                    } else {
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
                            onVoiceInput = onVoiceInput,
                            onShowToast = runtime::showBanner
                        )
                    }
                }
            }

            DeckStatusToast(
                statusBanner = statusBanner,
                onDismiss = runtime::dismissBanner,
                modifier = Modifier.align(Alignment.BottomCenter)
            )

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
        }
    }
}

/**
 * Right-side (`+1` / `+2`) overlay screen hosting:
 *   - Page 0 (`+1`): Home Assistant
 *   - Page 1 (`+2`): tmux & SSH
 *
 * Swiping left from Home enters `+1` (Home Assistant); continuing to swipe left enters `+2` (tmux).
 * Swiping right past Page 0 tracks the finger interactively back to Home (Page 0).
 */
@Composable
fun OpenClawRightDeckScreen(
    runtime: OpenClawRuntime,
    isOverlayVisible: Boolean,
    canAcceptShellRequest: () -> Boolean,
    onCloseOverlay: () -> Unit,
    onInteractiveDismissDrag: (deltaPx: Float) -> Unit,
    onInteractiveDismissEnd: (velocityPxPerSec: Float) -> Unit,
    onOpenSettings: () -> Unit,
    onVoiceAssist: (() -> Unit)? = null
) {
    val context = LocalContext.current

    val config by runtime.config.collectAsState()
    val activeTab by runtime.activeDeckTab.collectAsState()
    val haConnection by runtime.haConnection.collectAsState()
    val haSummary by runtime.haSummary.collectAsState()
    val haEntities by runtime.haEntities.collectAsState()
    val haFilter by runtime.haFilter.collectAsState()
    val haTodoItems by runtime.haTodoItems.collectAsState()
    val lastAssistResult by runtime.lastAssistResult.collectAsState()
    val statusBanner by runtime.statusBanner.collectAsState()

    val showSsh by runtime.showSshTerminal.collectAsState()
    val ssh = if (showSsh) runtime.sshTerminal else null
    val sshConnection = if (ssh == null) null else ssh.connectionState.collectAsState().value

    var showHaSignIn by remember { mutableStateOf(false) }

    var sshCommand by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(config.lastSshCommand) {
        if (sshCommand.isBlank()) sshCommand = config.lastSshCommand
    }
    var sshPrompt by remember { mutableStateOf<SshDestination?>(null) }
    LaunchedEffect(isOverlayVisible) {
        if (!isOverlayVisible) sshPrompt = null
    }

    fun requestSsh(command: String) {
        if (sshPrompt != null) return
        val destination = parseSshDestination(command, config.sshUser, config.sshAlias, config.sshHost)
        if (destination == null) {
            runtime.showBanner("Enter ssh host or ssh user@host with a valid port.")
        } else {
            sshCommand = destination.command
            sshPrompt = destination
        }
    }
    val pagerState = rememberPagerState(
        initialPage = activeTab.toRightPagerIndex(),
        pageCount = { RightDeckPagerOrder.size }
    )

    // Sync programmatic tab changes (e.g., Smartspace / Search deep-link) -> pager
    LaunchedEffect(activeTab) {
        if (activeTab == OpenClawDeckTab.HOME_ASSISTANT || activeTab == OpenClawDeckTab.TMUX) {
            val target = activeTab.toRightPagerIndex()
            if (pagerState.currentPage != target) {
                pagerState.animateScrollToPage(target)
            }
        }
    }

    // Sync user swipe -> runtime.activeDeckTab
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                val tab = page.toRightDeckTab()
                if (runtime.activeDeckTab.value != tab) {
                    runtime.selectDeckTab(tab)
                }
            }
    }

    // Interactive swipe-right overscroll on Page 0 (+1 Home Assistant) tracks finger back to Home
    val dismissOverscrollConnection = remember(pagerState, onInteractiveDismissDrag, onInteractiveDismissEnd) {
        object : NestedScrollConnection {
            private var isDraggingDismiss = false

            private fun isOnFirstRightPage(): Boolean =
                pagerState.currentPage == 0 && pagerState.settledPage == 0

            // Keep the gesture with the panel on reversal. Otherwise the pager
            // starts moving to Terminal while Home is still partly exposed.
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (isDraggingDismiss && source == NestedScrollSource.UserInput && available.x != 0f) {
                    onInteractiveDismissDrag(available.x)
                    return Offset(available.x, 0f)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (source == NestedScrollSource.UserInput &&
                    isOnFirstRightPage() &&
                    abs(available.x) > abs(available.y)
                ) {
                    if (available.x > 0f) {
                        isDraggingDismiss = true
                        onInteractiveDismissDrag(available.x)
                        return Offset(available.x, 0f)
                    } else if (isDraggingDismiss && available.x < 0f) {
                        onInteractiveDismissDrag(available.x)
                        return Offset(available.x, 0f)
                    }
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (isDraggingDismiss) {
                    isDraggingDismiss = false
                    onInteractiveDismissEnd(available.x)
                    return Velocity(available.x, 0f)
                }
                return Velocity.Zero
            }
        }
    }

    LaunchedEffect(statusBanner) {
        if (!statusBanner.isNullOrBlank()) {
            delay(3_000L)
            runtime.dismissBanner()
        }
    }

    val haSignedOut = !config.demoMode &&
        haConnection.status != HaConnectionStatus.CONNECTED &&
        haConnection.status != HaConnectionStatus.CONNECTING

    OpenClawLauncherTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(LauncherColors.SolidObsidian)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // 2-page pager: +1 Home Assistant <-> +2 tmux
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 1,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .nestedScroll(dismissOverscrollConnection)
                ) { pageIndex ->
                    when (pageIndex.toRightDeckTab()) {
                        OpenClawDeckTab.HOME_ASSISTANT -> {
                            if (haSignedOut) {
                                CleanSignInGate(
                                    title = "Home Assistant",
                                    subtitle = haConnection.detail.takeIf { it.isNotBlank() && it != "Disconnected" }
                                        ?: "Sign in to control lights, locks, climate, and lists",
                                    buttonLabel = "Sign in to Home Assistant",
                                    accent = LauncherColors.HomeEmerald,
                                    onSignIn = { showHaSignIn = true }
                                )
                            } else {
                                HomeAssistantScreen(
                                    connection = haConnection,
                                    onPreviewSignIn = if (config.demoMode) ({ showHaSignIn = true }) else null,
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
                                    onCompleteTodoItem = runtime::completeTodoItem,
                                    onSendAssist = runtime::sendHaAssist,
                                    onVoiceAssist = onVoiceAssist,
                                    onReconnect = runtime::reconnectAll,
                                    onShowToast = runtime::showBanner
                                )
                            }
                        }

                        OpenClawDeckTab.TMUX, OpenClawDeckTab.OPENCLAW -> {
                            val sessionFlow = runtime.localTerminalSession
                            val isRunning by runtime.localTerminalRunning.collectAsState()
                            if (sessionFlow != null) {
                                val session by sessionFlow.collectAsState()
                                val isActive = isOverlayVisible &&
                                    pagerState.currentPage == OpenClawDeckTab.TMUX.toRightPagerIndex()
                                val acceptRequest by rememberUpdatedState(isActive)
                                val requestFromShell by rememberUpdatedState<(String) -> Unit> { target ->
                                    if (canAcceptShellRequest() && !runtime.showSshTerminal.value) requestSsh("ssh $target")
                                }
                                LaunchedEffect(sessionFlow) {
                                    runtime.localTerminalSshRequests?.collect { target ->
                                        if (acceptRequest) requestFromShell(target)
                                    }
                                }
                                val connection = sshConnection
                                val hostKey = connection?.untrustedHostKey
                                val returnToShell = {
                                    runtime.selectDeckTab(OpenClawDeckTab.TMUX)
                                    runtime.returnToLocalShell()
                                }
                                val retry = {
                                    returnToShell()
                                    requestSsh(sshCommand)
                                }
                                TmuxScreen(
                                    terminalSession = ssh?.terminalSession ?: session,
                                    isRunning = if (connection == null) isRunning else connection.status == TerminalConnectionStatus.CONNECTED,
                                    isActivePage = isActive,
                                    onAttachSessionClient = if (ssh == null) runtime::attachTerminalUiClient else ssh::attachUiClient,
                                    onRestartSession = if (ssh == null) runtime::restartLocalTerminal else null,
                                    onSendBytes = if (ssh == null) runtime::sendTerminalBytes else ssh::sendBytes,
                                    onShowToast = runtime::showBanner,
                                    terminalLabel = connection?.hostLabel?.ifBlank { "SSH" },
                                    terminalDetail = hostKey?.let {
                                        "Verify the fingerprint for ${it.host} before connecting:\n${it.fingerprint}"
                                    } ?: connection?.detail,
                                    switchLabel = "Local shell",
                                    onSwitchTerminal = if (ssh == null) null else returnToShell,
                                    onResize = ssh?.let { it::resize },
                                    onTrustHost = ssh?.let { manager ->
                                        hostKey?.let { key ->
                                            {
                                                manager.approveHostKey(key)
                                                retry()
                                            }
                                        }
                                    },
                                    onRetrySsh = if (hostKey == null && connection != null &&
                                        (connection.status == TerminalConnectionStatus.ERROR ||
                                            connection.status == TerminalConnectionStatus.DISCONNECTED)
                                    ) retry else null,
                                    onEditSsh = if (ssh == null) null else {
                                        {
                                            returnToShell()
                                            runtime.sendTerminalBytes(sshCommand.toByteArray(Charsets.UTF_8))
                                        }
                                    }
                                )
                                if (isActive && ssh == null) {
                                    sshPrompt?.let { destination ->
                                        SshPasswordPrompt(
                                            destination = destination,
                                            onDismiss = { sshPrompt = null },
                                            onConnect = { password ->
                                                sshPrompt = null
                                                runtime.connectTerminalSsh(destination.command, destination.host, destination.user, password)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // The terminal uses this space for its extra keys while the keyboard is open.
                val terminalIsTyping = pagerState.currentPage == OpenClawDeckTab.TMUX.toRightPagerIndex() &&
                    WindowInsets.ime.getBottom(LocalDensity.current) > 0
                if (!terminalIsTyping) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            IconButton(onClick = onCloseOverlay, modifier = Modifier.size(48.dp)) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Return to Home",
                                    tint = LauncherColors.TextSecondary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            IconButton(onClick = onOpenSettings, modifier = Modifier.size(48.dp)) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = "OpenClaw Settings",
                                    tint = LauncherColors.TextSecondary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }

                        Surface(
                            shape = CircleShape,
                            color = LauncherColors.GlassPill,
                            border = BorderStroke(0.75.dp, LauncherColors.BorderSubtle)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RightDeckPagerOrder.forEachIndexed { index, tab ->
                                    val selected = pagerState.currentPage == index
                                    val accent = when (tab) {
                                        OpenClawDeckTab.HOME_ASSISTANT -> LauncherColors.HomeEmerald
                                        else -> LauncherColors.WarmAmber
                                    }
                                    val badgeColor: Color? = when (tab) {
                                        OpenClawDeckTab.HOME_ASSISTANT ->
                                            if (haSummary.hasAttentionAlerts) LauncherColors.AlertCoral else null
                                        OpenClawDeckTab.TMUX ->
                                            if (sshConnection?.status == TerminalConnectionStatus.CONNECTED) LauncherColors.HomeEmerald else null
                                        OpenClawDeckTab.OPENCLAW -> null
                                    }

                                    Surface(
                                        shape = CircleShape,
                                        color = if (selected) accent.copy(alpha = 0.22f) else Color.Transparent,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable {
                                                runtime.selectDeckTab(tab)
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            if (badgeColor != null) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(6.dp)
                                                        .clip(CircleShape)
                                                        .background(badgeColor)
                                                )
                                            }
                                            Text(
                                                text = tab.label,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (selected) accent else LauncherColors.TextSecondary,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            DeckStatusToast(
                statusBanner = statusBanner,
                onDismiss = runtime::dismissBanner,
                modifier = Modifier.align(Alignment.BottomCenter)
            )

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
private fun PreviewSignInPill(
    accent: Color,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = accent.copy(alpha = 0.12f),
        border = BorderStroke(0.75.dp, accent.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Preview mode",
                style = MaterialTheme.typography.labelMedium,
                color = LauncherColors.TextSecondary
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = accent
            )
        }
    }
}

@Composable
private fun DeckStatusToast(
    statusBanner: String?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (statusBanner.isNullOrBlank()) return
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = LauncherColors.SurfaceElevated,
        border = BorderStroke(0.75.dp, LauncherColors.Border),
        modifier = modifier
            .padding(horizontal = 24.dp, vertical = 64.dp)
            .clickable(onClick = onDismiss)
    ) {
        Text(
            text = statusBanner,
            style = MaterialTheme.typography.labelMedium,
            color = LauncherColors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
        )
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
