package com.zeitlinfamily.openclawlauncher.data.openclaw

import java.time.LocalDate
import kotlinx.serialization.json.*

internal val paperAgents = setOf("resident-owner-sterling", "resident-owner-degen", "resident-owner-chaos")
private val indices = setOf("SP500", "DJIA", "NASDAQCOM", "NASDAQ100")

data class PaperSnapshot(
    val through: String,
    val equityCents: Long,
    val cashCents: Long,
    val positions: Map<String, Long>,
    val activity: List<String>
)

// Only take the typed household result from a tool result.
// Opening a profile must not invoke paper_account (it settles all three ledgers).
internal fun JsonObject.paperSnapshot(): PaperSnapshot? {
    if (string("role")?.lowercase() !in setOf("toolresult", "tool") || string("isError") == "true") return null
    return runCatching {
        fun resultText(record: JsonObject): String {
            val content = record["content"]
            return (if (content is JsonArray) content.single().jsonObject.string("text") else record.string("content"))
                ?.takeIf { it.length <= 131072 } ?: error("Missing result")
        }
        val value = Json.parseToJsonElement(resultText(this)).jsonObject
        val record = if ("tool" in value && "result" in value) {
            val tool = value.getValue("tool").jsonObject
            require(tool.string("source") == "openclaw" && tool.string("name") == "paper_account")
            val result = value.getValue("result").jsonObject
            require(result.string("isError") != "true")
            Json.parseToJsonElement(resultText(result)).jsonObject
        } else {
            require(toolLabel() == "paper_account")
            value
        }
        require(record["simulated"] == JsonPrimitive(true) && record.string("source") == "FRED" && record.string("unit") == "USD cents")
        val day = LocalDate.parse(record.string("through")).toString()
        val summary = record.getValue("summary").jsonObject
        fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.long.also { require(it >= 0) }
        val positions = summary.getValue("holdings").jsonObject.mapValues { (symbol, lot) ->
            require(symbol in indices)
            lot.jsonObject.number("qty")
        }
        val events = record.getValue("events").jsonArray.takeLast(20).asReversed().mapNotNull { item ->
            val event = item.jsonObject
            val date = LocalDate.parse(event.string("day"))
            when (event.string("type")) {
                "order" -> {
                    val symbol = event.string("symbol")?.takeIf { it in indices } ?: return@mapNotNull null
                    val side = event.string("side")?.takeIf { it in setOf("buy", "sell") } ?: return@mapNotNull null
                    "$date · $side order · ${event.number("qty")} $symbol"
                }
                "fill" -> "$date · Filled order #${event.number("id")}"
                "cancel" -> "$date · Canceled order #${event.number("id")}"
                else -> null
            }
        }.take(3)
        PaperSnapshot(day, summary.number("equity"), summary.number("cash"), positions, events)
    }.getOrNull()
}

// Reuse only reports loaded for this agent’s private dashboard chats. No extra history requests.
internal fun latestPaperReport(
    agentId: String,
    sessions: List<OpenClawSession>,
    messages: Map<String, List<OpenClawMessage>>
): PaperSnapshot? {
    if (agentId !in paperAgents) return null
    return sessions.asSequence()
        .filter { it.agentId == agentId && it.isDashboardChat }
        .flatMap { messages[it.key].orEmpty().asSequence() }
        .filter { it.role == MessageRole.TOOL && it.paper != null }
        .maxWithOrNull(compareBy({ it.paper?.through }, { it.timestampMs }))?.paper
}
