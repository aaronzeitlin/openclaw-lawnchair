package com.zeitlinfamily.openclawlauncher.runtime

import android.content.Context
import android.net.Uri
import androidx.core.content.pm.PackageInfoCompat
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaAssistResult
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaConnectionState
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaEntity
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaFilterCategory
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaTodoItem
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeAssistantAuthManager
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeAssistantClient
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeSummary
import com.zeitlinfamily.openclawlauncher.data.openclaw.ExecApprovalDecision
import com.zeitlinfamily.openclawlauncher.data.openclaw.ExecApprovalRequest
import com.zeitlinfamily.openclawlauncher.data.openclaw.GatewayConnectionState
import com.zeitlinfamily.openclawlauncher.data.openclaw.HouseholdRoster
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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

enum class OpenClawDeckTab(val label: String) {
    OPENCLAW("OpenClaw"),
    HOME_ASSISTANT("Home"),
    TMUX("tmux")
}

enum class CommandTarget {
    OPENCLAW,
    HOME_ASSISTANT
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
    val streamingBySession: StateFlow<Map<String, String>> = openClaw.streamingBySession
    val pendingApprovals: StateFlow<List<ExecApprovalRequest>> = openClaw.pendingApprovals

    val haConnection: StateFlow<HaConnectionState> = homeAssistant.connectionState
    val haEntities: StateFlow<Map<String, HaEntity>> = homeAssistant.entities
    val haSummary: StateFlow<HomeSummary> = homeAssistant.summary
    val haTodoItems: StateFlow<Map<String, List<HaTodoItem>>> = homeAssistant.todoItems
    val lastAssistResult: StateFlow<HaAssistResult?> = homeAssistant.lastAssistResult

    val tmuxConnection: StateFlow<TmuxConnectionState> = tmux.connectionState
    val tmuxWindows: StateFlow<List<TmuxWindow>> = tmux.windows
    val tmuxSelectedTarget: StateFlow<String?> = tmux.selectedTarget
    val tmuxPaneOutput: StateFlow<String> = tmux.paneOutput

    private val _activeDeckTab = MutableStateFlow(OpenClawDeckTab.OPENCLAW)
    val activeDeckTab: StateFlow<OpenClawDeckTab> = _activeDeckTab.asStateFlow()

    private val _selectedAgentId = MutableStateFlow("owner")
    val selectedAgentId: StateFlow<String> = _selectedAgentId.asStateFlow()

    private val _activeSessionKey = MutableStateFlow<String?>(null)
    val activeSessionKey: StateFlow<String?> = _activeSessionKey.asStateFlow()

    private val _haFilter = MutableStateFlow(HaFilterCategory.FAVORITES)
    val haFilter: StateFlow<HaFilterCategory> = _haFilter.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val updateState: StateFlow<UpdateState> = _updateState.asStateFlow()

    val appVersionName: String
    val appVersionCode: Int

    private var lastAppliedConfig: OpenClawConfig? = null
    private var didAutoCheckUpdates: Boolean = false
    private var pendingOidcIssuer: String = OpenClawAuthManager.DEFAULT_ISSUER_URL
    private var pendingOidcClientId: String = ""

    init {
        val pkgInfo = runCatching {
            appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        }.getOrNull()
        appVersionName = pkgInfo?.versionName ?: "0.0.0"
        appVersionCode = pkgInfo?.let { PackageInfoCompat.getLongVersionCode(it).toInt() } ?: 1

        scope.launch {
            configRepository.configFlow
                .distinctUntilChanged()
                .collect { cfg ->
                    val prev = lastAppliedConfig
                    lastAppliedConfig = cfg
                    if (prev == null) {
                        _selectedAgentId.value = cfg.defaultAgentId
                    }
                    val connectionChanged = prev == null ||
                        prev.demoMode != cfg.demoMode ||
                        prev.openClawUrl != cfg.openClawUrl ||
                        prev.openClawAuthMode != cfg.openClawAuthMode ||
                        prev.openClawCredential != cfg.openClawCredential ||
                        prev.homeAssistantUrl != cfg.homeAssistantUrl ||
                        prev.homeAssistantToken != cfg.homeAssistantToken ||
                        prev.sshHost != cfg.sshHost ||
                        prev.sshUser != cfg.sshUser ||
                        prev.sshPassword != cfg.sshPassword ||
                        prev.sshPrivateKey != cfg.sshPrivateKey

                    if (connectionChanged) {
                        applyConnections(cfg)
                    }
                    if (!didAutoCheckUpdates && cfg.updateFeedUrl.isNotBlank()) {
                        didAutoCheckUpdates = true
                        checkForUpdates(manual = false, overrideUrl = cfg.updateFeedUrl)
                    }
                }
        }
    }

    private fun applyConnections(cfg: OpenClawConfig) {
        if (cfg.demoMode) {
            openClaw.enableDemoMode()
            homeAssistant.enableDemoMode()
            tmux.enableDemoMode()
            _activeSessionKey.value = "demo:owner:main"
        } else {
            connectOpenClawWithRefresh(cfg)
            connectHomeAssistantWithRefresh(cfg)
            tmux.configure(cfg.sshHost, cfg.sshUser, cfg.sshPassword, cfg.sshPrivateKey)
        }
    }

    private fun connectOpenClawWithRefresh(cfg: OpenClawConfig) {
        val now = System.currentTimeMillis()
        val needsRefresh = cfg.openClawAuthMode == OpenClawAuthMode.OIDC_BEARER &&
            cfg.openClawRefreshToken.isNotBlank() &&
            cfg.openClawOidcClientId.isNotBlank() &&
            (cfg.openClawCredential.isBlank() || (cfg.openClawTokenExpiresAtMs in 1..now))

        if (needsRefresh) {
            scope.launch {
                openClawAuthManager.refreshTokens(
                    issuerUrl = cfg.openClawOidcIssuer,
                    clientId = cfg.openClawOidcClientId,
                    refreshToken = cfg.openClawRefreshToken
                ).onSuccess { tokens ->
                    configRepository.saveOpenClawOidcTokens(
                        idToken = tokens.idToken,
                        refreshToken = tokens.refreshToken,
                        expiresAtMs = tokens.expiresAtMs,
                        issuerUrl = cfg.openClawOidcIssuer,
                        clientId = cfg.openClawOidcClientId
                    )
                    openClaw.connect(cfg.openClawUrl, OpenClawAuthMode.OIDC_BEARER, tokens.idToken)
                }.onFailure {
                    showBanner("OpenClaw token refresh failed — sign in again")
                    openClaw.connect(cfg.openClawUrl, cfg.openClawAuthMode, cfg.openClawCredential)
                }
            }
        } else {
            openClaw.connect(cfg.openClawUrl, cfg.openClawAuthMode, cfg.openClawCredential)
        }
    }

    private fun connectHomeAssistantWithRefresh(cfg: OpenClawConfig) {
        val now = System.currentTimeMillis()
        val needsRefresh = cfg.homeAssistantRefreshToken.isNotBlank() &&
            (cfg.homeAssistantToken.isBlank() || (cfg.homeAssistantTokenExpiresAtMs in 1..now))

        if (needsRefresh) {
            scope.launch {
                haAuthManager.refreshAccessToken(cfg.homeAssistantUrl, cfg.homeAssistantRefreshToken)
                    .onSuccess { tokens ->
                        configRepository.saveHomeAssistantOAuthTokens(
                            accessToken = tokens.accessToken,
                            refreshToken = tokens.refreshToken,
                            expiresAtMs = tokens.expiresAtMs
                        )
                        homeAssistant.connect(cfg.homeAssistantUrl, tokens.accessToken)
                    }
                    .onFailure {
                        showBanner("HA token refresh failed — sign in again")
                        homeAssistant.connect(cfg.homeAssistantUrl, cfg.homeAssistantToken)
                    }
            }
        } else {
            homeAssistant.connect(cfg.homeAssistantUrl, cfg.homeAssistantToken)
        }
    }

    fun selectDeckTab(tab: OpenClawDeckTab) {
        _activeDeckTab.value = tab
    }

    fun startOpenClawPkceSignIn(issuerUrl: String, clientId: String): String? {
        val cleanClient = clientId.trim()
        if (cleanClient.isEmpty()) return null
        val cleanIssuer = issuerUrl.trim().ifBlank { OpenClawAuthManager.DEFAULT_ISSUER_URL }
        pendingOidcIssuer = cleanIssuer
        pendingOidcClientId = cleanClient
        return openClawAuthManager.createPkceRequest(cleanIssuer, cleanClient).authorizeUrl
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

    fun handleHomeAssistantAuthCode(code: String) {
        val cleanCode = code.trim()
        if (cleanCode.isEmpty()) return
        val haUrl = config.value.homeAssistantUrl
        scope.launch {
            showBanner("Completing Home Assistant sign-in…")
            haAuthManager.exchangeCodeForTokens(haUrl, cleanCode)
                .onSuccess { tokens ->
                    configRepository.saveHomeAssistantOAuthTokens(
                        accessToken = tokens.accessToken,
                        refreshToken = tokens.refreshToken,
                        expiresAtMs = tokens.expiresAtMs
                    )
                    showBanner("Signed in to Home Assistant")
                }
                .onFailure {
                    showBanner(it.message ?: "Home Assistant sign-in failed")
                }
        }
    }

    private fun handleOpenClawAuthCallback(uri: Uri) {
        val (code, state) = openClawAuthManager.extractCallbackCode(uri) ?: return
        val issuer = pendingOidcIssuer.ifBlank { config.value.openClawOidcIssuer }
        val clientId = pendingOidcClientId.ifBlank { config.value.openClawOidcClientId }
        if (clientId.isBlank()) {
            showBanner("Pocket ID Client ID not set in Settings")
            return
        }
        scope.launch {
            showBanner("Completing OpenClaw Pocket ID sign-in…")
            openClawAuthManager.exchangeCodeForTokens(issuer, clientId, code, state)
                .onSuccess { tokens ->
                    configRepository.saveOpenClawOidcTokens(
                        idToken = tokens.idToken,
                        refreshToken = tokens.refreshToken,
                        expiresAtMs = tokens.expiresAtMs,
                        issuerUrl = issuer,
                        clientId = clientId
                    )
                    showBanner("Signed in to OpenClaw via Pocket ID")
                }
                .onFailure {
                    showBanner(it.message ?: "OpenClaw sign-in failed")
                }
        }
    }

    fun onOpenClawSignedIn(cookie: String) {
        scope.launch {
            configRepository.saveOpenClawCookie(cookie)
            showBanner("Signed in to OpenClaw")
        }
    }

    fun reconnectAll() {
        applyConnections(config.value)
    }

    fun selectAgent(agentId: String) {
        _selectedAgentId.value = agentId
        val matchingSession = sessions.value.firstOrNull { it.agentId == agentId }
        _activeSessionKey.value = matchingSession?.key
        if (matchingSession != null) {
            scope.launch { openClaw.loadHistory(matchingSession.key) }
        }
    }

    fun selectSession(session: OpenClawSession) {
        _selectedAgentId.value = session.agentId
        _activeSessionKey.value = session.key
        scope.launch { openClaw.loadHistory(session.key) }
    }

    fun startNewSession(agentId: String = _selectedAgentId.value) {
        scope.launch {
            openClaw.createSession(agentId)
                .onSuccess { session ->
                    _selectedAgentId.value = session.agentId
                    _activeSessionKey.value = session.key
                }
                .onFailure { showBanner(it.message ?: "Could not create session") }
        }
    }

    /**
     * Unified launcher command router:
     * - "/ha <cmd>" -> Home Assistant Assist
     * - "@<resident> <prompt>" -> OpenClaw resident chat
     * - Otherwise routes to the chosen target (OpenClaw selected resident or HA Assist).
     */
    fun submitCommand(
        rawInput: String,
        defaultTarget: CommandTarget = CommandTarget.OPENCLAW,
        onOpenChat: () -> Unit = {}
    ) {
        val text = rawInput.trim()
        if (text.isEmpty()) return

        if (text.startsWith("/ha ", ignoreCase = true) || defaultTarget == CommandTarget.HOME_ASSISTANT) {
            val haCmd = text.removePrefix("/ha ").removePrefix("/HA ").trim()
            if (haCmd.isNotEmpty()) {
                sendHaAssist(haCmd)
            }
            return
        }

        var agentId = _selectedAgentId.value
        var prompt = text
        if (text.startsWith("@")) {
            val firstSpace = text.indexOf(' ')
            if (firstSpace > 1) {
                val handle = text.substring(1, firstSpace)
                val matched = HouseholdRoster.matchByHandleOrId(handle, agents.value)
                if (matched != null) {
                    agentId = matched.id
                    prompt = text.substring(firstSpace + 1).trim()
                    _selectedAgentId.value = matched.id
                }
            }
        }

        if (prompt.isEmpty()) return
        val sessionKey = if (agentId == _selectedAgentId.value) _activeSessionKey.value else null
        scope.launch {
            openClaw.sendMessage(agentId, sessionKey, prompt)
                .onSuccess { resolvedKey ->
                    _activeSessionKey.value = resolvedKey
                    onOpenChat()
                }
                .onFailure { showBanner(it.message ?: "Failed to send message") }
        }
    }

    fun abortActiveChat() {
        val key = _activeSessionKey.value ?: return
        scope.launch { openClaw.abortChat(key) }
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

    fun addTodoItem(todoEntityId: String, item: String) {
        scope.launch {
            homeAssistant.addTodoItem(todoEntityId, item)
                .onFailure { showBanner(it.message ?: "Failed to add item") }
        }
    }

    fun sendHaAssist(text: String) {
        scope.launch {
            homeAssistant.sendAssistCommand(text)
                .onSuccess { showBanner("Assist: ${it.speech}") }
                .onFailure { showBanner(it.message ?: "Home Assistant Assist failed") }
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

    fun saveConfigPatch(patch: OpenClawConfigPatch) {
        scope.launch {
            configRepository.applyPatch(patch)
            showBanner(if (patch.demoMode == true) "Demo preview enabled" else "Settings saved — reconnecting")
        }
    }

    fun checkForUpdates(manual: Boolean = true, overrideUrl: String? = null) {
        val url = overrideUrl?.trim()?.takeIf { it.isNotEmpty() } ?: config.value.updateFeedUrl
        if (url.isBlank()) {
            if (manual) _updateState.value = UpdateState.Error("Set an Update Feed URL first")
            return
        }
        scope.launch {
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
                    if (manual) {
                        val msg = err.message ?: "Update check failed"
                        _updateState.value = UpdateState.Error(msg)
                        showBanner(msg)
                    }
                }
        }
    }

    fun downloadAndInstallUpdate(context: Context = appContext, manifest: UpdateManifest) {
        scope.launch {
            _updateState.value = UpdateState.Downloading(manifest, 0)
            updateManager.downloadUpdate(manifest, context.cacheDir) { pct ->
                _updateState.value = UpdateState.Downloading(manifest, pct)
            }.onSuccess { apkFile ->
                _updateState.value = UpdateState.ReadyToInstall(manifest, apkFile)
                val launched = updateManager.launchInstaller(context, apkFile)
                if (!launched) {
                    showBanner("Allow \"Install unknown apps\" for OpenClaw, then tap Install again")
                }
            }.onFailure { err ->
                val msg = err.message ?: "Download failed"
                _updateState.value = UpdateState.Error(msg)
                showBanner(msg)
            }
        }
    }

    fun installDownloadedUpdate(context: Context = appContext, apkFile: File) {
        val launched = updateManager.launchInstaller(context, apkFile)
        if (!launched) {
            showBanner("Allow \"Install unknown apps\" for OpenClaw, then tap Install again")
        }
    }

    fun dismissBanner() {
        _statusBanner.value = null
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
                entities = haEntities.value.values.toList(),
                agents = agents.value,
                tmuxWindows = tmuxWindows.value
            ),
            limit = limit
        )

    companion object {
        @Volatile
        private var instance: OpenClawRuntime? = null

        fun getInstance(context: Context): OpenClawRuntime {
            return instance ?: synchronized(this) {
                instance ?: OpenClawRuntime(context.applicationContext).also { instance = it }
            }
        }
    }
}
