package com.zeitlinfamily.openclawlauncher.runtime

import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeAssistantClient
import com.zeitlinfamily.openclawlauncher.data.openclaw.GatewayConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAuthMode
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawGatewayClient
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteChangesTest {
    @Test fun changesAreCoalescedAndLossCancelsInFlightVerification() = runTest {
        var stale = false
        var starts = 0
        var completions = 0
        val routes = RouteChanges<Int>(this, { stale = true }) {
            starts++
            delay(200)
            completions++
            stale = false
        }
        val wifi = Route(wifi = true, cellular = false, vpn = true, validated = false)
        routes.available(1)
        routes.capabilities(1, wifi)
        routes.capabilities(1, wifi.copy(validated = true))
        delay(200)
        routes.available(2)
        routes.lost(1)
        routes.capabilities(2, wifi)
        delay(300)
        assertTrue(stale)
        assertEquals(0, starts)
        delay(200)
        routes.lost(2)
        delay(1000)
        assertEquals(1, starts)
        assertEquals(0, completions)
        routes.available(3)
        routes.capabilities(3, wifi)
        delay(700)
        routes.capabilities(3, wifi)
        delay(700)
        assertEquals(1, completions)
        routes.capabilities(3, wifi.copy(wifi = false, cellular = true))
        assertTrue(stale)
        delay(700)
        assertEquals(2, completions)
    }

    @Test fun healthyGatewayKeepsTheLiveRunAndNeverResendsChat() = runBlocking {
        val client = OpenClawGatewayClient()
        val calls = ConcurrentLinkedQueue<String>()
        MockWebServer().use { server ->
            server.enqueue(socket { method ->
                calls.add(method)
                if (method == "sessions.list") """{"sessions":[]}""" else "{}"
            })
            server.start()
            try {
                withTimeout(8000) {
                    client.connect(server.url("/").toString(), OpenClawAuthMode.NONE, "")
                    client.connectionState.first { it.status == GatewayConnectionStatus.CONNECTED }
                    client.sendMessage("owner", "thread", "hello").getOrThrow()
                    client.markRouteUncertain()
                    assertTrue(client.sendMessage("owner", "thread", "hello").isFailure)
                    client.checkRoute()
                    assertEquals(GatewayConnectionStatus.CONNECTED, client.connectionState.value.status)
                    assertNotNull(client.lastUpdateMs)
                    assertTrue("thread" in client.streamingBySession.value)
                    assertEquals(1, calls.count { it == "chat.send" })
                    assertEquals(1, server.requestCount)
                }
            } finally {
                client.disconnect(clearState = true)
            }
        }
    }

    @Test fun homeRequiresFreshSnapshotAndDoesNotSubscribeOrToggleTwice() = runBlocking {
        val client = HomeAssistantClient()
        val calls = ConcurrentLinkedQueue<String>()
        MockWebServer().use { server ->
            server.enqueue(socket(home = true) { method ->
                calls.add(method)
                if (method == "get_states") {
                    val state = if (calls.count { it == method } == 1) "on" else "off"
                    """[{"entity_id":"light.living_room","state":"$state"}]"""
                } else "[]"
            })
            server.start()
            try {
                withTimeout(8000) {
                    client.connect(server.url("/").toString(), "fixture")
                    client.connectionState.first { it.status == HaConnectionStatus.CONNECTED }
                    val lamp = client.entities.value.values.single()
                    client.toggleEntity(lamp).getOrThrow()
                    client.markRouteUncertain()
                    assertTrue(client.toggleEntity(lamp).isFailure)
                    assertEquals("on", client.entities.value.values.single().state)
                    client.checkRoute()
                    assertEquals(HaConnectionStatus.CONNECTED, client.connectionState.value.status)
                    assertNotNull(client.lastUpdateMs)
                    assertEquals("off", client.entities.value.values.single().state)
                    assertEquals(1, calls.count { it == "subscribe_events" })
                    assertEquals(1, calls.count { it == "call_service" })
                    assertEquals(1, server.requestCount)
                }
            } finally {
                client.disconnect(clearState = true)
            }
        }
    }

    @Test fun unansweredProbeReplacesOnlyTheStalledSocket() = runBlocking {
        val client = OpenClawGatewayClient()
        MockWebServer().use { server ->
            var reads = 0
            server.enqueue(socket { method ->
                when {
                    method != "sessions.list" -> "{}"
                    ++reads == 1 -> """{"sessions":[{"key":"thread"}]}"""
                    else -> null
                }
            })
            server.enqueue(socket { method ->
                if (method == "sessions.list") """{"sessions":[{"key":"updated"}]}""" else "{}"
            })
            server.start()
            try {
                withTimeout(10000) {
                    client.connect(server.url("/").toString(), OpenClawAuthMode.NONE, "")
                    client.sessions.first { it.singleOrNull()?.key == "thread" }
                    client.markRouteUncertain()
                    client.checkRoute()
                    client.sessions.first { it.singleOrNull()?.key == "updated" }
                    assertEquals(GatewayConnectionStatus.CONNECTED, client.connectionState.value.status)
                    assertEquals(2, server.requestCount)
                }
            } finally {
                client.disconnect(clearState = true)
            }
        }
    }

    private fun socket(home: Boolean = false, reply: (String) -> String?) =
        MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(if (home) """{"type":"auth_required"}""" else """{"type":"event","event":"connect.challenge","payload":{}}""")
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val frame = Json.parseToJsonElement(text).jsonObject
                val method = (frame["method"] ?: frame.getValue("type")).jsonPrimitive.content
                val id = frame["id"]
                val payload = reply(method) ?: return
                webSocket.send(when {
                    method == "auth" -> """{"type":"auth_ok"}"""
                    home -> """{"type":"result","id":$id,"success":true,"result":$payload}"""
                    else -> """{"type":"res","id":$id,"ok":true,"payload":$payload}"""
                })
            }
        })
}
