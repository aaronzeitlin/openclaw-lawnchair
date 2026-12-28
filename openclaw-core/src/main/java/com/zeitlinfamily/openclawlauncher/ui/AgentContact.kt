package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAgent
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession
import com.zeitlinfamily.openclawlauncher.data.openclaw.PaperSnapshot
import com.zeitlinfamily.openclawlauncher.data.openclaw.paperAgents
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AgentContact(
    agent: OpenClawAgent,
    activity: List<SessionUpdate>,
    paper: PaperSnapshot?,
    onDismiss: () -> Unit,
    canRequest: Boolean,
    onRequest: (String) -> Unit,
    onOpen: (OpenClawSession) -> Unit
) {
    val accent = lerp(Color(agent.accentHex), LauncherColors.TextPrimary, 0.28f)
    val market = agent.id in paperAgents
    val chats = activity.filter { it.kind == null }
    val work = activity.filter { it.kind != null }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = LauncherColors.SolidObsidian,
        contentColor = LauncherColors.TextPrimary
    ) {
        LazyColumn(
            Modifier.fillMaxWidth().navigationBarsPadding(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    AgentPortrait(agent, Modifier.size(92.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(agent.displayName, style = MaterialTheme.typography.headlineSmall)
                    SelectionContainer {
                        Text("@" + agent.shortHandle.removePrefix("@"), color = accent)
                    }
                    agent.email?.let { SelectionContainer { Text(it) } }
                    if (agent.roleSummary.isNotBlank()) {
                        Text(agent.roleSummary, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium,
                            color = LauncherColors.TextSecondary)
                    }
                }
            }
            if (activity.isNotEmpty()) item {
                val unread = activity.count { it.session.unread }
                val live = activity.count { it.streaming }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((label, count) in listOf("Unread" to unread, "Live" to live, "Chats" to chats.size, "Runs" to work.size)) {
                        Surface(Modifier.weight(1f), shape = RoundedCornerShape(14.dp), color = LauncherColors.Surface) {
                            Column(Modifier.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(count.toString(), color = if (count > 0) accent else LauncherColors.TextSecondary,
                                    style = MaterialTheme.typography.titleLarge)
                                Text(label, color = LauncherColors.TextSecondary, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
            if (market) item {
                Surface(shape = RoundedCornerShape(20.dp), color = LauncherColors.Surface, contentColor = LauncherColors.TextPrimary) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Paper portfolio", style = MaterialTheme.typography.titleMedium)
                        if (paper == null) {
                            Text("No report loaded. Open a private chat with a report or request one.", color = LauncherColors.TextSecondary)
                        } else {
                            val dollars = remember { NumberFormat.getCurrencyInstance(Locale.US) }
                            Text("Simulated · FRED close ${paper.through}", color = LauncherColors.TextSecondary)
                            Text("Equity  " + dollars.format(BigDecimal.valueOf(paper.equityCents, 2)), style = MaterialTheme.typography.headlineMedium)
                            Text("Cash  " + dollars.format(BigDecimal.valueOf(paper.cashCents, 2)))
                            Text("Positions", style = MaterialTheme.typography.titleSmall)
                            if (paper.positions.isEmpty()) Text("No open positions")
                            paper.positions.forEach { (symbol, qty) ->
                                val unit = if (qty == 1L) "unit" else "units"
                                Text("$symbol  ·  $qty $unit")
                            }
                            if (paper.activity.isNotEmpty()) Text("Latest activity", style = MaterialTheme.typography.titleSmall)
                            paper.activity.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                        if (canRequest) {
                            TextButton(onClick = { onRequest("Use paper_account to refresh your simulated portfolio. Show the closing date, equity, cash, positions and recent activity.") }) {
                                Text("Draft portfolio request")
                            }
                        }
                    }
                }
            }
            if (activity.isEmpty()) item { Text("No recent activity", color = LauncherColors.TextSecondary) }
            for ((title, rows) in listOf("Recent chats" to chats, "Automations & subagents" to work)) {
                if (rows.isEmpty()) continue
                item { Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)) }
                items(rows.take(5), key = { it.session.key }) { update ->
                    ActivityRow(update) { onOpen(update.session) }
                }
            }
        }
    }
}
