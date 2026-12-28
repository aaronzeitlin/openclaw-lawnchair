package com.zeitlinfamily.openclawlauncher.data.homeassistant

enum class HaConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

data class HaConnectionState(
    val status: HaConnectionStatus = HaConnectionStatus.DISCONNECTED,
    val detail: String = "Not configured",
    val haVersion: String? = null,
    val isDemoMode: Boolean = false,
    val requiresSignIn: Boolean = false
)

internal fun Double.degrees(): String = toString().removeSuffix(".0") + "°"

data class HaEntity(
    val entityId: String,
    val state: String,
    val friendlyName: String,
    val domain: String = entityId.substringBefore('.'),
    val areaName: String? = null,
    val unitOfMeasurement: String? = null,
    val deviceClass: String? = null,
    val brightnessPct: Int? = null,
    val currentTemp: Double? = null,
    val targetTemp: Double? = null,
    val hvacAction: String? = null,
    val mediaTitle: String? = null,
    val batteryLevel: Int? = null,
    val groupMembers: List<String> = emptyList(),
    val lastChanged: String? = null,
    val familyEvent: String? = null,
    val supportsClose: Boolean = false,
    val weatherReading: String? = null
) {
    val isActive: Boolean
        get() = when (domain) {
            "light", "switch", "fan", "input_boolean", "automation", "media_player" ->
                state.lowercase() in setOf("on", "playing", "paused", "idle", "home")
            "lock" -> state.equals("locked", ignoreCase = true)
            "cover" -> state.equals("open", ignoreCase = true) || state.equals("opening", ignoreCase = true)
            "vacuum" -> state.lowercase() in setOf("cleaning", "returning")
            "binary_sensor" -> state.equals("on", ignoreCase = true)
            "climate" -> hasKnownState && !state.equals("off", ignoreCase = true)
            else -> state.equals("on", ignoreCase = true)
        }

    val isControllable: Boolean
        get() = domain in setOf(
            "light", "switch", "fan", "lock", "cover", "climate",
            "vacuum", "media_player", "scene", "script", "input_boolean"
        )

    val displayState: String
        get() = when {
            state.equals("unavailable", ignoreCase = true) -> "Unavailable"
            !hasKnownState -> "Unknown"
            domain == "binary_sensor" && state != "on" && state != "off" -> "Unknown"
            else -> knownDisplayState()
        }

    private fun knownDisplayState(): String = when (domain) {
        "light" -> if (isActive && brightnessPct != null) "${brightnessPct}%" else state.replaceFirstChar { it.uppercase() }
        "climate" -> buildString {
            currentTemp?.let { append(it.degrees()) }
            targetTemp?.let {
                if (isNotEmpty()) append(" → ")
                append(it.degrees())
            }
            if (isEmpty()) append(state.replaceFirstChar { it.uppercase() })
        }
        "media_player" -> mediaTitle?.takeIf { isActive && it.isNotBlank() } ?: state.replaceFirstChar { it.uppercase() }
        "sensor" -> if (!unitOfMeasurement.isNullOrBlank()) "$state $unitOfMeasurement" else state
        "binary_sensor" -> when (deviceClass) {
            "door", "garage_door", "window", "opening" -> if (state == "on") "Open" else "Closed"
            "motion", "occupancy" -> if (state == "on") "Detected" else "Clear"
            "battery" -> if (state == "on") "Low" else "Normal"
            else -> if (state == "on") "Active" else "Clear"
        }
        else -> state.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }
}

data class HaTodoItem(
    val uid: String,
    val summary: String,
    val status: String
) {
    val isCompleted: Boolean get() = status.equals("completed", ignoreCase = true)
}

data class HaAssistResult(
    val prompt: String,
    val speech: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class HomeSummary(
    val lightsOnCount: Int = 0,
    val lightsTotalCount: Int = 0,
    val openDoors: List<HaEntity> = emptyList(),
    val unlockedLocks: List<HaEntity> = emptyList(),
    val lowBatteries: List<HaEntity> = emptyList(),
    val primaryClimate: HaEntity? = null,
    val vacuum: HaEntity? = null,
    val dinnerSummary: String? = null,
    val snoozed: List<HomeAlert> = emptyList(),
    val dismissed: List<HomeAlert> = emptyList()
) {
    val hasAttentionAlerts: Boolean
        get() = openDoors.isNotEmpty() || unlockedLocks.isNotEmpty() || lowBatteries.isNotEmpty()
}

enum class HaFilterCategory(val label: String) {
    FAVORITES("Pinned"),
    LIGHTS("Lights"),
    CLIMATE("Climate"),
    SECURITY("Doors & Locks"),
    MEDIA_VACUUM("TV & Vacuum"),
    SCENES("Scenes & Scripts"),
    LISTS("Lists"),
    ALL("All")
}
