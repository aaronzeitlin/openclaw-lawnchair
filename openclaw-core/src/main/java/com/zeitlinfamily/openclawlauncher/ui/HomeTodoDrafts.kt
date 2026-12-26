package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.text.input.TextFieldValue

internal class HomeTodoDrafts {
    private val values = mutableStateMapOf<String, TextFieldValue>()
    private val pending = mutableStateMapOf<String, Boolean>()

    operator fun get(listId: String): TextFieldValue = values[listId] ?: TextFieldValue()

    operator fun set(listId: String, value: TextFieldValue) {
        if (value.text.isEmpty()) values.remove(listId) else values[listId] = value
    }

    fun canSubmit(listId: String, online: Boolean): Boolean =
        online && listId !in pending && this[listId].text.isNotBlank()

    fun submit(listId: String, online: Boolean, add: (String, String, (Boolean) -> Unit) -> Unit) {
        if (!canSubmit(listId, online)) return
        val text = this[listId].text
        pending[listId] = true
        add(listId, text) { success ->
            pending.remove(listId)
            // The user may have edited this list while the server was responding.
            if (success && this[listId].text == text) values.remove(listId)
        }
    }
}
