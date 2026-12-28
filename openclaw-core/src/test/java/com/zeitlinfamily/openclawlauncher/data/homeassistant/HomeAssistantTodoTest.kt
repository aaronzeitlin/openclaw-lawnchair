package com.zeitlinfamily.openclawlauncher.data.homeassistant

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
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
import java.util.concurrent.ConcurrentLinkedQueue

class HomeAssistantTodoTest {
    private val listId = "todo.groceries"

    @Test
    fun draftIdentitySurvivesReconnectButChangesOnAccountReset() {
        val client = HomeAssistantClient()
        val initial = client.accountGeneration.value
        client.disconnect(clearState = false)
        assertEquals(initial, client.accountGeneration.value)
        client.disconnect(clearState = true)
        val next = client.accountGeneration.value
        assertTrue(initial != next)
        client.requireSignIn()
        assertTrue(next != client.accountGeneration.value)
    }

    @Test
    fun previewCompletesOnlyTheSelectedDuplicate() = runBlocking {
        val client = HomeAssistantClient().apply { enableDemoMode() }
        val original = client.todoItems.value.getValue(listId).first()
        client.addTodoItem(listId, original.summary).getOrThrow()
        val selected = client.todoItems.value.getValue(listId).last()
        client.completeTodoItem(listId, selected).getOrThrow()

        val items = client.todoItems.value.getValue(listId)
        assertEquals(original, items.first())
        assertEquals(listOf(selected.uid), items.filter { it.isCompleted }.map { it.uid })
        assertTrue(client.completeTodoItem(listId, selected).isFailure)
        assertTrue(client.setTodoCompleted(listId, selected, false).isFailure)
        client.setTodoCompleted(listId, items.last(), false).getOrThrow()
        assertEquals(selected, client.todoItems.value.getValue(listId).last())
        assertEquals(original, client.todoItems.value.getValue(listId).first())
        assertTrue(client.setTodoCompleted(listId, items.last(), false).isFailure)
    }

    @Test
    fun sendsSelectedUidAndOnlyFallsBackToAnUnambiguousName() = runBlocking {
        val updates = ConcurrentLinkedQueue<JsonObject>()
        val response = """{"response":{"todo.groceries":{"items":[
            {"uid":"first","summary":"Milk"},
            {"uid":"second","summary":"Milk"},
            {"summary":"Milk"},
            {"uid":" ","summary":"Bread"},
            {"uid":"eggs","summary":"Eggs"},
            {"summary":"eggs"},
            {"uid":"third","summary":"Milk","status":"completed"}
        ]}}}"""
        val replies = ConcurrentLinkedQueue<String>()
        val socket = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send("""{"type":"auth_required"}""")
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val frame = Json.parseToJsonElement(text).jsonObject
                if (frame["type"]?.jsonPrimitive?.content == "auth") {
                    webSocket.send("""{"type":"auth_ok"}""")
                    return
                }
                val result = when (frame["service"]?.jsonPrimitive?.content) {
                    "get_items" -> replies.poll() ?: response
                    "update_item" -> {
                        updates.add(frame)
                        "null"
                    }
                    else -> "[]"
                }
                webSocket.send("""{"id":${frame["id"]},"type":"result","success":true,"result":$result}""")
            }
        }

        MockWebServer().use { server ->
            server.enqueue(MockResponse().withWebSocketUpgrade(socket))
            val client = HomeAssistantClient()
            try {
                client.connect(server.url("/").toString(), "test")
                withTimeout(5_000) { client.connectionState.first { it.status == HaConnectionStatus.CONNECTED } }
                val items = client.refreshTodoList(listId).getOrThrow()
                for (malformed in listOf("[]", "{}", """{"response":{"todo.groceries":{"items":[{"summary":"Tea"},{}]}}}""")) {
                    replies.add(malformed)
                    assertTrue(client.refreshTodoList(listId).isFailure)
                    assertEquals(items, client.todoItems.value[listId])
                }
                replies.add("""{"response":{"todo.groceries":{"items":[]}}}""")
                assertEquals(emptyList<HaTodoItem>(), client.refreshTodoList(listId).getOrThrow())
                assertTrue(client.todoItems.value.getValue(listId).isEmpty())
                assertEquals(items, client.refreshTodoList(listId).getOrThrow())
                assertTrue(client.completeTodoItem(listId, items[2]).isFailure)
                assertTrue(client.completeTodoItem(listId, items[4]).isFailure)
                assertTrue(client.completeTodoItem(listId, items[5]).isFailure)
                assertTrue(updates.isEmpty())

                client.completeTodoItem(listId, items[1]).getOrThrow()
                client.completeTodoItem(listId, items[3]).getOrThrow()
                assertTrue(client.setTodoCompleted(listId, items[1], false).isFailure)
                client.setTodoCompleted(listId, items[6], false).getOrThrow()
                assertEquals(listOf("second", "Bread", "third"), updates.map { frame ->
                    assertEquals("todo", frame.getValue("domain").jsonPrimitive.content)
                    val data = frame.getValue("service_data").jsonObject
                    assertEquals(listId, data.getValue("entity_id").jsonPrimitive.content)
                    val expected = if (data.getValue("item").jsonPrimitive.content == "third") "needs_action" else "completed"
                    assertEquals(expected, data.getValue("status").jsonPrimitive.content)
                    data.getValue("item").jsonPrimitive.content
                })
            } finally {
                client.disconnect()
            }
        }
    }
}
