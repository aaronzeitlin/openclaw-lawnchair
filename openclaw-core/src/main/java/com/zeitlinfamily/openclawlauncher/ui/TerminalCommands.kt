package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontFamily
import com.termux.terminal.TerminalSession
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors

private val hosts = listOf("idea", "server", "think", "pi").map { "ssh nacho-$it" }
private val localCommands = hosts + "sudo -v"
private val remoteCommands = listOf("sudo -v", "tmux attach -t desk") + hosts

internal fun terminalCommands(remote: Boolean) = if (remote) remoteCommands else localCommands

// A resize or cursor blink can publish another frame before the PTY echoes the
// shortcut. Re-arm only after seeing actual text replace the empty prompt.
internal class TerminalCommandLatch {
    var pending by mutableStateOf(false)
        private set

    fun insertOnce(): Boolean {
        if (pending) return false
        pending = true
        return true
    }

    fun observe(line: String) {
        if (line.isNotBlank() && !emptyShellPrompt(line)) pending = false
    }
}

@Composable
internal fun TerminalCommands(
    visible: Boolean,
    session: TerminalSession,
    remote: Boolean,
    output: State<Int>,
    canType: () -> Boolean,
    onInsert: () -> Unit
) {
    // Observe output here, so a busy PTY does not recompose the entire terminal.
    val latch = remember(session) { TerminalCommandLatch() }
    if (!visible && !latch.pending) return
    val revision = output.value
    if (latch.pending) {
        val line = session.emulator?.cursorLine().orEmpty()
        SideEffect { latch.observe(line) }
        return
    }
    if (!session.readyForInsertion()) return

    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        terminalCommands(remote).forEach { command ->
            Text(
                text = command,
                color = LauncherColors.OpenClawCyan,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                maxLines = 1,
                modifier = Modifier
                    .clickable(role = Role.Button, onClickLabel = "Insert without Enter") {
                        // A network echo can lag behind a second tap. Never queue two inserts or
                        // forward the text to a replacement session via a global input handler.
                        if (revision == output.value && canType() &&
                            session.readyForInsertion() && canInsertTerminalLine(command) && latch.insertOnce()
                        ) {
                            onInsert()
                            val bytes = command.toByteArray(Charsets.UTF_8)
                            session.write(bytes, 0, bytes.size)
                        }
                    }
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 12.dp, vertical = 12.dp)
            )
        }
    }
}
