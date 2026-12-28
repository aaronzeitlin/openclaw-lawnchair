package com.zeitlinfamily.openclawlauncher.ui

import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaEntity
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeAssistantClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class BriefingTodayTest {
    @Test fun usesHomeWeatherAndTheReportedUnitOnly() {
        val json = """{"entity_id":"weather.home","state":"partlycloudy","attributes":{"temperature":7.1,"temperature_unit":"°C"}}"""
        val home = requireNotNull(HomeAssistantClient.parseEntity(Json.parseToJsonElement(json).jsonObject))
        assertEquals("7°C · Partly cloudy", briefingWeather(mapOf(home.entityId to home)))
        assertNull(briefingWeather(mapOf(home.entityId to home.copy(state = "unavailable"))))
        assertNull(briefingWeather(listOf("weather.a", "weather.b").associateWith { home.copy(entityId = it) }))
    }

    @Test fun countsOnlyHouseholdListsOnceAndSkipsUnknownItems() {
        val lists = mapOf("todo.groceries" to "3", "todo.shopping_list" to "3", "todo.chores" to "1",
            "todo.tasks" to "unknown", "todo.private" to "9").mapValues { (id, state) -> HaEntity(id, state, id) }
        assertEquals("3 grocery items · 1 chore", briefingLists(lists))
        assertNull(briefingLists(emptyMap()))
    }
}
