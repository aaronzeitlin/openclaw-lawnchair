package com.zeitlinfamily.openclawlauncher.data.tmux

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalKeyEncoderTest {
    @Test
    fun encodesNavigationWithAndWithoutModifiers() {
        assertArrayEquals("\u001B[H".toByteArray(), TerminalKeyEncoder.encode(TerminalExtraKey.HOME))
        assertArrayEquals("\u001B[F".toByteArray(), TerminalKeyEncoder.encode(TerminalExtraKey.END))
        assertArrayEquals("\u001B[5~".toByteArray(), TerminalKeyEncoder.encode(TerminalExtraKey.PAGE_UP))
        assertArrayEquals("\u001B[6~".toByteArray(), TerminalKeyEncoder.encode(TerminalExtraKey.PAGE_DOWN))
        assertArrayEquals("\u001B[5;5~".toByteArray(), TerminalKeyEncoder.encode(TerminalExtraKey.PAGE_UP, ctrlActive = true))
        assertArrayEquals("\u001B[1;3F".toByteArray(), TerminalKeyEncoder.encode(TerminalExtraKey.END, altActive = true))
    }


    @Test
    fun modifierKeysReturnNull() {
        assertNull(TerminalKeyEncoder.encode(TerminalExtraKey.CTRL))
        assertNull(TerminalKeyEncoder.encode(TerminalExtraKey.ALT))
    }

    @Test
    fun encodesStandardExtraKeys() {
        assertArrayEquals("\u001B".toByteArray(), TerminalKeyEncoder.encode(TerminalExtraKey.ESC))
        assertArrayEquals("\t".toByteArray(), TerminalKeyEncoder.encode(TerminalExtraKey.TAB))
        assertArrayEquals("\u001B[A".toByteArray(), TerminalKeyEncoder.encode(TerminalExtraKey.UP))
        assertArrayEquals("\u001B[B".toByteArray(), TerminalKeyEncoder.encode(TerminalExtraKey.DOWN))
        assertArrayEquals("\u001B[C".toByteArray(), TerminalKeyEncoder.encode(TerminalExtraKey.RIGHT))
        assertArrayEquals("\u001B[D".toByteArray(), TerminalKeyEncoder.encode(TerminalExtraKey.LEFT))
        assertArrayEquals("/".toByteArray(), TerminalKeyEncoder.encode(TerminalExtraKey.SLASH))
        assertArrayEquals("-".toByteArray(), TerminalKeyEncoder.encode(TerminalExtraKey.DASH))
        assertArrayEquals("|".toByteArray(), TerminalKeyEncoder.encode(TerminalExtraKey.PIPE))
    }

    @Test
    fun encodesCtrlAndAltModifiers() {
        assertArrayEquals("\u001B[1;5A".toByteArray(), TerminalKeyEncoder.encode(TerminalExtraKey.UP, ctrlActive = true))
        assertArrayEquals("\u001B[1;3C".toByteArray(), TerminalKeyEncoder.encode(TerminalExtraKey.RIGHT, altActive = true))
        assertArrayEquals("\u001B[1;7B".toByteArray(), TerminalKeyEncoder.encode(TerminalExtraKey.DOWN, ctrlActive = true, altActive = true))
        assertArrayEquals("\u001B\t".toByteArray(), TerminalKeyEncoder.encode(TerminalExtraKey.TAB, altActive = true))
        assertArrayEquals("\u001F".toByteArray(), TerminalKeyEncoder.encode(TerminalExtraKey.SLASH, ctrlActive = true))
        assertArrayEquals("\u001B|".toByteArray(), TerminalKeyEncoder.encode(TerminalExtraKey.PIPE, altActive = true))
    }

    @Test
    fun parsesTerminalTargetAndHostPort() {
        assertEquals(TerminalTarget.PHONE, TerminalTarget.fromIdOrTarget("phone:0"))
        assertEquals(TerminalTarget.DESK, TerminalTarget.fromIdOrTarget("desk"))
        assertEquals(TerminalTarget.SERVER, TerminalTarget.fromIdOrTarget("nacho-server"))
        assertEquals(TerminalTarget.PHONE, TerminalTarget.fromIdOrTarget("unknown"))

        assertEquals("nacho-idea" to 22, TmuxQuickTargets.parseHostAndPort("nacho-idea"))
        assertEquals("100.64.0.2" to 2222, TmuxQuickTargets.parseHostAndPort("100.64.0.2:2222"))
    }
    @Test
    fun resolvesOnlyAnExplicitlyConfiguredShortcutWithoutAPort() {
        assertEquals("100.76.0.20:2222", resolveSshShortcut("DESK", "desk", "100.76.0.20:2222"))
        assertEquals("desk:2200", resolveSshShortcut("desk:2200", "desk", "100.76.0.20"))
        assertEquals("other", resolveSshShortcut("other", "desk", "100.76.0.20"))
        assertEquals("desk", resolveSshShortcut("desk", "", "100.76.0.20"))
    }

    @Test
    fun acceptsOnlyValidExplicitPorts() {
        assertEquals(true, isValidSshCommandHost("desk:65535"))
        assertEquals(false, isValidSshCommandHost("desk:0"))
        assertEquals(false, isValidSshCommandHost("desk:65536"))
    }

    @Test
    fun shellSshRequestResolvesOnlyOneValidatedDestination() {
        assertEquals(
            SshDestination("ssh az@desk", "100.76.0.20", "az"),
            parseSshDestination("ssh az@desk", "default", "desk", "100.76.0.20")
        )
        assertEquals(null, parseSshDestination("ssh az@desk other", "az", "desk", "100.76.0.20"))
        assertEquals(null, parseSshDestination("ssh az@desk;exit", "az", "desk", "100.76.0.20"))
        assertEquals(null, parseSshDestination("ssh az@desk", "az", "desk", "100.76.0.20:0"))
    }

}
