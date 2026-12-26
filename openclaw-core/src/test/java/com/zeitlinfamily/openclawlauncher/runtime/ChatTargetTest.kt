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

    @Test fun mismatchedSessionIsNotReused() {
        assertEquals(null, resolve("test", "family"))
        assertEquals(null, resolve("test", "not-in-the-latest-list"))
        assertEquals(null, resolveChatTarget("test", "owner", null, emptyList(), sessions))
    }
}
