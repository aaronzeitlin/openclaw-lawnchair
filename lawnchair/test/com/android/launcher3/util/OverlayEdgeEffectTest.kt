package com.android.launcher3.util

import android.view.MotionEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class OverlayEdgeEffectTest {
    @Test fun cancellationReachesTheOverlay() {
        assertEquals(MotionEvent.ACTION_CANCEL, OverlayEdgeEffect.releaseAction(MotionEvent.ACTION_CANCEL))
    }

    @Test fun fingerLiftAndSyntheticReleaseSettleNormally() {
        assertEquals(MotionEvent.ACTION_UP, OverlayEdgeEffect.releaseAction(MotionEvent.ACTION_UP))
        assertEquals(MotionEvent.ACTION_UP, OverlayEdgeEffect.releaseAction(MotionEvent.ACTION_MOVE))
    }
}
