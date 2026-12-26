package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.termux.terminal.TerminalSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors

@Composable
internal fun TerminalExcerptReview(attachment: String, cancel: () -> Unit, openDraft: () -> Unit) {
    AlertDialog(
        onDismissRequest = cancel,
        containerColor = LauncherColors.SolidObsidian,
        title = { Text("Check for sensitive text") },
        text = {
            Text(
                attachment,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.verticalScroll(rememberScrollState())
            )
        },
        confirmButton = { TextButton(onClick = openDraft) { Text("Open draft") } },
        dismissButton = { TextButton(onClick = cancel) { Text("Cancel") } }
    )
}

@Composable
internal fun TerminalCodeReview(
    code: String,
    label: String,
    session: TerminalSession,
    currentRevision: () -> Int,
    startingLocalShell: Boolean,
    isCurrent: () -> Boolean,
    close: () -> Unit,
    showToast: (String) -> Unit
) {
    // A fresh PTY gets its first prompt only after TerminalView has measured the screen.
    // Wait before presenting the review. Once visible, never rebase it on newer output.
    var preparing by remember(code) { mutableStateOf(startingLocalShell) }
    if (preparing) {
        LaunchedEffect(code) {
            withTimeoutOrNull(3000) {
                while (isCurrent() && !session.readyForInsertion()) delay(50)
            }
            preparing = false
        }
        return
    }
    val target = remember(code) { TerminalReviewTarget(session, label, currentRevision()) }
    var buffer by remember(code) { mutableStateOf(code) }
    var consumed by remember(code) { mutableStateOf(false) }

    fun canInsert() = !consumed && target.matches(session, label, currentRevision()) &&
        isCurrent() && target.session.readyForInsertion()

    val allowed = canInsert()
    val valid = canInsertTerminalLine(buffer)
    AlertDialog(
        onDismissRequest = close,
        containerColor = LauncherColors.SolidObsidian,
        title = { Text("Review for Terminal") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("${target.label} · shell session ${target.session.mHandle.take(8)}")
                Text(
                    when {
                        !allowed -> "Insertion unavailable. Return to an empty shell prompt and start a new review."
                        !valid -> "Keep just one line of up to 1024 characters. Remove line breaks and control characters."
                        else -> "Press Enter in Terminal yourself to run the line."
                    },
                    modifier = Modifier.padding(vertical = 8.dp)
                )
                OutlinedTextField(
                    value = buffer,
                    onValueChange = { buffer = it },
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    label = { Text("Command") },
                    maxLines = 8
                )
            }
        },
        confirmButton = {
            TextButton(enabled = valid && allowed, onClick = {
                if (canInsert() && canInsertTerminalLine(buffer)) {
                    consumed = true
                    // Write only to this PTY. The manager's active session could have changed.
                    val bytes = buffer.toByteArray(Charsets.UTF_8)
                    target.session.write(bytes, 0, bytes.size)
                } else {
                    showToast("Terminal changed. Nothing inserted.")
                }
                close()
            }) { Text("Insert without Enter") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } }
    )
}
