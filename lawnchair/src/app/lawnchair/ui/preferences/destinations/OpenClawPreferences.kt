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
import androidx.compose.foundation.layout.padding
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
                        contactPicker = { selected ->
                            val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                                if (result.resultCode == android.app.Activity.RESULT_OK) {
                                    val clip = result.data?.clipData
                                    val single = if (clip?.itemCount == 1) clip.getItemAt(0).uri else null
                                    val data = result.data?.data
                                    selected(
                                        when {
                                            (clip?.itemCount ?: 0) > 1 -> null
                                            data != null && single != null && data != single -> null
                                            else -> data ?: single
                                        },
                                    )
                                }
                            }
                            val launch: (Boolean, Boolean) -> Unit = { byName, chooseApp ->
                                val type = if (byName) ContactsContract.Contacts.CONTENT_TYPE else ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE
                                try {
                                    val collection = if (byName) ContactsContract.Contacts.CONTENT_URI else ContactsContract.CommonDataKinds.Phone.CONTENT_URI
                                    val request = Intent(Intent.ACTION_PICK).setDataAndType(collection, type)
                                    pick.launch(if (chooseApp) Intent.createChooser(request, "Choose a Contacts app") else request)
                                } catch (_: android.content.ActivityNotFoundException) {
                                    selected(null)
                                } catch (_: SecurityException) {
                                    selected(null)
                                }
                            }
                            launch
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
