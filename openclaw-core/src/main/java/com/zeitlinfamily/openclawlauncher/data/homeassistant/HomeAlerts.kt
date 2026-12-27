package com.zeitlinfamily.openclawlauncher.data.homeassistant

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class AlertKind(val label: String) { DOOR("Open"), LOCK("Unlocked"), BATTERY("Low battery") }

data class HomeAlert(val kind: AlertKind, val entity: HaEntity) {
    val key get() = "${kind.name}:${entity.entityId}:${entity.lastChanged.orEmpty()}"
    fun summary() = when (kind) {
        AlertKind.DOOR -> HomeSummary(openDoors = listOf(entity))
        AlertKind.LOCK -> HomeSummary(unlockedLocks = listOf(entity))
        AlertKind.BATTERY -> HomeSummary(lowBatteries = listOf(entity))
    }
}

internal val HomeSummary.alerts get() = (
    openDoors.map { HomeAlert(AlertKind.DOOR, it) } +
    unlockedLocks.map { HomeAlert(AlertKind.LOCK, it) } +
    lowBatteries.map { HomeAlert(AlertKind.BATTERY, it) }
).distinctBy { it.key }

enum class AlertAction { SNOOZE, DISMISS, RESTORE }

// Only this occurrence stays hidden. The key changes when the door opens again.
internal const val DISMISSED = Long.MAX_VALUE
internal const val SNOOZE_DAY = 86_400_000L

internal fun HomeSummary.withSnoozes(until: Map<String, Long>, now: Long): HomeSummary {
    val (dismissed, remainingAlerts) = alerts.partition { until[it.key] == DISMISSED }
    val (quiet, active) = remainingAlerts.partition { (until[it.key] ?: 0L) - now in 1..SNOOZE_DAY }
    if (quiet.isEmpty() && dismissed.isEmpty()) return this
    fun remaining(kind: AlertKind) = active.filter { it.kind == kind }.map { it.entity }
    return copy(openDoors = remaining(AlertKind.DOOR), unlockedLocks = remaining(AlertKind.LOCK),
        lowBatteries = remaining(AlertKind.BATTERY), snoozed = quiet, dismissed = dismissed)
}

// Filter presentation only. Entity states, security controls and HA itself are unchanged.
internal class HomeAlerts(context: Context, private val scope: CoroutineScope, private val client: HomeAssistantClient) {
    private val prefs = context.getSharedPreferences("home_alert_expiry", Context.MODE_PRIVATE)
    private val current = MutableStateFlow(HomeSummary())
    val visible: StateFlow<HomeSummary> = current.asStateFlow()
    private var timer: Job? = null
    private var until = prefs.all.mapValues { it.value as? Long ?: 0L }

    init {
        scope.launch { client.summary.collect { refresh() } }
    }

    fun clear() {
        until = emptyMap()
        prefs.edit().clear().apply()
        refresh()
    }

    fun applyAction(alert: HomeAlert, generation: Int, action: AlertAction) {
        if (generation != client.accountGeneration.value || alert !in client.summary.value.alerts) return
        val expiry = when (action) {
            AlertAction.SNOOZE -> System.currentTimeMillis() + SNOOZE_DAY
            AlertAction.DISMISS -> DISMISSED
            AlertAction.RESTORE -> null
        }
        until = if (expiry != null) until + (alert.key to expiry) else until - alert.key
        if (!client.connectionState.value.isDemoMode) {
            val edit = prefs.edit()
            if (expiry != null) edit.putLong(alert.key, expiry) else edit.remove(alert.key)
            edit.apply()
        }
        refresh()
    }

    fun refresh() {
        timer?.cancel()
        val now = System.currentTimeMillis()
        val raw = client.summary.value
        val keys = raw.alerts.mapTo(mutableSetOf()) { it.key }
        val fresh = client.connectionState.value.status == HaConnectionStatus.CONNECTED && client.entities.value.isNotEmpty()
        val expired = until.filter { (key, end) -> end <= now || (fresh && key !in keys) }.keys
        if (expired.isNotEmpty()) {
            until = until - expired
            prefs.edit().also { edit -> expired.forEach { edit.remove(it) } }.apply()
        }
        current.value = raw.withSnoozes(until, now)
        until.values.filterNot { it == DISMISSED }.minOrNull()?.let { end ->
            timer = scope.launch { delay(end - now); refresh() }
        }
    }
}
