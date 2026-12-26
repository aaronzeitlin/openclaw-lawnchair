package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** Suggestions and speech are editable input. Only Send can run a command. */
internal fun chatDraft(input: String, existing: String = ""): TextFieldValue {
    val addition = input.trim()
    val space = if (existing.isNotEmpty() && !existing.last().isWhitespace() && addition.isNotEmpty()) " " else ""
    val text = existing + space + addition
    return TextFieldValue(text, TextRange(text.length))
}
