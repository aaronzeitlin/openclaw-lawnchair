package com.zeitlinfamily.openclawlauncher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckReleaseTest {
    // Raw velocities as PagedView reports them: positive means the finger moves right.
    private val right = 1_000f
    private val left = -1_000f

    @Test fun leadingDeckOpensWithTheFlingThatPullsItIn() {
        // -1 sits before page one: finger right opens it in LTR, finger left opens it in RTL.
        assertTrue(DeckRelease.leadingDeckOpenVelocity(right, rtl = false) > 0f)
        assertTrue(DeckRelease.leadingDeckOpenVelocity(left, rtl = false) < 0f)
        assertTrue(DeckRelease.leadingDeckOpenVelocity(left, rtl = true) > 0f)
        assertTrue(DeckRelease.leadingDeckOpenVelocity(right, rtl = true) < 0f)
    }

    @Test fun trailingDeckOpensWithTheFlingThatPullsItIn() {
        // +1 sits after the last page: finger left opens it in LTR, finger right opens it in RTL.
        assertTrue(DeckRelease.trailingDeckOpenVelocity(left, rtl = false) > 0f)
        assertTrue(DeckRelease.trailingDeckOpenVelocity(right, rtl = false) < 0f)
        assertTrue(DeckRelease.trailingDeckOpenVelocity(right, rtl = true) > 0f)
        assertTrue(DeckRelease.trailingDeckOpenVelocity(left, rtl = true) < 0f)
    }

    @Test fun flingsKeepTheirMagnitudeWhenMapped() {
        assertEquals(750f, DeckRelease.leadingDeckOpenVelocity(750f, rtl = false), 0f)
        assertEquals(750f, DeckRelease.leadingDeckOpenVelocity(-750f, rtl = true), 0f)
        assertEquals(750f, DeckRelease.trailingDeckOpenVelocity(-750f, rtl = false), 0f)
        assertEquals(750f, DeckRelease.trailingDeckOpenVelocity(750f, rtl = true), 0f)
    }

    @Test fun slowReleaseFollowsProgress() {
        assertTrue(DeckRelease.shouldOpen(0.30f, 0f))
        assertTrue(DeckRelease.shouldOpen(0.95f, 0f))
        assertFalse(DeckRelease.shouldOpen(0.29f, 0f))
        assertFalse(DeckRelease.shouldOpen(0f, 0f))
    }

    @Test fun thresholdSpeedIsStillASlowRelease() {
        assertTrue(DeckRelease.shouldOpen(0.5f, 400f))
        assertTrue(DeckRelease.shouldOpen(0.5f, -400f))
        assertFalse(DeckRelease.shouldOpen(0.1f, 400f))
    }

    @Test fun fastFlingBeatsProgressInEitherDirection() {
        assertTrue(DeckRelease.shouldOpen(0.05f, 401f))
        assertFalse(DeckRelease.shouldOpen(0.95f, -401f))
    }

    @Test fun cancelNeverOpensWhateverTheProgressOrVelocity() {
        assertFalse(DeckRelease.shouldOpen(0.31f, 0f, canceled = true))
        assertFalse(DeckRelease.shouldOpen(1f, 0f, canceled = true))
        assertFalse(DeckRelease.shouldOpen(0.9f, 5_000f, canceled = true))
        assertFalse(DeckRelease.shouldOpen(0f, 5_000f, canceled = true))
    }

    @Test fun ordinaryReleaseThroughEachSideInBothLayouts() {
        // A real fling that pulls the deck in opens it even at small progress.
        assertTrue(DeckRelease.shouldOpen(0.1f, DeckRelease.leadingDeckOpenVelocity(right, rtl = false)))
        assertTrue(DeckRelease.shouldOpen(0.1f, DeckRelease.leadingDeckOpenVelocity(left, rtl = true)))
        assertTrue(DeckRelease.shouldOpen(0.1f, DeckRelease.trailingDeckOpenVelocity(left, rtl = false)))
        assertTrue(DeckRelease.shouldOpen(0.1f, DeckRelease.trailingDeckOpenVelocity(right, rtl = true)))
        // A real fling back toward the workspace closes it even at large progress.
        assertFalse(DeckRelease.shouldOpen(0.9f, DeckRelease.leadingDeckOpenVelocity(left, rtl = false)))
        assertFalse(DeckRelease.shouldOpen(0.9f, DeckRelease.leadingDeckOpenVelocity(right, rtl = true)))
        assertFalse(DeckRelease.shouldOpen(0.9f, DeckRelease.trailingDeckOpenVelocity(right, rtl = false)))
        assertFalse(DeckRelease.shouldOpen(0.9f, DeckRelease.trailingDeckOpenVelocity(left, rtl = true)))
    }
}
