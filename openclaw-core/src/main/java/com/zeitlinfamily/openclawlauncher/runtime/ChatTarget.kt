package com.zeitlinfamily.openclawlauncher.runtime

import com.zeitlinfamily.openclawlauncher.data.openclaw.HouseholdRoster
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAgent
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession

internal data class ChatTarget(val agentId: String, val sessionKey: String?, val prompt: String)

internal fun resolveChatTarget(
    text: String,
    selectedAgentId: String,
    activeSessionKey: String?,
    agents: List<OpenClawAgent>,
    sessions: List<OpenClawSession>
): ChatTarget {
    val handle = text.substringBefore(' ')
    val mentioned = if (handle.startsWith('@') && handle.length > 1 && handle != text) {
        HouseholdRoster.matchByHandleOrId(handle.drop(1), agents)
    } else null
    val agentId = mentioned?.id ?: selectedAgentId
    val session = if (agentId == selectedAgentId) {
        activeSessionKey?.takeIf { key -> sessions.any { it.key == key && it.agentId == agentId } }
    } else null
    return ChatTarget(
        agentId,
        session ?: sessions.firstOrNull { it.agentId == agentId }?.key,
        if (mentioned == null) text else text.substringAfter(' ').trim()
    )
}
