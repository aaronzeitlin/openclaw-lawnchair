package app.lawnchair.nexuslauncher

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import app.lawnchair.LawnchairLauncher
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.utility.NativeUtilityPlatformBridge
import app.lawnchair.utility.NativeUtilityRegistry
import com.android.launcher3.InsettableFrameLayout
import com.android.launcher3.Utilities
import com.android.launcher3.util.Executors
import com.android.systemui.plugins.shared.LauncherOverlayManager
import com.android.systemui.plugins.shared.LauncherOverlayManager.LauncherOverlay
import com.android.systemui.plugins.shared.LauncherOverlayManager.LauncherOverlayCallbacks
import com.android.systemui.plugins.shared.LauncherOverlayManager.LauncherOverlayTouchProxy
import com.patrykmichalik.opto.core.firstBlocking
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawDeckTab
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import com.zeitlinfamily.openclawlauncher.ui.DeckBackDispatcher
import com.zeitlinfamily.openclawlauncher.ui.DeckMotion
import com.zeitlinfamily.openclawlauncher.ui.OpenClawMinusOneScreen
import com.zeitlinfamily.openclawlauncher.ui.QuickUtilityAction
import java.io.PrintWriter

/**
 * Native in-process `-1` overlay hosting [OpenClawMinusOneScreen] (AI agents) directly inside
 * [LawnchairLauncher]'s root view (as a sibling of `DragLayer`).
 */
class OpenClawOverlayManager(
    private val launcher: LawnchairLauncher,
) : LauncherOverlayManager,
    LauncherOverlay,
    LauncherOverlayTouchProxy {

    private val backDispatcher = DeckBackDispatcher()
    private var overlayView: ComposeView? = null
    private var callbacks: LauncherOverlayCallbacks? = null
    private var currentProgress: Float = 0f
    private var lastFlingVelocity: Float = 0f
    private var animator: ValueAnimator? = null
    private var isAttachedToLauncher: Boolean = false
    private val contentVisible = mutableStateOf(false)
    val isVisible: Boolean
        get() = contentVisible.value

    private val quickUtilitiesState = mutableStateOf<List<QuickUtilityAction>>(emptyList())

    private val rootLayoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        applyProgress(currentProgress)
    }

    private val isRtl: Boolean
        get() = Utilities.isRtl(launcher.resources)

    fun onBack() {
        if (!backDispatcher.dispatchBack()) hideOverlay(true)
    }

    private fun overlayWidthPx(): Float {
        val w = overlayView?.width?.takeIf { it > 0 }
            ?: launcher.rootView.width.takeIf { it > 0 }
            ?: launcher.resources.displayMetrics.widthPixels
        return w.toFloat().coerceAtLeast(1f)
    }

    private fun ensureOverlayView(): ComposeView {
        overlayView?.let { return it }

        refreshQuickUtilityActions()
        val runtime = OpenClawRuntime.getInstance(launcher)
        val view = ComposeView(launcher).apply {
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            translationX = (if (isRtl) 1f else -1f) * overlayWidthPx()
            setContent {
                OpenClawMinusOneScreen(
                    runtime = runtime,
                    isOverlayVisible = contentVisible.value,
                    backDispatcher = backDispatcher,
                    onInteractiveDismissDrag = { deltaPx ->
                        // Negative deltaPx = dragging left (dismissing -1 back to Home)
                        val width = overlayWidthPx()
                        val nextProgress = (currentProgress + deltaPx / width).coerceIn(0f, 1f)
                        cancelAnimator()
                        applyProgress(nextProgress)
                    },
                    onInteractiveDismissEnd = { velocityPxPerSec ->
                        val outwardVelocity = -velocityPxPerSec
                        val dismiss = DeckMotion.shouldDismiss(currentProgress, outwardVelocity)
                        animateTo(if (dismiss) 0f else 1f, DEFAULT_ANIM_DURATION_MS, outwardVelocity)
                    },
                    onVoiceInput = launcher::startOpenClawVoiceInput,
                    quickUtilities = quickUtilitiesState.value,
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

    private fun refreshQuickUtilityActions() {
        Executors.UI_HELPER_EXECUTOR.execute {
            val actions = buildQuickUtilityActions()
            Executors.MAIN_EXECUTOR.execute {
                quickUtilitiesState.value = actions
            }
        }
    }

    private fun buildQuickUtilityActions(): List<QuickUtilityAction> {
        val installed = NativeUtilityPlatformBridge.getInstalledUtilityPackages(launcher)
        val disabledIds = runCatching {
            PreferenceManager2.getInstance(launcher).disabledQuickAccessUtilityIds.firstBlocking()
        }.getOrDefault(emptySet())
        return NativeUtilityRegistry.filterQuickAccessUtilities(installed, disabledIds).map { utility ->
            QuickUtilityAction(
                id = utility.id,
                label = utility.quickAccessLabel,
                onClick = {
                    if (NativeUtilityPlatformBridge.launchUtilityApp(launcher, utility.packageName)) {
                        hideOverlay(false)
                    }
                },
            )
        }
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
        contentVisible.value = false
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
        contentVisible.value = isNowVisible
        val rtl = rtlOverride ?: isRtl
        val sign = if (rtl) 1f else -1f
        val width = overlayWidthPx()
        overlayView?.let { view ->
            view.translationX = sign * width * (1f - clamped)
        }
        if (clamped > 0f || previousProgress > 0f) {
            launcher.dragLayer?.translationX = -sign * width * clamped
        }
        if (wasVisible != isNowVisible && isNowVisible) {
            refreshQuickUtilityActions()
            OpenClawRuntime.getInstance(launcher).selectDeckTab(OpenClawDeckTab.OPENCLAW)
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

    fun openOverlay(tab: OpenClawDeckTab?) {
        if (tab != null) {
            OpenClawRuntime.getInstance(launcher).selectDeckTab(tab)
        }
        openOverlay()
    }

    override fun onAttachedToWindow() {
        ensureOverlayView()
        if (!isAttachedToLauncher) {
            isAttachedToLauncher = true
            launcher.setLauncherOverlay(this)
        }
    }

    override fun onDetachedFromWindow() {
        if (isAttachedToLauncher) {
            isAttachedToLauncher = false
            launcher.setLauncherOverlay(null)
        }
        detachOverlayView()
    }

    override fun onActivityDestroyed() {
        if (isAttachedToLauncher) {
            isAttachedToLauncher = false
            launcher.setLauncherOverlay(null)
        }
        detachOverlayView()
    }

    override fun openOverlay() {
        ensureOverlayView()
        animateTo(1f, DEFAULT_ANIM_DURATION_MS)
    }

    override fun hideOverlay(animate: Boolean) {
        hideOverlay(if (animate) DEFAULT_ANIM_DURATION_MS else 0)
    }

    override fun hideOverlay(duration: Int) {
        if (overlayView == null && currentProgress == 0f) return
        animateTo(0f, duration.coerceAtLeast(0))
    }

    override fun onScrollInteractionBegin() {
        cancelAnimator()
        lastFlingVelocity = 0f
        val view = ensureOverlayView()
        if (view.visibility != View.VISIBLE) {
            view.visibility = View.VISIBLE
            applyProgress(currentProgress)
        }
    }

    override fun onScrollChange(progress: Float, rtl: Boolean) {
        cancelAnimator()
        val clamped = progress.coerceIn(0f, 1f)
        val view = ensureOverlayView()
        if (clamped > 0f && view.visibility != View.VISIBLE) {
            view.visibility = View.VISIBLE
        }
        applyProgress(clamped, rtlOverride = rtl)
    }

    override fun onFlingVelocity(velocity: Float) {
        lastFlingVelocity = velocity
    }

    override fun onScrollInteractionEnd() {
        val directionalVelocity = if (isRtl) -lastFlingVelocity else lastFlingVelocity
        val shouldOpen = when {
            directionalVelocity > FLING_VELOCITY_THRESHOLD -> true
            directionalVelocity < -FLING_VELOCITY_THRESHOLD -> false
            else -> currentProgress >= OPEN_PROGRESS_THRESHOLD
        }
        lastFlingVelocity = 0f
        animateTo(if (shouldOpen) 1f else 0f, DEFAULT_ANIM_DURATION_MS, directionalVelocity)
    }

    override fun onOverlayMotionEvent(ev: MotionEvent, scrollProgress: Float) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> onScrollInteractionBegin()
            MotionEvent.ACTION_MOVE -> onScrollChange(scrollProgress, isRtl)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> onScrollInteractionEnd()
        }
    }

    override fun setOverlayCallbacks(callbacks: LauncherOverlayCallbacks?) {
        this.callbacks = callbacks
    }

    override fun dump(prefix: String, w: PrintWriter) {
        w.println(
            "${prefix}OpenClawOverlayManager: progress=$currentProgress " +
                "attached=$isAttachedToLauncher visible=${overlayView?.visibility == View.VISIBLE}",
        )
    }

    companion object {
        private const val DEFAULT_ANIM_DURATION_MS = 240
        private const val OPEN_PROGRESS_THRESHOLD = 0.30f
        private const val FLING_VELOCITY_THRESHOLD = 400f
    }
}
