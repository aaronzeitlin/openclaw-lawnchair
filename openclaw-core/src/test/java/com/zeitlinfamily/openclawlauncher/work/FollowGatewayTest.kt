package com.zeitlinfamily.openclawlauncher.work

import com.zeitlinfamily.openclawlauncher.data.openclaw.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.*
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class FollowGatewayTest {
    private val key = "agent:owner:dashboard:sample"
    private val job = "b30264d8-e6ba-40e6-813a-1a7dfe5cb153"
    private val session = "11111111-2222-4444-8888-999999999999"
    private val revision = "b".repeat(40)
    private val frames = CopyOnWriteArrayList<JsonObject>()

    private fun gateway() = MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send("""{"type":"event","event":"connect.challenge","payload":{}}""")
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val frame = Json.parseToJsonElement(text).jsonObject
            frames.add(frame)
            val data = when (frame.string("method")) {
                "sessions.list" -> """{"sessions":[{"key":"$key","sessionId":"$session","agentId":"owner"}]}"""
                "users.self" -> """{"profile":{"id":"sample","role":"household-aaron"}}"""
                "sessions.create" -> """{"key":"agent:owner:dashboard:new","sessionId":"private"}"""
                "chat.history" -> buildJsonObject {
                    put("sessionId", session)
                    putJsonArray("messages") {
                        addJsonObject { put("id", "first"); put("role", "user"); put("content", "Run checks") }
                        addJsonObject {
                            put("role", "toolResult")
                            put("toolName", "coding_owner__start_coding_job")
                            put("toolCallId", "call")
                            put("content", """{"job_id":"$job","repository":"sample/test","status":"running"}""")
                        }
                    }
                }.toString()
                "progressCard.get" -> """{"card":{"sessionId":"previous","sessionKey":"$key","markdown":"old"}}"""
                "ghostWork.receipt" -> """{"id":"$job","repository":"sample/test","status":"succeeded","tested":"$revision","count":2}"""
                else -> "{}"
            }
            webSocket.send("""{"type":"res","id":${frame["id"]},"ok":true,"payload":$data}""")
        }
    })

    @Test fun scopedReadAndNewPrivateUploadAcrossSockets() = runBlocking {
        MockWebServer().use { server ->
            repeat(2) { server.enqueue(gateway()) }
            server.start()
            repeat(2) { index ->
                val client = OpenClawGatewayClient()
                try {
                    client.connect(server.url("/").toString(), OpenClawAuthMode.TOKEN, "fixture")
                    val row = withTimeout(5000) { client.sessions.first { it.isNotEmpty() }.single() }
                    assertEquals("sample", client.profileForWork())
                    val result = requireNotNull(client.readWork(row, false))
                    val mark = Follow(row.sourceId(), result.messages.first().anchor(), 1)
                    val work = projectWork(mark, row, result, false, false, 0)
                    assertNull(work.progress)
                    assertEquals(revision, work.receipts.single().tested)
                    assertNull(client.readWork(row.copy(sessionId = "reset"), false))
                    val lookups = frames.filter { it.string("method") == "ghostWork.receipt" }
                    assertEquals(index + 1, lookups.size)
                    assertEquals(mapOf("sessionKey" to key, "jobId" to job, "sessionId" to session),
                        lookups.last()["params"]!!.jsonObject.mapValues { it.value.jsonPrimitive.content })
                    if (index == 0) {
                        assertTrue(frames.none { it.string("method") == "chat.send" })
                        val file = requireNotNull(readShare("text/plain", "abc".byteInputStream()))
                        client.sendPrivateFile("Review", file).getOrThrow()
                    }
                } finally { client.disconnect(clearState = true) }
            }
            val send = frames.single { it.string("method") == "chat.send" }["params"]!!.jsonObject
            assertEquals("private", send.string("sessionId"))
            assertEquals("agent:owner:dashboard:new", send.string("sessionKey"))
            assertEquals(JsonPrimitive(false), send["deliver"])
            assertEquals("YWJj", send["attachments"]!!.jsonArray.single().jsonObject.string("content"))
            assertTrue(frames.none { it.string("method") == "message.action" })
        }
    }
}
