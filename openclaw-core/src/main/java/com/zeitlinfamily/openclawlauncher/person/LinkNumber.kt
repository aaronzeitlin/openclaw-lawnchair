package com.zeitlinfamily.openclawlauncher.person

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
internal fun LinkNumber(number: String, id: String, enabled: Boolean, select: (FavoritePerson) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var candidates by remember { mutableStateOf(emptyList<NumberMatch>()) }
    var searching by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    fun lookup(confirm: NumberMatch? = null) {
        searching = true
        feedback = null
        scope.launch {
            val matches = exactMatches(context, number)
            searching = false
            candidates = emptyList()
            when {
                matches == null -> feedback = "Can’t check Contacts. Check Contacts access and try again."
                matches.isEmpty() -> feedback = "No exact match in Contacts."
                matches.distinctBy { it.name.lowercase() }.size != matches.size ->
                    feedback = "Two contacts share this name and number. Choose by name instead."
                confirm == null -> candidates = matches
                confirm !in matches -> feedback = "This contact changed. Check the number and try again."
                else -> select(FavoritePerson(number, id = id, name = confirm.name, contact = confirm.link))
            }
        }
    }
    TextButton(onClick = { lookup() }, enabled = enabled && !searching) {
        Text(if (searching) "Checking Contacts…" else "Link this number")
    }
    feedback?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    if (candidates.isNotEmpty()) {
        fun close() { if (!searching) candidates = emptyList() }
        AlertDialog(
            onDismissRequest = { close() },
            title = { Text("Link a contact?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Confirm who uses the number ending in ${number.takeLast(4)}.")
                    candidates.forEach { match ->
                        OutlinedButton(onClick = { lookup(match) }, enabled = !searching && enabled,
                            modifier = Modifier.fillMaxWidth()) { Text("Link ${match.name}") }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { close() }, enabled = !searching) { Text("Cancel") } }
        )
    }
}
