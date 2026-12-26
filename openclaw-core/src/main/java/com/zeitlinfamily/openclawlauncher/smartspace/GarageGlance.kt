package com.zeitlinfamily.openclawlauncher.smartspace

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaConnectionState
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeSummary
import com.zeitlinfamily.openclawlauncher.data.homeassistant.isGarageOne
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

data class GlanceHome(val summary: HomeSummary = HomeSummary(), val garageOpenLate: Boolean = false)

private val pacific = ZoneId.of("America/Los_Angeles")
internal fun isLate(now: Instant): Boolean = now.atZone(pacific).hour.let { it >= 22 || it < 6 }

// Re-evaluate at the clock boundary and after sleep, without polling the gateway or setting an alarm.
private fun lateHours(context: Context) = callbackFlow<Boolean> {
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            trySend(isLate(Instant.now()))
        }
    }
    val filter = IntentFilter(Intent.ACTION_TIME_TICK).apply {
        addAction(Intent.ACTION_TIME_CHANGED)
        addAction(Intent.ACTION_SCREEN_ON)
    }
    ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    trySend(isLate(Instant.now()))
    awaitClose { context.unregisterReceiver(receiver) }
}.distinctUntilChanged()

internal fun glanceHome(
    connection: HaConnectionState,
    summary: HomeSummary,
    late: Boolean,
): GlanceHome {
    // CONNECTED requires a fresh get_states and live subscription. last_changed is
    // the last physical transition and may legitimately be hours old.
    if (connection.status != HaConnectionStatus.CONNECTED) return GlanceHome()
    val garage = late && !connection.isDemoMode && summary.openDoors.any { it.isGarageOne }
    return GlanceHome(summary, garage)
}

fun OpenClawRuntime.glanceHome(context: Context): Flow<GlanceHome> =
    combine(haConnection, haSummary, lateHours(context)) { connection, summary, late ->
        glanceHome(connection, summary, late)
    }.distinctUntilChanged()
