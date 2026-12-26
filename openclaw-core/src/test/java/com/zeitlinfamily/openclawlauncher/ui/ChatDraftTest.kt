package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.ui.text.TextRange
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatDraftTest {
    @Test fun suggestedCommandIsEditableAtTheEnd() {
        val draft = chatDraft("@rosie plan dinner 🌮")
        assertEquals("@rosie plan dinner 🌮", draft.text)
        assertEquals(TextRange(draft.text.length), draft.selection)
    }

    @Test fun dictationAppendsWithoutChangingTheTypedText() {
        val draft = chatDraft(" tomatoes ", "Add 🥬 and")
        assertEquals("Add 🥬 and tomatoes", draft.text)
        assertEquals(TextRange(draft.text.length), draft.selection)
        assertEquals("one\ntwo", chatDraft("two", "one\n").text)
        assertEquals("typed", chatDraft("   ", "typed").text)
    }
}
