package com.zeitlinfamily.openclawlauncher.data.openclaw

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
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

/**
 * Native OpenClaw Gateway WebSocket RPC client (protocol v3/v4).
 *
 * Implements the challenge-response connect handshake, RPC request/response multiplexing,
 * agent/session discovery, chat history loading, and streaming chat replies.
 */
class OpenClawGatewayClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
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

    @Volatile
    var onAuthFailure: ((httpCode: Int) -> Unit)? = null

    private val _connectionState = MutableStateFlow(GatewayConnectionState())
    val connectionState: StateFlow<GatewayConnectionState> = _connectionState.asStateFlow()

    private val _agents = MutableStateFlow(HouseholdRoster.defaultAgents.take(9))
    val agents: StateFlow<List<OpenClawAgent>> = _agents.asStateFlow()

    private val _sessions = MutableStateFlow<List<OpenClawSession>>(emptyList())
    val sessions: StateFlow<List<OpenClawSession>> = _sessions.asStateFlow()

    private val _messagesBySession = MutableStateFlow<Map<String, List<OpenClawMessage>>>(emptyMap())
    val messagesBySession: StateFlow<Map<String, List<OpenClawMessage>>> = _messagesBySession.asStateFlow()

    private val _streamingBySession = MutableStateFlow<Map<String, String>>(emptyMap())
    val streamingBySession: StateFlow<Map<String, String>> = _streamingBySession.asStateFlow()

    private val _pendingApprovals = MutableStateFlow<List<ExecApprovalRequest>>(emptyList())
    val pendingApprovals: StateFlow<List<ExecApprovalRequest>> = _pendingApprovals.asStateFlow()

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
        _sessions.value = demoSessions
        _messagesBySession.value = mapOf(
            "demo:owner:main" to listOf(
                OpenClawMessage(
                    id = "demo-1",
                    role = MessageRole.ASSISTANT,
                    text = "Space Ghost online in preview mode. Configure your OpenClaw Gateway URL and credentials in Settings to connect live to claw.zeitlinfamily.com or your Tailscale/LAN endpoint."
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
        if (clearState) {
            currentCredential = ""
            _agents.value = HouseholdRoster.defaultAgents.take(9)
            _sessions.value = emptyList()
            _messagesBySession.value = emptyMap()
            _streamingBySession.value = emptyMap()
            _pendingApprovals.value = emptyList()
            _connectionState.value = GatewayConnectionState(
                status = GatewayConnectionStatus.DISCONNECTED,
                detail = "Disconnected"
            )
        }
    }

    internal fun requireSignIn(detail: String = "Sign in again") {
        disconnect(clearState = true)
        _connectionState.value = GatewayConnectionState(
            status = GatewayConnectionStatus.ERROR,
            detail = detail,
            requiresSignIn = true
        )
    }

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
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (socket !== webSocket) return
                // Wait for connect.challenge; some older gateways accept immediate connect if no challenge arrives.
                scope.launch {
                    delay(1200)
                    if (_connectionState.value.status == GatewayConnectionStatus.CONNECTING && socket === webSocket) {
                        sendConnectFrame(webSocket, nonce = null)
                    }
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (socket !== webSocket) return
                handleIncomingFrame(webSocket, text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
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

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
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
        })
    }

    private fun scheduleReconnect() {
        if (!shouldReconnect) return
        reconnectJob?.cancel()
        val backoffMs = minOf(30_000L, 1_500L * (1L shl minOf(reconnectAttempt, 4)))
        reconnectAttempt++
        reconnectJob = scope.launch {
            delay(backoffMs)
            if (shouldReconnect) openSocket()
        }
    }

    private fun handleIncomingFrame(webSocket: WebSocket, raw: String) {
        val frame = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return
        val type = frame["type"]?.jsonPrimitive?.contentOrNull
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
                    reconnectAttempt = 0
                    val payload = frame["payload"]?.jsonObject
                    val proto = payload?.get("protocol")?.jsonPrimitive?.intOrNull ?: 4
                    _connectionState.value = GatewayConnectionState(
                        status = GatewayConnectionStatus.CONNECTED,
                        detail = "Connected",
                        protocolVersion = proto,
                        isDemoMode = false
                    )
                    titleRefreshJob?.cancel()
                    val updates = Channel<Unit>(Channel.CONFLATED)
                    titleRefresh = updates
                    titleRefreshJob = scope.launch {
                        // Subscribe before reading the snapshot. Older gateways may reject this request.
                        rpc("sessions.subscribe", buildJsonObject { put("includeMessageBodies", false) })
                        if (socket !== webSocket) return@launch
                        refreshSessions()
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

    private fun handleGatewayEvent(event: String, payload: JsonObject) {
        when (event) {
            "sessions.changed" -> {
                val snapshot = payload["session"] as? JsonObject ?: payload
                val key = payload.string("sessionKey") ?: snapshot.string("key") ?: return
                val known = _sessions.value.any { it.key == key }
                _sessions.update { rows -> rows.map { if (it.key == key) it.withTitleEvent(payload) else it } }
                // New web threads and sparse patch events need the authorized list projection.
                if (key.contains(":dashboard:") && payload.string("reason") in setOf("patch", "create", "new", "chat.title") &&
                    (!known || ("label" !in snapshot && "displayName" !in snapshot))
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
        if (!event.startsWith("chat") && event != "agent") return
        val sessionKey = payload["sessionKey"]?.jsonPrimitive?.contentOrNull ?: return
        val state = payload["state"]?.jsonPrimitive?.contentOrNull ?: event.substringAfter('.', "")

        val message = payload["message"] as? JsonObject
        if (payload.isToolRecord() || message?.isToolRecord() == true) {
            if (event.startsWith("chat") && state in setOf("final", "done", "completed", "aborted", "error")) {
                _streamingBySession.update { it - sessionKey }
            }
            val tool = message?.takeIf { it.isToolRecord() } ?: (payload["data"] as? JsonObject) ?: payload
            val name = tool.toolLabel()
            val last = _messagesBySession.value[sessionKey]?.lastOrNull()
            if (last?.role != MessageRole.TOOL || name.isNotBlank() && name !in last.text.split(", ")) {
                appendMessage(sessionKey, OpenClawMessage(
                    id = UUID.randomUUID().toString(),
                    role = MessageRole.TOOL,
                    text = name
                ))
            }
            return
        }
        val deltaText = extractTextFromPayload(payload)
        when (state) {
            "delta", "chunk", "streaming" -> {
                if (deltaText.isNotEmpty()) {
                    _streamingBySession.update { map ->
                        val prev = map[sessionKey].orEmpty()
                        // OpenClaw chat events can carry either cumulative text or incremental deltas
                        val updated = if (deltaText.startsWith(prev) && prev.isNotEmpty()) deltaText else prev + deltaText
                        map + (sessionKey to updated)
                    }
                }
            }
            "final", "done", "completed" -> {
                val finalText = deltaText.ifBlank { _streamingBySession.value[sessionKey].orEmpty() }
                _streamingBySession.update { it - sessionKey }
                val rows = chatRows(message ?: JsonObject(emptyMap()), UUID.randomUUID().toString(), finalText)
                if (rows.isEmpty()) {
                    scope.launch { loadHistory(sessionKey) }
                } else {
                    rows.forEach { appendMessage(sessionKey, it.copy(id = UUID.randomUUID().toString())) }
                }
            }
            "error", "aborted" -> {
                _streamingBySession.update { it - sessionKey }
                val errText = payload["errorMessage"]?.jsonPrimitive?.contentOrNull
                    ?: payload.string("message")
                    ?: "Run $state"
                appendMessage(
                    sessionKey,
                    OpenClawMessage(
                        id = UUID.randomUUID().toString(),
                        role = MessageRole.SYSTEM,
                        text = errText
                    )
                )
            }
        }
    }

    suspend fun rpc(method: String, params: JsonObject = buildJsonObject {}): Result<JsonObject> {
        if (_connectionState.value.status != GatewayConnectionStatus.CONNECTED) {
            return Result.failure(IllegalStateException("OpenClaw is reconnecting"))
        }
        val activeSocket = socket
            ?: return Result.failure(IllegalStateException("Not connected to OpenClaw Gateway"))

        val id = "rpc-${reqCounter.incrementAndGet()}"
        val deferred = CompletableDeferred<JsonObject>()
        pending[id] = deferred

        val req = buildJsonObject {
            put("type", "req")
            put("id", id)
            put("method", method)
            put("params", params)
        }
        if (!activeSocket.send(req.toString())) {
            pending.remove(id)
            return Result.failure(IllegalStateException("WebSocket send failed"))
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
        return rpc("agents.list").map { payload ->
            val arr = payload["agents"]?.jsonArray ?: JsonArray(emptyList())
            val parsed = arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val name = obj["name"]?.jsonPrimitive?.contentOrNull
                val desc = obj["description"]?.jsonPrimitive?.contentOrNull
                val prompts = obj["recommendedPrompts"]?.jsonArray
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                    ?: emptyList()
                HouseholdRoster.enrich(id, name, desc, prompts)
            }
            if (parsed.isNotEmpty()) {
                _agents.value = parsed
            }
            _agents.value
        }
    }

    suspend fun refreshSessions(includePreviews: Boolean = false): Result<List<OpenClawSession>> {
        if (_connectionState.value.isDemoMode) return Result.success(_sessions.value)
        val source = socket
        val before = _sessions.value.associateBy { it.key }
        // Include native titles on the first render. Only Activity needs message previews.
        val basic = buildJsonObject { put("limit", 40) }
        val params = buildJsonObject {
            put("limit", 40)
            put("includeDerivedTitles", true)
            if (includePreviews) put("includeLastMessage", true)
        }
        val response = rpc("sessions.list", params)
        val error = response.exceptionOrNull()?.message.orEmpty()
        val unsupported = error.contains("invalid params", true) || error.contains("unexpected property", true) ||
            error.contains("invalid sessions.list params", true)
        val sessions = if (unsupported) rpc("sessions.list", basic) else response
        return sessions.map { payload ->
            val arr = payload["sessions"]?.jsonArray ?: JsonArray(emptyList())
            val parsed = arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val key = obj["key"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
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
                    pinned = obj["pinned"]?.jsonPrimitive?.booleanOrNull == true,
                    topic = obj.sessionTopic(dashboard).orEmpty(),
                    preview = obj.string("lastMessagePreview")?.take(480)
                        ?: before[key]?.takeIf { it.sessionId == obj.string("sessionId") }?.preview.orEmpty()
                )
            }
            _sessions.update { current ->
                if (source !== socket) return@update current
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
            _sessions.value
        }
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
        return rpc("chat.history", buildJsonObject { put("sessionKey", sessionKey) }).map { payload ->
            val arr = payload["messages"]?.jsonArray ?: JsonArray(emptyList())
            val msgs = arr.flatMapIndexed { idx, el ->
                (el as? JsonObject)?.let { chatRows(it, "$sessionKey-$idx") }.orEmpty()
            }.groupToolRows()
            _messagesBySession.update { it + (sessionKey to msgs) }
            msgs
        }
    }

    suspend fun sendMessage(
        agentId: String,
        sessionKey: String?,
        text: String
    ): Result<String> {
        if (_connectionState.value.status != GatewayConnectionStatus.CONNECTED) {
            return Result.failure(IllegalStateException("OpenClaw is reconnecting"))
        }
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return Result.failure(IllegalArgumentException("Empty message"))

        // The router resolves explicit mentions. Never attach a blank draft to a
        // different thread just because it appeared at the top of the list.
        val targetKey = sessionKey ?: createSession(agentId).getOrElse { return Result.failure(it) }.key

        appendMessage(
            targetKey,
            OpenClawMessage(
                id = UUID.randomUUID().toString(),
                role = MessageRole.USER,
                text = trimmed
            )
        )

        if (_connectionState.value.isDemoMode) {
            val agent = _agents.value.firstOrNull { it.id == agentId } ?: HouseholdRoster.enrich(agentId)
            scope.launch {
                _streamingBySession.update { it + (targetKey to "Thinking...") }
                delay(450)
                _streamingBySession.update { it - targetKey }
                appendMessage(
                    targetKey,
                    OpenClawMessage(
                        id = UUID.randomUUID().toString(),
                        role = MessageRole.ASSISTANT,
                        text = "[${agent.displayName} — Demo Mode] Received: \"$trimmed\". Connect your OpenClaw Gateway in Settings to send live requests."
                    )
                )
            }
            return Result.success(targetKey)
        }

        val params = buildJsonObject {
            put("sessionKey", targetKey)
            put("message", trimmed)
            put("deliver", false)
            put("idempotencyKey", UUID.randomUUID().toString())
        }
        return rpc("chat.send", params).map { targetKey }
    }

    suspend fun abortChat(sessionKey: String): Result<Unit> {
        _streamingBySession.update { it - sessionKey }
        if (_connectionState.value.isDemoMode) return Result.success(Unit)
        return rpc("chat.abort", buildJsonObject { put("sessionKey", sessionKey) }).map { Unit }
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
            allowedDecisions = allowed
        )
    }

    private fun appendMessage(sessionKey: String, message: OpenClawMessage) {
        _messagesBySession.update { map ->
            val rows = map[sessionKey].orEmpty() + message
            map + (sessionKey to if (message.role == MessageRole.TOOL) rows.groupToolRows() else rows)
        }
    }

    private fun failPending(reason: String) {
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
            payload.string("delta")?.let { if (it.isNotEmpty()) return it }
            payload.string("text")?.let { if (it.isNotEmpty()) return it }
            val msgObj = payload["message"] as? JsonObject
            if (msgObj != null) {
                extractTextFromContent(msgObj["content"]).let { if (it.isNotEmpty()) return it }
                msgObj.string("text")?.let { if (it.isNotEmpty()) return it }
            }
            return ""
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
