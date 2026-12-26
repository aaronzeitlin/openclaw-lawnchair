package com.zeitlinfamily.openclawlauncher.ui

import android.content.ClipData
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun ConversationMenu(
    unread: Int,
    activityColor: Color,
    canChat: Boolean,
    agents: () -> Unit,
    activity: () -> Unit,
    newChat: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Box {
                Icon(Icons.Rounded.MoreHoriz, "Chat actions", tint = LauncherColors.TextSecondary)
                if (unread > 0) {
                    Box(Modifier.align(Alignment.TopEnd).size(6.dp).background(activityColor, CircleShape))
                }
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = LauncherColors.SolidObsidian
        ) {
            DropdownMenuItem(
                text = { Text("Agents") },
                leadingIcon = { Icon(Icons.Rounded.Groups, null) },
                onClick = { expanded = false; agents() }
            )
            DropdownMenuItem(
                text = { Text(if (unread > 0) "Activity ($unread)" else "Activity") },
                leadingIcon = { Icon(Icons.Rounded.History, null, tint = activityColor) },
                onClick = { expanded = false; activity() }
            )
            DropdownMenuItem(
                text = { Text("New conversation") },
                leadingIcon = { Icon(Icons.Rounded.AddComment, null) },
                enabled = canChat,
                onClick = { expanded = false; newChat() }
            )
        }
    }
}

@Composable
internal fun AssistantMessage(text: String, streaming: Boolean, onReview: (String) -> Unit) {
    val blocks = remember(text) { chatBlocks(text) }
    SelectionContainer {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            for (block in blocks) {
                when (block) {
                    is ChatBlock.Prose -> {
                        val body = remember(block.text, streaming) { chatMarkdown(block.text, autoLink = !streaming) }
                        Text(body, style = MaterialTheme.typography.bodyLarge, color = LauncherColors.TextPrimary)
                    }
                    is ChatBlock.Code -> CodeBlock(block, streaming, onReview)
                }
            }
        }
    }
}

@Composable
private fun CodeBlock(block: ChatBlock.Code, streaming: Boolean, onReview: (String) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = LauncherColors.Surface,
        border = BorderStroke(1.dp, LauncherColors.BorderSubtle),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column {
            Text(
                block.text,
                modifier = Modifier.padding(12.dp),
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                color = LauncherColors.TextPrimary
            )
            if (!streaming && block.complete && block.text.isNotBlank()) {
                DisableSelection {
                    Row(
                        modifier = Modifier.fillMaxWidth().background(LauncherColors.SurfaceElevated).padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.weight(1f)) {
                            if (block.canReview) {
                                TextButton(onClick = { onReview(block.text) }) {
                                    Text("Review in Terminal", color = LauncherColors.OpenClawCyan)
                                }
                            } else {
                                val language = block.language.takeIf { it.matches(Regex("[a-z0-9+.#-]{1,20}")) } ?: "Code"
                                Text(language, modifier = Modifier.padding(start = 10.dp),
                                    style = MaterialTheme.typography.labelMedium, color = LauncherColors.TextSecondary)
                            }
                        }
                        CopyCode(block.text)
                    }
                }
            }
        }
    }
}

@Composable
private fun CopyCode(text: String) {
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var copied by remember(text) { mutableStateOf(false) }
    if (copied) {
        LaunchedEffect(text) {
            delay(1500)
            copied = false
        }
    }
    IconButton(onClick = {
        scope.launch {
            try {
                // Avoid handing an oversized message to the system clipboard service.
                require(text.length <= 128 * 1024)
                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Code", text)))
                copied = true
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Toast.makeText(context, "Couldn’t copy. Select a smaller section.", Toast.LENGTH_SHORT).show()
            }
        }
    }) {
        Icon(
            if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
            if (copied) "Copied" else "Copy code",
            modifier = Modifier.size(18.dp),
            tint = if (copied) LauncherColors.HomeEmerald else LauncherColors.TextSecondary
        )
    }
}
