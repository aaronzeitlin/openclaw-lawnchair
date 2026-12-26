package com.zeitlinfamily.openclawlauncher.ui

import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaEntity
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeSummary
import com.zeitlinfamily.openclawlauncher.data.openclaw.MessageRole
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawMessage
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckHandoffTest {
    @Test fun onlyCompletedShellFencesAreOfferedForReview() {
        fun shellSnippets(source: String) = chatBlocks(source).filterIsInstance<ChatBlock.Code>()
            .filter { it.canReview }.map { it.text }
        val message = "Intro\n```bash\npwd\n```\n```json\n{}\n```\n```sh\ncd ~\nls\n```\n```sh\npartial"
        assertEquals(listOf("pwd", "cd ~\nls"), shellSnippets(message))
        assertTrue(shellSnippets("```\n" + "x".repeat(4097) + "\n```").isEmpty())
    }

    @Test fun cachedAlertsAreExplicitlyDatedAndQualified() {
        val summary = HomeSummary(openDoors = listOf(HaEntity("cover.garage", "open", "Garage Door 1")))
        val draft = summary.alertDraft(false, "10:15 PM")
        assertTrue(draft.contains("Last known Home Assistant state · 10:15 PM"))
        val session = OpenClawSession("agent:owner:dashboard:test", agentId = "owner")
        fun topic(text: String) = session.forDisplay(listOf(OpenClawMessage("question", MessageRole.USER, text))).topic
        assertEquals("Last known · Open doors: Garage Door 1", topic(draft))
        assertEquals("Open doors: Garage Door 1", topic(summary.alertDraft(true, "10:15 PM")))
    }
}
