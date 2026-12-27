package com.zeitlinfamily.openclawlauncher.ui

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
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri

@Composable
fun GhostAboutContent(
    version: String?,
    updates: @Composable () -> Unit,
    group: @Composable (String, @Composable () -> Unit) -> Unit,
    action: @Composable (String, String?, () -> Unit) -> Unit,
    licenses: @Composable () -> Unit,
    contributors: @Composable () -> Unit
) {
    val context = LocalContext.current
    var credits by rememberSaveable { mutableStateOf(false) }
    fun visit(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, url.toUri())
        if (intent.resolveActivity(context.packageManager) != null) context.startActivity(intent)
    }

    Text(
        "OpenClaw, Home Assistant and a terminal, within reach from Home.",
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodyLarge
    )
    updates()
    group("Ghost Launcher") {
        action("Source code", version) { visit("https://github.com/aaronzeitlin/openclaw-lawnchair") }
        licenses()
    }
    group("Built on Lawnchair") {
        action(if (credits) "Hide contributors" else "Lawnchair contributors", null) { credits = !credits }
        if (credits) contributors()
        action("Lawnchair privacy policy", null) { visit("https://lawnchair.app/privacy_policy") }
    }
}
