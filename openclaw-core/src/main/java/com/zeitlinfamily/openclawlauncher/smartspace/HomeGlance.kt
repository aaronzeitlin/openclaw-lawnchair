package com.zeitlinfamily.openclawlauncher.smartspace

import com.zeitlinfamily.openclawlauncher.data.openclaw.MessageRole
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawMessage
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession
import com.zeitlinfamily.openclawlauncher.data.openclaw.isBackgroundSession
import com.zeitlinfamily.openclawlauncher.data.openclaw.isDashboardChat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** A live card may survive a chat reset. Never follow a reused key into another thread. */
data class GlanceConversation(val key: String, val sessionId: String, val agentId: String) {
    fun sessionIn(sessions: List<OpenClawSession>) = sessions.singleOrNull {
        sessionId.isNotBlank() && it.key == key && it.sessionId == sessionId && it.agentId == agentId
    }
}

/** Only routing metadata goes to Smartspace. A final can acquire its permanent ID on history reload. */
data class GlanceResult(
    val key: String,
    private val sessionId: String,
    private val rowId: String,
    private val provisionalTimestamp: Long?,
    internal val requested: Boolean = false,
) {
    fun sessionIn(sessions: List<OpenClawSession>) =
        sessions.firstOrNull { it.key == key && it.sessionId == sessionId }

    internal fun matches(row: OpenClawMessage) =
        row.role == MessageRole.ASSISTANT && !row.isStreaming &&
            (row.id == rowId || provisionalTimestamp == row.timestampMs)
}

class HomeGlance {
    private val pending = MutableStateFlow<List<GlanceResult>>(emptyList())
    val results = pending.asStateFlow()

    // Called for successful live finals only. History, aborts, tools and stale unread bits
    // never generate notifications. Keep only the latest result per authorized conversation.
    internal fun completed(session: OpenClawSession, row: OpenClawMessage) {
        if (!session.isBackgroundSession && !session.isDashboardChat) return
        if (row.role != MessageRole.ASSISTANT || row.isStreaming || row.text.isBlank()) return
        val result = GlanceResult(session.key, session.sessionId, row.id, row.timestampMs.takeIf { row.messageId == null })
        pending.update { current ->
            (listOf(result) + current.filterNot { it.key == session.key }).take(40)
        }
    }

    fun request(result: GlanceResult, sessions: List<OpenClawSession>): OpenClawSession? {
        val session = result.sessionIn(sessions) ?: return null
        pending.update { current ->
            if (result !in current) current else current.map { it.copy(requested = it == result) }
        }
        return session.takeIf { result.copy(requested = true) in pending.value }
    }

    internal fun markRead(result: GlanceResult) {
        pending.update { it - result }
    }

    internal fun clear() {
        pending.value = emptyList()
    }
}
