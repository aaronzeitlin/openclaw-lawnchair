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
}
