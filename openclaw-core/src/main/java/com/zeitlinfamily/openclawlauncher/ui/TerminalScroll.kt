package com.zeitlinfamily.openclawlauncher.ui

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.OverScroller
import com.termux.terminal.TerminalEmulator
import com.termux.view.TerminalView
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

// tmux copy mode scrolls five lines per wheel notch. Keep the distance in
// pixels across motion events, independent of touch sampling rate.
internal class ScrollSteps(val pixels: Int, private var roundFirstStep: Boolean = false) {
    private var remainder = 0f

    fun move(delta: Float): Int {
        remainder += delta
        // Wheel notches span five lines. Register the first at half a notch,
        // then require a full notch so tremor cannot oscillate between rows.
        if (roundFirstStep && abs(remainder) >= pixels / 2f) {
            remainder += remainder.sign * (pixels / 2f)
            roundFirstStep = false
        }
        val count = (remainder / pixels).toInt()
        remainder -= count * pixels
        return count
    }
}

// Each remote wheel notch can move five rows. Keep only a few frames of intent
// during fast drags, and discard the old direction immediately on reversal.
internal class WheelQueue {
    private var steps = 0
    val pending get() = steps != 0

    fun offer(count: Int) {
        if (count == 0) return
        if (steps.sign != count.sign) clear()
        steps = (steps + count).coerceIn(-4, 4)
    }

    fun next(): Int = steps.sign.also { steps -= it }

    fun clear() { steps = 0 }
}

private enum class ScrollTarget { HISTORY, WHEEL, ARROWS }

private fun TerminalEmulator.scrollTarget() = when {
    isMouseTrackingActive -> ScrollTarget.WHEEL
    isAlternateBufferActive -> ScrollTarget.ARROWS
    else -> ScrollTarget.HISTORY
}

/** Own vertical touch drags only. Termux retains taps, text selection, mouse and pinch. */
internal class TerminalScroll(private val view: TerminalView, private val onHistory: (Boolean) -> Unit) : Runnable {
    private val config = ViewConfiguration.get(view.context)
    private val fling = OverScroller(view.context)
    private var velocity: VelocityTracker? = null
    private var target = ScrollTarget.HISTORY
    private var emulator: TerminalEmulator? = null
    private var steps = ScrollSteps(1)
    private var startX = 0f
    private var startY = 0f
    private var lastY = 0f
    private var cell = intArrayOf(0, 0)
    private var claimed = false
    private var keyboard = false

    private val wheel = WheelQueue()
    private val deliverWheel = object : Runnable {
        override fun run() {
            if (!canContinue()) {
                stop()
                return
            }
            val step = wheel.next()
            if (step == 0) return
            val button = if (step < 0) TerminalEmulator.MOUSE_WHEELUP_BUTTON else TerminalEmulator.MOUSE_WHEELDOWN_BUTTON
            emulator?.sendMouseEvent(button, cell[0] + 1, cell[1] + 1, true)
            if (wheel.pending) view.postOnAnimation(this)
        }
    }

    val scrolling get() = claimed || !fling.isFinished || wheel.pending

    fun stop() {
        view.removeCallbacks(this)
        view.removeCallbacks(deliverWheel)
        wheel.clear()
        fling.forceFinished(true)
        velocity?.recycle()
        velocity = null
        emulator = null
        claimed = false
    }

    fun consume(event: MotionEvent, canOpenKeyboard: Boolean, showKeyboard: () -> Unit): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            stop()
            if (view.isSelectingText || event.isFromSource(InputDevice.SOURCE_MOUSE)) return false
            val screen = view.currentSession?.emulator ?: return false
            emulator = screen
            target = screen.scrollTarget()
            cell = view.getColumnAndRow(event, false)
            startX = event.x
            startY = event.y
            lastY = startY
            val row = (view.getPointY(1) - view.getPointY(0)).coerceAtLeast(1)
            steps = if (target == ScrollTarget.WHEEL) ScrollSteps(row * 5, roundFirstStep = true) else ScrollSteps(row)
            val bottom = startY >= view.height - 64 * view.resources.displayMetrics.density
            // A tall screen can contain many rows of history even at topRow == 0.
            // Keep those drags in scrollback, including above a freshly cleared prompt.
            val atPrompt = abs(startY - view.getPointY(screen.cursorRow) - row / 2f) <=
                maxOf(2f * row, 24f * view.resources.displayMetrics.density)
            keyboard = canOpenKeyboard && keyboardSwipeAllowed(
                view.topRow, target != ScrollTarget.HISTORY, bottom, atPrompt
            )
            velocity = VelocityTracker.obtain().apply { addMovement(event) }
            return false
        }

        val tracker = velocity ?: run {
            val consumed = claimed
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) claimed = false
            return consumed
        }
        if (action == MotionEvent.ACTION_CANCEL || event.pointerCount != 1 || view.isSelectingText ||
            !sameScreen()
        ) {
            val wasClaimed = claimed
            stop()
            return wasClaimed
        }
        tracker.addMovement(event)
        if (action == MotionEvent.ACTION_MOVE) {
            if (!claimed) {
                val dx = event.x - startX
                val dy = event.y - startY
                val slop = config.scaledTouchSlop.toFloat()
                if (abs(dy) <= slop || abs(dx) >= abs(dy)) return false
                lastY = startY + slop * dy.sign
                claimed = true
                view.parent?.requestDisallowInterceptTouchEvent(true)
                val cancel = MotionEvent.obtain(event)
                cancel.action = MotionEvent.ACTION_CANCEL
                view.onTouchEvent(cancel)
                cancel.recycle()
                if (keyboard && canOpenKeyboard && opensKeyboard(dx, dy, slop)) {
                    tracker.recycle()
                    velocity = null
                    showKeyboard()
                    return true
                }
            }
            scroll(lastY - event.y)
            lastY = event.y
        } else if (action == MotionEvent.ACTION_UP) {
            val handled = claimed
            // Never send speculative cursor keys after the finger lifts.
            if (claimed && target != ScrollTarget.ARROWS) {
                // Account for movement between the last MOVE and UP.
                scroll(lastY - event.y)
                tracker.computeCurrentVelocity(1000, config.scaledMaximumFlingVelocity.toFloat())
                val speed = -tracker.yVelocity
                if (abs(speed) > config.scaledMinimumFlingVelocity) {
                    val limit = if (target == ScrollTarget.WHEEL) steps.pixels * 3 else view.height * 2
                    lastY = 0f
                    fling.fling(0, 0, 0, (speed * 0.65f).roundToInt(), 0, 0, -limit, limit)
                    view.postOnAnimation(this)
                }
            }
            tracker.recycle()
            velocity = null
            claimed = false
            return handled
        }
        return claimed
    }

    private fun sameScreen(): Boolean =
        view.currentSession?.emulator === emulator && emulator?.scrollTarget() == target

    private fun canContinue() =
        view.isAttachedToWindow && view.isShown && sameScreen() && !view.isSelectingText && view.hasWindowFocus()

    override fun run() {
        if (!canContinue()) {
            stop()
            return
        }
        if (!fling.computeScrollOffset()) return
        val y = fling.currY.toFloat()
        scroll(y - lastY)
        lastY = y
        if (!fling.isFinished) view.postOnAnimation(this)
    }

    private fun scroll(delta: Float) {
        val screen = emulator ?: return
        val count = steps.move(delta)
        if (count == 0) return
        when (target) {
            ScrollTarget.HISTORY -> {
                view.topRow = (view.topRow + count).coerceIn(-screen.screen.activeTranscriptRows, 0)
                onHistory(view.topRow < 0)
                view.postInvalidateOnAnimation()
            }
            ScrollTarget.WHEEL -> {
                val scheduled = wheel.pending
                wheel.offer(count)
                if (!scheduled) view.postOnAnimation(deliverWheel)
            }
            ScrollTarget.ARROWS -> {
                val key = if (count < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN
                repeat(abs(count)) { view.handleKeyCode(key, 0) }
            }
        }
    }
}
