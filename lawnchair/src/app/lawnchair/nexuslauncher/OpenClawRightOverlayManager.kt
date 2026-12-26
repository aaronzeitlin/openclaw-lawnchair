package app.lawnchair.nexuslauncher

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Intent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import app.lawnchair.LawnchairLauncher
import app.lawnchair.ui.preferences.PreferenceActivity
import app.lawnchair.ui.preferences.navigation.OpenClaw
import com.android.launcher3.InsettableFrameLayout
import com.android.launcher3.Utilities
import com.android.systemui.plugins.shared.LauncherOverlayManager.LauncherOverlayCallbacks
import com.android.systemui.plugins.shared.LauncherOverlayManager.LauncherOverlayTouchProxy
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawDeckTab
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import com.zeitlinfamily.openclawlauncher.ui.DeckMotion
import com.zeitlinfamily.openclawlauncher.ui.OpenClawRightDeckScreen
import java.io.PrintWriter

/**
 * Native in-process right-side overlay hosting pages `+1` (Home Assistant) and `+2` (tmux & SSH)
 * directly inside [LawnchairLauncher]'s root view. Triggered by swiping right-to-left past the
 * last Home workspace page.
 */
class OpenClawRightOverlayManager(
    private val launcher: LawnchairLauncher,
) : LauncherOverlayTouchProxy {

    private var overlayView: ComposeView? = null
    private var callbacks: LauncherOverlayCallbacks? = null
    private var currentProgress: Float = 0f
    private var lastFlingVelocity: Float = 0f
    private var animator: ValueAnimator? = null
    private var isAttachedToLauncher: Boolean = false
    private var contentVisible by mutableStateOf(false)

    private val rootLayoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        applyProgress(currentProgress)
    }

    private val isRtl: Boolean
        get() = Utilities.isRtl(launcher.resources)

    val isVisible: Boolean
        get() = currentProgress > 0.05f

    private fun overlayWidthPx(): Float {
        val w = overlayView?.width?.takeIf { it > 0 }
            ?: launcher.rootView.width.takeIf { it > 0 }
            ?: launcher.resources.displayMetrics.widthPixels
        return w.toFloat().coerceAtLeast(1f)
    }

    private fun ensureOverlayView(): ComposeView {
        overlayView?.let { return it }

        val runtime = OpenClawRuntime.getInstance(launcher)
        val view = ComposeView(launcher).apply {
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            translationX = (if (isRtl) -1f else 1f) * overlayWidthPx()
            setContent {
                OpenClawRightDeckScreen(
                    runtime = runtime,
                    isOverlayVisible = contentVisible,
                    canAcceptShellRequest = launcher::hasWindowFocus,
                    onCloseOverlay = { hideOverlay(true) },
                    onInteractiveDismissDrag = { deltaPx ->
                        // Positive deltaPx = dragging right (dismissing right overlay back to Home)
                        val width = overlayWidthPx()
                        val nextProgress = (currentProgress - deltaPx / width).coerceIn(0f, 1f)
                        cancelAnimator()
                        applyProgress(nextProgress)
                    },
                    onInteractiveDismissEnd = { velocityPxPerSec ->
                        val outwardVelocity = velocityPxPerSec
                        val dismiss = DeckMotion.shouldDismiss(currentProgress, outwardVelocity)
                        animateTo(if (dismiss) 0f else 1f, DEFAULT_ANIM_DURATION_MS, outwardVelocity)
                    },
                    onOpenSettings = {
                        hideOverlay(false)
                        launcher.startActivity(PreferenceActivity.createIntent(launcher, OpenClaw))
                    },
                    onVoiceAssist = {
                        launcher.startOpenClawVoiceInput(LawnchairLauncher.OpenClawVoiceTarget.HOME_ASSISTANT)
                    },
                )
            }
        }

        val lp = InsettableFrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ).apply {
            ignoreInsets = true
        }
        launcher.rootView.addView(view, lp)
        launcher.rootView.addOnLayoutChangeListener(rootLayoutListener)
        overlayView = view
        return view
    }

    private fun detachOverlayView() {
        cancelAnimator()
        launcher.rootView.removeOnLayoutChangeListener(rootLayoutListener)
        overlayView?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
        }
        overlayView = null
        if (currentProgress > 0f) {
            launcher.dragLayer?.translationX = 0f
        }
        currentProgress = 0f
        contentVisible = false
    }

    private fun cancelAnimator() {
        animator?.cancel()
        animator = null
    }

    private fun applyProgress(progress: Float, rtlOverride: Boolean? = null) {
        val previousProgress = currentProgress
        val clamped = progress.coerceIn(0f, 1f)
        val wasVisible = previousProgress > 0.05f
        val isNowVisible = clamped > 0.05f
        currentProgress = clamped
        contentVisible = isNowVisible
        val rtl = rtlOverride ?: isRtl
        // Slides in from the right edge in LTR (+width -> 0), left edge in RTL (-width -> 0)
        val sign = if (rtl) -1f else 1f
        val width = overlayWidthPx()
        overlayView?.let { view ->
            view.translationX = sign * width * (1f - clamped)
        }
        if (clamped > 0f || previousProgress > 0f) {
            launcher.dragLayer?.translationX = -sign * width * clamped
        }
        if (wasVisible != isNowVisible && isNowVisible) {
            val runtime = OpenClawRuntime.getInstance(launcher)
            if (runtime.activeDeckTab.value == OpenClawDeckTab.OPENCLAW) {
                runtime.selectDeckTab(OpenClawDeckTab.HOME_ASSISTANT)
            }
        }
        callbacks?.onOverlayScrollChanged(clamped)
    }

    private fun animateTo(targetProgress: Float, durationMs: Int, velocity: Float = 0f) {
        cancelAnimator()
        val target = targetProgress.coerceIn(0f, 1f)
        val view = ensureOverlayView()
        if (target > 0f && view.visibility != View.VISIBLE) {
            view.visibility = View.VISIBLE
        }

        if (durationMs <= 0 || currentProgress == target) {
            applyProgress(target)
            if (target == 0f) {
                view.visibility = View.GONE
            }
            return
        }

        val anim = ValueAnimator.ofFloat(currentProgress, target).apply {
            duration = DeckMotion.durationMs(durationMs, currentProgress, target, velocity, overlayWidthPx())
            interpolator = DecelerateInterpolator(1.8f)
            addUpdateListener { valueAnimator ->
                applyProgress(valueAnimator.animatedValue as Float)
            }
            addListener(
                object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        if (animator === animation) {
                            animator = null
                        }
                        if (currentProgress <= 0f) {
                            overlayView?.visibility = View.GONE
                        }
                    }
                },
            )
        }
        animator = anim
        anim.start()
    }

    fun openOverlay(tab: OpenClawDeckTab? = OpenClawDeckTab.HOME_ASSISTANT) {
        val targetTab = when (tab) {
            OpenClawDeckTab.TMUX -> OpenClawDeckTab.TMUX
            else -> OpenClawDeckTab.HOME_ASSISTANT
        }
        OpenClawRuntime.getInstance(launcher).selectDeckTab(targetTab)
        ensureOverlayView()
        animateTo(1f, DEFAULT_ANIM_DURATION_MS)
    }

    fun hideOverlay(animate: Boolean) {
        hideOverlay(if (animate) DEFAULT_ANIM_DURATION_MS else 0)
    }

    fun hideOverlay(duration: Int) {
        if (overlayView == null && currentProgress == 0f) return
        animateTo(0f, duration.coerceAtLeast(0))
    }

    fun onAttachedToWindow() {
        ensureOverlayView()
        if (!isAttachedToLauncher) {
            isAttachedToLauncher = true
            launcher.workspace?.setRightLauncherOverlay(this)
        }
    }

    fun onDetachedFromWindow() {
        if (isAttachedToLauncher) {
            isAttachedToLauncher = false
            launcher.workspace?.setRightLauncherOverlay(null)
        }
        detachOverlayView()
    }

    fun onActivityDestroyed() {
        if (isAttachedToLauncher) {
            isAttachedToLauncher = false
            launcher.workspace?.setRightLauncherOverlay(null)
        }
        detachOverlayView()
    }

    override fun onFlingVelocity(velocity: Float) {
        lastFlingVelocity = velocity
    }

    override fun onOverlayMotionEvent(ev: MotionEvent, scrollProgress: Float) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!isVisible) OpenClawRuntime.getInstance(launcher).selectDeckTab(OpenClawDeckTab.HOME_ASSISTANT)
                cancelAnimator()
                lastFlingVelocity = 0f
                val view = ensureOverlayView()
                if (view.visibility != View.VISIBLE) {
                    view.visibility = View.VISIBLE
                    applyProgress(currentProgress)
                }
            }

            MotionEvent.ACTION_MOVE -> {
                cancelAnimator()
                val clamped = scrollProgress.coerceIn(0f, 1f)
                val view = ensureOverlayView()
                if (clamped > 0f && view.visibility != View.VISIBLE) {
                    view.visibility = View.VISIBLE
                }
                applyProgress(clamped, rtlOverride = isRtl)
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                // In LTR, swiping right-to-left (opening +1) produces negative fling velocity.
                val directionalVelocity = if (isRtl) lastFlingVelocity else -lastFlingVelocity
                val shouldOpen = when {
                    directionalVelocity > FLING_VELOCITY_THRESHOLD -> true
                    directionalVelocity < -FLING_VELOCITY_THRESHOLD -> false
                    else -> currentProgress >= OPEN_PROGRESS_THRESHOLD
                }
                lastFlingVelocity = 0f
                animateTo(if (shouldOpen) 1f else 0f, DEFAULT_ANIM_DURATION_MS, directionalVelocity)
            }
        }
    }

    override fun setOverlayCallbacks(callbacks: LauncherOverlayCallbacks?) {
        this.callbacks = callbacks
    }

    fun dump(prefix: String, w: PrintWriter) {
        w.println(
            "${prefix}OpenClawRightOverlayManager: progress=$currentProgress " +
                "attached=$isAttachedToLauncher visible=${overlayView?.visibility == View.VISIBLE}",
        )
    }

    companion object {
        private const val DEFAULT_ANIM_DURATION_MS = 240
        private const val OPEN_PROGRESS_THRESHOLD = 0.30f
        private const val FLING_VELOCITY_THRESHOLD = 400f
    }
}
