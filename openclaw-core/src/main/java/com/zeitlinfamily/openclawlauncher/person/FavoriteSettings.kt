package com.zeitlinfamily.openclawlauncher.person

import android.graphics.Bitmap
import android.service.notification.StatusBarNotification
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.ui.ConnectionGroup
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

@Composable
internal fun Portrait(avatar: Bitmap?, modifier: Modifier) {
    if (avatar != null) {
        Image(avatar.asImageBitmap(), null, modifier.clip(CircleShape))
    } else {
        Surface(modifier, shape = CircleShape, color = androidx.compose.ui.graphics.Color(0xFF4D3458)) {
            Box(contentAlignment = Alignment.Center) {
                Text("G", style = MaterialTheme.typography.headlineSmall, color = androidx.compose.ui.graphics.Color(0xFFFFD9F0))
            }
        }
    }
}

@Composable
fun FavoriteSettings(
    notifications: StateFlow<List<StatusBarNotification>>,
    accessEnabled: Boolean,
    photoPicker: @Composable ((Bitmap) -> Unit) -> Unit
) {
    val context = LocalContext.current
    val saved by remember(context) { FavoriteStore.observe(context) }.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    ConnectionGroup("Gabby", if (saved == null) "Set up a Messages shortcut" else "Google Messages · •••• " + saved?.number?.takeLast(4)) {
        var phone by remember(saved) { mutableStateOf(saved?.number.orEmpty()) }
        var avatar by remember(saved) { mutableStateOf(saved?.avatar) }
        var alerts by remember(saved) { mutableStateOf(saved?.alerts == true) }
        var preview by remember(saved) { mutableStateOf(saved?.preview == true) }
        var linked by remember(saved) { mutableStateOf(saved?.conversation) }
        val number = phoneNumber(phone)
        val next = number?.let { FavoritePerson(it, alerts, alerts && preview, linked.takeIf { alerts }, avatar) }
        var busy by remember { mutableStateOf(false) }
        fun feedback(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        fun save(person: FavoritePerson?) {
            val icon = person ?: saved?.copy(avatar = null)
            busy = true
            scope.launch {
                runCatching { FavoriteStore.save(context.applicationContext, person, icon) }
                    .onSuccess { updated ->
                        feedback(when {
                            !updated -> "Shortcut image couldn’t update. Remove the old shortcut from Home."
                            person == null -> "Disconnected. Remove the shortcut from Home."
                            else -> "Saved on this phone"
                        })
                    }.onFailure { feedback("Couldn’t save. Try again.") }
                busy = false
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Portrait(avatar, Modifier.size(52.dp))
            Spacer(Modifier.width(8.dp))
            photoPicker { avatar = it }
            if (avatar != null) TextButton(onClick = { avatar = null }) { Text("Clear") }
        }
        OutlinedTextField(
            phone, { phone = it.take(30); linked = null }, singleLine = true,
            label = { Text("Gabby’s phone number") }, isError = phone.isNotBlank() && number == null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier.fillMaxWidth()
        )
        Text("Use a US number or include the country code. Only this phone stores the number.", style = MaterialTheme.typography.bodySmall)
        if (android.os.Build.VERSION.SDK_INT >= 30) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Priority message alerts", Modifier.weight(1f))
            Switch(alerts, {
                alerts = it
                if (!it) {
                    linked = null
                    preview = false
                }
            })
        }
        if (alerts && !accessEnabled) {
            Text("Priority alerts need Ghost’s notification access. You can still open Messages without it.",
                style = MaterialTheme.typography.bodyMedium)
        }
        if (alerts && accessEnabled) {
            Text("Uses Ghost’s existing notification access. If Messages hides the number, link her one-to-one chat for alerts only. Replies will open in Messages.",
                style = MaterialTheme.typography.bodySmall)
            val active by notifications.collectAsState()
            val choices = remember(active) {
                active.mapNotNull { it.directMessage() }.filter {
                    it.sender.phone == null && it.sender.conversation != null && it.label.isNotBlank()
                }.distinctBy { it.sender.conversation }
            }
            if (linked != null) {
                TextButton(onClick = { linked = null }) { Text("Unlink Messages conversation") }
            } else if (number != null) {
                choices.filter { choice -> choices.count { it.label == choice.label } == 1 }.forEach { choice ->
                    TextButton(onClick = { linked = choice.sender.conversation }) {
                        Text("Link conversation with " + choice.label)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Show text on Home", Modifier.weight(1f))
                Switch(preview, { preview = it })
            }
        }
        if (saved == null || next != saved) {
            Button(onClick = { save(next) }, enabled = next != null && !busy, modifier = Modifier.fillMaxWidth()) {
                Text("Save Gabby")
            }
        } else {
            Button(onClick = {
                if (saved?.pin(context, update = false) != true) feedback("Set Ghost as Home to pin this shortcut")
            }, modifier = Modifier.fillMaxWidth()) { Text("Add Gabby to Home") }
            Text("Drag the shortcut into your dock. Tap to text, swipe up to reply, or hold in the dock for her card.",
                style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { save(null) }, enabled = !busy) { Text("Disconnect Gabby") }
        }
    }
}
