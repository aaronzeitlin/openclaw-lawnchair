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
    val state = rememberSwipeToDismissBoxState()
    val shape = RoundedCornerShape(16.dp)
    SwipeToDismissBox(
        state = state,
        modifier = Modifier.fillMaxWidth().nestedScroll(HomeFilterScroll),
        onDismiss = { snooze() },
        backgroundContent = {
            Box(Modifier.fillMaxSize().background(LauncherColors.Surface, shape), contentAlignment = Alignment.Center) {
                Text("Snooze for 24 hours", color = LauncherColors.TextSecondary)
            }
        }
    ) {
        Surface(shape = shape, color = LauncherColors.Surface, modifier = Modifier.fillMaxWidth()) {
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
