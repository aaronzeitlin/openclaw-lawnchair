package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.termux.terminal.TerminalSession
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeSummary
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession
import com.zeitlinfamily.openclawlauncher.data.openclaw.isDashboardChat
import com.zeitlinfamily.openclawlauncher.data.openclaw.isWorker
import com.zeitlinfamily.openclawlauncher.data.tmux.TerminalConnectionStatus
import com.zeitlinfamily.openclawlauncher.runtime.ChatTarget
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawDeckTab
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

/** Scoped to a launcher Activity. No clipboard, saved-state bundle or intent extras. */
class DeckHandoff(
    private val runtime: OpenClawRuntime,
    private val open: (OpenClawDeckTab) -> Unit
) {
    internal class Transfer(
        val origin: OpenClawDeckTab,
        val text: String,
        val agent: String,
        val sessionKey: String?,
        val sessionId: String?,
        val identity: Int,
        val homeAccount: Int,
        val terminal: TerminalSession?,
        val startingLocalShell: Boolean
    )

    internal var pending by mutableStateOf<Transfer?>(null)
        private set

    internal fun ask(origin: OpenClawDeckTab, text: String) {
        val agent = runtime.config.value.defaultAgentId
        if (runtime.agents.value.none { it.id == agent && !it.isWorker } ||
            runtime.openClawConnection.value.requiresSignIn
        ) {
            runtime.showBanner("Open your personal OpenClaw chat first")
            return
        }
        runtime.restoreDraft(agent)
        begin(origin, text, null)
        open(OpenClawDeckTab.OPENCLAW)
    }

    private fun activeShell(): TerminalSession? {
        if (!runtime.showSshTerminal.value) {
            return if (runtime.localTerminalRunning.value) runtime.localTerminalSession?.value else null
        }
        val ssh = runtime.sshTerminal ?: return null
        return if (ssh.connectionState.value.status == TerminalConnectionStatus.CONNECTED) ssh.terminalSession.value else null
    }

    internal fun review(text: String) {
        val shell = activeShell()
        if (shell == null) {
            runtime.showBanner("Open a shell in Terminal first")
            return
        }
        begin(OpenClawDeckTab.OPENCLAW, text, shell)
        open(OpenClawDeckTab.TMUX)
    }

    // The reviewed destination owns the excerpt, even if the user edited it to begin with @ or /ha.
    internal fun send(item: Transfer, draft: String, complete: (Boolean) -> Unit) {
        if (!current(item) || item.terminal != null || runtime.agents.value.none { it.id == item.agent && !it.isWorker }) {
            return complete(false)
        }
        runtime.sendToChat(ChatTarget(item.agent, item.sessionKey, draft), complete)
    }

    internal fun moveDraft(item: Transfer, draft: String, target: OpenClawSession?) {
        if (!current(item) || item.terminal != null) return
        if (target == null) {
            runtime.restoreDraft(item.agent)
        } else {
            if (target.sessionId.isBlank() || target.agentId != item.agent || (!target.isDashboardChat && !runtime.config.value.demoMode) ||
                runtime.sessions.value.none { it.key == target.key && it.sessionId == target.sessionId }
            ) return
            runtime.selectSession(target)
        }
        begin(item.origin, draft, null)
    }

    private fun begin(origin: OpenClawDeckTab, text: String, shell: TerminalSession?) {
        val key = runtime.activeSessionKey.value
        val sessionId = runtime.sessions.value.firstOrNull { it.key == key }?.sessionId
        if (key != null && sessionId.isNullOrBlank()) {
            runtime.showBanner("Reopen this conversation first")
            return
        }
        pending = Transfer(
            origin, text, runtime.selectedAgentId.value, key, sessionId,
            runtime.chatIdentity.value, runtime.homeAssistant.accountGeneration.value, shell,
            shell != null && !runtime.showSshTerminal.value && shell.emulator == null
        )
    }

    internal fun current(transfer: Transfer): Boolean =
        transfer === pending && transfer.identity == runtime.chatIdentity.value &&
            transfer.homeAccount == runtime.homeAssistant.accountGeneration.value &&
            transfer.agent == runtime.selectedAgentId.value && transfer.sessionKey == runtime.activeSessionKey.value &&
            (transfer.sessionKey == null || runtime.sessions.value.any {
                it.key == transfer.sessionKey && it.sessionId == transfer.sessionId && it.agentId == transfer.agent
            }) &&
            (transfer.terminal == null || transfer.terminal === activeShell())

    internal fun back(): Boolean {
        val item = pending ?: return false
        clear()
        open(item.origin)
        return true
    }

    fun onHidden(chat: Boolean) {
        val target = pending ?: return
        if (chat == (target.terminal == null)) clear()
    }

    fun clear() {
        pending = null
    }
}

internal fun HomeSummary.alertDraft(online: Boolean, time: String): String {
    val details = buildList {
        fun names(list: List<com.zeitlinfamily.openclawlauncher.data.homeassistant.HaEntity>) =
            list.joinToString(limit = 6) { it.friendlyName.replace('\n', ' ').take(70) }
        if (openDoors.isNotEmpty()) add("Open doors: ${names(openDoors)}")
        if (unlockedLocks.isNotEmpty()) add("Unlocked: ${names(unlockedLocks)}")
        if (lowBatteries.isNotEmpty()) add("Low batteries: ${names(lowBatteries)}")
    }
    val source = if (online) "Home Assistant at $time" else "Last known Home Assistant state · $time"
    return "What should I check first? Verify the current state before advising.\n$source\n" + details.joinToString("\n")
}

internal fun shortTime(time: Long?): String = time?.let {
    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it))
} ?: "time unknown"

@Composable
internal fun prolongedOutage(online: Boolean): Boolean {
    var visible by remember(online) { mutableStateOf(false) }
    LaunchedEffect(online) {
        if (!online) {
            delay(5000)
            visible = true
        }
    }
    return visible
}

// Offer a review only for complete fenced shell snippets. Arbitrary prose and
// other code languages should never become shell input through a rendering error.
internal fun shellSnippets(text: String): List<String> = buildList {
    var inside = false
    var shell = false
    val lines = mutableListOf<String>()
    for (line in text.lineSequence()) {
        val marker = line.trim()
        if (!inside && marker.startsWith("```")) {
            inside = true
            shell = marker.drop(3).trim().lowercase() in setOf("", "shell", "sh", "bash", "zsh", "console")
        } else if (inside && marker == "```") {
            if (shell && lines.isNotEmpty()) {
                val block = lines.joinToString("\n")
                if (block.isNotBlank() && block.length <= 4096) add(block)
            }
            lines.clear()
            inside = false
        } else if (inside && shell) {
            lines.add(line)
        }
    }
}
