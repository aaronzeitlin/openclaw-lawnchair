package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.openclaw.*
import com.zeitlinfamily.openclawlauncher.data.update.UpdateState
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors
import com.zeitlinfamily.openclawlauncher.work.*

@Composable
internal fun FollowAction(board: WorkBoard, session: OpenClawSession, request: String?, open: (String) -> Unit) {
    val state by board.board.collectAsState()
    if (!state.ready || session.sessionId.isBlank() || !session.visibleInActivity) return
    val source = remember(session.agentId, session.key, session.sessionId) { session.sourceId() }
    val item = state.items.find { it.follow.source == source && it.follow.request == request }
    val label = when {
        item != null -> "View followed work"
        request == null -> "Follow thread"
        else -> "Follow request"
    }
    IconButton(onClick = {
        if (item != null) open(item.follow.id) else board.follow(session, request)
    }) {
        Icon(if (item == null) Icons.Rounded.BookmarkBorder else Icons.Rounded.Bookmark, label,
            tint = if (item != null) LauncherColors.OpenClawCyan else LauncherColors.TextSecondary)
    }
}

@Composable
internal fun WorkSummary(state: BoardState, open: () -> Unit) {
    val count = state.items.count { it.attention }
    val summary = state.error ?: when (count) {
        0 -> "View work"
        1 -> "1 needs review"
        else -> "$count need review"
    }
    Surface(shape = RoundedCornerShape(16.dp), color = LauncherColors.SurfaceElevated) {
        Row(Modifier.fillMaxWidth().clickable(onClick = open).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Rounded.Bookmark, null, tint = LauncherColors.OpenClawCyan)
            Text("Following · ${state.items.size}", Modifier.weight(1f), color = LauncherColors.TextPrimary,
                style = MaterialTheme.typography.titleMedium)
            Text(summary, color = LauncherColors.OpenClawCyan, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
internal fun WorkPanel(
    handoff: DeckHandoff, state: BoardState, selected: String?, select: (String?) -> Unit,
    back: () -> Unit, open: (OpenClawSession) -> Unit, ask: (WorkItem, String) -> Unit
) {
    val runtime = handoff.runtime
    val board = runtime.work
    val target = state.items.firstOrNull { it.follow.id == selected }
    val agents by runtime.agents.collectAsState()
    val approvals by runtime.pendingApprovals.collectAsState()
    val update by runtime.updateState.collectAsState()
    val connection by runtime.openClawConnection.collectAsState()
    val nextBuild = when (val current = update) {
        is UpdateState.Available -> current.manifest.versionCode
        is UpdateState.ReadyToInstall -> current.manifest.versionCode
        else -> null
    }
    Column(Modifier.fillMaxWidth().fillMaxHeight().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = back) { Text(if (selected != null) "‹  Following" else "‹  Activity") }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = runtime::refreshActivity) { Text("Refresh") }
        }
        state.error?.let { Text(it, color = LauncherColors.WarmAmber) }
        key(selected) {
            LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 48.dp)) {
                if (selected == null) {
                    item { Heading("Following") }
                    if (state.items.isEmpty()) item { Body("Bookmark a request or thread to follow it here.") }
                    items(state.items, key = { it.follow.id }) { work ->
                        Surface(shape = RoundedCornerShape(16.dp), color = LauncherColors.SurfaceElevated) {
                            Column(Modifier.fillMaxWidth().clickable { select(work.follow.id) }.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Status(work)
                                Text(work.title, color = LauncherColors.TextPrimary,
                                    style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                work.reply?.let { Text(it, color = LauncherColors.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                            }
                        }
                    }
                } else if (target == null) {
                    item { Body(if (state.ready) "This request is unavailable." else "Checking access…") }
                } else {
                    val mark = target.follow
                    item { Status(target) }
                    item { Heading(target.title) }
                    target.evidence?.let { item { Body(it) } }
                    if (target.phase == Phase.CHECK) item { Body("Couldn’t confirm the current result. Check the source before retrying.") }
                    val links = state.items.filter { it.follow.id == mark.parentId || it.follow.parentId == mark.id }
                    items(links, key = { "linked-" + it.follow.id }) { linked ->
                        TextButton(onClick = { select(linked.follow.id) }) {
                            Text(if (linked.follow.id == mark.parentId) "‹  Original request" else "Follow-up · ${linked.title.take(50)}")
                        }
                    }
                    if (target.phase == Phase.DECISION) {
                        val pending = approvals.filter { it.id == target.decision && it.sessionKey == target.session?.key }
                        items(pending, key = { "approval-" + it.id }) { approval ->
                            ExecApprovalCard(approval, state.ready) { decision ->
                                if (board.current(target) && approval in runtime.pendingApprovals.value &&
                                    (approval.expiresAtMs <= 0 || approval.expiresAtMs > System.currentTimeMillis())
                                ) runtime.resolveApproval(approval, decision)
                            }
                        }
                    }
                    items(target.receipts, key = { it.id }) { job ->
                        Section(job.repository, "${job.summary}\nJob ${job.id}")
                        if (job.status == "running") TextButton(enabled = state.ready, onClick = {
                            if (board.current(target)) ask(target, "Please cancel only coding job ${job.id} in ${job.repository}. Check its current status first and report the actual result.")
                        }) { Text("Request cancellation") }
                    }
                    target.progress?.let { item { Section("Agent progress", it) } }
                    if (target.tools.isNotEmpty()) item { Section("Tools used", target.tools.joinToString(" · ")) }
                    target.reply?.let { item { Section("Latest reply", it) } }
                    item {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (target.session != null) {
                                FilledTonalButton(enabled = state.ready, onClick = { if (board.current(target)) open(target.session) }) { Text("Open thread") }
                                if (target.reply != null) TextButton(enabled = state.ready, onClick = { if (board.current(target)) ask(target, followUp(target)) }) { Text("Ask Ghost") }
                            }
                            if (target.phase == Phase.REVIEW || target.phase == Phase.SEEN) {
                                if (target.phase == Phase.REVIEW) TextButton(enabled = state.ready, onClick = {
                                    board.change(target, mark.copy(acknowledged = target.resultId, confirmed = false))
                                }) { Text("Reviewed") }
                                TextButton(enabled = state.ready, onClick = {
                                    board.change(target, mark.copy(acknowledged = target.resultId, confirmed = true))
                                }) { Text("Confirm outcome") }
                            }
                            if (target.reply != null && target.session != null) {
                                var choosing by remember { mutableStateOf(false) }
                                val specialists = agents.filter { it.id.startsWith("resident-owner-") && !it.isWorker }
                                if (specialists.isNotEmpty()) Box {
                                    TextButton(enabled = state.ready, onClick = { choosing = true }) { Text("Consult specialist") }
                                    DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                                        specialists.forEach { person ->
                                            DropdownMenuItem(text = { Text(person.displayName) }, onClick = {
                                                choosing = false
                                                if (board.current(target)) ask(target, followUp(target, person))
                                            })
                                        }
                                    }
                                }
                            }
                            if (mark.build != null || nextBuild != null) TextButton(enabled = state.ready, onClick = {
                                board.change(target, mark.copy(build = if (mark.build == null) nextBuild else null,
                                    acknowledged = null, confirmed = false))
                            }) { Text(if (mark.build != null) "Unlink build" else "Track build ${ghostBuild(nextBuild!!)}") }
                            TextButton(enabled = state.ready, onClick = {
                                board.change(target, null)
                                select(null)
                            }) { Text("Stop following", color = LauncherColors.AlertCoral) }
                        }
                    }
                    if (!connection.isDemoMode && target.session != null) item {
                        Text("Notify me", style = MaterialTheme.typography.titleMedium, color = LauncherColors.TextPrimary)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("Off", "Results", "Only issues").forEachIndexed { i, label ->
                                FilterChip(selected = when (i) {
                                    0 -> !mark.alerts
                                    1 -> mark.alerts && !mark.attentionOnly
                                    else -> mark.alerts && mark.attentionOnly
                                }, enabled = state.ready, onClick = { board.setAlerts(target, i != 0, i == 2) },
                                    label = { Text(label) })
                            }
                        }
                        Body("Issues include approvals and failed jobs. Updates arrive while connected or when you return.")
                    }
                    item { Body("Stopping updates here leaves the original work running.") }
                }
            }
        }
    }
}

@Composable private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.headlineSmall, color = LauncherColors.TextPrimary)
}

@Composable private fun Body(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = LauncherColors.TextSecondary)
}

@Composable private fun Status(item: WorkItem) {
    val accent = when (item.phase) {
        Phase.DECISION, Phase.CHECK -> LauncherColors.WarmAmber
        Phase.CONFIRMED -> LauncherColors.HomeEmerald
        else -> LauncherColors.OpenClawCyan
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(accent, CircleShape))
        Text(item.phase.label, style = MaterialTheme.typography.labelLarge, color = accent)
    }
}

@Composable private fun Section(label: String, text: String) {
    Surface(shape = RoundedCornerShape(16.dp), color = LauncherColors.SurfaceElevated) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = LauncherColors.OpenClawCyan)
            Body(text)
        }
    }
}

internal fun followUp(item: WorkItem, person: OpenClawAgent? = null): String {
    val instruction = if (person == null) "What should I do next?" else
        "Consult ${person.displayName} (${person.id}) about this request. Bring their findings and your recommendation back here. Do not make changes."
    return "$instruction\n\nReference only · ${item.title}\n${item.reply.orEmpty()}"
}
