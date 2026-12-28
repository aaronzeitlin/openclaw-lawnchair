package app.lawnchair.ui.preferences.destinations

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.lawnchair.NotificationManager
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.components.layout.PreferenceScaffold
import com.android.launcher3.R
import com.zeitlinfamily.openclawlauncher.person.FavoriteSettings
import com.zeitlinfamily.openclawlauncher.person.pickedPerson
import com.zeitlinfamily.openclawlauncher.person.refreshFavoriteContacts
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import com.zeitlinfamily.openclawlauncher.ui.OpenClawSettingsContent
import kotlinx.coroutines.launch

@Composable
fun OpenClawPreferences(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val runtime = remember(context) { OpenClawRuntime.getInstance(context) }

    PreferenceScaffold(
        label = if (com.android.launcher3.BuildConfig.FLAVOR_channel == "openclaw") "Connections" else stringResource(id = R.string.openclaw_label),
        backArrowVisible = !LocalIsExpandedScreen.current,
        // Use Lawnchair's compact, pinned title even on phones.
        isExpandedScreen = true,
        bottomBar = {},
        modifier = modifier,
    ) { padding ->
        Box(Modifier.padding(padding).consumeWindowInsets(padding)) {
            val ghost = com.android.launcher3.BuildConfig.FLAVOR_channel == "openclaw"
            OpenClawSettingsContent(runtime = runtime, showUpdates = !ghost) {
                if (ghost) {
                    FavoriteSettings(
                        NotificationManager.INSTANCE.get(context).notifications,
                        app.lawnchair.ui.preferences.components.notificationServiceEnabled(),
                        contactPicker = { id, selected ->
                            val scope = rememberCoroutineScope()
                            val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                                val uri = result.data?.data
                                if (result.resultCode == android.app.Activity.RESULT_OK && uri != null) {
                                    scope.launch {
                                        val person = pickedPerson(context, uri, id)
                                        if (person != null) selected(person) else Toast.makeText(context, "Choose a contact with a valid mobile number", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    try {
                                        pick.launch(Intent(Intent.ACTION_PICK).setType(ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE))
                                    } catch (_: android.content.ActivityNotFoundException) {
                                        Toast.makeText(context, "No Contacts app available", Toast.LENGTH_LONG).show()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Choose from Contacts") }
                        },
                        syncAccess = {
                            val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                                refreshFavoriteContacts()
                                if (!granted) Toast.makeText(context, "You can still pick a number without sync", Toast.LENGTH_LONG).show()
                            }
                            TextButton({ allow.launch(Manifest.permission.READ_CONTACTS) }) { Text("Allow Contacts access for photo and email sync") }
                        },
                    ) { selected ->
                        val scope = rememberCoroutineScope()
                        val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                            if (uri != null && Build.VERSION.SDK_INT >= 28) {
                                scope.launch {
                                    val image = com.zeitlinfamily.openclawlauncher.person.favoritePhoto(context, uri)
                                    if (image != null) selected(image) else Toast.makeText(context, "Couldn’t open picture", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                        if (Build.VERSION.SDK_INT >= 28) {
                            TextButton(onClick = { pick.launch("image/*") }) { Text("Choose photo") }
                        }
                    }
                }
            }
        }
    }
}
