package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeAlert
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors

@Composable
internal fun AttentionRow(alert: HomeAlert, snooze: () -> Unit, ask: () -> Unit) {
    // LazyColumn restores saveable item state after Undo. A restored dismissed
    // position would fire onDismiss again and immediately snooze the alert.
    val state = remember(alert.key) {
        SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled) { width -> width * 0.38f }
    }
    val shape = RoundedCornerShape(16.dp)
    SwipeToDismissBox(
        state = state,
        modifier = Modifier.fillMaxWidth().nestedScroll(HomeFilterScroll),
        onDismiss = { snooze() },
        backgroundContent = {
            val right = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            Box(Modifier.fillMaxSize().background(LauncherColors.Surface, shape).padding(horizontal = 16.dp),
                contentAlignment = if (right) Alignment.CenterStart else Alignment.CenterEnd) {
                if (state.dismissDirection != SwipeToDismissBoxValue.Settled) {
                    Text("Snooze 1 day", color = LauncherColors.TextSecondary)
                }
            }
        }
    ) {
        Surface(shape = shape, color = LauncherColors.Surface.copy(alpha = 1f), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(start = 14.dp, end = 10.dp, top = 12.dp)) {
                Text(alert.entity.friendlyName, style = MaterialTheme.typography.titleMedium, color = LauncherColors.TextPrimary)
                Text(alert.kind.label, color = LauncherColors.AlertCoral, style = MaterialTheme.typography.bodyMedium)
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = ask) { Text("Ask OpenClaw", color = LauncherColors.HomeEmerald) }
                    TextButton(onClick = snooze) { Text("Snooze 1 day", color = LauncherColors.TextPrimary) }
                }
            }
        }
    }
}

@Composable
internal fun SnoozedAlerts(alerts: List<HomeAlert>, restore: (HomeAlert) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        if (alerts.size > 1) {
            TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "Hide snoozed alerts" else "Snoozed (${alerts.size}) · Manage")
            }
        }
        if (expanded || alerts.size == 1) alerts.forEach { alert ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${alert.entity.friendlyName} · Snoozed", Modifier.weight(1f), color = LauncherColors.TextSecondary)
                TextButton(onClick = { restore(alert) }) { Text("Undo") }
            }
        }
    }
}
