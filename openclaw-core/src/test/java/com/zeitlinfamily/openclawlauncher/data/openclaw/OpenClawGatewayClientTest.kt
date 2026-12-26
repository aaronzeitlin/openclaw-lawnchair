package com.zeitlinfamily.openclawlauncher.data.openclaw

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenClawGatewayClientTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test fun freshDraftCreatesItsOwnConversationEvenIfAnotherIsAvailable() = runBlocking {
        val client = OpenClawGatewayClient()
        client.enableDemoMode()
        val existing = client.sessions.value.map { it.key }
        val target = client.sendMessage("owner", null, "Fresh draft").getOrThrow()
        assertTrue(target !in existing)
        assertEquals("Fresh draft", client.messagesBySession.value.getValue(target).first().text)
        client.disconnect()
    }

    @Test
    fun webAndLauncherUseTheSameTitleAndHandleManualRenameAndClear() {
        fun row(s: String) = json.parseToJsonElement(s).jsonObject
        val name = row("""{"autoLabel":"old","displayName":"Trip ideas","derivedTitle":"first line"}""")
        assertEquals("Trip ideas", name.sessionTopic(true))
        assertEquals("old", name.sessionTopic(false))
        val session = OpenClawSession("agent:owner:dashboard:a", "id", "owner", topic = "Trip ideas", updatedAtMs = 9)
        fun event(fields: String) = row("""{"sessionKey":"${session.key}","sessionId":"id","reason":"patch",$fields}""")
        val latest = session.withTitleEvent(event("\"updatedAt\":12,\"label\":\"New name\""))
        assertEquals(12L, latest.updatedAtMs)
        assertEquals(latest, latest.withTitleEvent(event("\"updatedAt\":10,\"label\":\"Stale\"")))
        val renamed = session.withTitleEvent(event(""""label":"Hiking","displayName":"Hiking""""))
        assertEquals("Hiking", renamed.label)
        assertEquals(renamed, renamed.withTitleEvent(event(""""pinned":true""")))
        assertEquals(renamed, renamed.withTitleEvent(event(""""updatedAt":7,"label":"stale"""")))
        assertEquals(session, renamed.withTitleEvent(event(""""label":null,"displayName":"Trip ideas"""")))
        assertEquals(session, session.withTitleEvent(row("""{"sessionKey":"other","label":"wrong"}""")))
    }

    @Test
    fun normalizesWebSocketUrls() {
        assertEquals(
            "wss://claw.zeitlinfamily.com",
            OpenClawGatewayClient.normalizeWebSocketUrl("https://claw.zeitlinfamily.com/")
        )
        assertEquals(
            "ws://192.168.1.50:18789",
            OpenClawGatewayClient.normalizeWebSocketUrl("http://192.168.1.50:18789")
        )
        assertEquals(
            "wss://claw.zeitlinfamily.com",
            OpenClawGatewayClient.normalizeWebSocketUrl("claw.zeitlinfamily.com")
        )
    }

    @Test
    fun computesExactOriginFromWebSocketUrls() {
        assertEquals(
            "https://claw.zeitlinfamily.com",
            OpenClawGatewayClient.originFromWebSocketUrl("wss://claw.zeitlinfamily.com")
        )
        assertEquals(
            "https://claw.zeitlinfamily.com",
            OpenClawGatewayClient.originFromWebSocketUrl("wss://claw.zeitlinfamily.com/ws?foo=bar")
        )
        assertEquals(
            "http://192.168.1.50:18789",
            OpenClawGatewayClient.originFromWebSocketUrl("ws://192.168.1.50:18789/ws")
        )
    }

    @Test
    fun matchesHouseholdRosterHandles() {
        val agents = HouseholdRoster.defaultAgents
        assertEquals("owner", HouseholdRoster.matchByHandleOrId("@ghost", agents)?.id)
        assertEquals("household-group", HouseholdRoster.matchByHandleOrId("@rosie", agents)?.id)
        assertEquals("resident-owner-forge", HouseholdRoster.matchByHandleOrId("moltar", agents)?.id)
        assertEquals("resident-owner-advisor", HouseholdRoster.matchByHandleOrId("@burns", agents)?.id)
    }

    @Test fun webChatsCreatedWhileListingTriggerATrailingRead() = runBlocking {
        val client = OpenClawGatewayClient()
        MockWebServer().use { server ->
            server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                var subscribed = false
                var reads = 0
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send("""{"type":"event","event":"connect.challenge","payload":{}}""")
                }
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }
                override fun onMessage(webSocket: WebSocket, text: String) {
                    val frame = json.parseToJsonElement(text).jsonObject
                    val id = frame["id"]
                    val payload = when (frame.string("method")) {
                        "sessions.subscribe" -> {
                            subscribed = true
                            """{"subscribed":true}"""
                        }
                        "sessions.list" -> {
                            check(subscribed)
                            reads++
                            if (reads <= 2) {
                                webSocket.send("""{"type":"event","event":"sessions.changed","payload":{"sessionKey":"agent:owner:dashboard:$reads","reason":"create"}}""")
                            }
                            val rows = (1 until reads).joinToString(",") {
                                """{"key":"agent:owner:dashboard:$it","displayName":"Web $it","sessionId":"id$it"}"""
                            }
                            """{"sessions":[$rows]}"""
                        }
                        else -> "{}"
                    }
                    webSocket.send("""{"type":"res","id":$id,"ok":true,"payload":$payload}""")
                }
            }))
            server.start()
            try {
                client.connect(server.url("/").toString(), OpenClawAuthMode.TOKEN, "fixture")
                val chats = withTimeout(5000) { client.sessions.first { it.size == 2 } }
                assertEquals(listOf("Web 1", "Web 2"), chats.map { it.topic })
            } finally {
                client.disconnect()
            }
        }
    }

    @Test
    fun handshakeAgentsListAndChatStreamingWorkOverMockWebSocket() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send("""{"type":"event","event":"connect.challenge","payload":{"nonce":"test-nonce"}}""")
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val frame = json.parseToJsonElement(text).jsonObject
                    val id = frame["id"]?.jsonPrimitive?.content ?: return
                    when (frame["method"]?.jsonPrimitive?.content) {
                        "connect" -> {
                            val params = frame["params"]!!.jsonObject
                            assertEquals("4", params["minProtocol"]!!.jsonPrimitive.content)
                            assertEquals("4", params["maxProtocol"]!!.jsonPrimitive.content)
                            assertEquals("gateway-client", params["client"]!!.jsonObject["id"]!!.jsonPrimitive.content)
                            assertTrue("nonce" !in params)
                            webSocket.send(
                                """{"type":"res","id":"$id","ok":true,"payload":{"protocol":4}}"""
                            )
                        }
                        "agents.list" -> webSocket.send(
                            """{"type":"res","id":"$id","ok":true,"payload":{"agents":[{"id":"owner","name":"Space Ghost"},{"id":"household-group","name":"Rosie"}]}}"""
                        )
                        "sessions.list" -> {
                            val params = frame["params"]!!.jsonObject
                            val include = params["includeLastMessage"]?.jsonPrimitive?.content == "true"
                            val extra = if (include) {
                                assertEquals("true", params["includeDerivedTitles"]!!.jsonPrimitive.content)
                                ""","derivedTitle":"Trip planning","lastMessagePreview":"Packing list" """
                            } else ""
                            webSocket.send(
                                """{"type":"res","id":"$id","ok":true,"payload":{"sessions":[{"key":"agent:owner:main","agentId":"owner","label":"Main"$extra}]}}"""
                            )
                        }
                        "sessions.subscribe" -> {
                            assertEquals("false", frame["params"]!!.jsonObject["includeMessageBodies"]!!.jsonPrimitive.content)
                            webSocket.send("""{"type":"res","id":"$id","ok":true,"payload":{"subscribed":true}}""")
                        }
                        "sessions.create" -> {
                            assertTrue("label" !in frame["params"]!!.jsonObject)
                            webSocket.send("""{"type":"res","id":"$id","ok":true,"payload":{"key":"agent:owner:dashboard:test","sessionId":"active"}}""")
                        }
                        "sessions.patch" -> {
                            val patch = frame["params"]!!.jsonObject
                            assertEquals(setOf("key", "expectedSessionId", "label"), patch.keys)
                            assertEquals("active", patch["expectedSessionId"]!!.jsonPrimitive.content)
                            assertEquals("agent:owner:dashboard:test", patch["key"]!!.jsonPrimitive.content)
                            val denied = patch["label"]!!.jsonPrimitive.content == "Duplicate"
                            webSocket.send("""{"type":"res","id":"$id","ok":${!denied},"payload":{}}""")
                        }
                        "exec.approval.list" -> webSocket.send(
                            """{"type":"res","id":"$id","ok":true,"payload":{"approvals":[]}}"""
                        )
                        "exec.approval.resolve" -> {
                            val params = frame["params"]?.jsonObject
                            val apprId = params?.get("id")?.jsonPrimitive?.content.orEmpty()
                            webSocket.send("""{"type":"res","id":"$id","ok":true,"payload":{"status":"resolved"}}""")
                            webSocket.send("""{"type":"event","event":"exec.approval.resolved","payload":{"id":"$apprId"}}""")
                        }
                        "chat.history" -> webSocket.send(
                            """{"type":"res","id":"$id","ok":true,"payload":{"messages":[
                                {"role":"user","content":"Latest?"},
                                {"role":"toolResult","toolName":"archive","content":"private payload"},
                                {"role":"assistant","content":[{"type":"text","text":"- **Today**"}]}
                            ]}}"""
                        )
                        "chat.send" -> {
                            webSocket.send("""{"type":"event","event":"sessions.changed","payload":{"reason":"chat.title","sessionKey":"agent:owner:dashboard:test","sessionId":"active","session":{"displayName":"Architecture review"}}}""")
                            webSocket.send("""{"type":"event","event":"sessions.changed","payload":{"reason":"chat.title","sessionKey":"agent:owner:dashboard:test","sessionId":"stale","displayName":"Other thread"}}""")
                            webSocket.send("""{"type":"res","id":"$id","ok":true,"payload":{"status":"started"}}""")
                            webSocket.send("""{"type":"event","event":"exec.approval.requested","payload":{"id":"appr-1","request":{"command":"openclaw-tmux-agent launch codex /home/az/Dev/lab fix","agentId":"owner","nodeId":"nacho-idea","cwd":"/home/az/Dev/lab"}}}""")
                            webSocket.send("""{"type":"event","event":"agent","payload":{"sessionKey":"agent:owner:main","stream":"tool","data":{"name":"archive","result":"private payload"}}}""")
                            webSocket.send("""{"type":"event","event":"chat","payload":{"sessionKey":"agent:owner:main","state":"final","message":{"role":"toolResult","toolName":"archive","content":"private result"}}}""")
                            webSocket.send("""{"type":"event","event":"chat","payload":{"sessionKey":"agent:owner:main","state":"delta","delta":"Hello "}}""")
                            webSocket.send("""{"type":"event","event":"chat","payload":{"sessionKey":"agent:owner:main","state":"final","text":"Hello from Space Ghost"}}""")
                        }
                    }
                }
            })
        )
        server.start()
        try {
            val client = OpenClawGatewayClient()
            val url = server.url("/").toString()
            client.connect(url, OpenClawAuthMode.TOKEN, "test-token")

            var waited = 0
            while (client.connectionState.value.status != GatewayConnectionStatus.CONNECTED && waited < 40) {
                delay(50)
                waited++
            }
            assertEquals(GatewayConnectionStatus.CONNECTED, client.connectionState.value.status)

            delay(150)
            assertEquals(listOf("owner", "household-group"), client.agents.value.map { it.id })

            val summary = client.refreshSessions(includePreviews = true).getOrThrow().single()
            assertEquals("Trip planning", summary.topic)
            assertEquals("Packing list", summary.preview)
            val created = client.createSession("owner").getOrThrow()
            val sendResult = client.sendMessage("owner", "agent:owner:main", "Hi")
            assertTrue(sendResult.isSuccess)
            delay(150)

            assertEquals("Architecture review", client.sessions.value.single { it.key == created.key }.topic)
            assertTrue(client.renameSession(created.copy(sessionId = "stale"), "Wrong").isFailure)
            assertTrue(client.renameSession(summary, "Wrong").isFailure)
            assertTrue(client.renameSession(created, "Duplicate").isFailure)
            assertEquals("", client.sessions.value.single { it.key == created.key }.label)
            client.renameSession(created, "Quarterly plan").getOrThrow()
            assertEquals("Quarterly plan", client.sessions.value.single { it.key == created.key }.label)
            val msgs = client.messagesBySession.value["agent:owner:main"].orEmpty()
            assertEquals(3, msgs.size)
            assertEquals(MessageRole.TOOL, msgs[1].role)
            assertEquals("archive", msgs[1].text)
            assertEquals("Hello from Space Ghost", msgs.last().text)

            val history = client.loadHistory("agent:owner:main").getOrThrow()
            assertEquals(listOf("Latest?", "archive", "- **Today**"), history.map { it.text })
            assertEquals(MessageRole.TOOL, history[1].role)

            val pending = client.pendingApprovals.value
            assertEquals(1, pending.size)
            assertEquals("appr-1", pending.first().id)
            assertEquals("nacho-idea", pending.first().nodeId)

            val resolveResult = client.resolveApproval(pending.first(), ExecApprovalDecision.ALLOW_ALWAYS)
            assertTrue(resolveResult.isSuccess)
            delay(100)
            assertTrue(client.pendingApprovals.value.isEmpty())
            client.disconnect()
        } finally {
            server.shutdown()
        }
    }
}
