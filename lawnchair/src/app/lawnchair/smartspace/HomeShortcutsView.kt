package app.lawnchair.smartspace

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import app.lawnchair.launcher
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.util.repeatOnAttached
import com.android.launcher3.BuildConfig
import com.android.launcher3.R
import com.android.launcher3.util.Themes
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import com.zeitlinfamily.openclawlauncher.ui.HomeShortcuts
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors
import kotlin.math.roundToInt

internal enum class HomeShortcutPlacement { HIDDEN, BESIDE, BELOW }

internal fun homeShortcutPlacement(widthDp: Float, heightDp: Float, fontScale: Float): HomeShortcutPlacement = when {
    // The widget is narrower than the display. Leave at least as much room
    // for the cards as the three 48dp buttons take up.
    widthDp < 288 || heightDp < 48 -> HomeShortcutPlacement.HIDDEN

    heightDp >= 96 && fontScale <= 1.1f -> HomeShortcutPlacement.BELOW

    else -> HomeShortcutPlacement.BESIDE
}

internal fun homeShortcutCount(widthDp: Float, placement: HomeShortcutPlacement): Int = if (placement == HomeShortcutPlacement.BELOW || widthDp >= 336f) 4 else 3

internal val homeCardSurface = LauncherColors.Obsidian
internal val homeCardContent = LauncherColors.TextPrimary

internal fun FrameLayout.addHomeShortcuts(cards: BcSmartspaceView) {
    if (BuildConfig.FLAVOR_channel != "openclaw" || isInEditMode) return
    val density = resources.displayMetrics.density
    val buttonSize = (48 * density).roundToInt()
    val initialWidth = 3 * buttonSize
    val pager = cards.findViewById<View>(R.id.smartspace_card_pager)
    val cardHeight = resources.getDimensionPixelSize(R.dimen.enhanced_smartspace_height)
    val originalBottom = pager.paddingBottom
    val shortcuts = ComposeView(context).apply {
        isVisible = false
        setContent {
            HomeShortcuts(
                OpenClawRuntime.getInstance(context),
                showBriefing = { context.launcher.showMorningBriefing() },
                handoff = context.launcher.deckHandoff,
                // Smartspace schedules Customize on DOWN, before Compose sees the press.
                shortcutModifier = Modifier.pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        this@addHomeShortcuts.cancelLongPress()
                    }
                },
            ) {
                context.launcher.openOpenClawDeck(it)
            }
        }
    }
    addView(shortcuts, FrameLayout.LayoutParams(initialWidth, buttonSize, Gravity.END or Gravity.CENTER_VERTICAL))
    // Wallpaper hints cover the entire screen. A pale sky can sit behind
    // the cards even when the launcher has picked white labels for the dock.
    val originalBackground = background
    val originalColor = Themes.getAttrColor(context, R.attr.workspaceTextColor)
    val surface = GradientDrawable().apply {
        cornerRadius = 24 * density
        setColor(homeCardSurface.toArgb())
    }
    var enabled = false
    fun resize() {
        val placement = if (enabled) {
            homeShortcutPlacement(width / density, height / density, resources.configuration.fontScale)
        } else {
            HomeShortcutPlacement.HIDDEN
        }
        val stripWidth = homeShortcutCount(width / density, placement) * buttonSize
        if (shortcuts.layoutParams.width != stripWidth) {
            shortcuts.updateLayoutParams<FrameLayout.LayoutParams> { width = stripWidth }
        }
        val below = placement == HomeShortcutPlacement.BELOW
        shortcuts.isVisible = placement != HomeShortcutPlacement.HIDDEN
        val end = if (placement == HomeShortcutPlacement.BESIDE) stripWidth else 0
        if ((cards.layoutParams as FrameLayout.LayoutParams).marginEnd != end) {
            cards.updateLayoutParams<FrameLayout.LayoutParams> { marginEnd = end }
        }
        val anchor = Gravity.END or if (below) Gravity.BOTTOM else Gravity.CENTER_VERTICAL
        if ((shortcuts.layoutParams as FrameLayout.LayoutParams).gravity != anchor) {
            shortcuts.updateLayoutParams<FrameLayout.LayoutParams> { gravity = anchor }
        }
        // BcSmartspaceView scales short rows from its native height. Keep the
        // page dots in place and reserve the button row only inside the pager.
        val reserved = if (below) (buttonSize * cardHeight.toFloat() / minOf(height, cardHeight)).roundToInt() else 0
        pager.setPadding(pager.paddingLeft, pager.paddingTop, pager.paddingRight, originalBottom + reserved)
    }
    addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> resize() }
    repeatOnAttached {
        PreferenceManager2.getInstance(context).enableSmartspaceOpenClaw.get().collect {
            enabled = it
            background = if (it) surface else originalBackground
            cards.setCardColor(if (it) homeCardContent.toArgb() else originalColor)
            resize()
        }
    }
}
