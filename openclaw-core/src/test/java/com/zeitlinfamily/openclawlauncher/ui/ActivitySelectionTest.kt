package com.zeitlinfamily.openclawlauncher.ui

import com.zeitlinfamily.openclawlauncher.data.openclaw.HouseholdRoster
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivitySelectionTest {
    private val agent = HouseholdRoster.enrich("owner")
    private val first = OpenClawSession("a", "one", agent.id, unread = true)
    private val second = first.copy(key = "b", sessionId = "two", unread = false)
    private val other = first.copy(key = "c", sessionId = "three")
    private val selected = setOf(first.activityId, second.activityId)
    private fun update(row: OpenClawSession) = SessionUpdate(agent, row, false)

    @Test fun mixedReadStateAndReorderingOnlyTargetChosenChats() {
        val rows = listOf(other, second, first).map(::update)
        val batch = ActivitySelection(rows, selected)
        assertEquals(selected, batch.ids)
        assertEquals(listOf(first), batch.unread)
        assertEquals(listOf(second, first), batch.archivable)
        val seen = ActivitySelection(listOf(update(first.copy(unread = false))), selected)
        assertTrue(seen.unread.isEmpty())
        assertEquals(setOf(first.activityId), seen.ids)
    }

    @Test fun filteredRemovedAndReplacedChatsCannotBeTargeted() {
        val missing = second.copy(sessionId = "")
        val rows = listOf(first.copy(sessionId = "new"), second.copy(agentId = "other"), other, missing)
        val batch = ActivitySelection(rows.map(::update), selected + missing.activityId)
        assertTrue(batch.ids.isEmpty())
        assertTrue(batch.unread.isEmpty())
        assertTrue(batch.archivable.isEmpty())
    }

    @Test fun archiveIsUnavailableIfAnySelectedChatIsProtected() {
        for (protected in listOf(update(second).copy(streaming = true), update(second.copy(hasWorktree = true)))) {
            val batch = ActivitySelection(listOf(update(first), protected), selected)
            assertEquals(listOf(first), batch.unread)
            assertTrue(batch.archivable.isEmpty())
        }
    }
}
