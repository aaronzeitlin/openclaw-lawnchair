package com.zeitlinfamily.openclawlauncher.data

import java.io.IOException
import kotlinx.coroutines.delay

internal class TokenEndpointFailure(val status: Int) : IllegalStateException("Sign-in failed (HTTP $status)")

// Retry only the token exchange. Never replay a household command, approval or chat.
internal suspend fun <T> retryTokenRefresh(request: suspend () -> Result<T>): Result<T> {
    var backoff = 1_500L
    while (true) {
        val result = request()
        val failure = result.exceptionOrNull()
        val transient = when (failure) {
            is IOException -> true
            is TokenEndpointFailure -> failure.status in listOf(408, 425, 429) || failure.status in 500..599
            else -> false
        }
        if (!transient) return result
        delay(backoff)
        backoff = (backoff * 2).coerceAtMost(60_000L)
    }
}
