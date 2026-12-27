package com.zeitlinfamily.openclawlauncher.ui

import com.zeitlinfamily.openclawlauncher.data.update.UpdateManifest
import com.zeitlinfamily.openclawlauncher.data.update.UpdateState
import org.junit.Assert.*
import org.junit.Test

class GhostUpdateCardTest {
    @Test fun alwaysShowsAShortBuildAndAnActionUnlessBusy() {
        val manifest = UpdateManifest(1600020149, "16.Dev.(abcdefg)", "https://example.test", notes = "New features")
        assertEquals(149, ghostBuild(manifest.versionCode))
        assertEquals(12345, ghostBuild(12345))
        assertEquals("Install", UpdateState.Available(manifest).label().action)
        assertEquals("New features", UpdateState.Available(manifest).label().notes)
        assertNull(UpdateState.Downloading(manifest, 25).label().action)
        assertNull(UpdateState.Checking.label().action)
        assertEquals("Check again", UpdateState.UpToDate("148").label().action)
        assertEquals("Retry", UpdateState.Error("Unavailable").label().action)
    }
}
