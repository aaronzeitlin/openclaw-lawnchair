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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
    sheet: AgentSheet,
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
    val connected = connection.status == GatewayConnectionStatus.CONNECTED && !connection.syncingSessions
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = LauncherColors.SolidObsidian,
        // The sheet has its own window and an always-dark surface.
        properties = ModalBottomSheetProperties(
            isAppearanceLightStatusBars = false,
            isAppearanceLightNavigationBars = false
        )
    ) {
        var filter by remember { mutableStateOf(ActivityFilter.ALL) }
        var query by remember { mutableStateOf("") }
        val listState = key(filter) { rememberLazyListState() }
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
                            val interactive = group !== directory.workers
                            AgentRow(
                                agent = agent,
                                heading = agent.displayName,
                                detail = agent.roleSummary.ifBlank { agent.destination },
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
                item(key = "activitySearch") {
                    val focus = LocalFocusManager.current
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        placeholder = {
                            Text(if (LocalDensity.current.fontScale > 1.5f) "Search" else "Search activity", maxLines = 1)
                        },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Rounded.Clear, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() })
                    )
                    ActivityFilters(filter) {
                        focus.clearFocus()
                        filter = it
                    }
                }
                val groups = directory.activity.activityGroups(filter, query)
                if (groups.isEmpty()) item {
                    PanelHeading(if (query.isBlank()) "No recent activity here" else "No matching activity")
                }
                groups.forEach { (title, group) ->
                    item { PanelHeading(if (title == "Recent") title else "$title · ${group.size}") }
                    items(group, key = { "session:${it.session.key}" }) { update ->
                        ActivityRow(update) { onSelectSession(update.session) }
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
