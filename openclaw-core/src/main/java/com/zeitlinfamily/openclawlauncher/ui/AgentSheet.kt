package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import com.zeitlinfamily.openclawlauncher.data.openclaw.InboxAction
import com.zeitlinfamily.openclawlauncher.runtime.ActivityInbox
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.openclaw.ExecApprovalDecision
import com.zeitlinfamily.openclawlauncher.data.openclaw.ExecApprovalRequest
import com.zeitlinfamily.openclawlauncher.data.openclaw.GatewayConnectionState
import com.zeitlinfamily.openclawlauncher.data.openclaw.GatewayConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAgent
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors
import java.text.DateFormat
import java.util.Date

internal enum class AgentSheet { AGENTS, ACTIVITY }

@Composable
internal fun AgentPanelButton(
    label: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier,
    count: Int = 0,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = LauncherColors.Surface,
        border = BorderStroke(1.dp, LauncherColors.Border)
    ) {
        BoxWithConstraints(
            Modifier.padding(horizontal = 6.dp).heightIn(min = 48.dp),
            contentAlignment = Alignment.Center
        ) {
            // The Latest and New chat actions can leave little room for labels.
            // Remove decorative icons before reducing the text to fit.
            val style = MaterialTheme.typography.labelLarge
            val title = if (count > 0) "$label ($count)" else label
            val measure = rememberTextMeasurer()
            val labelWidth = measure.measure(title, style, maxLines = 1).size.width
            val iconWidth = with(LocalDensity.current) { 24.dp.roundToPx() }
            val fitsIcon = labelWidth + iconWidth <= constraints.maxWidth
            val compact = count > 0 && labelWidth > constraints.maxWidth &&
                measure.measure(title, style.copy(fontSize = 9.sp), maxLines = 1).size.width > constraints.maxWidth
            Row(
                modifier = if (compact) Modifier.clearAndSetSemantics { contentDescription = title } else Modifier,
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (compact || fitsIcon) {
                    Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                }
                Text(
                    when {
                        !compact -> title
                        count > 99 -> "99+"
                        else -> count.toString()
                    },
                    color = accent,
                    style = style,
                    maxLines = 1,
                    autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = style.fontSize)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AgentSheetContent(
    handoff: DeckHandoff,
    inbox: ActivityInbox,
    agents: List<OpenClawAgent>,
    sheet: AgentSheet,
    initialFilter: ActivityFilter,
    directory: AgentPanel,
    selectedAgentId: String,
    connection: GatewayConnectionState,
    offline: Boolean,
    approvals: List<ExecApprovalRequest>,
    onDismiss: () -> Unit,
    onSelectAgent: (String) -> Unit,
    onSelectSession: (OpenClawSession) -> Unit,
    onResolveApproval: (ExecApprovalRequest, ExecApprovalDecision) -> Unit
) {
    val board by handoff.runtime.work.board.collectAsState()
    var workOpen by remember(sheet) { mutableStateOf(handoff.workId != null && sheet == AgentSheet.ACTIVITY) }
    var detail by remember(sheet) { mutableStateOf(handoff.workId) }
    LaunchedEffect(handoff.workId) {
        handoff.workId?.let { workOpen = true; detail = it; handoff.workId = null }
    }
    fun up() {
        if (detail != null) detail = null else workOpen = false
    }
    val connected = connection.status == GatewayConnectionStatus.CONNECTED && !connection.syncingSessions
    var selected by remember(sheet, connection.feedId, connected) { mutableStateOf(emptySet<ActivityId>()) }
    // The modal owns Back in a separate window. Consume its first hide
    // request to leave selection without losing the search or scroll position.
    val clearSelection by androidx.compose.runtime.rememberUpdatedState {
        if (workOpen) {
            up()
            true
        } else if (selected.isEmpty()) false else {
            selected = emptySet()
            true
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { it != SheetValue.Hidden || !clearSelection() }
        ),
        containerColor = LauncherColors.SolidObsidian,
        // The sheet has its own window and an always-dark surface.
        properties = ModalBottomSheetProperties(
            isAppearanceLightStatusBars = false,
            isAppearanceLightNavigationBars = false
        )
    ) {
        if (workOpen) {
            WorkPanel(handoff, board, detail, { detail = it }, ::up, {
                detail = null
                workOpen = false
            }, onSelectSession) { work, request ->
                if (handoff.reviewFollowUp(request, work.follow.id)) onDismiss()
                else handoff.runtime.showBanner("Open a private Space Ghost chat first")
            }
            return@ModalBottomSheet
        }
        var filter by remember(initialFilter) { mutableStateOf(initialFilter) }
        var query by remember { mutableStateOf("") }
        var archive by remember { mutableStateOf(false) }
        var loading by remember { mutableStateOf(false) }
        var archiveFailed by remember { mutableStateOf(false) }
        val stored by inbox.archived.collectAsState()
        val busy by inbox.busy.collectAsState()
        var notice by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(notice) {
            if (notice != null) {
                kotlinx.coroutines.delay(4000)
                notice = null
            }
        }
        var reload by remember { mutableStateOf(0) }
        LaunchedEffect(archive, connected, reload) {
            archiveFailed = false
            loading = archive && connected
            if (loading) archiveFailed = !inbox.loadArchive()
            loading = false
        }
        val feed = if (!archive) directory.activity else remember(agents, stored) {
            buildAgentPanel(agents, stored.map { it.forDisplay(emptyList()) }, emptySet()).activity
        }
        val groups = feed.activityGroups(filter, query)
        val visible = groups.flatMap { it.second }
        val unread = visible.map { it.session }.filter { it.unread }
        val selection = ActivitySelection(visible, selected)
        LaunchedEffect(selection.ids, selected) {
            if (selection.ids != selected) selected = selection.ids
        }
        val focus = LocalFocusManager.current
        fun applySelection(action: InboxAction) {
            val targets = if (action == InboxAction.READ) selection.unread else selection.archivable
            inbox.change(targets, action, onRemaining = { remaining ->
                selected = selected.intersect(remaining.map { it.activityId }.toSet())
            }) { notice = it }
        }
        val enabled = connected && !busy && !loading && !archiveFailed
        val listState = key(filter, archive) { rememberLazyListState() }
        LazyColumn(
            state = listState,
            modifier = if (sheet == AgentSheet.ACTIVITY) Modifier.fillMaxWidth().fillMaxHeight() else Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (sheet == AgentSheet.AGENTS) {
                val sections = listOf(
                    "Talk to" to directory.frequent,
                    "Specialists" to directory.specialists,
                    "Background only" to directory.workers
                )
                if (sections.all { it.second.isEmpty() }) item { PanelHeading("No agents available") }
                sections.forEach { (title, group) ->
                    if (group.isNotEmpty()) {
                        item { PanelHeading(title) }
                        items(group, key = { it.id }) { agent ->
                            val active = agent.id == selectedAgentId
                            val updates = directory.activity.filter { it.agent.id == agent.id }
                            val count = updates.count { it.session.unread }
                            val latest = updates.firstOrNull()
                            val status = listOfNotNull(
                                "Live now".takeIf { latest?.streaming == true },
                                "$count unread".takeIf { count > 0 },
                                updates.firstOrNull { it.session.unread }?.session?.topic?.takeIf { it.isNotBlank() }
                            ).joinToString(" · ")
                            val interactive = group !== directory.workers
                            AgentRow(
                                agent = agent,
                                heading = agent.displayName,
                                detail = status.ifBlank { agent.roleSummary.ifBlank { agent.destination } },
                                active = active,
                                onClick = if (interactive) ({ onSelectAgent(agent.id) }) else null
                            )
                        }
                    }
                }
            } else {
                if (connection.isDemoMode || offline) {
                    item {
                        PanelHeading(if (connection.isDemoMode) "Demo activity" else "Offline · last known activity")
                    }
                }
                if (approvals.isNotEmpty()) {
                    item { PanelHeading("Needs your approval") }
                    items(approvals, key = { "approval:${it.id}" }) { approval ->
                        ExecApprovalCard(approval, connected) { onResolveApproval(approval, it) }
                    }
                }
                stickyHeader(key = "inboxActions") {
                    InboxActions(
                        archive, enabled, busy || loading, unread.size,
                        filtered = filter != ActivityFilter.ALL || query.isNotBlank(),
                        notice = notice,
                        switch = {
                            archive = !archive
                            query = ""
                            filter = ActivityFilter.ALL
                            notice = null
                        },
                        read = {
                            if (selection.ids.isNotEmpty()) applySelection(InboxAction.READ)
                            else inbox.change(unread, InboxAction.READ) { notice = it }
                        },
                        selection = selection,
                        clear = { selected = emptySet() },
                        archiveSelected = { applySelection(InboxAction.ARCHIVE) }
                    )
                }
                if (!archive && selection.ids.isEmpty() && (board.items.isNotEmpty() || board.error != null)) {
                    item { WorkSummary(board) { workOpen = true } }
                }
                if (archiveFailed) item {
                    androidx.compose.material3.TextButton(onClick = { reload++ }) { Text("Couldn’t load archive · Retry") }
                }
                item(key = "activitySearch") {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { selected = emptySet(); query = it },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        placeholder = {
                            Text(if (LocalDensity.current.fontScale > 1.5f) "Search" else "Search activity", maxLines = 1)
                        },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { selected = emptySet(); query = "" }) {
                                    Icon(Icons.Rounded.Clear, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() })
                    )
                    ActivityFilters(filter, feed.count { it.session.unread }) {
                        focus.clearFocus()
                        if (filter != it) selected = emptySet()
                        filter = it
                    }
                }
                if (groups.isEmpty() && !loading && !archiveFailed) item {
                    PanelHeading(when {
                        query.isNotBlank() -> "No matching activity"
                        archive -> "No archived activity here"
                        filter == ActivityFilter.UNREAD -> "All caught up"
                        filter == ActivityFilter.PROJECTS -> "No project activity yet"
                        else -> "No recent activity here"
                    })
                }
                groups.forEach { (title, group) ->
                    item { PanelHeading(if (title == "Recent") title else "$title · ${group.size}") }
                    items(group, key = { "session:${it.session.key}" }) { update ->
                        val id = update.session.activityId
                        InboxRow(
                            update, archive, enabled,
                            checked = if (selection.ids.isEmpty()) null else id in selection.ids,
                            toggle = {
                                focus.clearFocus()
                                notice = null
                                selected = if (id in selected) selected - id else selected + id
                            },
                            onSelect = { onSelectSession(update.session) }
                        ) { action ->
                            inbox.change(listOf(update.session), action) { notice = it }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PanelHeading(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = LauncherColors.TextPrimary,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
    )
}

@Composable
private fun AgentRow(
    agent: OpenClawAgent,
    heading: String,
    detail: String,
    active: Boolean,
    onClick: (() -> Unit)?
) {
    val accent = Color(agent.accentHex)
    Surface(
        onClick = { onClick?.invoke() },
        enabled = onClick != null,
        modifier = Modifier.fillMaxWidth(),
        color = if (active) accent.copy(alpha = 0.14f) else LauncherColors.Surface,
        shape = RoundedCornerShape(14.dp),
        border = if (active) BorderStroke(1.dp, accent.copy(alpha = 0.6f)) else null
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AgentPortrait(agent, Modifier.size(38.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = heading,
                    color = accent,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = detail,
                    color = LauncherColors.TextSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun OpenClawSession.updateTime() = updatedAtMs.takeIf { it > 0L }?.let {
    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it))
}

internal fun OpenClawSession.displayTitle() = topic.ifBlank { null } ?: visibleLabel() ?: updateTime() ?: "Conversation"
