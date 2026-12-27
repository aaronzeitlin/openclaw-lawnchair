package com.zeitlinfamily.openclawlauncher.smartspace

import com.zeitlinfamily.openclawlauncher.data.homeassistant.AlertKind
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeSummary
import com.zeitlinfamily.openclawlauncher.data.homeassistant.alerts
import com.zeitlinfamily.openclawlauncher.data.update.UpdateState
import com.zeitlinfamily.openclawlauncher.ui.ghostBuild
import kotlin.math.roundToInt

/** The compact Home row can fit two short lines alongside the four shortcuts. */
data class GlanceCopy(val title: String, val detail: String? = null)

private val spaces = Regex("\\s+")
private fun String.singleLine() = trim().replace(spaces, " ")

fun HomeSummary.attentionCopy(): GlanceCopy? {
    val visible = alerts
    val first = visible.firstOrNull() ?: return null
    val count = visible.count { it.kind == first.kind }
    val title = if (count == 1) first.entity.friendlyName.singleLine() else when (first.kind) {
        AlertKind.DOOR -> "$count doors open"
        AlertKind.LOCK -> "$count locks unlocked"
        AlertKind.BATTERY -> "$count low batteries"
    }
    val more = visible.size - count
    val detail = listOfNotNull(
        first.kind.label.takeIf { count == 1 },
        "$more more".takeIf { more > 0 }
    ).joinToString(" · ").ifEmpty { null }
    return GlanceCopy(title, detail)
}

fun HomeSummary.householdCopy(): GlanceCopy? {
    val meal = dinnerSummary?.singleLine()?.takeIf { it.isNotEmpty() }
    val temp = primaryClimate?.currentTemp?.takeIf { it.isFinite() }?.let { "${it.roundToInt()}°" }
    val lights = when (lightsOnCount) {
        0 -> null
        1 -> "1 light on"
        else -> "$lightsOnCount lights on"
    }
    return when {
        lights == null && meal == null -> null
        meal == null -> GlanceCopy(requireNotNull(lights), temp?.let { "$it indoors" })
        else -> GlanceCopy(listOfNotNull(lights ?: "Dinner", temp).joinToString(" · "), meal)
    }
}

fun UpdateState.glanceCopy(): GlanceCopy? = when (this) {
    is UpdateState.Available -> GlanceCopy("Build ${ghostBuild(manifest.versionCode)}", "View update")
    is UpdateState.Downloading -> GlanceCopy("Build ${ghostBuild(manifest.versionCode)}", "Downloading $progressPct%")
    is UpdateState.ReadyToInstall -> GlanceCopy("Build ${ghostBuild(manifest.versionCode)}", "Ready to install")
    else -> null
}
