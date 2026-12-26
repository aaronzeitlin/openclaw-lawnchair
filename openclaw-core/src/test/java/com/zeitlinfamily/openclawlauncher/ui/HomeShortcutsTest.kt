package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeShortcutsTest {
    @Test fun visibleCountCapsAtNinetyNinePlus() {
        assertNull(HomeShortcutLayout.badgeText(0))
        assertEquals("1", HomeShortcutLayout.badgeText(1))
        assertEquals("99", HomeShortcutLayout.badgeText(99))
        assertEquals("99+", HomeShortcutLayout.badgeText(100))
        assertEquals("99+", HomeShortcutLayout.badgeText(Int.MAX_VALUE))
    }

    @Test fun wideBadgesGrowInwardInBothDirections() = with(HomeShortcutLayout) {
        assertEquals(48.dp, targetSize)
        val side = targetSize.value.toInt()
        val bounds = IntSize(side, side)
        // At 130% text, 99+ requires about 35dp with tracking and both 4dp insets.
        for (width in 16..side) {
            val badge = IntSize(width, badgeMaxHeight.value.toInt())
            for (direction in LayoutDirection.entries) {
                val origin = badgeAlignment.align(badge, bounds, direction)
                assertEquals(if (direction == LayoutDirection.Ltr) side - width else 0, origin.x)
                assertEquals(0, origin.y)
            }
        }
    }

    @Test fun countedIconFitsBelowTheBadge() = with(HomeShortcutLayout) {
        val iconTop = (targetSize - iconSize) / 2 + countedIconOffset
        assertTrue(iconTop >= badgeMaxHeight)
        assertTrue(iconTop + iconSize <= targetSize)
    }
}
