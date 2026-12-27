package com.zeitlinfamily.openclawlauncher.data.openclaw

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class LiveChatTest {
    private val key = "agent:owner:dashboard:abc"
    private fun obj(value: String) = Json.parseToJsonElement(value).jsonObject

    @Test fun onlyNewAssistantHistorySupersedesAPartialEvenWithFollowingUserMessages() {
        val prior = OpenClawMessage("one", MessageRole.ASSISTANT, "First", messageId = "one")
        val question = OpenClawMessage("two", MessageRole.USER, "Second?")
        val result = prior.copy(id = "three", messageId = "three", text = "Second")
        val partial = InterruptedReply(key, "id", "Sec", prior.messageId, prior.text)
        assertFalse(partial.supersededBy(emptyList()))
        assertFalse(partial.supersededBy(listOf(prior, question)))
        assertTrue(partial.supersededBy(listOf(prior, question, result, question.copy(id = "four"))))
    }

    @Test fun liveSnapshotsWinOverShortDeltasAndDoNotDoubleText() {
        val one = LiveReply().advance(obj("""{"text":"I","delta":"I"}"""), true)
        val two = one.advance(obj("""{"message":{"content":[{"type":"text","text":"I can"}]},"delta":" can"}"""), false)
        assertEquals("I can", two.text)
        val three = two.advance(obj("""{"delta":" can help"}"""), true)
        assertEquals("I can help", three.text)
        val four = three.advance(obj("""{"delta":" help"}"""), false)
        assertEquals("I can help", four.text)
        assertEquals("OK", four.advance(obj("""{"replace":true,"text":"OK"}"""), true).text)
        val repeat = LiveReply().advance(obj("""{"delta":"ha"}"""), false)
        assertEquals("haha", repeat.advance(obj("""{"delta":"ha"}"""), false).text)
    }

    @Test fun compactChatWireAppendsDeltaTextEvenWhenTheNextChunkRepeatsThePrefix() {
        val start = LiveReply().advance(obj("""{"deltaText":"do"}"""), false)
        assertEquals("dodo!", start.advance(obj("""{"deltaText":"do!"}"""), false).text)
        assertEquals("Changed", start.advance(obj("""{"deltaText":"Changed","replace":true}"""), false).text)
    }

    @Test fun portraitUsesInlineDataAndNeverFollowsExternalUrls() {
        val image = "data:image/png;base64,AQID"
        assertEquals(image, obj("""{"avatarUrl":"$image"}""").inlinePortrait())
        assertNull(obj("""{"avatarUrl":"https://example.org/x","avatar":"file:///tmp/avatar"}""").inlinePortrait())
        assertNull(obj("""{"avatar":"data:image/svg+xml;base64,abcd"}""").inlinePortrait())
    }

    @Test fun transcriptIdAndUserReactionAreGatewayValues() {
        val msg = obj("""{"id":"local","__openclaw":{"id":"gateway"},"role":"assistant","content":"yes"}""")
        assertEquals("gateway", chatRows(msg, "fallback").single().messageId)
        assertNull(chatRows(obj("""{"content":"Hi"}"""), "row-2").single().messageId)
        assertEquals("gateway", chatRows(msg, "fallback").single().id)
    }

    @Test fun visibleChatSubscribesStreamsReconcilesAndReacts() = runBlocking {
        val calls = LinkedBlockingQueue<JsonObject>()
        val client = OpenClawGatewayClient()
        val history = java.util.concurrent.atomic.AtomicReference("[]")
        lateinit var ws: WebSocket
        fun event(name: String, fields: String) {
            ws.send("""{"type":"event","event":"$name","payload":{"sessionKey":"$key",$fields}}""")
        }
        val reaction = """[{"emoji":"👍","count":1,"identities":[{"id":"my-id"}]}]"""
        val avatar = "data:image/png;base64,AQID"
        val gateway = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                ws = webSocket
                event("connect.challenge", """"nonce":"test"""")
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                val frame = obj(text)
                val method = frame.string("method")
                calls.add(frame)
                if (method == "session.reactions.set" && frame["params"]!!.jsonObject.string("emoji") == "👎") {
                    val error = """{"code":"FORBIDDEN","message":"your operator role does not permit session reactions"}"""
                    ws.send("""{"type":"res","id":${frame["id"]},"ok":false,"error":$error}""")
                    return
                }
                val payload = when (method) {
                    "agents.list" -> """{"agents":[{"id":"owner","identity":{"emoji":"👻"}}]}"""
                    "agent.identity.get" -> """{"agentId":"owner","avatar":"$avatar"}"""
                    "sessions.list" -> """{"sessions":[{"key":"$key","agentId":"owner","sessionId":"abc"}]}"""
                    "chat.history" -> """{"messages":${history.get()}}"""
                    "users.self" -> """{"profile":{"id":"my-id"}}"""
                    "session.reactions.list" -> """{"sessionId":"abc","reactions":{"old":$reaction}}"""
                    "session.reactions.set" -> """{"messageId":"r1","reactions":$reaction}"""
                    "chat.send" -> """{"status":"started","runId":"run"}"""
                    else -> "{}"
                }
                ws.send("""{"type":"res","id":${frame["id"]},"ok":true,"payload":$payload}""")
            }
        }
        MockWebServer().use { server ->
            server.enqueue(MockResponse().withWebSocketUpgrade(gateway))
            server.start()
            try {
                withTimeout(15000) {
                    client.connect(server.url("/").toString(), OpenClawAuthMode.NONE, "")
                    client.sessions.first { it.any { row -> row.key == key } }
                    val watch = launch { client.observeConversation(key, "abc") }
                    client.reactions.first { it["old"]?.singleOrNull()?.mine == true }
                    val methods = calls.map { it.string("method") }
                    assertTrue(methods.indexOf("sessions.messages.subscribe") in 0 until methods.indexOf("chat.history"))
                    val subscription = calls.first { it.string("method") == "sessions.messages.subscribe" }["params"]!!.jsonObject
                    assertEquals(key, subscription.string("key"))
                    client.resolvePortrait("owner")
                    assertEquals(avatar, client.agents.value.single().portrait)
                    event("session.typing", """"sessionId":"abc","actor":{"id":"other","label":"Alex"},"typing":true,"preview":"private"""")
                    assertEquals(key to "Alex", client.typingActor.first { it != null })
                    event("session.typing", """"sessionId":"abc","actor":{"id":"other"},"typing":false""")
                    client.typingActor.first { it == null }
                    client.sendMessage("owner", key, "Hi").getOrThrow()
                    assertEquals("", client.streamingBySession.value[key]?.text)
                    event("agent", """"stream":"assistant","runId":"run","data":{"text":"I","delta":"I"}""")
                    client.streamingBySession.first { it[key]?.text == "I" }
                    event("chat", """"state":"delta","runId":"run","delta":" know","message":{"content":"I know"}""")
                    client.streamingBySession.first { it[key]?.text == "I know" }
                    event("agent", """"stream":"thinking","data":{"text":"private"}""")
                    event("agent", """"stream":"tool","data":{"name":"test","result":"private"}""")
                    val working = client.streamingBySession.first { it[key]?.working == true }
                    assertEquals("I know", working[key]?.text)
                    val result = """{"role":"assistant","content":"Complete","__openclaw":{"id":"r1"}}"""
                    history.set("""[{"role":"user","content":"Hi"},$result]""")
                    event("chat", """"state":"final","runId":"run","message":$result""")
                    client.streamingBySession.first { it.isEmpty() }
                    event("session.message", """"message":$result,"messageId":"r1"""")
                    val rows = client.messagesBySession.first { it[key]?.size == 2 && it[key]?.last()?.messageId == "r1" }
                    assertEquals(listOf("Hi", "Complete"), rows[key]?.map { it.text })
                    val completion = client.glance.results.first { it.isNotEmpty() }.single()
                    assertEquals(key, completion.key)
                    assertTrue(completion.matches(rows.getValue(key).last()))
                    client.glance.markRead(completion)
                    assertTrue(client.react(key, "r1", "👍", false).isSuccess)
                    assertTrue(client.reactions.value.getValue("r1").single().mine)
                    val write = calls.first { it.string("method") == "session.reactions.set" }["params"]!!.jsonObject
                    assertEquals(obj("""{"sessionKey":"$key","messageId":"r1","emoji":"👍","remove":false}"""), write)
                    event("session.reaction", """"sessionId":"abc","messageId":"r1","reactions":[]""")
                    client.reactions.first { it["r1"]?.isEmpty() == true }
                    assertTrue(client.react(key, "r1", "👎", false).isFailure)
                    assertTrue(client.reactionNotice.value!!.readOnly)
                    assertTrue(client.react(key, "r1", "👍", false).isFailure)
                    assertEquals(2, calls.count { it.string("method") == "session.reactions.set" })
                    assertFalse(client.react("other", "r1", "👍", false).isSuccess)
                    history.set("""[$result,{"role":"user","content":"From web"}]""")
                    event("session.message", """"messageId":"external"""")
                    client.messagesBySession.first { it[key]?.lastOrNull()?.text == "From web" }
                    assertTrue(client.glance.results.value.isEmpty())
                    event("chat", """"state":"delta","runId":"next","deltaText":"Starting"""")
                    client.streamingBySession.first { it[key]?.text == "Starting" }
                    client.abortChat(key).getOrThrow()
                    assertTrue(client.streamingBySession.value.isEmpty())
                    val stop = calls.first { it.string("method") == "chat.abort" }["params"]!!.jsonObject
                    assertEquals(obj("""{"sessionKey":"$key","runId":"next"}"""), stop)
                    event("session.typing", """"sessionId":"abc","actor":{"id":"other"},"typing":true""")
                    client.typingActor.first { it != null }
                    watch.cancelAndJoin()
                    assertNull(client.typingActor.value)
                    assertTrue(client.reactions.value.isEmpty())
                    while (true) {
                        val next = calls.poll(2, TimeUnit.SECONDS) ?: error("No unsubscribe")
                        if (next.string("method") == "sessions.messages.unsubscribe") {
                            assertEquals(subscription, next["params"])
                            break
                        }
                    }
                }
            } finally {
                client.disconnect(clearState = true)
            }
        }
    }
}
