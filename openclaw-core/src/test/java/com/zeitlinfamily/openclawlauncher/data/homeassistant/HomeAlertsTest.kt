package com.zeitlinfamily.openclawlauncher.data.homeassistant

import org.junit.Assert.*
import org.junit.Test

class HomeAlertsTest {
    private val door = HaEntity("binary_sensor.a", "on", "Front", lastChanged = "first")
    private val lock = HaEntity("lock.a", "unlocked", "Front")
    private val battery = HaEntity("binary_sensor.b", "on", "Battery")
    private val home = HomeSummary(lightsOnCount = 4, openDoors = listOf(door), unlockedLocks = listOf(lock), lowBatteries = listOf(battery))
    private val expiry = 1000L + SNOOZE_DAY

    @Test fun oneAlertAtATimeAndUndo() {
        val alerts = home.alerts
        val quiet = mapOf(alerts[0].key to expiry, alerts[2].key to expiry)
        val visible = home.withSnoozes(quiet, 1000)
        assertEquals(listOf(lock), visible.unlockedLocks)
        assertEquals(listOf(alerts[1]), visible.alerts)
        assertEquals(listOf(alerts[0], alerts[2]), visible.snoozed)
        assertEquals(4, visible.lightsOnCount)
        assertEquals(listOf(door), home.withSnoozes(quiet - alerts[0].key, 1001).openDoors)
        assertEquals(listOf(door), alerts.first().summary().openDoors)
        assertTrue(alerts.first().summary().unlockedLocks.isEmpty())
    }

    @Test fun expireOrReopenWithoutAnInterveningSnapshot() {
        val quiet = home.alerts.associate { it.key to expiry }
        assertFalse(home.withSnoozes(quiet, expiry - 1).hasAttentionAlerts)
        assertEquals(home, home.withSnoozes(quiet, expiry))
        val next = door.copy(lastChanged = "next")
        val reopened = home.copy(openDoors = listOf(next)).withSnoozes(quiet, 2000)
        assertEquals(listOf(next), reopened.openDoors)
        assertTrue(reopened.hasAttentionAlerts)
    }

    @Test fun dismissalSurvivesSnoozeExpiryButNeverHidesANewOccurrence() {
        val (front, entry) = home.alerts
        val quiet = mapOf(front.key to DISMISSED, entry.key to expiry)
        val before = home.withSnoozes(quiet, 1000L)
        assertEquals(listOf(front), before.dismissed)
        assertEquals(listOf(entry), before.snoozed)
        assertEquals(1, before.alerts.size)
        val later = home.withSnoozes(quiet, expiry + SNOOZE_DAY)
        assertEquals(listOf(front), later.dismissed)
        assertTrue(later.snoozed.isEmpty())
        assertEquals(2, later.alerts.size)
        val reopened = home.copy(openDoors = listOf(door.copy(lastChanged = "reopened")))
        assertEquals(reopened, reopened.withSnoozes(quiet, expiry))
        assertEquals(home, home.withSnoozes(quiet - front.key, expiry))
    }
}
