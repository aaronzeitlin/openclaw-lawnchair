package com.zeitlinfamily.openclawlauncher.smartspace

import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaEntity
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeSummary
import com.zeitlinfamily.openclawlauncher.data.update.UpdateManifest
import com.zeitlinfamily.openclawlauncher.data.update.UpdateState
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GlanceCopyTest {
    @Test fun householdKeepsTheMealOnItsOwnLineAndLabelsIndoorTemperature() {
        val climate = HaEntity("climate.main", "heat", "Main", currentTemp = 68.8)
        val home = HomeSummary(lightsOnCount = 6, primaryClimate = climate)
        assertEquals(GlanceCopy("6 lights on", "69° indoors"), home.householdCopy())
        assertEquals(GlanceCopy("6 lights on · 69°", "Pasta night"), home.copy(dinnerSummary = " Pasta\nnight ").householdCopy())
        assertEquals(GlanceCopy("Dinner", "Pasta"), HomeSummary(dinnerSummary = "Pasta").householdCopy())
        assertNull(home.copy(lightsOnCount = 0).householdCopy())
    }

    @Test fun firstAlertAndRemainderFollowTheSameOrderAndDeduplicationAsHome() {
        val lock = HaEntity("lock.back", "unlocked", "Back Door")
        val battery = HaEntity("binary_sensor.low", "on", "Office")
        val home = HomeSummary(unlockedLocks = listOf(lock, lock), lowBatteries = listOf(battery))
        assertEquals(GlanceCopy("Back Door", "Unlocked · 1 more"), home.attentionCopy())
        assertEquals(GlanceCopy("Office", "Low battery"), home.copy(unlockedLocks = emptyList()).attentionCopy())
        assertNull(HomeSummary().attentionCopy())
    }

    @Test fun updatesUseTheSettingsBuildNumberThroughout() {
        val manifest = UpdateManifest(1600020155, "16.Dev.(abc1234)", "https://example.invalid/app.apk")
        assertEquals(GlanceCopy("Build 155", "View update"), UpdateState.Available(manifest).glanceCopy())
        assertEquals(GlanceCopy("Build 155", "Downloading 65%"), UpdateState.Downloading(manifest, 65).glanceCopy())
        assertEquals(GlanceCopy("Build 155", "Ready to install"), UpdateState.ReadyToInstall(manifest, File("unused")).glanceCopy())
        assertNull(UpdateState.UpToDate("16.Dev.(abc1234)").glanceCopy())
    }
}
