package com.zeitlinfamily.openclawlauncher.ui

import com.zeitlinfamily.openclawlauncher.data.tmux.TerminalUiBinding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalInputTest {
    @Test fun dictationAndPasteNeverInjectEnterOrTerminalControls() {
        assertEquals("echo café whoami", terminalDraft("echo café\r\nwhoami"))
        assertEquals("one two three ", terminalDraft("one\ntwo\tthree\u001b"))
        assertEquals("hello world", terminalDraft("hello\u2028world"))
        assertEquals("  Aß你🙂  ", terminalDraft("  Aß你🙂  "))
    }

    @Test fun longCommandsRemainEditableWithoutTruncation() {
        val command = "x".repeat(1023) + "🙂 --dry-run"
        assertEquals(command, terminalDraft(command))
    }

    @Test fun keyboardSwipeRequiresClearUpwardIntent() {
        assertTrue(opensKeyboard(8f, -54f, 24f))
        assertFalse(opensKeyboard(1f, -8f, 24f))
        assertFalse(opensKeyboard(-40f, -42f, 24f))
        assertFalse(opensKeyboard(1f, 100f, 24f))
    }

    @Test fun disposingTheOldViewDoesNotSilenceTheNewTerminal() {
        val updates = mutableListOf<String?>()
        val binding = TerminalUiBinding<String> { updates.add(it) }
        val detachOld = binding.attach("old")
        val detachNew = binding.attach("new")
        detachOld()
        assertEquals(listOf("old", "new"), updates)
        detachNew()
        detachNew()
        assertEquals(listOf("old", "new", null), updates)
    }
}
