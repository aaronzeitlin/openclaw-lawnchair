package com.zeitlinfamily.openclawlauncher.work

import android.content.Context
import android.util.AtomicFile
import com.zeitlinfamily.openclawlauncher.data.openclaw.*
import com.zeitlinfamily.openclawlauncher.ui.visibleInActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

internal class FollowStore(private val file: File) {
    fun read(): List<Follow> {
        if (!file.exists() && !File(file.path + ".bak").exists()) return emptyList()
        return Json.decodeFromString(AtomicFile(file).readFully().decodeToString())
    }

    fun save(items: List<Follow>) {
        val bytes = Json.encodeToString(items).encodeToByteArray()
        val target = AtomicFile(file)
        val stream = target.startWrite()
        try {
            stream.write(bytes)
            target.finishWrite(stream)
        } catch (e: Exception) {
            target.failWrite(stream)
            throw e
        }
    }
}

// An approval without a source ID remains in Activity. A session key can be reused.
internal fun ExecApprovalRequest.belongsTo(source: OpenClawSession?): Boolean =
    source != null && sessionId.isNotBlank() && sessionId == source.sessionId &&
        sessionKey == source.key && (agentId.isEmpty() || agentId == source.agentId)

internal data class BoardState(
    val ready: Boolean = false,
    val items: List<WorkItem> = emptyList(),
    val error: String? = null
)

internal class WorkBoard(
    private val context: Context,
    private val client: OpenClawGatewayClient,
    private val scope: CoroutineScope,
    private val installed: Int,
    private val gateway: () -> String,
    private val banner: (String) -> Unit
) {
    private val alerts = WorkAlerts(context)
    private val state = MutableStateFlow(BoardState())
    val board = state.asStateFlow()
    private val refreshes = MutableStateFlow(0)
    private val follows = MutableStateFlow<List<Follow>>(emptyList())
    private var store: FollowStore? = null
    private var generation = 0
    private val diskLock = Mutex()
    private var saving = false
    private var demo = false

    fun current(item: WorkItem): Boolean {
        val session = item.session ?: return false
        return state.value.ready && item in state.value.items && connectionReady() &&
            client.sessions.value.any { it.key == session.key && it.agentId == session.agentId && it.sessionId == session.sessionId }
    }

    private var feed: GatewayConnectionState? = null
    private fun connectionReady() = feed == client.connectionState.value && feed?.status == GatewayConnectionStatus.CONNECTED

    fun reset() {
        generation++
        feed = null
        if (!demo) follows.value.forEach { alerts.cancel(it.id) }
        follows.value = emptyList()
        state.value = BoardState()
        store = null
    }

    fun refresh() { refreshes.update { it + 1 } }

    fun start(approvals: StateFlow<List<ExecApprovalRequest>>) {
        scope.launch {
            client.connectionState.collectLatest { connection ->
                val epoch = ++generation
                feed = connection
                store = null
                demo = connection.isDemoMode
                if (connection.status != GatewayConnectionStatus.CONNECTED || connection.syncingSessions) {
                    state.value = if (connection.requiresSignIn || client.sessions.value.isEmpty()) BoardState()
                        else state.value.copy(ready = false, error = "Offline · Last known status")
                    return@collectLatest
                }
                state.value = BoardState()
                if (!demo) {
                    while (true) {
                        val attempt = refreshes.value
                        val viewer = client.profileForWork()
                        if (viewer != null) {
                            val disk = FollowStore(File(context.noBackupFilesDir, "work-" + fingerprint(gateway(), viewer)))
                            val loaded = try {
                                diskLock.withLock { withContext(Dispatchers.IO) { disk.read() } }
                            } catch (e: Exception) {
                                currentCoroutineContext().ensureActive()
                                null
                            }
                            if (generation != epoch) return@collectLatest
                            if (loaded != null) {
                                follows.value.filter { it !in loaded }.forEach { alerts.cancel(it.id) }
                                follows.value = loaded
                                store = disk
                                break
                            }
                        }
                        state.value = BoardState(error = "Couldn’t load followed requests · Refresh to retry")
                        refreshes.first { it != attempt }
                    }
                } else follows.value = emptyList()
                state.value = BoardState(ready = true)
                val live = client.streamingBySession.map { it.keys }.distinctUntilChanged()
                combine(follows, client.sessions, approvals, live, refreshes) { marks, sessions, pending, keys, _ ->
                    Inputs(marks, sessions, pending, keys)
                }.collectLatest snapshot@ { (marks, sessions, pending, keys) ->
                    if (generation != epoch || !connectionReady()) return@snapshot
                    if (marks.isEmpty()) {
                        state.value = BoardState(ready = !saving)
                        return@snapshot
                    }
                    val sources = sessions.filter { it.visibleInActivity && it.sessionId.isNotBlank() }.associateBy { it.sourceId() }
                    state.value = state.value.copy(items = state.value.items.mapNotNull {
                        if (it.follow !in marks) return@mapNotNull null
                        if (it.follow.source in sources) it else projectWork(it.follow, null, null, false, false, installed)
                    })
                    delay(180)
                    val reads = buildMap {
                        for (batch in marks.map { it.source }.distinct().chunked(3)) {
                            coroutineScope {
                                batch.map { source -> async { source to sources[source]?.let { client.readWork(it, demo) } } }
                                    .awaitAll().forEach { (id, read) -> put(id, read) }
                            }
                        }
                    }
                    if (generation != epoch || client.connectionState.value != connection || marks != follows.value) return@snapshot
                    val items = marks.map { mark ->
                        val source = sources[mark.source]
                        val decision = pending.firstOrNull { it.belongsTo(source) }
                        projectWork(mark, source, reads[mark.source], source?.key in keys,
                            decision != null, installed, decision?.id)
                    }.sortedWith(compareBy<WorkItem> { it.phase.ordinal }.thenByDescending { it.follow.created })
                    state.value = BoardState(!saving, items)
                    if (!demo && !saving) {
                        val updated = items.mapNotNull { item ->
                            val key = item.alertKey() ?: return@mapNotNull null
                            if (alerts.show(item.follow.id)) item.follow.copy(notified = key) else null
                        }.associateBy { it.id }
                        if (updated.isNotEmpty()) save(marks.map { updated[it.id] ?: it })
                    }
                    // Refresh only while visible, for an explicitly followed running job.
                    // A paused launcher reconciles on resume without starting a service.
                    if (!demo && items.any { it.receipts.any { job -> job.status == "running" } }) {
                        delay(30000)
                        if (com.zeitlinfamily.openclawlauncher.data.SocketRetry.launcherVisible) refresh()
                    }
                }
            }
        }
    }

    private data class Inputs(
        val marks: List<Follow>, val sessions: List<OpenClawSession>,
        val approvals: List<ExecApprovalRequest>, val live: Set<String>
    )

    fun follow(session: OpenClawSession, request: String? = null, parentId: String? = null) {
        if (session.sessionId.isBlank() || !session.visibleInActivity ||
            client.sessions.value.none { it.key == session.key && it.sessionId == session.sessionId && it.agentId == session.agentId }
        ) return
        val mark = Follow(session.sourceId(), request, System.currentTimeMillis(),
            parentId = parentId?.takeIf { id -> follows.value.any { it.id == id } })
        if (follows.value.any { it.source == mark.source && it.request == request }) return
        if (follows.value.size >= 20) return banner("Stop following a request before adding another")
        save(follows.value + mark)
    }

    fun setAlerts(item: WorkItem, enabled: Boolean, attentionOnly: Boolean = false) {
        val mark = item.follow
        if (enabled && !alerts.available()) return banner("Enable notifications in Android settings first")
        val option = mark.copy(alerts = enabled, attentionOnly = attentionOnly, notified = null)
        change(item, option.copy(notified = item.copy(follow = option).alertKey()))
    }

    fun change(item: WorkItem, replacement: Follow?) {
        if (item !in board.value.items || item.follow !in follows.value) return
        if (replacement != null && replacement.id != item.follow.id) return
        if (replacement != null && !current(item)) return
        save(follows.value.mapNotNull { if (it == item.follow) replacement else it }) {
            if (replacement == null || !replacement.alerts || replacement.acknowledged == item.resultId) alerts.cancel(item.follow.id)
        }
    }

    private fun save(next: List<Follow>, onSaved: () -> Unit = {}) {
        if (!state.value.ready || saving || !connectionReady()) return banner("Wait for the current update and try again")
        val disk = store
        val epoch = generation
        if (demo) { follows.value = next; return }
        if (disk == null) return
        saving = true
        state.value = state.value.copy(ready = false)
        scope.launch {
            try {
                diskLock.withLock { withContext(Dispatchers.IO) { disk.save(next) } }
                onSaved()
                if (generation == epoch) follows.value = next
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                if (generation == epoch) banner("Couldn’t save that change")
            } finally {
                saving = false
                if (generation == epoch) state.value = state.value.copy(ready = true)
            }
        }
    }
}
