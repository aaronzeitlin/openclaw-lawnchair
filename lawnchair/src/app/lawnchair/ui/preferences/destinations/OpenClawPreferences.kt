package app.lawnchair.ui.preferences.destinations

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.components.controls.SwitchPreference
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout
import app.lawnchair.ui.preferences.components.layout.PreferenceTemplate
import app.lawnchair.utility.NativeUtilityPlatformBridge
import app.lawnchair.utility.NativeUtilityRegistry
import com.android.launcher3.R
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import com.zeitlinfamily.openclawlauncher.ui.OpenClawSettingsContent

@Composable
fun OpenClawPreferences(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val runtime = remember(context) { OpenClawRuntime.getInstance(context) }
    val prefs2 = preferenceManager2()
    val disabledIdsAdapter = prefs2.disabledQuickAccessUtilityIds.getAdapter()
    val disabledIds = disabledIdsAdapter.state.value
    val installedUtilities = remember(context) {
        val installedPackages = NativeUtilityPlatformBridge.getInstalledUtilityPackages(context)
        NativeUtilityRegistry.filterQuickAccessUtilities(installedPackages)
    }

    PreferenceLayout(
        label = stringResource(id = R.string.openclaw_label),
        backArrowVisible = !LocalIsExpandedScreen.current,
        scrollState = null,
        bottomBar = {},
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 280.dp)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 8.dp),
        ) {
            PreferenceGroup(
                heading = stringResource(id = R.string.openclaw_quick_utilities_heading),
                description = stringResource(id = R.string.openclaw_quick_utilities_description),
            ) {
                if (installedUtilities.isEmpty()) {
                    PreferenceTemplate(
                        title = { Text(text = stringResource(id = R.string.openclaw_quick_utilities_empty_title)) },
                        description = {
                            Text(text = stringResource(id = R.string.openclaw_quick_utilities_empty_description))
                        },
                    )
                } else {
                    installedUtilities.forEach { utility ->
                        val isShown = utility.id !in disabledIds
                        SwitchPreference(
                            checked = isShown,
                            onCheckedChange = { show ->
                                val updated = if (show) {
                                    disabledIds - utility.id
                                } else {
                                    disabledIds + utility.id
                                }
                                disabledIdsAdapter.onChange(updated)
                            },
                            label = utility.displayName,
                            description = stringResource(
                                id = R.string.openclaw_quick_utilities_chip_description,
                                utility.quickAccessLabel,
                            ),
                        )
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            OpenClawSettingsContent(runtime = runtime)
        }
    }
}
