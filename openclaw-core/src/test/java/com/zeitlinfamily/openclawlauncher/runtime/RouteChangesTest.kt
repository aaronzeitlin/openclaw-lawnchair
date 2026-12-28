package com.zeitlinfamily.openclawlauncher.runtime

import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeAssistantClient
import com.zeitlinfamily.openclawlauncher.data.openclaw.GatewayConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAuthMode
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawGatewayClient
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteChangesTest {
    @Test fun vpnAddressChangesAndValidationFlappingDoNotStarveRechecks() = runTest {
        var verified = 0
        val routes = RouteChanges<Int>(this, {}) { delay(100); verified++ }
        val vpn = Route(false, false, true, true)
        val first = LinkShape("tun0", emptySet(), emptyList())
        routes.available(1)
        routes.capabilities(1, vpn)
        routes.link(1, first)
        repeat(5) { delay(100); routes.capabilities(1, vpn.copy(validated = it % 2 == 1)) }
        delay(100)
        assertEquals(1, verified)
        routes.link(1, first.copy(dns = listOf(java.net.InetAddress.getLoopbackAddress())))
        delay(600)
        assertEquals(2, verified)
        routes.available(2)
        routes.link(2, first)
        delay(600)
        routes.link(1, first.copy(device = "stale"))
        routes.link(2, first)
        delay(600)
        assertEquals(3, verified)
    }

    @Test fun wakingOnTheSameNetworkChecksOnceAndRespectsLossAndPendingHandovers() = runTest {
        var checks = 0
        var invalidations = 0
        val routes = RouteChanges<Int>(this, { invalidations++ }) {
            checks++
            delay(200)
        }
        routes.available(1)
        routes.resumed(30_000)
        delay(800)
        assertEquals(1, checks)
        routes.resumed(5_000)
        assertEquals(1, invalidations)
        routes.resumed(30_000)
        routes.resumed(30_000)
        assertEquals(2, invalidations)
        delay(250)
        assertEquals(2, checks)
        routes.lost(1)
        routes.resumed(60_000)
        delay(30_000)
        assertEquals(2, checks)
        routes.available(2)
        delay(800)
        assertEquals(3, checks)
    }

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

    @Test fun verifiedRoutePreservesTheWatchAndCatchesUpWithoutResubscribing() = runBlocking {
        val client = OpenClawGatewayClient()
        val calls = ConcurrentLinkedQueue<String>()
        MockWebServer().use { server ->
            server.enqueue(socket { method ->
                calls.add(method)
                when (method) {
                    "sessions.list" -> """{"sessions":[{"key":"thread","sessionId":"id"}]}"""
                    "chat.history" -> {
                        val n = calls.count { it == method }
                        """{"messages":[{"role":"assistant","content":"Reply $n"}]}"""
                    }
                    else -> "{}"
                }
            })
            server.start()
            try {
                withTimeout(8000) {
                    client.connect(server.url("/").toString(), OpenClawAuthMode.NONE, "")
                    client.sessions.first { it.isNotEmpty() }
                    val feed = requireNotNull(client.connectionState.value.feedId)
                    val watching = launch { client.observeConversation("thread", "id", feed) }
                    client.messagesBySession.first { it["thread"]?.singleOrNull()?.text == "Reply 1" }
                    client.markRouteUncertain()
                    assertEquals(feed, client.connectionState.value.feedId)
                    assertTrue(client.sendMessage("owner", "thread", "unsent").isFailure)
                    client.checkRoute()
                    assertEquals(feed, client.connectionState.value.feedId)
                    client.messagesBySession.first { it["thread"]?.singleOrNull()?.text == "Reply 2" }
                    assertEquals(1, calls.count { it == "sessions.messages.subscribe" })
                    assertEquals(0, calls.count { it == "sessions.messages.unsubscribe" || it == "chat.send" })
                    watching.cancelAndJoin()
                }
            } finally {
                client.disconnect(clearState = true)
            }
        }
    }

    @Test fun openingWhileCheckingWaitsForVerificationAndIgnoresRetiredFeeds() = runBlocking {
        val client = OpenClawGatewayClient()
        val calls = ConcurrentLinkedQueue<String>()
        MockWebServer().use { server ->
            repeat(2) {
                server.enqueue(socket { method ->
                    calls.add(method)
                    when (method) {
                        "chat.history" -> """{"messages":[{"role":"assistant","content":"Back"}]}"""
                        "sessions.list" -> """{"sessions":[{"key":"thread","sessionId":"id"}]}"""
                        else -> "{}"
                    }
                })
            }
            server.start()
            try {
                withTimeout(8000) {
                    val url = server.url("/").toString()
                    client.connect(url, OpenClawAuthMode.NONE, "")
                    val retired = client.connectionState.first { it.feedId != null }.feedId
                    client.connect(url, OpenClawAuthMode.NONE, "")
                    val next = client.connectionState.first { it.feedId != null }.feedId
                    assertTrue(next != retired)
                    client.observeConversation("old", "old", retired)
                    client.markRouteUncertain()
                    val watching = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                        client.observeConversation("thread", "id", next)
                    }
                    assertTrue(watching.isActive)
                    assertEquals(0, calls.count { it == "sessions.messages.subscribe" })
                    client.checkRoute()
                    client.messagesBySession.first { it["thread"]?.singleOrNull()?.text == "Back" }
                    assertEquals(1, calls.count { it == "sessions.messages.subscribe" })
                    watching.cancelAndJoin()
                }
            } finally {
                client.disconnect(clearState = true)
            }
        }
    }

    @Test fun healthySocketChecksForMissedConversationResetBeforeRestoringSends() = runBlocking {
        val client = OpenClawGatewayClient()
        val calls = ConcurrentLinkedQueue<String>()
        MockWebServer().use { server ->
            server.enqueue(socket { method ->
                calls.add(method)
                when (method) {
                    "sessions.list" -> {
                        val id = if (calls.count { it == method } == 1) "old" else "new"
                        """{"sessions":[{"key":"thread","agentId":"owner","sessionId":"$id"}]}"""
                    }
                    else -> "{}"
                }
            })
            server.start()
            try {
                withTimeout(8000) {
                    client.connect(server.url("/").toString(), OpenClawAuthMode.NONE, "")
                    client.sessions.first { it.singleOrNull()?.sessionId == "old" }
                    client.markRouteUncertain()
                    client.checkRoute()
                    assertEquals(GatewayConnectionStatus.CONNECTED, client.connectionState.value.status)
                    assertEquals("new", client.sessions.value.single().sessionId)
                    assertTrue(client.sendMessage("owner", "thread", "local", "old").isFailure)
                    assertEquals(0, calls.count { it == "chat.send" })
                    assertEquals(2, calls.count { it == "sessions.list" })
                    assertEquals(1, server.requestCount)
                }
            } finally {
                client.disconnect(clearState = true)
            }
        }
    }

    @Test fun interruptedReplyIsReadOnlyUntilReplacementHistoryArrives() = runBlocking {
        val client = OpenClawGatewayClient()
        val calls = ConcurrentLinkedQueue<String>()
        val firstSocket = kotlinx.coroutines.CompletableDeferred<WebSocket>()
        MockWebServer().use { server ->
            repeat(2) { index ->
                server.enqueue(socket(opened = { if (index == 0) firstSocket.complete(it) }) { method ->
                    calls.add(method)
                    when (method) {
                        "chat.history" -> when (calls.count { it == method }) {
                            1, 2 -> """{"messages":[]}"""
                            3 -> """{"messages":[{"role":"user","content":"once"}]}"""
                            else -> """{"messages":[{"role":"assistant","content":"Finished"}]}"""
                        }
                        else -> "{}"
                    }
                })
            }
            server.start()
            try {
                withTimeout(10000) {
                    client.connect(server.url("/").toString(), OpenClawAuthMode.NONE, "")
                    val first = client.connectionState.first { it.feedId != null }.feedId
                    val watch = launch { client.observeConversation("thread", "id", first) }
                    client.messagesBySession.first { it["thread"] != null }
                    client.sendMessage("owner", "thread", "once").getOrThrow()
                    val source = firstSocket.await()
                    source.send("""{"type":"event","event":"chat","payload":{"sessionKey":"thread","state":"delta","deltaText":"Half"}}""")
                    client.streamingBySession.first { it["thread"]?.text == "Half" }
                    source.close(1000, null)
                    client.connectionState.first { it.feedId == null }
                    watch.join()
                    assertEquals("Half", client.interrupted.value?.text)
                    assertEquals("id", client.interrupted.value?.sessionId)
                    assertTrue(client.streamingBySession.value.isEmpty())
                    client.checkRoute()
                    val next = client.connectionState.first { it.feedId != null }.feedId
                    val resumed = launch { client.observeConversation("thread", "id", next) }
                    while (calls.count { it == "chat.history" } < 2) delay(10)
                    client.loadHistory("thread").getOrThrow()
                    assertEquals("Half", client.interrupted.value?.text)
                    client.loadHistory("thread").getOrThrow()
                    client.messagesBySession.first { it["thread"]?.singleOrNull()?.text == "Finished" }
                    client.interrupted.first { it == null }
                    assertEquals(1, calls.count { it == "chat.send" })
                    assertEquals(2, calls.count { it == "sessions.messages.subscribe" })
                    resumed.cancelAndJoin()
                }
            } finally {
                client.disconnect(clearState = true)
                assertNull(client.interrupted.value)
            }
        }
    }

    @Test fun recycledKeyCannotInheritAnOldDraftOrLiveReply() = runBlocking {
        val client = OpenClawGatewayClient()
        val calls = ConcurrentLinkedQueue<String>()
        val source = kotlinx.coroutines.CompletableDeferred<WebSocket>()
        val gate = java.util.concurrent.CountDownLatch(1)
        MockWebServer().use { server ->
            for (id in listOf("old", "new")) {
                server.enqueue(socket(opened = { if (id == "old") source.complete(it) }) { method ->
                    calls.add(method)
                    when (method) {
                        "sessions.list" -> {
                            if (id == "new") gate.await(5, java.util.concurrent.TimeUnit.SECONDS)
                            """{"sessions":[{"key":"thread","agentId":"owner","sessionId":"$id"}]}"""
                        }
                        "chat.history" -> """{"messages":[{"role":"assistant","content":"Before reset"}]}"""
                        else -> "{}"
                    }
                })
            }
            server.start()
            try {
                withTimeout(10000) {
                    val url = server.url("/").toString()
                    client.connect(url, OpenClawAuthMode.NONE, "")
                    client.sessions.first { it.singleOrNull()?.sessionId == "old" }
                    val watch = launch { client.observeConversation("thread", "old") }
                    client.messagesBySession.first { it["thread"] != null }
                    source.await().send("""{"type":"event","event":"chat","payload":{"sessionKey":"thread","state":"delta","deltaText":"Partial"}}""")
                    client.streamingBySession.first { it["thread"]?.text == "Partial" }
                    client.connect(url, OpenClawAuthMode.NONE, "")
                    client.connectionState.first { it.syncingSessions }
                    watch.join()
                    assertEquals("Partial", client.interrupted.value?.text)
                    assertTrue(client.sendMessage("owner", "thread", "draft", "old").isFailure)
                    gate.countDown()
                    client.sessions.first { it.singleOrNull()?.sessionId == "new" }
                    client.connectionState.first { !it.syncingSessions }
                    assertTrue(client.sendMessage("owner", "thread", "draft", "old").isFailure)
                    assertNull(client.messagesBySession.value["thread"])
                    assertNull(client.interrupted.value)
                    assertTrue(client.streamingBySession.value.isEmpty())
                    assertEquals(0, calls.count { it == "chat.send" })
                    client.sendMessage("owner", "thread", "fresh", "new").getOrThrow()
                    assertEquals(1, calls.count { it == "chat.send" })
                }
            } finally {
                gate.countDown()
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

    @Test fun routeRecoveryRereadsReactionsWithoutReplayingWrites() = runBlocking {
        val client = OpenClawGatewayClient()
        val calls = ConcurrentLinkedQueue<String>()
        MockWebServer().use { server ->
            lateinit var peer: WebSocket
            server.enqueue(socket(opened = { peer = it }) { method ->
                calls.add(method)
                when (method) {
                    "sessions.list" -> """{"sessions":[{"key":"thread","sessionId":"id"}]}"""
                    "chat.history" -> """{"messages":[]}"""
                    "session.reactions.list" -> {
                        if (calls.count { it == method } == 1) {
                            """{"sessionId":"id","reactions":{"removed":[{"emoji":"👍","count":1}]}}"""
                        } else {
                            // The push is newer than the snapshot being read.
                            peer.send("""{"type":"event","event":"session.reaction","payload":{"sessionKey":"thread","sessionId":"id","messageId":"live","reactions":[{"emoji":"🔥","count":1}]}}""")
                            """{"sessionId":"id","reactions":{"added":[{"emoji":"👍","count":1}],"live":[]}}"""
                        }
                    }
                    else -> "{}"
                }
            })
            server.start()
            try {
                withTimeout(6000) {
                    client.connect(server.url("/").toString(), OpenClawAuthMode.NONE, "")
                    client.sessions.first { it.isNotEmpty() }
                    val watching = launch { client.observeConversation("thread", "id") }
                    client.reactions.first { "removed" in it }
                    client.markRouteUncertain()
                    client.checkRoute()
                    val refreshed = client.reactions.first { it.keys == setOf("added", "live") }
                    assertEquals("🔥", refreshed.getValue("live").single().emoji)
                    assertEquals(1, calls.count { it == "sessions.messages.subscribe" })
                    assertEquals(0, calls.count { it == "session.reactions.set" })
                    watching.cancelAndJoin()
                }
            } finally {
                client.disconnect(clearState = true)
            }
        }
    }

    private fun socket(home: Boolean = false, opened: (WebSocket) -> Unit = {}, reply: (String) -> String?) =
        MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                opened(webSocket)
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
