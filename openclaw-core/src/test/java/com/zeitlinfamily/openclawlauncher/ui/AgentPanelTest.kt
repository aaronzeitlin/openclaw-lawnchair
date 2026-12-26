package com.zeitlinfamily.openclawlauncher.ui

import com.zeitlinfamily.openclawlauncher.data.openclaw.HouseholdRoster
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession
import com.zeitlinfamily.openclawlauncher.runtime.resolveChatTarget
import org.junit.Assert.*
import org.junit.Test

class AgentPanelTest {
    private val agents = HouseholdRoster.defaultAgents + listOf("owner-email", "parent").map { HouseholdRoster.enrich(it) }
    private val cron = OpenClawSession("agent:owner:cron:run", agentId = "owner", updatedAtMs = 90)
    private val regular = OpenClawSession("agent:owner:main", agentId = "owner", updatedAtMs = 10)

    @Test fun activityShowsDelegatedWorkWithoutPromotingWorkersOrOtherProfiles() {
        val chats = listOf(
            cron, regular,
            OpenClawSession("agent:household-group:main", agentId = "household-group", updatedAtMs = 20),
            OpenClawSession("agent:parent:main", agentId = "parent", unread = true),
            OpenClawSession("agent:owner:subagent:4", agentId = "owner", updatedAtMs = 50)
        )
        val panel = buildAgentPanel(agents, chats, setOf(regular.key))
        assertEquals(listOf("Chat", "Automation", "Subagent", "Chat"), panel.activity.map { it.description })
        assertTrue(panel.workers.any { it.id == "owner-email" })
        assertEquals("household-group", buildAgentPanel(agents, chats, emptySet()).frequent.first().id)
        assertNull(cron.copy(label = cron.key).visibleLabel())
    }

    @Test fun scheduledSessionsAreNeverChatRecipients() {
        val sessions = listOf(cron, regular)
        assertEquals(regular.key, resolveChatTarget("hello", "owner", null, agents, sessions)?.sessionKey)
        assertNull(resolveChatTarget("hello", "owner", cron.key, agents, sessions))
        assertNull(resolveChatTarget("@owner-email hello", "owner", regular.key, agents, sessions))
    }
}
