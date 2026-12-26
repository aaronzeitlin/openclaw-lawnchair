package app.lawnchair.smartspace

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import app.lawnchair.launcher
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.util.repeatOnAttached
import com.android.launcher3.BuildConfig
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import com.zeitlinfamily.openclawlauncher.ui.HomeShortcuts
import kotlin.math.roundToInt

internal fun FrameLayout.addHomeShortcuts(cards: View) {
    if (BuildConfig.FLAVOR_channel != "openclaw" || isInEditMode) return
    val density = resources.displayMetrics.density
    val width = (144 * density).roundToInt()
    val shortcuts = ComposeView(context).apply {
        isVisible = false
        setContent {
            HomeShortcuts(OpenClawRuntime.getInstance(context)) { context.launcher.openOpenClawDeck(it) }
        }
    }
    addView(shortcuts, FrameLayout.LayoutParams(width, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL))
    var enabled = false
    fun resize() {
        val visible = enabled && this.width >= 320 * density && height >= 48 * density
        if (shortcuts.isVisible == visible) return
        shortcuts.isVisible = visible
        cards.updateLayoutParams<FrameLayout.LayoutParams> { marginEnd = if (visible) width else 0 }
    }
    addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> resize() }
    repeatOnAttached {
        PreferenceManager2.getInstance(context).enableSmartspaceOpenClaw.get().collect {
            enabled = it
            resize()
        }
    }
}
