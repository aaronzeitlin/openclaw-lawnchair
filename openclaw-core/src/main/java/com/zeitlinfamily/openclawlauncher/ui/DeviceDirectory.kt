package com.zeitlinfamily.openclawlauncher.ui

import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaEntity
import com.zeitlinfamily.openclawlauncher.data.homeassistant.hasKnownState
import com.zeitlinfamily.openclawlauncher.data.homeassistant.isDashboardLight

internal enum class DeviceScope(val label: String) {
    DEVICES("Devices"), DETAILS("Details"), OFFLINE("Offline")
}

private val contactClasses = setOf("door", "garage_door", "window", "opening", "lock")
private val detailDomains = setOf("input_boolean", "scene", "script", "todo")
private val auxiliaryDomains = setOf("light", "switch", "binary_sensor")
private val auxiliarySwitch = Regex(
    """(?:^| )(?:auto (?:off|update)|led|indicator light|cloud connection|(?:motion|person|tamper|sound|vehicle|pet) detection|open deadline alerted)(?: enabled| switch)?$"""
)
private val separators = Regex("[_. /-]+")
private fun String.normalized() = lowercase().replace(separators, " ").trim()

// Presentation only. Never use a label or a search match to route a command.
internal val HaEntity.directoryScope: DeviceScope
    get() = when {
        !hasKnownState -> DeviceScope.OFFLINE
        domain == "binary_sensor" && deviceClass !in contactClasses -> DeviceScope.DETAILS
        domain in detailDomains -> DeviceScope.DETAILS
        domain in auxiliaryDomains &&
            (auxiliarySwitch.containsMatchIn(friendlyName.normalized()) ||
                auxiliarySwitch.containsMatchIn(entityId.normalized())) -> DeviceScope.DETAILS
        else -> DeviceScope.DEVICES
    }

internal enum class DeviceSection(val title: String) {
    ACCESS("Doors, locks & windows"), LIGHTS("Lights"), CLIMATE("Climate"), MEDIA("Media"),
    SWITCHES("Switches"), CLEANING("Cleaning"), SENSORS("Sensors"), SCENES("Scenes & scripts"), LISTS("Lists")
}

private val HaEntity.section: DeviceSection
    get() = when {
        isDashboardLight -> DeviceSection.LIGHTS
        domain == "lock" || domain == "cover" || deviceClass in contactClasses -> DeviceSection.ACCESS
        domain == "climate" || domain == "fan" -> DeviceSection.CLIMATE
        domain == "media_player" -> DeviceSection.MEDIA
        domain == "vacuum" -> DeviceSection.CLEANING
        domain == "binary_sensor" -> DeviceSection.SENSORS
        domain == "scene" || domain == "script" -> DeviceSection.SCENES
        domain == "todo" -> DeviceSection.LISTS
        else -> DeviceSection.SWITCHES
    }

internal fun directoryGroups(
    entities: List<HaEntity>,
    scope: DeviceScope,
    query: String
): Map<DeviceSection, List<HaEntity>> {
    val terms = query.normalized().split(' ').filter { it.isNotBlank() }
    return entities.filter { device ->
        if (terms.isEmpty()) return@filter device.directoryScope == scope
        val text = listOfNotNull(
            device.friendlyName, device.areaName, device.entityId, device.deviceClass, device.displayState
        ).joinToString(" ").normalized()
        terms.all { it in text }
    }.groupBy { it.section }.toSortedMap()
}

internal val HaEntity.directoryAction: String?
    get() = when {
        !isControllable || !hasKnownState -> null
        domain == "lock" -> if (state.equals("locked", true)) "Unlock" else "Lock"
        domain == "cover" -> if (isActive) "Close" else "Open"
        domain == "vacuum" -> if (isActive) "Return to base" else "Start"
        domain == "media_player" -> if (state.equals("off", true)) "Turn on" else "Play / pause"
        domain == "scene" || domain == "script" -> "Run"
        isActive -> "Turn off"
        else -> "Turn on"
    }
