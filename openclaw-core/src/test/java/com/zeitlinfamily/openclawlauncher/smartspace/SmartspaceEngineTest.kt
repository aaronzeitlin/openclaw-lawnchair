package com.zeitlinfamily.openclawlauncher.smartspace

import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaEntity
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeSummary
import com.zeitlinfamily.openclawlauncher.data.update.UpdateManifest
import com.zeitlinfamily.openclawlauncher.data.update.UpdateState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartspaceEngineTest {

    @Test
    fun prioritizesSecurityAlertsOverRoutineGlance() {
        val engine = SmartspaceEngine()
        val ui = engine.evaluate(
            SmartspaceContext(
                dateLabel = "Fri, Dec 25",
                homeSummary = HomeSummary(
                    lightsOnCount = 3,
                    openDoors = listOf(HaEntity("binary_sensor.back_door", "on", "Back Door")),
                    primaryClimate = HaEntity("climate.main", "heat", "Main", currentTemp = 69.0)
                ),
                updateState = UpdateState.Available(UpdateManifest(9, "0.9.0", "https://example.com/app.apk"))
            )
        )

        assertEquals("Fri, Dec 25  ·  69°", ui.headline)
        assertTrue(ui.primaryTarget.isAlert)
        assertEquals("Open: Back Door", ui.primaryTarget.title)
        assertNotNull(ui.badgeTarget)
        assertTrue(ui.badgeTarget!!.title.contains("v0.9.0"))
    }

    @Test
    fun fallsBackToLightsAndDinnerWhenHouseSecure() {
        val engine = SmartspaceEngine()
        val ui = engine.evaluate(
            SmartspaceContext(
                dateLabel = "Fri, Dec 25",
                homeSummary = HomeSummary(
                    lightsOnCount = 2,
                    dinnerSummary = "Tacos"
                ),
                updateState = UpdateState.Idle
            )
        )

        assertFalse(ui.primaryTarget.isAlert)
        assertEquals("2 lights on · Tacos", ui.primaryTarget.title)
    }
}
