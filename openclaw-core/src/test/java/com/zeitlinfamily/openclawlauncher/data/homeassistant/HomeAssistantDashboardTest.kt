package com.zeitlinfamily.openclawlauncher.data.homeassistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeAssistantDashboardTest {
    private val connected = HaConnectionState(status = HaConnectionStatus.CONNECTED)
    private val entities = listOf(
        HaEntity("script.house_goodnight", "off", "Goodnight"),
        HaEntity("media_player.smarttv_4k", "playing", "Living room TV"),
        HaEntity("remote.smarttv_4k", "on", "TV remote"),
        HaEntity("switch.living_room_lamp", "off", "Hanging lamp"),
        HaEntity("light.living_room", "on", "Living room"),
        HaEntity("switch.smart_plug_2", "off", "Entry lamp"),
        HaEntity("light.string_lights", "on", "Sun room"),
    ).associateBy { it.entityId }

    @Test
    fun matchesTheHomeDashboardEntities() {
        val dashboard = HomeAssistantDashboard(entities, connected)
        assertTrue(dashboard.canRunGoodnight)
        assertTrue(dashboard.canPowerTv)
        assertEquals("media_player.smarttv_4k", dashboard.tv?.entityId)
        assertEquals("switch.living_room_lamp", dashboard.livingRoomLight?.entityId)
        assertEquals("switch.smart_plug_2", dashboard.entryLamp?.entityId)
        assertEquals("light.string_lights", dashboard.sunRoomLights?.entityId)
        assertTrue(dashboard.canToggleLight(dashboard.livingRoomLight))
    }

    @Test
    fun neverSubstitutesSimilarNamesOrDuplicateIds() {
        val dashboard = HomeAssistantDashboard(
            listOf(
                HaEntity("script.house_goodnight_2", "off", "Goodnight"),
                HaEntity("remote.guest_room", "on", "TV remote"),
                HaEntity("switch.living_room_lamp_2", "on", "Hanging lamp"),
            ).associateBy { it.entityId },
            connected,
        )
        assertFalse(dashboard.canRunGoodnight)
        assertFalse(dashboard.canPowerTv)
        assertNull(dashboard.livingRoomLight)
    }

    @Test
    fun unavailableEntitiesAndRunningScriptsAreDisabled() {
        val unavailable = entities.mapValues { it.value.copy(state = "unavailable") }
        val dashboard = HomeAssistantDashboard(unavailable, connected)
        assertFalse(dashboard.canRunGoodnight)
        assertFalse(dashboard.canToggleLight(dashboard.entryLamp))
        assertFalse(dashboard.canPowerTv)
        val running = entities + (HOUSE_GOODNIGHT to entities.getValue(HOUSE_GOODNIGHT).copy(state = "on"))
        assertFalse(HomeAssistantDashboard(running, connected).canRunGoodnight)
        assertFalse(HomeAssistantDashboard(entities - LIVING_ROOM_TV_REMOTE, connected).canPowerTv)
    }

    @Test
    fun cachedStatesCannotEnableOfflineActions() {
        for (status in HaConnectionStatus.entries.filterNot { it == HaConnectionStatus.CONNECTED }) {
            val dashboard = HomeAssistantDashboard(entities, HaConnectionState(status))
            assertFalse(dashboard.canRunGoodnight)
            assertFalse(dashboard.canPowerTv)
            assertFalse(dashboard.canToggleLight(dashboard.sunRoomLights))
            assertNull(dashboard.camerasUrl("https://example.org"))
        }
    }

    @Test
    fun previewNeverOpensTheConfiguredCameraDashboard() {
        val demo = HomeAssistantDashboard(entities - LIVING_ROOM_TV_REMOTE, connected.copy(isDemoMode = true))
        assertTrue(demo.canPowerTv)
        assertNull(demo.camerasUrl("https://example.org"))
    }

    @Test
    fun buildsTheCamerasViewFromTheConfiguredOriginAlone() {
        val dashboard = HomeAssistantDashboard(entities, connected)
        assertEquals(
            "https://example.org:8123/cameras-live/cameras",
            dashboard.camerasUrl("wss://example.org:8123/api/websocket?access_token=test#fragment"),
        )
        assertEquals(
            "http://example.org/cameras-live/cameras",
            dashboard.camerasUrl("http://example.org/"),
        )
        assertNull(dashboard.camerasUrl("https://user:pass@example.org"))
        assertNull(dashboard.camerasUrl("intent://example.org/"))
        assertNull(dashboard.camerasUrl("invalid address"))
    }

    @Test
    fun lightsIncludeOnlyTheTwoKnownLampSwitchesAndActualLights() {
        val outlet = HaEntity("switch.spare", "on", "Living room lamp")
        val all = entities + (outlet.entityId to outlet)
        assertEquals(
            listOf("switch.living_room_lamp", "light.living_room", "switch.smart_plug_2", "light.string_lights"),
            all.values.filter { it.isDashboardLight }.map { it.entityId }
        )
        val summary = HomeAssistantClient.computeSummary(all)
        assertEquals(2, summary.lightsOnCount)
        assertEquals(4, summary.lightsTotalCount)
        val entry = all.getValue("switch.smart_plug_2").copy(state = "on")
        assertEquals(3, HomeAssistantClient.computeSummary(all + (entry.entityId to entry)).lightsOnCount)
    }

    @Test
    fun missingStatesCannotLookClosedNormalOrClear() {
        for (device in listOf("door", "garage_door", "battery", "motion", "window")) {
            val sensor = HaEntity("binary_sensor.example", "unavailable", "Test", deviceClass = device)
            assertEquals("Unavailable", sensor.displayState)
            for (value in listOf("unknown", "", "other")) {
                assertEquals("Unknown", sensor.copy(state = value).displayState)
            }
        }
        assertEquals("Closed", HaEntity("binary_sensor.front", "off", "Front", deviceClass = "door").displayState)
        assertEquals("Open", HaEntity("binary_sensor.front", "on", "Front", deviceClass = "door").displayState)
    }

    @Test
    fun staleAttributesCannotHideMissingStates() {
        val climate = HaEntity("climate.main", "unknown", "House", targetTemp = 70.0)
        assertFalse(climate.isActive)
        assertEquals("Unknown", climate.displayState)
        val tv = HaEntity("media_player.tv", "unavailable", "TV", mediaTitle = "Last program")
        assertEquals("Unavailable", tv.displayState)
        assertEquals("Off", tv.copy(state = "off").displayState)
        assertEquals("Last program", tv.copy(state = "playing").displayState)
    }

    @Test
    fun thermostatRetainsHalfDegrees() {
        val climate = HaEntity("climate.main", "heat", "Main", currentTemp = 68.5, targetTemp = 70.0)
        assertEquals("68.5° → 70°", climate.displayState)
    }
}
