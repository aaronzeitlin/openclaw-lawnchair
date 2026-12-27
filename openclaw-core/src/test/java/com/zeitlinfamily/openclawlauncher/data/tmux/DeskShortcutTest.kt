package com.zeitlinfamily.openclawlauncher.data.tmux

import com.zeitlinfamily.openclawlauncher.ui.ShellPrompt
import com.zeitlinfamily.openclawlauncher.ui.ShellReply
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskShortcutTest {
    @Test fun detachIsOnlyAvailableOnALiveManagedDesk() {
        for (target in TerminalTarget.entries) {
            for (status in TerminalConnectionStatus.entries) {
                val state = TerminalConnectionState(status, target = target)
                assertEquals(target == TerminalTarget.DESK && status == TerminalConnectionStatus.CONNECTED, state.canDetachDesk)
                assertFalse(state.copy(isDemoMode = true).canDetachDesk)
                assertFalse(state.copy(hostKeyMismatchHost = "changed").canDetachDesk)
                assertFalse(state.copy(untrustedHostKey = UntrustedSshHostKey("a", "fingerprint")).canDetachDesk)
            }
        }
    }

    @Test fun explicitDeskDoesNotChangeOrdinarySsh() {
        val desk = deskDestination("az", "nacho-idea:2222")!!
        assertTrue(desk.desk)
        assertEquals("ssh az@nacho-idea:2222", desk.command)
        assertFalse(parseSshDestination(desk.command, "someone", "", "")!!.desk)
        assertEquals("tmux new-session -A -s desk", TerminalTarget.DESK.startupCommand)
        assertNull(TerminalTarget.SHELL.startupCommand)
    }

    @Test fun malformedProfilesNeverFallThroughToAnotherHost() {
        for (host in listOf("", ":22", "a:0", "a:65536", "a:b", "a -t", "a\nid", " az@host", "a;id")) {
            assertNull(deskDestination("az", host))
        }
        for (user in listOf("", "az bob", "bob@az", "az\n", "az;ls")) {
            assertNull(deskDestination(user, "nacho-idea"))
        }
    }

    @Test fun repeatGestureReusesLiveAndConnectingSessions() {
        assertEquals(DeskAction.START, deskAction(null))
        for (status in listOf(TerminalConnectionStatus.CONNECTING, TerminalConnectionStatus.CONNECTED)) {
            val state = TerminalConnectionState(status, target = TerminalTarget.DESK)
            assertEquals(DeskAction.RESUME, deskAction(state))
            assertEquals(DeskAction.KEEP_SHELL, deskAction(state.copy(target = TerminalTarget.SHELL)))
        }
    }

    @Test fun preserveHostQuestionsAndChangesEvenAfterAnError() {
        val failed = TerminalConnectionState(TerminalConnectionStatus.ERROR, target = TerminalTarget.DESK)
        val unknown = UntrustedSshHostKey("a", "fingerprint")
        assertEquals(DeskAction.VERIFY_HOST, deskAction(failed.copy(untrustedHostKey = unknown)))
        assertEquals(DeskAction.VERIFY_HOST, deskAction(failed.copy(hostKeyMismatchHost = "a")))
        assertEquals(DeskAction.START, deskAction(failed))
        assertEquals(DeskAction.START, deskAction(failed.copy(status = TerminalConnectionStatus.DISCONNECTED)))
    }

    @Test fun deskRecoveryNeverTypesIntoAnExistingLocalLine() {
        assertEquals(ShellReply.RETRY, ShellPrompt.DESK.parse("r"))
        assertEquals(ShellReply.CANCEL, ShellPrompt.DESK.parse(""))
        assertNull(ShellPrompt.DESK.parse("edit"))
        assertEquals(ShellReply.EDIT, ShellPrompt.RECOVER.parse("e"))
    }
}
