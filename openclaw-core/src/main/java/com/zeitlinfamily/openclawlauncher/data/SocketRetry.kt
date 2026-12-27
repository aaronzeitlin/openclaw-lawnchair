package com.zeitlinfamily.openclawlauncher.data

/** Shared by the two dashboard sockets. Only reads and subscriptions are retried. */
internal object SocketRetry {
    @Volatile var launcherVisible = false

    fun delayMs(attempt: Int, visible: Boolean = launcherVisible): Long {
        if (!visible) return minOf(30_000L, 1_500L shl attempt.coerceIn(0, 5))
        // Don't leave an open dashboard waiting through a long backoff after a short outage.
        // Ease off again for a sustained outage even when Home is left on a charging stand.
        return when (attempt) {
            0 -> 1_000L
            1 -> 2_000L
            2 -> 4_000L
            in 3..7 -> 5_000L
            8 -> 10_000L
            9 -> 20_000L
            else -> 30_000L
        }
    }
}
