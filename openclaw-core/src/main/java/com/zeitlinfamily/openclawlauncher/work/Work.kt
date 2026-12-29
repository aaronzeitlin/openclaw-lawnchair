package com.zeitlinfamily.openclawlauncher.work

import com.zeitlinfamily.openclawlauncher.data.openclaw.MessageRole
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawMessage
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession
import com.zeitlinfamily.openclawlauncher.ui.ghostBuild
import kotlinx.serialization.Serializable
import java.security.MessageDigest

// Only opaque references and the user's local choices go to disk. A server session key
// can be reused after a reset, and a display label is never an identifier.
internal fun fingerprint(vararg parts: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
    for (part in parts) {
        digest.update("${part.length}:".toByteArray())
        digest.update(part.toByteArray())
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

internal fun OpenClawSession.sourceId() = fingerprint(agentId, key, sessionId)

internal fun OpenClawMessage.anchor(): String? = when {
    !messageId.isNullOrBlank() -> fingerprint("id", messageId)
    timestampMs > 0 -> fingerprint("at", timestampMs.toString(), role.name, text)
    else -> null
}

@Serializable
internal data class Follow(
    val source: String,
    val request: String?,
    val created: Long,
    val acknowledged: String? = null,
    val confirmed: Boolean = false,
    val alerts: Boolean = false,
    val attentionOnly: Boolean = false,
    val parentId: String? = null,
    val notified: String? = null,
    val build: Int? = null,
    val id: String = fingerprint(java.util.UUID.randomUUID().toString())
)

internal enum class Phase(val label: String) {
    DECISION("Needs approval"), REVIEW("Ready to review"), CHECK("Check result"),
    ACTIVE("In progress"), WAITING("Following"), SEEN("Reviewed"), CONFIRMED("Confirmed by you")
}

internal data class WorkItem(
    val follow: Follow,
    val session: OpenClawSession?,
    val phase: Phase,
    val title: String,
    val reply: String? = null,
    val progress: String? = null,
    val resultId: String? = null,
    val evidence: String? = null,
    val tools: List<String> = emptyList(),
    val receipts: List<WorkReceipt> = emptyList(),
    val decision: String? = null
) {
    val attention get() = phase in setOf(Phase.REVIEW, Phase.DECISION, Phase.CHECK)
}

internal data class WorkRead(
    val messages: List<OpenClawMessage>,
    val progress: String? = null,
    val records: Map<String, WorkReceipt> = emptyMap()
)

// A thread watch follows new replies. A request watch stops at the next user turn.
// Neither a successful RPC nor a model's completion claim proves an external effect.
internal fun projectWork(
    follow: Follow, session: OpenClawSession?, read: WorkRead?,
    live: Boolean, approval: Boolean, installed: Int, decision: String? = null
): WorkItem {
    if (session == null || session.sessionId.isBlank() || session.sourceId() != follow.source) {
        return WorkItem(follow, null, Phase.CHECK, "Source unavailable")
    }
    val title = session.topic.ifBlank { session.label.ifBlank { "Followed conversation" } }
    fun unknown() = WorkItem(follow, session, Phase.CHECK, title)
    val messages = read?.messages ?: return unknown()
    val start = if (follow.request == null) -1 else messages.indices.singleOrNull { i ->
        messages[i].role == MessageRole.USER && messages[i].anchor() == follow.request
    } ?: return unknown()
    val end = if (start < 0) messages.size else (start + 1 until messages.size)
        .firstOrNull { messages[it].role == MessageRole.USER } ?: messages.size
    val current = end == messages.size
    val rows = messages.subList(start + 1, end)
    val last = rows.lastOrNull { it.role == MessageRole.ASSISTANT && !it.isStreaming && it.text.isNotBlank() }
    val receipts = receiptsFor(read.records, rows.map { it.id })
    val build = follow.build
    val evidence = when {
        build == null -> null
        installed == build -> "Build ${ghostBuild(build)} installed on this device"
        installed > build -> "A later build is installed. This update was not verified."
        else -> "Waiting for build ${ghostBuild(build)}"
    }
    val reply = last?.anchor()?.let { fingerprint(it, last.text) }
    val result = when {
        build != null && installed == build -> fingerprint("installed", installed.toString(), reply.orEmpty())
        receipts.isNotEmpty() -> fingerprint(receipts.joinToString(), reply.orEmpty())
        else -> reply
    }
    val seen = result != null && result == follow.acknowledged
    val phase = when {
        current && approval -> Phase.DECISION
        current && live -> Phase.ACTIVE
        receipts.any { it.status == "running" } -> Phase.WAITING
        receipts.any { it.status == "failed" || it.status == "conflict" } -> Phase.CHECK
        build != null && installed > build -> Phase.CHECK
        build != null && installed < build -> Phase.WAITING
        seen && follow.confirmed -> Phase.CONFIRMED
        seen -> Phase.SEEN
        result != null -> Phase.REVIEW
        !current || last != null -> Phase.CHECK
        else -> Phase.WAITING
    }
    return WorkItem(
        follow, session, phase, if (start < 0) title else messages[start].text.take(180),
        last?.text?.take(2200), read.progress?.takeIf { current }, result, evidence,
        rows.filter { it.role == MessageRole.TOOL }.map { it.text.take(100) }.filter { it.isNotBlank() }.distinct().take(6), receipts, decision.takeIf { current && approval }
    )
}
