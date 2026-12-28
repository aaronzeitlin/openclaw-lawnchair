package com.zeitlinfamily.openclawlauncher.ui

import com.zeitlinfamily.openclawlauncher.data.openclaw.HouseholdRoster
import com.zeitlinfamily.openclawlauncher.data.openclaw.MessageRole
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawMessage
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession
import com.zeitlinfamily.openclawlauncher.runtime.resolveChatTarget
import org.junit.Assert.*
import org.junit.Test

class AgentPanelTest {
    private val agents = HouseholdRoster.defaultAgents + listOf("owner-email", "parent").map { HouseholdRoster.enrich(it) }
    private val cron = OpenClawSession("agent:owner:cron:run", agentId = "owner", updatedAtMs = 90)
    private val regular = OpenClawSession("agent:owner:main", agentId = "owner", updatedAtMs = 10)

    @Test fun unreadAndProjectFiltersUseVisibleRowsOnly() {
        val project = regular.copy(hasWorktree = true)
        val civic = regular.copy(key = "agent:civic-sound:main", agentId = "civic-sound", unread = true)
        val hidden = regular.copy(key = "agent:parent:main", agentId = "parent", unread = true, hasWorktree = true)
        val activity = buildAgentPanel(agents, listOf(project, civic, hidden, cron), setOf(project.key)).activity
        fun rows(filter: ActivityFilter) = activity.activityGroups(filter).flatMap { it.second }.map { it.session }
        assertEquals(listOf(project, civic), rows(ActivityFilter.PROJECTS))
        assertEquals(listOf(civic), rows(ActivityFilter.UNREAD))
    }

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
        assertEquals(regular.key, resolveChatTarget("@ghost hello", "household-group", null, agents, sessions)?.sessionKey)
        assertNull(resolveChatTarget("hello", "owner", cron.key, agents, sessions))
        assertNull(resolveChatTarget("@owner-email hello", "owner", regular.key, agents, sessions))
    }

    @Test fun activityPrioritizesLiveAndUnreadWithoutDuplicatingChats() {
        val older = regular.copy(key = "agent:owner:dashboard:a", unread = true, updatedAtMs = 1)
        val live = older.copy(key = "agent:owner:dashboard:b")
        val all = buildAgentPanel(agents, listOf(cron, regular, older, live, older), setOf(live.key)).activity
        val groups = all.activityGroups(ActivityFilter.ALL)
        assertEquals(listOf("Live now", "Unread", "Recent"), groups.map { it.first })
        assertEquals(listOf(live, older, cron, regular), groups.flatMap { it.second }.map { it.session })
        assertEquals(listOf(cron), all.activityGroups(ActivityFilter.BACKGROUND).flatMap { it.second }.map { it.session })
        assertEquals(3, all.activityGroups(ActivityFilter.CHATS).flatMap { it.second }.size)
    }

    @Test fun activitySearchMatchesVisibleFieldsAndKeepsFiltersAndPriority() {
        val chat = regular.copy(topic = "Lake trail", preview = "Meet at noon", label = "Telegram - Group")
        val job = cron.copy(topic = "Lake report")
        val all = buildAgentPanel(agents, listOf(job, chat), setOf(chat.key)).activity
        fun matches(query: String, filter: ActivityFilter = ActivityFilter.ALL) =
            all.activityGroups(filter, query).flatMap { it.second }.map { it.session }
        assertEquals(listOf(chat, job), matches("  "))
        assertEquals(listOf(chat, job), matches("LAKE"))
        assertEquals(listOf(chat), matches(" noon  TELEgram trail "))
        assertEquals(listOf(job), matches("lake", ActivityFilter.BACKGROUND))
        assertEquals(listOf(chat), matches(all.first().agent.displayName, ActivityFilter.CHATS))
        assertTrue(matches("lake airport").isEmpty())
    }

    @Test fun activitySearchDoesNotMatchHiddenProfilesOrTransportIds() {
        val hidden = regular.copy(key = "agent:parent:main", agentId = "parent", topic = "Private topic")
        val dm = regular.copy(label = "telegram:123456789")
        val all = buildAgentPanel(agents, listOf(hidden, dm), emptySet()).activity
        for (query in listOf("Private", "123456789", regular.key)) {
            assertTrue(all.activityGroups(ActivityFilter.ALL, query).isEmpty())
        }
    }

    @Test fun readableLabelsHideTransportAndAutomationIds() {
        val auto = cron.copy(label = "Automation: resident-owner-sterling", topic = "Friday strategy memo")
        assertEquals("Friday strategy memo", auto.forDisplay(emptyList()).topic)
        assertEquals("", auto.copy(topic = "").forDisplay(emptyList()).topic)
        val dm = regular.copy(label = "Telegram - Individual", topic = "Weekend trip", preview = "[Plan](https://example.org)")
        val row = dm.forDisplay(emptyList())
        assertEquals("Telegram direct", row.channelName)
        assertEquals("Weekend trip", row.displayTitle())
        assertEquals("Plan", row.preview)
        assertEquals("", regular.copy(preview = "{\"tool\":{").forDisplay(emptyList()).preview)
        assertNull(regular.copy(label = "telegram:123456789").visibleLabel())
        assertNull(regular.copy(label = regular.key).visibleLabel())
    }

    @Test fun titlesEvolveWithSubjectAndRespectUserLabelsAndNativeNames() {
        fun user(text: String) = OpenClawMessage(text, MessageRole.USER, text)
        val first = listOf(user("Can you review the Civic Sound architecture?"), user("Yes, approved, continue!"))
        val session = regular.copy(topic = "Civic Sound architecture review")
        assertEquals("Review the Civic Sound architecture", regular.forDisplay(first).displayTitle())
        assertEquals(session.topic, session.forDisplay(first + user("Change the architecture plan")).topic)
        val latest = first + user("Now plan the weekend hike") + user("yes") +
            OpenClawMessage("tools", MessageRole.TOOL, "internal") +
            OpenClawMessage("answer", MessageRole.ASSISTANT, "I can look up trail conditions.")
        assertEquals(session.topic, session.forDisplay(latest).topic)
        val evolved = regular.forDisplay(latest)
        assertEquals("Plan the weekend hike", evolved.topic)
        assertEquals(session.key, evolved.key)
        assertEquals("Pinned title", session.copy(label = "Pinned title").forDisplay(latest).topic)
        assertEquals("Civic Sound architecture review", session.topic)
        val web = session.copy(key = "agent:owner:dashboard:abc", label = "Main")
        assertEquals("Main", web.forDisplay(latest).topic)
    }
}
