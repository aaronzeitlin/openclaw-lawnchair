package app.lawnchair.utility

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeUtilityRegistryTest {

    private val bothInstalled = setOf(
        NativeUtilityRegistry.BITWARDEN.packageName,
        NativeUtilityRegistry.MICROSOFT_AUTHENTICATOR.packageName,
    )

    private val allDefaultInstalled = NativeUtilityRegistry.defaultUtilities
        .map { it.packageName }
        .toSet()

    @Test
    fun matchUtilitiesForQuery_matchesBitwardenKeywords() {
        for (query in listOf("bw", "vault", "passkey", "bitwarden", "PASSWORD")) {
            val matches = NativeUtilityRegistry.matchUtilitiesForQuery(query, bothInstalled)
            assertTrue(
                "Expected Bitwarden match for '$query'",
                matches.any { it.id == NativeUtilityRegistry.BITWARDEN.id },
            )
        }
    }

    @Test
    fun matchUtilitiesForQuery_matchesMicrosoftAuthenticatorKeywords() {
        for (query in listOf("otp", "msauth", "authenticator", "2fa", "mfa", "approve")) {
            val matches = NativeUtilityRegistry.matchUtilitiesForQuery(query, bothInstalled)
            assertTrue(
                "Expected Microsoft Authenticator match for '$query'",
                matches.any { it.id == NativeUtilityRegistry.MICROSOFT_AUTHENTICATOR.id },
            )
        }
    }

    @Test
    fun matchUtilitiesForQuery_filtersUninstalledPackages() {
        val onlyBitwarden = setOf(NativeUtilityRegistry.BITWARDEN.packageName)
        val matches = NativeUtilityRegistry.matchUtilitiesForQuery("authenticator", onlyBitwarden)
        assertTrue(matches.isEmpty())

        val bwMatches = NativeUtilityRegistry.matchUtilitiesForQuery("otp", onlyBitwarden)
        assertEquals(listOf(NativeUtilityRegistry.BITWARDEN), bwMatches)
    }

    @Test
    fun matchUtilitiesForQuery_ignoresShortQueries() {
        assertTrue(NativeUtilityRegistry.matchUtilitiesForQuery("", bothInstalled).isEmpty())
        assertTrue(NativeUtilityRegistry.matchUtilitiesForQuery(" ", bothInstalled).isEmpty())
        assertTrue(NativeUtilityRegistry.matchUtilitiesForQuery("b", bothInstalled).isEmpty())
    }

    @Test
    fun matchNotificationUtility_returnsDescriptorOnlyForActionableRegisteredNotifications() {
        assertEquals(
            NativeUtilityRegistry.BITWARDEN,
            NativeUtilityRegistry.matchNotificationUtility(
                packageName = NativeUtilityRegistry.BITWARDEN.packageName,
                isOngoing = false,
                isGroupSummary = false,
            ),
        )
        assertEquals(
            NativeUtilityRegistry.MICROSOFT_AUTHENTICATOR,
            NativeUtilityRegistry.matchNotificationUtility(
                packageName = NativeUtilityRegistry.MICROSOFT_AUTHENTICATOR.packageName,
                isOngoing = false,
                isGroupSummary = false,
            ),
        )
    }

    @Test
    fun matchNotificationUtility_excludesOngoingGroupSummaryAndUnregistered() {
        assertNull(
            NativeUtilityRegistry.matchNotificationUtility(
                packageName = NativeUtilityRegistry.MICROSOFT_AUTHENTICATOR.packageName,
                isOngoing = true,
                isGroupSummary = false,
            ),
        )
        assertNull(
            NativeUtilityRegistry.matchNotificationUtility(
                packageName = NativeUtilityRegistry.BITWARDEN.packageName,
                isOngoing = false,
                isGroupSummary = true,
            ),
        )
        assertNull(
            NativeUtilityRegistry.matchNotificationUtility(
                packageName = "com.example.unregistered",
                isOngoing = false,
                isGroupSummary = false,
            ),
        )
    }

    @Test
    fun matchNotificationUtility_respectsSurfaceNotificationsFlag() {
        val nonAlertUtility = NativeUtilityApp(
            id = "custom_dev_tool",
            packageName = "com.example.devtool",
            displayName = "Dev Tool",
            quickAccessLabel = "Dev",
            category = UtilityCategory.DEVELOPER,
            searchKeywords = setOf("dev"),
            surfaceNotificationsInSmartspace = false,
        )
        assertNull(
            NativeUtilityRegistry.matchNotificationUtility(
                packageName = nonAlertUtility.packageName,
                isOngoing = false,
                isGroupSummary = false,
                utilities = listOf(nonAlertUtility),
            ),
        )
    }

    @Test
    fun filterQuickAccessUtilities_preservesRegistryOrderAndInstalledFilter() {
        assertEquals(
            listOf(NativeUtilityRegistry.BITWARDEN, NativeUtilityRegistry.MICROSOFT_AUTHENTICATOR),
            NativeUtilityRegistry.filterQuickAccessUtilities(bothInstalled),
        )
        assertEquals(
            listOf(NativeUtilityRegistry.MICROSOFT_AUTHENTICATOR),
            NativeUtilityRegistry.filterQuickAccessUtilities(
                setOf(NativeUtilityRegistry.MICROSOFT_AUTHENTICATOR.packageName),
            ),
        )
        assertTrue(NativeUtilityRegistry.filterQuickAccessUtilities(emptySet()).isEmpty())
    }

    @Test
    fun matchUtilitiesForQuery_matchesTailscaleKeywords() {
        for (query in listOf("tailscale", "vpn", "tailnet", "mesh", "exit node", "VPN")) {
            val matches = NativeUtilityRegistry.matchUtilitiesForQuery(query, allDefaultInstalled)
            assertTrue(
                "Expected Tailscale match for '$query'",
                matches.any { it.id == NativeUtilityRegistry.TAILSCALE.id },
            )
        }
    }

    @Test
    fun matchUtilitiesForQuery_matchesTermuxKeywords() {
        for (query in listOf("termux", "terminal", "shell", "ssh", "bash", "cli", "SSH")) {
            val matches = NativeUtilityRegistry.matchUtilitiesForQuery(query, allDefaultInstalled)
            assertTrue(
                "Expected Termux match for '$query'",
                matches.any { it.id == NativeUtilityRegistry.TERMUX.id },
            )
        }
    }

    @Test
    fun matchUtilitiesForQuery_matchesHomeAssistantKeywords() {
        for (query in listOf("home assistant", "hass", "companion", "smart home", "HASS")) {
            val matches = NativeUtilityRegistry.matchUtilitiesForQuery(query, allDefaultInstalled)
            assertTrue(
                "Expected Home Assistant match for '$query'",
                matches.any { it.id == NativeUtilityRegistry.HOME_ASSISTANT.id },
            )
        }
    }

    @Test
    fun defaultUtilities_registersTailscaleTermuxAndHomeAssistantWithExpectedMetadata() {
        assertEquals("com.tailscale.ipn", NativeUtilityRegistry.TAILSCALE.packageName)
        assertEquals(UtilityCategory.SYSTEM, NativeUtilityRegistry.TAILSCALE.category)
        assertEquals("Tailscale", NativeUtilityRegistry.TAILSCALE.quickAccessLabel)

        assertEquals("com.termux", NativeUtilityRegistry.TERMUX.packageName)
        assertEquals(UtilityCategory.DEVELOPER, NativeUtilityRegistry.TERMUX.category)
        assertEquals("Termux", NativeUtilityRegistry.TERMUX.quickAccessLabel)

        assertEquals("io.homeassistant.companion.android", NativeUtilityRegistry.HOME_ASSISTANT.packageName)
        assertEquals(UtilityCategory.SYSTEM, NativeUtilityRegistry.HOME_ASSISTANT.category)
        assertEquals("HA App", NativeUtilityRegistry.HOME_ASSISTANT.quickAccessLabel)
    }

    @Test
    fun matchNotificationUtility_neverSurfacesTailscaleTermuxOrHomeAssistantInSmartspace() {
        val nonSmartspaceUtilities = listOf(
            NativeUtilityRegistry.TAILSCALE,
            NativeUtilityRegistry.TERMUX,
            NativeUtilityRegistry.HOME_ASSISTANT,
        )
        for (utility in nonSmartspaceUtilities) {
            assertEquals(false, utility.surfaceNotificationsInSmartspace)
            assertNull(
                "Expected ${utility.displayName} notifications not to surface in Smartspace",
                NativeUtilityRegistry.matchNotificationUtility(
                    packageName = utility.packageName,
                    isOngoing = false,
                    isGroupSummary = false,
                ),
            )
        }
    }

    @Test
    fun filterQuickAccessUtilities_excludesDisabledQuickAccessIds() {
        val filtered = NativeUtilityRegistry.filterQuickAccessUtilities(
            installedPackages = allDefaultInstalled,
            disabledQuickAccessIds = setOf(
                NativeUtilityRegistry.TAILSCALE.id,
                NativeUtilityRegistry.HOME_ASSISTANT.id,
                "nonexistent_id",
            ),
        )
        assertEquals(
            listOf(
                NativeUtilityRegistry.BITWARDEN,
                NativeUtilityRegistry.MICROSOFT_AUTHENTICATOR,
                NativeUtilityRegistry.TERMUX,
            ),
            filtered,
        )

        val allDisabled = NativeUtilityRegistry.filterQuickAccessUtilities(
            installedPackages = allDefaultInstalled,
            disabledQuickAccessIds = NativeUtilityRegistry.defaultUtilities.map { it.id }.toSet(),
        )
        assertTrue(allDisabled.isEmpty())
    }
}
