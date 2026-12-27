package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaTodoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeTodoDraftsTest {
    private val groceries = "todo.groceries"
    private val errands = "todo.errands"
    private val drafts = HomeTodoDrafts()
    private val milk = TextFieldValue("Oat milk", TextRange(8))

    @Test fun eachListRetainsItsOwnTextAndCursorUntilSubmitted() {
        drafts[groceries] = milk
        drafts[errands] = TextFieldValue("Library")
        assertEquals(milk, drafts[groceries])
        drafts.submit(errands, online = true) { id, text, complete ->
            assertEquals(errands, id)
            assertEquals("Library", text)
            complete(true)
        }
        assertEquals("", drafts[errands].text)
        assertEquals(milk, drafts[groceries])
    }

    @Test fun offlineAndBlankDraftsAreNeverSubmitted() {
        drafts[groceries] = milk
        drafts.submit(groceries, online = false) { _, _, _ -> error("Offline submission") }
        assertEquals(milk, drafts[groceries])
        drafts[groceries] = TextFieldValue("  ")
        drafts.submit(groceries, online = true) { _, _, _ -> error("Blank submission") }
        assertFalse(drafts.canSubmit(groceries, online = true))
    }

    @Test fun failedAddCanBeRetriedAndRepeatedSubmitIsIgnoredWhilePending() {
        drafts[groceries] = milk
        lateinit var finish: (Boolean) -> Unit
        drafts.submit(groceries, online = true) { _, _, result -> finish = result }
        drafts.submit(groceries, online = true) { _, _, _ -> error("Duplicate submission") }
        finish(false)
        assertEquals(milk, drafts[groceries])
        assertTrue(drafts.canSubmit(groceries, online = true))
    }

    @Test fun delayedSuccessKeepsNewEditsAndDoesNotBlockOtherLists() {
        drafts[groceries] = milk
        drafts[errands] = TextFieldValue("Library")
        lateinit var finish: (Boolean) -> Unit
        drafts.submit(groceries, online = true) { _, _, result -> finish = result }
        assertTrue(drafts.canSubmit(errands, online = true))
        drafts[groceries] = TextFieldValue("Bread")
        finish(true)
        assertEquals("Bread", drafts[groceries].text)
        assertTrue(drafts.canSubmit(groceries, online = true))
    }
    @Test fun completedItemStaysInPlaceForUndoEvenWhenHomeAssistantReordersIt() {
        val first = HaTodoItem("first", "Milk", "needs_action")
        val second = first.copy(uid = "second")
        val checked = first.copy(status = "completed")
        val other = second.copy(status = "completed")
        val remaining = mutableListOf(second)
        val recent = RecentCheck(first, 0)
        assertEquals(null, recent.insertForUndo(remaining, listOf(other)))
        assertEquals(checked, recent.insertForUndo(remaining, listOf(other, checked)))
        assertEquals(listOf(checked, second), remaining)
    }
}
