package com.zeitlinfamily.openclawlauncher.runtime

import com.zeitlinfamily.openclawlauncher.data.openclaw.HouseholdRoster
import com.zeitlinfamily.openclawlauncher.data.openclaw.isBackgroundSession
import com.zeitlinfamily.openclawlauncher.data.openclaw.isWorker
import com.zeitlinfamily.openclawlauncher.data.openclaw.isHouseholdTelegram
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAgent
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession

internal data class ChatTarget(
    val agentId: String,
    val sessionKey: String?,
    val prompt: String,
    val expectedSessionId: String? = null,
    val file: com.zeitlinfamily.openclawlauncher.data.openclaw.SharedFile? = null,
    val track: Boolean = false,
    val parentId: String? = null
)

internal fun resolveChatTarget(
    text: String,
    selectedAgentId: String,
    activeSessionKey: String?,
    agents: List<OpenClawAgent>,
    sessions: List<OpenClawSession>
): ChatTarget? {
    val handle = text.substringBefore(' ')
    val mentioned = if (handle.startsWith('@') && handle.length > 1 && handle != text) {
        HouseholdRoster.matchByHandleOrId(handle.drop(1), agents)
    } else null
    val agentId = mentioned?.id ?: selectedAgentId
    if (agents.none { it.id == agentId && !it.isWorker }) return null
    // A blank conversation is a fresh draft, even after Back or a web list update.
    val session = if (agentId == selectedAgentId) {
        if (activeSessionKey != null && sessions.none {
                it.key == activeSessionKey && it.agentId == agentId && !it.isBackgroundSession
            }
        ) return null
        activeSessionKey
    } else {
        sessions.firstOrNull { it.agentId == agentId && !it.isBackgroundSession && !it.key.isHouseholdTelegram }?.key
    }
    val expectedId = sessions.firstOrNull { it.key == session && it.agentId == agentId }?.sessionId?.ifBlank { null }
    return ChatTarget(agentId, session, if (mentioned == null) text else text.substringAfter(' ').trim(), expectedId)
}
