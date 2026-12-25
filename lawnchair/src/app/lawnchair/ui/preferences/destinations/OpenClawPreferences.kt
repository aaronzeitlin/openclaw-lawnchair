package app.lawnchair.ui.preferences.destinations

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout
import com.android.launcher3.R
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import com.zeitlinfamily.openclawlauncher.ui.OpenClawSettingsContent

@Composable
fun OpenClawPreferences(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val runtime = remember(context) { OpenClawRuntime.getInstance(context) }

    PreferenceLayout(
        label = stringResource(id = R.string.openclaw_label),
        backArrowVisible = !LocalIsExpandedScreen.current,
        scrollState = null,
        bottomBar = {},
        modifier = modifier,
    ) {
        OpenClawSettingsContent(runtime = runtime)
    }
}
