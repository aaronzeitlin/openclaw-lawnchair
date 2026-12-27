package app.lawnchair.ui.preferences.about

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.lawnchair.preferences.preferenceManager
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.components.NavigationActionPreference
import app.lawnchair.ui.preferences.components.controls.ClickablePreference
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout
import app.lawnchair.ui.preferences.destinations.GhostUpdates
import app.lawnchair.ui.preferences.navigation.AboutLicenses
import com.android.launcher3.BuildConfig
import com.android.launcher3.R
import com.zeitlinfamily.openclawlauncher.ui.GhostAboutContent

@Composable
internal fun GhostAbout() {
    PreferenceLayout(
        label = "About Ghost Launcher",
        backArrowVisible = !LocalIsExpandedScreen.current,
        isExpandedScreen = true,
    ) {
        GhostAboutContent(
            version = if (preferenceManager().hideVersionInfo.get()) null else BuildConfig.VERSION_DISPLAY_NAME,
            updates = { GhostUpdates() },
            group = { title, rows -> PreferenceGroup(heading = title, content = rows) },
            action = { title, subtitle, click -> ClickablePreference(label = title, subtitle = subtitle, onClick = click) },
            licenses = {
                NavigationActionPreference(label = stringResource(R.string.acknowledgements), destination = AboutLicenses)
            },
            contributors = { AboutViewModel.credits.forEach { ContributorRow(member = it) } },
        )
    }
}
