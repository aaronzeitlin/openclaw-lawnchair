package app.lawnchair.ui.preferences.destinations

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.lawnchair.LawnchairApp
import app.lawnchair.preferences.preferenceManager
import app.lawnchair.ui.preferences.components.NavigationActionPreference
import app.lawnchair.ui.preferences.components.controls.PreferenceCategory
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.navigation.About
import app.lawnchair.ui.preferences.navigation.AppDrawer
import app.lawnchair.ui.preferences.navigation.BackupAndRestore
import app.lawnchair.ui.preferences.navigation.Dock
import app.lawnchair.ui.preferences.navigation.Folders
import app.lawnchair.ui.preferences.navigation.General
import app.lawnchair.ui.preferences.navigation.Gestures
import app.lawnchair.ui.preferences.navigation.HomeScreen
import app.lawnchair.ui.preferences.navigation.HomeScreenGrid
import app.lawnchair.ui.preferences.navigation.OpenClaw
import app.lawnchair.ui.preferences.navigation.PreferenceRootRoute
import app.lawnchair.ui.preferences.navigation.Quickstep
import app.lawnchair.ui.preferences.navigation.Search
import app.lawnchair.ui.preferences.navigation.Smartspace
import com.android.launcher3.BuildConfig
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
internal fun GhostSettingsGroups(
    onNavigate: (PreferenceRootRoute) -> Unit,
    currentRoute: PreferenceRootRoute,
    deckLayout: Boolean,
) {
    @Composable
    fun Entry(route: PreferenceRootRoute, icon: Int, label: String, detail: String? = null) {
        PreferenceCategory(
            label = label,
            description = detail,
            iconResource = icon,
            onNavigate = { onNavigate(route) },
            isSelected = currentRoute == route,
        )
    }

    PreferenceGroup {
        Entry(OpenClaw, R.drawable.ic_smartspace_preferences, "Connections", "OpenClaw, Home Assistant and SSH")
    }
    PreferenceGroup(heading = "Customize") {
        Entry(HomeScreen, R.drawable.ic_home_screen, "Home screen", "Grid, At a Glance, dock and folders")
        Entry(General, R.drawable.ic_general, "Appearance", "Icons, colors and notification dots")
        if (deckLayout) {
            Entry(Search(), R.drawable.ic_search, "Search", "Search bar and suggestions")
        } else {
            Entry(AppDrawer, R.drawable.ic_apps, "App drawer & search", "Hidden apps, suggestions and layout")
        }
        Entry(Gestures, R.drawable.ic_gestures, "Gestures", "Swipes, double-tap and Home")
        if (LawnchairApp.isRecentsEnabled || BuildConfig.DEBUG) {
            Entry(Quickstep, R.drawable.ic_quickstep, stringResource(R.string.quickstep_label))
        }
    }
    PreferenceGroup(heading = "Launcher") {
        Entry(BackupAndRestore, R.drawable.backup_restore, stringResource(R.string.backup_and_restore_label))
        Entry(About, R.drawable.ic_about, "About Ghost Launcher")
    }
}

@Composable
internal fun GhostHomeLinks(columns: Int, rows: Int) {
    PreferenceGroup {
        NavigationActionPreference(
            label = stringResource(R.string.home_screen_grid),
            destination = HomeScreenGrid,
            subtitle = stringResource(R.string.x_by_y, columns, rows),
        )
        NavigationActionPreference(
            label = stringResource(R.string.smartspace_widget),
            destination = Smartspace,
            subtitle = "Weather, clock and Home updates",
        )
        NavigationActionPreference(
            label = stringResource(R.string.dock_label),
            destination = Dock,
            subtitle = "Icons and search bar",
        )
        NavigationActionPreference(
            label = stringResource(R.string.folders_label),
            destination = Folders,
            subtitle = "Shape, layout and labels",
        )
    }
}
