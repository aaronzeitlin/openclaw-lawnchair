package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.homeassistant.AlertAction
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeAlert
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors

@Composable
internal fun AttentionRow(alert: HomeAlert, act: (AlertAction) -> Unit, closeGarage: (() -> Unit)?, ask: () -> Unit) {
    // Never restore a dismissed swipe after Undo.
    val state = remember(alert.key) {
        SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled) { width -> width * 0.38f }
    }
    val shape = RoundedCornerShape(16.dp)
    SwipeToDismissBox(
        state = state,
        modifier = Modifier.fillMaxWidth().clip(shape).nestedScroll(HomeFilterScroll),
        onDismiss = { direction ->
            when (direction) {
                SwipeToDismissBoxValue.StartToEnd -> act(AlertAction.DISMISS)
                SwipeToDismissBoxValue.EndToStart -> act(AlertAction.SNOOZE)
                SwipeToDismissBoxValue.Settled -> Unit
            }
        },
        backgroundContent = {
            val dismiss = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            val accent = if (dismiss) LauncherColors.HomeEmerald else LauncherColors.OpenClawCyan
            Box(
                Modifier.fillMaxSize().background(accent.copy(alpha = 0.16f)).padding(horizontal = 16.dp),
                contentAlignment = if (dismiss) Alignment.CenterStart else Alignment.CenterEnd
            ) {
                if (state.dismissDirection != SwipeToDismissBoxValue.Settled) {
                    Text(if (dismiss) "Dismiss" else "Snooze 1 day", color = accent)
                }
            }
        }
    ) {
        Surface(shape = shape, color = LauncherColors.Surface.copy(alpha = 1f), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(alert.entity.friendlyName, style = MaterialTheme.typography.titleMedium, color = LauncherColors.TextPrimary)
                        Text(alert.kind.label, color = LauncherColors.AlertCoral, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (closeGarage != null && state.dismissDirection == SwipeToDismissBoxValue.Settled) {
                        TextButton(onClick = closeGarage) { Text("Close", color = LauncherColors.HomeEmerald) }
                    }
                    IconButton(onClick = { act(AlertAction.DISMISS) }) {
                        Icon(Icons.Rounded.Close, "Dismiss ${alert.entity.friendlyName} until resolved", tint = LauncherColors.TextSecondary)
                    }
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = ask) { Text("Ask OpenClaw", color = LauncherColors.HomeEmerald) }
                    if (state.dismissDirection == SwipeToDismissBoxValue.Settled) {
                        com.zeitlinfamily.openclawlauncher.person.favoritePerson()?.let { person ->
                            com.zeitlinfamily.openclawlauncher.person.FavoriteDraft(
                                person, "Home Assistant · " + alert.entity.friendlyName + " · " + alert.kind.label, compact = true
                            )
                        }
                        TextButton(onClick = { act(AlertAction.SNOOZE) }) { Text("Snooze 1 day", color = LauncherColors.TextPrimary) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun HiddenAlerts(snoozed: List<HomeAlert>, dismissed: List<HomeAlert>, restore: (HomeAlert) -> Unit) {
    val count = snoozed.size + dismissed.size
    val single = (snoozed + dismissed).singleOrNull()
    var expanded by remember(single?.key) { mutableStateOf(false) }
    var justDismissed by remember(single?.key) { mutableStateOf(dismissed.isNotEmpty() && count == 1) }
    LaunchedEffect(single?.key) {
        if (justDismissed) {
            kotlinx.coroutines.delay(6000)
            justDismissed = false
        }
    }
    val compact = count > 1 || (dismissed.isNotEmpty() && !justDismissed)
    Column {
        if (compact) {
            TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "Hide details" else "Hidden alerts ($count) · Manage")
            }
        }
        if (expanded || !compact) (snoozed + dismissed).forEach { alert ->
            val status = if (alert in snoozed) "Snoozed 1 day" else "Dismissed until resolved"
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${alert.entity.friendlyName} · $status", Modifier.weight(1f), color = LauncherColors.TextSecondary)
                TextButton(onClick = { restore(alert) }) { Text("Undo") }
            }
        }
    }
}
