package com.zeitlinfamily.openclawlauncher.ui

import com.zeitlinfamily.openclawlauncher.data.tmux.TerminalUiBinding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalInputTest {
    @Test fun wheelBurstsStayBoundedAndReverseWithoutReplayingOldSteps() {
        val wheel = WheelQueue()
        wheel.offer(-18)
        assertEquals(listOf(-1, -1, -1, -1, 0), List(5) { wheel.next() })
        wheel.offer(3)
        assertEquals(1, wheel.next())
        wheel.offer(-2)
        assertEquals(-1, wheel.next())
        wheel.clear()
        assertEquals(false, wheel.pending)
        assertEquals(0, wheel.next())
    }

    @Test fun trustAndDisconnectRequireAnExplicitAnswer() {
        for (prompt in listOf(ShellPrompt.TRUST, ShellPrompt.DISCONNECT)) {
            for (input in listOf("", "y", "r", "e", "yes\n", " yes", "yes;exit")) {
                assertNull(prompt.parse(input))
            }
            assertEquals(ShellReply.CONFIRM, prompt.parse("yes"))
            assertEquals(ShellReply.CANCEL, prompt.parse("no"))
        }
    }

    @Test fun recoveryNeverConfirmsTrustOrRunsACommand() {
        assertEquals(ShellReply.CANCEL, ShellPrompt.RECOVER.parse(""))
        assertEquals(ShellReply.EDIT, ShellPrompt.RECOVER.parse("edit"))
        assertEquals(ShellReply.EDIT, ShellPrompt.RECOVER.parse("e"))
        assertEquals(ShellReply.RETRY, ShellPrompt.RECOVER.parse("r"))
        assertEquals(ShellReply.RETRY, ShellPrompt.RECOVER.parse("retry"))
        assertNull(ShellPrompt.RECOVER.parse("yes"))
        assertNull(ShellPrompt.RECOVER.parse("ssh host"))
        assertNull(ShellPrompt.RESTART.parse("retry"))
        assertEquals(ShellReply.CONFIRM, ShellPrompt.RESTART.parse(""))
    }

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

    @Test fun shortWheelDragsRegisterWithoutJitterOrAcceleratingLongDrags() {
        for (direction in listOf(-1, 1)) {
            val wheel = ScrollSteps(125, roundFirstStep = true)
            assertEquals(0, wheel.move(60f * direction))
            assertEquals(direction, wheel.move(12f * direction))
            assertEquals(0, wheel.move(-14f * direction))
            assertEquals(0, wheel.move(14f * direction))
            assertEquals(direction, wheel.move(125f * direction))
            assertEquals(-direction, wheel.move(-142f * direction))
            assertEquals(6 * direction, ScrollSteps(125, roundFirstStep = true).move(800f * direction))
            assertEquals(6 * direction, ScrollSteps(125, roundFirstStep = true).let { steps ->
                List(80) { steps.move(10f * direction) }.sum()
            })
        }
        // No premature history rows or synthetic arrow keys.
        assertEquals(0, ScrollSteps(25).move(24f))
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
