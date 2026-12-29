package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawMessage
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession
import com.zeitlinfamily.openclawlauncher.data.openclaw.isBackgroundSession
import com.zeitlinfamily.openclawlauncher.data.openclaw.isDashboardChat
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors

@Composable
internal fun ChatTitle(
    session: OpenClawSession,
    messages: List<OpenClawMessage>,
    connected: Boolean,
    onRename: (OpenClawSession, String) -> Unit
) {
    val editable = connected && session.sessionId.isNotBlank() && (session.isDashboardChat || session.key.startsWith("demo:"))
    val title = remember(session, messages) {
        session.forDisplay(messages).topic.ifBlank { if (session.isBackgroundSession) "Run history" else "New chat" }
    }
    // Close the editor if another client renames this conversation while it is open.
    var draft by remember(session.label) { mutableStateOf<TextFieldValue?>(null) }
    Text(
        title,
        style = MaterialTheme.typography.bodyMedium,
        color = LauncherColors.TextSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.clickable(enabled = editable, onClickLabel = "Rename chat") {
            val initial = if (session.isDashboardChat) session.label.ifBlank { session.topic } else session.visibleLabel().orEmpty()
            draft = TextFieldValue(initial, TextRange(0, initial.length))
        }.padding(top = 2.dp, bottom = 4.dp)
    )
    val value = draft ?: return
    val label = value.text.trim()
    val valid = editable && label.isNotEmpty() && label != session.label && label.none { it.isISOControl() }
    fun save() {
        if (!valid) return
        draft = null
        onRename(session, label)
    }

    AlertDialog(
        onDismissRequest = { draft = null },
        title = { Text("Rename chat") },
        text = {
            val focus = remember { FocusRequester() }
            OutlinedTextField(
                value = value,
                onValueChange = { if (it.text.length <= 512) draft = it },
                label = { Text("Chat title") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() }),
                modifier = Modifier.focusRequester(focus)
            )
            LaunchedEffect(focus) { focus.requestFocus() }
        },
        confirmButton = { TextButton(enabled = valid, onClick = ::save) { Text("Save") } },
        dismissButton = { TextButton(onClick = { draft = null }) { Text("Cancel") } }
    )
}
