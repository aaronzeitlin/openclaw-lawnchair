package com.zeitlinfamily.openclawlauncher.ui

import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeDeviceRowsTest {
    private val door = HaEntity("binary_sensor.entry", "on", "Front door")
    private val dimmer = HaEntity("light.sun", "on", "Sun room")
    private val lamp = HaEntity("light.desk", "off", "Desk lamp")
    private val tv = HaEntity("media_player.tv", "playing", "TV")
    private val thermostat = HaEntity("climate.main", "heat", "Main", targetTemp = 70.0)
    private val devices = listOf(door, dimmer, lamp, tv, thermostat, door.copy(entityId = "binary_sensor.back"))

    @Test fun controlsAlwaysGetTheirOwnRowWithoutReorderingPins() {
        val rows = homeDeviceRows(devices, pairCompact = true)
        assertEquals(listOf(1, 1, 2, 1, 1), rows.map { it.size })
        assertEquals(devices, rows.flatten())
        assertEquals(listOf(door, dimmer.copy(state = "off")), homeDeviceRows(listOf(door, dimmer.copy(state = "off")), true).single())
    }

    @Test fun narrowLayoutKeepsOneDevicePerRow() {
        assertEquals(devices.map { listOf(it) }, homeDeviceRows(devices, pairCompact = false))
        assertEquals(emptyList<List<HaEntity>>(), homeDeviceRows(emptyList(), true))
    }
}
