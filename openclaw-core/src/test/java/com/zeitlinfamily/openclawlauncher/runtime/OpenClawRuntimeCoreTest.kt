package com.zeitlinfamily.openclawlauncher.runtime

import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaEntity
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeSummary
import com.zeitlinfamily.openclawlauncher.data.openclaw.HouseholdRoster
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAuthManager
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAuthMode
import com.zeitlinfamily.openclawlauncher.data.tmux.TmuxWindow
import com.zeitlinfamily.openclawlauncher.data.update.AppUpdateManager
import com.zeitlinfamily.openclawlauncher.data.update.UpdateManifest
import com.zeitlinfamily.openclawlauncher.data.update.UpdateState
import com.zeitlinfamily.openclawlauncher.model.LauncherAppRef
import com.zeitlinfamily.openclawlauncher.search.SearchEngine
import com.zeitlinfamily.openclawlauncher.search.SearchIndex
import com.zeitlinfamily.openclawlauncher.search.SearchResult
import com.zeitlinfamily.openclawlauncher.smartspace.SmartspaceContext
import com.zeitlinfamily.openclawlauncher.smartspace.SmartspaceEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenClawRuntimeCoreTest {

    @Test
    fun openClawConfigPreservesV015DefaultsAndKeys() {
        val defaults = OpenClawConfig()
        assertEquals("wss://claw.zeitlinfamily.com", defaults.openClawUrl)
        assertEquals(OpenClawAuthMode.OIDC_BEARER, defaults.openClawAuthMode)
        assertEquals(OpenClawAuthManager.DEFAULT_ISSUER_URL, defaults.openClawOidcIssuer)
        assertEquals("owner", defaults.defaultAgentId)
        assertEquals("https://home.zeitlinfamily.com", defaults.homeAssistantUrl)
        assertEquals("nacho-idea", defaults.sshHost)
        assertEquals("az", defaults.sshUser)
        assertEquals(AppUpdateManager.DEFAULT_UPDATE_URL, defaults.updateFeedUrl)
        assertTrue(defaults.demoMode)
        assertEquals(6, defaults.pinnedEntityIds.size)

        // Verify preference & secret key names match v0.15.0 for in-place upgrade compatibility
        assertEquals("openclaw_url", OpenClawConfigRepository.Keys.OPENCLAW_URL.name)
        assertEquals("openclaw_auth_mode", OpenClawConfigRepository.Keys.OPENCLAW_AUTH_MODE.name)
        assertEquals("openclaw_credential", OpenClawConfigRepository.SecretKeys.OPENCLAW_CREDENTIAL)
        assertEquals("openclaw_refresh_token", OpenClawConfigRepository.SecretKeys.OPENCLAW_REFRESH)
        assertEquals("ha_token", OpenClawConfigRepository.SecretKeys.HA_TOKEN)
        assertEquals("ha_refresh_token", OpenClawConfigRepository.SecretKeys.HA_REFRESH)
        assertEquals("ssh_password", OpenClawConfigRepository.SecretKeys.SSH_PASSWORD)
        assertEquals("ssh_private_key", OpenClawConfigRepository.SecretKeys.SSH_PRIVATE_KEY)
        assertEquals("pinned_entities_ordered", OpenClawConfigRepository.Keys.PINNED_ENTITIES_ORDERED.name)
    }

    @Test
    fun pinnedEntitySerializationAndTogglingRespectsOrderAndLimit() {
        val serialized = OpenClawConfigRepository.serializePinnedEntities(
            listOf(" light.living_room ", "lock.front_door", "light.living_room", "")
        )
        assertEquals("light.living_room,lock.front_door", serialized)

        val deserialized = OpenClawConfigRepository.deserializePinnedEntities(serialized)
        assertEquals(listOf("light.living_room", "lock.front_door"), deserialized)

        val added = OpenClawConfigRepository.togglePinnedEntityInList(deserialized, "light.kitchen")
        assertEquals(listOf("light.living_room", "lock.front_door", "light.kitchen"), added)

        val removed = OpenClawConfigRepository.togglePinnedEntityInList(added, "lock.front_door")
        assertEquals(listOf("light.living_room", "light.kitchen"), removed)

        val atLimit = (1..OpenClawConfigRepository.MAX_PINNED_ENTITIES).map { "light.l$it" }
        val unchanged = OpenClawConfigRepository.togglePinnedEntityInList(atLimit, "light.extra")
        assertEquals(atLimit, unchanged)
    }

    @Test
    fun openClawDeckTabDefinesAllThreeSurfaces() {
        assertEquals(
            listOf(OpenClawDeckTab.OPENCLAW, OpenClawDeckTab.HOME_ASSISTANT, OpenClawDeckTab.TMUX),
            OpenClawDeckTab.entries
        )
        assertEquals("OpenClaw", OpenClawDeckTab.OPENCLAW.label)
        assertEquals("Home", OpenClawDeckTab.HOME_ASSISTANT.label)
        assertEquals("Terminal", OpenClawDeckTab.TMUX.label)
    }

    @Test
    fun smartspaceAndSearchEnginesIntegrateWithRuntimeModels() {
        val smartspace = SmartspaceEngine().evaluate(
            SmartspaceContext(
                dateLabel = "Fri, Dec 25",
                homeSummary = HomeSummary(
                    lightsOnCount = 1,
                    unlockedLocks = listOf(HaEntity("lock.front_door", "unlocked", "Front Door")),
                    primaryClimate = HaEntity("climate.main", "heat", "Main", currentTemp = 71.0)
                ),
                updateState = UpdateState.Available(UpdateManifest(16, "0.16.0", "https://example.com/app.apk"))
            )
        )
        assertEquals("Fri, Dec 25  ·  71°", smartspace.headline)
        assertTrue(smartspace.primaryTarget.isAlert)
        assertEquals("Unlocked: Front Door", smartspace.primaryTarget.title)
        assertNotNull(smartspace.badgeTarget)
        assertTrue(smartspace.badgeTarget!!.title.contains("v0.16.0"))

        val results = SearchEngine().search(
            rawQuery = "term",
            index = SearchIndex(
                apps = listOf(LauncherAppRef("Termux", "com.termux")),
                entities = listOf(HaEntity("light.living_room", "on", "Living Room")),
                agents = HouseholdRoster.defaultAgents,
                tmuxWindows = listOf(TmuxWindow("desk", 0, "terminal", "%0", command = "zsh"))
            )
        )
        assertFalse(results.isEmpty())
        assertTrue(results.first() is SearchResult.App)
        assertEquals("Termux", results.first().label)
    }
}
