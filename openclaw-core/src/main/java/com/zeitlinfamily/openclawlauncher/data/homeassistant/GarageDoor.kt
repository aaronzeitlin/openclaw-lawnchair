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

// A sensor or a friendly-name match can explain an alert but cannot authorize motion.
internal const val GARAGE_COVER = "cover.garage_door_1"

internal fun Map<String, HaEntity>.closableGarage(alert: HomeAlert): HaEntity? {
    if (alert.kind != AlertKind.DOOR ||
        alert.entity.entityId !in setOf(GARAGE_COVER, "binary_sensor.garage_door_1") ||
        values.openGarageOne() != alert.entity
    ) return null
    return get(GARAGE_COVER)?.takeIf {
        it.entityId == GARAGE_COVER && it.domain == "cover" && it.state == "open" &&
            it.deviceClass == "garage" && it.supportsClose && it.groupMembers.isEmpty()
    }
}

internal val HaEntity.requiresGarageConfirmation: Boolean
    get() = domain == "cover" && (deviceClass == "garage" || isGarageOne)

// Group membership can change after a tile has rendered. Never route a group
// that includes a garage through the ordinary open/close toggle.
internal fun Map<String, HaEntity>.includesGarage(entity: HaEntity): Boolean {
    if (entity.domain != "cover") return false
    if (entity.requiresGarageConfirmation) return true
    val remaining = ArrayDeque<String>()
    remaining.add(entity.entityId)
    remaining.addAll(entity.groupMembers)
    val visited = mutableSetOf<String>()
    while (remaining.isNotEmpty()) {
        val id = remaining.removeFirst()
        if (!visited.add(id)) continue
        if (id == GARAGE_COVER) return true
        val member = this[id] ?: continue
        if (member.requiresGarageConfirmation) return true
        remaining.addAll(member.groupMembers)
    }
    return false
}
