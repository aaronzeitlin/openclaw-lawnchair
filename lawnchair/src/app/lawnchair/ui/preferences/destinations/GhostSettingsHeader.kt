package app.lawnchair.ui.preferences.destinations

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.lawnchair.preferences.preferenceManager
import app.lawnchair.ui.preferences.components.controls.PreferenceCategory
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceGroupHeading
import app.lawnchair.ui.preferences.navigation.OpenClaw
import app.lawnchair.ui.preferences.navigation.PreferenceRootRoute
import com.android.launcher3.R
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import com.zeitlinfamily.openclawlauncher.ui.GhostUpdateCard

@Composable
internal fun GhostUpdates() {
    val context = LocalContext.current
    val runtime = remember(context) { OpenClawRuntime.getInstance(context) }
    GhostUpdateCard(runtime, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), preferenceManager().hideVersionInfo.get())
}

@Composable
internal fun GhostSettingsHeader(
    onNavigate: (PreferenceRootRoute) -> Unit,
    currentRoute: PreferenceRootRoute,
) {
    GhostUpdates()
    PreferenceGroup {
        PreferenceCategory(
            label = "Connections",
            description = "OpenClaw, Home Assistant and terminal",
            iconResource = R.drawable.ic_smartspace_preferences,
            onNavigate = { onNavigate(OpenClaw) },
            isSelected = currentRoute is OpenClaw,
        )
    }
    PreferenceGroupHeading("Personalization")
}
