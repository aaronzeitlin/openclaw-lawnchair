package app.lawnchair.ui.preferences.about

import android.content.Intent
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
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

@Composable
internal fun GhostAbout() {
    val context = LocalContext.current
    var credits by rememberSaveable { mutableStateOf(false) }
    fun visit(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, url.toUri())
        if (intent.resolveActivity(context.packageManager) != null) context.startActivity(intent)
    }

    PreferenceLayout(
        label = "About Ghost Launcher",
        backArrowVisible = !LocalIsExpandedScreen.current,
        isExpandedScreen = true,
    ) {
        Text(
            "OpenClaw, Home Assistant and a terminal, within reach from Home.",
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodyLarge,
        )
        GhostUpdates()
        PreferenceGroup(heading = "Ghost Launcher") {
            ClickablePreference(
                label = "Source code",
                subtitle = if (preferenceManager().hideVersionInfo.get()) null else BuildConfig.VERSION_DISPLAY_NAME,
                onClick = { visit("https://github.com/aaronzeitlin/openclaw-lawnchair") },
            )
            NavigationActionPreference(label = stringResource(R.string.acknowledgements), destination = AboutLicenses)
        }
        PreferenceGroup(heading = "Built on Lawnchair") {
            ClickablePreference(
                label = if (credits) "Hide contributors" else "Lawnchair contributors",
                onClick = { credits = !credits },
            )
            if (credits) {
                AboutViewModel.credits.forEach { ContributorRow(member = it) }
            }
            ClickablePreference(label = "Lawnchair privacy policy", onClick = { visit("https://lawnchair.app/privacy_policy") })
        }
    }
}
