package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.openclaw.InboxAction
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors
import kotlinx.coroutines.launch

@Composable
internal fun InboxActions(
    archive: Boolean, enabled: Boolean, busy: Boolean, unread: Int, filtered: Boolean,
    notice: String?, switch: () -> Unit, read: () -> Unit,
    selection: ActivitySelection, clear: () -> Unit, archiveSelected: () -> Unit
) {
    Column(Modifier.fillMaxWidth().background(LauncherColors.SolidObsidian)) {
        if (selection.ids.isNotEmpty()) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = clear) {
                        Icon(Icons.Rounded.Close, "Clear selection", tint = LauncherColors.TextPrimary)
                    }
                    Text(
                        "${selection.ids.size} selected", color = LauncherColors.TextPrimary,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
                Row {
                    TextButton(onClick = read, enabled = enabled && selection.unread.isNotEmpty()) { Text("Mark read") }
                    TextButton(onClick = archiveSelected, enabled = enabled && selection.archivable.isNotEmpty()) {
                        Text("Archive")
                    }
                }
            }
            if (selection.archivable.isEmpty()) {
                Text(
                    "Deselect live or worktree sessions to archive.",
                    style = MaterialTheme.typography.bodySmall, color = LauncherColors.TextSecondary
                )
            }
        } else FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = switch, enabled = !busy) {
                Icon(if (archive) Icons.Rounded.Inbox else Icons.Rounded.Archive, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (archive) "Back to inbox" else "Archived")
            }
            if (archive) {
                Text("Archived", Modifier.align(Alignment.CenterVertically), color = LauncherColors.TextPrimary)
            } else if (unread == 0) {
                Text(if (filtered) "No unread here" else "All caught up", Modifier.align(Alignment.CenterVertically), color = LauncherColors.TextSecondary)
            } else {
                TextButton(onClick = read, enabled = enabled) {
                    Text(if (filtered) "Mark $unread read" else "Mark all read")
                }
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (notice != null) Text(
            notice, Modifier.semantics { liveRegion = LiveRegionMode.Polite }.padding(bottom = 8.dp),
            style = MaterialTheme.typography.bodyMedium, color = LauncherColors.TextPrimary
        )
    }
}

@Composable
internal fun InboxRow(
    update: SessionUpdate, archive: Boolean, enabled: Boolean, checked: Boolean?,
    toggle: () -> Unit, onSelect: () -> Unit, act: (InboxAction) -> Unit
) {
    val row = update.session
    val read = if (row.unread) InboxAction.READ else InboxAction.UNREAD
    val move = if (archive) InboxAction.RESTORE else InboxAction.ARCHIVE
    val canMove = update.canMove
    val editable = enabled && row.sessionId.isNotBlank()
    val swipe = editable && checked == null
    val scope = rememberCoroutineScope()
    val state = remember(row.key, row.sessionId, archive, row.unread) {
        SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled) { it * 0.38f }
    }
    // With swiping disabled, a horizontal drag ending inside a wide row
    // can otherwise count as a tap and add an unintended batch target.
    val blockSwipe = if (checked == null) Modifier else Modifier.pointerInput(Unit) {
        detectHorizontalDragGestures { change, _ -> change.consume() }
    }
    SwipeToDismissBox(
        state = state,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).then(blockSwipe),
        enableDismissFromStartToEnd = !archive,
        enableDismissFromEndToStart = canMove,
        gesturesEnabled = swipe,
        onDismiss = { direction ->
            scope.launch { state.reset() }
            if (swipe) when (direction) {
                SwipeToDismissBoxValue.StartToEnd -> if (!archive) act(read)
                SwipeToDismissBoxValue.EndToStart -> if (canMove) act(move)
                SwipeToDismissBoxValue.Settled -> Unit
            }
        },
        backgroundContent = {
            val right = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            val accent = if (right) LauncherColors.OpenClawCyan else LauncherColors.HomeEmerald
            Box(
                Modifier.fillMaxSize().background(accent.copy(alpha = 0.16f)).padding(horizontal = 12.dp),
                contentAlignment = if (right) Alignment.CenterStart else Alignment.CenterEnd
            ) {
                if (state.dismissDirection != SwipeToDismissBoxValue.Settled) {
                    Text(if (right) read.title else move.title, color = accent)
                }
            }
        }
    ) {
        ActivityRow(update, archived = archive, checked = checked, toggle = toggle.takeIf { editable && !archive }, trailing = {
            if (checked != null) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Checkbox(checked = checked, enabled = editable, onCheckedChange = null)
                }
            } else if (archive) {
                IconButton(onClick = { act(move) }, enabled = editable && canMove) {
                    Icon(Icons.Rounded.Unarchive, "Restore", tint = LauncherColors.HomeEmerald)
                }
            } else {
                var show by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { show = true }, enabled = editable) {
                        Icon(Icons.Rounded.MoreVert, "Activity options", tint = LauncherColors.TextSecondary)
                    }
                    DropdownMenu(expanded = show, onDismissRequest = { show = false }) {
                        DropdownMenuItem(
                            text = { Text("Select") }, enabled = editable,
                            onClick = { show = false; toggle() }
                        )
                        for (action in listOf(read, move)) {
                            DropdownMenuItem(
                                text = { Text(action.title) },
                                enabled = editable && (action == read || canMove),
                                onClick = { show = false; act(action) }
                            )
                        }
                    }
                }
            }
        }, onSelect = onSelect)
    }
}
