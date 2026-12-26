package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors

data class ChatShortcut(val label: String, val visible: Boolean, val onChange: (Boolean) -> Unit)

@Composable
internal fun ChatShortcutsCard(shortcuts: List<ChatShortcut>) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = LauncherColors.Surface,
        border = BorderStroke(0.75.dp, LauncherColors.BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(vertical = 12.dp)) {
            Text(
                "Chat shortcuts",
                modifier = Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.titleMedium,
                color = LauncherColors.TextPrimary
            )
            Text(
                if (shortcuts.isEmpty()) "Install a supported app such as Tailscale or Termux to add a shortcut."
                else "Choose which apps appear above your chats on this phone.",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = LauncherColors.TextSecondary
            )
            shortcuts.forEach { shortcut ->
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .heightIn(min = 48.dp).toggleable(shortcut.visible, role = Role.Switch, onValueChange = shortcut.onChange)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        shortcut.label,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                        color = LauncherColors.TextPrimary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Switch(
                        checked = shortcut.visible,
                        onCheckedChange = null,
                        colors = SwitchDefaults.colors(checkedTrackColor = LauncherColors.OpenClawCyan)
                    )
                }
            }
        }
    }
}
