package com.zeitlinfamily.openclawlauncher.runtime

import com.zeitlinfamily.openclawlauncher.data.openclaw.HouseholdRoster
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatTargetTest {
    private val sessions = listOf(
        OpenClawSession("owner-main", agentId = "owner"),
        OpenClawSession("owner-focus", agentId = "owner"),
        OpenClawSession("family", agentId = "household-group")
    )

    private fun resolve(text: String, key: String = "owner-focus") =
        resolveChatTarget(text, "owner", key, HouseholdRoster.defaultAgents, sessions)

    @Test fun mentionSwitchesToTheRecipientsOwnSession() {
        assertEquals(ChatTarget("household-group", "family", "test"), resolve("@rosie test"))
    }

    @Test fun mentionNeverInheritsTelegramGroup() {
        val group = OpenClawSession("agent:household-group:telegram:group:-1234", agentId = "household-group")
        assertEquals(ChatTarget("household-group", null, "test"),
            resolveChatTarget("@rosie test", "owner", "owner-focus", HouseholdRoster.defaultAgents, listOf(group)))
    }

    @Test fun restoredDraftDoesNotAttachToAThreadOpenedInTheMeantime() {
        assertEquals(ChatTarget("owner", null, "draft"),
            resolveChatTarget("draft", "owner", null, HouseholdRoster.defaultAgents, sessions))
    }

    @Test fun newRecipientNeverInheritsOldSession() {
        assertEquals(ChatTarget("resident-owner-forge", null, "test"), resolve("@moltar test"))
    }

    @Test fun sameResidentKeepsSelectedConversation() {
        assertEquals(ChatTarget("owner", "owner-focus", "test"), resolve("@ghost test"))
        assertEquals(ChatTarget("owner", "owner-focus", "test"), resolve("test"))
    }

    @Test fun resolvedDraftIsBoundToTheSelectedSessionId() {
        val pinned = sessions.map { it.copy(sessionId = "id-" + it.key) }
        fun target(text: String) = resolveChatTarget(text, "owner", "owner-focus", HouseholdRoster.defaultAgents, pinned)
        assertEquals("id-owner-focus", target("draft")?.expectedSessionId)
        assertEquals("id-family", target("@rosie dinner")?.expectedSessionId)
    }

    @Test fun mismatchedSessionIsNotReused() {
        assertEquals(null, resolve("test", "family"))
        assertEquals(null, resolve("test", "not-in-the-latest-list"))
        assertEquals(null, resolveChatTarget("test", "owner", null, emptyList(), sessions))
    }
}
