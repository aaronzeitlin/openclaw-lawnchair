package com.zeitlinfamily.openclawlauncher.ui

import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAgent
import com.zeitlinfamily.openclawlauncher.runtime.Route
import org.junit.Assert.*
import org.junit.Test

class HomeQuickActionsTest {
    @Test fun speechNeedsTheSameSignedInPersonalDestination() {
        val agents = listOf(OpenClawAgent("main", "Main"), OpenClawAgent("owner-email", "Worker"))
        val target = voiceTarget("main", 10, agents, false)
        assertEquals("main" to 10, target)
        assertNotEquals(target, voiceTarget("main", 11, agents, false))
        assertNull(voiceTarget("owner-email", 10, agents, false))
        assertNull(voiceTarget("main", 10, agents, true))
        assertNull(voiceTarget("missing", 10, agents, false))
    }

    @Test fun androidNetworkDetailsNeverImplyAnExitNodeOrProvider() {
        val vpn = Route(wifi = true, cellular = false, vpn = true, validated = true)
        assertEquals("Wi-Fi · VPN · Internet available", vpn.networkDetails())
        assertEquals("Wi-Fi · Internet unverified", vpn.copy(vpn = false, validated = false).networkDetails())
        assertEquals("Mobile data · VPN · Internet available", vpn.copy(wifi = false, cellular = true).networkDetails())
        assertEquals("Waiting for Android to report a network", null.networkDetails())
    }
}
