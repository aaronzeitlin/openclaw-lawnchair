package com.zeitlinfamily.openclawlauncher.person

import android.app.Activity
import android.content.ContentUris
import android.content.Intent
import android.provider.CalendarContract
import android.service.notification.StatusBarNotification
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.homeassistant.*
import com.zeitlinfamily.openclawlauncher.data.openclaw.*
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import com.zeitlinfamily.openclawlauncher.ui.DeckHandoff
import com.zeitlinfamily.openclawlauncher.ui.theme.OpenClawLauncherTheme
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class FavoritePanel {
    private var attached = false
    private var selected by mutableStateOf(FAVORITE_ID)
    private var compose by mutableStateOf<Boolean?>(null)
    fun close() { compose = null }

    fun show(
        activity: Activity, id: String, quick: Boolean, notifications: StateFlow<List<StatusBarNotification>>,
        fresh: () -> List<StatusBarNotification>, handoff: DeckHandoff, openGroup: () -> Unit, move: () -> Unit
    ) {
        if (!attached) {
            val host = ComposeView(activity).apply {
                setContent {
                    compose?.let { quickMode ->
                        val person by remember(selected) { FavoriteStore.observe(activity, selected) }.collectAsState(null)
                        OpenClawLauncherTheme {
                            person?.let {
                                key(it.id, it.number, it.conversation) {
                                    FavoriteSheet(it, quickMode, notifications, fresh, handoff, openGroup, move, ::close)
                                }
                            }
                        }
                    }
                }
            }
            activity.addContentView(host, ViewGroup.LayoutParams(0, 0))
            attached = true
        }
        selected = id
        compose = quick
    }
}

private val rose = Color(0xFFFFC4DE)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FavoriteSheet(
    person: FavoritePerson, quick: Boolean, notifications: StateFlow<List<StatusBarNotification>>,
    fresh: () -> List<StatusBarNotification>, handoff: DeckHandoff, openGroup: () -> Unit,
    move: () -> Unit, close: () -> Unit
) {
    val context = LocalContext.current
    val active by notifications.collectAsState()
    val alert = remember(person, active) { if (person.alerts) person.alert(active) else null }
    var editing by remember { mutableStateOf(quick) }
    ModalBottomSheet(
        onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xFF15131C), contentColor = Color.White
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Portrait(person.avatar, Modifier.size(if (editing) 48.dp else 76.dp), person.initial)
                Column {
                    Text(person.label, style = MaterialTheme.typography.headlineSmall, maxLines = 2)
                    if (person.isGabby && person.name != person.label) Text(person.name, maxLines = 1)
                    Text("Google Messages · •••• " + person.number.takeLast(4), color = rose)
                }
            }
            if (person.unavailable) {
                Text("This number is no longer available. Choose it again in Connections → Favorite People.")
                TextButton(onClick = { close(); move() }) { Text("Move or remove shortcut", color = rose) }
            } else if (editing) {
                val scope = rememberCoroutineScope()
                var sending by remember { mutableStateOf(false) }
                val reviewed = remember { alert?.takeIf { it.canReply } }
                var stale by remember { mutableStateOf(false) }
                LaunchedEffect(alert) { if (reviewed != alert) stale = true }
                val direct = reviewed != null && !stale && reviewed == alert
                var draft by remember { mutableStateOf("") }
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                alert?.preview?.let { Text(it, maxLines = 3) }
                OutlinedTextField(
                    draft, { draft = it }, readOnly = sending, label = { Text(if (direct) "Reply to ${person.label}" else "Message ${person.label}") },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus), maxLines = 5,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
                )
                if (!direct) Text("Review and send in Google Messages.", style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = close) { Text("Cancel", color = rose) }
                    Button(
                        enabled = draft.isNotBlank() && !sending,
                        colors = ButtonDefaults.buttonColors(containerColor = rose, contentColor = Color.Black),
                        onClick = {
                            if (direct) {
                                sending = true
                                val text = draft
                                scope.launch {
                                    val latest = runCatching { FavoriteStore.resolve(context, person.id) }.getOrNull()
                                    if (latest != null && latest.number == person.number && !latest.unavailable &&
                                        latest.alerts && latest.contact?.lookup == person.contact?.lookup &&
                                        latest.reply(context, fresh(), reviewed, text)
                                    ) {
                                        draft = ""
                                        close()
                                    } else {
                                        stale = true
                                        Toast.makeText(context, "Reply unavailable. Check the contact in Messages.", Toast.LENGTH_LONG).show()
                                    }
                                    sending = false
                                }
                            } else person.message(context, draft)
                        }
                    ) { Text(if (direct) "Send reply" else "Open in Messages") }
                }
            } else {
                if (alert != null) TextButton(onClick = { editing = true }) {
                    Text(alert.preview ?: "New message · Reply", color = rose, maxLines = 2)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ person.message(context) }, Modifier.weight(1.4f),
                        colors = ButtonDefaults.buttonColors(containerColor = rose, contentColor = Color.Black)
                    ) { Text("Message") }
                    OutlinedButton({ person.dial(context, false) }, Modifier.weight(1f)) { Text("Call", color = rose) }
                    OutlinedButton({ person.dial(context, true) }, Modifier.weight(1f)) { Text("Video", color = rose) }
                }
                person.contact?.let { link ->
                    Row {
                        TextButton({ link.open(context) }) { Text("View contact", color = rose) }
                        TextButton({ link.open(context, edit = true) }) { Text("Edit contact", color = rose) }
                    }
                }
                person.email?.let { address ->
                    HouseholdRow("Email", address) {
                        context.openFavoriteIntent(Intent(Intent.ACTION_SENDTO, android.net.Uri.fromParts("mailto", address, null)),
                            "No email app available")
                    }
                }
                if (person.isGabby) Household(handoff, openGroup)
                TextButton(onClick = { close(); move() }) { Text("Move or remove shortcut", color = rose) }
            }
        }
    }
}

@Composable
private fun Household(handoff: DeckHandoff, openGroup: () -> Unit) {
    val context = LocalContext.current
    val runtime = remember { OpenClawRuntime.getInstance(context) }
    val connection by runtime.haConnection.collectAsState()
    val entities by runtime.haEntities.collectAsState()
    val sessions by runtime.sessions.collectAsState()
    val group = sessions.singleOrNull { it.key.isHouseholdTelegram }?.let { sessions.verifiedGroup(it.key, it.sessionId) }
    val home = entities.takeIf { connection.status == HaConnectionStatus.CONNECTED && !connection.isDemoMode }.orEmpty()
    val presence = when (home["person.gabby"]?.state) {
        "home" -> "At home"
        "not_home" -> "Away"
        else -> null
    }
    val event = listOf("calendar.family", "calendar.household").firstNotNullOfOrNull {
        home[it]?.takeIf { item -> item.hasKnownState }?.familyEvent?.takeIf(String::isNotBlank)
    }
    val groceryCount = (home["todo.groceries"] ?: home["todo.shopping_list"])?.state?.toIntOrNull()?.takeIf { it >= 0 }
    Text(listOfNotNull("Household", presence).joinToString(" · "), style = MaterialTheme.typography.titleMedium, color = rose)
    Surface(shape = MaterialTheme.shapes.large, color = Color(0xFF25222E)) {
        Column(Modifier.fillMaxWidth()) {
            if (group != null) HouseholdRow("Rosie", "Family group on Telegram") {
                val current = runtime.sessions.value.verifiedGroup(group.key, group.sessionId) ?: return@HouseholdRow
                handoff.clear()
                runtime.selectSession(current)
                openGroup()
            }
            home.tonightsDinner()?.let { meal ->
                HouseholdRow("Tonight’s dinner", meal) { handoff.openHomeCard(HaFilterCategory.FAVORITES) }
            }
            if (groceryCount != null) HouseholdRow("Groceries", "$groceryCount remaining") {
                handoff.openHomeCard(HaFilterCategory.LISTS)
            }
            HouseholdRow("Calendar", event ?: "Open today’s schedule") {
                val time = ContentUris.withAppendedId(CalendarContract.CONTENT_URI.buildUpon().appendPath("time").build(), System.currentTimeMillis())
                context.openFavoriteIntent(Intent(Intent.ACTION_VIEW, time), "No calendar available")
            }
        }
    }
}

@Composable
private fun HouseholdRow(label: String, description: String, click: () -> Unit) {
    Surface(onClick = click, color = Color.Transparent, contentColor = Color.White) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleMedium)
                Text(description, color = Color(0xFFCFC6D4), style = MaterialTheme.typography.bodyMedium)
            }
            Text("›", style = MaterialTheme.typography.headlineSmall, color = rose)
        }
    }
}
