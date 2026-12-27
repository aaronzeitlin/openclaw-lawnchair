package com.zeitlinfamily.openclawlauncher.data.openclaw

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** Presence in the map means the run is live, even before the first printable token. */
data class LiveReply(
    val runId: String? = null,
    val text: String = "",
    val working: Boolean = false,
    internal val itemId: String? = null,
    internal val agentText: String = "",
    internal val chatText: String = ""
) {
    // A gateway can deliver the same text on both feeds. Maintain separate cursors
    // so a replayed snapshot or mirrored delta never repeats part of the reply.
    internal fun advance(data: JsonObject, agent: Boolean): LiveReply {
        val item = data.string("itemId")
        val reset = data.string("replace") == "true" || (item != null && itemId != null && item != itemId)
        val previous = if (reset) "" else if (agent) agentText else chatText
        val message = data["message"] as? JsonObject
        val snapshot = message?.let {
            OpenClawGatewayClient.extractTextFromContent(it["content"]).ifEmpty { it.string("text") }
        } ?: data.string("text")
        val delta = data.string("deltaText") ?: data.string("delta") ?: data.string("chunk")
        val updated = when {
            snapshot != null -> snapshot
            delta == null -> return this
            !agent && "deltaText" !in data && previous.isNotEmpty() && delta.startsWith(previous) && delta.length > previous.length -> delta
            else -> previous + delta
        }
        val other = if (reset) "" else if (agent) chatText else agentText
        val visible = if (!reset && other.startsWith(updated)) other else updated
        return copy(
            text = visible, working = false, itemId = item ?: itemId,
            agentText = if (agent) updated else other,
            chatText = if (agent) other else updated
        )
    }
}

// A disconnected fragment is display-only. It cannot run commands or keep Stop active.
internal data class InterruptedReply(
    val key: String,
    val sessionId: String,
    val text: String,
    private val priorId: String?,
    private val priorText: String?
) {
    fun supersededBy(history: List<OpenClawMessage>): Boolean {
        val last = history.lastOrNull { it.role == MessageRole.ASSISTANT } ?: return false
        return last.text != priorText || (last.messageId != null && priorId != null && last.messageId != priorId)
    }
}

data class MessageReaction(val emoji: String, val count: Int, val mine: Boolean)

internal fun JsonArray.reactionSummary(viewer: String?): List<MessageReaction> = mapNotNull { value ->
    val row = value as? JsonObject ?: return@mapNotNull null
    val emoji = row.string("emoji")?.takeIf { it.length in 1..32 && it.none(Char::isISOControl) } ?: return@mapNotNull null
    val count = (row["count"] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 } ?: return@mapNotNull null
    val identities = row["identities"] as? JsonArray
    MessageReaction(emoji, count, viewer != null && identities?.any { (it as? JsonObject)?.string("id") == viewer } == true)
}

// Only use images already returned by OpenClaw. Never follow remote image URLs or
// forward a gateway credential to an avatar host.
internal fun JsonObject.inlinePortrait(): String? = sequenceOf(string("avatarUrl"), string("avatar"))
    .filterNotNull().firstOrNull { value ->
        value.length <= 2_800_000 && listOf("png", "jpeg", "webp", "gif").any {
            value.startsWith("data:image/$it;base64,", ignoreCase = true)
        }
    }

data class ReactionNotice(val key: String, val messageId: String, val text: String, val readOnly: Boolean)

internal fun reactionNotice(key: String, id: String, reason: String?): ReactionNotice {
    val denied = reason in setOf(
        "your operator role does not permit session reactions",
        "your operator role permits viewing sessions only",
        "Your invitation does not permit reactions.",
        "identified reaction author required"
    )
    val text = when {
        denied -> "Reactions are read-only for this chat."
        reason == "unknown message" -> "This message is no longer available for reactions."
        reason == "reaction limit reached" -> "Reaction limit reached."
        else -> "Couldn’t confirm your reaction. Try again."
    }
    return ReactionNotice(key, id, text, denied)
}
