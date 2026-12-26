package app.lawnchair.ui.preferences.destinations

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.components.layout.PreferenceScaffold
import app.lawnchair.utility.NativeUtilityPlatformBridge
import app.lawnchair.utility.NativeUtilityRegistry
import com.android.launcher3.R
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import com.zeitlinfamily.openclawlauncher.ui.ChatShortcut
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

    PreferenceScaffold(
        label = stringResource(id = R.string.openclaw_label),
        backArrowVisible = !LocalIsExpandedScreen.current,
        // Use Lawnchair's compact, pinned title even on phones.
        isExpandedScreen = true,
        bottomBar = {},
        modifier = modifier,
    ) { padding ->
        Box(Modifier.padding(padding).consumeWindowInsets(padding)) {
            OpenClawSettingsContent(
                runtime = runtime,
                shortcuts = installedUtilities.map { utility ->
                    ChatShortcut(utility.displayName, utility.id !in disabledIds) { show ->
                        val current = disabledIdsAdapter.state.value
                        disabledIdsAdapter.onChange(if (show) current - utility.id else current + utility.id)
                    }
                },
            )
        }
    }
}
