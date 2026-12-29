package app.lawnchair.storage

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.text.format.Formatter
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.lawnchair.ui.preferences.PreferenceActivity
import app.lawnchair.ui.preferences.navigation.Smartspace
import coil.imageLoader
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors
import com.zeitlinfamily.openclawlauncher.ui.theme.OpenClawLauncherTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal object StoragePressure {
    private val warning = MutableStateFlow(false)
    val low = warning.asStateFlow()

    suspend fun refresh(context: Context): Long = withContext(Dispatchers.IO) {
        val volume = context.dataDir
        val available = volume.usableSpace
        val total = volume.totalSpace
        warning.value = lowStorage(available, total)
        if (total > 0) available else -1L
    }
}

internal class StoragePanel {
    private var attached = false
    private var visible by mutableStateOf(false)

    fun close() {
        visible = false
    }

    fun show(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (!attached) {
            val host = ComposeView(activity).apply {
                setContent {
                    if (visible) {
                        OpenClawLauncherTheme {
                            StorageSheet(activity, ::close)
                        }
                    }
                }
            }
            activity.addContentView(host, ViewGroup.LayoutParams(0, 0))
            attached = true
        }
        visible = true
    }
}

private fun Activity.openSettings(target: Intent, fallbackHint: String) {
    fun open(intent: Intent) = try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    if (!open(target)) {
        val message = if (open(Intent(Settings.ACTION_SETTINGS))) fallbackHint else "Settings unavailable"
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StorageSheet(activity: Activity, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = activity.applicationContext
    val cleanup = remember(context) {
        StorageCleanup(
            cacheDir = context.cacheDir,
            installed = OpenClawRuntime.getInstance(context).appVersionCode.toLong(),
            imageBytes = { context.imageLoader.diskCache?.size ?: 0L },
            clearImages = { context.imageLoader.diskCache?.clear() },
        )
    }
    var free by remember { mutableStateOf<Long?>(null) }
    var estimate by remember { mutableStateOf<CleanupResult?>(null) }
    var clearing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<CleanupResult?>(null) }
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    suspend fun refresh() {
        free = StoragePressure.refresh(context)
        estimate = withContext(Dispatchers.IO) { cleanup.inspect() }
    }
    LaunchedEffect(cleanup) { refresh() }
    val bytes = estimate?.bytes ?: 0L
    val message = when {
        clearing -> "Clearing…"
        estimate == null -> "Checking temporary files…"
        result?.failed == true || estimate?.failed == true -> "Some files were unavailable"
        bytes > 0 -> "${size(bytes)} · Cached images and old installers"
        result != null -> "Cleared ${size(result!!.bytes)}"
        else -> "Nothing to clear"
    }

    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = LauncherColors.SolidObsidian,
        properties = ModalBottomSheetProperties(isAppearanceLightStatusBars = false, isAppearanceLightNavigationBars = false),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Storage", style = MaterialTheme.typography.headlineSmall, color = LauncherColors.TextPrimary)
            Text(
                free?.let { if (it >= 0) "${size(it)} free on this phone" else "Free space unavailable" } ?: "Checking storage…",
                color = LauncherColors.TextSecondary,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            StorageAction(
                Icons.Rounded.CleaningServices,
                "Clear temporary files",
                message,
                enabled = bytes > 0 && !clearing,
                modifier = Modifier.background(LauncherColors.SurfaceElevated, RoundedCornerShape(18.dp)),
            ) {
                if (!clearing) {
                    clearing = true
                    scope.launch {
                        result = withContext(Dispatchers.IO) { cleanup.clear() }
                        refresh()
                        clearing = false
                    }
                }
            }
            if (Build.MANUFACTURER.equals("samsung", ignoreCase = true)) {
                StorageAction(Icons.Rounded.Tune, "Optimize device", "Open Samsung Device Care") {
                    close()
                    val care = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage("com.samsung.android.lool")
                    activity.openSettings(care, "Select Device care in Settings")
                }
            }
            StorageAction(Icons.Rounded.Storage, "Manage storage", "Review apps and files in Settings") {
                close()
                activity.openSettings(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS), "Select Storage in Settings")
            }
            StorageAction(Icons.Rounded.Settings, "Customize", "At a Glance") {
                close()
                activity.startActivity(PreferenceActivity.createIntent(activity, Smartspace))
            }
        }
    }
}

@Composable
private fun StorageAction(
    icon: ImageVector,
    title: String,
    detail: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val accent = if (enabled) LauncherColors.OpenClawCyan else LauncherColors.TextSecondary
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null, tint = accent)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (enabled) LauncherColors.TextPrimary else accent)
            Text(
                detail,
                style = MaterialTheme.typography.bodyMedium,
                color = LauncherColors.TextSecondary,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (enabled) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = LauncherColors.TextSecondary)
    }
}
