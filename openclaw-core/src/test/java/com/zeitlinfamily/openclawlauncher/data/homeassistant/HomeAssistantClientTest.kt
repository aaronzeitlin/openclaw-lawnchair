package com.zeitlinfamily.openclawlauncher.data.homeassistant

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeAssistantClientTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun glanceUsesTheMealInsteadOfMenuDatesAndHelpers() {
        fun dinner(vararg values: Pair<String, String>) = HomeAssistantClient.computeSummary(
            values.associate { (id, state) -> id to HaEntity(id, state, id) }
        ).dinnerSummary
        val date = "sensor.menu_date" to "2026-12-27"
        val meal = "sensor.tonights_dinner" to " Tacos "
        val other = "input_text.dinner" to "Pizza"
        assertEquals(null, dinner(date, "sensor.dinner_reminder" to "Tomorrow", "sensor.menu" to "2026-12-27"))
        assertEquals("Tacos", dinner(date, other, meal))
        assertEquals("Tacos", dinner(meal, other, date))
        assertEquals("Pizza", dinner("sensor.tonights_dinner" to "2026-12-27T00:00:00Z", other))
        for (invalid in listOf("unavailable", "Unknown", "None", "12/27/26", "18:00", "42", "[private]")) {
            assertEquals(null, dinner("input_text.menu_today" to invalid))
        }
    }

    @Test
    fun buildsWebSocketEndpoint() {
        assertEquals(
            "wss://home.zeitlinfamily.com/api/websocket",
            HomeAssistantClient.toWebSocketEndpoint("https://home.zeitlinfamily.com/")
        )
        assertEquals(
            "ws://192.168.88.10:8123/api/websocket",
            HomeAssistantClient.toWebSocketEndpoint("http://192.168.88.10:8123")
        )
    }

    @Test
    fun computesSummaryFromExteriorDoorGroupAndLocks() {
        val entities = mapOf(
            "light.kitchen" to HaEntity("light.kitchen", "on", "Kitchen", brightnessPct = 75),
            "light.patio" to HaEntity("light.patio", "off", "Patio"),
            "binary_sensor.back_door" to HaEntity("binary_sensor.back_door", "on", "Back Door", deviceClass = "door"),
            "binary_sensor.garage_door" to HaEntity("binary_sensor.garage_door", "off", "Garage Door", deviceClass = "garage_door"),
            "group.exterior_doors" to HaEntity(
                "group.exterior_doors", "on", "Exterior Doors",
                groupMembers = listOf("binary_sensor.back_door", "binary_sensor.garage_door")
            ),
            "lock.front_door" to HaEntity("lock.front_door", "unlocked", "Front Door"),
            "sensor.tonights_dinner" to HaEntity("sensor.tonights_dinner", "Pasta Primavera", "Tonight's Dinner")
        )

        val summary = HomeAssistantClient.computeSummary(entities)
        assertEquals(1, summary.lightsOnCount)
        assertEquals(2, summary.lightsTotalCount)
        assertEquals(listOf("Back Door"), summary.openDoors.map { it.friendlyName })
        assertEquals(listOf("Front Door"), summary.unlockedLocks.map { it.friendlyName })
        assertEquals("Pasta Primavera", summary.dinnerSummary)
        assertTrue(summary.hasAttentionAlerts)
    }

    @Test
    fun connectsAuthenticatesAndReceivesLiveStateChanges() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                private var subscribed = false
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send("""{"type":"auth_required","ha_version":"2026.12.1"}""")
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val frame = json.parseToJsonElement(text).jsonObject
                    when (frame["type"]?.jsonPrimitive?.content) {
                        "auth" -> webSocket.send("""{"type":"auth_ok","ha_version":"2026.12.1"}""")
                        "config/area_registry/list" -> {
                            val id = frame["id"]!!.jsonPrimitive.int
                            webSocket.send("""{"id":$id,"type":"result","success":true,"result":[{"area_id":"living","name":"Living Room"}]}""")
                        }
                        "config/entity_registry/list" -> {
                            val id = frame["id"]!!.jsonPrimitive.int
                            webSocket.send("""{"id":$id,"type":"result","success":true,"result":[{"entity_id":"light.living_room","area_id":"living"}]}""")
                        }
                        "subscribe_events" -> {
                            subscribed = true
                            val id = frame["id"]!!.jsonPrimitive.int
                            webSocket.send("""{"id":$id,"type":"result","success":true,"result":null}""")
                        }
                        "get_states" -> {
                            val id = frame["id"]!!.jsonPrimitive.int
                            webSocket.send(
                                """{"id":$id,"type":"result","success":true,"result":[{"entity_id":"light.living_room","state":"off","attributes":{"friendly_name":"Living Room"}}]}"""
                            )
                            if (subscribed) webSocket.send(
                                """{"type":"event","event":{"event_type":"state_changed","data":{"new_state":{"entity_id":"light.living_room","state":"on","attributes":{"friendly_name":"Living Room","brightness":204}}}}}"""
                            )
                        }
                    }
                }
            })
        )
        server.start()
        try {
            val client = HomeAssistantClient()
            client.connect(server.url("/").toString(), "fake-llat")

            var waited = 0
            while ((client.entities.value["light.living_room"]?.state != "on" ||
                    client.connectionState.value.status != HaConnectionStatus.CONNECTED) && waited < 40) {
                delay(50)
                waited++
            }
            assertEquals(HaConnectionStatus.CONNECTED, client.connectionState.value.status)
            val living = client.entities.value["light.living_room"]!!
            assertEquals("on", living.state)
            assertEquals("Living Room", living.areaName)
            assertEquals(80, living.brightnessPct)
            assertFalse(client.summary.value.hasAttentionAlerts)
            client.disconnect()
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun invokesOnAuthInvalidWhenTokenRejected() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send("""{"type":"auth_required","ha_version":"2026.12.1"}""")
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    webSocket.send("""{"type":"auth_invalid","message":"Expired token"}""")
                    webSocket.close(1000, null)
                }
            })
        )
        server.start()
        try {
            var authInvalidCount = 0
            val client = HomeAssistantClient().apply {
                onAuthInvalid = { authInvalidCount++ }
            }
            client.connect(server.url("/").toString(), "expired-token")

            var waited = 0
            while (authInvalidCount == 0 && waited < 40) {
                delay(50)
                waited++
            }
            assertEquals(1, authInvalidCount)
            assertEquals(HaConnectionStatus.ERROR, client.connectionState.value.status)
            client.disconnect()
        } finally {
            server.shutdown()
        }
    }
}
