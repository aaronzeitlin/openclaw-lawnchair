package com.zeitlinfamily.openclawlauncher.person

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun favoritePerson(): FavoritePerson? {
    val context = LocalContext.current
    return remember(context) { FavoriteStore.observe(context) }.collectAsState(null).value?.takeUnless { it.unavailable }
}

// Content chosen elsewhere never goes through the notification reply path.
// Freeze the reviewed text even if the track or source message changes.
@Composable
internal fun FavoriteDraft(person: FavoritePerson, text: String, compact: Boolean = false) {
    val context = LocalContext.current
    var pending by remember(person.number) { mutableStateOf<String?>(null) }
    if (compact) {
        IconButton(onClick = { pending = text }, modifier = Modifier.semantics { contentDescription = "Share with Gabby" }) {
            Portrait(person.avatar, Modifier.size(28.dp))
        }
    } else {
        TextButton(onClick = { pending = text }) { Text("Share with Gabby") }
    }
    pending?.let { reviewed ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Draft for Gabby") },
            text = { Text(reviewed, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                TextButton(onClick = { pending = null; person.message(context, reviewed) }) { Text("Open in Messages") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } }
        )
    }
}
