package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.update.UpdateState
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime

internal fun ghostBuild(code: Int) = if (code in 1600020000..1600029999) code - 1600020000 else code

internal data class UpdateLabel(val title: String, val action: String?, val notes: String = "")

internal fun UpdateState.label(): UpdateLabel = when (this) {
    UpdateState.Idle -> UpdateLabel("Launcher updates", "Check now")
    UpdateState.Checking -> UpdateLabel("Checking for updates…", null)
    is UpdateState.UpToDate -> UpdateLabel("Up to date", "Check again")
    is UpdateState.Available -> UpdateLabel("Build ${ghostBuild(manifest.versionCode)} available", "Install", manifest.notes)
    is UpdateState.ReadyToInstall -> UpdateLabel("Ready to install", "Install", manifest.notes)
    is UpdateState.Downloading -> UpdateLabel("Downloading $progressPct%", null)
    is UpdateState.Error -> UpdateLabel("Update failed", "Retry", message)
}

@Composable
fun GhostUpdateCard(
    runtime: OpenClawRuntime,
    modifier: Modifier = Modifier,
    hideVersion: Boolean = false,
    onCheck: (() -> Unit)? = null,
    onInstall: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val state by runtime.updateState.collectAsState()
    LaunchedEffect(runtime) { runtime.refreshUpdateCard() }
    val label = state.label()
    val colors = MaterialTheme.colorScheme
    val installing = state is UpdateState.Available || state is UpdateState.ReadyToInstall
    val error = state is UpdateState.Error
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = if (error) colors.errorContainer else colors.primaryContainer
    ) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Column(Modifier.align(Alignment.CenterVertically).padding(end = 8.dp)) {
                    Text(label.title, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium)
                    if (!hideVersion) Text("Installed build ${ghostBuild(runtime.appVersionCode)}", style = MaterialTheme.typography.bodyMedium)
                }
                label.action?.let { action ->
                    Button(onClick = {
                        when (val current = state) {
                            is UpdateState.Available -> onInstall?.invoke() ?: runtime.downloadAndInstallUpdate(context, current.manifest)
                            is UpdateState.ReadyToInstall -> onInstall?.invoke() ?: runtime.installDownloadedUpdate(context, current.apkFile)
                            UpdateState.Checking, is UpdateState.Downloading -> Unit
                            else -> onCheck?.invoke() ?: runtime.checkForUpdates()
                        }
                    }) { Text(action) }
                }
            }
            if (state is UpdateState.Downloading || state == UpdateState.Checking) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (label.notes.isNotBlank()) {
                if (installing) Text("What’s new", style = MaterialTheme.typography.labelLarge)
                Text(label.notes.trim(), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
