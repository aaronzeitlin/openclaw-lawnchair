package app.lawnchair.preferences2

import com.android.launcher3.responsive.CalculatedCellSpec
import com.android.launcher3.responsive.CellSpec
import com.android.launcher3.responsive.ResponsiveSpec.Companion.ResponsiveSpecType
import com.android.launcher3.responsive.ResponsiveSpec.DimensionType
import com.android.launcher3.responsive.SizeSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class LauncherIconSizingTest {
    private val openClaw = LauncherIconSizing("openclaw")
    private val spec = CalculatedCellSpec(
        availableSpace = 200,
        spec = CellSpec(
            maxAvailableSize = 200,
            dimensionType = DimensionType.HEIGHT,
            specType = ResponsiveSpecType.Cell,
            iconSize = SizeSpec(fixedSize = 100f),
            iconTextSize = SizeSpec(fixedSize = 14f),
            iconDrawablePadding = SizeSpec(fixedSize = 8f),
            iconTextMaxLineCount = 1,
            iconTextMaxLineCountMatchesWorkspace = false,
        ),
    )

    @Test
    fun defaultsUseSmallerHomeAndDrawerIconsWithALargerDock() {
        val factor = openClaw.defaultFactor(1f)
        assertEquals(0.8f, factor, 0f)
        assertEquals(90, openClaw.dockSizePx(80, factor))
        assertEquals(spec.copy(iconSize = 80), openClaw.drawerSpec(spec, factor))
    }

    @Test
    fun customHomeAndDrawerSizesRemainIndependent() {
        assertEquals(100, openClaw.dockSizePx(100, 1f))
        assertEquals(70, openClaw.dockSizePx(70, 0.7f))
        assertEquals(spec.copy(iconSize = 110), openClaw.drawerSpec(spec, 1.1f))
    }

    @Test
    fun otherChannelsUseLawnchairDefaultsAndUnmodifiedCellSpecs() {
        val lawnchair = LauncherIconSizing("play")
        assertEquals(1f, lawnchair.defaultFactor(1f), 0f)
        assertEquals(80, lawnchair.dockSizePx(80, 0.8f))
        assertSame(spec, lawnchair.drawerSpec(spec, 0.8f))
    }
}
