package app.lawnchair.smartspace

import android.content.Context
import android.util.AttributeSet
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.android.launcher3.R

/** Keep date and weather at opposite edges, including when shortcuts reduce the available space. */
class OpenClawDateLayout(context: Context, attrs: AttributeSet) : FrameLayout(context, attrs) {
    private val date by lazy { ViewCompat.requireViewById<TextView>(this, R.id.date) }
    private val weather by lazy { ViewCompat.requireViewById<TextView>(this, R.id.subtitle_text) }
    private val horizontalGap = resources.getDimensionPixelSize(R.dimen.enhanced_smartspace_secondary_card_start_margin)
    private val verticalGap = resources.getDimensionPixelSize(R.dimen.enhanced_smartspace_subtitle_margin_top)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Leave room for the temperature at larger system font sizes.
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val lines = if (weather.text.isNullOrEmpty() || date.lineHeight * 2 + weather.lineHeight <= height) 2 else 1
        if (date.maxLines != lines) date.maxLines = lines
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        // FrameLayout resolves start/end for the current layout direction.
        super.onLayout(changed, left, top, right, bottom)
        if (weather.text.isNullOrEmpty() || date.width + horizontalGap + weather.width <= width) return

        val space = (height - date.height - weather.height).coerceAtLeast(0)
        val gap = verticalGap.coerceAtMost(space)
        val firstTop = (space - gap) / 2
        date.offsetTopAndBottom(firstTop - date.top)
        weather.offsetTopAndBottom(date.bottom + gap - weather.top)
    }
}
