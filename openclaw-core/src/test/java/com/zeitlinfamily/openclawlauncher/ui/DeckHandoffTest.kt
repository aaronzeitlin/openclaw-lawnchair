package com.zeitlinfamily.openclawlauncher.ui

import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaEntity
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckHandoffTest {
    @Test fun onlyCompletedShellFencesAreOfferedForReview() {
        val message = "Intro\n```bash\npwd\n```\n```json\n{}\n```\n```sh\ncd ~\nls\n```\n```sh\npartial"
        assertEquals(listOf("pwd", "cd ~\nls"), shellSnippets(message))
        assertTrue(shellSnippets("```\n" + "x".repeat(4097) + "\n```").isEmpty())
    }

    @Test fun cachedAlertsAreExplicitlyDatedAndQualified() {
        val summary = HomeSummary(openDoors = listOf(HaEntity("cover.garage", "open", "Garage Door 1")))
        val draft = summary.alertDraft(false, "10:15 PM")
        assertTrue(draft.contains("Last known Home Assistant state · 10:15 PM"))
        assertTrue(draft.contains("Open doors: Garage Door 1"))
    }
}
