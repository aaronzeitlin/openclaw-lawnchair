package com.zeitlinfamily.openclawlauncher.ui

import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaEntity
import com.zeitlinfamily.openclawlauncher.data.homeassistant.hasKnownState

internal val HaEntity.hasInlineControls: Boolean
    get() = (domain == "light" && isActive) || (domain == "climate" && hasKnownState && targetTemp != null)

// Preserve dashboard order. An unpaired device gets the entire row, just like a slider.
internal fun homeDeviceRows(devices: List<HaEntity>, pairCompact: Boolean): List<List<HaEntity>> = buildList {
    var i = 0
    while (i < devices.size) {
        val first = devices[i++]
        val second = devices.getOrNull(i)
        if (pairCompact && !first.hasInlineControls && second != null && !second.hasInlineControls) {
            add(listOf(first, second))
            i++
        } else {
            add(listOf(first))
        }
    }
}
