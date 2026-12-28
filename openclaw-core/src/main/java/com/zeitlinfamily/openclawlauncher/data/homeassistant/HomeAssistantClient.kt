package com.zeitlinfamily.openclawlauncher.data.homeassistant

import com.zeitlinfamily.openclawlauncher.data.SocketRetry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
import kotlin.math.roundToInt

/**
 * Native Home Assistant WebSocket API client (/api/websocket).
 *
 * Maintains live entity state via state_changed subscriptions, area mapping,
 * domain-aware service calls, todo/grocery lists, and HA Assist conversation/process.
 */
class HomeAssistantClient(
    private val httpClient: WebSocket.Factory = OkHttpClient.Builder()
        .pingInterval(25, TimeUnit.SECONDS)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val msgCounter = AtomicInteger(0)
    private class Pending(val type: String, val result: CompletableDeferred<JsonObject>)
    private val pending = ConcurrentHashMap<Int, Pending>()

    @Volatile
    private var socket: WebSocket? = null
    private var reconnectJob: Job? = null
    private var currentBaseUrl: String = ""
    private var currentToken: String = ""
    @Volatile
    private var shouldReconnect: Boolean = false
    private var reconnectAttempt: Int = 0

    @Volatile
    internal var lastUpdateMs: Long? = null
        private set

    @Volatile
    var onAuthInvalid: (() -> Unit)? = null

    private var areaById: Map<String, String> = emptyMap()
    private var areaByEntityId: Map<String, String> = emptyMap()

    // Match the lifetime of account data, including a new sign-in on the same server.
    private val _accountGeneration = MutableStateFlow(0)
    internal val accountGeneration = _accountGeneration.asStateFlow()

    private val _connectionState = MutableStateFlow(HaConnectionState())
    val connectionState: StateFlow<HaConnectionState> = _connectionState.asStateFlow()

    private val _entities = MutableStateFlow<Map<String, HaEntity>>(emptyMap())
    val entities: StateFlow<Map<String, HaEntity>> = _entities.asStateFlow()

    private val _summary = MutableStateFlow(HomeSummary())
    val summary: StateFlow<HomeSummary> = _summary.asStateFlow()

    private val _todoItems = MutableStateFlow<Map<String, List<HaTodoItem>>>(emptyMap())
    val todoItems: StateFlow<Map<String, List<HaTodoItem>>> = _todoItems.asStateFlow()

    @Synchronized
    fun enableDemoMode() {
        disconnect(clearState = false)
        val demoEntities = listOf(
            HaEntity("light.landscape", "on", "Landscape Lights", areaName = "Exterior", brightnessPct = 80),
            HaEntity("light.driveway", "off", "Driveway", areaName = "Exterior"),
            HaEntity("light.back_patio_string_lights", "on", "Back Patio Strings", areaName = "Patio", brightnessPct = 65),
            HaEntity("light.living_room", "on", "Living Room", areaName = "Living Room", brightnessPct = 55),
            HaEntity("light.kitchen", "off", "Kitchen", areaName = "Kitchen"),
            HaEntity("climate.main_floor", "heat", "Main Floor Thermostat", areaName = "Living Room", currentTemp = 69.0, targetTemp = 70.0, hvacAction = "idle"),
            HaEntity("lock.front_door", "locked", "Front Door", areaName = "Entry"),
            HaEntity("binary_sensor.back_door", "off", "Back Door", areaName = "Kitchen", deviceClass = "door"),
            HaEntity("binary_sensor.patio_door", "off", "Patio Door", areaName = "Patio", deviceClass = "door"),
            HaEntity(GARAGE_COVER, "open", "Garage Door 1", areaName = "Garage", deviceClass = "garage", supportsClose = true),
            HaEntity(
                "group.exterior_doors", "on", "Exterior Doors",
                groupMembers = listOf("binary_sensor.back_door", "binary_sensor.patio_door", GARAGE_COVER)
            ),
            HaEntity("vacuum.roborock_qrevo_curv", "docked", "Roborock", areaName = "Main Floor", batteryLevel = 100),
            HaEntity(LIVING_ROOM_TV, "off", "Living Room TV", areaName = "Living Room"),
            HaEntity("sensor.washing_machine_status", "Idle", "Washing Machine", areaName = "Laundry"),
            HaEntity("sensor.tonights_dinner", "Tacos & Elote", "Tonight's Dinner", areaName = "Kitchen"),
            HaEntity("script.morning_lights", "off", "Morning Lights", areaName = "Main Floor"),
            HaEntity("switch.smart_plug_2", "on", "Entry lamp", areaName = "Entry"),
            HaEntity("light.string_lights", "off", "Sun room lights", areaName = "Sun Room"),
            HaEntity("camera.front_porch_live", "idle", "Front porch"),
            HaEntity("camera.driveway_live", "idle", "Driveway"),
            HaEntity(HOUSE_GOODNIGHT, "off", "Goodnight", areaName = "Main Floor"),
            HaEntity("weather.home", "partlycloudy", "Home", weatherReading = "46°F"),
            HaEntity("todo.groceries", "3", "Groceries", areaName = "Kitchen")
        ).associateBy { it.entityId }

        _entities.value = demoEntities
        _summary.value = computeSummary(demoEntities)
        _todoItems.value = mapOf(
            "todo.groceries" to listOf(
                HaTodoItem("1", "Whole milk", "needs_action"),
                HaTodoItem("2", "Sourdough bread", "needs_action"),
                HaTodoItem("3", "Avocados", "needs_action")
            )
        )
        _connectionState.value = HaConnectionState(
            status = HaConnectionStatus.CONNECTED,
            detail = "Demo preview",
            haVersion = "2026.12",
            isDemoMode = true
        )
    }

    @Synchronized
    fun connect(baseUrl: String, accessToken: String) {
        val cleanUrl = baseUrl.trim().trimEnd('/')
        if (cleanUrl.isBlank() || accessToken.isBlank()) {
            requireSignIn(if (cleanUrl.isBlank()) "HA URL not set" else "Sign-in required")
            return
        }
        currentBaseUrl = cleanUrl
        currentToken = accessToken.trim()
        shouldReconnect = true
        reconnectAttempt = 0
        openSocket()
    }

    @Synchronized
    fun disconnect(clearState: Boolean = false) {
        shouldReconnect = false
        reconnectJob?.cancel()
        reconnectJob = null
        val oldSocket = socket
        socket = null
        oldSocket?.close(1000, "Client disconnect")
        failPending("Disconnected")
        if (clearState) {
            lastUpdateMs = null
            _accountGeneration.update { it + 1 }
            currentToken = ""
            _entities.value = emptyMap()
            _summary.value = HomeSummary()
            _todoItems.value = emptyMap()
            _connectionState.value = HaConnectionState(
                status = HaConnectionStatus.DISCONNECTED,
                detail = "Disconnected"
            )
        }
    }

    @Synchronized
    internal fun requireSignIn(detail: String = "Sign in again") {
        disconnect(clearState = true)
        _connectionState.value = HaConnectionState(
            status = HaConnectionStatus.ERROR,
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
        val wsUrl = toWebSocketEndpoint(currentBaseUrl)
        _connectionState.value = HaConnectionState(
            status = HaConnectionStatus.CONNECTING,
            detail = "Connecting to $wsUrl"
        )

        val request = Request.Builder().url(wsUrl).build()
        socket = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                // A fast server can speak before newWebSocket returns. Check socket identity
                // only under the same lock that publishes it in openSocket.
                val frame = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
                synchronized(this@HomeAssistantClient) {
                    if (socket !== webSocket) return
                    handleMessage(webSocket, frame)
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                synchronized(this@HomeAssistantClient) {
                    if (socket !== webSocket) return
                    socket = null
                    val code = response?.code
                    val msg = code?.let { "HTTP $it" } ?: (t.message ?: "Connection failed")
                    failPending(msg)
                    _connectionState.value = HaConnectionState(
                        status = HaConnectionStatus.ERROR,
                        detail = if (code == 401 || code == 403) "Checking sign-in…" else "Reconnecting…"
                    )
                    if (code == 401 || code == 403) {
                        shouldReconnect = false
                        reconnectJob?.cancel()
                        onAuthInvalid?.invoke() ?: requireSignIn()
                    } else {
                        scheduleReconnect()
                    }
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                synchronized(this@HomeAssistantClient) {
                    if (socket !== webSocket) return
                    socket = null
                    failPending("Closed: $reason")
                    if (shouldReconnect) {
                        _connectionState.value = HaConnectionState(
                            status = HaConnectionStatus.DISCONNECTED,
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
            synchronized(this@HomeAssistantClient) {
                if (!isActive || !shouldReconnect || socket !== opening ||
                    _connectionState.value.status != HaConnectionStatus.CONNECTING
                ) return@launch
                socket = null
                opening?.cancel()
                failPending("Connection timed out")
                _connectionState.value = HaConnectionState(
                    status = HaConnectionStatus.DISCONNECTED,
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
        if (shouldReconnect && socket != null && state.status == HaConnectionStatus.CONNECTED) {
            _connectionState.value = state.copy(status = HaConnectionStatus.DISCONNECTED, detail = "Reconnecting…")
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
            if (_connectionState.value.status != HaConnectionStatus.DISCONNECTED) return
            active
        }
        val ready = withTimeoutOrNull(3_000L) {
            sendCommand("get_states", source = source).isSuccess
        }
        synchronized(this) {
            if (!context.isActive || !shouldReconnect || source !== socket) return
            if (ready != true) {
                openSocket()
                return
            }
            _connectionState.value = _connectionState.value.copy(
                status = HaConnectionStatus.CONNECTED,
                detail = "Connected"
            )
        }
    }

    private fun scheduleReconnect() {
        if (!shouldReconnect) return
        reconnectJob?.cancel()
        val backoffMs = SocketRetry.delayMs(reconnectAttempt)
        reconnectAttempt++
        reconnectJob = scope.launch {
            delay(backoffMs)
            synchronized(this@HomeAssistantClient) {
                if (isActive && shouldReconnect && socket == null) openSocket()
            }
        }
    }

    private fun handleMessage(webSocket: WebSocket, frame: JsonObject) {
        val type = frame["type"]?.jsonPrimitive?.contentOrNull
        when (type) {
            "auth_required" -> {
                val auth = buildJsonObject {
                    put("type", "auth")
                    put("access_token", currentToken)
                }
                webSocket.send(auth.toString())
            }
            "auth_ok" -> {
                val version = frame["ha_version"]?.jsonPrimitive?.contentOrNull
                scope.launch {
                    val ready = loadRegistriesAndStates(webSocket)
                    synchronized(this@HomeAssistantClient) {
                        if (socket !== webSocket) return@launch
                        if (!ready) {
                            webSocket.cancel()
                            return@launch
                        }
                        reconnectJob?.cancel()
                        reconnectAttempt = 0
                        _connectionState.value = HaConnectionState(
                            status = HaConnectionStatus.CONNECTED,
                            detail = "Connected",
                            haVersion = version
                        )
                    }
                    _entities.value.keys.filter { it.startsWith("todo.") }.take(4).forEach { todoId ->
                        if (socket === webSocket) launch { refreshTodoList(todoId) }
                    }
                }
            }
            "auth_invalid" -> {
                shouldReconnect = false
                reconnectJob?.cancel()
                socket = null
                webSocket.close(1000, null)
                _connectionState.value = HaConnectionState(
                    status = HaConnectionStatus.ERROR,
                    detail = "Checking sign-in…"
                )
                onAuthInvalid?.invoke() ?: requireSignIn()
            }
            "result" -> {
                val id = frame["id"]?.jsonPrimitive?.intOrNull ?: return
                val command = pending.remove(id) ?: return
                // Apply snapshots in socket order, before any newer state_changed events.
                if (command.type == "get_states" && frame["success"]?.jsonPrimitive?.booleanOrNull == true) {
                    val states = frame["result"] as? JsonArray
                    if (states == null) {
                        command.result.completeExceptionally(IllegalStateException("Missing HA states"))
                        return
                    }
                    val map = states.mapNotNull { (it as? JsonObject)?.let { obj -> parseEntity(obj, areaByEntityId) } }
                        .associateBy { it.entityId }
                    lastUpdateMs = System.currentTimeMillis()
                    _entities.value = map
                    _summary.value = computeSummary(map)
                }
                command.result.complete(frame)
            }
            "event" -> {
                val eventObj = frame["event"]?.jsonObject ?: return
                if (eventObj["event_type"]?.jsonPrimitive?.contentOrNull == "state_changed") {
                    val data = eventObj["data"] as? JsonObject ?: return
                    if (data["new_state"] == kotlinx.serialization.json.JsonNull) {
                        val id = data["entity_id"]?.jsonPrimitive?.contentOrNull ?: return
                        lastUpdateMs = System.currentTimeMillis()
                        _entities.update { it - id }
                        _summary.value = computeSummary(_entities.value)
                        return
                    }
                    val newState = data["new_state"] as? JsonObject ?: return
                    val parsed = parseEntity(newState, areaByEntityId) ?: return
                    lastUpdateMs = System.currentTimeMillis()
                    _entities.update { map ->
                        val next = map + (parsed.entityId to parsed)
                        _summary.value = computeSummary(next)
                        next
                    }
                }
            }
        }
    }

    private suspend fun sendCommand(
        type: String,
        extras: Map<String, kotlinx.serialization.json.JsonElement> = emptyMap(),
        source: WebSocket? = socket,
        stillValid: (() -> Boolean)? = null
    ): Result<JsonObject> {
        val deferred = CompletableDeferred<JsonObject>()
        val id = synchronized(this) {
            if ((type == "call_service" || type == "conversation/process") &&
                _connectionState.value.status != HaConnectionStatus.CONNECTED
            ) return Result.failure(IllegalStateException("Home Assistant is reconnecting"))
            if (source == null || source !== socket) {
                return Result.failure(IllegalStateException("Home Assistant not connected"))
            }
            if (stillValid != null && !stillValid()) {
                return Result.failure(IllegalStateException("Door or cover state changed. Check Home Assistant."))
            }
            // HA requires monotonically increasing IDs in wire order.
            val id = msgCounter.incrementAndGet()
            val payload = buildJsonObject {
                put("id", id)
                put("type", type)
                extras.forEach { (k, v) -> put(k, v) }
            }
            if (!source.send(payload.toString())) {
                return Result.failure(IllegalStateException("WebSocket send failed"))
            }
            pending[id] = Pending(type, deferred)
            id
        }

        return try {
            val res = withTimeout(15_000L) { deferred.await() }
            if (res["success"]?.jsonPrimitive?.booleanOrNull == true) {
                Result.success(res)
            } else {
                val err = res["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                    ?: "HA command $type failed"
                Result.failure(IllegalStateException(err))
            }
        } catch (t: Throwable) {
            pending.remove(id)
            Result.failure(t)
        }
    }

    private suspend fun loadRegistriesAndStates(source: WebSocket): Boolean {
        // Load areas & entity-area map (best-effort)
        if (source !== socket) return false
        sendCommand("config/area_registry/list", source = source).onSuccess { res ->
            if (source !== socket) return false
            val arr = res["result"] as? JsonArray ?: return@onSuccess
            areaById = arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = obj["area_id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                id to name
            }.toMap()
        }
        if (source !== socket) return false
        sendCommand("config/entity_registry/list", source = source).onSuccess { res ->
            if (source !== socket) return false
            val arr = res["result"] as? JsonArray ?: return@onSuccess
            areaByEntityId = arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val entityId = obj["entity_id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val areaId = obj["area_id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val areaName = areaById[areaId] ?: return@mapNotNull null
                entityId to areaName
            }.toMap()
        }

        // Subscribe first so a transition just after the snapshot cannot fall in a gap.
        val subscription = sendCommand(
            "subscribe_events",
            mapOf("event_type" to JsonPrimitive("state_changed")),
            source
        )
        return subscription.isSuccess && sendCommand("get_states", source = source).isSuccess
    }

    suspend fun powerLivingRoomTv(): Result<Unit> {
        val dashboard = HomeAssistantDashboard(_entities.value, _connectionState.value)
        if (!dashboard.canPowerTv) return Result.failure(IllegalStateException("TV unavailable"))
        if (_connectionState.value.isDemoMode) return toggleEntity(requireNotNull(dashboard.tv))
        return callService("remote", "send_command", buildJsonObject {
            put("entity_id", LIVING_ROOM_TV_REMOTE)
            put("command", "POWER")
        })
    }

    internal suspend fun closeGarage(alert: HomeAlert, cover: HaEntity, generation: Int): Result<Unit> {
        fun valid() = generation == accountGeneration.value &&
            _connectionState.value.status == HaConnectionStatus.CONNECTED &&
            _entities.value.closableGarage(alert) == cover
        val source = synchronized(this) {
            if (!valid()) return Result.failure(IllegalStateException("Door or cover state changed. Check Home Assistant."))
            if (_connectionState.value.isDemoMode) {
                _entities.value = _entities.value + (GARAGE_COVER to cover.copy(state = "closed"))
                _summary.value = computeSummary(_entities.value)
                return Result.success(Unit)
            }
            socket
        }
        // Check the confirmed snapshot again under the same lock as state_changed and send.
        return callService(
            "cover", "close_cover", buildJsonObject { put("entity_id", GARAGE_COVER) },
            source, stillValid = { !_connectionState.value.isDemoMode && valid() }
        )
    }

    suspend fun toggleEntity(entity: HaEntity): Result<Unit> {
        if (_entities.value.includesGarage(entity)) {
            return Result.failure(IllegalStateException("Use the garage controls in Home Assistant"))
        }
        if (_connectionState.value.isDemoMode) {
            if (entity.entityId == HOUSE_GOODNIGHT) {
                val lights = setOf("light.living_room", "light.string_lights", "switch.smart_plug_2", LIVING_ROOM_TV)
                _entities.update { map -> map.mapValues { (id, item) -> if (id in lights) item.copy(state = "off") else item } }
                _summary.value = computeSummary(_entities.value)
                return Result.success(Unit)
            }
            val nextState = when (entity.domain) {
                "light", "switch", "fan", "input_boolean" -> if (entity.isActive) "off" else "on"
                "lock" -> if (entity.state == "locked") "unlocked" else "locked"
                "cover" -> if (entity.isActive) "closed" else "open"
                "vacuum" -> if (entity.isActive) "docked" else "cleaning"
                "media_player" -> if (entity.isActive) "off" else "playing"
                else -> entity.state
            }
            _entities.update { map ->
                val updated = entity.copy(
                    state = nextState,
                    brightnessPct = if (entity.domain == "light" && nextState == "on") (entity.brightnessPct ?: 80) else entity.brightnessPct
                )
                val next = map + (entity.entityId to updated)
                _summary.value = computeSummary(next)
                next
            }
            return Result.success(Unit)
        }

        val (domain, service) = when (entity.domain) {
            "light", "switch", "fan", "input_boolean", "humidifier" -> entity.domain to "toggle"
            "lock" -> "lock" to if (entity.state.equals("locked", ignoreCase = true)) "unlock" else "lock"
            "cover" -> "cover" to if (entity.isActive) "close_cover" else "open_cover"
            "vacuum" -> "vacuum" to if (entity.isActive) "return_to_base" else "start"
            "media_player" -> "media_player" to if (entity.state.equals("off", ignoreCase = true)) "turn_on" else "media_play_pause"
            "scene" -> "scene" to "turn_on"
            "script" -> "script" to "turn_on"
            else -> "homeassistant" to "toggle"
        }

        return callService(
            domain = domain,
            service = service,
            serviceData = buildJsonObject { put("entity_id", entity.entityId) },
            stillValid = if (domain == "cover") ({
                val current = _entities.value
                current[entity.entityId] == entity && !current.includesGarage(entity)
            }) else null
        )
    }

    suspend fun setLightBrightness(entityId: String, brightnessPct: Int): Result<Unit> {
        val clamped = brightnessPct.coerceIn(1, 100)
        if (_connectionState.value.isDemoMode) {
            _entities.update { map ->
                val cur = map[entityId] ?: return@update map
                val next = map + (entityId to cur.copy(state = "on", brightnessPct = clamped))
                _summary.value = computeSummary(next)
                next
            }
            return Result.success(Unit)
        }
        return callService(
            domain = "light",
            service = "turn_on",
            serviceData = buildJsonObject {
                put("entity_id", entityId)
                put("brightness_pct", clamped)
            }
        )
    }

    suspend fun setClimateTemperature(entityId: String, targetTemp: Double): Result<Unit> {
        if (_connectionState.value.isDemoMode) {
            _entities.update { map ->
                val cur = map[entityId] ?: return@update map
                val next = map + (entityId to cur.copy(targetTemp = targetTemp))
                _summary.value = computeSummary(next)
                next
            }
            return Result.success(Unit)
        }
        return callService(
            domain = "climate",
            service = "set_temperature",
            serviceData = buildJsonObject {
                put("entity_id", entityId)
                put("temperature", targetTemp)
            }
        )
    }

    private suspend fun callService(
        domain: String,
        service: String,
        serviceData: JsonObject = buildJsonObject {},
        source: WebSocket? = socket,
        stillValid: (() -> Boolean)? = null
    ): Result<Unit> {
        if (domain == "cover" && stillValid == null) return Result.failure(IllegalStateException("Check the cover state"))
        return sendCommand(
            "call_service",
            mapOf(
                "domain" to JsonPrimitive(domain),
                "service" to JsonPrimitive(service),
                "service_data" to serviceData
            ),
            source, stillValid
        ).map { Unit }
    }

    suspend fun refreshTodoList(entityId: String): Result<List<HaTodoItem>> {
        if (_connectionState.value.isDemoMode) {
            return Result.success(_todoItems.value[entityId].orEmpty())
        }
        return sendCommand(
            "call_service",
            mapOf(
                "domain" to JsonPrimitive("todo"),
                "service" to JsonPrimitive("get_items"),
                "target" to buildJsonObject { put("entity_id", entityId) },
                "return_response" to JsonPrimitive(true)
            )
        ).mapCatching { res ->
            // A malformed service response must not take down Home or replace a good
            // snapshot with an empty (or misleadingly partial) grocery list.
            val itemsArr = requireNotNull(res["result"]?.jsonObject
                ?.get("response")?.jsonObject
                ?.get(entityId)?.jsonObject
                ?.get("items") as? JsonArray) { "Missing household list" }
            val items = itemsArr.map { el ->
                val obj = el.jsonObject
                val summary = requireNotNull(obj["summary"]?.jsonPrimitive?.contentOrNull)
                HaTodoItem(
                    uid = obj["uid"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    summary = summary,
                    status = obj["status"]?.jsonPrimitive?.contentOrNull ?: "needs_action"
                )
            }
            _todoItems.update { it + (entityId to items) }
            items
        }
    }

    suspend fun addTodoItem(entityId: String, summary: String): Result<Unit> {
        val clean = summary.trim()
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Empty item"))
        if (_connectionState.value.isDemoMode) {
            _todoItems.update { map ->
                val cur = map[entityId].orEmpty()
                map + (entityId to (cur + HaTodoItem(UUID.randomUUID().toString(), clean, "needs_action")))
            }
            return Result.success(Unit)
        }
        return callService(
            domain = "todo",
            service = "add_item",
            serviceData = buildJsonObject {
                put("entity_id", entityId)
                put("item", clean)
            }
        ).onSuccess {
            scope.launch { refreshTodoList(entityId) }
        }
    }

    suspend fun completeTodoItem(entityId: String, selected: HaTodoItem): Result<Unit> =
        setTodoCompleted(entityId, selected, true)

    internal suspend fun setTodoCompleted(entityId: String, selected: HaTodoItem, completed: Boolean): Result<Unit> {
        val status = if (completed) "completed" else "needs_action"
        val items = _todoItems.value[entityId].orEmpty()
        val demo = _connectionState.value.isDemoMode
        // Home Assistant accepts a UID or a name in the same field and picks the first match.
        // Fall back to a name only when it unambiguously identifies the selected row.
        val target = selected.uid.ifBlank { selected.summary }
        val match = items.singleOrNull { it.uid == target || (!demo && it.summary == target) }
        if (target.isBlank() || match != selected || selected.isCompleted == completed) {
            return Result.failure(IllegalStateException("Can't identify this item. Check the list in Home Assistant."))
        }
        if (demo) {
            _todoItems.update { map ->
                val updated = map[entityId].orEmpty().map { item ->
                    if (item.uid == target) item.copy(status = status) else item
                }
                map + (entityId to updated)
            }
            return Result.success(Unit)
        }
        return callService(
            domain = "todo",
            service = "update_item",
            serviceData = buildJsonObject {
                put("entity_id", entityId)
                put("item", target)
                put("status", status)
            }
        ).onSuccess {
            scope.launch { refreshTodoList(entityId) }
        }
    }

    suspend fun sendAssistCommand(text: String): Result<HaAssistResult> {
        val clean = text.trim()
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Empty Assist command"))

        if (_connectionState.value.isDemoMode) {
            val result = HaAssistResult(
                prompt = clean,
                speech = "Assist (Demo): Executed \"$clean\"."
            )
            return Result.success(result)
        }

        return sendCommand(
            "conversation/process",
            mapOf("text" to JsonPrimitive(clean))
        ).map { res ->
            val speech = res["result"]?.jsonObject
                ?.get("response")?.jsonObject
                ?.get("speech")?.jsonObject
                ?.get("plain")?.jsonObject
                ?.get("speech")?.jsonPrimitive?.contentOrNull
                ?: "Done."
            HaAssistResult(prompt = clean, speech = speech)
        }
    }

    private fun failPending(reason: String) {
        val err = IllegalStateException(reason)
        pending.values.forEach { it.result.completeExceptionally(err) }
        pending.clear()
    }

    companion object {
        fun toWebSocketEndpoint(baseUrl: String): String {
            val clean = baseUrl.trim().trimEnd('/')
            val wsBase = when {
                clean.startsWith("wss://", ignoreCase = true) -> clean
                clean.startsWith("ws://", ignoreCase = true) -> clean
                clean.startsWith("https://", ignoreCase = true) -> "wss://" + clean.removePrefix("https://")
                clean.startsWith("http://", ignoreCase = true) -> "ws://" + clean.removePrefix("http://")
                else -> "wss://$clean"
            }
            return if (wsBase.endsWith("/api/websocket")) wsBase else "$wsBase/api/websocket"
        }

        fun parseEntity(obj: JsonObject, areaByEntityId: Map<String, String> = emptyMap()): HaEntity? {
            val entityId = obj["entity_id"]?.jsonPrimitive?.contentOrNull ?: return null
            val state = obj["state"]?.jsonPrimitive?.contentOrNull ?: "unknown"
            val attrs = obj["attributes"] as? JsonObject ?: buildJsonObject {}
            val friendlyName = attrs["friendly_name"]?.jsonPrimitive?.contentOrNull
                ?: entityId.substringAfter('.').replace('_', ' ').replaceFirstChar { it.uppercase() }
            val brightnessRaw = attrs["brightness"]?.jsonPrimitive?.intOrNull
            val brightnessPct = brightnessRaw?.let { ((it / 255.0) * 100.0).roundToInt().coerceIn(1, 100) }
            val members = (attrs["entity_id"] as? JsonArray)
                ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                ?: emptyList()

            return HaEntity(
                entityId = entityId,
                state = state,
                friendlyName = friendlyName,
                areaName = areaByEntityId[entityId],
                unitOfMeasurement = attrs["unit_of_measurement"]?.jsonPrimitive?.contentOrNull,
                deviceClass = attrs["device_class"]?.jsonPrimitive?.contentOrNull,
                // Home Assistant CoverEntityFeature.CLOSE is bit 1.
                supportsClose = entityId.startsWith("cover.") && (attrs["supported_features"] as? JsonPrimitive)
                    ?.intOrNull?.let { it >= 0 && (it and 2) != 0 } == true,
                brightnessPct = brightnessPct,
                currentTemp = attrs["current_temperature"]?.jsonPrimitive?.doubleOrNull,
                targetTemp = attrs["temperature"]?.jsonPrimitive?.doubleOrNull,
                hvacAction = attrs["hvac_action"]?.jsonPrimitive?.contentOrNull,
                mediaTitle = attrs["media_title"]?.jsonPrimitive?.contentOrNull,
                batteryLevel = attrs["battery_level"]?.jsonPrimitive?.intOrNull,
                groupMembers = members,
                weatherReading = if (entityId.startsWith("weather.")) {
                    val unit = (attrs["temperature_unit"] as? JsonPrimitive)?.contentOrNull
                    val value = (attrs["temperature"] as? JsonPrimitive)?.doubleOrNull
                    if (unit in setOf("°F", "°C") && value != null && value.isFinite()) "${value.roundToInt()}$unit" else null
                } else null,
                familyEvent = if (entityId == "calendar.family" || entityId == "calendar.household")
                    (attrs["message"] as? JsonPrimitive)?.contentOrNull?.trim()?.take(100) else null,
                lastChanged = obj["last_changed"]?.jsonPrimitive?.contentOrNull
            )
        }

        fun computeSummary(entities: Map<String, HaEntity>): HomeSummary {
            val lights = entities.values.filter { it.isDashboardLight && it.hasKnownState }
            val lightsOn = lights.count { it.isActive }

            val exteriorGroup = entities["group.exterior_doors"]
            val doorCandidates = if (exteriorGroup != null && exteriorGroup.groupMembers.isNotEmpty()) {
                exteriorGroup.groupMembers.mapNotNull { entities[it] }
            } else {
                entities.values.filter {
                    it.domain == "binary_sensor" &&
                        (it.deviceClass in setOf("door", "garage_door", "opening") || it.entityId.contains("door"))
                }
            }
            val openDoors = buildList {
                // A cover may be absent from the exterior group. Show it once in both
                // the dashboard alert and Smartspace, using the same confirmed state.
                entities.values.openGarageOne()?.let { add(it) }
                doorCandidates.filterTo(this) { !it.isGarageOne && it.state.equals("on", ignoreCase = true) }
            }

            val unlockedLocks = entities.values.filter {
                it.domain == "lock" && it.state.equals("unlocked", ignoreCase = true)
            }

            val lowBatteries = entities.values.filter {
                it.domain == "binary_sensor" &&
                    it.deviceClass == "battery" &&
                    it.state.equals("on", ignoreCase = true)
            }

            val climate = entities.values.firstOrNull { it.domain == "climate" && it.hasKnownState }
            val vacuum = entities.values.firstOrNull { it.domain == "vacuum" }

            return HomeSummary(
                lightsOnCount = lightsOn,
                lightsTotalCount = lights.size,
                openDoors = openDoors,
                unlockedLocks = unlockedLocks,
                lowBatteries = lowBatteries,
                primaryClimate = climate,
                vacuum = vacuum,
                dinnerSummary = entities.tonightsDinner()
            )
        }
    }
}
