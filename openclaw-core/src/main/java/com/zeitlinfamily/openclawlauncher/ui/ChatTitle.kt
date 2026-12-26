package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawMessage
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession
import com.zeitlinfamily.openclawlauncher.data.openclaw.isDashboardChat
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors

@Composable
internal fun ChatTitle(
    session: OpenClawSession,
    messages: List<OpenClawMessage>,
    onRename: (OpenClawSession, String) -> Unit
) {
    val editable = session.sessionId.isNotBlank() && (session.isDashboardChat || session.key.startsWith("demo:"))
    val title = remember(session, messages) { session.forDisplay(messages).topic.ifBlank { "New chat" } }
    // Close the editor if another client renames this conversation while it is open.
    var draft by remember(session.label) { mutableStateOf<String?>(null) }
    Text(
        title,
        style = MaterialTheme.typography.bodyMedium,
        color = LauncherColors.TextSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.clickable(enabled = editable, onClickLabel = "Rename chat") {
            draft = if (session.isDashboardChat) session.label.ifBlank { session.topic } else session.visibleLabel().orEmpty()
        }.padding(vertical = 6.dp)
    )
    val text = draft ?: return
    AlertDialog(
        onDismissRequest = { draft = null },
        title = { Text("Rename chat") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { if (it.length <= 512) draft = it },
                label = { Text("Chat title") },
                singleLine = true
            )
        },
        confirmButton = {
            TextButton(
                enabled = text.isNotBlank() && text.trim() != session.label,
                onClick = {
                    draft = null
                    onRename(session, text.trim())
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = { draft = null }) { Text("Cancel") } }
    )
}
