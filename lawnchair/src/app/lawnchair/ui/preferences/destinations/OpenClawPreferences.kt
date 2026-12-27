package app.lawnchair.ui.preferences.destinations

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.components.layout.PreferenceScaffold
import com.android.launcher3.R
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import com.zeitlinfamily.openclawlauncher.ui.OpenClawSettingsContent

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
            OpenClawSettingsContent(runtime = runtime, showUpdates = com.android.launcher3.BuildConfig.FLAVOR_channel != "openclaw")
        }
    }
}
