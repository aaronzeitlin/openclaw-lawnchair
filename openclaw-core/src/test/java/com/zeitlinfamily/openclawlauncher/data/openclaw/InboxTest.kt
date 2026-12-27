package com.zeitlinfamily.openclawlauncher.data.openclaw

import com.zeitlinfamily.openclawlauncher.runtime.ActivityInbox
import com.zeitlinfamily.openclawlauncher.ui.buildAgentPanel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class InboxTest {
    private val row = OpenClawSession("agent:owner:dashboard:a", "id", "owner", updatedAtMs = 4L, unread = true)

    @Test fun visibleUnreadOnlyCountsEachAuthorizedSessionOnce() {
        val rows = listOf(row, row, row.copy(key = "agent:owner:cron:run"),
            row.copy(key = "agent:parent:main", agentId = "parent"),
            row.copy(key = "missing", agentId = "missing"))
        val agents = HouseholdRoster.defaultAgents + HouseholdRoster.enrich("parent")
        assertEquals(2, buildAgentPanel(agents, rows, emptySet()).unreadCount)
    }

    @Test fun patchRequiresStableIdentityAndDoesNotOverwriteNewerActivity() {
        assertTrue(row.matchesInboxTarget(row))
        assertFalse(row.copy(sessionId = "reset").matchesInboxTarget(row))
        assertFalse(row.copy(agentId = "other").matchesInboxTarget(row))
        assertFalse(row.copy(updatedAtMs = 5).matchesInboxTarget(row))
        assertFalse(row.copy(unread = false).matchesInboxTarget(row))
        assertFalse(row.copy(sessionId = "").matchesInboxTarget(row.copy(sessionId = "")))
        for (action in InboxAction.entries) {
            val fields = action.params(row)
            assertEquals("id", fields.string("expectedSessionId"))
            assertEquals(row.key, fields.string("key"))
            assertEquals(3, fields.size)
        }
    }

    @Test fun demoReadAllArchiveAndRestoreKeepTheOriginalConversation() = runBlocking {
        val client = OpenClawGatewayClient()
        client.enableDemoMode()
        val archived = mutableListOf<String>()
        val inbox = ActivityInbox(this, client) { archived.add(it.key) }
        suspend fun apply(rows: List<OpenClawSession>, action: InboxAction) {
            val result = CompletableDeferred<String>()
            inbox.change(rows, action) { result.complete(it) }
            assertFalse(withTimeout(3000) { result.await() }.startsWith("Couldn"))
        }
        val original = client.sessions.value.single { it.unread }
        val transcript = client.messagesBySession.value.getValue(original.key)
        apply(listOf(original), InboxAction.READ)
        assertFalse(client.sessions.value.any { it.unread })
        val seen = original.copy(unread = false)
        apply(listOf(seen), InboxAction.ARCHIVE)
        assertFalse(client.sessions.value.any { it.key == original.key })
        assertEquals(listOf(original.key), archived)
        assertEquals(seen, client.archived.value.single())
        apply(listOf(seen), InboxAction.RESTORE)
        assertEquals(seen, client.sessions.value.first())
        assertTrue(client.archived.value.isEmpty())
        assertEquals(transcript, client.messagesBySession.value.getValue(original.key))
        client.disconnect(clearState = true)
    }

    @Test fun partialArchiveKeepsOnlyFailedTargetsForRetry() = runBlocking {
        val client = OpenClawGatewayClient()
        client.enableDemoMode()
        val inbox = ActivityInbox(this, client) {}
        val before = client.sessions.value
        val (first, second, third) = before
        val stale = second.copy(sessionId = "stale")
        val done = CompletableDeferred<String>()
        var remaining = emptyList<OpenClawSession>()
        inbox.change(listOf(first, stale, third), InboxAction.ARCHIVE, onRemaining = { remaining = it }) {
            done.complete(it)
        }
        assertTrue(withTimeout(3000) { done.await() }.startsWith("Updated 2 of 3"))
        assertEquals(listOf(stale), remaining)
        assertEquals(setOf(first.copy(pinned = false), third), client.archived.value.toSet())
        assertEquals(before - first - third, client.sessions.value)
        client.disconnect(clearState = true)
    }

    @Test fun nativeArchiveReadbackFailureAndSignOutAreIsolated() = runBlocking {
        val calls = CopyOnWriteArrayList<String>()
        val client = OpenClawGatewayClient()
        val server = MockWebServer()
        server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send("""{"type":"event","event":"connect.challenge","payload":{"nonce":"test"}}""")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val req = Json.parseToJsonElement(text).jsonObject
                val params = req.getValue("params").jsonObject
                val method = req.string("method")!!
                val archive = params.string("archived") == "true"
                val denied = method == "sessions.patch" && params.string("unread") == "true"
                val body = when (method) {
                    "sessions.list" -> {
                        val id = if (archive) "old" else "a"
                        """{"sessions":[{"key":"agent:owner:dashboard:$id","sessionId":"id","archived":$archive,"unread":true,"updatedAt":4}]}"""
                    }
                    "sessions.patch" -> {
                        calls.add(params.toString())
                        "{}"
                    }
                    else -> "{}"
                }
                webSocket.send("""{"type":"res","id":${req["id"]},"ok":${!denied},"payload":$body}""")
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }
        }))
        server.start()
        try {
            withTimeout(15000) {
                client.connect(server.url("/").toString(), OpenClawAuthMode.NONE, "")
                client.connectionState.first { it.status == GatewayConnectionStatus.CONNECTED && !it.syncingSessions }
                client.sessions.first { it.isNotEmpty() }
                client.refreshArchive().getOrThrow()
                assertEquals("agent:owner:dashboard:old", client.archived.value.single().key)
                assertEquals(row, client.sessions.value.single())
                assertFalse(client.changeInbox(row.copy(sessionId = "old"), InboxAction.READ))
                assertTrue(client.changeInbox(row, InboxAction.READ))
                val seen = row.copy(unread = false)
                assertFalse(client.changeInbox(seen, InboxAction.UNREAD))
                assertEquals(seen, client.sessions.value.single())
                assertTrue(client.changeInbox(seen, InboxAction.ARCHIVE))
                assertTrue(client.sessions.value.isEmpty())
                assertTrue(client.changeInbox(seen, InboxAction.RESTORE))
                assertEquals(listOf(InboxAction.READ, InboxAction.UNREAD, InboxAction.ARCHIVE, InboxAction.RESTORE)
                    .map { it.params(row).toString() }, calls.toList())
            }
        } finally {
            client.disconnect(clearState = true)
            server.shutdown()
        }
        assertTrue(client.archived.value.isEmpty())
        assertTrue(client.sessions.value.isEmpty())
    }
}
