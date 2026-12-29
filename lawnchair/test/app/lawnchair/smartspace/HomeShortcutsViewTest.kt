package app.lawnchair.smartspace

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeShortcutsViewTest {
    @Test
    fun cardsRemainLegibleOverTheBrightestWallpaper() {
        val background = homeCardSurface.compositeOver(Color.White)
        val text = homeCardContent.compositeOver(background)
        val inactiveDot = homeCardContent.copy(alpha = 0.5f).compositeOver(background)
        assertTrue((text.luminance() + 0.05f) / (background.luminance() + 0.05f) >= 4.5f)
        assertTrue((inactiveDot.luminance() + 0.05f) / (background.luminance() + 0.05f) >= 3f)
    }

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
