package com.zeitlinfamily.openclawlauncher.data.homeassistant

import java.net.URI

// Match the Home dashboard targets. Avoid fuzzy matching or sending a command to
// an arbitrary similarly named entity when a device has been replaced.
internal const val HOUSE_GOODNIGHT = "script.house_goodnight"
internal const val LIVING_ROOM_TV = "media_player.smarttv_4k"
internal const val LIVING_ROOM_TV_REMOTE = "remote.smarttv_4k"

internal val HaEntity.hasKnownState: Boolean
    get() = state.isNotBlank() && !state.equals("unknown", true) && !state.equals("unavailable", true)

// These two dashboard lamps are switches in Home Assistant. Other plugs stay out of Lights.
internal val HaEntity.isDashboardLight: Boolean
    get() = domain == "light" || entityId == "switch.living_room_lamp" || entityId == "switch.smart_plug_2"

internal class HomeAssistantDashboard(
    private val entities: Map<String, HaEntity>,
    private val connection: HaConnectionState,
) {
    val online = connection.status == HaConnectionStatus.CONNECTED
    val goodnight = entities[HOUSE_GOODNIGHT]
    val canRunGoodnight = online && goodnight?.state == "off"
    val tv = entities[LIVING_ROOM_TV]
    val canPowerTv = online && tv?.hasKnownState == true &&
        (connection.isDemoMode || entities[LIVING_ROOM_TV_REMOTE]?.hasKnownState == true)

    val livingRoomLight = entities["switch.living_room_lamp"] ?: entities["light.living_room"]
    val entryLamp = entities["switch.smart_plug_2"]
    val sunRoomLights = entities["light.string_lights"]

    fun canToggleLight(light: HaEntity?): Boolean =
        online && (light?.state == "on" || light?.state == "off")

    fun camerasUrl(baseUrl: String): String? {
        if (!online || connection.isDemoMode) return null
        val uri = runCatching { URI(baseUrl.trim()) }.getOrNull() ?: return null
        val scheme = when (uri.scheme?.lowercase()) {
            "https", "wss" -> "https"
            "http", "ws" -> "http"
            else -> return null
        }
        if (uri.host == null || uri.userInfo != null || uri.port > 65535 || uri.port == 0) return null
        // Build from the configured origin alone. Do not forward paths, queries,
        // fragments or Home Assistant credentials to another app.
        return URI(scheme, null, uri.host, uri.port, "/cameras-live/cameras", null, null).toASCIIString()
    }
}

// The menu also exposes dates, ids and planning helpers. Only named meal
// sources belong on the wallpaper, regardless of HA's entity ordering.
private val dinnerSources = listOf(
    "tonights_dinner", "dinner_tonight", "todays_dinner", "dinner_today", "dinner",
    "tonights_menu", "menu_tonight", "todays_menu", "menu_today"
)
private val dateOrTime = Regex("""\d{4}-\d{1,2}-\d{1,2}([T ].*)?|\d{1,2}[/.-]\d{1,2}[/.-]\d{2,4}|\d{1,2}:\d{2}(:\d{2})?""")

internal fun Map<String, HaEntity>.tonightsDinner(): String? {
    for (source in dinnerSources) {
        for (domain in listOf("sensor", "input_text")) {
            val entity = this["$domain.$source"] ?: continue
            val text = entity.state.trim()
            if (!entity.hasKnownState || entity.deviceClass in setOf("date", "timestamp") ||
                dateOrTime.matches(text) || text.none { it.isLetter() } ||
                text.lowercase() in setOf("unknown", "unavailable", "none", "null", "on", "off", "n/a") ||
                text.startsWith('{') || text.startsWith('[')
            ) continue
            return text
        }
    }
    return null
}
