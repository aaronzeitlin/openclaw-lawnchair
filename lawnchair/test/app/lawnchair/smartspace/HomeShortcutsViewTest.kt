package app.lawnchair.smartspace

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeShortcutsViewTest {
    @Test
    fun briefingPreservesSpaceForTheDateAndAlerts() {
        assertEquals(3, homeShortcutCount(335f, HomeShortcutPlacement.BESIDE))
        assertEquals(4, homeShortcutCount(336f, HomeShortcutPlacement.BESIDE))
        assertEquals(4, homeShortcutCount(288f, HomeShortcutPlacement.BELOW))
    }

    @Test
    fun compactPhoneKeepsAllThreeTargetsBesideCards() {
        assertEquals(HomeShortcutPlacement.BESIDE, homeShortcutPlacement(303f, 63f, 1.3f))
        assertEquals(HomeShortcutPlacement.BESIDE, homeShortcutPlacement(343f, 80f, 1f))
        assertEquals(HomeShortcutPlacement.BESIDE, homeShortcutPlacement(288f, 48f, 1f))
    }

    @Test
    fun tallRowGivesCardsFullWidthUnlessLargeTextNeedsMoreHeight() {
        assertEquals(HomeShortcutPlacement.BELOW, homeShortcutPlacement(395f, 102f, 1f))
        assertEquals(HomeShortcutPlacement.BELOW, homeShortcutPlacement(360f, 96f, 1.1f))
        assertEquals(HomeShortcutPlacement.BESIDE, homeShortcutPlacement(395f, 102f, 1.3f))
    }

    @Test
    fun neverSqueezesTargetsOrCrowdsOutCards() {
        assertEquals(HomeShortcutPlacement.HIDDEN, homeShortcutPlacement(287f, 80f, 1f))
        assertEquals(HomeShortcutPlacement.HIDDEN, homeShortcutPlacement(375f, 47f, 1f))
    }
}
