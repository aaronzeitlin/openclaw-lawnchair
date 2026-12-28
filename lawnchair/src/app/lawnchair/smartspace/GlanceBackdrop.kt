package app.lawnchair.smartspace

import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.TextView
import app.lawnchair.smartspace.model.SmartspaceTarget
import com.android.launcher3.BuildConfig
import com.android.launcher3.R
import kotlin.math.ceil

internal val SmartspaceTarget.needsGlanceBackdrop: Boolean
    get() = BuildConfig.FLAVOR_channel == "openclaw" &&
        (id.startsWith("openclaw_") || featureType == SmartspaceTarget.FeatureType.FEATURE_ONBOARDING)

// The pager retains a card only while its target ID and layout are unchanged.
internal fun BcSmartspaceCard.protectGlanceText() {
    val title = findViewById<TextView>(R.id.title_text) ?: return
    val subtitle = findViewById<TextView>(R.id.subtitle_text)
    val density = resources.displayMetrics.density
    val inset = (8 * density).toInt()
    val backdrop = GradientDrawable().apply {
        setColor(0xC00D1119.toInt())
        cornerRadius = 14 * density
    }
    val area = Rect()
    val line = Rect()
    fun update() {
        area.setEmpty()
        fun include(view: TextView?) {
            if (view == null || view.text.isNullOrBlank() || view.visibility != View.VISIBLE) return
            view.getDrawingRect(line)
            // Title views fill their constraints even for two words. Back only the rendered lines.
            val layout = view.layout ?: return
            var extent = 0f
            for (index in 0 until layout.lineCount) extent = maxOf(extent, layout.getLineWidth(index))
            val width = (ceil(extent).toInt() + view.compoundPaddingLeft + view.compoundPaddingRight)
                .coerceAtMost(view.width)
            if (view.layoutDirection == View.LAYOUT_DIRECTION_RTL) {
                line.left = line.right - width
            } else {
                line.right = line.left + width
            }
            offsetDescendantRectToMyCoords(view, line)
            area.union(line)
        }
        include(title)
        include(subtitle)
        if (!area.isEmpty) area.inset(-inset, -(6 * density).toInt())
        backdrop.setBounds(area)
    }
    setPaddingRelative(inset, paddingTop, paddingEnd + inset, paddingBottom)
    background = object : android.graphics.drawable.Drawable() {
        override fun draw(canvas: android.graphics.Canvas) {
            update()
            backdrop.draw(canvas)
        }
        override fun setAlpha(alpha: Int) {
            backdrop.alpha = alpha
        }
        override fun setColorFilter(filter: android.graphics.ColorFilter?) {
            backdrop.colorFilter = filter
        }

        @Deprecated("Deprecated by Android")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }
}
