package com.zeitlinfamily.openclawlauncher.data.openclaw

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal enum class InboxAction(val title: String) {
    READ("Mark read"), UNREAD("Mark unread"), ARCHIVE("Archive"), RESTORE("Restore");

    fun params(row: OpenClawSession) = buildJsonObject {
        put("key", row.key)
        put("expectedSessionId", row.sessionId)
        when (this@InboxAction) {
            READ, UNREAD -> put("unread", this@InboxAction == UNREAD)
            ARCHIVE, RESTORE -> put("archived", this@InboxAction == ARCHIVE)
        }
    }
}

internal fun OpenClawSession.matchesInboxTarget(snapshot: OpenClawSession) =
    key == snapshot.key && agentId == snapshot.agentId && sessionId.isNotBlank() &&
        sessionId == snapshot.sessionId && updatedAtMs <= snapshot.updatedAtMs && unread == snapshot.unread

internal fun List<OpenClawSession>.withInboxRow(row: OpenClawSession) =
    listOf(row) + filterNot { it.key == row.key }
