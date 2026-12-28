package com.zeitlinfamily.openclawlauncher.data.homeassistant

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.util.concurrent.ConcurrentLinkedQueue
import org.junit.Assert.*
import org.junit.Test

class GarageCloseTest {
    private val door = HaEntity(GARAGE_COVER, "open", "Garage Door 1", deviceClass = "garage", supportsClose = true)
    private val contact = HaEntity("binary_sensor.garage_door_1", "on", "Garage Door 1", deviceClass = "garage_door")
    private fun devices(vararg entities: HaEntity) = entities.associateBy { it.entityId }
    private fun alert(entity: HaEntity) = HomeAlert(AlertKind.DOOR, entity)

    @Test fun onlyTheExactOpenCoverCanMove() {
        assertEquals(door, devices(door).closableGarage(alert(door)))
        assertEquals(door, devices(contact, door).closableGarage(alert(contact)))
        assertNull(devices(contact).closableGarage(alert(contact)))
        assertNull(devices(contact, door).closableGarage(HomeAlert(AlertKind.BATTERY, contact)))
        assertNull(devices(door, contact.copy(state = "off")).closableGarage(alert(door)))
        assertNull(devices(door).closableGarage(alert(door.copy(lastChanged = "stale"))))
        for (other in listOf(door.copy(entityId = "cover.garage_door_10"), door.copy(deviceClass = "blind"), door.copy(supportsClose = false),
            door.copy(groupMembers = listOf("cover.garage_door_2")), door.copy(state = "closing"),
            door.copy(state = "opening"), door.copy(state = "closed"), door.copy(state = "unavailable"))) {
            assertNull(devices(other).closableGarage(alert(other)))
        }
    }

    @Test fun coverGroupCannotBypassConfirmation() {
        val blinds = HaEntity("cover.blinds", "open", "Blinds")
        val mixed = HaEntity("cover.mixed", "open", "Mixed", groupMembers = listOf(GARAGE_COVER, blinds.entityId))
        val outer = HaEntity("cover.outer", "open", "Outer", groupMembers = listOf(mixed.entityId))
        val state = devices(mixed, outer, blinds)
        assertTrue(state.includesGarage(mixed))
        assertTrue(state.includesGarage(outer))
        assertFalse(state.includesGarage(blinds))
    }

    @Test fun wrongAccountAndRepeatedConfirmationCannotOpenGarage() = runBlocking {
        val client = HomeAssistantClient()
        client.enableDemoMode()
        val generation = client.accountGeneration.value
        val entity = client.entities.value.getValue(GARAGE_COVER)
        assertTrue(client.closeGarage(alert(entity), entity, generation + 1).isFailure)
        assertTrue(client.closeGarage(alert(entity), entity, generation).isSuccess)
        assertTrue(client.closeGarage(alert(entity), entity, generation).isFailure)
        assertEquals("closed", client.entities.value.getValue(GARAGE_COVER).state)
        assertTrue(client.summary.value.openDoors.isEmpty())
    }
    private fun state(features: String) = """{"entity_id":"cover.garage_door_1","state":"open",
        "attributes":{"device_class":"garage","friendly_name":"Garage Door 1"$features}}"""

    @Test fun requiresAdvertisedCloseCapability() {
        for (mask in listOf(null, -1, 0, 1, 4, 2, 3, 15)) {
            val json = state(mask?.let { ""","supported_features":$it""" }.orEmpty())
            val parsed = requireNotNull(HomeAssistantClient.parseEntity(Json.parseToJsonElement(json).jsonObject))
            assertEquals(mask in listOf(2, 3, 15), devices(parsed).closableGarage(alert(parsed)) != null)
        }
    }

    @Test fun liveProtocolSendsOnlyExplicitCloseAndRefusesStaleState() = runBlocking {
        val commands = ConcurrentLinkedQueue<JsonObject>()
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send("""{"type":"auth_required"}""")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val frame = Json.parseToJsonElement(text).jsonObject
                val type = frame.getValue("type").jsonPrimitive.content
                if (type == "auth") {
                    webSocket.send("""{"type":"auth_ok"}""")
                    return
                }
                val features = ""","supported_features":3"""
                val result = if (type == "get_states") "[${state(features)}]" else "[]"
                if (type == "call_service") {
                    commands.add(frame)
                    webSocket.send("""{"type":"event","event":{"event_type":"state_changed",
                        "data":{"entity_id":"$GARAGE_COVER","new_state":null}}}""")
                }
                webSocket.send("""{"id":${frame["id"]},"type":"result","success":true,"result":$result}""")
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }
        }
        MockWebServer().use { server ->
            server.enqueue(MockResponse().withWebSocketUpgrade(listener))
            val client = HomeAssistantClient()
            try {
                client.connect(server.url("/").toString(), "fixture")
                withTimeout(8000) {
                    client.connectionState.first { it.status == HaConnectionStatus.CONNECTED }
                    val cover = client.entities.value.getValue(GARAGE_COVER)
                    val generation = client.accountGeneration.value
                    assertTrue(client.toggleEntity(cover).isFailure)
                    assertTrue(client.toggleEntity(cover.copy(state = "closed")).isFailure)
                    assertTrue(client.toggleEntity(cover.copy(entityId = "cover.other")).isFailure)
                    assertTrue(client.toggleEntity(HaEntity("cover.removed", "open", "Missing")).isFailure)
                    client.closeGarage(alert(cover), cover, generation).getOrThrow()
                    assertTrue(client.closeGarage(alert(cover), cover, generation).isFailure)
                    val sent = commands.single()
                    assertEquals("cover", sent.getValue("domain").jsonPrimitive.content)
                    assertEquals("close_cover", sent.getValue("service").jsonPrimitive.content)
                    assertEquals(GARAGE_COVER, sent.getValue("service_data").jsonObject.getValue("entity_id").jsonPrimitive.content)
                }
            } finally {
                client.disconnect()
            }
        }
    }
}
