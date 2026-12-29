package com.zeitlinfamily.openclawlauncher.ui

import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.platform.LocalContext
import com.zeitlinfamily.openclawlauncher.data.openclaw.GroupConfirmation
import com.zeitlinfamily.openclawlauncher.data.openclaw.GROUP_TEXT_HINT
import com.zeitlinfamily.openclawlauncher.data.openclaw.isGroupText
import com.zeitlinfamily.openclawlauncher.data.openclaw.isHouseholdTelegram
import com.zeitlinfamily.openclawlauncher.data.openclaw.verifiedGroup
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.zeitlinfamily.openclawlauncher.work.anchor
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material3.TextButton
import com.zeitlinfamily.openclawlauncher.smartspace.GlanceReadEffect
import com.zeitlinfamily.openclawlauncher.smartspace.HomeGlance
import com.zeitlinfamily.openclawlauncher.data.openclaw.ReactionNotice
import com.zeitlinfamily.openclawlauncher.data.openclaw.ExecApprovalDecision
import com.zeitlinfamily.openclawlauncher.data.openclaw.ExecApprovalRequest
import com.zeitlinfamily.openclawlauncher.data.openclaw.GatewayConnectionState
import com.zeitlinfamily.openclawlauncher.data.openclaw.GatewayConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.openclaw.MessageRole
import com.zeitlinfamily.openclawlauncher.data.openclaw.MessageReaction
import com.zeitlinfamily.openclawlauncher.data.openclaw.isDashboardChat
import com.zeitlinfamily.openclawlauncher.data.openclaw.PaperSnapshot
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAgent
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawMessage
import com.zeitlinfamily.openclawlauncher.data.openclaw.isToolPreview
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession
import com.zeitlinfamily.openclawlauncher.data.openclaw.isBackgroundSession
import com.zeitlinfamily.openclawlauncher.data.openclaw.isWorker
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors
import kotlinx.coroutines.launch

@Composable
internal fun OpenClawScreen(
    inbox: com.zeitlinfamily.openclawlauncher.runtime.ActivityInbox,
    backDispatcher: DeckBackDispatcher,
    handoff: DeckHandoff,
    glance: HomeGlance,
    fullyOpen: Boolean,
    reactionNotice: ReactionNotice?,
    isActive: Boolean,
    connection: GatewayConnectionState,
    agents: List<OpenClawAgent>,
    selectedAgentId: String,
    sessions: List<OpenClawSession>,
    activeSessionKey: String?,
    messages: List<OpenClawMessage>,
    profileOpen: Boolean,
    paperReport: PaperSnapshot?,
    closeProfile: () -> Unit,
    partialReply: String?,
    historyLoaded: Boolean,
    retryHistory: (String) -> Unit,
    offline: Boolean,
    streamingText: String?,
    working: Boolean = false,
    typingActor: String? = null,
    reactions: Map<String, List<MessageReaction>> = emptyMap(),
    onReact: (String, String, String, Boolean) -> Unit = { _, _, _, _ -> },
    pendingApprovals: List<ExecApprovalRequest> = emptyList(),
    onResolveApproval: (ExecApprovalRequest, ExecApprovalDecision) -> Unit = { _, _ -> },
    onSelectAgent: (String) -> Unit,
    onSelectSession: (OpenClawSession) -> Unit,
    onRestoreDraft: (String) -> Unit,
    onShareGroup: (GroupConfirmation, (Boolean) -> Unit) -> Unit,
    onSendMessage: (String, (Boolean) -> Unit) -> Unit,
    onAbort: () -> Unit,
    onVoiceInput: (((String) -> Unit) -> Unit)? = null,
    onShowToast: (String) -> Unit = {},
    streamingSessionKeys: Set<String> = emptySet(),
    privateReview: @Composable () -> Unit = {},
    onRefreshActivity: () -> Unit = {}
) {
    // Memory only. Never persist a draft in the Activity saved-state bundle.
    val savedDrafts = remember(connection.isDemoMode) { mutableStateMapOf<Triple<String, String?, String?>, TextFieldValue>() }
    val conversation = selectedAgentId to activeSessionKey
    val activeSession = sessions.firstOrNull { it.key == activeSessionKey && it.agentId == selectedAgentId }
    val sessionId = activeSession?.sessionId
    val isRun = activeSession?.isBackgroundSession == true
    // A reset can reuse the same gateway key. Keep drafts and late voice results on their original session.
    val draftKey = Triple(selectedAgentId, activeSessionKey, sessionId)
    // A review draft is disposable. It never overwrites the user's existing conversation.
    val transfer = handoff.pending?.takeIf {
        it.terminal == null && it.agent == selectedAgentId && activeSessionKey == it.sessionKey && handoff.current(it)
    }
    val drafts = if (transfer == null) savedDrafts else remember(transfer) {
        mutableStateMapOf(draftKey to chatDraft(transfer.text))
    }
    fun finishTransfer() {
        if (transfer != null && handoff.pending === transfer) handoff.clear()
    }
    val pending = remember(connection.isDemoMode) { mutableStateMapOf<Triple<String, String?, String?>, Boolean>() }
    val sending = pending[draftKey] == true
    val draft = drafts[draftKey] ?: TextFieldValue()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var focusDraft by remember(isActive) { mutableStateOf<Pair<String, String?>?>(null) }
    LaunchedEffect(isActive, transfer) {
        if (isActive && transfer != null) focusDraft = conversation
    }
    LaunchedEffect(focusDraft, conversation) {
        if (focusDraft == conversation && isActive) {
            focus.requestFocus()
            keyboard?.show()
            focusDraft = null
        }
    }
    val hasStreaming = streamingText != null
    val showProgress = hasStreaming || sending || typingActor != null
    val showPartial = partialReply != null && !showProgress && transfer == null && messages.lastOrNull()?.text != partialReply
    val positions = remember(connection.isDemoMode) { ChatReadingPositions() }
    // Restore once when the transcript is available. New turns must not reset an active reader.
    val listState = key(connection.isDemoMode, draftKey, messages.isEmpty()) {
        val start = remember {
            positions.restore(conversation, messages.size, showProgress || showPartial) { messages[it].id }
        }
        rememberLazyListState(start?.first ?: 0, start?.second ?: 0)
    }
    val scope = rememberCoroutineScope()
    val showLatest by remember(listState) { derivedStateOf { listState.canScrollBackward } }
    val currentAgent = remember(selectedAgentId, agents) {
        agents.firstOrNull { it.id == selectedAgentId }
    }
    val agentSessions = remember(sessions, selectedAgentId) {
        sessions.filter { it.agentId == selectedAgentId && !it.isBackgroundSession }
    }
    val connected = connection.status == GatewayConnectionStatus.CONNECTED && !connection.syncingSessions
    val historyDelayed = key(draftKey) { prolongedOutage(historyLoaded || !connected) }
    val canDraft = !connection.requiresSignIn && currentAgent != null && !currentAgent.isWorker
    val canSend = connected && canDraft && (activeSessionKey == null || agentSessions.any { it.key == activeSessionKey })
    var panel by remember(connection.isDemoMode, isActive) { mutableStateOf<AgentSheet?>(null) }
    var initialFilter by remember { mutableStateOf(ActivityFilter.ALL) }
    fun showActivity(filter: ActivityFilter = ActivityFilter.ALL) {
        initialFilter = filter
        panel = AgentSheet.ACTIVITY
        if (connected && !connection.isDemoMode) onRefreshActivity()
    }
    LaunchedEffect(isActive, fullyOpen, handoff.activityRequested) {
        if (isActive && fullyOpen && handoff.activityRequested) {
            handoff.consumeActivityRequest()
            showActivity(handoff.activityFilter)
        }
    }
    val history = remember(connection.isDemoMode, isActive) { ConversationHistory() }
    fun rememberDeparture(addToHistory: Boolean = true) {
        finishTransfer()
        if (addToHistory) history.push(conversation)
        if (messages.isEmpty()) return
        val anchor = if (listState.canScrollBackward) {
            listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == listState.firstVisibleItemIndex }
        } else null
        positions.save(conversation, anchor?.key as? String, listState.firstVisibleItemScrollOffset)
    }
    fun openSession(session: OpenClawSession) {
        rememberDeparture()
        onSelectSession(session)
    }

    DeckBackHandler(backDispatcher) {
        if (!isActive) return@DeckBackHandler false
        if (profileOpen) {
            closeProfile()
            return@DeckBackHandler true
        }
        if (panel != null) {
            panel = null
            return@DeckBackHandler true
        }
        if (transfer != null) {
            keyboard?.hide()
            return@DeckBackHandler handoff.back()
        }
        val (agentId, key) = history.pop(conversation) { (agent, session) ->
            if (session == null) agents.any { it.id == agent }
            else sessions.any { it.key == session && it.agentId == agent }
        } ?: return@DeckBackHandler false
        rememberDeparture(addToHistory = false)
        if (key == null) onRestoreDraft(agentId)
        else onSelectSession(sessions.first { it.key == key && it.agentId == agentId })
        true
    }

    val directory = remember(agents, sessions, streamingSessionKeys, connected) {
        buildAgentPanel(agents, sessions, if (connected) streamingSessionKeys else emptySet())
    }
    val approvals = pendingApprovals
    val unread = directory.unreadCount
    val activityLabel = if (approvals.isNotEmpty()) "Review" else "Activity"
    val activityColor = when {
        approvals.isNotEmpty() -> LauncherColors.AlertCoral
        directory.activity.any { it.streaming } -> LauncherColors.HomeEmerald
        unread > 0 -> LauncherColors.OpenClawCyan
        else -> LauncherColors.TextSecondary
    }
    val personal = activeSessionKey == null || activeSession?.isDashboardChat == true
    if (profileOpen && isActive && currentAgent != null) {
        AgentContact(
            currentAgent, directory.activity.filter { it.agent.id == currentAgent.id },
            paperReport?.takeIf { personal },
            onDismiss = closeProfile,
            canRequest = canDraft && personal && !sending && transfer == null && draft.text.isEmpty(),
            onRequest = {
                closeProfile()
                drafts[draftKey] = chatDraft(it)
                focusDraft = conversation
            },
            onOpen = {
                closeProfile()
                if (it.key != activeSessionKey) openSession(it)
            }
        )
    }
    panel?.let { sheet ->
        AgentSheetContent(
            handoff = handoff,
            inbox = inbox,
            agents = agents,
            sheet = sheet,
            initialFilter = initialFilter,
            directory = directory,
            selectedAgentId = selectedAgentId,
            connection = connection,
            offline = offline,
            approvals = approvals,
            onDismiss = { panel = null },
            onSelectAgent = {
                panel = null
                rememberDeparture()
                onSelectAgent(it)
            },
            onSelectSession = {
                panel = null
                openSession(it)
            },
            onResolveApproval = { approval, decision ->
                if (connected && (approval.expiresAtMs <= 0L || approval.expiresAtMs > System.currentTimeMillis())) {
                    onResolveApproval(approval, decision)
                }
            }
        )
    }

    val streamingMessage = remember(streamingText) {
        if (streamingText.isNullOrBlank()) null
        else if (isToolPreview(streamingText)) null
        else OpenClawMessage(
            id = "streaming",
            role = MessageRole.ASSISTANT,
            text = streamingText,
            isStreaming = true
        )
    }

    GlanceReadEffect(glance, fullyOpen && isActive && panel == null && !profileOpen, activeSessionKey, sessions, messages, listState, showProgress || showPartial)
    val showReactionAction = !isRun && (connection.isDemoMode || activeSession?.isDashboardChat == true)

    // A reversed lazy list anchors the previous first key when a new reply
    // arrives. Follow index zero only if the reader was already at the bottom.
    // A restored list has its saved offset before canScrollBackward is measured.
    // Capture this now, before a new row can shift the previous first key.
    val wasAtLatest = !showLatest && listState.firstVisibleItemIndex == 0 &&
        listState.firstVisibleItemScrollOffset == 0
    LaunchedEffect(listState, showProgress, messages.lastOrNull()?.id) {
        if (wasAtLatest && !listState.isScrollInProgress) listState.requestScrollToItem(0)
    }

    val group = activeSessionKey.isHouseholdTelegram
    val destination = sessions.verifiedGroup(activeSessionKey, sessionId)
    val groupReady = destination != null && connection.canPinReplyRoute && transfer == null
    // Match the lifetime of savedDrafts. Switching chats must not turn a retry
    // after a lost Telegram acknowledgment into a second post.
    val postIds = remember(connection.isDemoMode) { mutableMapOf<Triple<String, String?, String?>, String>() }
    val agentName = currentAgent?.displayName ?: "OpenClaw"
    var review by remember(draftKey, connection.feedId, isActive, fullyOpen, transfer, destination?.groupName) {
        mutableStateOf<GroupConfirmation?>(null)
    }
    fun sendDraft(confirmed: GroupConfirmation? = null) {
        val text = drafts[draftKey]?.text.orEmpty()
        if (transfer != null && !handoff.current(transfer)) return
        if (text.isBlank() || hasStreaming || pending.containsKey(draftKey) || !canSend) return
        if (group) {
            val session = destination
            val feed = connection.feedId
            if (session == null || feed == null || !groupReady || connection.isDemoMode) {
                onShowToast("Open the verified Telegram group to post a message.")
                return
            }
            if (!text.trim().isGroupText()) {
                onShowToast(GROUP_TEXT_HINT)
                return
            }
            val postId = postIds.getOrPut(draftKey) { java.util.UUID.randomUUID().toString() }
            val post = GroupConfirmation(session.key, session.sessionId, feed, text.trim(), postId)
            if (confirmed != post) {
                review = post
                return
            }
        }
        pending[draftKey] = true
        val complete: (Boolean) -> Unit = { accepted ->
            pending.remove(draftKey)
            if (accepted) {
                finishTransfer()
                postIds.remove(draftKey)
                drafts.remove(draftKey)
                listState.requestScrollToItem(0)
            }
        }
        when {
            confirmed != null -> onShareGroup(confirmed, complete)
            transfer != null -> handoff.send(transfer, text, complete)
            else -> onSendMessage(text, complete)
        }
    }

    review?.let { post ->
        AlertDialog(
            onDismissRequest = { review = null },
            title = { Text("Post to Telegram?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        (destination?.groupName ?: "Telegram group") + " · ending in " +
                            destination?.telegramGroupId.orEmpty().takeLast(4),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text("Everyone in this group can see your message and Rosie’s reply.")
                    Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                        Text("From Ghost Launcher", style = MaterialTheme.typography.labelMedium)
                        Text(post.text)
                    }
                }
            },
            dismissButton = { TextButton(onClick = { review = null }) { Text("Edit") } },
            confirmButton = {
                TextButton(enabled = canSend && !sending, onClick = {
                    review = null
                    sendDraft(post)
                }) { Text("Post to Telegram") }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        if (isActive && fullyOpen && connected && !offline && !connection.isDemoMode) privateReview()
        // Keep the newest reply near the composer. Center the introduction in an empty thread.
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(
                    10.dp,
                    if (messages.isEmpty() && historyLoaded && !showProgress && transfer == null) Alignment.CenterVertically
                    else Alignment.Bottom
                ),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                if (showPartial && partialReply != null) {
                    item(key = "partial") {
                        Column {
                            MessageFrame(agentName, false) {
                                AssistantMessage(partialReply, streaming = true, onReview = {})
                            }
                            if (connected && activeSessionKey != null) {
                                TextButton(onClick = { retryHistory(activeSessionKey) }) {
                                    Text("Partial reply · Check for updates", color = LauncherColors.OpenClawCyan)
                                }
                            } else {
                                Text("Partial reply", color = LauncherColors.TextSecondary,
                                    style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(4.dp))
                            }
                        }
                    }
                } else if (messages.isEmpty() && !showProgress && transfer == null) {
                    if (!historyLoaded) {
                        item(key = "waiting_history") {
                            when {
                                connected && sessionId == null -> Text(
                                    "Choose a conversation to continue.",
                                    color = LauncherColors.TextSecondary
                                )
                                historyDelayed && activeSessionKey != null -> TextButton(onClick = { retryHistory(activeSessionKey) }) {
                                    Text("Messages haven’t loaded · Retry", color = LauncherColors.OpenClawCyan)
                                }
                                else -> Text(
                                    when {
                                        !offline -> "Loading messages…"
                                        isRun -> "Run history will load when you’re back online."
                                        else -> "Messages will load when you’re back online. You can draft a reply here."
                                    },
                                    color = LauncherColors.TextSecondary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(4.dp)
                                )
                            }
                        }
                    } else if (isRun) item(key = "empty_run") {
                        Text("No messages in this run.", color = LauncherColors.TextSecondary)
                    } else item(key = "empty_starters") {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(bottom = 4.dp)
                        ) {
                            currentAgent?.roleSummary?.takeIf { it.isNotBlank() }?.let { summary ->
                                Text(
                                    text = summary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = LauncherColors.TextSecondary,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                            val starters = if (draft.text.isNotEmpty()) emptyList()
                                else currentAgent?.recommendedPrompts.orEmpty()
                            starters.forEach { prompt ->
                                key(prompt) {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = LauncherColors.Surface,
                                        border = BorderStroke(1.dp, LauncherColors.Border),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(enabled = !sending, onClickLabel = "Edit suggestion") {
                                                if (drafts[draftKey]?.text.isNullOrEmpty()) {
                                                    drafts[draftKey] = chatDraft(prompt)
                                                    focusDraft = conversation
                                                }
                                            }
                                    ) {
                                        Text(
                                            text = prompt,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = LauncherColors.TextPrimary,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (showProgress) {
                    item(key = "streaming") {
                        Column {
                            if (streamingMessage != null && streamingMessage.text != messages.lastOrNull()?.text) {
                                MessageFrame(agentName, false) {
                                    AssistantMessage(streamingMessage.text, streaming = true, onReview = {})
                                }
                            }
                            if (isActive) ReplyIndicator(
                                (if (!hasStreaming && !sending) typingActor else null) ?: currentAgent?.displayName ?: "OpenClaw",
                                working || (hasStreaming && !streamingText.isNullOrBlank() && streamingMessage == null),
                                currentAgent?.let { Color(it.accentHex) } ?: LauncherColors.OpenClawCyan
                            )
                        }
                    }
                }

                items(messages.asReversed(), key = { it.id }) { msg ->
                    Column {
                        ChatBubble(msg, agentName, group, isRun, handoff::review)
                        if (msg.role == MessageRole.USER && activeSession != null && !group && !isRun &&
                            (connection.isDemoMode || !msg.messageId.isNullOrBlank())) {
                            msg.anchor()?.let { request ->
                                Box(Modifier.align(Alignment.End)) {
                                    FollowAction(handoff.runtime.work, activeSession, request, handoff::openWork)
                                }
                            }
                        }
                        val id = if (connection.isDemoMode) msg.id else msg.messageId
                        if (id != null && activeSessionKey != null && msg.role in setOf(MessageRole.USER, MessageRole.ASSISTANT)) {
                            if (reactionNotice?.messageId == id) {
                                Text(reactionNotice.text, style = MaterialTheme.typography.bodySmall,
                                    color = LauncherColors.TextSecondary, modifier = Modifier.padding(vertical = 6.dp))
                            }
                            val showAction = reactionNotice?.readOnly != true && showReactionAction && msg.role == MessageRole.ASSISTANT
                            val summary = reactions[id].orEmpty()
                            if (showAction || summary.isNotEmpty()) {
                                val share = msg.text.takeIf {
                                    showAction && !msg.isStreaming && !msg.automation && it.isNotBlank() && it.length <= 4000
                                }
                                ReactionBar(summary, showAction, connected, share) { emoji, remove ->
                                    onReact(activeSessionKey, id, emoji, remove)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Keep the reading area while typing. Activity still opens every conversation.
        val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        if (transfer != null) {
            transfer.file?.let {
                Text(it.label + " · Private chat", color = LauncherColors.OpenClawCyan,
                    style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 10.dp))
            }
            val choices = if (transfer.file != null) emptyList() else agentSessions.filter { it.sessionId.isNotBlank() && (it.isDashboardChat || connection.isDemoMode) }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    TextButton(onClick = { handoff.back() }, enabled = !sending) {
                        Text("Cancel", color = LauncherColors.TextSecondary)
                    }
                }
                items(listOf(null) + choices) { session ->
                    val selected = session?.key == activeSessionKey
                    TextButton(
                        enabled = !sending && !selected,
                        onClick = { handoff.moveDraft(transfer, draft.text, session) }
                    ) {
                        val title = session?.displayTitle() ?: "New chat"
                        Text(if (selected) "To · $title" else title,
                            color = if (selected) LauncherColors.OpenClawCyan else LauncherColors.TextSecondary,
                            modifier = Modifier.widthIn(max = 200.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        } else if (agentSessions.size > 1 && !keyboardVisible) {
            val sessionList = rememberLazyListState()
            val activeIndex = agentSessions.indexOfFirst { it.key == activeSessionKey }
            LaunchedEffect(activeSessionKey, activeIndex) {
                sessionList.scrollToItem(activeIndex.coerceAtLeast(0))
            }
            Spacer(modifier = Modifier.height(8.dp))
            LazyRow(
                modifier = Modifier.selectableGroup(),
                state = sessionList,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(end = 8.dp)
            ) {
                items(agentSessions, key = { it.key }) { session ->
                    val active = session.key == activeSessionKey
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (active) LauncherColors.SurfaceElevated else Color.Transparent,
                        border = BorderStroke(
                            1.dp,
                            if (active) LauncherColors.OpenClawCyan.copy(alpha = 0.5f) else LauncherColors.Border
                        ),
                        modifier = Modifier.selectable(selected = active, role = Role.Tab) {
                            if (!active) openSession(session)
                        }
                    ) {
                        Text(
                            text = session.displayTitle(),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (active) LauncherColors.TextPrimary else LauncherColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 220.dp).padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }

        // While typing, leave space for the transcript. Decisions that need approval
        // keep their dedicated action, even with the keyboard up.
        val compact = !isRun && keyboardVisible && transfer == null && approvals.isEmpty()
        // A focusable popup hides the IME and removes its own anchor on some devices.
        // Expand the same row in place so the draft keeps focus throughout.
        var showActions by remember(compact, conversation, isActive, panel) { mutableStateOf(false) }
        fun newChat() {
            showActions = false
            if (activeSessionKey != null) {
                rememberDeparture()
                onRestoreDraft(selectedAgentId)
            }
            focusDraft = selectedAgentId to null
        }
        if (transfer == null && (!compact || showActions)) {
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AgentPanelButton(
                    "Agents", Icons.Rounded.Groups, LauncherColors.OpenClawCyan, Modifier.weight(1f)
                ) { panel = AgentSheet.AGENTS }
                AgentPanelButton(
                    activityLabel, if (approvals.isEmpty()) Icons.Rounded.History else Icons.Rounded.FactCheck,
                    activityColor, Modifier.weight(1.12f),
                    count = if (approvals.isNotEmpty()) approvals.size else unread
                ) {
                    showActivity()
                }
                if (activeSession != null && !showLatest && draft.text.isBlank()) {
                    FollowAction(handoff.runtime.work, activeSession, null, handoff::openWork)
                }
                if (personal && !group && !sending && !hasStreaming && !showLatest && draft.text.isNotBlank()) {
                    ShareDraftButton(draft.text, onShowToast)
                }
                if (!compact && showLatest) {
                    IconButton(onClick = { scope.launch { listState.animateScrollToItem(0) } }) {
                        Icon(Icons.Rounded.ArrowDownward, "Latest message", tint = LauncherColors.OpenClawCyan)
                    }
                }
                IconButton(
                    onClick = ::newChat,
                    enabled = canDraft
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddComment,
                        contentDescription = "New conversation",
                        tint = if (canDraft) LauncherColors.OpenClawCyan else LauncherColors.TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))

        if (isRun) {
            Text(
                "Run history · Read only",
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 8.dp),
                style = MaterialTheme.typography.labelMedium,
                color = LauncherColors.TextSecondary
            )
            return@Column
        }
        if (group) {
            Text(
                if (groupReady || !connected) "Telegram · Everyone in the group can read this"
                else "Group posting unavailable · Use Telegram",
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelMedium,
                color = LauncherColors.TextSecondary
            )
        }
        // Composer with right-side Mic + Send for right-handed thumb reach
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = LauncherColors.SurfaceElevated,
            border = BorderStroke(1.dp, LauncherColors.OpenClawCyan.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = if (compact) 2.dp else 10.dp, end = 4.dp)
            ) {
                if (compact) {
                    ConversationToggle(showActions, unread, activityColor) { showActions = !showActions }
                    if (showLatest) {
                        IconButton(onClick = { scope.launch { listState.animateScrollToItem(0) } }) {
                            Icon(Icons.Rounded.ArrowDownward, "Latest message", tint = LauncherColors.OpenClawCyan)
                        }
                    }
                }
                OutlinedTextField(
                    value = draft,
                    readOnly = sending,
                    onValueChange = {
                        if (it.text.trim() != drafts[draftKey]?.text?.trim()) postIds.remove(draftKey)
                        if (it.text.isEmpty()) drafts.remove(draftKey) else drafts[draftKey] = it
                    },
                    placeholder = {
                        Text(
                            text = when {
                                offline -> "Draft…"
                                connected && !canSend -> "Choose a conversation"
                                group -> "Telegram group…"
                                else -> "Message…"
                            },
                            color = LauncherColors.TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    maxLines = when {
                        keyboardVisible && LocalDensity.current.fontScale > 1.3f -> 2
                        transfer != null -> 6
                        else -> 4
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedTextColor = LauncherColors.TextPrimary,
                        unfocusedTextColor = LauncherColors.TextPrimary,
                        cursorColor = LauncherColors.OpenClawCyan
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { sendDraft() }),
                    modifier = Modifier.weight(1f).focusRequester(focus)
                )

                if (hasStreaming) {
                    IconButton(onClick = onAbort, enabled = connected) {
                        Icon(
                            imageVector = Icons.Rounded.StopCircle,
                            contentDescription = "Stop",
                            tint = LauncherColors.AlertCoral
                        )
                    }
                } else {
                    if (onVoiceInput != null) {
                        IconButton(
                            onClick = {
                                onVoiceInput { spoken ->
                                    // The original conversation owns the result, even if the screen changed.
                                    if (pending[draftKey] != true) {
                                        val previous = drafts[draftKey]?.text.orEmpty()
                                        val next = chatDraft(spoken, previous)
                                        if (next.text.trim() != previous.trim()) postIds.remove(draftKey)
                                        drafts[draftKey] = next
                                    }
                                }
                            },
                            enabled = !sending && canSend
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = "Voice input",
                                tint = LauncherColors.OpenClawCyan
                            )
                        }
                    }
                    IconButton(
                        onClick = { sendDraft() },
                        enabled = draft.text.isNotBlank() && !sending && canSend && (!group || groupReady)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = if (group) "Review Telegram group post" else "Send",
                            tint = if (draft.text.isNotBlank() && !sending && canSend && (!group || groupReady)) LauncherColors.OpenClawCyan else LauncherColors.TextMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ExecApprovalCard(
    approval: ExecApprovalRequest,
    connected: Boolean,
    onDecision: (ExecApprovalDecision) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = LauncherColors.AlertCoral.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, LauncherColors.AlertCoral.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = when (approval.kind) {
                        "plugin" -> "Plugin approval"
                        "system-agent" -> "Agent approval"
                        else -> "Exec approval"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = LauncherColors.AlertCoral
                )
                val meta = remember(approval.agentId, approval.nodeId) {
                    listOfNotNull(
                        approval.agentId.takeIf { it.isNotBlank() },
                        approval.nodeId.takeIf { it.isNotBlank() }
                    ).joinToString(" · ")
                }
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelMedium,
                        color = LauncherColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = LauncherColors.Obsidian.copy(alpha = 0.7f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                    Text(
                        text = approval.command,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = LauncherColors.TextPrimary
                    )
                    if (approval.cwd.isNotBlank()) {
                        Text(
                            text = approval.cwd,
                            style = MaterialTheme.typography.labelSmall,
                            color = LauncherColors.TextMuted,
                            modifier = Modifier.padding(top = 3.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                approval.allowedDecisions.forEach { decision ->
                    key(decision) {
                        val accent = when (decision) {
                            ExecApprovalDecision.ALLOW_ONCE -> LauncherColors.OpenClawCyan
                            ExecApprovalDecision.ALLOW_ALWAYS -> Color(0xFF34D399)
                            ExecApprovalDecision.DENY -> LauncherColors.AlertCoral
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = accent.copy(alpha = 0.18f),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
                            modifier = Modifier
                                .weight(1f)
                                .clickable(enabled = connected) { onDecision(decision) }
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp)
                            ) {
                                Text(
                                    text = decision.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = LauncherColors.TextPrimary,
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

@Composable
private fun ChatBubble(message: OpenClawMessage, agent: String, group: Boolean, isRun: Boolean, onReview: (String) -> Unit) {
    if (message.role == MessageRole.TOOL) {
        var expanded by remember(message.id) { mutableStateOf(false) }
        val reveal = if (message.text.isBlank()) Modifier else Modifier.clickable {
            expanded = !expanded
        }
        Row(
            modifier = reveal.padding(horizontal = 4.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = if (expanded) "Used tools  ·  ${message.text}" else "Used tools",
                style = MaterialTheme.typography.labelLarge,
                color = LauncherColors.TextSecondary
            )
            if (message.text.isNotBlank()) {
                Icon(
                    if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    if (expanded) "Hide tool names" else "Show tool names",
                    tint = LauncherColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        return
    }
    if (message.role == MessageRole.SYSTEM) {
        val maintenance = message.text == "Compaction"
        Text(
            if (maintenance) "Earlier context summarized" else message.text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.bodySmall,
            color = if (maintenance) LauncherColors.TextSecondary else LauncherColors.AlertCoral
        )
        return
    }
    val mine = message.role == MessageRole.USER && (message.mine || (!group && !isRun))
    val name = when {
        message.role == MessageRole.ASSISTANT -> if (message.automation) "$agent · Automation" else agent
        mine -> "You"
        isRun -> message.author ?: "Run input"
        else -> message.author ?: "Group member"
    }
    MessageFrame(name, mine, message.timestampMs) {
        if (message.role == MessageRole.ASSISTANT) {
            AssistantMessage(message.text, message.isStreaming, onReview)
        } else {
            val body = remember(message.text) { sentMessage(message.text) }
            SelectionContainer {
                Text(body, style = MaterialTheme.typography.bodyLarge, color = LauncherColors.TextPrimary)
            }
        }
    }
}

@Composable
private fun MessageFrame(name: String, mine: Boolean, time: Long = 0L, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val stamp = if (time > 0) {
        val clock = DateFormat.getTimeFormat(context).format(time)
        if (DateUtils.isToday(time)) clock else DateFormat.getMediumDateFormat(context).format(time) + " · " + clock
    } else null
    Box(
        modifier = Modifier.fillMaxWidth().padding(start = if (mine) 32.dp else 0.dp, end = if (mine) 0.dp else 16.dp),
        contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp, 18.dp, if (mine) 5.dp else 18.dp, if (mine) 18.dp else 5.dp),
            color = if (mine) LauncherColors.OpenClawCyan.copy(alpha = 0.17f) else LauncherColors.SurfaceElevated
        ) {
            Column(Modifier.padding(horizontal = 13.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(name, style = MaterialTheme.typography.labelMedium, color = LauncherColors.OpenClawCyan,
                        modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (stamp != null) Text(stamp, style = MaterialTheme.typography.labelSmall, color = LauncherColors.TextSecondary)
                }
                content()
            }
        }
    }
}
