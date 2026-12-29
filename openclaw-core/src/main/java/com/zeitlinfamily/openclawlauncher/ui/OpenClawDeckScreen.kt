package com.zeitlinfamily.openclawlauncher.ui

import com.zeitlinfamily.openclawlauncher.data.tmux.parseSshDestination
import com.zeitlinfamily.openclawlauncher.data.tmux.SshDestination
import com.zeitlinfamily.openclawlauncher.data.tmux.canDetachDesk
import com.zeitlinfamily.openclawlauncher.data.tmux.deskAction
import com.zeitlinfamily.openclawlauncher.data.tmux.deskDestination
import com.zeitlinfamily.openclawlauncher.data.tmux.DeskAction
import com.zeitlinfamily.openclawlauncher.data.tmux.TerminalTarget
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import com.zeitlinfamily.openclawlauncher.data.tmux.TerminalConnectionStatus
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import com.zeitlinfamily.openclawlauncher.data.openclaw.HouseholdReviews
import com.zeitlinfamily.openclawlauncher.data.openclaw.latestPaperReport
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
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
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaFilterCategory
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

/**
 * Dedicated `-1` overlay screen for OpenClaw (AI Agents).
 *
 * Swiping right from Home enters this single-screen AI chat directly. Swiping left
 * tracks the finger interactively back to Home (Page 0).
 */
@Composable
fun OpenClawMinusOneScreen(
    runtime: OpenClawRuntime,
    handoff: DeckHandoff,
    isOverlayVisible: Boolean,
    fullyOpen: Boolean,
    backDispatcher: DeckBackDispatcher,
    onInteractiveDismissDrag: (deltaPx: Float) -> Unit,
    onInteractiveDismissEnd: (velocityPxPerSec: Float) -> Unit,
    onVoiceInput: (((String) -> Unit) -> Unit)? = null
) {
    val context = LocalContext.current
    val config by runtime.config.collectAsState()
    val openClawConnection by runtime.openClawConnection.collectAsState()
    val agents by runtime.agents.collectAsState()
    val selectedAgentId = runtime.selectedAgentId.collectAsState().value
    val sessions by runtime.sessions.collectAsState()
    val activeSessionKey = runtime.activeSessionKey.collectAsState().value
    val messagesBySession by runtime.messagesBySession.collectAsState()
    val reactionNotice by runtime.openClaw.reactionNotice.collectAsState()
    val reactions by runtime.openClaw.reactions.collectAsState()
    val typingActor by runtime.openClaw.typingActor.collectAsState()
    val streamingBySession by runtime.liveReplies.collectAsState()
    val interrupted by runtime.openClaw.interrupted.collectAsState()
    val pendingApprovals by runtime.pendingApprovals.collectAsState()
    val statusBanner by runtime.statusBanner.collectAsState()
    val updateState by runtime.updateState.collectAsState()

    var profileOpen by remember(isOverlayVisible, selectedAgentId, config.demoMode, config.openClawUrl) { mutableStateOf(false) }
    var showOpenClawSignIn by remember(config.openClawUrl, isOverlayVisible) { mutableStateOf(false) }
    DeckBackHandler(backDispatcher) {
        if (!showOpenClawSignIn) return@DeckBackHandler false
        showOpenClawSignIn = false
        true
    }

    val currentAgent = remember(selectedAgentId, agents) {
        agents.firstOrNull { it.id == selectedAgentId }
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

    val openClawSignedOut = !config.demoMode && openClawConnection.requiresSignIn

    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val currentSession = sessions.firstOrNull { it.key == activeSessionKey && it.agentId == selectedAgentId }
    val isConnected = openClawConnection.status == GatewayConnectionStatus.CONNECTED && !openClawConnection.syncingSessions
    val offline = prolongedOutage(isConnected)
    val visible = isOverlayVisible && !openClawConnection.isDemoMode && !showOpenClawSignIn
    val feed = openClawConnection.feedId.takeIf { visible && !openClawConnection.syncingSessions }
    LaunchedEffect(feed, activeSessionKey, currentSession?.sessionId) {
        if (feed != null && currentSession != null) {
            runtime.observeConversation(currentSession.key, currentSession.sessionId, feed)
        }
    }
    LaunchedEffect(visible, isConnected, currentAgent?.id) {
        if (visible && isConnected && currentAgent != null) runtime.openClaw.resolvePortrait(currentAgent.id)
    }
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
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (currentAgent != null) key(currentAgent.id) {
                        Box(Modifier.size(48.dp).clip(CircleShape)
                            .clickable(enabled = !openClawSignedOut, onClickLabel = "View ${currentAgent.displayName} profile") {
                                profileOpen = true
                            }.padding(4.dp)) {
                            AgentPortrait(currentAgent, Modifier.fillMaxSize())
                            Box(Modifier.align(Alignment.BottomEnd).size(12.dp)
                                .background(LauncherColors.SolidObsidian, CircleShape).padding(2.dp)
                                .background(statusDotColor, CircleShape))
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = currentAgent?.displayName ?: "OpenClaw",
                                style = MaterialTheme.typography.titleMedium,
                                color = LauncherColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (config.demoMode && keyboardVisible && currentSession != null) {
                                Text("Preview", style = MaterialTheme.typography.labelSmall, color = LauncherColors.TextSecondary)
                            }
                            if (currentSession == null || openClawSignedOut) {
                                Text(
                                    text = when {
                                        openClawSignedOut -> openClawConnection.detail
                                        activeSessionKey == null -> "New chat"
                                        else -> "Chat"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = LauncherColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (currentSession != null && !openClawSignedOut) {
                            key(currentSession.key, currentSession.sessionId, isOverlayVisible) {
                                ChatTitle(
                                    session = currentSession,
                                    messages = messagesBySession[currentSession.key].orEmpty(),
                                    connected = isConnected,
                                    onRename = runtime::renameSession
                                )
                            }
                        }
                    }
                    FullAppButton(FullApp.OPENCLAW, config.openClawUrl, runtime::showBanner)
                }

                if (offline && !openClawSignedOut) {
                    val updated = runtime.openClaw.lastUpdateMs?.let { " · Last update ${shortTime(it)}" }.orEmpty()
                    Text(
                        "Offline$updated · Retry",
                        style = MaterialTheme.typography.labelMedium,
                        color = LauncherColors.OpenClawCyan,
                        modifier = Modifier.fillMaxWidth().clickable(onClick = runtime::reconnectOpenClaw)
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
                if (!keyboardVisible) {
                    DeckUpdateBanner(
                        updateState = updateState,
                        onDownload = { manifest -> runtime.downloadAndInstallUpdate(context, manifest) },
                        onInstall = { apkFile -> runtime.installDownloadedUpdate(context, apkFile) }
                    )

                    if (config.demoMode) {
                        PreviewSignInPill(
                            accent = LauncherColors.OpenClawCyan,
                            label = if (config.openClawOidcClientId.isNotBlank() && LocalDensity.current.fontScale <= 1.2f) {
                                "Sign in with Passkey →"
                            } else "Sign in →",
                            onClick = ::launchOpenClawSignIn
                        )
                    }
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
                        key(runtime.chatIdentity.collectAsState().value) {
                            OpenClawScreen(
                                backDispatcher = backDispatcher,
                                isActive = isOverlayVisible && !showOpenClawSignIn,
                                connection = openClawConnection,
                                profileOpen = profileOpen,
                                paperReport = if (profileOpen) {
                                    latestPaperReport(selectedAgentId, sessions, messagesBySession)
                                } else null,
                                closeProfile = { profileOpen = false },
                                agents = agents,
                                selectedAgentId = selectedAgentId,
                                sessions = remember(sessions, messagesBySession) {
                                    sessions.map { it.forDisplay(messagesBySession[it.key].orEmpty()) }
                                },
                                activeSessionKey = activeSessionKey,
                                messages = messages,
                                historyLoaded = activeSessionKey == null || openClawConnection.isDemoMode ||
                                    messagesBySession.containsKey(activeSessionKey),
                                retryHistory = runtime.openClaw::retryHistory,
                                offline = offline,
                                partialReply = interrupted?.takeIf {
                                    it.key == activeSessionKey && it.sessionId == currentSession?.sessionId
                                }?.text,
                                streamingText = streaming?.text,
                                working = streaming?.working == true,
                                typingActor = typingActor?.takeIf { it.first == activeSessionKey }?.second,
                                reactions = reactions,
                                reactionNotice = reactionNotice?.takeIf { it.key == activeSessionKey },
                                handoff = handoff,
                                glance = runtime.glance,
                                fullyOpen = fullyOpen,
                                onReact = runtime::react,
                                streamingSessionKeys = streamingBySession.keys,
                                inbox = runtime.inbox,
                                onRefreshActivity = runtime::refreshActivity,
                                privateReview = {
                                    val client = remember(config.openClawUrl, config.openClawAuthMode, config.openClawCredential) {
                                        HouseholdReviews.connect(config.openClawUrl, config.openClawAuthMode, config.openClawCredential)
                                    }
                                    if (client != null && !config.demoMode) key(client) {
                                        HouseholdReviewPanel(client, runtime::showBanner)
                                    }
                                },
                                pendingApprovals = pendingApprovals,
                                onResolveApproval = runtime::resolveApproval,
                                onSelectAgent = runtime::selectAgent,
                                onSelectSession = runtime::selectSession,
                                onRestoreDraft = runtime::restoreDraft,
                                onShareGroup = runtime::shareWithGroup,
                                onSendMessage = { prompt, complete ->
                                    if (runtime.selectedAgentId.value != selectedAgentId ||
                                        runtime.activeSessionKey.value != activeSessionKey ||
                                        (activeSessionKey != null && runtime.sessions.value.none {
                                            it.key == activeSessionKey && it.agentId == selectedAgentId &&
                                                it.sessionId == currentSession?.sessionId
                                        })
                                    ) complete(false) else runtime.submitCommand(prompt, onComplete = complete)
                                },
                                onAbort = runtime::abortActiveChat,
                                onVoiceInput = onVoiceInput,
                                onShowToast = runtime::showBanner
                            )
                        }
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
                        runtime.onOpenClawSignedIn(cookie, config.openClawUrl)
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
    handoff: DeckHandoff,
    isOverlayVisible: Boolean,
    canAcceptShellRequest: () -> Boolean,
    onHome: () -> Unit,
    backDispatcher: DeckBackDispatcher,
    onInteractiveDismissDrag: (deltaPx: Float) -> Unit,
    onInteractiveDismissEnd: (velocityPxPerSec: Float) -> Unit,
) {
    val config by runtime.config.collectAsState()
    val activeTab by runtime.activeDeckTab.collectAsState()
    val haConnection by runtime.haConnection.collectAsState()
    val haSummary by runtime.haSummary.collectAsState()
    val haEntities by runtime.haEntities.collectAsState()
    val haFilter by runtime.haFilter.collectAsState()
    val haTodoItems by runtime.haTodoItems.collectAsState()
    val statusBanner by runtime.statusBanner.collectAsState()

    val showSsh by runtime.showSshTerminal.collectAsState()
    val ssh = if (showSsh) runtime.sshTerminal else null
    val sshConnection = if (ssh == null) null else ssh.connectionState.collectAsState().value

    var showHaSignIn by remember(config.homeAssistantUrl, isOverlayVisible) { mutableStateOf(false) }

    var sshCommand by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(config.lastSshCommand) {
        if (sshCommand.isBlank()) sshCommand = config.lastSshCommand
    }
    var sshPrompt by remember { mutableStateOf<SshDestination?>(null) }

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

    val terminalActive = isOverlayVisible && !showHaSignIn && pagerState.settledPage == OpenClawDeckTab.TMUX.toRightPagerIndex()
    LaunchedEffect(terminalActive) {
        if (!terminalActive) sshPrompt = null
    }

    LaunchedEffect(handoff.deskRequested, terminalActive) {
        if (!handoff.deskRequested || !terminalActive) return@LaunchedEffect
        fun currentConnection() = if (runtime.showSshTerminal.value) runtime.sshTerminal?.connectionState?.value else null
        val destination = if (deskAction(currentConnection()) == DeskAction.START) {
            try {
                runtime.configRepository.savedDeskDestination()
            } catch (_: java.io.IOException) {
                null
            }
        } else null
        if (!handoff.deskRequested) return@LaunchedEffect
        handoff.consumeDeskRequest()
        if (sshPrompt != null || handoff.pending != null || runtime.activeDeckTab.value != OpenClawDeckTab.TMUX) return@LaunchedEffect
        val existing = currentConnection()
        when (deskAction(existing)) {
            DeskAction.RESUME -> Unit
            DeskAction.KEEP_SHELL -> runtime.showBanner("Your SSH shell is still open. Disconnect it before opening desk.")
            DeskAction.VERIFY_HOST -> runtime.showBanner("Check the SSH host before opening desk.")
            DeskAction.START -> {
                if (destination == null) {
                    runtime.showBanner("Check SSH Host and SSH Username in settings.")
                } else {
                    if (existing != null) runtime.returnToLocalShell()
                    sshCommand = destination.command
                    sshPrompt = destination
                }
            }
        }
    }

    val haSignedOut = !config.demoMode && haConnection.requiresSignIn
    DeckBackHandler(backDispatcher) {
        when {
            showHaSignIn -> showHaSignIn = false
            terminalActive -> runtime.selectDeckTab(OpenClawDeckTab.HOME_ASSISTANT)
            !haSignedOut && haFilter != HaFilterCategory.FAVORITES -> runtime.setHaFilter(HaFilterCategory.FAVORITES)
            else -> return@DeckBackHandler false
        }
        true
    }

    // Sync programmatic tab changes (e.g., Smartspace / Search deep-link) -> pager
    LaunchedEffect(activeTab) {
        if (activeTab == OpenClawDeckTab.HOME_ASSISTANT || activeTab == OpenClawDeckTab.TMUX) {
            val target = activeTab.toRightPagerIndex()
            if (pagerState.currentPage != target) {
                pagerState.scrollToPage(target)
            }
        }
    }

    // Sync user swipe -> runtime.activeDeckTab
    LaunchedEffect(pagerState, isOverlayVisible) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                val tab = page.toRightDeckTab()
                if (isOverlayVisible && !pagerState.isScrollInProgress && runtime.activeDeckTab.value != tab) {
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

    OpenClawLauncherTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(LauncherColors.SolidObsidian)
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !terminalActive || WindowInsets.ime.getBottom(LocalDensity.current) == 0,
                key = { it.toRightDeckTab() },
                beyondViewportPageCount = 1,
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .nestedScroll(dismissOverscrollConnection)
            ) { pageIndex ->
                when (pageIndex.toRightDeckTab()) {
                    OpenClawDeckTab.HOME_ASSISTANT -> {
                        if (haSignedOut) {
                            Column(Modifier.fillMaxSize()) {
                                FullAppButton(
                                    FullApp.HOME_ASSISTANT,
                                    config.homeAssistantUrl,
                                    runtime::showBanner,
                                    Modifier.align(Alignment.End).padding(end = 16.dp, top = 8.dp)
                                )
                                CleanSignInGate(
                                    title = "Home Assistant",
                                    subtitle = haConnection.detail.takeIf { it.isNotBlank() && it != "Disconnected" }
                                        ?: "Sign in to control lights, locks, climate, and lists",
                                    buttonLabel = "Sign in to Home Assistant",
                                    accent = LauncherColors.HomeEmerald,
                                    onSignIn = { showHaSignIn = true }
                                )
                            }
                        } else {
                            val haAccount = runtime.homeAssistant.accountGeneration.collectAsState().value
                            HomeAssistantScreen(
                                backDispatcher = backDispatcher,
                                accountGeneration = haAccount,
                                onAlert = { alert, action -> runtime.homeAlerts.applyAction(alert, haAccount, action) },
                                connection = haConnection,
                                homeAssistantUrl = config.homeAssistantUrl,
                                onLivingRoomTvPower = runtime::powerLivingRoomTv,
                                isActive = isOverlayVisible && !terminalActive && !showHaSignIn,
                                onPreviewSignIn = if (config.demoMode) ({ showHaSignIn = true }) else null,
                                summary = haSummary,
                                entities = haEntities,
                                pinnedEntityIds = config.pinnedEntityIds.toSet(),
                                selectedFilter = haFilter,
                                homeVisit = handoff.homeVisit,
                                networkButton = { NetworkButton(runtime, isOverlayVisible && !terminalActive) },
                                todoItems = haTodoItems,
                                onSelectFilter = runtime::setHaFilter,
                                onToggleEntity = runtime::toggleHaEntity,
                                onCloseGarage = runtime::closeGarage,
                                onSetLightBrightness = runtime::setLightBrightness,
                                onSetClimateTemp = runtime::setClimateTemp,
                                onTogglePin = runtime::togglePinnedEntity,
                                onAddTodoItem = { list, text, onResult ->
                                    runtime.addTodoItem(haAccount, list, text, onResult)
                                },
                                onSetTodoCompleted = { list, item, completed ->
                                    runtime.setTodoCompleted(haAccount, list, item, completed)
                                },
                                onReconnect = runtime::reconnectHomeAssistant,
                                lastUpdateMs = runtime.homeAssistant.lastUpdateMs,
                                onAskOpenClaw = { handoff.ask(OpenClawDeckTab.HOME_ASSISTANT, it) },
                                onShowToast = runtime::showBanner
                            )
                        }
                    }

                    OpenClawDeckTab.TMUX, OpenClawDeckTab.OPENCLAW -> {
                        val sessionFlow = runtime.localTerminalSession
                        val isRunning by runtime.localTerminalRunning.collectAsState()
                        if (sessionFlow != null) {
                            val session by sessionFlow.collectAsState()
                            val isActive = terminalActive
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
                            val terminalSession = ssh?.terminalSession?.collectAsState()?.value ?: session
                            val review = handoff.pending?.takeIf { it.terminal != null }
                            LaunchedEffect(review, terminalSession, connection?.status, activeTab) {
                                if (review != null && handoff.pending === review &&
                                    (!handoff.current(review) || runtime.activeDeckTab.value != OpenClawDeckTab.TMUX)
                                ) handoff.clear()
                            }
                            val hostKey = connection?.untrustedHostKey
                            val returnToShell = {
                                runtime.selectDeckTab(OpenClawDeckTab.TMUX)
                                runtime.returnToLocalShell()
                            }
                            val retry = {
                                returnToShell()
                                if (connection?.target == TerminalTarget.DESK) {
                                    // The retry goes to the exact destination shown for this connection.
                                    val user = connection.hostLabel.substringBefore('@')
                                    val host = connection.hostLabel.substringAfter('@')
                                    sshPrompt = deskDestination(user, host)
                                } else {
                                    requestSsh(sshCommand)
                                }
                            }
                            TmuxScreen(
                                onHome = onHome,
                                route = runtime.deviceRoute.collectAsState().value,
                                backDispatcher = backDispatcher,
                                terminalSession = terminalSession,
                                onAskOpenClaw = { handoff.ask(OpenClawDeckTab.TMUX, it) },
                                reviewCode = review?.takeIf { isActive && handoff.current(it) && terminalSession === it.terminal }?.text,
                                startingLocalShell = review?.startingLocalShell == true,
                                onReviewClosed = handoff::clear,
                                terminalTargetLabel = connection?.let { "${it.hostLabel} · ${it.target.label}" } ?: "Local shell",
                                isReviewCurrent = {
                                    isActive && review != null && handoff.current(review) &&
                                        runtime.activeDeckTab.value == OpenClawDeckTab.TMUX
                                },
                                sshOutputRevision = ssh?.outputRevision,
                                isRunning = if (connection == null) isRunning else connection.status == TerminalConnectionStatus.CONNECTED,
                                isActivePage = isActive,
                                onAttachSessionClient = if (ssh == null) runtime::attachTerminalUiClient else ssh::attachUiClient,
                                onRestartSession = if (ssh == null) runtime::restartLocalTerminal else null,
                                onSendBytes = if (ssh == null) runtime::sendTerminalBytes else ssh::sendBytes,
                                onShowToast = runtime::showBanner,
                                sshPrompt = if (isActive && ssh == null) sshPrompt else null,
                                onDismissPrompt = { sshPrompt = null },
                                onConnect = { password ->
                                    val destination = sshPrompt
                                    if (destination != null && terminalActive && canAcceptShellRequest() && ssh == null) {
                                        sshPrompt = null
                                        runtime.connectTerminalSsh(destination, password)
                                    }
                                },
                                terminalDetail = hostKey?.let {
                                    "Verify the fingerprint for ${it.host} before connecting:\n${it.fingerprint}"
                                } ?: connection?.detail,
                                onSwitchTerminal = if (ssh == null) null else returnToShell,
                                onDetachDesk = if (ssh != null && connection?.canDetachDesk == true) {
                                    {
                                        // Close only this dedicated PTY. Sending a prefix could type into a pane.
                                        if (runtime.showSshTerminal.value && ssh.connectionState.value === connection &&
                                            ssh.terminalSession.value === terminalSession
                                        ) {
                                            returnToShell()
                                            runtime.showBanner("Detached from desk")
                                        }
                                    }
                                } else null,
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
                                onEditSsh = if (ssh == null || connection?.target == TerminalTarget.DESK) null else {
                                    {
                                        returnToShell()
                                        runtime.sendTerminalBytes(sshCommand.toByteArray(Charsets.UTF_8))
                                    }
                                }
                            )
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
                        runtime.handleHomeAssistantAuthCode(code, config.homeAssistantUrl)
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
                text = if (LocalDensity.current.fontScale <= 1.2f) "Preview mode" else "Preview",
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
    val onClick: () -> Unit

    when (updateState) {
        is UpdateState.Available -> {
            bannerText = "Update available"
            actionLabel = "Download"
            onClick = { onDownload(updateState.manifest) }
        }
        is UpdateState.Downloading -> {
            bannerText = "Downloading…"
            actionLabel = "${updateState.progressPct}%"
            onClick = {}
        }
        is UpdateState.ReadyToInstall -> {
            bannerText = "Update ready"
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
            .clickable(enabled = updateState !is UpdateState.Downloading, onClick = onClick)
    ) {
        // Full release notes and build details remain in launcher settings.
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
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
