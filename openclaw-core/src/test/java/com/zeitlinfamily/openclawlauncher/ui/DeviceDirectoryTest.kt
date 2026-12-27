package com.zeitlinfamily.openclawlauncher.ui

import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceDirectoryTest {
    private val lamp = HaEntity("switch.smart_plug_2", "on", "Entry lamp", areaName = "Foyer")
    private val window = HaEntity("binary_sensor.basement", "off", "Basement window", deviceClass = "window")
    private val lock = HaEntity("lock.front", "locked", "Front door lock")
    private val camera = HaEntity("switch.porch_cam", "on", "Front Porch Cam")
    private val offline = camera.copy(entityId = "switch.driveway_cam", state = "unavailable", friendlyName = "Driveway Cam")
    private val helpers = listOf(
        HaEntity("binary_sensor.lock_battery", "off", "Front door lock battery", deviceClass = "battery"),
        HaEntity("switch.lamp_auto_off", "on", "Entry lamp Auto-off enabled"),
        HaEntity("switch.lamp_cloud_connection", "on", "Entry lamp Cloud connection"),
        HaEntity("light.cam_status", "on", "Front Porch Cam LED"),
        HaEntity("switch.porch_motion_detection", "on", "Front Porch Cam Motion detection"),
        HaEntity("binary_sensor.car_service", "off", "Oil change"),
        HaEntity("input_boolean.garage", "on", "Garage open deadline alerted"),
        HaEntity("todo.tasks", "1", "Household tasks"),
        HaEntity("script.house_goodnight", "off", "Goodnight")
    )

    @Test fun defaultShowsPrimaryControlsWithoutLosingDiagnostics() {
        val devices = listOf(lamp, window, lock, camera)
        val all = devices + helpers + offline
        fun rows(scope: DeviceScope) = directoryGroups(all, scope, "").values.flatten().toSet()
        assertEquals(devices.toSet(), rows(DeviceScope.DEVICES))
        assertEquals(helpers.toSet(), rows(DeviceScope.DETAILS))
        assertEquals(setOf(offline), rows(DeviceScope.OFFLINE))
        assertEquals(DeviceScope.OFFLINE, lamp.copy(state = "unknown").directoryScope)
    }

    @Test fun searchIncludesHiddenResultsByRoomIdAndNameInAnyOrder() {
        val all = listOf(lamp, offline, camera) + helpers
        fun search(text: String) = directoryGroups(all, DeviceScope.DEVICES, text).values.flatten()
        assertEquals(listOf(lamp), search("foyer LAMP"))
        assertEquals(listOf(lamp), search("switch.smart_plug_2"))
        assertEquals(listOf(offline), search("driveway"))
        assertEquals(3, search(" CAM   porch ").size)
        assertEquals(listOf(helpers.first()), search("battery front"))
    }

    @Test fun readOnlyAndUnavailableRowsHaveNoCommand() {
        assertNull(offline.directoryAction)
        assertNull(window.directoryAction)
        assertEquals("Unlock", lock.directoryAction)
        assertEquals("Turn off", lamp.directoryAction)
        assertEquals("Run", helpers.last().directoryAction)
    }
}
