package com.zeitlinfamily.openclawlauncher.data.homeassistant

internal val HaEntity.isGarageOne: Boolean
    get() = (domain == "cover" || domain == "binary_sensor") &&
        (entityId == "cover.garage_door_1" || entityId == "binary_sensor.garage_door_1" ||
            friendlyName.trim().equals("Garage Door 1", true))

// Some installations expose both a cover and a contact sensor for one door.
// Don't report a transition, an unavailable sensor or conflicting states as confirmed open.
internal fun Collection<HaEntity>.openGarageOne(): HaEntity? {
    var garage: HaEntity? = null
    for (entity in this) {
        if (!entity.isGarageOne) continue
        val open = if (entity.domain == "cover") "open" else "on"
        if (entity.state != open) return null
        if (garage == null || entity.domain == "binary_sensor") garage = entity
    }
    return garage
}
