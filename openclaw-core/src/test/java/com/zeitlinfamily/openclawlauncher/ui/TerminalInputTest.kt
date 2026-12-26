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

    @Test fun tmuxPrefixOnlyModifiesFirstCharacterOfAnImeCommit() {
        val modifiers = TerminalModifiers()
        modifiers.ctrl = true
        val keys = "ax".map { if (modifiers.takeCtrl()) it.code - 96 else it.code }
        assertEquals(listOf(1, 120), keys)
        assertFalse(modifiers.ctrl)
        modifiers.alt = true
        assertFalse(modifiers.takeCtrl())
        assertTrue(modifiers.takeAlt())
        assertFalse(modifiers.takeAlt())
    }

    @Test fun wheelTravelIsIndependentOfTouchSampling() {
        val wheel = ScrollSteps(125)
        assertEquals(-6, List(80) { wheel.move(-10f) }.sum())
        assertEquals(-6, ScrollSteps(125).move(-800f))
        assertEquals(0, wheel.move(50f))
        assertEquals(1, wheel.move(125f))
        assertEquals(32, ScrollSteps(25).move(800f))
    }

    @Test fun keyboardSwipeRequiresClearUpwardIntent() {
        assertTrue(opensKeyboard(8f, -54f, 24f))
        assertFalse(opensKeyboard(1f, -8f, 24f))
        assertFalse(opensKeyboard(-40f, -42f, 24f))
        assertFalse(opensKeyboard(1f, 100f, 24f))
    }

    @Test fun remoteScrollingKeepsTheMainSurfaceAndHistory() {
        assertFalse(keyboardSwipeAllowed(0, appOwnsScroll = true, fromBottom = false))
        assertTrue(keyboardSwipeAllowed(0, appOwnsScroll = true, fromBottom = true))
        assertFalse(keyboardSwipeAllowed(-8, appOwnsScroll = false, fromBottom = true))
        assertTrue(keyboardSwipeAllowed(0, appOwnsScroll = false, fromBottom = false))
    }

    @Test fun incomingOutputPreservesScrollbackUntilTheOldestLineExpires() {
        assertEquals(-13, scrollbackAnchor(-10, 3, 80))
        assertEquals(-80, scrollbackAnchor(-78, 15, 80))
        assertEquals(0, scrollbackAnchor(0, 3, 80))
        assertEquals(0, scrollbackAnchor(-3, 0, 0))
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
