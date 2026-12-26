package com.zeitlinfamily.openclawlauncher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckNavigationTest {
    @Test fun nestedBackConsumesOneLevelAtATime() {
        val dispatcher = DeckBackDispatcher()
        var terminal = true
        var prompt = true
        dispatcher.register { terminal.also { terminal = false } }
        dispatcher.register { prompt.also { prompt = false } }

        assertTrue(dispatcher.dispatchBack())
        assertFalse(prompt)
        assertTrue(terminal)
        assertTrue(dispatcher.dispatchBack())
        assertFalse(terminal)
        assertFalse(dispatcher.dispatchBack())
    }

    @Test fun disposedHandlersCannotConsumeBack() {
        val dispatcher = DeckBackDispatcher()
        val unregister = dispatcher.register { true }
        unregister()
        assertFalse(dispatcher.dispatchBack())
    }

    @Test fun backSkipsCurrentAndRemovedConversations() {
        val history = ConversationHistory()
        val first = "owner" to null
        val second = "owner" to "topic"
        val current = "other" to "recent"
        history.push(first)
        history.push(second)
        history.push(second)
        history.push("deleted" to "old")
        history.push(current)

        assertEquals(second, history.pop(current) { it.first != "deleted" })
        assertEquals(first, history.pop(second) { true })
        assertNull(history.pop(first) { true })
    }

    @Test fun backFindsTheSameMessageAfterNewRepliesAndDuringStreaming() {
        val positions = ChatReadingPositions()
        val first = "agent" to "first"
        val second = "agent" to "second"
        val messages = listOf("older", "anchor", "recent", "new")
        positions.save(first, "anchor", 53)
        positions.save(second, "recent", 7)
        assertNull(positions.restore(first, 0, false) { error("not loaded") })
        assertEquals(2 to 53, positions.restore(first, messages.size, false, messages::get))
        assertEquals(3 to 53, positions.restore(first, messages.size, true, messages::get))
        assertEquals(1 to 7, positions.restore(second, messages.size, false, messages::get))
        assertNull(positions.restore("other" to "first", messages.size, false, messages::get))
        assertNull(positions.restore(first, 1, false, messages::get))
        positions.save(first, null, 0)
        assertNull(positions.restore(first, messages.size, false, messages::get))
    }

    @Test fun anchorsAreBoundedAndExcludeTransientRows() {
        val positions = ChatReadingPositions()
        repeat(17) { positions.save("agent" to "chat$it", "text", 4) }
        assertNull(positions.restore("agent" to "chat0", 1, false) { "text" })
        assertEquals(0 to 4, positions.restore("agent" to "chat1", 1, false) { "text" })
        positions.save("agent" to null, "text", 4)
        positions.save("agent" to "chat1", "streaming", 4)
        assertNull(positions.restore("agent" to null, 1, false) { "text" })
        assertNull(positions.restore("agent" to "chat1", 1, false) { "streaming" })
    }
}
