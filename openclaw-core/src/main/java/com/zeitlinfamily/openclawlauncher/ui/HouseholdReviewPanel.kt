package com.zeitlinfamily.openclawlauncher.ui

import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.zeitlinfamily.openclawlauncher.data.openclaw.HouseholdReview
import com.zeitlinfamily.openclawlauncher.data.openclaw.HouseholdReviews
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun HouseholdReviewPanel(client: HouseholdReviews, notice: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var cards by remember { mutableStateOf(emptyList<HouseholdReview>()) }
    var selected by remember { mutableStateOf<String?>(null) }
    var submitting by remember { mutableStateOf(false) }
    val focused = LocalWindowInfo.current.isWindowFocused
    // A secure dialog takes focus from the launcher window itself.
    if (!focused && selected == null) return
    LaunchedEffect(client, submitting) {
        while (!submitting) {
            try {
                cards = client.pending()
                if (cards.none { it.ticket == selected }) selected = null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                cards = emptyList()
                selected = null
                delay(20_000)
            }
            delay(if (cards.isEmpty()) 8_000 else 3_000)
        }
    }
    if (cards.isEmpty()) return
    Surface(
        onClick = { selected = cards.first().ticket },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = LauncherColors.OpenClawCyan.copy(alpha = .12f),
    ) {
        Text("Private review · " + cards.size + " pending", modifier = Modifier.padding(14.dp),
            style = MaterialTheme.typography.titleSmall, color = LauncherColors.OpenClawCyan)
    }
    val item = cards.singleOrNull { it.ticket == selected } ?: return
    fun resolve(approve: Boolean) {
        if (submitting || selected != item.ticket) return
        submitting = true
        scope.launch {
            try {
                val accepted = client.submit(item, approve)
                notice(when {
                    !accepted -> "Request unavailable. Check the conversation."
                    approve -> "Approved. Check the conversation for the result."
                    else -> "Declined."
                })
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice("Decision unconfirmed. Check before trying again.")
            } finally {
                cards = emptyList()
                selected = null
                submitting = false
            }
        }
    }
    Dialog(
        onDismissRequest = { if (!submitting) selected = null },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
    ) {
        Surface(shape = RoundedCornerShape(22.dp), color = LauncherColors.Surface) {
            key(item.ticket) {
                var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
                LaunchedEffect(item.ticket) {
                    while (item.current(now)) {
                        delay(1_000)
                        now = System.currentTimeMillis()
                    }
                    selected = null
                }
                val ready = item.current(now) && !submitting
                Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(item.title, style = MaterialTheme.typography.titleLarge, color = LauncherColors.TextPrimary)
                    Text("Expires in " + ((item.expires - now).coerceAtLeast(0) + 999) / 1000 + "s · One use",
                        color = LauncherColors.TextSecondary)
                    Text(item.summary, color = LauncherColors.TextPrimary)
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = ready, onClick = {
                        try {
                            val url = client.browserUrl(item)
                            selected = null
                            CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url))
                        } catch (_: Exception) {
                            notice("Couldn’t open the private review.")
                        }
                    }) { Text("Review in browser", color = LauncherColors.OpenClawCyan) }
                    if (item.quick) {
                        Button(modifier = Modifier.fillMaxWidth(), enabled = ready, onClick = { resolve(true) }) {
                            Text(item.verb)
                        }
                    }
                    TextButton(modifier = Modifier.fillMaxWidth(), enabled = ready, onClick = { resolve(false) }) {
                        Text("Decline", color = LauncherColors.AlertCoral)
                    }
                    if (cards.size > 1) {
                        TextButton(enabled = ready, onClick = {
                            selected = cards[(cards.indexOf(item) + 1) % cards.size].ticket
                        }) { Text("Next request", color = LauncherColors.TextSecondary) }
                    }
                }
            }
        }
    }
}
