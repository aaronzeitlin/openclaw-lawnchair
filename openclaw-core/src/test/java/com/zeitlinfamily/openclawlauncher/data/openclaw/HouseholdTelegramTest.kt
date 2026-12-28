package com.zeitlinfamily.openclawlauncher.data.openclaw

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.first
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
import org.junit.Assert.assertTrue
import org.junit.Test

class HouseholdTelegramTest {
    private val key = "agent:household-group:telegram:group:-1234"
    private val row = """{"key":"$key","sessionId":"conversation","agentId":"household-group",
        "channel":"telegram","chatType":"group","deliveryContext":{"channel":"telegram","to":"telegram:-1234","accountId":"group"},
        "origin":{"provider":"telegram","chatType":"group","to":"telegram:-1234","accountId":"group"}}"""
    private fun parse(text: String) = Json.parseToJsonElement(text).jsonObject

    @Test fun onlyMatchingNonTopicHouseholdRouteIsEligible() {
        assertEquals("-1234", parse(row).householdDestination())
        listOf(
            row.replaceFirst("-1234", "-2345"), row.replaceFirst("telegram:group", "telegram:direct"),
            row.replaceFirst("telegram:group", "dashboard:telegram:group"),
            row.replaceFirst("\"provider\"", "\"from\":\"telegram:group:-555\",\"provider\""),
            row.replaceFirst("telegram:-1234", "telegram:-9876"), row.replaceFirst("household-group", "owner"),
            row.replaceFirst("\"accountId\":\"group\"", "\"accountId\":\"owner\""),
            row.replaceFirst("\"provider\"", "\"threadId\":2,\"provider\""), row.replace("-1234", "1234")
        ).forEach { assertEquals(null, parse(it).householdDestination()) }
    }

    @Test fun onlyMatchingProfileIdentityCountsAsMine() {
        fun msg(json: String) = chatRows(parse(json), "fallback", viewerId = "self").single()
        val gabby = msg("""{"role":"user","content":"milk","__openclaw":{"senderName":"Gabby","senderIdentity":{"type":"observation","id":"self"}}}""")
        assertEquals("Gabby", gabby.author)
        assertTrue(!gabby.mine)
        val mine = msg("""{"role":"user","content":"milk","timestamp":125,"__openclaw":{
            "senderIdentity":{"type":"profile","id":"self"},"chatSendDelivery":{"deliver":true}}}""")
        assertTrue(mine.mine)
    }

    @Test fun groupSendIsBoundToReviewedSessionAndAcknowledgedBeforeReply() = checkSend(granted = true)

    @Test fun ordinaryScopesCannotPinExternalReplyDestination() = checkSend(granted = false)

    private fun checkSend(granted: Boolean) = runBlocking {
        val writes = CopyOnWriteArrayList<Pair<String, JsonObject>>()
        val server = MockWebServer()
        server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send("""{"type":"event","event":"connect.challenge","payload":{"nonce":"test"}}""")
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                val frame = parse(text)
                val method = frame.string("method") ?: return
                val params = frame.getValue("params").jsonObject
                if (method == "message.action" || method == "chat.send") writes.add(method to params)
                val payload = when (method) {
                    "connect" -> if (granted) """{"protocol":4,"auth":{"scopes":["operator.admin"]}}"""
                        else """{"protocol":4,"auth":{"scopes":["operator.write"]}}"""
                    "sessions.list" -> """{"sessions":[$row]}"""
                    "message.action" -> if (writes.size == 1) "{}" else """{"ok":true,"chatId":"-1234","messageId":"12"}"""
                    "chat.send" -> """{"status":"started","runId":"turn"}"""
                    else -> "{}"
                }
                val ok = method != "chat.send" || params.string("message") != "interrupted"
                webSocket.send("""{"type":"res","id":"${frame.string("id")}","ok":$ok,"payload":$payload}""")
            }
        }))
        server.start()
        val client = OpenClawGatewayClient()
        try {
            client.connect(server.url("/").toString(), OpenClawAuthMode.TOKEN, "test-token")
            withTimeout(5000L) { client.sessions.first { it.isNotEmpty() } }
            val post = GroupConfirmation(key, "conversation", client.connectionState.value.feedId!!, "milk")
            assertTrue(client.sendMessage("household-group", key, "plain", "conversation").isFailure)
            assertTrue(client.shareWithGroup(post.copy(feedId = -1)).isFailure)
            assertTrue(client.shareWithGroup(post.copy(sessionId = "other")).isFailure)
            assertTrue(client.shareWithGroup(post.copy(text = "@ghost test")).isFailure)
            assertTrue(writes.isEmpty())
            assertTrue(client.shareWithGroup(post).isFailure)
            if (!granted) {
                assertTrue(writes.isEmpty())
                return@runBlocking
            }
            assertEquals(listOf("message.action"), writes.map { it.first })
            assertEquals(key, client.shareWithGroup(post).getOrThrow())
            assertEquals(listOf("message.action", "message.action", "chat.send"), writes.map { it.first })
            assertEquals(writes[0].second.string("idempotencyKey"), writes[1].second.string("idempotencyKey"))
            val outbound = writes[1].second.getValue("params").jsonObject
            assertEquals("send", writes[1].second.string("action"))
            assertEquals("From Ghost Launcher\nmilk", outbound.string("message"))
            assertEquals("-1234", outbound.string("target"))
            assertEquals("group", writes[1].second.string("accountId"))
            assertEquals("telegram:-1234", writes[2].second.string("originatingTo"))
            assertEquals("true", writes[2].second.string("deliver"))
            assertEquals("milk", writes[2].second.string("message"))
            assertTrue(client.shareWithGroup(post.copy(text = "interrupted", postId = "new-post")).exceptionOrNull() is GroupAlreadyPosted)
            assertEquals(5, writes.size)
        } finally {
            client.disconnect()
            server.shutdown()
        }
    }
}
