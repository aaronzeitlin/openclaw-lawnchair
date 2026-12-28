package com.zeitlinfamily.openclawlauncher.ui

import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.tmux.isValidSshCommandHost
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.openclaw.GatewayConnectionStatus
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawConfigPatch
import com.zeitlinfamily.openclawlauncher.runtime.changesGateway
import com.zeitlinfamily.openclawlauncher.runtime.changesHome
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime

/** Connections share the same scroll surface and color scheme as launcher settings. */
@Composable
fun OpenClawSettingsContent(
    runtime: OpenClawRuntime,
    onSignInOpenClaw: ((issuerUrl: String, clientId: String) -> Unit)? = null,
    onSignInHomeAssistant: ((haUrl: String) -> Unit)? = null,
    onCheckForUpdates: ((feedUrl: String) -> Unit)? = null,
    onInstallUpdate: (() -> Unit)? = null,
    onClose: (() -> Unit)? = null,
    showUpdates: Boolean = true,
    favorite: @Composable () -> Unit = {}
) {
    val context = LocalContext.current
    val config by runtime.config.collectAsState()
    val openClawConnection by runtime.openClawConnection.collectAsState()
    val haConnection by runtime.haConnection.collectAsState()

    // Reset even when a normalized save (e.g. whitespace) emits no new config.
    var formRevision by remember { mutableStateOf(0) }
    var openClawUrl by rememberSaveable(formRevision, config.openClawUrl) { mutableStateOf(config.openClawUrl) }
    val authMode = config.openClawAuthMode
    var openClawCred by remember(formRevision, config) { mutableStateOf(config.openClawCredential) }
    var openClawOidcIssuer by rememberSaveable(formRevision, config.openClawOidcIssuer) { mutableStateOf(config.openClawOidcIssuer) }
    var openClawOidcClientId by rememberSaveable(formRevision, config.openClawOidcClientId) { mutableStateOf(config.openClawOidcClientId) }
    var defaultAgentId by rememberSaveable(formRevision, config.defaultAgentId) { mutableStateOf(config.defaultAgentId) }
    var haUrl by rememberSaveable(formRevision, config.homeAssistantUrl) { mutableStateOf(config.homeAssistantUrl) }
    var haToken by remember(formRevision, config) { mutableStateOf(config.homeAssistantToken) }
    var sshHost by rememberSaveable(formRevision, config.sshHost) { mutableStateOf(config.sshHost) }
    var sshAlias by rememberSaveable(formRevision, config.sshAlias) { mutableStateOf(config.sshAlias) }
    var sshUser by rememberSaveable(formRevision, config.sshUser) { mutableStateOf(config.sshUser) }
    val shortcutInvalid = sshAlias.isNotBlank() && (':' in sshAlias || !isValidSshCommandHost(sshAlias.trim()))
    val shortcutHostInvalid = sshAlias.isNotBlank() && !isValidSshCommandHost(sshHost.trim())
    var sshPassword by remember(formRevision, config) { mutableStateOf(config.sshPassword) }
    var sshPrivateKey by remember(formRevision, config) { mutableStateOf(config.sshPrivateKey) }
    var updateFeedUrl by rememberSaveable(formRevision, config.updateFeedUrl) { mutableStateOf(config.updateFeedUrl) }
    var demoMode by rememberSaveable(formRevision, config.demoMode) { mutableStateOf(config.demoMode) }

    var showClawSecret by remember(formRevision, config) { mutableStateOf(false) }
    var showHaSecret by remember(formRevision, config) { mutableStateOf(false) }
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

    var saving by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    fun saveChanges() {
        if (saving) return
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
        val connectionChanged = target.changesGateway(config) || target.changesHome(config)
        saving = true
        saveFailed = false
        runtime.saveConfigPatch(target) { success ->
            saving = false
            saveFailed = !success
            if (success) {
                formRevision++
                if (connectionChanged) {
                    runtime.showBanner("Connection changed. Sign in again for that service.")
                }
            }
        }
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

    val clawEdited = openClawUrl != config.openClawUrl || openClawOidcIssuer != config.openClawOidcIssuer ||
        openClawOidcClientId != config.openClawOidcClientId || defaultAgentId != config.defaultAgentId ||
        openClawCred != config.openClawCredential
    val homeEdited = haUrl != config.homeAssistantUrl || haToken != config.homeAssistantToken
    val terminalEdited = sshHost != config.sshHost || sshAlias != config.sshAlias || sshUser != config.sshUser ||
        sshPassword != config.sshPassword || sshPrivateKey != config.sshPrivateKey
    val feedEdited = updateFeedUrl != config.updateFeedUrl
    val edited = clawEdited || homeEdited || terminalEdited || feedEdited

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (onClose != null) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Connections", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                        IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Close") }
                    }
                }

                ConnectionGroup(
                    title = "OpenClaw", detail = clawStatus, edited = clawEdited,
                    primary = if (clawConnected) null else {
                        {
                            Button(
                                enabled = !edited && !saving,
                                onClick = if (clawConfigured) runtime::reconnectOpenClaw else ::triggerOpenClawSignIn,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(if (clawConfigured) "Reconnect" else if (openClawOidcClientId.isNotBlank()) "Sign in with Passkey" else "Sign in")
                            }
                        }
                    }
                ) {
                    OutlinedTextField(
                        readOnly = saving,
                        value = openClawUrl,
                        onValueChange = { openClawUrl = it },
                        label = { Text("OpenClaw Gateway URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        readOnly = saving,
                        value = openClawOidcIssuer,
                        onValueChange = { openClawOidcIssuer = it },
                        label = { Text("Pocket ID Issuer URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        readOnly = saving,
                        value = openClawOidcClientId,
                        onValueChange = { openClawOidcClientId = it },
                        label = { Text("Pocket ID OIDC Client ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        readOnly = saving,
                        value = defaultAgentId,
                        onValueChange = { defaultAgentId = it },
                        label = { Text("Default Resident ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        readOnly = saving,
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
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (clawHasAuth) SignOutButton(!edited && !saving, runtime::clearOpenClawAuth)
                }

                ConnectionGroup(
                    title = "Home Assistant", detail = haStatus, edited = homeEdited,
                    primary = if (haConnected) null else {
                        {
                            Button(
                                enabled = !edited && !saving,
                                onClick = if (haConfigured) runtime::reconnectHomeAssistant else ::triggerHaSignIn,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(if (haConfigured) "Reconnect" else "Sign in") }
                        }
                    }
                ) {
                    OutlinedTextField(
                        readOnly = saving,
                        value = haUrl,
                        onValueChange = { haUrl = it },
                        label = { Text("Home Assistant URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        readOnly = saving,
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
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (haHasAuth) SignOutButton(!edited && !saving, runtime::clearHomeAssistantAuth)
                }

                ConnectionGroup("Terminal", "SSH host, shortcut and username", edited = terminalEdited) {
                    OutlinedTextField(
                        readOnly = saving,
                        value = sshHost,
                        onValueChange = { sshHost = it },
                        label = { Text("SSH Host") },
                        isError = shortcutHostInvalid,
                        supportingText = if (shortcutHostInvalid) ({ Text("Enter a hostname or IP with an optional port.") }) else null,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        readOnly = saving,
                        value = sshAlias,
                        onValueChange = { sshAlias = it },
                        label = { Text("SSH Shortcut (optional)") },
                        isError = shortcutInvalid,
                        supportingText = {
                            Text(
                                if (shortcutInvalid) "Enter a hostname-style name without a port."
                                else "Type this name in Terminal for the host above. Hold Terminal on Home to open its tmux desk."
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        readOnly = saving,
                        value = sshUser,
                        onValueChange = { sshUser = it },
                        label = { Text("SSH Username") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    ConnectionGroup("SSH credentials", "Optional password or private key") {
                        OutlinedTextField(
                            readOnly = saving,
                            value = sshPassword,
                            onValueChange = { sshPassword = it },
                            label = { Text("SSH Password (optional)") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            readOnly = saving,
                            value = sshPrivateKey,
                            onValueChange = { sshPrivateKey = it },
                            label = { Text("SSH Private Key (optional)") },
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                favorite()
                if (showUpdates) GhostUpdateCard(runtime, onCheck = ::triggerCheckUpdates, onInstall = onInstallUpdate)
                ConnectionGroup("Update source", "Launcher feed URL", edited = feedEdited) {
                    OutlinedTextField(
                        readOnly = saving,
                        value = updateFeedUrl,
                        onValueChange = { updateFeedUrl = it },
                        label = { Text("OTA Update Feed URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Preview mode", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Use sample chats and devices.",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = demoMode, enabled = !edited && !saving,
                            onCheckedChange = { enabled ->
                                demoMode = enabled
                                runtime.setDemoMode(enabled)
                            }
                        )
                    }
                }
            }

            if (edited || saving) {
                if (saveFailed) {
                    Text(
                        "Couldn’t save changes. Try again.", modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.error
                    )
                }
                val invalid = shortcutInvalid || shortcutHostInvalid
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { saveFailed = false; formRevision++ },
                        enabled = !saving
                    ) { Text("Discard") }
                    Button(
                        onClick = ::saveChanges,
                        enabled = !invalid && !saving,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (saving) "Saving…" else if (invalid) "Check Terminal settings" else "Save changes")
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

@Composable
private fun SignOutButton(enabled: Boolean, onClick: () -> Unit) {
    TextButton(enabled = enabled, onClick = onClick) {
        Text("Sign out", color = if (enabled) MaterialTheme.colorScheme.error else Color.Unspecified)
    }
}

@Composable
internal fun ConnectionGroup(
    title: String,
    detail: String,
    edited: Boolean = false,
    primary: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (edited) "Unsaved changes" else detail, style = MaterialTheme.typography.bodyMedium,
                        color = if (edited) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
            }
            if (primary != null) Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) { primary() }
            AnimatedVisibility(expanded) {
                Column(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) { content() }
            }
        }
    }
}
