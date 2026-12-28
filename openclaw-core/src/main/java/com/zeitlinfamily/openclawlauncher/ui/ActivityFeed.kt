package com.zeitlinfamily.openclawlauncher.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.openclaw.BackgroundActivity
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors

@Composable
internal fun ActivityFilters(selected: ActivityFilter, unread: Int, onSelect: (ActivityFilter) -> Unit) {
    val filters = rememberLazyListState(initialFirstVisibleItemIndex = if (selected == ActivityFilter.PROJECTS) 1 else 0)
    LazyRow(
        Modifier.fillMaxWidth(), state = filters,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        items(ActivityFilter.entries.size) { index ->
            val filter = ActivityFilter.entries[index]
            FilterChip(
                selected = filter == selected,
                onClick = { onSelect(filter) },
                label = { Text(if (filter == ActivityFilter.UNREAD && unread > 0) "Unread $unread" else filter.title) },
                shape = CircleShape,
                colors = FilterChipDefaults.filterChipColors(
                    labelColor = LauncherColors.TextSecondary,
                    selectedContainerColor = LauncherColors.OpenClawCyan.copy(alpha = 0.16f),
                    selectedLabelColor = LauncherColors.OpenClawCyan
                )
            )
        }
    }
}

@Composable
internal fun ActivityRow(
    update: SessionUpdate,
    archived: Boolean = false,
    checked: Boolean? = null,
    toggle: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onSelect: () -> Unit
) {
    val session = update.session
    val agent = update.agent
    val accent = Color(agent.accentHex)
    val canOpen = !archived && update.kind == null
    val interaction = when {
        checked != null -> Modifier.toggleable(
            value = checked, enabled = toggle != null, role = Role.Checkbox,
            onValueChange = { toggle?.invoke() }
        )
        toggle != null -> Modifier.combinedClickable(
            onLongClickLabel = "Select", onLongClick = toggle,
            onClick = if (canOpen) onSelect else toggle
        )
        canOpen -> Modifier.clickable(onClick = onSelect)
        else -> Modifier
    }
    val background = when {
        checked == true -> androidx.compose.ui.graphics.lerp(LauncherColors.Surface, LauncherColors.OpenClawCyan, 0.22f)
        session.unread -> LauncherColors.SurfaceElevated
        else -> LauncherColors.Surface
    }
    val context = LocalContext.current
    val time = remember(session.updatedAtMs, context) {
        session.updatedAtMs.takeIf { it > 0 }?.let {
            val flags = if (DateUtils.isToday(it)) DateUtils.FORMAT_SHOW_TIME else
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME
            DateUtils.formatDateTime(context, it, flags)
        }
    }
    val kind = when (update.kind) {
        BackgroundActivity.AUTOMATION -> Icons.Rounded.Schedule
        BackgroundActivity.SUBAGENT, BackgroundActivity.WORKER -> Icons.Rounded.Hub
        null -> Icons.Rounded.Forum
    }
    val source = update.source
    val title = session.topic.ifBlank { agent.displayName }
    val detail = when {
        title == agent.displayName -> source
        source == "Chat" -> agent.displayName
        else -> "${agent.displayName} · $source"
    }
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(background.copy(alpha = 1f))
            .semantics { stateDescription = if (session.unread) "Unread" else "Read" }
            .then(interaction)
            .padding(start = 12.dp, end = if (trailing == null) 12.dp else 0.dp, top = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (update.kind == null) {
            AgentPortrait(agent, Modifier.size(34.dp))
        } else Box(
            Modifier.size(34.dp).background(accent.copy(alpha = 0.15f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(kind, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                title, style = MaterialTheme.typography.titleMedium, color = LauncherColors.TextPrimary,
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            if (session.preview.isNotBlank()) {
                Text(
                    session.preview, style = MaterialTheme.typography.bodyMedium, color = LauncherColors.TextSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            // Let the timestamp wrap before it can displace the agent or channel.
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    detail, style = MaterialTheme.typography.labelMedium, color = LauncherColors.TextSecondary,
                    modifier = Modifier.padding(end = 6.dp)
                )
                if (time != null) Text(time, style = MaterialTheme.typography.labelMedium, color = LauncherColors.TextSecondary)
            }
        }
        if (session.unread) Box(Modifier.size(8.dp).background(LauncherColors.OpenClawCyan, CircleShape))
        if (trailing != null) trailing() else if (canOpen) Icon(
            Icons.Rounded.ChevronRight, contentDescription = null,
            tint = LauncherColors.TextSecondary, modifier = Modifier.size(16.dp)
        )
    }
}
