package com.zeitlinfamily.openclawlauncher.ui

import com.zeitlinfamily.openclawlauncher.runtime.Route
import com.zeitlinfamily.openclawlauncher.runtime.RouteChanges
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class TerminalHeaderTest {
    @Test fun followsDefaultNetworkWithoutClaimingTheSshRoute() = runTest {
        val routes = RouteChanges<Int>(this, {}) {}
        val wifi = Route(wifi = true, cellular = false, vpn = false, validated = true)
        routes.available(1)
        routes.capabilities(1, wifi)
        assertEquals("Wi-Fi", routes.observedRoute.value?.label)
        routes.capabilities(1, wifi.copy(vpn = true))
        assertEquals("VPN", routes.observedRoute.value?.label)
        routes.available(2)
        assertNull(routes.observedRoute.value)
        routes.capabilities(2, wifi.copy(wifi = false, cellular = true))
        routes.lost(1)
        assertEquals("Mobile", routes.observedRoute.value?.label)
        routes.lost(2)
        assertNull(routes.observedRoute.value)
    }

    @Test fun reviewExplainsWhenHistoryIsUnavailable() {
        assertEquals("Visible screen · up to 50 rows", recentRowsLabel(true))
        assertEquals("Last 50 rows", recentRowsLabel(false))
    }
}
