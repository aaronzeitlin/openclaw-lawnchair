package com.zeitlinfamily.openclawlauncher.runtime

import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeAssistantClient
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAuthMode
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawGatewayClient
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EarlyFrameTest {
    // A fast peer can deliver its first frame on OkHttp's reader before newWebSocket returns.
    // Let the callback enter first, then release the factory even when the callback waits for publication.
    private class EarlyFrame(private val frame: String) : WebSocket.Factory {
        val replies = ConcurrentLinkedQueue<String>()
        private lateinit var reader: Thread

        override fun newWebSocket(request: Request, listener: WebSocketListener): WebSocket {
            val socket = object : WebSocket {
                override fun request() = request
                override fun queueSize() = 0L
                override fun cancel() = Unit
                override fun close(code: Int, reason: String?) = true
                override fun send(bytes: ByteString) = error("No binary frames expected")
                override fun send(text: String): Boolean {
                    val message = Json.parseToJsonElement(text).jsonObject
                    return replies.add((message["method"] ?: message.getValue("type")).jsonPrimitive.content)
                }
            }
            val entering = CountDownLatch(1)
            reader = thread(isDaemon = true) {
                entering.countDown()
                listener.onMessage(socket, frame)
            }
            assertTrue(entering.await(5, TimeUnit.SECONDS))
            reader.join(200)
            return socket
        }

        fun verify(reply: String) {
            reader.join(5000)
            assertEquals(listOf(reply), replies.toList())
        }
    }

    @Test fun gatewayDoesNotLoseTheInitialChallenge() {
        val early = EarlyFrame("""{"type":"event","event":"connect.challenge","payload":{}}""")
        val client = OpenClawGatewayClient(early)
        try {
            client.connect("ws://localhost/", OpenClawAuthMode.NONE, "")
            early.verify("connect")
        } finally {
            client.disconnect(clearState = true)
        }
    }

    @Test fun homeDoesNotLoseTheInitialRequest() {
        val early = EarlyFrame("""{"type":"auth_required"}""")
        val client = HomeAssistantClient(early)
        try {
            client.connect("http://localhost/", "fixture")
            early.verify("auth")
        } finally {
            client.disconnect(clearState = true)
        }
    }
}
