package com.zeitlinfamily.openclawlauncher.smartspace

import com.zeitlinfamily.openclawlauncher.data.update.UpdateState

/**
 * Pluggable Smartspace engine modeled after Lawnchair's `smartspace/provider` architecture.
 * Ranks live household, security, climate, dinner, and OTA update targets by priority.
 */
class SmartspaceEngine(
    private val providers: List<SmartspaceProvider> = defaultProviders()
) {
    fun evaluate(context: SmartspaceContext): SmartspaceUiModel {
        val headline = buildString {
            append(context.dateLabel)
            context.homeSummary.primaryClimate?.currentTemp?.let {
                append("  ·  ${it.toInt()}°")
            }
        }

        val targets = providers
            .mapNotNull { it.provide(context) }
            .sortedByDescending { it.priority }

        val primary = targets.firstOrNull { it.action != SmartspaceAction.TRIGGER_UPDATE }
            ?: SmartspaceTarget(id = "default", title = "House secure")
        val updateBadge = targets.firstOrNull { it.action == SmartspaceAction.TRIGGER_UPDATE }

        return SmartspaceUiModel(
            headline = headline,
            primaryTarget = primary,
            badgeTarget = updateBadge
        )
    }

    companion object {
        fun defaultProviders(): List<SmartspaceProvider> = listOf(
            SecuritySmartspaceProvider(),
            HouseholdGlanceSmartspaceProvider(),
            UpdateSmartspaceProvider()
        )
    }
}

class SecuritySmartspaceProvider : SmartspaceProvider {
    override fun provide(context: SmartspaceContext): SmartspaceTarget? {
        val summary = context.homeSummary
        return when {
            summary.openDoors.isNotEmpty() -> SmartspaceTarget(
                id = "security_doors",
                title = "Open: ${summary.openDoors.joinToString { it.friendlyName }}",
                priority = 100,
                isAlert = true
            )
            summary.unlockedLocks.isNotEmpty() -> SmartspaceTarget(
                id = "security_locks",
                title = "Unlocked: ${summary.unlockedLocks.joinToString { it.friendlyName }}",
                priority = 95,
                isAlert = true
            )
            summary.lowBatteries.isNotEmpty() -> SmartspaceTarget(
                id = "security_battery",
                title = "Low battery: ${summary.lowBatteries.first().friendlyName}",
                priority = 70,
                isAlert = true
            )
            else -> null
        }
    }
}

class HouseholdGlanceSmartspaceProvider : SmartspaceProvider {
    override fun provide(context: SmartspaceContext): SmartspaceTarget {
        val summary = context.homeSummary
        val parts = buildList {
            when {
                summary.lightsOnCount > 0 -> add("${summary.lightsOnCount} lights on")
                summary.dismissed.isNotEmpty() || summary.snoozed.isNotEmpty() -> add("Home")
                else -> add("House secure")
            }
            summary.dinnerSummary?.takeIf { it.isNotBlank() }?.let { add(it) }
        }
        return SmartspaceTarget(
            id = "household_glance",
            title = parts.joinToString(" · "),
            priority = 20,
            isAlert = false
        )
    }
}

class UpdateSmartspaceProvider : SmartspaceProvider {
    override fun provide(context: SmartspaceContext): SmartspaceTarget? = when (val state = context.updateState) {
        is UpdateState.Available -> SmartspaceTarget(
            id = "ota_available",
            title = "Update available · v${state.manifest.versionName} — tap to install",
            priority = 85,
            action = SmartspaceAction.TRIGGER_UPDATE
        )
        is UpdateState.Downloading -> SmartspaceTarget(
            id = "ota_downloading",
            title = "Downloading v${state.manifest.versionName}… ${state.progressPct}%",
            priority = 85,
            action = SmartspaceAction.TRIGGER_UPDATE
        )
        is UpdateState.ReadyToInstall -> SmartspaceTarget(
            id = "ota_ready",
            title = "Ready to install v${state.manifest.versionName} — tap",
            priority = 85,
            action = SmartspaceAction.TRIGGER_UPDATE
        )
        else -> null
    }
}
