package com.zeitlinfamily.openclawlauncher.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors

// The user chooses an installed app. No conversation, attachments, or clipboard data.
@Composable
internal fun ShareDraftButton(text: String, feedback: (String) -> Unit) {
    val context = LocalContext.current
    IconButton(onClick = {
        if (text.length > 32768) {
            feedback("Shorten the draft before sharing")
            return@IconButton
        }
        val draft = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        try {
            context.startActivity(Intent.createChooser(draft, "Share draft"))
        } catch (_: ActivityNotFoundException) {
            feedback("No app can share this draft")
        } catch (_: SecurityException) {
            feedback("Sharing is unavailable")
        }
    }) {
        Icon(Icons.Rounded.Share, "Share draft with another app", tint = LauncherColors.TextSecondary)
    }
}
