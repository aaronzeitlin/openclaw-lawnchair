package com.zeitlinfamily.openclawlauncher.person

import android.graphics.Bitmap
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.service.notification.StatusBarNotification
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers

@Composable
internal fun Portrait(avatar: Bitmap?, modifier: Modifier, initial: String = "G") {
    if (avatar != null) {
        Image(avatar.asImageBitmap(), null, modifier.clip(CircleShape))
    } else {
        Surface(modifier, shape = CircleShape, color = androidx.compose.ui.graphics.Color(0xFF4D3458)) {
            Box(contentAlignment = Alignment.Center) {
                Text(initial, style = MaterialTheme.typography.headlineSmall, color = androidx.compose.ui.graphics.Color(0xFFFFD9F0))
            }
        }
    }
}

@Composable
fun FavoriteSettings(
    notifications: StateFlow<List<StatusBarNotification>>,
    accessEnabled: Boolean,
    contactPicker: @Composable ((Uri?) -> Unit) -> ((Boolean, Boolean) -> Unit),
    syncAccess: @Composable () -> Unit,
    photoPicker: @Composable ((Bitmap) -> Unit) -> Unit
) {
    val context = LocalContext.current
    val people by remember(context) { FavoriteStore.people(context) }.collectAsState(null)
    val syncEnabled by remember(context) { accessChanges.map { context.canSyncFavorites() } }.collectAsState(context.canSyncFavorites())
    val all = people.orEmpty()
    val gabby = all.firstOrNull { it.isGabby }
    val others = all.filterNot { it.isGabby }
    val detail = when {
        others.isEmpty() -> if (gabby == null) "Set up Gabby and add shortcuts" else "Gabby · Google Messages"
        else -> "Gabby  ·  " + others.joinToString("  ·  ") { it.label }.take(46)
    }
    ConnectionGroup("Favorite People", detail) {
        var editing by rememberSaveable { mutableStateOf<String?>(null) }
        val id = editing
        if (people == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else if (id == null) {
            PersonRow(gabby, true) { editing = FAVORITE_ID }
            others.forEach { person ->
                HorizontalDivider()
                PersonRow(person, false) { editing = person.id }
            }
            OutlinedButton({ editing = newFavoriteId() }, Modifier.fillMaxWidth()) { Text("Add person") }
            Text("Tap a shortcut to text, swipe up to reply, or hold it in the dock for a contact card.",
                style = MaterialTheme.typography.bodyMedium)
            if (!syncEnabled) syncAccess()
        } else key(id) {
            val saved = all.singleOrNull { it.id == id }
            val scope = rememberCoroutineScope()
            var picked by remember { mutableStateOf<FavoritePerson?>(null) }
            var phone by remember { mutableStateOf(saved?.number.orEmpty()) }
            var override by remember { mutableStateOf(saved?.avatar?.takeIf { saved.customPhoto }) }
            var alerts by remember { mutableStateOf(saved?.alerts == true) }
            var preview by remember { mutableStateOf(saved?.preview == true) }
            var linked by remember { mutableStateOf(saved?.conversation) }
            var busy by remember { mutableStateOf(false) }
            var remove by remember { mutableStateOf(false) }
            val primary = id == FAVORITE_ID
            val selection = picked
            val current = if (selection == null) saved else key(selection) {
                remember(selection) {
                    contactChanges(context).map { refreshContact(context, selection) }.flowOn(Dispatchers.IO)
                }.collectAsState(selection).value
            }
            val label = if (primary) "Gabby" else current?.name ?: "New favorite"
            val number = enteredNumber(phone)
            val next = number?.takeIf { primary || current?.contact != null }?.let {
                FavoritePerson(it, alerts, alerts && preview, linked.takeIf { alerts }, override, id,
                    current?.name ?: label, current?.contact)
            }
            val duplicate = all.any { it.id != id && (it.number == number || (linked != null && it.conversation == linked)) }
            fun feedback(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
            fun save(person: FavoritePerson?) {
                busy = true
                scope.launch {
                    runCatching { FavoriteStore.save(context.applicationContext, id, person) }
                        .onSuccess {
                            editing = null
                            if (person == null) feedback("Removed from favorites. Remove any shortcut from Home.")
                        }.onFailure { feedback("Couldn’t save. Check the number and try again.") }
                    busy = false
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Portrait(override ?: current?.avatar?.takeUnless { current.customPhoto }, Modifier.size(56.dp), label.take(1).uppercase())
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.titleLarge)
                    if (current != null && current.name != label) Text(current.name)
                    if (current?.contact != null) Text(if (syncEnabled) "Linked to Contacts" else "Saved on this phone",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            var selectionError by remember(syncEnabled) { mutableStateOf<PhoneSelection.Failure?>(null) }
            var choices by remember { mutableStateOf<List<PhoneChoice>>(emptyList()) }
            var direct by remember(syncEnabled) { mutableStateOf(false) }
            fun select(result: FavoritePerson) {
                choices = emptyList()
                selectionError = null
                if (saved != null && !samePerson(saved, result)) {
                    feedback("To choose a different person, tap Add person.")
                    return
                }
                if (enteredNumber(phone) != result.number) {
                    linked = null
                    preview = false
                    alerts = false
                    override = null
                }
                picked = result
                phone = result.number
            }
            val byName = syncEnabled && !direct
            val launchPicker = contactPicker { uri ->
                busy = true
                scope.launch {
                    try {
                        when (val answer = pickedPhones(context, uri, id)) {
                            is PhoneSelection.Failure -> selectionError = answer
                            is PhoneSelection.Options -> {
                                selectionError = null
                                if (answer.lines.size == 1 && !answer.hasInvalid) select(answer.lines.single().person)
                                else choices = answer.lines
                            }
                        }
                    } finally { busy = false }
                }
            }
            fun pick(person: Boolean) {
                direct = !person
                val chooseApp = selectionError != null
                selectionError = null
                launchPicker(person, chooseApp)
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            else OutlinedButton({ pick(byName) }, Modifier.fillMaxWidth()) {
                Text(if (byName) "Choose by name" else "Choose from Contacts")
            }
            selectionError?.let { failure ->
                Text(failure.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                if (syncEnabled) {
                    TextButton(enabled = !busy, onClick = { pick(!byName) }) {
                        Text(if (byName) "Pick a phone number instead" else "Pick a person instead")
                    }
                } else {
                    Text("For another way to pick a number, allow Contacts access and choose the person by name.",
                        style = MaterialTheme.typography.bodySmall)
                    syncAccess()
                }
            }
            if (choices.isNotEmpty()) {
                AlertDialog(
                    onDismissRequest = { choices = emptyList() },
                    title = { Text("Choose a number for ${choices.first().person.name}", maxLines = 2) },
                    text = {
                        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            choices.forEach { line ->
                                OutlinedButton({ select(line.person) }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
                                    Column(Modifier.fillMaxWidth()) {
                                        line.type?.takeIf { it != Phone.TYPE_CUSTOM }?.let {
                                            Text(Phone.getTypeLabel(context.resources, it, null).toString(),
                                                style = MaterialTheme.typography.labelMedium)
                                        }
                                        Text(line.person.number, style = MaterialTheme.typography.titleMedium)
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {},
                    dismissButton = { TextButton({ choices = emptyList() }) { Text("Cancel") } }
                )
            }
            if (current?.contact != null) {
                Text(current.number, style = MaterialTheme.typography.titleMedium)
                if (current.unavailable) Text("Choose a current number from Contacts.", color = MaterialTheme.colorScheme.error)
                if (!syncEnabled && selectionError == null) syncAccess()
                current.email?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            } else if (primary || syncEnabled) {
                OutlinedTextField(phone, { phone = it.take(30); linked = null; selectionError = null }, singleLine = true,
                    label = { Text(if (primary) "Gabby’s phone number" else "Phone number") }, isError = phone.isNotBlank() && number == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
                if (syncEnabled && number != null) {
                    key(phone) { LinkNumber(number, id, !busy, ::select) }
                } else {
                    Text(if (primary) "Or enter a US number or a number with country code."
                        else "Enter the full number to find an exact match in Contacts.",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            if (duplicate) Text("That number or conversation is already a favorite.", color = MaterialTheme.colorScheme.error)
            if (primary || current != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    photoPicker { override = it }
                    if (override != null) TextButton(onClick = { override = null }) {
                        Text(if (current?.contact == null) "Clear" else "Use contact photo")
                    }
                }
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
                    Text("Uses Ghost’s existing notification access. If Messages hides the number, link the one-to-one chat for alerts only. Replies will open in Messages.",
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

                Button(onClick = { save(next) }, modifier = Modifier.fillMaxWidth(),
                    enabled = next != null && !duplicate && !busy && current?.unavailable != true) { Text("Save $label") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({ editing = null }, enabled = !busy) { Text("Cancel") }
                if (saved != null) TextButton({ remove = true }, enabled = !busy) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            }
            if (remove) AlertDialog(onDismissRequest = { remove = false },
                title = { Text("Remove $label from favorites?") },
                text = { Text("Your contact and messages will stay on the phone.") },
                confirmButton = { TextButton({ remove = false; save(null) }) { Text("Remove") } },
                dismissButton = { TextButton({ remove = false }) { Text("Cancel") } })
        }
    }
}

@Composable
private fun PersonRow(person: FavoritePerson?, primary: Boolean, edit: () -> Unit) {
    val context = LocalContext.current
    val label = person?.label ?: "Gabby"
    Row(Modifier.fillMaxWidth().clickable(onClick = edit).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Portrait(person?.avatar, Modifier.size(if (primary) 56.dp else 44.dp), label.take(1).uppercase())
        Column(Modifier.weight(1f)) {
            Text(label, style = if (primary) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium)
            Text(when {
                person == null -> "Choose from Contacts"
                person.unavailable -> "Choose a new number"
                else -> (if (person.contact != null) "Contacts" else "Messages") + " · •••• " + person.number.takeLast(4)
            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (person != null && !person.unavailable) {
            TextButton({
                if (!person.pin(context)) Toast.makeText(context, "Set Ghost as Home to pin this shortcut", Toast.LENGTH_LONG).show()
            }) { Text("Pin to Home") }
        } else TextButton(edit) { Text(if (person == null) "Set up" else "Review") }
    }
}
