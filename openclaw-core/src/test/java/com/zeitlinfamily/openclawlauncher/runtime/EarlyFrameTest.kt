package com.zeitlinfamily.openclawlauncher.runtime

import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeAssistantClient
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAuthMode
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawGatewayClient
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EarlyFrameTest {
    // A fast peer can deliver its first frame on OkHttp's reader before newWebSocket returns.
    // Let the callback enter first, then release the factory even when the callback waits for publication.
    private class EarlyFrame(private val frame: String?, private val open: Boolean = false) : WebSocket.Factory {
        val replies = ConcurrentLinkedQueue<String>()
        var connections = 0
        private lateinit var reader: Thread

        override fun newWebSocket(request: Request, listener: WebSocketListener): WebSocket {
            connections++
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
                if (open) {
                    val response = Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                        .code(101).message("Switching Protocols").build()
                    listener.onOpen(socket, response)
                }
                if (frame != null) listener.onMessage(socket, frame)
            }
            assertTrue(entering.await(5, TimeUnit.SECONDS))
            reader.join(200)
            return socket
        }

        fun awaitReader() {
            reader.join(5000)
            assertTrue(!reader.isAlive)
        }

        fun verify(reply: String) {
            awaitReader()
            assertEquals(listOf(reply), replies.toList())
        }
    }

    @Test fun silentHandshakesRecoverWithoutWaitingForeverOrAskingForCredentials() = runTest {
        val gateway = EarlyFrame(null, open = true)
        val home = EarlyFrame(null, open = true)
        val claw = OpenClawGatewayClient(gateway, this)
        val ha = HomeAssistantClient(home, this)
        try {
            claw.connect("ws://localhost/", OpenClawAuthMode.NONE, "")
            ha.connect("ws://localhost/", "fixture")
            gateway.awaitReader()
            home.awaitReader()
            delay(5000)
            assertEquals(1, gateway.connections)
            assertEquals(1, home.connections)
            delay(20000)
            assertEquals(2, gateway.connections)
            assertEquals(2, home.connections)
            assertTrue(!claw.connectionState.value.requiresSignIn)
            assertTrue(!ha.connectionState.value.requiresSignIn)
        } finally {
            claw.disconnect(clearState = true)
            ha.disconnect(clearState = true)
        }
        delay(60000)
        assertEquals(2, gateway.connections)
        assertEquals(2, home.connections)
    }

    @Test fun slowGatewayAndLegacyGatewayEachReceiveOneConnect() = runTest {
        val challenge = """{"type":"event","event":"connect.challenge","payload":{}}"""
        for (frame in listOf(challenge, null)) {
            val early = EarlyFrame(frame, open = true)
            val client = OpenClawGatewayClient(early, this)
            try {
                client.connect("ws://localhost/", OpenClawAuthMode.NONE, "")
                early.awaitReader()
                assertEquals(if (frame == null) 0 else 1, early.replies.size)
                delay(2000)
                early.verify("connect")
            } finally {
                client.disconnect(clearState = true)
            }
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
