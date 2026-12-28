package com.zeitlinfamily.openclawlauncher.ui

import com.zeitlinfamily.openclawlauncher.data.openclaw.BackgroundActivity
import com.zeitlinfamily.openclawlauncher.data.openclaw.HouseholdRoster
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAgent
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession
import com.zeitlinfamily.openclawlauncher.data.openclaw.backgroundActivity
import com.zeitlinfamily.openclawlauncher.data.openclaw.isBackgroundSession
import com.zeitlinfamily.openclawlauncher.data.openclaw.isWorker

internal data class AgentPanel(
    val frequent: List<OpenClawAgent>,
    val specialists: List<OpenClawAgent>,
    val workers: List<OpenClawAgent>,
    val activity: List<SessionUpdate>
) {
    val unreadCount get() = activity.count { it.session.unread }
}

internal data class SessionUpdate(
    val agent: OpenClawAgent,
    val session: OpenClawSession,
    val streaming: Boolean
) {
    val kind = session.backgroundActivity
    val project = session.hasWorktree || agent.id == "civic-sound"
    val description = when (kind) {
        BackgroundActivity.AUTOMATION -> "Automation"
        BackgroundActivity.SUBAGENT -> "Subagent"
        BackgroundActivity.WORKER -> "Background"
        null -> if (session.unread) "Unread chat" else "Chat"
    }
    val source = session.channelName ?: if (kind == null) "Chat" else description
}

private val rosterOrder = HouseholdRoster.defaultAgents.map { it.id }

val OpenClawSession.visibleInActivity: Boolean
    get() = agentId != "parent" && agentId != "hilltop-acres" &&
        !agentId.startsWith("parent-") && !agentId.startsWith("resident-parent-")

internal fun buildAgentPanel(
    agents: List<OpenClawAgent>,
    sessions: List<OpenClawSession>,
    streamingKeys: Set<String>
): AgentPanel {
    val byId = agents.associateBy { it.id }
    // Keep other private profiles out of the owner's combined activity view.
    val activity = sessions.distinctBy { it.key }.mapNotNull { session ->
        val agent = byId[session.agentId] ?: return@mapNotNull null
        if (!session.visibleInActivity) return@mapNotNull null
        val streaming = session.key in streamingKeys
        if (!streaming && !session.unread && session.updatedAtMs <= 0L) return@mapNotNull null
        SessionUpdate(agent, session, streaming)
    }.sortedWith(compareByDescending<SessionUpdate> { it.streaming }.thenByDescending { it.session.updatedAtMs })

    // Promote specialists with recent conversations. Scheduled runs do not count as chats.
    val recent = activity.filterNot { it.session.isBackgroundSession }.map { it.agent.id }.distinct()
    val ordered = byId.values.sortedWith(
        compareBy<OpenClawAgent> { recent.indexOf(it.id).takeIf { index -> index >= 0 } ?: Int.MAX_VALUE }
            .thenBy { rosterOrder.indexOf(it.id).takeIf { index -> index >= 0 } ?: Int.MAX_VALUE }
    )
    val (workers, direct) = ordered.partition { it.isWorker }
    val (frequent, specialists) = direct.partition { it.isPrimary }
    return AgentPanel(frequent, specialists, workers, activity)
}

internal enum class ActivityFilter(val title: String) {
    ALL("All"), UNREAD("Unread"), PROJECTS("Projects"), CHATS("Chats"), BACKGROUND("Runs")
}

private val searchWhitespace = Regex("""\s+""")

internal fun List<SessionUpdate>.activityGroups(
    filter: ActivityFilter,
    query: String = ""
): List<Pair<String, List<SessionUpdate>>> {
    val terms = query.trim().split(searchWhitespace).filter { it.isNotEmpty() }
    val visible = when (filter) {
        ActivityFilter.ALL -> this
        ActivityFilter.UNREAD -> filter { it.session.unread }
        ActivityFilter.PROJECTS -> filter { it.project }
        ActivityFilter.CHATS -> filter { it.kind == null }
        ActivityFilter.BACKGROUND -> filter { it.kind != null }
    }
    // Match only text already shown in the feed, never session IDs or raw labels.
    val matches = if (terms.isEmpty()) visible else visible.filter { update ->
        terms.all { term ->
            update.agent.displayName.contains(term, ignoreCase = true) ||
                update.session.topic.contains(term, ignoreCase = true) ||
                update.session.preview.contains(term, ignoreCase = true) ||
                update.source.contains(term, ignoreCase = true)
        }
    }
    val (live, remaining) = matches.partition { it.streaming }
    val (unread, recent) = remaining.partition { it.session.unread }
    return listOf("Live now" to live, "Unread" to unread, "Recent" to recent).filter { it.second.isNotEmpty() }
}

// A gateway can reuse a session key after a reset. Keep the identity, not its
// position, preview or unread state, when the activity list changes.
internal data class ActivityId(val key: String, val sessionId: String, val agentId: String)

internal val OpenClawSession.activityId get() = ActivityId(key, sessionId, agentId)
internal val SessionUpdate.canMove get() = !streaming && !session.hasWorktree

internal class ActivitySelection(visible: List<SessionUpdate>, requested: Set<ActivityId>) {
    private val rows = visible.filter { it.session.sessionId.isNotBlank() && it.session.activityId in requested }
    val ids = rows.mapTo(mutableSetOf()) { it.session.activityId }
    val unread = rows.map { it.session }.filter { it.unread }
    // Never silently archive a subset when a chat goes live during selection.
    val archivable = if (rows.all { it.canMove }) rows.map { it.session } else emptyList()
}
