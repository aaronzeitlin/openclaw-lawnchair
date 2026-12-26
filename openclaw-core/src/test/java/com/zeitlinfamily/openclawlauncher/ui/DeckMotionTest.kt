package com.zeitlinfamily.openclawlauncher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckMotionTest {
    @Test fun reversalTakesPriorityOverDistance() {
        assertFalse(DeckMotion.shouldDismiss(0.5f, -800f))
        assertTrue(DeckMotion.shouldDismiss(0.95f, 800f))
        assertFalse(DeckMotion.shouldDismiss(0.8f, 0f))
        assertTrue(DeckMotion.shouldDismiss(0.6f, 0f))
    }

    @Test fun shortDragsAndFlicksSettleSooner() {
        assertEquals(240L, DeckMotion.durationMs(240, 0f, 1f, 0f, 1080f))
        assertEquals(120L, DeckMotion.durationMs(240, 0.75f, 1f, 0f, 1080f))
        assertEquals(80L, DeckMotion.durationMs(240, 0.25f, 0f, -8000f, 1080f))
        assertEquals(0L, DeckMotion.durationMs(0, 1f, 0f, 0f, 1080f))
    }
}
