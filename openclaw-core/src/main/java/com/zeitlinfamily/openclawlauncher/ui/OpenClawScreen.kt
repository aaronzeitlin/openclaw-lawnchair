package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AddComment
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.openclaw.ExecApprovalDecision
import com.zeitlinfamily.openclawlauncher.data.openclaw.ExecApprovalRequest
import com.zeitlinfamily.openclawlauncher.data.openclaw.GatewayConnectionState
import com.zeitlinfamily.openclawlauncher.data.openclaw.MessageRole
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAgent
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawMessage
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors

@Composable
fun OpenClawScreen(
    connection: GatewayConnectionState,
    agents: List<OpenClawAgent>,
    selectedAgentId: String,
    sessions: List<OpenClawSession>,
    activeSessionKey: String?,
    messages: List<OpenClawMessage>,
    streamingText: String?,
    pendingApprovals: List<ExecApprovalRequest> = emptyList(),
    onResolveApproval: (ExecApprovalRequest, ExecApprovalDecision) -> Unit = { _, _ -> },
    onSelectAgent: (String) -> Unit,
    onSelectSession: (OpenClawSession) -> Unit,
    onNewSession: () -> Unit,
    onSendMessage: (String) -> Unit,
    onAbort: () -> Unit,
    onVoiceInput: () -> Unit
) {
    var draft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val currentAgent = remember(selectedAgentId, agents) {
        agents.firstOrNull { it.id == selectedAgentId } ?: agents.firstOrNull()
    }
    val agentSessions = remember(sessions, selectedAgentId) {
        sessions.filter { it.agentId == selectedAgentId }
    }

    val hasStreaming = !streamingText.isNullOrBlank()
    val streamingMessage = remember(streamingText) {
        if (streamingText.isNullOrBlank()) null
        else OpenClawMessage(
            id = "streaming",
            role = MessageRole.ASSISTANT,
            text = streamingText,
            isStreaming = true
        )
    }

    LaunchedEffect(messages.size, hasStreaming) {
        val count = messages.size + if (hasStreaming) 1 else 0
        if (count > 0) {
            listState.animateScrollToItem(count - 1)
        }
    }

    LaunchedEffect(streamingText) {
        if (!streamingText.isNullOrBlank()) {
            listState.scrollToItem(messages.size)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = currentAgent?.displayName ?: "OpenClaw",
                    style = MaterialTheme.typography.headlineSmall,
                    color = LauncherColors.TextPrimary
                )
                Text(
                    text = "${currentAgent?.destination ?: "Gateway"} · ${connection.detail}",
                    style = MaterialTheme.typography.labelMedium,
                    color = LauncherColors.OpenClawCyan,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onNewSession) {
                Icon(
                    imageVector = Icons.Rounded.AddComment,
                    contentDescription = "New conversation",
                    tint = LauncherColors.OpenClawCyan
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Resident Picker
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(end = 8.dp)
        ) {
            items(agents, key = { it.id }) { agent ->
                val selected = agent.id == selectedAgentId
                val accent = Color(agent.accentHex)
                Surface(
                    shape = CircleShape,
                    color = if (selected) accent.copy(alpha = 0.2f) else LauncherColors.Surface,
                    border = BorderStroke(1.dp, if (selected) accent else LauncherColors.Border),
                    modifier = Modifier.clickable { onSelectAgent(agent.id) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(accent)
                        )
                        Text(
                            text = agent.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) LauncherColors.TextPrimary else LauncherColors.TextSecondary
                        )
                    }
                }
            }
        }

        // Session switcher (if multiple sessions exist for this resident)
        if (agentSessions.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(agentSessions, key = { it.key }) { session ->
                    val active = session.key == activeSessionKey
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (active) LauncherColors.SurfaceElevated else Color.Transparent,
                        border = BorderStroke(1.dp, if (active) LauncherColors.OpenClawCyan.copy(alpha = 0.5f) else LauncherColors.Border),
                        modifier = Modifier.clickable { onSelectSession(session) }
                    ) {
                        Text(
                            text = session.label.ifBlank { session.key.substringAfterLast(':') },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (active) LauncherColors.TextPrimary else LauncherColors.TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (pendingApprovals.isNotEmpty()) {
            ExecApprovalCard(
                approval = pendingApprovals.first(),
                queueSize = pendingApprovals.size,
                onDecision = { decision -> onResolveApproval(pendingApprovals.first(), decision) }
            )
            Spacer(modifier = Modifier.height(8.dp))
        }

        // Messages List
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 6.dp)
        ) {
            if (messages.isEmpty() && streamingText.isNullOrBlank()) {
                item(key = "empty_starters") {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 12.dp)
                    ) {
                        currentAgent?.roleSummary?.takeIf { it.isNotBlank() }?.let { summary ->
                            Text(
                                text = summary,
                                style = MaterialTheme.typography.bodyMedium,
                                color = LauncherColors.TextSecondary
                            )
                        }
                        currentAgent?.recommendedPrompts.orEmpty().forEach { prompt ->
                            key(prompt) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = LauncherColors.Surface,
                                    border = BorderStroke(1.dp, LauncherColors.Border),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSendMessage(prompt) }
                                ) {
                                    Text(
                                        text = prompt,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = LauncherColors.TextPrimary,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            items(messages, key = { it.id }) { msg ->
                ChatBubble(message = msg)
            }

            if (streamingMessage != null) {
                item(key = "streaming") {
                    ChatBubble(message = streamingMessage)
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Composer
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = LauncherColors.SurfaceElevated,
            border = BorderStroke(1.dp, LauncherColors.OpenClawCyan.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 8.dp)
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = {
                        Text(
                            text = "Message ${currentAgent?.displayName ?: "OpenClaw"}…",
                            color = LauncherColors.TextMuted
                        )
                    },
                    maxLines = 4,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedTextColor = LauncherColors.TextPrimary,
                        unfocusedTextColor = LauncherColors.TextPrimary,
                        cursorColor = LauncherColors.OpenClawCyan
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = {
                        if (draft.isNotBlank()) {
                            onSendMessage(draft)
                            draft = ""
                        }
                    }),
                    modifier = Modifier.weight(1f)
                )

                if (!streamingText.isNullOrBlank()) {
                    IconButton(onClick = onAbort) {
                        Icon(
                            imageVector = Icons.Rounded.StopCircle,
                            contentDescription = "Stop",
                            tint = LauncherColors.AlertCoral
                        )
                    }
                } else {
                    IconButton(onClick = onVoiceInput) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = "Voice",
                            tint = LauncherColors.TextSecondary
                        )
                    }
                    IconButton(onClick = {
                        if (draft.isNotBlank()) {
                            onSendMessage(draft)
                            draft = ""
                        }
                    }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "Send",
                            tint = LauncherColors.OpenClawCyan
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExecApprovalCard(
    approval: ExecApprovalRequest,
    queueSize: Int,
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
                    text = if (queueSize > 1) "Exec Approval ($queueSize pending)" else "Exec Approval",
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
                        color = LauncherColors.TextPrimary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (approval.cwd.isNotBlank()) {
                        Text(
                            text = approval.cwd,
                            style = MaterialTheme.typography.labelSmall,
                            color = LauncherColors.TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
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
                                .clickable { onDecision(decision) }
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
private fun ChatBubble(message: OpenClawMessage) {
    val isUser = message.role == MessageRole.USER
    val isSystem = message.role == MessageRole.SYSTEM

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = when {
                isUser -> LauncherColors.OpenClawCyan.copy(alpha = 0.2f)
                isSystem -> LauncherColors.AlertCoral.copy(alpha = 0.14f)
                else -> LauncherColors.Surface
            },
            border = BorderStroke(
                1.dp,
                when {
                    isUser -> LauncherColors.OpenClawCyan.copy(alpha = 0.5f)
                    isSystem -> LauncherColors.AlertCoral.copy(alpha = 0.5f)
                    else -> LauncherColors.Border
                }
            ),
            modifier = Modifier.fillMaxWidth(0.9f)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = LauncherColors.TextPrimary
                )
                if (message.isStreaming) {
                    Text(
                        text = "streaming…",
                        style = MaterialTheme.typography.labelMedium,
                        color = LauncherColors.OpenClawCyan,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
    }
}
