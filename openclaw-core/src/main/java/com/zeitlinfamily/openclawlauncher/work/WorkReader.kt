package com.zeitlinfamily.openclawlauncher.work

import com.zeitlinfamily.openclawlauncher.data.openclaw.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

internal suspend fun OpenClawGatewayClient.readWork(row: OpenClawSession, demo: Boolean): WorkRead? {
    if (demo) return WorkRead(messagesBySession.value[row.key].orEmpty())
    val params = buildJsonObject { put("sessionKey", row.key) }
    val history = rpc("chat.history", params).getOrNull() ?: return null
    if (history.string("sessionId") != row.sessionId) return null
    val messages = history["messages"] as? JsonArray ?: return null
    val card = (rpc("progressCard.get", params).getOrNull()?.get("card") as? JsonObject)
        ?.takeIf { it.string("sessionId") == row.sessionId && it.string("sessionKey") == row.key }
    val snapshot = withContext(Dispatchers.Default) {
        val receipts = mutableMapOf<String, WorkReceipt>()
        val rows = messages.flatMapIndexed { i, element ->
            val msg = element as? JsonObject ?: return@flatMapIndexed emptyList()
            val parts = chatRows(msg, "history-$i")
            if (row.agentId == "owner" && row.isDashboardChat) {
                val tool = parts.singleOrNull { it.role == MessageRole.TOOL }
                if (tool != null) msg.workReceipt()?.let { receipts[tool.id] = it }
            }
            parts
        }
        WorkRead(rows, card?.string("markdown")?.take(1200), receipts)
    }

    val records = snapshot.records.toMutableMap()
    // Only revisit a running job in the original thread. Missing or older
    // Gateway methods leave the last observation explicitly unconfirmed.
    val pending = records.values.groupBy { it.id }.values
        .filter { group -> group.all { it.status == "running" } }.takeLast(4)
    for (group in pending) {
        val started = group.first()
        val reply = rpc("ghostWork.receipt", buildJsonObject {
            put("sessionKey", row.key)
            put("sessionId", row.sessionId)
            put("jobId", started.id)
        }).getOrNull() ?: continue
        val receipt = started.updatedBy(reply) ?: continue
        records.replaceAll { _, old -> if (old.id == started.id && old.repository == started.repository) receipt else old }
    }
    return snapshot.copy(records = records)
}
