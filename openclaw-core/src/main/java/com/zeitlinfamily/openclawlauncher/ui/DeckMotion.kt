package com.zeitlinfamily.openclawlauncher.ui

import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.math.sqrt

object DeckMotion {
    fun shouldDismiss(progress: Float, outwardVelocity: Float): Boolean = when {
        outwardVelocity > 400f -> true
        outwardVelocity < -400f -> false
        else -> progress < 0.75f
    }

    fun durationMs(maxMs: Int, from: Float, to: Float, velocity: Float, width: Float): Long {
        val distance = abs(to - from)
        if (maxMs <= 0 || distance == 0f) return 0
        val duration = maxMs * sqrt(distance)
        // Limit the tail of a fast fling without cutting a short settle to one frame.
        val fling = if (abs(velocity) > 400f) 2000f * distance * width / abs(velocity) else duration
        return minOf(duration, fling).roundToLong().coerceAtLeast(80L).coerceAtMost(maxMs.toLong())
    }
}
