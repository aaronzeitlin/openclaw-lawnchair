package com.zeitlinfamily.openclawlauncher.data.openclaw

import com.zeitlinfamily.openclawlauncher.data.SocketRetry
import com.zeitlinfamily.openclawlauncher.smartspace.HomeGlance
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext

/**
 * Native OpenClaw Gateway WebSocket RPC client (protocol v3/v4).
 *
 * Implements the challenge-response connect handshake, RPC request/response multiplexing,
 * agent/session discovery, chat history loading, and streaming chat replies.
 */
class OpenClawGatewayClient(
    private val httpClient: WebSocket.Factory = OkHttpClient.Builder()
        .pingInterval(25, TimeUnit.SECONDS)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val reqCounter = AtomicInteger(0)
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JsonObject>>()

    @Volatile
    private var socket: WebSocket? = null
    private var reconnectJob: Job? = null
    private var titleRefreshJob: Job? = null
    @Volatile private var titleRefresh: Channel<Unit>? = null
    private var currentUrl: String = ""
    private var currentAuthMode: OpenClawAuthMode = OpenClawAuthMode.TOKEN
    private var currentCredential: String = ""
    @Volatile
    private var shouldReconnect: Boolean = false
    private var reconnectAttempt: Int = 0
    private var nextFeedId = 0L
    private var rosterRevision = 0L

    @Volatile
    internal var lastUpdateMs: Long? = null
        private set

    @Volatile
    var onAuthFailure: ((httpCode: Int) -> Unit)? = null

    private val _connectionState = MutableStateFlow(GatewayConnectionState())
    val connectionState: StateFlow<GatewayConnectionState> = _connectionState.asStateFlow()

    private val _agents = MutableStateFlow(HouseholdRoster.defaultAgents.take(9))
    val agents: StateFlow<List<OpenClawAgent>> = _agents.asStateFlow()

    private val _sessions = MutableStateFlow<List<OpenClawSession>>(emptyList())
    val sessions: StateFlow<List<OpenClawSession>> = _sessions.asStateFlow()

    private val _archived = MutableStateFlow<List<OpenClawSession>>(emptyList())
    internal val archived = _archived.asStateFlow()

    val glance = HomeGlance()
    private val _messagesBySession = MutableStateFlow<Map<String, List<OpenClawMessage>>>(emptyMap())
    val messagesBySession: StateFlow<Map<String, List<OpenClawMessage>>> = _messagesBySession.asStateFlow()

    private val _streamingBySession = MutableStateFlow<Map<String, LiveReply>>(emptyMap())
    val streamingBySession: StateFlow<Map<String, LiveReply>> = _streamingBySession.asStateFlow()
    private val _interrupted = MutableStateFlow<InterruptedReply?>(null)
    internal val interrupted = _interrupted.asStateFlow()

    private val _pendingApprovals = MutableStateFlow<List<ExecApprovalRequest>>(emptyList())
    val pendingApprovals: StateFlow<List<ExecApprovalRequest>> = _pendingApprovals.asStateFlow()

    private class Watch(val key: String, val sessionId: String) {
        val changes = Channel<Unit>(Channel.CONFLATED)
        val reactionChecks = Channel<Unit>(Channel.CONFLATED)
    }
    @Volatile private var watch: Watch? = null
    @Volatile private var viewerId: String? = null
    private val _reactionNotice = MutableStateFlow<ReactionNotice?>(null)
    val reactionNotice = _reactionNotice.asStateFlow()
    private val writingReactions = ConcurrentHashMap.newKeySet<Pair<String, String>>()
    private val _reactions = MutableStateFlow<Map<String, List<MessageReaction>>>(emptyMap())
    val reactions = _reactions.asStateFlow()
    private val endJobs = ConcurrentHashMap<String, Job>()
    private val _typingActor = MutableStateFlow<Pair<String, String>?>(null)
    val typingActor = _typingActor.asStateFlow()
    private var typingExpiry: Job? = null
    private val demoJobs = ConcurrentHashMap<String, Job>()

    // The roster subscription is metadata only. Hold exactly one message subscription
    // for the visible thread and give each instance a unique name for rapid A/B/A switches.
    suspend fun observeConversation(
        key: String,
        sessionId: String,
        feedId: Long? = connectionState.value.feedId
    ) = coroutineScope {
        if (feedId == null) return@coroutineScope
        // If the user switches threads during a route check, wait for the same feed to recover.
        connectionState.first { it.feedId != feedId || it.status == GatewayConnectionStatus.CONNECTED }
        val active = Watch(key, sessionId)
        val source = synchronized(this@OpenClawGatewayClient) {
            ensureActive()
            if (connectionState.value.feedId != feedId || connectionState.value.syncingSessions ||
                _sessions.value.any { it.key == key && it.sessionId != sessionId }
            ) return@coroutineScope
            val current = socket ?: return@coroutineScope
            watch = active
            _reactionNotice.value = null
            _typingActor.value = null
            _reactions.value = emptyMap()
            current
        }
        val params = buildJsonObject {
            put("key", key)
            put("subscriptionId", UUID.randomUUID().toString())
        }
        try {
            request(source, "sessions.messages.subscribe", params)
            ensureActive()
            if (socket !== source || watch !== active) return@coroutineScope
            launch {
                // Serialize snapshots so a slow initial list cannot undo a later recovery.
                refreshReactions(source, active, emptyMap())
                for (check in active.reactionChecks) {
                    if (socket !== source || watch !== active) break
                    refreshReactions(source, active, _reactions.value)
                }
            }
            loadHistory(key)
            for (change in active.changes) {
                delay(220)
                if (socket !== source || watch !== active) break
                loadHistory(key)
            }
        } finally {
            active.reactionChecks.close()
            synchronized(this@OpenClawGatewayClient) {
                if (watch === active) {
                    watch = null
                    _typingActor.value = null
                    _reactions.value = emptyMap()
                }
            }
            if (source === socket) scope.launch {
                if (source === socket) request(source, "sessions.messages.unsubscribe", params)
            }
        }
    }

    internal fun retryHistory(key: String) {
        if (connectionState.value.status == GatewayConnectionStatus.CONNECTED) transcriptChanged(key)
    }

    private fun transcriptChanged(key: String) {
        watch?.takeIf { it.key == key }?.changes?.trySend(Unit)
    }

    private fun receiveTyping(payload: JsonObject) {
        val active = watch ?: return
        if (payload.string("sessionKey") != active.key || payload.string("sessionId") != active.sessionId) return
        val actor = payload["actor"] as? JsonObject ?: return
        if (actor.string("id") == viewerId) return
        // Never display another person's draft preview. Lost stop events must expire.
        typingExpiry?.cancel()
        if (payload.string("typing") != "true") {
            _typingActor.value = null
            return
        }
        val name = actor.string("label")?.takeIf { it.isNotBlank() }?.take(40) ?: "Someone"
        val indicator = active.key to name
        _typingActor.value = indicator
        typingExpiry = scope.launch {
            delay(6500)
            if (watch === active) _typingActor.compareAndSet(indicator, null)
        }
    }

    private suspend fun refreshReactions(
        source: WebSocket,
        active: Watch,
        before: Map<String, List<MessageReaction>>
    ) {
        if (viewerId == null) {
            val profile = request(source, "users.self", buildJsonObject {}).getOrNull()?.get("profile") as? JsonObject
            if (socket !== source || watch !== active) return
            viewerId = profile?.string("id")
        }
        val result = request(source, "session.reactions.list", buildJsonObject {
            put("sessionKey", active.key)
        }).getOrNull()
        if (socket !== source || watch !== active || result?.string("sessionId") != active.sessionId) return
        val rows = result["reactions"] as? JsonObject ?: return
        val read = rows.mapValues { (_, v) -> (v as? JsonArray)?.reactionSummary(viewerId).orEmpty() }
        // Drop reactions removed elsewhere, but keep pushes and acknowledgements newer than this read.
        _reactions.update { current ->
            if (watch !== active || socket !== source) current
            else read + current.filter { (id, value) -> before[id] !== value }
        }
    }

    private fun receiveReaction(payload: JsonObject) {
        val active = watch ?: return
        if (payload.string("sessionKey") != active.key || payload.string("sessionId") != active.sessionId) return
        val id = payload.string("messageId") ?: return
        val rows = payload["reactions"] as? JsonArray ?: return
        _reactions.update { if (watch === active) it + (id to rows.reactionSummary(viewerId)) else it }
    }

    suspend fun react(key: String, id: String, emoji: String, remove: Boolean): Result<Unit> {
        val demo = _connectionState.value.isDemoMode
        val active = watch
        val session = _sessions.value.firstOrNull { it.key == key }
        if (session == null || (!demo && (active?.key != key || active.sessionId != session.sessionId || !session.isDashboardChat)) ||
            _messagesBySession.value[key]?.none { (if (demo) it.id else it.messageId) == id && it.role == MessageRole.ASSISTANT } != false
        ) return Result.failure(IllegalStateException("Conversation changed"))
        if (demo) {
            _reactions.update { all ->
                val other = all[id].orEmpty().filterNot { it.emoji == emoji }
                all + (id to if (remove) other else other + MessageReaction(emoji, 1, true))
            }
            return Result.success(Unit)
        }
        val target = key to id
        if (_reactionNotice.value?.let { it.key == key && it.readOnly } == true || !writingReactions.add(target)) {
            return Result.failure(IllegalStateException("Reaction unavailable"))
        }
        try {
            return writeReaction(requireNotNull(active), id, emoji, remove)
        } finally {
            writingReactions.remove(target)
        }
    }

    private suspend fun writeReaction(active: Watch, id: String, emoji: String, remove: Boolean): Result<Unit> {
        val key = active.key
        val before = _reactions.value[id]
        val result = rpc("session.reactions.set", buildJsonObject {
            put("sessionKey", key)
            put("messageId", id)
            put("emoji", emoji)
            put("remove", remove)
        }).mapCatching { result ->
            require(result.string("messageId") == id)
            val rows = result["reactions"] as JsonArray
            _reactions.update {
                if (watch === active && it[id] === before) it + (id to rows.reactionSummary(viewerId)) else it
            }
        }
        if (watch !== active) return result
        if (result.isSuccess) {
            _reactionNotice.update { if (it?.messageId == id) null else it }
            return result
        }
        val notice = reactionNotice(key, id, result.exceptionOrNull()?.message)
        // A lost acknowledgement may follow a successful commit. Only read back,
        // never send a second mutation. A newer event wins over this snapshot.
        if (!notice.readOnly) {
            val snapshot = rpc("session.reactions.list", buildJsonObject { put("sessionKey", key) }).getOrNull()
            if (watch !== active) return result
            val messages = snapshot?.get("reactions") as? JsonObject
            if (snapshot?.string("sessionId") == active.sessionId && messages != null && viewerId != null) {
                val rows = (messages[id] as? JsonArray)?.reactionSummary(viewerId).orEmpty()
                _reactions.update {
                    if (watch === active && it[id] === before) it + (id to rows) else it
                }
                val mine = _reactions.value[id].orEmpty().any { it.emoji == emoji && it.mine }
                if (mine != remove) {
                    _reactionNotice.update { if (it?.messageId == id) null else it }
                    return Result.success(Unit)
                }
            }
        }
        if (watch === active) _reactionNotice.value = notice
        return result
    }

    suspend fun resolvePortrait(agentId: String) {
        val source = socket ?: return
        if (_agents.value.any { it.id == agentId && it.portrait != null }) return
        val profile = rpc("agent.identity.get", buildJsonObject { put("agentId", agentId) }).getOrNull() ?: return
        if (socket !== source || profile.string("agentId") != agentId) return
        val avatar = profile.inlinePortrait()
        _agents.update { agents ->
            agents.map {
                if (it.id == agentId) it.copy(portrait = avatar ?: it.portrait, emoji = profile.string("emoji") ?: it.emoji,
                    email = profile.contactEmail() ?: it.email)
                else it
            }
        }
    }

    fun enableDemoMode() {
        disconnect(clearState = false)
        _agents.value = HouseholdRoster.defaultAgents.take(9)
        val demoSessions = listOf(
            OpenClawSession(
                key = "demo:owner:main",
                sessionId = "demo-owner-1",
                agentId = "owner",
                label = "Daily brief & priorities",
                updatedAtMs = System.currentTimeMillis() - 180_000L,
                pinned = true
            ),
            OpenClawSession(
                key = "demo:household-group:main",
                sessionId = "demo-rosie-1",
                agentId = "household-group",
                label = "Dinners & groceries",
                updatedAtMs = System.currentTimeMillis() - 900_000L,
                unread = true,
                preview = "What should we add to the grocery list?"
            ),
            OpenClawSession(
                key = "demo:resident-owner-forge:main",
                sessionId = "demo-moltar-1",
                agentId = "resident-owner-forge",
                label = "Lab health check",
                updatedAtMs = System.currentTimeMillis() - 3_600_000L
            ),
            OpenClawSession(
                key = "agent:resident-owner-forge:cron:preview",
                sessionId = "demo-report-1",
                agentId = "resident-owner-forge",
                label = "Automation: resident-owner-forge",
                topic = "Daily lab health report",
                updatedAtMs = System.currentTimeMillis() - 2_400_000L
            ),
            OpenClawSession(
                key = "agent:owner:subagent:preview",
                agentId = "owner",
                label = "Subagent: Gather calendar updates",
                updatedAtMs = System.currentTimeMillis() - 7_200_000L
            )
        )
        _archived.value = emptyList()
        _sessions.value = demoSessions.map { it.copy(sessionId = it.sessionId.ifBlank { it.key }) }
        _messagesBySession.value = mapOf(
            "demo:owner:main" to listOf(
                OpenClawMessage(
                    id = "demo-1",
                    role = MessageRole.ASSISTANT,
                    text = "I’m Space Ghost. In Preview you can try a chat or review this command to see your current directory.\n\n```sh\npwd\n```"
                )
            ),
            "demo:resident-owner-forge:main" to listOf(
                OpenClawMessage(
                    id = "demo-check",
                    role = MessageRole.ASSISTANT,
                    text = "Example lab check in preview mode"
                ),
                OpenClawMessage(id = "demo-tools", role = MessageRole.TOOL, text = "demo_network, demo_home"),
                OpenClawMessage(
                    id = "demo-report",
                    role = MessageRole.ASSISTANT,
                    text = "I can check two things for you:\n\n- **Network** — Can the phone reach the lab?\n" +
                        "- [**Home Assistant**](https://www.home-assistant.io/docs/) — Are devices reporting fresh state?\n\n" +
                        "*Preview only.* No live checks were run."
                )
            ),
            "agent:resident-owner-forge:cron:preview" to listOf(
                OpenClawMessage(
                    id = "demo-daily-report",
                    role = MessageRole.ASSISTANT,
                    text = "Sample report · All services responded. No live checks were run.",
                    automation = true
                )
            ),
            "demo:household-group:main" to listOf(
                OpenClawMessage(
                    id = "demo-2",
                    role = MessageRole.ASSISTANT,
                    text = "What should we add to the grocery list?"
                )
            )
        )
        _connectionState.value = GatewayConnectionState(
            status = GatewayConnectionStatus.CONNECTED,
            detail = "Demo preview",
            protocolVersion = 4,
            isDemoMode = true
        )
    }

    @Synchronized
    fun connect(
        rawUrl: String,
        authMode: OpenClawAuthMode,
        credential: String
    ) {
        val wsUrl = normalizeWebSocketUrl(rawUrl)
        val trimmedCred = credential.trim()
        if (wsUrl.isBlank() || (authMode != OpenClawAuthMode.NONE && trimmedCred.isBlank())) {
            requireSignIn(if (wsUrl.isBlank()) "Gateway URL not set" else "Sign-in required")
            return
        }

        currentUrl = wsUrl
        currentAuthMode = authMode
        currentCredential = trimmedCred
        shouldReconnect = true
        reconnectAttempt = 0
        openSocket()
    }

    @Synchronized
    fun disconnect(clearState: Boolean = false) {
        shouldReconnect = false
        reconnectJob?.cancel()
        reconnectJob = null
        titleRefreshJob?.cancel()
        titleRefresh = null
        val oldSocket = socket
        socket = null
        oldSocket?.close(1000, "Client disconnect")
        failPending("Disconnected")
        _interrupted.value = null
        if (clearState) {
            lastUpdateMs = null
            currentCredential = ""
            _agents.value = HouseholdRoster.defaultAgents.take(9)
            _sessions.value = emptyList()
            _archived.value = emptyList()
            _messagesBySession.value = emptyMap()
            glance.clear()
            _streamingBySession.value = emptyMap()
            _pendingApprovals.value = emptyList()
            _connectionState.value = GatewayConnectionState(
                status = GatewayConnectionStatus.DISCONNECTED,
                detail = "Disconnected"
            )
        }
    }

    @Synchronized
    internal fun requireSignIn(detail: String = "Sign in again") {
        disconnect(clearState = true)
        _connectionState.value = GatewayConnectionState(
            status = GatewayConnectionStatus.ERROR,
            detail = detail,
            requiresSignIn = true
        )
    }

    @Synchronized
    private fun openSocket() {
        val previous = socket
        socket = null
        previous?.cancel()
        failPending("Reconnecting")
        reconnectJob?.cancel()

        _connectionState.value = GatewayConnectionState(
            status = GatewayConnectionStatus.CONNECTING,
            detail = "Connecting to $currentUrl"
        )

        val requestBuilder = Request.Builder().url(currentUrl)
        if (currentAuthMode == OpenClawAuthMode.COOKIE && currentCredential.isNotBlank()) {
            requestBuilder.header("Cookie", currentCredential)
        } else if (
            (currentAuthMode == OpenClawAuthMode.TOKEN || currentAuthMode == OpenClawAuthMode.OIDC_BEARER) &&
            currentCredential.isNotBlank()
        ) {
            requestBuilder.header("Authorization", "Bearer $currentCredential")
            originFromWebSocketUrl(currentUrl)?.let { origin ->
                requestBuilder.header("Origin", origin)
            }
        }

        socket = httpClient.newWebSocket(requestBuilder.build(), object : WebSocketListener() {
            // Per socket, guarded by the client lock. A slow reply to a challenge is
            // different from a legacy server which never sent a challenge.
            private var challenged = false

            override fun onOpen(webSocket: WebSocket, response: Response) {
                synchronized(this@OpenClawGatewayClient) {
                    if (socket !== webSocket) return
                }
                // Wait for connect.challenge; some older gateways accept immediate connect if no challenge arrives.
                scope.launch {
                    delay(1200)
                    synchronized(this@OpenClawGatewayClient) {
                        if (!challenged && socket === webSocket && _connectionState.value.status == GatewayConnectionStatus.CONNECTING) {
                            sendConnectFrame(webSocket, nonce = null)
                        }
                    }
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                // A fast server can speak before newWebSocket returns. Check socket identity
                // only under the same lock that publishes it in openSocket.
                val frame = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
                synchronized(this@OpenClawGatewayClient) {
                    if (socket !== webSocket) return
                    if (frame["event"]?.jsonPrimitive?.contentOrNull == "connect.challenge") challenged = true
                    handleIncomingFrame(webSocket, frame)
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                synchronized(this@OpenClawGatewayClient) {
                    if (socket !== webSocket) return
                    socket = null
                    val code = response?.code
                    val msg = when (code) {
                        401, 403 -> "Authentication required (HTTP $code)"
                        else -> t.message ?: "Connection failed"
                    }
                    failPending(msg)
                    _connectionState.value = GatewayConnectionState(
                        status = GatewayConnectionStatus.ERROR,
                        detail = if (code == 401 || code == 403) "Checking sign-in…" else "Reconnecting…"
                    )
                    if (code == 401 || code == 403) {
                        shouldReconnect = false
                        reconnectJob?.cancel()
                        onAuthFailure?.invoke(code) ?: requireSignIn()
                    } else {
                        scheduleReconnect()
                    }
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                synchronized(this@OpenClawGatewayClient) {
                    if (socket !== webSocket) return
                    socket = null
                    failPending("Socket closed: $reason")
                    if (shouldReconnect) {
                        _connectionState.value = GatewayConnectionState(
                            status = GatewayConnectionStatus.DISCONNECTED,
                            detail = "Reconnecting…"
                        )
                        scheduleReconnect()
                    }
                }
            }
        })
        // A peer can answer WebSocket pings indefinitely without completing startup.
        // A handshake and a backoff are mutually exclusive, so share the retry job.
        val opening = socket
        reconnectJob = scope.launch {
            delay(20_000)
            synchronized(this@OpenClawGatewayClient) {
                if (!isActive || !shouldReconnect || socket !== opening ||
                    _connectionState.value.status != GatewayConnectionStatus.CONNECTING
                ) return@launch
                socket = null
                opening?.cancel()
                failPending("Connection timed out")
                _connectionState.value = GatewayConnectionState(
                    status = GatewayConnectionStatus.DISCONNECTED,
                    detail = "Reconnecting…"
                )
                scheduleReconnect()
            }
        }
    }

    // Keep the socket, its subscriptions and known data while the new route settles.
    @Synchronized
    internal fun markRouteUncertain() {
        val state = _connectionState.value
        if (shouldReconnect && socket != null && state.status == GatewayConnectionStatus.CONNECTED) {
            _connectionState.value = state.copy(status = GatewayConnectionStatus.DISCONNECTED, detail = "Reconnecting…")
        }
    }

    internal suspend fun checkRoute() {
        val context = coroutineContext
        val source = synchronized(this) {
            if (!shouldReconnect || !context.isActive) return
            val active = socket
            if (active == null) {
                openSocket() // Don't wait out the old route's backoff.
                return
            }
            if (_connectionState.value.status != GatewayConnectionStatus.DISCONNECTED) return
            active
        }
        val ready = withTimeoutOrNull(3_000L) {
            // Verify session identities before allowing a cached draft to leave the phone.
            readSessions(source, includePreviews = false).isSuccess
        }
        synchronized(this) {
            if (!context.isActive || !shouldReconnect || source !== socket) return
            if (ready != true) {
                openSocket()
                return
            }
            _connectionState.value = _connectionState.value.copy(
                status = GatewayConnectionStatus.CONNECTED,
                detail = "Connected"
            )
            // A very quick check can complete between Compose frames, keeping the same watch.
            watch?.let { active ->
                if (active.changes.trySend(Unit).isSuccess) active.reactionChecks.trySend(Unit)
            }
        }
    }

    private fun scheduleReconnect() {
        if (!shouldReconnect) return
        reconnectJob?.cancel()
        val backoffMs = SocketRetry.delayMs(reconnectAttempt)
        reconnectAttempt++
        reconnectJob = scope.launch {
            delay(backoffMs)
            synchronized(this@OpenClawGatewayClient) {
                if (isActive && shouldReconnect && socket == null) openSocket()
            }
        }
    }

    private fun handleIncomingFrame(webSocket: WebSocket, frame: JsonObject) {
        val type = frame["type"]?.jsonPrimitive?.contentOrNull
        if (type == "event" || type == "res") lastUpdateMs = System.currentTimeMillis()
        val eventName = frame["event"]?.jsonPrimitive?.contentOrNull

        if (eventName == "connect.challenge") {
            val nonce = frame["payload"]?.jsonObject?.get("nonce")?.jsonPrimitive?.contentOrNull
            sendConnectFrame(webSocket, nonce)
            return
        }

        if (type == "res") {
            val id = frame["id"]?.jsonPrimitive?.contentOrNull
            if (id == "connect") {
                val ok = frame["ok"]?.jsonPrimitive?.booleanOrNull == true
                if (ok) {
                    reconnectJob?.cancel()
                    reconnectAttempt = 0
                    val payload = frame["payload"]?.jsonObject
                    val auth = payload?.get("auth") as? JsonObject
                    viewerId = auth?.string("profileActivityViewerId")
                    // Explicit originating routes require this already-granted scope. Never request it.
                    val canPinReplyRoute = (auth?.get("scopes") as? JsonArray)?.contains(JsonPrimitive("operator.admin")) == true
                    val proto = payload?.get("protocol")?.jsonPrimitive?.intOrNull ?: 4
                    _connectionState.value = GatewayConnectionState(
                        status = GatewayConnectionStatus.CONNECTED,
                        detail = "Connected",
                        protocolVersion = proto,
                        isDemoMode = false,
                        feedId = ++nextFeedId,
                        canPinReplyRoute = canPinReplyRoute,
                        syncingSessions = _sessions.value.isNotEmpty()
                    )
                    titleRefreshJob?.cancel()
                    val updates = Channel<Unit>(Channel.CONFLATED)
                    titleRefresh = updates
                    titleRefreshJob = scope.launch {
                        // Subscribe before reading the snapshot. Older gateways may reject this request.
                        rpc("sessions.subscribe", buildJsonObject { put("includeMessageBodies", false) })
                        if (socket !== webSocket) return@launch
                        if (refreshSessions().isFailure && connectionState.value.syncingSessions) {
                            delay(1500)
                            if (socket === webSocket) refreshSessions()
                        }
                        // Coalesce bursts, but keep a trailing request if a change arrives during the read.
                        for (change in updates) {
                            delay(250)
                            if (socket !== webSocket) break
                            refreshSessions()
                        }
                    }
                    scope.launch { refreshAgents() }
                    scope.launch { refreshPendingApprovals() }
                } else {
                    val error = frame["error"] as? JsonObject
                    val code = error?.get("code")?.jsonPrimitive?.contentOrNull
                    val reason = (error?.get("details") as? JsonObject)?.get("code")?.jsonPrimitive?.contentOrNull
                    val rejected = code == "UNAUTHORIZED" || reason in setOf(
                        "AUTH_TOKEN_MISSING", "AUTH_TOKEN_MISMATCH", "AUTH_PASSWORD_MISSING",
                        "AUTH_PASSWORD_MISMATCH", "AUTH_DEVICE_TOKEN_MISMATCH", "AUTH_TOKEN_INVALID"
                    )
                    socket = null
                    webSocket.cancel()
                    _connectionState.value = GatewayConnectionState(
                        status = GatewayConnectionStatus.ERROR,
                        detail = if (rejected) "Checking sign-in…" else "Handshake failed · reconnecting…"
                    )
                    if (rejected) {
                        shouldReconnect = false
                        onAuthFailure?.invoke(401) ?: requireSignIn()
                    } else scheduleReconnect()
                }
                return
            }

            if (id != null) {
                pending.remove(id)?.complete(frame)
            }
            return
        }

        if (type == "event" || eventName != null) {
            handleGatewayEvent(eventName.orEmpty(), frame["payload"]?.jsonObject ?: return)
        }
    }

    private fun sendConnectFrame(webSocket: WebSocket, nonce: String?) {
        val frame = buildJsonObject {
            put("type", "req")
            put("id", "connect")
            put("method", "connect")
            put("params", buildJsonObject {
                put("minProtocol", 4)
                put("maxProtocol", 4)
                put("client", buildJsonObject {
                    put("id", "gateway-client")
                    put("version", "0.1.0")
                    put("platform", "android")
                    put("mode", "ui")
                })
                put("role", "operator")
                put("scopes", buildJsonArray {
                    add(JsonPrimitive("operator.read"))
                    add(JsonPrimitive("operator.write"))
                    add(JsonPrimitive("operator.approvals"))
                })
                put("caps", buildJsonArray {})
                put("commands", buildJsonArray {})
                put("permissions", buildJsonObject {})
                put("locale", "en-US")
                put("userAgent", "OpenClawLauncher/0.1.0 (Android)")
                if (currentCredential.isNotBlank()) {
                    when (currentAuthMode) {
                        OpenClawAuthMode.TOKEN -> put("auth", buildJsonObject { put("token", currentCredential) })
                        OpenClawAuthMode.PASSWORD -> put("auth", buildJsonObject { put("password", currentCredential) })
                        OpenClawAuthMode.OIDC_BEARER, OpenClawAuthMode.COOKIE, OpenClawAuthMode.NONE -> Unit
                    }
                }
            })
        }
        webSocket.send(frame.toString())
    }

    // A missed terminal event must not leave Stop replacing Send forever. Use a
    // single sleeper per active session rather than allocating a timer per token.
    private fun monitorReply(key: String) {
        endJobs.computeIfAbsent(key) {
            scope.launch {
                var last = _streamingBySession.value[key]
                while (last != null) {
                    delay(120_000)
                    val now = _streamingBySession.value[key]
                    if (now === last) {
                        _streamingBySession.update { if (it[key] === now) it - key else it }
                        transcriptChanged(key)
                        break
                    }
                    last = now
                }
                endJobs.remove(key, requireNotNull(coroutineContext[Job]))
            }
        }
    }

    private fun handleGatewayEvent(event: String, payload: JsonObject) {
        when (event) {
            "sessions.changed" -> {
                val snapshot = payload["session"] as? JsonObject ?: payload
                val key = payload.string("sessionKey") ?: snapshot.string("key") ?: return
                if (payload.string("reason") in setOf("message", "history", "reset", "compact", "chat.final")) transcriptChanged(key)
                val known = _sessions.value.any { it.key == key }
                if (known && payload.string("reason") == "reset") {
                    rosterRevision++
                    _connectionState.update { it.copy(syncingSessions = true) }
                    titleRefresh?.trySend(Unit)
                }
                _sessions.update { rows -> rows.map { if (it.key == key) it.withTitleEvent(payload) else it } }
                // New web threads and sparse patch events need the authorized list projection.
                if (payload.string("reason") in setOf("patch", "message", "chat.final") ||
                    (key.contains(":dashboard:") && payload.string("reason") in setOf("create", "new", "chat.title") &&
                        (!known || ("label" !in snapshot && "displayName" !in snapshot)))
                ) {
                    titleRefresh?.trySend(Unit)
                }
                return
            }
            "exec.approval.requested", "plugin.approval.requested", "openclaw.approval.requested" -> {
                val kind = when (event) {
                    "plugin.approval.requested" -> "plugin"
                    "openclaw.approval.requested" -> "system-agent"
                    else -> "exec"
                }
                parseApprovalItem(payload, kind)?.let { item ->
                    _pendingApprovals.update { list ->
                        list.filterNot { it.id == item.id } + item
                    }
                }
                return
            }
            "exec.approval.resolved", "plugin.approval.resolved", "openclaw.approval.resolved" -> {
                val id = payload["id"]?.jsonPrimitive?.contentOrNull ?: return
                _pendingApprovals.update { list -> list.filterNot { it.id == id } }
                return
            }
        }
        if (event == "session.typing") return receiveTyping(payload)
        if (event == "session.reaction") return receiveReaction(payload)
        val sessionKey = payload.string("sessionKey") ?: return
        if (event == "session.message") {
            // Canonical history includes client-independent message IDs, tool grouping
            // and any turns sent from the web app. Coalesce bursts, never poll tokens.
            if ((payload["message"] as? JsonObject)?.string("role") == "user") {
                _typingActor.update { it?.takeUnless { actor -> actor.first == sessionKey } }
            }
            transcriptChanged(sessionKey)
            return
        }
        if (event != "agent" && event != "chat" && !event.startsWith("chat.")) return
        if (payload.string("controlUiVisible") == "false") return
        val eventSession = payload.string("sessionId")
        if (!eventSession.isNullOrBlank() && _sessions.value.any {
                it.key == sessionKey && it.sessionId.isNotBlank() && it.sessionId != eventSession
            }
        ) return
        val state = payload.string("state") ?: event.substringAfter('.', "")
        val runId = payload.string("runId")
        val current = _streamingBySession.value[sessionKey]
        val data = payload["data"] as? JsonObject ?: payload
        val stream = payload.string("stream")
        val ending = state in setOf("final", "done", "completed", "aborted", "error")
        if (current?.runId != null && runId != null && current.runId != runId) {
            if (ending) transcriptChanged(sessionKey)
            return
        }
        val reply = current ?: LiveReply(runId)
        fun live(value: LiveReply) {
            _interrupted.update { it?.takeUnless { fragment -> fragment.key == sessionKey } }
            _streamingBySession.update { it + (sessionKey to value.copy(runId = value.runId ?: runId)) }
            monitorReply(sessionKey)
        }
        if (event == "agent") {
            when (stream) {
                "assistant" -> if (data.string("phase") != "commentary") live(reply.advance(data, agent = true))
                "lifecycle" -> when (data.string("phase")) {
                    "start" -> live(reply)
                    "end", "error" -> {
                        // chat.final normally follows lifecycle.end. Recover if it was lost.
                        endJobs.remove(sessionKey)?.cancel()
                        endJobs[sessionKey] = scope.launch {
                            delay(1200)
                            _streamingBySession.update {
                                if (it[sessionKey]?.runId == runId) it - sessionKey else it
                            }
                            transcriptChanged(sessionKey)
                            endJobs.remove(sessionKey, requireNotNull(coroutineContext[Job]))
                        }
                    }
                }
                "tool" -> Unit
                else -> return // Never render reasoning, logs or raw tool output.
            }
            if (stream != "tool") return
        }
        val message = payload["message"] as? JsonObject
        if (ending) {
            _interrupted.update { it?.takeUnless { fragment -> fragment.key == sessionKey } }
            endJobs.remove(sessionKey)?.cancel()
            _streamingBySession.update { it - sessionKey }
            transcriptChanged(sessionKey)
        }
        if (payload.isToolRecord() || message?.isToolRecord() == true) {
            val tool = message?.takeIf { it.isToolRecord() } ?: data
            if (!ending) live(reply.copy(working = true))
            val name = tool.toolLabel()
            val last = _messagesBySession.value[sessionKey]?.lastOrNull()
            if (last?.role != MessageRole.TOOL || name.isNotBlank() && name !in last.text.split(", ")) {
                appendMessage(sessionKey, OpenClawMessage(UUID.randomUUID().toString(), MessageRole.TOOL, name))
            }
            return
        }
        when (state) {
            "started", "accepted", "status" -> live(reply)
            "delta", "chunk", "streaming" -> live(reply.advance(payload, agent = false))
            "final", "done", "completed" -> {
                val text = extractTextFromPayload(payload).ifBlank { reply.text }
                val rows = chatRows(message ?: JsonObject(emptyMap()), UUID.randomUUID().toString(), text, viewerId)
                if (rows.isEmpty() && watch?.key != sessionKey) {
                    scope.launch { loadHistory(sessionKey) }
                } else {
                    rows.forEach { row ->
                        val last = _messagesBySession.value[sessionKey]?.lastOrNull()
                        if (last?.role != row.role || last.text != row.text ||
                            (row.messageId != null && last.messageId != null && last.messageId != row.messageId)
                        ) {
                            appendMessage(sessionKey, row)
                            _sessions.value.firstOrNull {
                                it.key == sessionKey && (eventSession.isNullOrBlank() || it.sessionId == eventSession)
                            }?.let { glance.completed(it, row) }
                        }
                    }
                }
            }
            "error", "aborted" -> {
                val errText = payload.string("errorMessage") ?: payload.string("message") ?: "Run $state"
                appendMessage(sessionKey, OpenClawMessage(UUID.randomUUID().toString(), MessageRole.SYSTEM, errText))
            }
        }
    }

    internal suspend fun profileForWork(): String? {
        val source = socket ?: return null
        val profile = request(source, "users.self", buildJsonObject {}).getOrNull()?.get("profile") as? JsonObject
        return profile?.string("id")?.takeIf { it.isNotBlank() && source === socket }
    }

    suspend fun rpc(method: String, params: JsonObject = buildJsonObject {}): Result<JsonObject> {
        if (_connectionState.value.status != GatewayConnectionStatus.CONNECTED) {
            return Result.failure(IllegalStateException("OpenClaw is reconnecting"))
        }
        val activeSocket = socket
            ?: return Result.failure(IllegalStateException("Not connected to OpenClaw Gateway"))

        return request(activeSocket, method, params)
    }

    private suspend fun request(
        activeSocket: WebSocket,
        method: String,
        params: JsonObject,
        expectedSessionId: String? = null
    ): Result<JsonObject> {
        val id = "rpc-${reqCounter.incrementAndGet()}"
        val deferred = CompletableDeferred<JsonObject>()

        val req = buildJsonObject {
            put("type", "req")
            put("id", id)
            put("method", method)
            put("params", params)
        }
        synchronized(this) {
            if (activeSocket !== socket) return Result.failure(IllegalStateException("Connection changed"))
            // The route can change after the feed check above. A read subscription on
            // this same socket is safe. All mutations must wait for verification.
            if (_connectionState.value.status != GatewayConnectionStatus.CONNECTED &&
                method != "sessions.list" && method != "sessions.messages.unsubscribe" &&
                method != "sessions.messages.subscribe"
            ) return Result.failure(IllegalStateException("OpenClaw is reconnecting"))
            if (method == "message.action" || method == "chat.send" && params.string("deliver") == "true") {
                val peer = _sessions.value.verifiedGroup(params.string("sessionKey"), expectedSessionId)?.telegramGroupId
                val matches = if (method == "message.action") {
                    (params["params"] as? JsonObject)?.string("target") == peer
                } else {
                    params.string("originatingTo") == "telegram:$peer"
                }
                if (!connectionState.value.canPinReplyRoute || peer == null || !matches) {
                    return Result.failure(IllegalStateException("Telegram group changed"))
                }
            }
            if ((method == "chat.send" || method == "message.action") && (_connectionState.value.syncingSessions ||
                    (expectedSessionId != null && _sessions.value.none {
                        it.key == params.string("sessionKey") && it.sessionId == expectedSessionId
                    }))
            ) return Result.failure(IllegalStateException("Conversation changed. Check the chat before sending."))
            if (!activeSocket.send(req.toString())) {
                return Result.failure(IllegalStateException("WebSocket send failed"))
            }
            pending[id] = deferred
        }

        return try {
            val res = withTimeout(20_000L) { deferred.await() }
            if (res["ok"]?.jsonPrimitive?.booleanOrNull == true) {
                Result.success(res["payload"]?.jsonObject ?: buildJsonObject {})
            } else {
                val msg = res["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                    ?: "RPC $method failed"
                Result.failure(IllegalStateException(msg))
            }
        } catch (t: Throwable) {
            pending.remove(id)
            Result.failure(t)
        }
    }

    suspend fun refreshAgents(): Result<List<OpenClawAgent>> {
        if (_connectionState.value.isDemoMode) return Result.success(_agents.value)
        val source = socket
        return rpc("agents.list").map { payload ->
            if (socket !== source) return@map _agents.value
            val arr = payload["agents"]?.jsonArray ?: JsonArray(emptyList())
            val parsed = arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val name = obj["name"]?.jsonPrimitive?.contentOrNull
                val desc = obj["description"]?.jsonPrimitive?.contentOrNull
                val prompts = obj["recommendedPrompts"]?.jsonArray
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                    ?: emptyList()
                val identity = obj["identity"] as? JsonObject
                val old = _agents.value.firstOrNull { it.id == id }
                HouseholdRoster.enrich(id, name, desc, prompts).copy(
                    portrait = identity?.inlinePortrait() ?: old?.portrait,
                    emoji = identity?.string("emoji") ?: old?.emoji,
                    email = identity?.contactEmail() ?: obj.contactEmail() ?: old?.email
                )
            }
            if (parsed.isNotEmpty()) {
                _agents.value = parsed
            }
            _agents.value
        }
    }

    suspend fun refreshSessions(includePreviews: Boolean = false): Result<List<OpenClawSession>> {
        if (_connectionState.value.isDemoMode) return Result.success(_sessions.value)
        val source = socket?.takeIf { connectionState.value.status == GatewayConnectionStatus.CONNECTED }
            ?: return Result.failure(IllegalStateException("OpenClaw is reconnecting"))
        return readSessions(source, includePreviews)
    }

    internal suspend fun refreshArchive(): Result<List<OpenClawSession>> {
        if (connectionState.value.isDemoMode) return Result.success(_archived.value)
        val source = socket ?: return Result.failure(IllegalStateException("Disconnected"))
        return readSessions(source, includePreviews = true, archive = true)
    }

    private suspend fun readSessions(source: WebSocket, includePreviews: Boolean, archive: Boolean = false): Result<List<OpenClawSession>> {
        val revision = synchronized(this) { rosterRevision }
        val before = (if (archive) _archived else _sessions).value.associateBy { it.key }
        // Include native titles on the first render. Only Activity needs message previews.
        val basic = buildJsonObject { put("limit", 40) }
        val params = buildJsonObject {
            put("limit", if (archive) 100 else 40)
            if (archive) put("archived", true)
            put("includeDerivedTitles", true)
            if (includePreviews) put("includeLastMessage", true)
        }
        val response = request(source, "sessions.list", params)
        val error = response.exceptionOrNull()?.message.orEmpty()
        val unsupported = error.contains("invalid params", true) || error.contains("unexpected property", true) ||
            error.contains("invalid sessions.list params", true)
        val sessions = if (unsupported && !archive) request(source, "sessions.list", basic) else response
        coroutineContext.ensureActive()
        return sessions.mapCatching { payload ->
            val arr = requireNotNull(payload["sessions"] as? JsonArray) { "Missing session list" }
            val parsed = arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val key = obj["key"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                if ((obj.string("archived") == "true") != archive) return@mapNotNull null
                val dashboard = key.contains(":dashboard:")
                OpenClawSession(
                    key = key,
                    sessionId = obj["sessionId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    agentId = obj["agentId"]?.jsonPrimitive?.contentOrNull
                        ?: key.substringAfter("agent:", "").substringBefore(':', "owner"),
                    label = obj.string("label").orEmpty(),
                    updatedAtMs = obj["updatedAtMs"]?.jsonPrimitive?.longOrNull
                        ?: obj["updatedAt"]?.jsonPrimitive?.longOrNull ?: 0L,
                    unread = obj["unread"]?.jsonPrimitive?.booleanOrNull == true,
                    telegramGroupId = obj.householdDestination(),
                    groupName = if (key.isHouseholdTelegram) obj.string("subject")?.trim()?.takeIf {
                        it.length in 1..64 && it.none(Char::isISOControl) && it.any(Char::isLetter)
                    } else null,
                    hasWorktree = obj["worktree"] is JsonObject || !obj.string("worktreePath").isNullOrBlank(),
                    pinned = obj["pinned"]?.jsonPrimitive?.booleanOrNull == true,
                    topic = obj.sessionTopic(dashboard).orEmpty(),
                    preview = obj.string("lastMessagePreview")?.take(480)
                        ?: before[key]?.takeIf { it.sessionId == obj.string("sessionId") }?.preview.orEmpty()
                )
            }
            synchronized(this) {
                check(source === socket && revision == rosterRevision) { "Session list changed during refresh" }
                if (archive) {
                    _archived.value = parsed
                    return@mapCatching parsed
                }
                val identities = parsed.associateBy { it.key }
                val retired = _sessions.value.filter { old ->
                    val next = identities[old.key]
                    if (next == null) old.key in before
                    else old.sessionId != next.sessionId || old.agentId != next.agentId
                }.map { it.key }.toSet()
                if (retired.isNotEmpty()) {
                    rosterRevision++
                    retired.forEach { endJobs.remove(it)?.cancel() }
                    _streamingBySession.update { it - retired }
                    _messagesBySession.update { it - retired }
                    _interrupted.update { it?.takeUnless { fragment -> fragment.key in retired } }
                    watch?.takeIf { it.key in retired }?.changes?.close()
                }
                _sessions.update { current ->
                    val latest = current.associateBy { it.key }
                    val added = current.filter { it.key !in before && parsed.none { row -> row.key == it.key } }
                    added + parsed.map { row ->
                        val old = before[row.key]
                        val now = latest[row.key]
                        // A newer push or accepted rename beats an in-flight list snapshot.
                        if (now != null && now.sessionId == row.sessionId &&
                            (now.updatedAtMs > row.updatedAtMs || old?.topic != now.topic || old.label != now.label)
                        ) row.copy(
                            label = now.label, topic = now.topic,
                            updatedAtMs = maxOf(now.updatedAtMs, row.updatedAtMs)
                        ) else row
                    }
                }
                _connectionState.update { it.copy(syncingSessions = false) }
                _sessions.value
            }
        }
    }

    // A write is scoped to the exact session shown at the time of the tap. Never
    // retry a write on a new connection, even when the gateway key is reused.
    internal suspend fun changeInbox(snapshot: OpenClawSession, action: InboxAction): Boolean {
        val restoring = action == InboxAction.RESTORE
        val rows = if (restoring) _archived else _sessions
        val source = socket
        val link = connectionState.value
        if (link.status != GatewayConnectionStatus.CONNECTED || link.syncingSessions) return false
        val row = rows.value.firstOrNull { it.matchesInboxTarget(snapshot) } ?: return false
        if (action == InboxAction.ARCHIVE && (row.hasWorktree || row.key in _streamingBySession.value)) return false
        if (action == InboxAction.READ && !row.unread || action == InboxAction.UNREAD && row.unread) return false
        if (restoring && (row.hasWorktree || _sessions.value.any { it.key == row.key })) return false
        val glanceResult = glance.results.value.firstOrNull { it.sessionIn(listOf(row)) != null }
        if (!link.isDemoMode) {
            if (source == null || request(source, "sessions.patch", action.params(row)).isFailure) return false
        }
        synchronized(this) {
            if (socket !== source || link.isDemoMode != connectionState.value.isDemoMode) return false
            val current = rows.value.firstOrNull { it.key == row.key && it.sessionId == row.sessionId }
            if (current == null) {
                // The gateway can push an archive change before acknowledging the request.
                if (action != InboxAction.ARCHIVE || rows.value.any { it.key == row.key }) return false
            }
            if (current != null && current.updatedAtMs > row.updatedAtMs &&
                (action == InboxAction.READ || action == InboxAction.UNREAD)
            ) {
                titleRefresh?.trySend(Unit)
                return current.unread == (action == InboxAction.UNREAD)
            }
            rosterRevision++
            when (action) {
                InboxAction.READ, InboxAction.UNREAD -> _sessions.update { list ->
                    list.map { if (it == current) it.copy(unread = action == InboxAction.UNREAD) else it }
                }
                InboxAction.ARCHIVE -> {
                    _sessions.update { list -> list.filterNot { it.key == row.key } }
                    _archived.update { it.withInboxRow((current ?: row).copy(pinned = false)) }
                    if (!link.isDemoMode) {
                        watch?.takeIf { it.key == row.key }?.changes?.close()
                        _messagesBySession.update { it - row.key }
                    }
                }
                InboxAction.RESTORE -> {
                    if (_sessions.value.any { it.key == row.key && it.sessionId != row.sessionId }) return false
                    _archived.update { list -> list.filterNot { it.key == row.key } }
                    _sessions.update { it.withInboxRow(current ?: row) }
                }
            }
            if (glanceResult != null && (action == InboxAction.READ || action == InboxAction.ARCHIVE)) {
                glance.markRead(glanceResult)
            }
        }
        return true
    }

    suspend fun renameSession(session: OpenClawSession, title: String): Result<Unit> {
        val label = title.trim()
        val demo = _connectionState.value.isDemoMode && session.key.startsWith("demo:")
        if ((!session.isDashboardChat && !demo) || session.sessionId.isBlank() || label.length !in 1..512 ||
            label.any { it.isISOControl() } || _sessions.value.none {
                it.key == session.key && it.sessionId == session.sessionId && it.label == session.label
            }
        ) return Result.failure(IllegalArgumentException("Conversation changed or title is invalid"))
        val source = socket
        if (!demo) {
            rpc("sessions.patch", buildJsonObject {
                put("key", session.key)
                put("expectedSessionId", session.sessionId)
                put("label", label)
            }).getOrElse { return Result.failure(it) }
        }
        _sessions.update { rows ->
            rows.map {
                if (socket === source && it.key == session.key && it.sessionId == session.sessionId && it.label == session.label)
                    it.copy(label = label) else it
            }
        }
        return Result.success(Unit)
    }

    suspend fun createSession(agentId: String, label: String = ""): Result<OpenClawSession> {
        if (_connectionState.value.isDemoMode) {
            val session = OpenClawSession(
                key = "demo:$agentId:${UUID.randomUUID().toString().take(6)}",
                sessionId = UUID.randomUUID().toString(),
                agentId = agentId,
                label = label.ifBlank { "New conversation" },
                updatedAtMs = System.currentTimeMillis()
            )
            _sessions.update { listOf(session) + it }
            return Result.success(session)
        }

        val params = buildJsonObject {
            put("agentId", agentId)
            if (label.isNotBlank()) put("label", label)
        }
        return rpc("sessions.create", params).mapCatching { payload ->
            val entry = payload["entry"] as? JsonObject ?: payload
            val key = requireNotNull(payload.string("key")?.takeIf { it.isNotBlank() }) { "Missing session key" }
            val session = OpenClawSession(
                key = key,
                sessionId = payload.string("sessionId") ?: entry.string("sessionId").orEmpty(),
                agentId = agentId,
                label = entry.string("label") ?: label,
                topic = entry.sessionTopic(key.contains(":dashboard:")).orEmpty(),
                updatedAtMs = (entry["updatedAt"] as? JsonPrimitive)?.longOrNull ?: 0L
            )
            _sessions.update { rows ->
                val published = rows.firstOrNull { it.key == key && it.sessionId == session.sessionId }
                listOf(published ?: session) + rows.filterNot { it.key == key }
            }
            session
        }
    }

    suspend fun loadHistory(sessionKey: String): Result<List<OpenClawMessage>> {
        if (_connectionState.value.isDemoMode) {
            return Result.success(_messagesBySession.value[sessionKey].orEmpty())
        }
        val source = socket
        val before = _messagesBySession.value[sessionKey]
        val active = watch
        val fragment = _interrupted.value?.takeIf { it.key == sessionKey }
        val sessionId = _sessions.value.firstOrNull { it.key == sessionKey }?.sessionId
        if (sessionKey.isHouseholdTelegram && source != null && viewerId == null) {
            val profile = request(source, "users.self", buildJsonObject {}).getOrNull()?.get("profile") as? JsonObject
            if (socket !== source) return Result.failure(IllegalStateException("Connection changed"))
            viewerId = profile?.string("id")
        }
        return rpc("chat.history", buildJsonObject { put("sessionKey", sessionKey) }).map { payload ->
            val arr = payload["messages"]?.jsonArray ?: JsonArray(emptyList())
            val msgs = arr.flatMapIndexed { idx, el ->
                (el as? JsonObject)?.let { chatRows(it, "$sessionKey-$idx", viewerId = viewerId) }.orEmpty()
            }.distinctBy { it.id }.groupToolRows()
            synchronized(this) {
                if (source !== socket || watch !== active ||
                    _sessions.value.firstOrNull { it.key == sessionKey }?.sessionId != sessionId
                ) return@map msgs
                if (msgs.isEmpty() && (fragment != null || sessionKey in _streamingBySession.value)) return@map msgs
                _messagesBySession.update { rows ->
                    if (rows[sessionKey] !== before) return@map msgs
                    rows + (sessionKey to msgs)
                }
                if (fragment != null && fragment.supersededBy(msgs)) _interrupted.compareAndSet(fragment, null)
            }
            msgs
        }
    }

    suspend fun sendMessage(
        agentId: String,
        sessionKey: String?,
        text: String,
        expectedSessionId: String? = null
    ): Result<String> {
        if (sessionKey.isHouseholdTelegram) {
            return Result.failure(IllegalStateException("Open Rosie’s group to confirm a Telegram post."))
        }
        return sendTurn(agentId, sessionKey, text, expectedSessionId, null)
    }

    internal suspend fun shareWithGroup(confirmation: GroupConfirmation): Result<String> =
        sendTurn("household-group", confirmation.key, confirmation.text, confirmation.sessionId, confirmation)

    internal suspend fun sendPrivateFile(text: String, file: com.zeitlinfamily.openclawlauncher.data.openclaw.SharedFile): Result<String> {
        val source = socket
        val viewer = profileForWork()
        if (viewer == null || source == null || socket !== source || connectionState.value.isDemoMode) {
            return Result.failure(IllegalStateException("Sign in to your private chat before sharing files."))
        }
        return sendTurn("owner", null, text, null, null, file)
    }

    private suspend fun sendTurn(
        agentId: String,
        sessionKey: String?,
        text: String,
        expectedSessionId: String?,
        group: GroupConfirmation?,
        file: com.zeitlinfamily.openclawlauncher.data.openclaw.SharedFile? = null
    ): Result<String> {
        if (expectedSessionId != null && _sessions.value.none {
                it.key == sessionKey && it.agentId == agentId && it.sessionId == expectedSessionId
            }
        ) return Result.failure(IllegalStateException("Conversation changed. Check the chat before sending."))
        val source = socket
        if (_connectionState.value.status != GatewayConnectionStatus.CONNECTED || _connectionState.value.syncingSessions) {
            return Result.failure(IllegalStateException("OpenClaw is reconnecting"))
        }
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return Result.failure(IllegalArgumentException("Empty message"))

        // The router resolves explicit mentions. Never attach a blank draft to a
        // different thread just because it appeared at the top of the list.
        val created = if (sessionKey == null) createSession(agentId).getOrElse { return Result.failure(it) } else null
        val targetKey = sessionKey ?: requireNotNull(created).key
        if (file != null && (created == null || !created.isDashboardChat || created.sessionId.isBlank() ||
                created.agentId != "owner" || source == null || socket !== source || group != null)) {
            return Result.failure(IllegalStateException("Couldn’t verify the new private thread. File not sent."))
        }

        val requestId = UUID.randomUUID().toString()
        val peer = if (group == null) null else {
            if (source == null || group.feedId != connectionState.value.feedId || !connectionState.value.canPinReplyRoute ||
                connectionState.value.isDemoMode
            ) return Result.failure(IllegalStateException("Can’t verify Telegram access. Nothing was sent."))
            if (!trimmed.isGroupText()) {
                return Result.failure(IllegalArgumentException(GROUP_TEXT_HINT))
            }
            val to = readSessions(source, includePreviews = false).getOrNull()
                ?.verifiedGroup(targetKey, expectedSessionId)?.telegramGroupId
                ?: return Result.failure(IllegalStateException("Can’t verify the Telegram group. Nothing was sent."))
            // chat.send delivers the answer only. Wait for Telegram to acknowledge the
            // question before starting the turn. Never retry an uncertain external post.
            // message.action returns the exact Telegram chat ID and does not inject a
            // second copy into Rosie's context as an outbound automation result.
            val posted = request(source, "message.action", buildJsonObject {
                put("action", "send")
                put("channel", "telegram")
                put("accountId", "group")
                put("sessionKey", targetKey)
                put("params", buildJsonObject {
                    put("target", to)
                    put("message", GHOST_POST + trimmed)
                })
                put("idempotencyKey", group.postId)
            }, expectedSessionId).getOrNull()
            if (posted?.string("ok") != "true" || (posted.string("messageId")?.toLongOrNull() ?: 0) <= 0 ||
                posted.string("chatId") != to
            ) return Result.failure(IllegalStateException("Post unconfirmed. Check Telegram before sending again."))
            if (socket !== source || connectionState.value.feedId != group.feedId) return Result.failure(GroupAlreadyPosted())
            to
        }
        val user = OpenClawMessage(requestId, MessageRole.USER, trimmed, mine = true)
        val waiting = LiveReply()
        _interrupted.update { it?.takeUnless { fragment -> fragment.key == targetKey } }
        _streamingBySession.update { it + (targetKey to waiting) }
        appendMessage(targetKey, user)

        if (_connectionState.value.isDemoMode) {
            val agent = _agents.value.firstOrNull { it.id == agentId } ?: HouseholdRoster.enrich(agentId)
            demoJobs[targetKey] = scope.launch {
                delay(650)
                val reply = "[${agent.displayName} — Demo Mode] Received: \"$trimmed\". Connect your OpenClaw Gateway in Settings to send live requests."
                for (end in 12 until reply.length step 12) {
                    _streamingBySession.update { it + (targetKey to LiveReply(text = reply.take(end))) }
                    delay(70)
                }
                appendMessage(targetKey, OpenClawMessage(UUID.randomUUID().toString(), MessageRole.ASSISTANT, reply))
                _streamingBySession.update { it - targetKey }
                demoJobs.remove(targetKey)
            }
            return Result.success(targetKey)
        }

        val params = buildJsonObject {
            put("sessionKey", targetKey)
            put("message", trimmed)
            put("deliver", peer != null)
            if (file != null) {
                put("sessionId", requireNotNull(created).sessionId)
                put("attachments", JsonArray(listOf(file.wire())))
            }
            if (peer != null) {
                put("originatingChannel", "telegram")
                put("originatingAccountId", "group")
                put("originatingTo", "telegram:$peer")
            }
            put("idempotencyKey", requestId)
        }
        monitorReply(targetKey)
        val sent = if (source == null) Result.failure(IllegalStateException("Connection changed"))
            else request(source, "chat.send", params, expectedSessionId)
        sent.onFailure {
            _streamingBySession.update { if (it[targetKey] === waiting) it - targetKey else it }
            _messagesBySession.update { rows ->
                if (targetKey in rows) rows + (targetKey to rows[targetKey].orEmpty().filterNot { it.id == requestId }) else rows
            }
            transcriptChanged(targetKey)
        }
        if (peer != null && sent.isFailure) return Result.failure(GroupAlreadyPosted())
        return sent.map { targetKey }
    }

    suspend fun abortChat(sessionKey: String): Result<Unit> {
        demoJobs.remove(sessionKey)?.cancel()
        if (_connectionState.value.isDemoMode) {
            _streamingBySession.update { it - sessionKey }
            return Result.success(Unit)
        }
        val run = _streamingBySession.value[sessionKey]
        return rpc("chat.abort", buildJsonObject {
            put("sessionKey", sessionKey)
            run?.runId?.let { put("runId", it) }
        }).map {
            _streamingBySession.update { if (it[sessionKey]?.runId == run?.runId) it - sessionKey else it }
            transcriptChanged(sessionKey)
        }
    }

    suspend fun refreshPendingApprovals(): Result<List<ExecApprovalRequest>> {
        if (_connectionState.value.isDemoMode) return Result.success(_pendingApprovals.value)
        return rpc("exec.approval.list").map { payload ->
            val arr = payload["approvals"]?.jsonArray
                ?: payload["pending"]?.jsonArray
                ?: payload["items"]?.jsonArray
                ?: JsonArray(emptyList())
            val parsed = arr.mapNotNull { el ->
                (el as? JsonObject)?.let { parseApprovalItem(it, "exec") }
            }
            _pendingApprovals.value = parsed
            parsed
        }
    }

    suspend fun resolveApproval(
        approval: ExecApprovalRequest,
        decision: ExecApprovalDecision
    ): Result<Unit> {
        if (_connectionState.value.isDemoMode) {
            _pendingApprovals.update { it.filterNot { item -> item.id == approval.id } }
            return Result.success(Unit)
        }
        val method = when (approval.kind) {
            "system-agent" -> "approval.resolve"
            "plugin" -> "plugin.approval.resolve"
            else -> "exec.approval.resolve"
        }
        val params = buildJsonObject {
            put("id", approval.id)
            put("decision", decision.wireValue)
            if (approval.kind == "system-agent") {
                put("kind", "system-agent")
            }
        }
        return rpc(method, params).map {
            _pendingApprovals.update { it.filterNot { item -> item.id == approval.id } }
            Unit
        }
    }

    private fun parseApprovalItem(obj: JsonObject, defaultKind: String): ExecApprovalRequest? {
        val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return null
        val req = obj["request"] as? JsonObject ?: obj
        val command = req["command"]?.jsonPrimitive?.contentOrNull
            ?: req["pluginTitle"]?.jsonPrimitive?.contentOrNull
            ?: obj["title"]?.jsonPrimitive?.contentOrNull
            ?: return null
        val allowed = req["allowedDecisions"]?.jsonArray
            ?.mapNotNull { el ->
                val raw = el.jsonPrimitive.contentOrNull
                ExecApprovalDecision.entries.firstOrNull { it.wireValue == raw }
            }
            ?.takeIf { it.isNotEmpty() }
            ?: listOf(
                ExecApprovalDecision.ALLOW_ONCE,
                ExecApprovalDecision.ALLOW_ALWAYS,
                ExecApprovalDecision.DENY
            )
        return ExecApprovalRequest(
            id = id,
            kind = obj["kind"]?.jsonPrimitive?.contentOrNull ?: defaultKind,
            command = command,
            agentId = req["agentId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            nodeId = req["nodeId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            cwd = req["cwd"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            sessionKey = obj["sourceSessionKey"]?.jsonPrimitive?.contentOrNull
                ?: req["sessionKey"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            expiresAtMs = obj["expiresAtMs"]?.jsonPrimitive?.longOrNull ?: 0L,
            sessionId = if (obj["sourceSessionKey"] != null) obj.string("sourceSessionId").orEmpty()
                else req.string("sessionId").orEmpty(),
            allowedDecisions = allowed
        )
    }

    private fun appendMessage(sessionKey: String, message: OpenClawMessage) {
        _messagesBySession.update { map ->
            val rows = map[sessionKey].orEmpty().filterNot { it.id == message.id } + message
            map + (sessionKey to if (message.role == MessageRole.TOOL) rows.groupToolRows() else rows)
        }
    }

    private fun failPending(reason: String) {
        val active = watch
        val partial = active?.let { _streamingBySession.value[it.key]?.text }
        if (shouldReconnect && active != null && active.sessionId.isNotBlank() &&
            !partial.isNullOrBlank() && !isToolPreview(partial)
        ) {
            val last = _messagesBySession.value[active.key]?.lastOrNull { it.role == MessageRole.ASSISTANT }
            _interrupted.value = InterruptedReply(active.key, active.sessionId, partial, last?.messageId, last?.text)
        }
        active?.changes?.close()
        watch = null
        viewerId = null
        typingExpiry?.cancel()
        _typingActor.value = null
        _reactions.value = emptyMap()
        endJobs.values.forEach { it.cancel() }
        endJobs.clear()
        demoJobs.values.forEach { it.cancel() }
        demoJobs.clear()
        _streamingBySession.value = emptyMap()
        val err = IllegalStateException(reason)
        pending.values.forEach { it.completeExceptionally(err) }
        pending.clear()
    }

    companion object {
        fun originFromWebSocketUrl(wsUrl: String): String? {
            val httpUrl = wsUrl.trim()
                .replaceFirst("wss://", "https://", ignoreCase = true)
                .replaceFirst("ws://", "http://", ignoreCase = true)
            val parsed = runCatching { java.net.URI(httpUrl) }.getOrNull() ?: return null
            val scheme = parsed.scheme?.lowercase() ?: return null
            val authority = parsed.rawAuthority?.takeIf { it.isNotBlank() } ?: return null
            if (scheme != "http" && scheme != "https") return null
            return "$scheme://$authority"
        }

        fun normalizeWebSocketUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return ""
            return when {
                trimmed.startsWith("wss://", ignoreCase = true) -> trimmed
                trimmed.startsWith("ws://", ignoreCase = true) -> trimmed
                trimmed.startsWith("https://", ignoreCase = true) -> "wss://" + trimmed.removePrefix("https://")
                trimmed.startsWith("http://", ignoreCase = true) -> "ws://" + trimmed.removePrefix("http://")
                else -> "wss://$trimmed"
            }
        }

        fun extractTextFromPayload(payload: JsonObject): String {
            payload.string("text")?.let { if (it.isNotEmpty()) return it }
            val msgObj = payload["message"] as? JsonObject
            if (msgObj != null) {
                extractTextFromContent(msgObj["content"]).let { if (it.isNotEmpty()) return it }
                msgObj.string("text")?.let { if (it.isNotEmpty()) return it }
            }
            return payload.string("deltaText") ?: payload.string("delta").orEmpty()
        }

        fun extractTextFromContent(content: JsonElement?): String {
            if (content == null) return ""
            if (content is JsonPrimitive) return content.contentOrNull.orEmpty()
            if (content is JsonArray) {
                return content.mapNotNull { item ->
                    val obj = item as? JsonObject ?: return@mapNotNull null
                    if (obj.string("type") in listOf("text", "output_text", null)) {
                        obj.string("text")
                    } else null
                }.joinToString("\n")
            }
            return ""
        }
    }
}
