package app.lawnchair.preferences2

import com.android.launcher3.responsive.CalculatedCellSpec
import kotlin.math.roundToInt

class LauncherIconSizing(channel: String) {
    private val isOpenClaw = channel == "openclaw"

    fun defaultFactor(resourceFactor: Float): Float = if (isOpenClaw) HOME_FACTOR else resourceFactor

    // The workspace size already includes Home's slider value and device-specific fit adjustments.
    // Keep custom sizes shared with the dock, as they were before the new default.
    fun dockSizePx(workspaceSizePx: Int, homeFactor: Float): Int = if (isOpenClaw && homeFactor == HOME_FACTOR) {
        (workspaceSizePx * (DOCK_FACTOR / HOME_FACTOR)).roundToInt()
    } else {
        workspaceSizePx
    }

    // Responsive layouts read raw cell specs instead of the scaled InvariantDeviceProfile.
    fun drawerSpec(spec: CalculatedCellSpec, drawerFactor: Float): CalculatedCellSpec = if (isOpenClaw) {
        spec.copy(iconSize = (spec.iconSize * drawerFactor).roundToInt().coerceAtLeast(1))
    } else {
        spec
    }

    private companion object {
        const val HOME_FACTOR = 0.8f
        const val DOCK_FACTOR = 0.9f
    }
}
