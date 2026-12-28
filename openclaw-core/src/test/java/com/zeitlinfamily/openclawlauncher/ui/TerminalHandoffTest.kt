package com.zeitlinfamily.openclawlauncher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalHandoffTest {
    @Test fun shortcutWaitsForEchoAcrossRedrawsAndResizes() {
        val latch = TerminalCommandLatch()
        assertTrue(latch.insertOnce())
        assertFalse(latch.insertOnce())
        for (line in listOf("az@nacho-idea:~$ ", "", "  ", "az@nacho-idea:~$")) {
            latch.observe(line)
            assertFalse(latch.insertOnce())
        }
        latch.observe("az@nacho-idea:~$ sudo -v")
        assertTrue(latch.insertOnce())
    }

    @Test fun shortcutsAreLiteralInputAndPrioritizeSudoOnlyOnRemoteShells() {
        val commands = listOf("ssh nacho-idea", "ssh nacho-server", "ssh nacho-think", "ssh nacho-pi", "sudo -v")
        assertEquals(commands, terminalCommands(remote = false))
        assertEquals(listOf("sudo -v", "tmux attach -t desk") + commands.dropLast(1), terminalCommands(remote = true))
        assertTrue(commands.all(::canInsertTerminalLine))
        assertTrue(emptyShellPrompt("az@nacho-idea:~$ "))
        assertFalse(emptyShellPrompt("az@nacho-idea:~$ sudo -v"))
        assertFalse(emptyShellPrompt("[sudo] password for az: "))
    }

    @Test fun renderedTextDiscardsTerminalEscapesAndInvisibleFormatting() {
        val raw = "\u001b]0;title\u0007\u001b[1;32mhello\u001b[0m\u0000\u202e\r\nworld"
        assertEquals("hello\nworld", sanitizeTerminalExcerpt(raw))
        assertEquals("ok", sanitizeTerminalExcerpt("\u009b33mok\u009b0m"))
    }

    @Test fun previewExcludesCredentialsAndPromptReplies() {
        val raw = """
            start
            [sudo] password for user:
            test reply
            export API_KEY='test key'
            Authorization: Bearer sample
            Cookie: sample
            -----BEGIN OPENSSH PRIVATE KEY-----
            sample
            -----END OPENSSH PRIVATE KEY-----
            Enter verification code:
            123456
            done
        """.trimIndent()
        assertEquals("start\ndone", sanitizeTerminalExcerpt(raw))
        assertEquals("", sanitizeTerminalExcerpt("pass\u001b[0mword: test"))
        for (value in listOf("sk-testtesttest", "https://test:sample@example.org", "a".repeat(40))) {
            assertEquals("[redacted]", sanitizeTerminalExcerpt(value))
        }
    }

    @Test fun commandReviewRejectsEmbeddedEnterControlsAndHiddenText() {
        assertTrue(canInsertTerminalLine("echo café"))
        assertTrue(canInsertTerminalLine("x".repeat(1024)))
        assertFalse(canInsertTerminalLine("x".repeat(1025)))
        assertFalse(canInsertTerminalLine("  "))
        for (separator in listOf("\r", "\n", "\r\n", "\u2028", "\u2029", "\u001b", "\t", "\u0085", "\u202e")) {
            assertFalse(canInsertTerminalLine("first${separator}second"))
        }
    }

    @Test fun insertionNeedsAnIdleShellAndNeverAcceptsAnAuthenticationQuestion() {
        assertTrue(emptyShellPrompt("~ $ "))
        assertTrue(emptyShellPrompt("user@host:~$ "))
        assertTrue(emptyShellPrompt("root@host:~# "))
        for (row in listOf("", "Password:", "Enter passphrase # ", "OTP $", "user@host:~$ pending", "~ $ echo #", "Continue?", "Downloading 85%", "Choice # ", "Confirm $")) {
            assertFalse(emptyShellPrompt(row))
        }
    }

    @Test fun reviewExpiresOnReconnectionHostSwitchOrNewOutput() {
        data class Shell(val host: String)
        val initial = Shell("desk")
        val review = TerminalReviewTarget(initial, "desk", 5)
        assertTrue(review.matches(initial, "desk", 5))
        assertFalse(review.matches(initial.copy(), "desk", 5))
        assertFalse(review.matches(initial, "other", 5))
        assertFalse(review.matches(initial, "desk", 6))
    }

    @Test fun verticalDragsAwayFromThePromptStayInHistory() {
        assertFalse(keyboardSwipeAllowed(0, appOwnsScroll = false, fromBottom = false, atPrompt = false))
        assertFalse(keyboardSwipeAllowed(0, appOwnsScroll = true, fromBottom = true, atPrompt = false))
        assertFalse(keyboardSwipeAllowed(-2, appOwnsScroll = false, fromBottom = true, atPrompt = true))
        assertTrue(keyboardSwipeAllowed(0, appOwnsScroll = false, fromBottom = false, atPrompt = true))
        assertTrue(keyboardSwipeAllowed(0, appOwnsScroll = true, fromBottom = true, atPrompt = true))
    }
}
