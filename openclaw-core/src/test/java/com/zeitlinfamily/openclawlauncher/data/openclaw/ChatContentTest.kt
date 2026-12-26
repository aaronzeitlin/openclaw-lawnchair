package com.zeitlinfamily.openclawlauncher.data.openclaw

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatContentTest {
    private fun parse(src: String, id: String) = chatRows(Json.parseToJsonElement(src).jsonObject, id)

    @Test fun groupsToolCallsAndResultsWithoutShowingPayloads() {
        val rows = parse("""{"role":"assistant","content":[{"type":"toolCall","name":"scribe_archive","arguments":{"limit":3}}]}""", "1") +
            parse("""{"role":"toolResult","toolName":"scribe_archive","content":[{"type":"text","text":"private result"}]}""", "2") +
            parse("""{"role":"tool","content":"more output"}""", "3") +
            parse("""{"role":"assistant","content":[{"type":"thinking","text":"hidden"},{"type":"text","text":"Published posts"}]}""", "4")
        val visible = rows.groupToolRows()
        assertEquals(listOf(MessageRole.TOOL, MessageRole.ASSISTANT), visible.map { it.role })
        assertEquals(listOf("scribe_archive", "Published posts"), visible.map { it.text })
    }

    @Test fun knownEnvelopesAreCollapsedOnlyOutsideUserText() {
        val schema = """{"id":"openclaw:scribe:archive","name":"archive","parameters":{},"source":"openclaw"}"""
        val result = """{"tool":{"id":"openclaw:scribe:archive","name":"archive"},"result":{"content":[{"text":"internal"}]}}"""
        for (value in listOf(schema, result)) {
            fun row(role: String) = chatRows(buildJsonObject {
                put("role", JsonPrimitive(role))
                put("content", JsonPrimitive(value))
            }, "1").single()
            assertEquals(MessageRole.TOOL, row("assistant").role)
            assertEquals("archive", row("assistant").text)
            assertEquals(value, row("user").text)
            assertTrue(isToolPreview(value.take(24)))
        }
    }

    @Test fun keepsIntentionalJsonAndMixedAssistantText() {
        val obj = """{"tool":"hammer","result":42}"""
        assertFalse(isToolPreview(obj))
        assertEquals(obj, chatRows(buildJsonObject { put("text", JsonPrimitive(obj)) }, "1").single().text)
        val mixed = parse("""{"role":"assistant","content":[{"type":"tool_use","name":"search"},{"type":"output_text","text":"Found it"}]}""", "2")
        assertEquals(listOf("search", "Found it"), mixed.map { it.text })
        assertEquals(2, mixed.distinctBy { it.id }.size)
    }
}
