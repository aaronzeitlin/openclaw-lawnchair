package com.zeitlinfamily.openclawlauncher.ui

import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.tmux.isValidSshCommandHost
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.openclaw.GatewayConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAuthMode
import com.zeitlinfamily.openclawlauncher.data.update.UpdateState
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawConfigPatch
import com.zeitlinfamily.openclawlauncher.runtime.changesGateway
import com.zeitlinfamily.openclawlauncher.runtime.changesHome
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors
import com.zeitlinfamily.openclawlauncher.ui.theme.OpenClawLauncherTheme

/**
 * Minimal, ViewModel-free Compose settings screen for OpenClaw & Home Assistant.
 * Keeps daily actions (Sign in / Sign out / Updates) front-and-center and tucks
 * server URLs, manual tokens, SSH, and Demo Mode inside a collapsed Advanced section.
 */
@Composable
fun OpenClawSettingsContent(
    runtime: OpenClawRuntime,
    onSignInOpenClaw: ((issuerUrl: String, clientId: String) -> Unit)? = null,
    onSignInHomeAssistant: ((haUrl: String) -> Unit)? = null,
    onCheckForUpdates: ((feedUrl: String) -> Unit)? = null,
    onInstallUpdate: (() -> Unit)? = null,
    shortcuts: List<ChatShortcut>? = null,
    onClose: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val config by runtime.config.collectAsState()
    val openClawConnection by runtime.openClawConnection.collectAsState()
    val haConnection by runtime.haConnection.collectAsState()
    val updateState by runtime.updateState.collectAsState()

    var showAdvanced by rememberSaveable { mutableStateOf(false) }

    var openClawUrl by rememberSaveable(config) { mutableStateOf(config.openClawUrl) }
    var authMode by rememberSaveable(config) { mutableStateOf(config.openClawAuthMode) }
    var openClawCred by remember(config) { mutableStateOf(config.openClawCredential) }
    var openClawOidcIssuer by rememberSaveable(config) { mutableStateOf(config.openClawOidcIssuer) }
    var openClawOidcClientId by rememberSaveable(config) { mutableStateOf(config.openClawOidcClientId) }
    var defaultAgentId by rememberSaveable(config) { mutableStateOf(config.defaultAgentId) }
    var haUrl by rememberSaveable(config) { mutableStateOf(config.homeAssistantUrl) }
    var haToken by remember(config) { mutableStateOf(config.homeAssistantToken) }
    var sshHost by rememberSaveable(config) { mutableStateOf(config.sshHost) }
    var sshAlias by rememberSaveable(config) { mutableStateOf(config.sshAlias) }
    var sshUser by rememberSaveable(config) { mutableStateOf(config.sshUser) }
    val shortcutInvalid = sshAlias.isNotBlank() && (':' in sshAlias || !isValidSshCommandHost(sshAlias.trim()))
    val shortcutHostInvalid = sshAlias.isNotBlank() && !isValidSshCommandHost(sshHost.trim())
    var sshPassword by remember(config) { mutableStateOf(config.sshPassword) }
    var sshPrivateKey by remember(config) { mutableStateOf(config.sshPrivateKey) }
    var updateFeedUrl by rememberSaveable(config) { mutableStateOf(config.updateFeedUrl) }
    var demoMode by rememberSaveable(config) { mutableStateOf(config.demoMode) }

    var showClawSecret by rememberSaveable { mutableStateOf(false) }
    var showHaSecret by rememberSaveable { mutableStateOf(false) }
    var showOpenClawWebSignIn by remember { mutableStateOf(false) }
    var showHaWebSignIn by remember { mutableStateOf(false) }

    fun triggerOpenClawSignIn() {
        runtime.saveConfigPatch(
            OpenClawConfigPatch(
                openClawUrl = openClawUrl,
                openClawOidcIssuer = openClawOidcIssuer,
                openClawOidcClientId = openClawOidcClientId
            )
        )
        if (onSignInOpenClaw != null) {
            onSignInOpenClaw(openClawOidcIssuer, openClawOidcClientId)
            return
        }
        val cleanClient = openClawOidcClientId.trim()
        if (cleanClient.isNotEmpty()) {
            val authUrl = runtime.startOpenClawPkceSignIn(openClawOidcIssuer, cleanClient, openClawUrl)
            if (authUrl != null) {
                runCatching {
                    val customTabsIntent = CustomTabsIntent.Builder().build()
                    customTabsIntent.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    customTabsIntent.launchUrl(context, Uri.parse(authUrl))
                }.onFailure {
                    showOpenClawWebSignIn = true
                }
                return
            }
        }
        showOpenClawWebSignIn = true
    }

    fun triggerHaSignIn() {
        runtime.saveConfigPatch(OpenClawConfigPatch(homeAssistantUrl = haUrl))
        if (onSignInHomeAssistant != null) {
            onSignInHomeAssistant(haUrl)
        } else {
            showHaWebSignIn = true
        }
    }

    fun triggerCheckUpdates() {
        if (onCheckForUpdates != null) {
            onCheckForUpdates(updateFeedUrl)
        } else {
            runtime.checkForUpdates(manual = true, overrideUrl = updateFeedUrl)
        }
    }

    fun triggerInstallUpdate() {
        if (onInstallUpdate != null) {
            onInstallUpdate()
            return
        }
        when (val state = updateState) {
            is UpdateState.Available -> runtime.downloadAndInstallUpdate(context, state.manifest)
            is UpdateState.ReadyToInstall -> runtime.installDownloadedUpdate(context, state.apkFile)
            else -> Unit
        }
    }

    fun saveAdvanced() {
        val target = OpenClawConfigPatch(
            openClawUrl = openClawUrl,
            openClawAuthMode = authMode,
            openClawCredential = openClawCred,
            openClawOidcIssuer = openClawOidcIssuer,
            openClawOidcClientId = openClawOidcClientId,
            defaultAgentId = defaultAgentId,
            homeAssistantUrl = haUrl,
            homeAssistantToken = haToken,
            sshHost = sshHost,
            sshAlias = sshAlias,
            sshUser = sshUser,
            sshPassword = sshPassword,
            sshPrivateKey = sshPrivateKey,
            updateFeedUrl = updateFeedUrl,
            demoMode = demoMode
        )
        runtime.saveConfigPatch(target)
        runtime.showBanner(if (target.changesGateway(config) || target.changesHome(config)) {
            "Connection changed. Sign in again for that service."
        } else "Saved")
    }

    val clawConnected = !config.demoMode && openClawConnection.status == GatewayConnectionStatus.CONNECTED
    val clawHasAuth = config.openClawCredential.isNotBlank() || config.openClawRefreshToken.isNotBlank()
    val clawConfigured = !config.demoMode && !openClawConnection.requiresSignIn
    val clawStatus = when {
        config.demoMode -> "Preview mode"
        clawConnected -> "Connected"
        clawConfigured -> "Reconnecting…"
        else -> "Sign in required"
    }

    val haConnected = !config.demoMode && haConnection.status == HaConnectionStatus.CONNECTED
    val haHasAuth = config.homeAssistantToken.isNotBlank() || config.homeAssistantRefreshToken.isNotBlank()
    val haConfigured = !config.demoMode && !haConnection.requiresSignIn
    val haStatus = when {
        config.demoMode -> "Preview mode"
        haConnected -> "Connected"
        haConfigured -> "Reconnecting…"
        else -> "Sign in required"
    }

    val updateNotes = when (val state = updateState) {
        is UpdateState.Available -> state.manifest.notes.trim()
        is UpdateState.Downloading -> state.manifest.notes.trim()
        is UpdateState.ReadyToInstall -> state.manifest.notes.trim()
        else -> ""
    }

    val updateVersionLabel = when (val state = updateState) {
        is UpdateState.Available -> "v${runtime.appVersionName} → v${state.manifest.versionName}"
        is UpdateState.Downloading -> "v${runtime.appVersionName} → v${state.manifest.versionName}"
        is UpdateState.ReadyToInstall -> "v${runtime.appVersionName} → v${state.manifest.versionName}"
        else -> "v${runtime.appVersionName}"
    }

    val updateButtonLabel = when (val state = updateState) {
        is UpdateState.Checking -> "Checking…"
        is UpdateState.Available -> "Install v${state.manifest.versionName}"
        is UpdateState.Downloading -> "Downloading ${state.progressPct}%…"
        is UpdateState.ReadyToInstall -> "Install v${state.manifest.versionName}"
        is UpdateState.UpToDate -> "Up to date"
        is UpdateState.Error -> "Retry update check"
        UpdateState.Idle -> "Check for Updates"
    }

    OpenClawLauncherTheme {
        Box(modifier = Modifier.fillMaxSize()) {
            Surface(
                color = LauncherColors.SolidObsidian,
                modifier = Modifier.fillMaxSize()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (onClose != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "OpenClaw",
                                style = MaterialTheme.typography.headlineSmall,
                                color = LauncherColors.TextPrimary
                            )
                            IconButton(onClick = onClose) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Close",
                                    tint = LauncherColors.TextSecondary
                                )
                            }
                        }
                    }

                    SimpleAccountCard(
                        title = "OpenClaw",
                        status = clawStatus,
                        connected = clawConnected,
                        accent = LauncherColors.OpenClawCyan,
                        primaryLabel = if (clawConfigured) "Reconnect" else if (openClawOidcClientId.isNotBlank()) "Sign in with Passkey" else "Sign in",
                        showSignOut = clawHasAuth,
                        onPrimary = if (clawConfigured) runtime::reconnectOpenClaw else ::triggerOpenClawSignIn,
                        onSignOut = runtime::clearOpenClawAuth
                    )

                    SimpleAccountCard(
                        title = "Home Assistant",
                        status = haStatus,
                        connected = haConnected,
                        accent = LauncherColors.HomeEmerald,
                        primaryLabel = if (haConfigured) "Reconnect" else "Sign in",
                        showSignOut = haHasAuth,
                        onPrimary = if (haConfigured) runtime::reconnectHomeAssistant else ::triggerHaSignIn,
                        onSignOut = runtime::clearHomeAssistantAuth
                    )

                    // Compact Updates card
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = LauncherColors.Surface,
                        border = BorderStroke(0.75.dp, LauncherColors.BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "App Updates",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = LauncherColors.TextPrimary
                                    )
                                    Text(
                                        text = updateVersionLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = LauncherColors.TextMuted
                                    )
                                }
                                OutlinedButton(
                                    enabled = updateState !is UpdateState.Checking && updateState !is UpdateState.Downloading,
                                    onClick = {
                                        when (updateState) {
                                            is UpdateState.Available, is UpdateState.ReadyToInstall -> triggerInstallUpdate()
                                            is UpdateState.Checking, is UpdateState.Downloading -> Unit
                                            else -> triggerCheckUpdates()
                                        }
                                    },
                                    border = BorderStroke(1.dp, LauncherColors.OpenClawCyan.copy(alpha = 0.55f)),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(updateButtonLabel, color = LauncherColors.OpenClawCyan)
                                }
                            }

                            if (updateNotes.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = LauncherColors.GlassPill,
                                    border = BorderStroke(0.5.dp, LauncherColors.BorderSubtle),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "What's new",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = LauncherColors.OpenClawCyan
                                        )
                                        Text(
                                            text = updateNotes,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = LauncherColors.TextSecondary
                                        )
                                    }
                                }
                            }

                            val updateError = updateState as? UpdateState.Error
                            if (updateError != null && updateError.message.isNotBlank()) {
                                Text(
                                    text = updateError.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = LauncherColors.AlertCoral
                                )
                            }
                        }
                    }

                    if (shortcuts != null) ChatShortcutsCard(shortcuts)

                    // Collapsible Advanced / Server Setup
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = LauncherColors.Surface,
                        border = BorderStroke(0.75.dp, LauncherColors.BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showAdvanced = !showAdvanced }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Advanced & Server Setup",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = LauncherColors.TextSecondary
                                )
                                Icon(
                                    imageVector = if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = if (showAdvanced) "Collapse" else "Expand",
                                    tint = LauncherColors.TextMuted
                                )
                            }

                            AnimatedVisibility(visible = showAdvanced) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "Demo Preview Mode",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = LauncherColors.TextPrimary
                                        )
                                        Switch(
                                            checked = demoMode,
                                            onCheckedChange = { enabled ->
                                                demoMode = enabled
                                                runtime.setDemoMode(enabled)
                                            },
                                            colors = SwitchDefaults.colors(checkedTrackColor = LauncherColors.OpenClawCyan)
                                        )
                                    }

                                    OutlinedTextField(
                                        value = openClawUrl,
                                        onValueChange = { openClawUrl = it },
                                        label = { Text("OpenClaw Gateway URL") },
                                        singleLine = true,
                                        colors = settingsFieldColors(),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    OutlinedTextField(
                                        value = openClawOidcIssuer,
                                        onValueChange = { openClawOidcIssuer = it },
                                        label = { Text("Pocket ID Issuer URL") },
                                        singleLine = true,
                                        colors = settingsFieldColors(),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    OutlinedTextField(
                                        value = openClawOidcClientId,
                                        onValueChange = { openClawOidcClientId = it },
                                        label = { Text("Pocket ID OIDC Client ID") },
                                        singleLine = true,
                                        colors = settingsFieldColors(),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    OutlinedTextField(
                                        value = defaultAgentId,
                                        onValueChange = { defaultAgentId = it },
                                        label = { Text("Default Resident ID") },
                                        singleLine = true,
                                        colors = settingsFieldColors(),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    OutlinedTextField(
                                        value = openClawCred,
                                        onValueChange = { openClawCred = it },
                                        label = { Text("Manual OpenClaw Token / Cookie") },
                                        singleLine = true,
                                        visualTransformation = if (showClawSecret) VisualTransformation.None else PasswordVisualTransformation(),
                                        trailingIcon = {
                                            IconButton(onClick = { showClawSecret = !showClawSecret }) {
                                                Icon(
                                                    imageVector = if (showClawSecret) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                    contentDescription = "Toggle visibility",
                                                    tint = LauncherColors.TextMuted
                                                )
                                            }
                                        },
                                        colors = settingsFieldColors(),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    OutlinedTextField(
                                        value = haUrl,
                                        onValueChange = { haUrl = it },
                                        label = { Text("Home Assistant URL") },
                                        singleLine = true,
                                        colors = settingsFieldColors(),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    OutlinedTextField(
                                        value = haToken,
                                        onValueChange = { haToken = it },
                                        label = { Text("Manual HA Access Token") },
                                        singleLine = true,
                                        visualTransformation = if (showHaSecret) VisualTransformation.None else PasswordVisualTransformation(),
                                        trailingIcon = {
                                            IconButton(onClick = { showHaSecret = !showHaSecret }) {
                                                Icon(
                                                    imageVector = if (showHaSecret) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                    contentDescription = "Toggle visibility",
                                                    tint = LauncherColors.TextMuted
                                                )
                                            }
                                        },
                                        colors = settingsFieldColors(),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    OutlinedTextField(
                                        value = sshHost,
                                        onValueChange = { sshHost = it },
                                        label = { Text("SSH Host") },
                                        isError = shortcutHostInvalid,
                                        supportingText = if (shortcutHostInvalid) ({ Text("Enter a hostname or IP with an optional port.") }) else null,
                                        singleLine = true,
                                        colors = settingsFieldColors(),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    OutlinedTextField(
                                        value = sshAlias,
                                        onValueChange = { sshAlias = it },
                                        label = { Text("SSH Shortcut (optional)") },
                                        isError = shortcutInvalid,
                                        supportingText = {
                                            Text(
                                                if (shortcutInvalid) "Enter a hostname-style name without a port."
                                                else "Type this name in Terminal to use the SSH Host above."
                                            )
                                        },
                                        singleLine = true,
                                        colors = settingsFieldColors(),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    OutlinedTextField(
                                        value = sshUser,
                                        onValueChange = { sshUser = it },
                                        label = { Text("SSH Username") },
                                        singleLine = true,
                                        colors = settingsFieldColors(),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    OutlinedTextField(
                                        value = sshPassword,
                                        onValueChange = { sshPassword = it },
                                        label = { Text("SSH Password (optional)") },
                                        singleLine = true,
                                        visualTransformation = PasswordVisualTransformation(),
                                        colors = settingsFieldColors(),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    OutlinedTextField(
                                        value = sshPrivateKey,
                                        onValueChange = { sshPrivateKey = it },
                                        label = { Text("SSH Private Key (optional)") },
                                        maxLines = 4,
                                        colors = settingsFieldColors(),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    OutlinedTextField(
                                        value = updateFeedUrl,
                                        onValueChange = { updateFeedUrl = it },
                                        label = { Text("OTA Update Feed URL") },
                                        singleLine = true,
                                        colors = settingsFieldColors(),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    Spacer(modifier = Modifier.height(4.dp))
                                    Button(
                                        onClick = ::saveAdvanced,
                                        enabled = !shortcutInvalid && !shortcutHostInvalid,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = LauncherColors.OpenClawCyan,
                                            contentColor = LauncherColors.SolidObsidian
                                        ),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Save Advanced Settings")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (showOpenClawWebSignIn) {
                OpenClawSignInOverlay(
                    openClawUrl = openClawUrl,
                    onSignedIn = { cookie ->
                        showOpenClawWebSignIn = false
                        runtime.onOpenClawSignedIn(cookie, overrideUrl = openClawUrl)
                    },
                    onDismiss = { showOpenClawWebSignIn = false }
                )
            }

            if (showHaWebSignIn) {
                HomeAssistantSignInOverlay(
                    authorizeUrl = runtime.buildHomeAssistantAuthorizeUrl(haUrl),
                    onAuthCode = { code ->
                        showHaWebSignIn = false
                        runtime.handleHomeAssistantAuthCode(code, overrideUrl = haUrl)
                    },
                    onDismiss = { showHaWebSignIn = false }
                )
            }
        }
    }
}

@Composable
private fun SimpleAccountCard(
    title: String,
    status: String,
    connected: Boolean,
    accent: Color,
    primaryLabel: String,
    showSignOut: Boolean,
    onPrimary: () -> Unit,
    onSignOut: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = LauncherColors.Surface,
        border = BorderStroke(
            width = 0.75.dp,
            color = if (connected) accent.copy(alpha = 0.45f) else LauncherColors.BorderSubtle
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(if (connected) accent else LauncherColors.TextMuted)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = LauncherColors.TextPrimary
                    )
                    Text(
                        text = status,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (connected) accent else LauncherColors.TextSecondary
                    )
                }
                if (showSignOut) {
                    TextButton(onClick = onSignOut) {
                        Text("Sign out", color = LauncherColors.AlertCoral)
                    }
                }
            }

            if (!connected) {
                Button(
                    onClick = onPrimary,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = LauncherColors.SolidObsidian
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(primaryLabel)
                }
            }
        }
    }
}

@Composable
private fun settingsFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = LauncherColors.OpenClawCyan,
    unfocusedBorderColor = LauncherColors.Border,
    focusedTextColor = LauncherColors.TextPrimary,
    unfocusedTextColor = LauncherColors.TextPrimary,
    focusedLabelColor = LauncherColors.OpenClawCyan,
    unfocusedLabelColor = LauncherColors.TextSecondary
)
