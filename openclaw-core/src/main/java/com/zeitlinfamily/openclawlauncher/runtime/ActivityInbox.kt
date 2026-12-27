package com.zeitlinfamily.openclawlauncher.runtime

import com.zeitlinfamily.openclawlauncher.data.openclaw.InboxAction
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawGatewayClient
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class ActivityInbox(
    private val scope: CoroutineScope,
    private val client: OpenClawGatewayClient,
    private val onArchive: (OpenClawSession) -> Unit
) {
    val archived = client.archived
    private val working = MutableStateFlow(false)
    val busy = working.asStateFlow()

    suspend fun loadArchive() = client.refreshArchive().isSuccess

    // Snapshot the visible selection once. Never carry the remainder of a bulk
    // action over to a new connection or a different account.
    fun change(rows: List<OpenClawSession>, action: InboxAction, done: (String) -> Unit) {
        if (rows.isEmpty() || !working.compareAndSet(false, true)) return
        val feed = client.connectionState.value.feedId
        scope.launch {
            var changed = 0
            try {
                for (row in rows.distinctBy { it.key }) {
                    if (client.connectionState.value.feedId != feed) break
                    if (client.changeInbox(row, action)) {
                        if (action == InboxAction.ARCHIVE) onArchive(row)
                        changed++
                    }
                }
                done(when {
                    changed == 0 -> "Couldn’t update. Check your connection and chat access."
                    changed < rows.size -> "Updated $changed of ${rows.size}. Check the remaining items."
                    action == InboxAction.ARCHIVE -> "Moved to Archived"
                    action == InboxAction.RESTORE -> "Restored to inbox"
                    action == InboxAction.UNREAD -> "Marked unread"
                    changed == 1 -> "Marked read"
                    else -> "Marked $changed as read"
                })
            } finally {
                working.value = false
            }
        }
    }
}
