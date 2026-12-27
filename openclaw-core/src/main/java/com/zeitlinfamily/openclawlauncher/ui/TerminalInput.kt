package com.zeitlinfamily.openclawlauncher.ui

import android.view.KeyEvent
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.termux.view.TerminalView
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors
import kotlin.math.abs

internal enum class ShellPrompt(val label: String) {
    TRUST("Trust this host (yes/no)? "),
    DISCONNECT("Disconnect SSH (yes/no)? "),
    DESK("Resume desk [r] or Enter for local shell: "),
    RECOVER("Retry [r], edit [e], or Enter for local shell: "),
    RESTART("Press Enter for a new shell: ");

    fun parse(text: String): ShellReply? = when (this) {
        TRUST, DISCONNECT -> when (text.lowercase()) {
            "yes" -> ShellReply.CONFIRM
            "no" -> ShellReply.CANCEL
            else -> null
        }
        DESK, RECOVER -> when (text.lowercase()) {
            "r", "retry" -> ShellReply.RETRY
            "e", "edit" -> if (this == DESK) null else ShellReply.EDIT
            "" -> ShellReply.CANCEL
            else -> null
        }
        RESTART -> if (text.isEmpty()) ShellReply.CONFIRM else null
    }
}

internal enum class ShellReply { CONFIRM, CANCEL, RETRY, EDIT }

internal fun Modifier.cancelOnEscape(onCancel: () -> Unit) = onPreviewKeyEvent { event ->
    val key = event.nativeKeyEvent
    if (key.keyCode == KeyEvent.KEYCODE_ESCAPE || (key.isCtrlPressed && key.keyCode == KeyEvent.KEYCODE_C)) {
        if (key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) onCancel()
        true
    } else false
}

// Only non-secret input goes through this line editor. In dictation mode Enter
// inserts a sanitized draft. The terminal's own Enter executes it separately.
@Composable
internal fun TerminalTextInput(
    style: TextStyle,
    prompt: ShellPrompt? = null,
    onCancel: () -> Unit,
    onReply: (ShellReply) -> Unit = {},
    onInsert: (String) -> Unit = {}
) {
    var text by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val label = prompt?.label ?: "Insert text > "
    val tooLong = text.length > 1024
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (tooLong) "Over 1024 chars > " else label,
                modifier = Modifier.widthIn(max = this@BoxWithConstraints.maxWidth * 0.8f),
                style = style,
                color = if (invalid || tooLong) LauncherColors.AlertCoral else Color.White
            )
            BasicTextField(
                value = text,
                onValueChange = {
                    invalid = false
                    text = if (prompt == null) terminalDraft(it) else it
                },
                singleLine = true,
                modifier = Modifier.weight(1f).focusRequester(focus).cancelOnEscape(onCancel)
                    .semantics { contentDescription = prompt?.label ?: "Terminal text" },
                textStyle = style,
                cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (prompt == null) KeyboardType.Text else KeyboardType.Ascii,
                    autoCorrectEnabled = prompt == null,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = {
                    when {
                        prompt != null -> {
                            val reply = prompt.parse(text)
                            if (reply != null) onReply(reply) else {
                                text = ""
                                invalid = true
                            }
                        }
                        text.isEmpty() -> onCancel()
                        !tooLong -> onInsert(text)
                    }
                })
            )
        }
    }
    LaunchedEffect(Unit) {
        focus.requestFocus()
        keyboard?.show()
    }
}

internal fun terminalDraft(text: String): String = buildString(text.length) {
    text.forEachIndexed { i, ch ->
        if (ch == '\n' && i > 0 && text[i - 1] == '\r') return@forEachIndexed
        append(if (ch.isISOControl() || ch == '\u2028' || ch == '\u2029') ' ' else ch)
    }
}

internal fun opensKeyboard(dx: Float, dy: Float, threshold: Float): Boolean =
    dy <= -threshold && -dy > abs(dx) * 1.5f

internal fun keyboardSwipeAllowed(
    topRow: Int,
    appOwnsScroll: Boolean,
    fromBottom: Boolean,
    atPrompt: Boolean = true
): Boolean = topRow == 0 && atPrompt && (!appOwnsScroll || fromBottom)

internal fun scrollbackAnchor(topRow: Int, newRows: Int, availableRows: Int): Int =
    if (topRow >= 0) 0 else (topRow - newRows.coerceAtLeast(0)).coerceAtLeast(-availableRows)

// Termux normally returns to the prompt on every screen update. Preserve the line
// being read while output advances, but let Termux manage its own text selection.
internal fun TerminalView.refreshOutput() {
    val emulator = currentSession?.emulator ?: return
    if (topRow < 0 && !isSelectingText && !emulator.isAlternateBufferActive) {
        topRow = scrollbackAnchor(topRow, emulator.scrollCounter, emulator.screen.activeTranscriptRows)
        emulator.clearScrollCounter()
        postInvalidateOnAnimation()
    } else {
        onScreenUpdated()
    }
}

internal fun TerminalView.followPrompt() {
    if (topRow < 0 && !isSelectingText) {
        topRow = 0
        postInvalidateOnAnimation()
    }
}

internal class TerminalModifiers {
    var ctrl by mutableStateOf(false)
    var alt by mutableStateOf(false)

    fun takeCtrl(): Boolean = ctrl.also { ctrl = false }
    fun takeAlt(): Boolean = alt.also { alt = false }
}
