package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.termux.terminal.TerminalSession
import com.zeitlinfamily.openclawlauncher.data.openclaw.SharedFile
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaFilterCategory
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeSummary
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAgent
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

internal fun voiceTarget(
    agent: String, identity: Int, agents: List<OpenClawAgent>,
    requiresSignIn: Boolean
): Pair<String, Int>? = if (!requiresSignIn && agent.isNotBlank() && agents.any { it.id == agent && !it.isWorker }) agent to identity else null

/** Scoped to a launcher Activity. No clipboard, saved-state bundle or intent extras. */
class DeckHandoff(
    internal val runtime: OpenClawRuntime,
    private val open: (OpenClawDeckTab) -> Unit,
    private val returnToBriefing: () -> Unit
) {
    internal class Transfer(
        val origin: OpenClawDeckTab?,
        val text: String,
        val agent: String,
        val sessionKey: String?,
        val sessionId: String?,
        val identity: Int,
        val homeAccount: Int,
        val terminal: TerminalSession?,
        val startingLocalShell: Boolean,
        val returnToSource: (() -> Unit)? = null,
        val file: SharedFile? = null,
        val track: Boolean = false,
        val parentId: String? = null
    )

    internal var pending by mutableStateOf<Transfer?>(null)
        private set

    private fun personalDestination() = voiceTarget(
        runtime.config.value.defaultAgentId, runtime.chatIdentity.value,
        runtime.agents.value, runtime.openClawConnection.value.requiresSignIn
    )

    // Start a disposable personal draft. A pending Telegram thread and an existing
    // unsent draft must both survive the round trip through Android speech input.
    fun dictate(recognize: ((String) -> Unit) -> Unit, home: () -> Unit, unavailable: (String) -> Unit) {
        val destination = personalDestination()
        if (destination == null) {
            unavailable("Open your personal OpenClaw chat first")
            return
        }
        recognize { result ->
            val text = result.trim()
            if (text.isNotEmpty() && (destination != personalDestination() || !ask(null, text, home))) {
                unavailable("Chat changed. Start dictation again.")
            }
        }
    }

    internal fun ask(origin: OpenClawDeckTab?, text: String, returnToSource: (() -> Unit)? = null): Boolean {
        val agent = personalDestination()?.first
        if (agent == null) {
            if (origin != null) runtime.showBanner("Open your personal OpenClaw chat first")
            return false
        }
        runtime.restoreDraft(agent)
        if (!begin(origin, text, null, returnToSource)) return false
        open(OpenClawDeckTab.OPENCLAW)
        return true
    }

    fun shareIdentity() = runtime.chatIdentity.value

    fun reviewShared(request: SharedRequest, identity: Int, onCancel: () -> Unit): Boolean {
        if (shareIdentity() != identity || pending != null || personalDestination()?.first != "owner") return false
        runtime.restoreDraft("owner")
        if (!begin(null, request.draft, null, onCancel, request.file, track = true)) return false
        open(OpenClawDeckTab.OPENCLAW)
        return true
    }

    internal fun reviewFollowUp(text: String, id: String): Boolean {
        if (pending != null || personalDestination()?.first != "owner") return false
        runtime.restoreDraft("owner")
        if (!begin(null, text, null, { openWork(id) }, track = true, parentId = id)) return false
        open(OpenClawDeckTab.OPENCLAW)
        return true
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
        if (!begin(OpenClawDeckTab.OPENCLAW, text, shell)) return
        open(OpenClawDeckTab.TMUX)
    }

    // The reviewed destination owns the excerpt, even if the user edited it to begin with @ or /ha.
    internal fun send(item: Transfer, draft: String, complete: (Boolean) -> Unit) {
        if (!current(item) || item.terminal != null || runtime.agents.value.none { it.id == item.agent && !it.isWorker }) {
            return complete(false)
        }
        runtime.sendToChat(ChatTarget(item.agent, item.sessionKey, draft, item.sessionId, item.file,
            item.track, item.parentId), complete)
    }

    internal fun moveDraft(item: Transfer, draft: String, target: OpenClawSession?) {
        if (!current(item) || item.terminal != null || item.file != null) return
        if (target == null) {
            runtime.restoreDraft(item.agent)
        } else {
            if (target.sessionId.isBlank() || target.agentId != item.agent || (!target.isDashboardChat && !runtime.config.value.demoMode) ||
                runtime.sessions.value.none { it.key == target.key && it.sessionId == target.sessionId }
            ) return
            runtime.selectSession(target)
        }
        begin(item.origin, draft, null, item.returnToSource, track = item.track, parentId = item.parentId)
    }

    private fun begin(origin: OpenClawDeckTab?, text: String, shell: TerminalSession?, returnToSource: (() -> Unit)? = null, file: SharedFile? = null,
        track: Boolean = false, parentId: String? = null): Boolean {
        val key = runtime.activeSessionKey.value
        val sessionId = runtime.sessions.value.firstOrNull { it.key == key }?.sessionId
        if (key != null && sessionId.isNullOrBlank()) {
            runtime.showBanner("Reopen this conversation first")
            return false
        }
        pending = Transfer(
            origin, text, runtime.selectedAgentId.value, key, sessionId,
            runtime.chatIdentity.value, runtime.homeAssistant.accountGeneration.value, shell,
            shell != null && !runtime.showSshTerminal.value && shell.emulator == null, returnToSource, file, track, parentId
        )
        return true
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
        when {
            item.returnToSource != null -> item.returnToSource.invoke()
            item.origin != null -> open(item.origin)
            else -> returnToBriefing()
        }
        return true
    }

    // An explicit card tap starts at the top, even when the last visit
    // left that same filter scrolled down. Ordinary swipes retain position.
    internal var homeVisit by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    fun openHomeCard(filter: HaFilterCategory) {
        runtime.setHaFilter(filter)
        homeVisit++
        open(OpenClawDeckTab.HOME_ASSISTANT)
    }

    internal var activityRequested by mutableStateOf(false)
        private set

    internal var activityFilter = ActivityFilter.ALL
        private set

    internal var workId by mutableStateOf<String?>(null)

    fun openWork(id: String) {
        workId = id
        showActivity(ActivityFilter.ALL)
    }

    fun openActivity() {
        workId = null
        showActivity(ActivityFilter.ALL)
    }

    internal fun showActivity(filter: ActivityFilter) {
        activityFilter = filter
        activityRequested = true
        open(OpenClawDeckTab.OPENCLAW)
    }

    internal fun consumeActivityRequest() {
        activityRequested = false
    }

    internal var deskRequested by mutableStateOf(false)
        private set

    fun openDesk() {
        deskRequested = true
        open(OpenClawDeckTab.TMUX)
    }

    internal fun consumeDeskRequest() {
        deskRequested = false
    }

    fun onHidden(chat: Boolean) {
        if (chat) consumeActivityRequest() else consumeDeskRequest()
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
    // The first line doubles as a useful topic on clients without a shared chat title.
    val prefix = if (online) "" else "Last known · "
    return prefix + details.joinToString("\n") + "\n$source\nWhat should I check first? Verify the current state before advising."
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
