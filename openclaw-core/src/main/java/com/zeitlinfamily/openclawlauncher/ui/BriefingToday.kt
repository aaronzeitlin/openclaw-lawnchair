package com.zeitlinfamily.openclawlauncher.ui

import android.content.ContentUris
import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.homeassistant.*
import com.zeitlinfamily.openclawlauncher.data.openclaw.GatewayConnectionStatus
import com.zeitlinfamily.openclawlauncher.person.openFavoriteIntent
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors

internal fun briefingWeather(entities: Map<String, HaEntity>): String? {
    val known = entities.values.filter { it.domain == "weather" && it.hasKnownState }
    val weather = known.firstOrNull { it.entityId == "weather.home" }
        ?: known.firstOrNull { it.entityId == "weather.forecast_home" } ?: known.singleOrNull() ?: return null
    val conditions = weather.state.replace('-', ' ').replace("partlycloudy", "partly cloudy")
        .replaceFirstChar { it.uppercase() }
    return listOfNotNull(weather.weatherReading, conditions).joinToString(" · ")
}

internal fun briefingLists(entities: Map<String, HaEntity>): String? {
    fun count(vararg ids: String) = ids.firstNotNullOfOrNull { entities[it]?.state?.toIntOrNull()?.takeIf { n -> n > 0 } }
    return listOfNotNull(
        count("todo.groceries", "todo.shopping_list")?.let { if (it == 1) "1 grocery item" else "$it grocery items" },
        count("todo.household_tasks", "todo.tasks")?.let { if (it == 1) "1 task" else "$it tasks" },
        count("todo.chores", "todo.chore_list")?.let { if (it == 1) "1 chore" else "$it chores" }
    ).joinToString(" · ").ifBlank { null }
}

// Household information lives only in the open sheet, never in the saved news edition.
@Composable
internal fun BriefingToday(runtime: OpenClawRuntime, handoff: DeckHandoff, close: () -> Unit) {
    val context = LocalContext.current
    val ha by runtime.haConnection.collectAsState()
    val entities by runtime.haEntities.collectAsState()
    val summary by runtime.haSummary.collectAsState()
    val gateway by runtime.openClawConnection.collectAsState()
    val agents by runtime.agents.collectAsState()
    val sessions by runtime.sessions.collectAsState()
    val approvals by runtime.pendingApprovals.collectAsState()
    val panel = remember(agents, sessions) { buildAgentPanel(agents, sessions, emptySet()) }
    val home = entities.takeIf { ha.status == HaConnectionStatus.CONNECTED }.orEmpty()
    val live = gateway.status == GatewayConnectionStatus.CONNECTED && !gateway.syncingSessions
    val event = listOf("calendar.family", "calendar.household").firstNotNullOfOrNull {
        home[it]?.takeIf { e -> e.hasKnownState }?.familyEvent?.takeIf(String::isNotBlank)
    }
    val weather = briefingWeather(home)
    val project = panel.activity.firstOrNull { it.project }
    fun activity(filter: ActivityFilter) { close(); handoff.showActivity(filter) }
    fun openHome(filter: HaFilterCategory) { close(); handoff.openHomeCard(filter) }

    Surface(shape = RoundedCornerShape(20.dp), color = LauncherColors.Surface, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
            if (ha.isDemoMode || gateway.isDemoMode) {
                Text("Preview", style = MaterialTheme.typography.labelMedium, color = LauncherColors.WarmAmber)
            }
            TodayRow(Icons.Rounded.Today, event ?: "Today’s calendar", weather) {
                val time = ContentUris.withAppendedId(CalendarContract.CONTENT_URI.buildUpon().appendPath("time").build(),
                    System.currentTimeMillis())
                context.openFavoriteIntent(Intent(Intent.ACTION_VIEW, time), "No calendar available")
            }
            if (home.isNotEmpty()) {
                val alerts = summary.alerts
                alerts.firstOrNull()?.let { alert ->
                    val more = if (alerts.size > 1) "  +${alerts.size - 1}" else ""
                    TodayRow(Icons.Rounded.Notifications, "${alert.entity.friendlyName} · ${alert.kind.label}$more",
                        accent = LauncherColors.AlertCoral) { openHome(HaFilterCategory.SECURITY) }
                }
                briefingLists(home)?.let { counts ->
                    TodayRow(Icons.Rounded.Checklist, counts) { openHome(HaFilterCategory.LISTS) }
                }
                summary.dinnerSummary?.takeIf(String::isNotBlank)?.let { meal ->
                    TodayRow(Icons.Rounded.Restaurant, "Tonight · $meal") { openHome(HaFilterCategory.FAVORITES) }
                }
            }
            if (live) {
                if (approvals.isNotEmpty() || panel.unreadCount > 0) {
                    val review = approvals.isNotEmpty()
                    val label = listOfNotNull(
                        if (review) "${approvals.size} awaiting approval" else null,
                        if (panel.unreadCount > 0) "${panel.unreadCount} unread" else null
                    ).joinToString(" · ")
                    TodayRow(Icons.Rounded.Forum, label, accent = LauncherColors.OpenClawCyan) {
                        activity(if (review) ActivityFilter.ALL else ActivityFilter.UNREAD)
                    }
                }
                if (project != null) {
                    val title = project.session.forDisplay(emptyList()).topic
                    TodayRow(Icons.Rounded.Work, project.agent.displayName,
                        title.takeIf(String::isNotBlank) ?: "Project activity", LauncherColors.OpenClawCyan) {
                        activity(ActivityFilter.PROJECTS)
                    }
                }
            }
        }
    }
}

@Composable
private fun TodayRow(icon: ImageVector, title: String, detail: String? = null,
    accent: androidx.compose.ui.graphics.Color = LauncherColors.HomeEmerald, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick)
        .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, Modifier.size(20.dp), tint = accent)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = LauncherColors.TextPrimary,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = LauncherColors.TextSecondary,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), tint = LauncherColors.TextSecondary)
    }
}
