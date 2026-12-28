package app.lawnchair.ui.preferences.destinations

import android.os.Build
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
