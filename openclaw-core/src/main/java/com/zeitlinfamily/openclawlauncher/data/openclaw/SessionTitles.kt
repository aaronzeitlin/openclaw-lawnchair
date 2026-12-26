package com.zeitlinfamily.openclawlauncher.data.openclaw

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

internal val OpenClawSession.isDashboardChat: Boolean
    get() = key.startsWith("agent:$agentId:dashboard:") && !isBackgroundSession

// The Control UI sees the gateway's resolved displayName. autoLabel can be an
// older fallback, and a transport's displayName may contain a phone number.
internal fun JsonObject.sessionTopic(dashboard: Boolean): String? = listOfNotNull(
    if (dashboard) string("displayName") else null,
    string("autoLabel"), string("derivedTitle"), string("title")
).firstOrNull { it.isNotBlank() }?.take(512)

// Native events use flat fields. Some versions nest the snapshot in session.
// A label explicitly set to null means "remove the manual rename".
internal fun OpenClawSession.withTitleEvent(payload: JsonObject): OpenClawSession {
    if (isBackgroundSession) return this
    val nested = payload["session"] as? JsonObject
    val row = if (nested == null) payload else JsonObject(payload + nested)
    if ((payload.string("sessionKey") ?: row.string("key")) != key) return this
    if (row.string("sessionId")?.let { sessionId.isNotBlank() && it != sessionId } == true) return this
    val timestamp = (row["updatedAt"] as? JsonPrimitive)?.longOrNull
    if (timestamp != null && timestamp < updatedAtMs) return this
    val nextLabel = if ("label" in row) row.string("label").orEmpty() else label
    val nextTitle = row.sessionTopic(isDashboardChat)
    if (nextLabel == label && nextTitle == null) return this
    return copy(
        updatedAtMs = timestamp ?: updatedAtMs,
        label = nextLabel,
        topic = nextTitle ?: if (nextLabel.isBlank() && topic == label) "" else topic
    )
}
