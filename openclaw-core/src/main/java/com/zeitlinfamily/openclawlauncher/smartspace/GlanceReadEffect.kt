package com.zeitlinfamily.openclawlauncher.smartspace

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalWindowInfo
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawMessage
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession
import kotlinx.coroutines.flow.first

/** Opening the deck isn't a read. Wait until the intended row is visible in the focused chat. */
@Composable
internal fun GlanceReadEffect(
    glance: HomeGlance,
    active: Boolean,
    key: String?,
    sessions: List<OpenClawSession>,
    messages: List<OpenClawMessage>,
    list: LazyListState,
    showProgress: Boolean,
) {
    if (!active || key == null || !LocalWindowInfo.current.isWindowFocused) return
    val result = glance.results.collectAsState().value.firstOrNull { it.key == key && it.sessionIn(sessions) != null } ?: return
    val index = messages.indexOfLast(result::matches)
    if (index < 0) return
    val row = messages[index]
    val position = messages.lastIndex - index + if (showProgress) 1 else 0
    LaunchedEffect(result, list, row.id, position) {
        if (result.requested) list.scrollToItem(position)
        snapshotFlow { list.layoutInfo.visibleItemsInfo.any { it.key == row.id } }.first { it }
        glance.markRead(result)
    }
}
