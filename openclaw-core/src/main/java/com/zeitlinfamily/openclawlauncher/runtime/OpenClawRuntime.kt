package com.zeitlinfamily.openclawlauncher.runtime

import com.zeitlinfamily.openclawlauncher.data.briefing.morningBriefing
import com.zeitlinfamily.openclawlauncher.data.update.FeedUnavailable
import com.termux.terminal.TerminalSession
import com.zeitlinfamily.openclawlauncher.data.SocketRetry
import com.zeitlinfamily.openclawlauncher.data.retryTokenRefresh
import com.zeitlinfamily.openclawlauncher.data.openclaw.isBackgroundSession
import com.zeitlinfamily.openclawlauncher.data.openclaw.GroupConfirmation
import com.zeitlinfamily.openclawlauncher.data.openclaw.GroupAlreadyPosted
import com.termux.terminal.TerminalSessionClient
import com.zeitlinfamily.openclawlauncher.data.tmux.LocalTerminalManager
import com.zeitlinfamily.openclawlauncher.data.tmux.SshSessionService
import com.zeitlinfamily.openclawlauncher.data.tmux.SshTerminalManager
import com.zeitlinfamily.openclawlauncher.data.tmux.SshDestination
import com.zeitlinfamily.openclawlauncher.preferences.KeystoreSecretStore
import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import androidx.core.content.pm.PackageInfoCompat
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaConnectionState
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaEntity
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaFilterCategory
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaTodoItem
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeAssistantAuthManager
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeAssistantClient
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeSummary
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeAlerts
import com.zeitlinfamily.openclawlauncher.data.openclaw.ExecApprovalDecision
import com.zeitlinfamily.openclawlauncher.data.openclaw.ExecApprovalRequest
import com.zeitlinfamily.openclawlauncher.data.openclaw.GatewayConnectionState
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAgent
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAuthManager
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAuthMode
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawGatewayClient
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawMessage
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession
import com.zeitlinfamily.openclawlauncher.data.tmux.TmuxClient
import com.zeitlinfamily.openclawlauncher.data.tmux.TmuxConnectionState
import com.zeitlinfamily.openclawlauncher.data.tmux.TmuxWindow
import com.zeitlinfamily.openclawlauncher.data.update.AppUpdateManager
import com.zeitlinfamily.openclawlauncher.data.update.UpdateManifest
import com.zeitlinfamily.openclawlauncher.data.update.UpdateState
import com.zeitlinfamily.openclawlauncher.model.LauncherAppRef
import com.zeitlinfamily.openclawlauncher.search.SearchEngine
import com.zeitlinfamily.openclawlauncher.search.SearchIndex
import com.zeitlinfamily.openclawlauncher.search.SearchResult
import com.zeitlinfamily.openclawlauncher.smartspace.SmartspaceContext
import com.zeitlinfamily.openclawlauncher.smartspace.SmartspaceEngine
import com.zeitlinfamily.openclawlauncher.smartspace.SmartspaceUiModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import java.io.File

enum class OpenClawDeckTab(val label: String) {
    OPENCLAW("OpenClaw"),
    HOME_ASSISTANT("Home"),
    TMUX("Terminal")
}

/**
 * Process-wide, ViewModel-free runtime for `:openclaw-core`.
 *
 * Lawnchair's `-1` overlay, Preferences, Smartspace, and Global Search all bind
 * directly to this singleton without requiring `ComponentActivity` or `ViewModelStoreOwner`.
 */
class OpenClawRuntime private constructor(
    private val appContext: Context,
    val configRepository: OpenClawConfigRepository = OpenClawConfigRepository(appContext),
    val openClaw: OpenClawGatewayClient = OpenClawGatewayClient(),
    val homeAssistant: HomeAssistantClient = HomeAssistantClient(),
    val haAuthManager: HomeAssistantAuthManager = HomeAssistantAuthManager(),
    val openClawAuthManager: OpenClawAuthManager = OpenClawAuthManager(),
    val tmux: TmuxClient = TmuxClient(),
    val updateManager: AppUpdateManager = AppUpdateManager(),
    val smartspaceEngine: SmartspaceEngine = SmartspaceEngine(),
    val searchEngine: SearchEngine = SearchEngine(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    val config: StateFlow<OpenClawConfig> = configRepository.configFlow
        .stateIn(scope, SharingStarted.Eagerly, OpenClawConfig())

    val openClawConnection: StateFlow<GatewayConnectionState> = openClaw.connectionState
    val agents: StateFlow<List<OpenClawAgent>> = openClaw.agents
    val sessions: StateFlow<List<OpenClawSession>> = openClaw.sessions
    val messagesBySession: StateFlow<Map<String, List<OpenClawMessage>>> = openClaw.messagesBySession
    val glance = openClaw.glance
    internal val briefing = appContext.morningBriefing(scope)
    val liveReplies = openClaw.streamingBySession
    // Smartspace only needs activity. Keep partial message content inside chat.
    val streamingBySession = liveReplies.map { replies ->
        replies.mapValues { if (it.value.working) "Working…" else "Typing…" }
    }.stateIn(scope, SharingStarted.WhileSubscribed(5000), emptyMap())
    suspend fun observeConversation(key: String, sessionId: String, feedId: Long) =
        withContext(Dispatchers.Default) { openClaw.observeConversation(key, sessionId, feedId) }

    fun react(key: String, id: String, emoji: String, remove: Boolean) {
        if (_activeSessionKey.value != key) return
        scope.launch {
            openClaw.react(key, id, emoji, remove)
        }
    }
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val pendingApprovals: StateFlow<List<ExecApprovalRequest>> = openClaw.pendingApprovals
        .transformLatest { requests ->
            while (true) {
                val now = System.currentTimeMillis()
                val active = requests.filter { it.expiresAtMs <= 0L || it.expiresAtMs > now }
                emit(active)
                val next = active.map { it.expiresAtMs }.filter { it > now }.minOrNull() ?: break
                delay(next - now)
            }
        }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    val haConnection: StateFlow<HaConnectionState> = homeAssistant.connectionState
    val haEntities: StateFlow<Map<String, HaEntity>> = homeAssistant.entities
    internal val homeAlerts = HomeAlerts(appContext, scope, homeAssistant)
    val haSummary: StateFlow<HomeSummary> = homeAlerts.visible
    val haTodoItems: StateFlow<Map<String, List<HaTodoItem>>> = homeAssistant.todoItems

    val tmuxConnection: StateFlow<TmuxConnectionState> = tmux.connectionState
    val tmuxWindows: StateFlow<List<TmuxWindow>> = tmux.windows
    val tmuxSelectedTarget: StateFlow<String?> = tmux.selectedTarget
    val tmuxPaneOutput: StateFlow<String> = tmux.paneOutput

    private val localTerminal: LocalTerminalManager? by lazy {
        val ctx = appContext ?: return@lazy null
        LocalTerminalManager(ctx)
    }
    internal val sshTerminal by lazy {
        appContext?.let { SshTerminalManager(KeystoreSecretStore(it)) }
    }
    private val _showSshTerminal = MutableStateFlow(false)
    internal val showSshTerminal = _showSshTerminal.asStateFlow()

    internal fun connectTerminalSsh(destination: SshDestination, password: String) {
        val terminal = sshTerminal ?: return
        _showSshTerminal.value = true
        terminal.connectWithPassword(destination.host, destination.user, password, destination.desk)
        if (!SshSessionService.start(appContext)) {
            showBanner("Android restricted background SSH. Keep Terminal open.")
        }
        scope.launch {
            configRepository.applyPatch(OpenClawConfigPatch(lastSshCommand = destination.command))
        }
    }

    internal fun returnToLocalShell() {
        sshTerminal?.disconnect()
        _showSshTerminal.value = false
    }

    private val fallbackTerminalRunning = MutableStateFlow(false)

    val localTerminalSession: StateFlow<TerminalSession>?
        get() = localTerminal?.session
    internal val localTerminalSshRequests get() = localTerminal?.sshRequests
    val localTerminalRunning: StateFlow<Boolean>
        get() = localTerminal?.isRunning ?: fallbackTerminalRunning

    private val _activeDeckTab = MutableStateFlow(OpenClawDeckTab.OPENCLAW)
    val activeDeckTab: StateFlow<OpenClawDeckTab> = _activeDeckTab.asStateFlow()

    private val _selectedAgentId = MutableStateFlow("owner")
    val selectedAgentId: StateFlow<String> = _selectedAgentId.asStateFlow()

    private val _activeSessionKey = MutableStateFlow<String?>(null)
    val activeSessionKey: StateFlow<String?> = _activeSessionKey.asStateFlow()
    internal val inbox = ActivityInbox(scope, openClaw) { row ->
        if (_selectedAgentId.value == row.agentId) _activeSessionKey.compareAndSet(row.key, null)
    }

    private val _haFilter = MutableStateFlow(HaFilterCategory.FAVORITES)
    val haFilter: StateFlow<HaFilterCategory> = _haFilter.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val updateState: StateFlow<UpdateState> = _updateState.asStateFlow()

    internal val work: com.zeitlinfamily.openclawlauncher.work.WorkBoard
    val followedWork get() = work.board.map { state ->
            state.items.firstOrNull { state.ready && it.attention && it.session != null }?.follow?.id
        }.distinctUntilChanged()
    val appVersionName: String
    val appVersionCode: Int

    private val configured = kotlinx.coroutines.CompletableDeferred<Unit>()
    suspend fun awaitConfiguration() { configured.await() }
    private var lastAppliedConfig: OpenClawConfig? = null
    private var didAutoCheckUpdates: Boolean = false
    private var checkingFeed: Job? = null
    private var lastUpdateCheckMs: Long? = null
    private var pendingOidcIssuer: String = OpenClawAuthManager.DEFAULT_ISSUER_URL
    private var pendingOidcClientId: String = ""
    private var openClawRefreshTimerJob: Job? = null
    private var haRefreshTimerJob: Job? = null
    private var openClawSignInJob: Job? = null
    private var haSignInJob: Job? = null
    private var openClawRefreshJob: Job? = null
    private var haRefreshJob: Job? = null
    // Only a rotation initiated by this runtime may carry the current snapshot forward.
    private var rotatedClawCredential: String? = null
    private var rotatedHaCredential: String? = null
    private val _chatIdentity = MutableStateFlow(0)
    internal val chatIdentity = _chatIdentity.asStateFlow()
    private var lastOpenClawReactiveRefreshMs: Long = 0L
    private var lastHaReactiveRefreshMs: Long = 0L

    private val routes = RouteChanges<android.net.Network>(
        scope,
        invalidate = {
            openClaw.markRouteUncertain()
            homeAssistant.markRouteUncertain()
        },
        verify = {
            launch(Dispatchers.IO) { openClaw.checkRoute() }
            launch(Dispatchers.IO) { homeAssistant.checkRoute() }
            // Recover a failed read without disturbing an available or staged update.
            if ((_updateState.value as? UpdateState.Error)?.retryCheck == true) refreshUpdateCard()
        }
    )

    internal val deviceRoute get() = routes.observedRoute

    init {
        val pkgInfo = runCatching {
            appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        }.getOrNull()
        appVersionName = pkgInfo?.versionName ?: "0.0.0"
        appVersionCode = pkgInfo?.let { PackageInfoCompat.getLongVersionCode(it).toInt() } ?: 1

        work = com.zeitlinfamily.openclawlauncher.work.WorkBoard(
            appContext, openClaw, scope, appVersionCode, { config.value.openClawUrl }, ::showBanner
        )
        work.start(pendingApprovals)
        scope.observeDefaultNetwork(appContext, routes)

        openClaw.onAuthFailure = { _ ->
            scope.launch {
                val cfg = config.value
                val now = System.currentTimeMillis()
                if (!cfg.demoMode &&
                    cfg.openClawAuthMode == OpenClawAuthMode.OIDC_BEARER &&
                    cfg.openClawRefreshToken.isNotBlank() &&
                    cfg.openClawOidcClientId.isNotBlank() &&
                    (now - lastOpenClawReactiveRefreshMs) > REACTIVE_REFRESH_COOLDOWN_MS
                ) {
                    lastOpenClawReactiveRefreshMs = now
                    refreshOpenClawTokensAndReconnect(cfg)
                } else if (!cfg.demoMode && openClawRefreshJob?.isActive != true) {
                    openClaw.requireSignIn()
                }
            }
        }

        homeAssistant.onAuthInvalid = {
            scope.launch {
                val cfg = config.value
                val now = System.currentTimeMillis()
                if (!cfg.demoMode &&
                    cfg.homeAssistantRefreshToken.isNotBlank() &&
                    (now - lastHaReactiveRefreshMs) > REACTIVE_REFRESH_COOLDOWN_MS
                ) {
                    lastHaReactiveRefreshMs = now
                    refreshHomeAssistantTokensAndReconnect(cfg)
                } else if (!cfg.demoMode && haRefreshJob?.isActive != true) {
                    homeAssistant.requireSignIn()
                }
            }
        }

        scope.launch {
            configRepository.configFlow
                .distinctUntilChanged()
                .collect { cfg ->
                    val prev = lastAppliedConfig
                    lastAppliedConfig = cfg
                    if (prev == null) {
                        _selectedAgentId.value = cfg.defaultAgentId
                    }
                    val demoChanged = prev == null || prev.demoMode != cfg.demoMode
                    val clawTargetChanged = demoChanged || prev.openClawUrl != cfg.openClawUrl ||
                        prev.openClawAuthMode != cfg.openClawAuthMode ||
                        prev.openClawOidcIssuer != cfg.openClawOidcIssuer ||
                        prev.openClawOidcClientId != cfg.openClawOidcClientId
                    val clawChanged = clawTargetChanged || prev.openClawCredential != cfg.openClawCredential ||
                        prev.openClawRefreshToken != cfg.openClawRefreshToken ||
                        prev.openClawTokenExpiresAtMs != cfg.openClawTokenExpiresAtMs
                    val haTargetChanged = demoChanged || prev.homeAssistantUrl != cfg.homeAssistantUrl
                    val haChanged = haTargetChanged || prev.homeAssistantToken != cfg.homeAssistantToken ||
                        prev.homeAssistantRefreshToken != cfg.homeAssistantRefreshToken ||
                        prev.homeAssistantTokenExpiresAtMs != cfg.homeAssistantTokenExpiresAtMs
                    if (prev != null && clawChanged) {
                        openClawRefreshTimerJob?.cancel()
                        if (clawTargetChanged || cfg.openClawCredential != rotatedClawCredential) {
                            openClawRefreshJob?.cancel()
                            work.reset()
                            openClaw.disconnect(clearState = true)
                            _activeSessionKey.value = null
                            _chatIdentity.value++
                            lastOpenClawReactiveRefreshMs = 0L
                        }
                        rotatedClawCredential = null
                    }
                    if (prev != null && haChanged) {
                        haRefreshTimerJob?.cancel()
                        if (haTargetChanged || cfg.homeAssistantToken != rotatedHaCredential) {
                            haRefreshJob?.cancel()
                            homeAssistant.disconnect(clearState = true)
                            homeAlerts.clear()
                            lastHaReactiveRefreshMs = 0L
                        }
                        rotatedHaCredential = null
                    }
                    if (cfg.demoMode) {
                        if (demoChanged) applyConnections(cfg)
                    } else {
                        if (clawChanged) connectOpenClawWithRefresh(cfg)
                        if (haChanged) connectHomeAssistantWithRefresh(cfg)
                    }
                    configured.complete(Unit)
                    if (!didAutoCheckUpdates && cfg.updateFeedUrl.isNotBlank()) {
                        didAutoCheckUpdates = true
                        checkForUpdates(manual = false, overrideUrl = cfg.updateFeedUrl)
                    }
                }
        }
    }

    private fun applyConnections(cfg: OpenClawConfig) {
        if (cfg.demoMode) {
            openClawRefreshTimerJob?.cancel()
            haRefreshTimerJob?.cancel()
            openClaw.enableDemoMode()
            homeAssistant.enableDemoMode()
            tmux.enableDemoMode()
            _activeSessionKey.value = "demo:owner:main"
        } else {
            connectOpenClawWithRefresh(cfg)
            connectHomeAssistantWithRefresh(cfg)
            if (tmux.connectionState.value.isDemoMode) tmux.disconnect()
        }
    }

    private fun connectOpenClawWithRefresh(cfg: OpenClawConfig) {
        val now = System.currentTimeMillis()
        val canRefresh = cfg.openClawAuthMode == OpenClawAuthMode.OIDC_BEARER &&
            cfg.openClawRefreshToken.isNotBlank() &&
            cfg.openClawOidcClientId.isNotBlank()
        val needsRefresh = canRefresh &&
            (cfg.openClawCredential.isBlank() || (cfg.openClawTokenExpiresAtMs in 1..now))

        if (needsRefresh) {
            refreshOpenClawTokensAndReconnect(cfg)
        } else {
            openClaw.connect(cfg.openClawUrl, cfg.openClawAuthMode, cfg.openClawCredential)
            scheduleProactiveOpenClawRefresh(cfg)
        }
    }

    private fun refreshOpenClawTokensAndReconnect(cfg: OpenClawConfig) {
        if (openClawRefreshJob?.isActive == true) return
        openClawRefreshTimerJob?.cancel()
        openClawRefreshJob = scope.launch {
            retryTokenRefresh {
                openClawAuthManager.refreshTokens(
                    issuerUrl = cfg.openClawOidcIssuer,
                    clientId = cfg.openClawOidcClientId,
                    refreshToken = cfg.openClawRefreshToken
                )
            }.onSuccess { tokens ->
                rotatedClawCredential = tokens.idToken
                configRepository.saveOpenClawOidcTokens(
                    idToken = tokens.idToken,
                    refreshToken = tokens.refreshToken,
                    expiresAtMs = tokens.expiresAtMs,
                    issuerUrl = cfg.openClawOidcIssuer,
                    clientId = cfg.openClawOidcClientId,
                    gatewayUrl = cfg.openClawUrl,
                    refreshing = cfg
                ).also { if (!it) rotatedClawCredential = null }
            }.onFailure {
                openClaw.requireSignIn()
            }
        }
    }

    private fun scheduleProactiveOpenClawRefresh(cfg: OpenClawConfig) {
        openClawRefreshTimerJob?.cancel()
        if (cfg.demoMode ||
            cfg.openClawAuthMode != OpenClawAuthMode.OIDC_BEARER ||
            cfg.openClawRefreshToken.isBlank() ||
            cfg.openClawOidcClientId.isBlank() ||
            cfg.openClawTokenExpiresAtMs <= 0L
        ) return
        val delayMs = (cfg.openClawTokenExpiresAtMs - System.currentTimeMillis()).coerceAtLeast(30_000L)
        openClawRefreshTimerJob = scope.launch {
            delay(delayMs)
            val latest = config.value
            if (!latest.demoMode && latest.openClawRefreshToken.isNotBlank()) {
                refreshOpenClawTokensAndReconnect(latest)
            }
        }
    }

    private fun connectHomeAssistantWithRefresh(cfg: OpenClawConfig) {
        val now = System.currentTimeMillis()
        val needsRefresh = cfg.homeAssistantRefreshToken.isNotBlank() &&
            (cfg.homeAssistantToken.isBlank() || (cfg.homeAssistantTokenExpiresAtMs in 1..now))

        if (needsRefresh) {
            refreshHomeAssistantTokensAndReconnect(cfg)
        } else {
            homeAssistant.connect(cfg.homeAssistantUrl, cfg.homeAssistantToken)
            scheduleProactiveHaRefresh(cfg)
        }
    }

    private fun refreshHomeAssistantTokensAndReconnect(cfg: OpenClawConfig) {
        if (haRefreshJob?.isActive == true) return
        haRefreshTimerJob?.cancel()
        haRefreshJob = scope.launch {
            retryTokenRefresh {
                haAuthManager.refreshAccessToken(cfg.homeAssistantUrl, cfg.homeAssistantRefreshToken)
            }.onSuccess { tokens ->
                rotatedHaCredential = tokens.accessToken
                configRepository.saveHomeAssistantOAuthTokens(
                    accessToken = tokens.accessToken,
                    refreshToken = tokens.refreshToken,
                    expiresAtMs = tokens.expiresAtMs,
                    homeUrl = cfg.homeAssistantUrl,
                    refreshing = cfg
                ).also { if (!it) rotatedHaCredential = null }
            }.onFailure {
                homeAssistant.requireSignIn()
            }
        }
    }

    private fun scheduleProactiveHaRefresh(cfg: OpenClawConfig) {
        haRefreshTimerJob?.cancel()
        if (cfg.demoMode ||
            cfg.homeAssistantRefreshToken.isBlank() ||
            cfg.homeAssistantTokenExpiresAtMs <= 0L
        ) return
        val delayMs = (cfg.homeAssistantTokenExpiresAtMs - System.currentTimeMillis()).coerceAtLeast(30_000L)
        haRefreshTimerJob = scope.launch {
            delay(delayMs)
            val latest = config.value
            if (!latest.demoMode && latest.homeAssistantRefreshToken.isNotBlank()) {
                refreshHomeAssistantTokensAndReconnect(latest)
            }
        }
    }

    fun selectDeckTab(tab: OpenClawDeckTab) {
        _activeDeckTab.value = tab
    }

    fun startOpenClawPkceSignIn(issuerUrl: String, clientId: String, gatewayUrl: String = config.value.openClawUrl): String? {
        val cleanClient = clientId.trim()
        if (cleanClient.isEmpty()) return null
        val cleanIssuer = issuerUrl.trim().ifBlank { OpenClawAuthManager.DEFAULT_ISSUER_URL }
        pendingOidcIssuer = cleanIssuer
        pendingOidcClientId = cleanClient
        val request = openClawAuthManager.createPkceRequest(cleanIssuer, cleanClient)
        // Synchronous write to SecretStore before launching Custom Tabs (no async race)
        configRepository.savePendingPkceSync(
            OpenClawConfigRepository.PendingPkceSession(
                verifier = request.codeVerifier,
                state = request.state,
                issuerUrl = cleanIssuer,
                clientId = cleanClient,
                gatewayUrl = gatewayUrl.trim()
            )
        )
        return request.authorizeUrl
    }

    fun buildHomeAssistantAuthorizeUrl(overrideUrl: String? = null): String {
        val url = overrideUrl?.takeIf { it.isNotBlank() } ?: config.value.homeAssistantUrl
        return haAuthManager.buildAuthorizeUrl(url)
    }

    fun handleAuthCallbackUri(uri: Uri?) {
        if (uri == null) return
        if (uri.scheme == "openclawlauncher" && uri.host == "claw-auth") {
            handleOpenClawAuthCallback(uri)
        } else {
            val code = haAuthManager.extractAuthCode(uri) ?: return
            handleHomeAssistantAuthCode(code)
        }
    }

    fun handleHomeAssistantAuthCode(code: String, overrideUrl: String? = null) {
        val cleanCode = code.trim()
        if (cleanCode.isEmpty()) return
        val haUrl = overrideUrl?.trim()?.takeIf { it.isNotEmpty() } ?: config.value.homeAssistantUrl
        haSignInJob?.cancel()
        haSignInJob = scope.launch {
            showBanner("Completing Home Assistant sign-in…")
            haAuthManager.exchangeCodeForTokens(haUrl, cleanCode)
                .onSuccess { tokens ->
                    val saved = configRepository.saveHomeAssistantOAuthTokens(
                        accessToken = tokens.accessToken,
                        refreshToken = tokens.refreshToken,
                        expiresAtMs = tokens.expiresAtMs,
                        homeUrl = haUrl
                    )
                    showBanner(if (saved) "Signed in to Home Assistant" else "Home changed. Sign in again.")
                }
                .onFailure {
                    showBanner(it.message ?: "Home Assistant sign-in failed")
                }
        }
    }

    private fun handleOpenClawAuthCallback(uri: Uri) {
        val (code, state) = openClawAuthManager.extractCallbackCode(uri) ?: return
        openClawSignInJob?.cancel()
        openClawSignInJob = scope.launch {
            val persisted = configRepository.peekPendingPkce()
            val issuer = persisted?.issuerUrl?.takeIf { it.isNotBlank() }
                ?: pendingOidcIssuer.ifBlank { config.value.openClawOidcIssuer }
            val clientId = persisted?.clientId?.takeIf { it.isNotBlank() }
                ?: pendingOidcClientId.ifBlank { config.value.openClawOidcClientId }
            if (clientId.isBlank()) {
                showBanner("Pocket ID Client ID not set in Settings")
                return@launch
            }
            showBanner("Completing OpenClaw Pocket ID sign-in…")
            openClawAuthManager.exchangeCodeForTokens(
                issuerUrl = issuer,
                clientId = clientId,
                code = code,
                returnedState = state,
                explicitVerifier = persisted?.verifier,
                expectedState = persisted?.state
            )
                .onSuccess { tokens ->
                    configRepository.clearPendingPkce()
                    val saved = configRepository.saveOpenClawOidcTokens(
                        idToken = tokens.idToken,
                        refreshToken = tokens.refreshToken,
                        expiresAtMs = tokens.expiresAtMs,
                        issuerUrl = issuer,
                        clientId = clientId,
                        gatewayUrl = persisted?.gatewayUrl.orEmpty()
                    )
                    showBanner(if (saved) "Signed in to OpenClaw via Pocket ID" else "Gateway changed. Sign in again.")
                }
                .onFailure { err ->
                    // Only clear pending PKCE on non-CSRF failures (prevents external state-mismatch DoS)
                    if (err !is SecurityException) {
                        configRepository.clearPendingPkce()
                    }
                    showBanner(err.message ?: "OpenClaw sign-in failed")
                }
        }
    }

    fun onOpenClawSignedIn(cookie: String, overrideUrl: String? = null) {
        val gatewayUrl = overrideUrl?.trim() ?: config.value.openClawUrl
        openClawSignInJob?.cancel()
        openClawSignInJob = scope.launch {
            val saved = configRepository.saveOpenClawCookie(cookie, gatewayUrl)
            showBanner(if (saved) "Signed in to OpenClaw" else "Gateway changed. Sign in again.")
        }
    }

    fun setDemoMode(enabled: Boolean) {
        scope.launch {
            configRepository.applyPatch(OpenClawConfigPatch(demoMode = enabled))
        }
    }

    fun clearOpenClawAuth() {
        openClawSignInJob?.cancel()
        openClawRefreshTimerJob?.cancel()
        openClawRefreshJob?.cancel()
        rotatedClawCredential = null
        openClawAuthManager.clearPending()
        openClaw.disconnect(clearState = true)
        runCatching {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        }
        scope.launch {
            configRepository.clearOpenClawAuth()
            showBanner("Signed out of OpenClaw")
        }
    }

    fun clearHomeAssistantAuth() {
        haSignInJob?.cancel()
        haRefreshTimerJob?.cancel()
        haRefreshJob?.cancel()
        rotatedHaCredential = null
        haAuthManager.clearPending()
        homeAssistant.disconnect(clearState = true)
        homeAlerts.clear()
        runCatching {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        }
        scope.launch {
            configRepository.clearHomeAssistantAuth()
            showBanner("Signed out of Home Assistant")
        }
    }

    fun reconnectAll() {
        applyConnections(config.value)
    }

    fun reconnectHomeAssistant() {
        if (!config.value.demoMode) connectHomeAssistantWithRefresh(config.value)
    }

    fun reconnectOpenClaw() {
        if (!config.value.demoMode) connectOpenClawWithRefresh(config.value)
    }

    fun refreshActivity() {
        work.refresh()
        scope.launch { openClaw.refreshSessions(includePreviews = true) }
        scope.launch { openClaw.refreshPendingApprovals() }
    }

    fun powerLivingRoomTv() {
        scope.launch {
            homeAssistant.powerLivingRoomTv()
                .onFailure { showBanner(it.message ?: "TV unavailable") }
        }
    }

    fun selectAgent(agentId: String) {
        if (_selectedAgentId.value == agentId && sessions.value.any { it.agentId == agentId && !it.isBackgroundSession && it.key == _activeSessionKey.value }) return
        _selectedAgentId.value = agentId
        val matchingSession = sessions.value.firstOrNull { it.agentId == agentId && !it.isBackgroundSession }
        _activeSessionKey.value = matchingSession?.key
    }

    // Back to an unsent draft must restore the null key, even if a new chat now exists.
    fun restoreDraft(agentId: String) {
        _selectedAgentId.value = agentId
        _activeSessionKey.value = null
    }

    fun selectSession(session: OpenClawSession) {
        _selectedAgentId.value = session.agentId
        _activeSessionKey.value = session.key
    }

    fun renameSession(session: OpenClawSession, title: String) {
        scope.launch {
            openClaw.renameSession(session, title).onFailure {
                showBanner("Rename failed. Check your connection or try a different title.")
            }
        }
    }

    /**
     * Unified launcher command router:
     * - "/ha <cmd>" -> Home Assistant Assist
     * - "@<resident> <prompt>" -> OpenClaw resident chat
     * - Otherwise routes to the selected OpenClaw resident.
     */
    fun submitCommand(
        rawInput: String,
        onComplete: (Boolean) -> Unit = {}
    ) {
        val text = rawInput.trim()
        if (text.isEmpty()) return onComplete(false)

        if (text.startsWith("/ha ", ignoreCase = true)) {
            val command = text.drop(4).trim()
            scope.launch {
                homeAssistant.sendAssistCommand(command)
                    .onSuccess { showBanner("Assist: ${it.speech}") }
                    .onFailure { showBanner(it.message ?: "Home Assistant Assist failed") }
                    .also { onComplete(it.isSuccess) }
            }
            return
        }

        val initialAgent = _selectedAgentId.value
        val initialKey = _activeSessionKey.value
        val target = resolveChatTarget(text, initialAgent, initialKey, agents.value, sessions.value)
        if (target == null) {
            showBanner("Select an available resident and conversation before sending.")
            return onComplete(false)
        }
        sendToChat(target, onComplete)
    }

    internal fun shareWithGroup(post: GroupConfirmation, complete: (Boolean) -> Unit) {
        scope.launch {
            if (activeSessionKey.value != post.key || selectedAgentId.value != "household-group") {
                complete(false)
                return@launch
            }
            val result = openClaw.shareWithGroup(post)
            val failure = result.exceptionOrNull()
            if (failure != null) showBanner(failure.message ?: "Check Telegram before retrying.")
            complete(result.isSuccess || failure is GroupAlreadyPosted)
        }
    }

    internal fun sendToChat(target: ChatTarget, onComplete: (Boolean) -> Unit) {
        val initialAgent = _selectedAgentId.value
        val initialKey = _activeSessionKey.value
        scope.launch {
            val result = if (target.file != null) {
                if (target.sessionKey != null || target.agentId != "owner") return@launch onComplete(false)
                openClaw.sendPrivateFile(target.prompt, target.file)
            } else openClaw.sendMessage(target.agentId, target.sessionKey, target.prompt, target.expectedSessionId)
            result.onSuccess { resolvedKey ->
                    if (target.track) {
                        sessions.value.singleOrNull { it.key == resolvedKey && it.agentId == target.agentId }
                            ?.let { work.follow(it, parentId = target.parentId) }
                    }
                    if (_selectedAgentId.value == initialAgent && _activeSessionKey.value == initialKey) {
                        _selectedAgentId.value = target.agentId
                        _activeSessionKey.value = resolvedKey
                    }
                }
                .onFailure { showBanner(it.message ?: "Failed to send message") }
                .also { onComplete(it.isSuccess) }
        }
    }

    fun abortActiveChat() {
        val key = _activeSessionKey.value ?: return
        scope.launch { openClaw.abortChat(key).onFailure { showBanner("Couldn’t stop the reply") } }
    }

    fun resolveApproval(approval: ExecApprovalRequest, decision: ExecApprovalDecision) {
        scope.launch {
            openClaw.resolveApproval(approval, decision)
                .onSuccess { showBanner("${decision.label}: ${approval.command.take(40)}") }
                .onFailure { showBanner(it.message ?: "Approval resolution failed") }
        }
    }

    fun setHaFilter(category: HaFilterCategory) {
        _haFilter.value = category
    }

    internal fun closeGarage(alert: com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeAlert, cover: HaEntity, generation: Int) {
        scope.launch {
            homeAssistant.closeGarage(alert, cover, generation)
                .onSuccess { showBanner("Close requested · Check the door status") }
                .onFailure { showBanner(it.message ?: "Check Home Assistant for the door status") }
        }
    }

    fun toggleHaEntity(entity: HaEntity) {
        scope.launch {
            homeAssistant.toggleEntity(entity)
                .onFailure { showBanner(it.message ?: "Home Assistant action failed") }
        }
    }

    fun setLightBrightness(entityId: String, pct: Int) {
        scope.launch {
            homeAssistant.setLightBrightness(entityId, pct)
                .onFailure { showBanner(it.message ?: "Failed to set brightness") }
        }
    }

    fun setClimateTemp(entityId: String, temp: Double) {
        scope.launch {
            homeAssistant.setClimateTemperature(entityId, temp)
                .onFailure { showBanner(it.message ?: "Failed to set temperature") }
        }
    }

    fun togglePinnedEntity(entityId: String) {
        scope.launch {
            configRepository.togglePinnedEntity(entityId)
        }
    }

    fun addTodoItem(accountGeneration: Int, todoEntityId: String, item: String, onResult: (Boolean) -> Unit) {
        scope.launch {
            if (accountGeneration != homeAssistant.accountGeneration.value) {
                onResult(false)
                return@launch
            }
            val result = homeAssistant.addTodoItem(todoEntityId, item)
            if (accountGeneration == homeAssistant.accountGeneration.value) {
                result.onFailure { showBanner(it.message ?: "Failed to add item") }
                onResult(result.isSuccess)
            }
        }
    }

    fun setTodoCompleted(accountGeneration: Int, todoEntityId: String, item: HaTodoItem, completed: Boolean) {
        scope.launch {
            if (accountGeneration != homeAssistant.accountGeneration.value) return@launch
            val result = homeAssistant.setTodoCompleted(todoEntityId, item, completed)
            if (accountGeneration == homeAssistant.accountGeneration.value) {
                result.onFailure { showBanner("Couldn’t update this item. Check the list in Home Assistant.") }
            }
        }
    }

    fun selectTmuxWindow(target: String) = tmux.selectWindow(target)

    fun refreshTmux() = tmux.refreshNow()

    fun sendTmuxCommand(cmd: String) {
        scope.launch {
            tmux.sendKeys(text = cmd, enter = true)
                .onFailure { showBanner(it.message ?: "tmux send failed") }
        }
    }

    fun sendTmuxSpecialKey(key: String) {
        scope.launch {
            tmux.sendKeys(specialKey = key)
                .onFailure { showBanner(it.message ?: "tmux key failed") }
        }
    }

    fun createTmuxWindow() {
        scope.launch {
            tmux.createNewWindow()
                .onFailure { showBanner(it.message ?: "Could not open tmux window") }
        }
    }

    fun saveConfig(newConfig: OpenClawConfig) {
        scope.launch {
            configRepository.saveConfig(newConfig)
            showBanner(if (newConfig.demoMode) "Demo preview enabled" else "Settings saved — reconnecting")
        }
    }

    fun saveConfigPatch(patch: OpenClawConfigPatch, onSaved: ((Boolean) -> Unit)? = null) {
        scope.launch {
            try {
                configRepository.applyPatch(patch)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (onSaved == null) throw failure
                onSaved(false)
                return@launch
            }
            showBanner(if (patch.demoMode == true) "Demo preview enabled" else "Settings saved — reconnecting")
            onSaved?.invoke(true)
        }
    }

    fun refreshUpdateCard() {
        val age = lastUpdateCheckMs?.let { android.os.SystemClock.elapsedRealtime() - it } ?: return
        val state = _updateState.value
        if ((age >= 60_000L && (state is UpdateState.UpToDate || state is UpdateState.Idle)) ||
            (age >= 15_000L && state is UpdateState.Error && state.retryCheck)
        ) {
            checkForUpdates(manual = false)
        }
    }

    fun checkForUpdates(manual: Boolean = true, overrideUrl: String? = null) {
        val url = overrideUrl?.trim()?.takeIf { it.isNotEmpty() } ?: config.value.updateFeedUrl
        if (url.isBlank()) {
            if (manual) _updateState.value = UpdateState.Error("Set an Update Feed URL first")
            return
        }
        if (_updateState.value is UpdateState.Downloading || _updateState.value is UpdateState.ReadyToInstall) return
        if (checkingFeed?.isActive == true) return
        lastUpdateCheckMs = android.os.SystemClock.elapsedRealtime()
        checkingFeed = scope.launch {
            if (manual) _updateState.value = UpdateState.Checking
            updateManager.checkForUpdate(url, appVersionCode)
                .onSuccess { manifest ->
                    if (manifest != null) {
                        _updateState.value = UpdateState.Available(manifest)
                        if (manual) showBanner("Update v${manifest.versionName} available")
                    } else {
                        _updateState.value = UpdateState.UpToDate(appVersionName)
                        if (manual) showBanner("Already on latest (v$appVersionName)")
                    }
                }
                .onFailure { err ->
                    if (manual || _updateState.value is UpdateState.Error || _updateState.value is UpdateState.UpToDate) {
                        val msg = err.message ?: "Update check failed"
                        _updateState.value = UpdateState.Error(msg, retryCheck = err is FeedUnavailable && err.retryNow)
                        if (manual) showBanner(msg)
                    }
                }
        }
    }

    fun downloadAndInstallUpdate(context: Context = appContext, manifest: UpdateManifest) {
        if (_updateState.value is UpdateState.Downloading) return
        scope.launch {
            _updateState.value = UpdateState.Downloading(manifest, 0)
            updateManager.downloadUpdate(context, manifest) { pct ->
                _updateState.value = UpdateState.Downloading(manifest, pct)
            }.onSuccess { apkFile ->
                _updateState.value = UpdateState.ReadyToInstall(manifest, apkFile)
                handleInstallLaunchResult(updateManager.verifyAndLaunchInstaller(context, apkFile))
            }.onFailure { err ->
                val msg = err.message ?: "Download failed"
                _updateState.value = UpdateState.Error(msg)
                showBanner(msg)
            }
        }
    }

    fun installDownloadedUpdate(context: Context = appContext, apkFile: File) {
        scope.launch {
            handleInstallLaunchResult(updateManager.verifyAndLaunchInstaller(context, apkFile))
        }
    }

    private fun handleInstallLaunchResult(result: AppUpdateManager.InstallLaunchResult) {
        when (result) {
            AppUpdateManager.InstallLaunchResult.LAUNCHED -> Unit
            AppUpdateManager.InstallLaunchResult.PERMISSION_REQUIRED -> {
                showBanner("Allow \"Install unknown apps\" for OpenClaw, then tap Install again")
            }
            AppUpdateManager.InstallLaunchResult.SIGNATURE_MISMATCH -> {
                val msg = com.zeitlinfamily.openclawlauncher.data.update.OtaSignatureVerifier.SIGNATURE_MISMATCH_MESSAGE
                _updateState.value = UpdateState.Error(msg)
                showBanner(msg)
            }
            AppUpdateManager.InstallLaunchResult.FAILED -> {
                showBanner("Unable to launch Android installer")
            }
        }
    }

    fun dismissBanner() {
        _statusBanner.value = null
    }

    fun attachTerminalUiClient(client: TerminalSessionClient): () -> Unit =
        localTerminal?.attachUiClient(client) ?: {}

    fun restartLocalTerminal() {
        localTerminal?.restartSession()
    }

    fun sendTerminalBytes(bytes: ByteArray) {
        localTerminal?.sendBytes(bytes)
    }

    fun showBanner(message: String) {
        _statusBanner.value = message
    }

    fun evaluateSmartspace(dateLabel: String): SmartspaceUiModel =
        smartspaceEngine.evaluate(
            SmartspaceContext(
                dateLabel = dateLabel,
                homeSummary = haSummary.value,
                updateState = updateState.value
            )
        )

    fun search(
        query: String,
        apps: List<LauncherAppRef> = emptyList(),
        limit: Int = 6
    ): List<SearchResult> =
        searchEngine.search(
            rawQuery = query,
            index = SearchIndex(
                apps = apps,
                entities = if (haConnection.value.status == com.zeitlinfamily.openclawlauncher.data.homeassistant.HaConnectionStatus.CONNECTED)
                    haEntities.value.values.toList() else emptyList(),
                agents = agents.value,
                tmuxWindows = tmuxWindows.value
            ),
            limit = limit
        )

    companion object {
        private const val REACTIVE_REFRESH_COOLDOWN_MS = 15_000L

        @Volatile
        private var instance: OpenClawRuntime? = null

        // Called on the main thread. Returning Home must never initialize a dormant runtime.
        private var pausedAtMs: Long? = null

        fun onLauncherPaused() {
            SocketRetry.launcherVisible = false
            pausedAtMs = android.os.SystemClock.elapsedRealtime()
        }

        fun onLauncherResumed() {
            SocketRetry.launcherVisible = true
            instance?.homeAlerts?.refresh()
            instance?.work?.refresh()
            val start = pausedAtMs ?: return
            pausedAtMs = null
            instance?.routes?.resumed(android.os.SystemClock.elapsedRealtime() - start)
        }

        fun getInstance(context: Context): OpenClawRuntime {
            return instance ?: synchronized(this) {
                instance ?: OpenClawRuntime(context.applicationContext).also { instance = it }
            }
        }
    }
}
