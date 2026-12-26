package com.zeitlinfamily.openclawlauncher.ui

/**
 * Decides how a deck overlay (-1 chat, +1/+2 right deck) settles when the finger that pulled it in
 * from the workspace edge is released.
 *
 * `PagedView` reports the raw horizontal fling velocity in screen coordinates: a positive value is
 * a finger moving right, regardless of layout direction.
 */
object DeckRelease {
    const val OPEN_PROGRESS_THRESHOLD = 0.30f
    const val FLING_VELOCITY_THRESHOLD = 400f

    /**
     * Fling speed toward opening the -1 deck, which sits before the first workspace page: it is
     * pulled in by a finger moving right in LTR and left in RTL.
     */
    fun leadingDeckOpenVelocity(rawVelocity: Float, rtl: Boolean): Float = if (rtl) -rawVelocity else rawVelocity

    /**
     * Fling speed toward opening the +1/+2 deck, which sits after the last workspace page: it is
     * pulled in by a finger moving left in LTR and right in RTL.
     */
    fun trailingDeckOpenVelocity(rawVelocity: Float, rtl: Boolean): Float = if (rtl) rawVelocity else -rawVelocity

    /**
     * A cancelled gesture was aborted by the system or by a parent that took over the touch, so it
     * never asks to open: progress and velocity are ignored and the deck returns to closed, matching
     * the workspace, which snaps back to its page on cancel. A real release opens on a fast enough
     * fling toward opening, closes on a fast enough fling away, and otherwise follows progress.
     */
    fun shouldOpen(progress: Float, openVelocity: Float, canceled: Boolean = false): Boolean = when {
        canceled -> false
        openVelocity > FLING_VELOCITY_THRESHOLD -> true
        openVelocity < -FLING_VELOCITY_THRESHOLD -> false
        else -> progress >= OPEN_PROGRESS_THRESHOLD
    }
}
