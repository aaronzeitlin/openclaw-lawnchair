package com.zeitlinfamily.openclawlauncher.runtime

import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaEntity
import com.zeitlinfamily.openclawlauncher.search.HomeAssistantEntitySearchProvider
import com.zeitlinfamily.openclawlauncher.search.SearchIndex
import org.junit.Assert.*
import org.junit.Test

class ConfigTargetTest {
    @Test fun onlyRelevantIdentityChangesInvalidateCredentials() {
        val current = OpenClawConfig()
        assertFalse(OpenClawConfigPatch(lastSshCommand = "ssh example").changesGateway(current))
        assertTrue(OpenClawConfigPatch(openClawOidcIssuer = "https://example.invalid").changesGateway(current))
        assertTrue(OpenClawConfigPatch(openClawUrl = "wss://example.invalid").changesGateway(current))
        assertTrue(OpenClawConfigPatch(openClawOidcClientId = "other-client").changesGateway(current))
        assertFalse(OpenClawConfigPatch(homeAssistantUrl = current.homeAssistantUrl).changesHome(current))
        assertTrue(OpenClawConfigPatch(homeAssistantUrl = "https://example.invalid").changesHome(current))
    }

    @Test fun searchCannotBypassGoodnightConfirmation() {
        val index = SearchIndex(entities = listOf(HaEntity("script.house_goodnight", "off", "Goodnight")))
        assertTrue(HomeAssistantEntitySearchProvider().search("Goodnight", index).isEmpty())
    }
}
