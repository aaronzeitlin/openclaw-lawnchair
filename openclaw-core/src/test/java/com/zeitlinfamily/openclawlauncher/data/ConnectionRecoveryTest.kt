package com.zeitlinfamily.openclawlauncher.data

import com.zeitlinfamily.openclawlauncher.data.homeassistant.*
import com.zeitlinfamily.openclawlauncher.data.openclaw.*
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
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
import org.junit.Assert.*
import org.junit.Test

class ConnectionRecoveryTest {
    @Test fun temporaryOutagesHaveShortForegroundRetriesAndBoundedBackgroundWork() {
        val visible = (0..12).map { SocketRetry.delayMs(it, visible = true) }
        val background = (0..12).map { SocketRetry.delayMs(it, visible = false) }
        assertEquals(listOf(1500L, 3000L, 6000L, 12000L, 24000L, 30000L), background.take(6))
        val retries = visible.runningReduce(Long::plus)
        for (outageMs in 0L..30000L step 100L) {
            assertTrue(retries.first { it > outageMs } - outageMs <= 5000)
        }
        assertEquals(30000L, visible.last())
        assertEquals(30000L, background.last())
    }

    @Test fun refreshRetriesTransportAndServerErrorsButStopsAtRejection() = runTest {
        var attempts = 0
        val result = retryTokenRefresh {
            when (++attempts) {
                1 -> Result.failure(IOException("network lost"))
                2 -> Result.failure(TokenEndpointFailure(503))
                3 -> Result.failure(TokenEndpointFailure(429))
                else -> Result.success("restored")
            }
        }
        assertEquals("restored", result.getOrThrow())
        assertEquals(10500L, testScheduler.currentTime)
        val denied = retryTokenRefresh<Unit> {
            attempts++
            Result.failure(TokenEndpointFailure(400))
        }
        assertTrue(denied.isFailure)
        assertEquals(5, attempts)
    }

    @Test fun credentialsRequiredOnlyForMissingOrRejectedCredentials() = runBlocking {
        val claw = OpenClawGatewayClient()
        val ha = HomeAssistantClient()
        claw.connect("wss://example.invalid", OpenClawAuthMode.TOKEN, "")
        ha.connect("https://example.invalid", "")
        assertTrue(claw.connectionState.value.requiresSignIn)
        assertTrue(ha.connectionState.value.requiresSignIn)
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(401))
            server.enqueue(MockResponse().setResponseCode(403))
            server.start()
            val url = server.url("/").toString()
            claw.connect(url, OpenClawAuthMode.TOKEN, "fixture")
            ha.connect(url, "fixture")
            withTimeout(8000) {
                claw.connectionState.first { it.requiresSignIn }
                ha.connectionState.first { it.requiresSignIn }
            }
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun homeRetainsReadOnlyStateAcrossLostSocketThenRefreshes() = runBlocking {
        val client = HomeAssistantClient()
        val active = AtomicReference<WebSocket>()
        fun snapshot(state: String) = MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                active.set(webSocket)
                webSocket.send("""{"type":"auth_required"}""")
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                val frame = Json.parseToJsonElement(text).jsonObject
                val type = frame["type"]!!.jsonPrimitive.content
                if (type == "auth") {
                    webSocket.send("""{"type":"auth_ok"}""")
                } else {
                    val id = frame["id"]
                    val result = if (type == "get_states") {
                        """[{"entity_id":"light.living_room","state":"$state","attributes":{"friendly_name":"Living Room"}}]"""
                    } else "[]"
                    webSocket.send("""{"id":$id,"type":"result","success":true,"result":$result}""")
                }
            }
        })
        MockWebServer().use { server ->
            server.enqueue(snapshot("on"))
            server.enqueue(snapshot("off"))
            server.start()
            try {
                client.connect(server.url("/").toString(), "fixture")
                withTimeout(12000) {
                    client.connectionState.first { it.status == HaConnectionStatus.CONNECTED }
                    active.get().close(1001, "network changed")
                    val lost = client.connectionState.first { it.status != HaConnectionStatus.CONNECTED }
                    assertFalse(lost.requiresSignIn)
                    assertEquals(1, client.summary.value.lightsOnCount)
                    assertTrue(client.toggleEntity(client.entities.value.values.single()).isFailure)
                    client.connectionState.first { it.status == HaConnectionStatus.CONNECTED }
                    assertEquals(0, client.summary.value.lightsOnCount)
                    assertEquals(2, server.requestCount)
                }
            } finally {
                client.disconnect(clearState = true)
            }
            assertTrue(client.entities.value.isEmpty())
        }
    }

    @Test fun gatewayRetainsChatsAndReleasesInterruptedStreamDuringRetry() = runBlocking {
        val client = OpenClawGatewayClient()
        val key = "agent:owner:main"
        val active = AtomicReference<WebSocket>()
        fun gateway() = MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                active.set(webSocket)
                webSocket.send("""{"type":"event","event":"connect.challenge","payload":{}}""")
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                val frame = Json.parseToJsonElement(text).jsonObject
                val id = frame["id"]
                val payload = when (frame["method"]!!.jsonPrimitive.content) {
                    "sessions.list" -> """{"sessions":[{"key":"$key","updatedAt":123}]}"""
                    "agents.list" -> """{"agents":[{"id":"owner"}]}"""
                    "exec.approval.list" -> """{"approvals":[]}"""
                    else -> "{}"
                }
                webSocket.send("""{"type":"res","id":$id,"ok":true,"payload":$payload}""")
            }
        })
        MockWebServer().use { server ->
            server.enqueue(gateway())
            server.enqueue(gateway())
            server.start()
            try {
                client.connect(server.url("/").toString(), OpenClawAuthMode.TOKEN, "fixture")
                withTimeout(12000) {
                    client.sessions.first { it.singleOrNull()?.updatedAtMs == 123L }
                    client.sendMessage("owner", key, "hello").getOrThrow()
                    active.get().send("""{"type":"event","event":"chat","payload":{"sessionKey":"$key","state":"delta","delta":"hi"}}""")
                    client.streamingBySession.first { it.isNotEmpty() }
                    active.get().close(1001, "network changed")
                    val lost = client.connectionState.first { it.status != GatewayConnectionStatus.CONNECTED }
                    assertFalse(lost.requiresSignIn)
                    assertTrue(client.streamingBySession.value.isEmpty())
                    assertTrue(client.sendMessage("owner", key, "offline").isFailure)
                    assertEquals("hello", client.messagesBySession.value[key]?.single()?.text)
                    client.connectionState.first { it.status == GatewayConnectionStatus.CONNECTED }
                    assertEquals(2, server.requestCount)
                }
            } finally {
                client.disconnect(clearState = true)
            }
            assertTrue(client.messagesBySession.value.isEmpty())
        }
    }
}
