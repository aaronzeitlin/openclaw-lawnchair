package com.zeitlinfamily.openclawlauncher.ui

import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardReturn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.termux.view.TerminalView
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors
import kotlin.math.abs

// Normal IME composition enables glide typing and keyboard dictation. A transcript
// stays editable until Insert. Only the terminal's own Enter can execute a line.
@Composable
internal fun TerminalTextInput(onCancel: () -> Unit, onInsert: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val tooLong = text.length > 1024
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    Row(
        Modifier.fillMaxWidth().height(44.dp).background(LauncherColors.SolidObsidian),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onCancel) {
            Icon(Icons.Rounded.Close, "Cancel text input", tint = LauncherColors.TextSecondary)
        }
        BasicTextField(
            value = text,
            onValueChange = { text = terminalDraft(it) },
            singleLine = true,
            modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = "Terminal text" },
            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 15.sp, color = Color.White),
            cursorBrush = SolidColor(LauncherColors.OpenClawCyan),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (!tooLong && text.isNotEmpty()) onInsert(text) }),
            decorationBox = { input ->
                Box {
                    if (text.isEmpty()) Text("Type, swipe or dictate", color = LauncherColors.TextMuted, fontSize = 14.sp)
                    input()
                }
            }
        )
        if (tooLong) Text("Over 1024 chars", color = LauncherColors.AlertCoral, fontSize = 12.sp)
        IconButton(onClick = { onInsert(text) }, enabled = !tooLong && text.isNotEmpty()) {
            Icon(Icons.Rounded.KeyboardReturn, "Insert text", tint = LauncherColors.OpenClawCyan)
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

/** Only claim upward gestures at the live prompt. Leave history, selection and pinch to Termux. */
internal class KeyboardSwipe(private val view: TerminalView) {
    private val threshold = ViewConfiguration.get(view.context).scaledTouchSlop * 2f
    private var x = 0f
    private var y = 0f
    private var tracking = false
    private var claimed = false

    fun consume(event: MotionEvent, enabled: Boolean, show: () -> Unit): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            x = event.x
            y = event.y
            claimed = false
            tracking = enabled && view.topRow == 0
        }
        if (claimed) return true
        if (!enabled || event.pointerCount != 1 || view.isSelectingText) tracking = false
        if (tracking && event.actionMasked == MotionEvent.ACTION_MOVE) {
            val dx = event.x - x
            val dy = event.y - y
            if (dy > threshold || abs(dx) > threshold && abs(dx) > abs(dy)) tracking = false
            if (tracking && opensKeyboard(dx, dy, threshold)) {
                claimed = true
                val cancel = MotionEvent.obtain(event)
                cancel.action = MotionEvent.ACTION_CANCEL
                view.onTouchEvent(cancel)
                cancel.recycle()
                show()
            }
        }
        return claimed
    }
}
