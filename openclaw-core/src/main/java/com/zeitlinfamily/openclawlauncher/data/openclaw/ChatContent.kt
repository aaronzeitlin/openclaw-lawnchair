package com.zeitlinfamily.openclawlauncher.data.openclaw

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

internal fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

private val toolKinds = setOf("tool", "toolresult", "tooluse", "toolcall", "function", "functioncall", "functionresult")
private fun String?.kind() = this?.lowercase()?.replace("_", "")?.replace("-", "")
private val toolId = Regex("[A-Za-z0-9_.:-]{1,100}")

internal fun JsonObject.toolLabel(): String = listOfNotNull(
    string("toolName"), string("name"), (this["tool"] as? JsonObject)?.string("name")
).firstOrNull { it.matches(toolId) }.orEmpty()

// Some gateways flatten a tool descriptor or result into an assistant text block.
// Only classify the known complete envelopes. Ordinary JSON and quoted examples stay readable.
private fun toolEnvelope(text: String): JsonObject? {
    if (!text.trimStart().startsWith('{') || !text.trimEnd().endsWith('}')) return null
    val obj = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
    val tool = obj["tool"] as? JsonObject
    return obj.takeIf {
        (tool?.string("id")?.startsWith("openclaw:") == true && obj["result"] is JsonObject) ||
            (obj.string("id")?.startsWith("openclaw:") == true && obj.string("name") != null &&
                obj["parameters"] is JsonObject && obj.string("source") != null)
    }
}

internal fun JsonObject.isToolRecord(): Boolean =
    string("role").kind() in toolKinds || string("type").kind() in toolKinds ||
        string("stream").kind() in toolKinds || string("toolCallId") != null

internal fun chatRows(message: JsonObject, fallbackId: String, fallbackText: String = "", viewerId: String? = null): List<OpenClawMessage> {
    val meta = message["__openclaw"] as? JsonObject
    val sender = meta?.get("senderIdentity") as? JsonObject
    val mine = viewerId != null && sender?.string("type") == "profile" && sender.string("id") == viewerId
    val name = meta?.string("senderName")?.trim()?.takeIf {
        it.length in 1..48 && it.any(Char::isLetter) && it.none(Char::isISOControl) &&
            !it.matches(Regex("[0-9a-fA-F-]{36}")) && '@' !in it
    }
    val messageId = meta?.string("id")
        ?: message.string("messageId") ?: message.string("id")
    val id = messageId ?: fallbackId
    val timestamp = (message["timestamp"] as? JsonPrimitive)?.longOrNull ?: meta?.string("recordTimestampMs")?.toLongOrNull() ?: 0L
    val role = when (message.string("role")?.lowercase()) {
        "user", "human" -> MessageRole.USER
        "system" -> MessageRole.SYSTEM
        else -> MessageRole.ASSISTANT
    }
    val content = message["content"]
    val blocks = if (content is JsonArray) content.toList() else listOfNotNull(content)
    val names = linkedSetOf<String>()
    val text = mutableListOf<String>()
    fun addText(value: String) {
        val envelope = if (role == MessageRole.ASSISTANT) toolEnvelope(value) else null
        if (envelope != null) names.add(envelope.toolLabel()) else text.add(value)
    }
    if (role != MessageRole.USER && message.isToolRecord()) {
        names.add(message.toolLabel().ifBlank {
            val value = OpenClawGatewayClient.extractTextFromContent(content)
            toolEnvelope(value)?.toolLabel().orEmpty()
        })
    } else {
        blocks.forEach { block ->
            when (block) {
                is JsonPrimitive -> block.contentOrNull?.let(::addText)
                is JsonObject -> when {
                    block.isToolRecord() -> names.add(block.toolLabel())
                    block.string("type") in listOf("text", "output_text", "input_text", null) ->
                        block.string("text")?.let(::addText)
                }
                else -> Unit
            }
        }
        if (text.all(String::isBlank) && names.isEmpty()) {
            text.clear()
            addText(message.string("text").orEmpty().ifBlank { fallbackText })
        }
    }
    return buildList {
        if (names.isNotEmpty()) {
            add(OpenClawMessage("tools:$id", MessageRole.TOOL, names.filter(String::isNotBlank).joinToString(", "), timestamp, paper = message.paperSnapshot()))
        }
        val body = text.joinToString("\n")
        if (body.isNotBlank()) add(
            OpenClawMessage(
                id, role, body, timestamp, messageId = messageId,
                author = if (role == MessageRole.USER) name else null,
                mine = mine,
                automation = message.string("provider") == "openclaw" && message.string("model") == "automation-result"
            )
        )
    }
}

internal fun List<OpenClawMessage>.groupToolRows(): List<OpenClawMessage> = buildList {
    for (row in this@groupToolRows) {
        val previous = lastOrNull()
        if (row.role == MessageRole.TOOL && previous?.role == MessageRole.TOOL) {
            val labels = (previous.text.split(", ") + row.text.split(", ")).filter(String::isNotBlank).distinct()
            set(lastIndex, previous.copy(text = labels.joinToString(", "), paper = row.paper ?: previous.paper))
        } else add(row)
    }
}

// While a stream is incomplete, withhold a known tool envelope. A completed
// ordinary JSON reply is always classified by its full shape.
private val toolPrefix = Regex("""^\s*\{\s*"(?:tool"\s*:\s*\{|id"\s*:\s*"openclaw:)""")

internal fun isToolPreview(text: String): Boolean =
    toolPrefix.containsMatchIn(text) || toolEnvelope(text) != null
