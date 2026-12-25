package com.zeitlinfamily.openclawlauncher.ui

import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.openclaw.GatewayConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAuthMode
import com.zeitlinfamily.openclawlauncher.data.update.UpdateState
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawConfigPatch
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors
import com.zeitlinfamily.openclawlauncher.ui.theme.OpenClawLauncherTheme
import androidx.compose.material3.TextButton

/**
 * Clean, ViewModel-free Compose settings surface for OpenClaw Gateway, Pocket ID Passkey
 * sign-in, Home Assistant OAuth, Demo Mode, tmux SSH, and OTA update check/install.
 *
 * Host screens (e.g., Lawnchair Preferences) may supply custom auth/update callbacks or
 * omit them to let `OpenClawSettingsContent` handle sign-in and updates directly via
 * `LocalContext` and `runtime`.
 */
@Composable
fun OpenClawSettingsContent(
    runtime: OpenClawRuntime,
    onSignInOpenClaw: ((issuerUrl: String, clientId: String) -> Unit)? = null,
    onSignInHomeAssistant: ((haUrl: String) -> Unit)? = null,
    onCheckForUpdates: ((feedUrl: String) -> Unit)? = null,
    onInstallUpdate: (() -> Unit)? = null,
    onClose: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val config by runtime.config.collectAsState()
    val openClawConnection by runtime.openClawConnection.collectAsState()
    val haConnection by runtime.haConnection.collectAsState()
    val updateState by runtime.updateState.collectAsState()

    var openClawUrl by rememberSaveable(config) { mutableStateOf(config.openClawUrl) }
    var authMode by rememberSaveable(config) { mutableStateOf(config.openClawAuthMode) }
    var openClawCred by remember(config) { mutableStateOf(config.openClawCredential) }
    var openClawOidcIssuer by rememberSaveable(config) { mutableStateOf(config.openClawOidcIssuer) }
    var openClawOidcClientId by rememberSaveable(config) { mutableStateOf(config.openClawOidcClientId) }
    var defaultAgentId by rememberSaveable(config) { mutableStateOf(config.defaultAgentId) }
    var haUrl by rememberSaveable(config) { mutableStateOf(config.homeAssistantUrl) }
    var haToken by remember(config) { mutableStateOf(config.homeAssistantToken) }
    var sshHost by rememberSaveable(config) { mutableStateOf(config.sshHost) }
    var sshUser by rememberSaveable(config) { mutableStateOf(config.sshUser) }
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
            val authUrl = runtime.startOpenClawPkceSignIn(openClawOidcIssuer, cleanClient)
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

    fun saveAll() {
        runtime.saveConfigPatch(
            OpenClawConfigPatch(
                openClawUrl = openClawUrl,
                openClawAuthMode = authMode,
                openClawCredential = openClawCred,
                openClawOidcIssuer = openClawOidcIssuer,
                openClawOidcClientId = openClawOidcClientId,
                defaultAgentId = defaultAgentId,
                homeAssistantUrl = haUrl,
                homeAssistantToken = haToken,
                sshHost = sshHost,
                sshUser = sshUser,
                sshPassword = sshPassword,
                sshPrivateKey = sshPrivateKey,
                updateFeedUrl = updateFeedUrl,
                demoMode = demoMode
            )
        )
        onClose?.invoke()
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
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "OpenClaw & Home Settings",
                            style = MaterialTheme.typography.headlineSmall,
                            color = LauncherColors.TextPrimary
                        )
                        if (onClose != null) {
                            IconButton(onClick = onClose) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Close",
                                    tint = LauncherColors.TextSecondary
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SectionHeading("ACCOUNTS & SIGN-IN", LauncherColors.OpenClawCyan)

                        val clawHasAuth = config.openClawCredential.isNotBlank() || config.openClawRefreshToken.isNotBlank()
                        val clawStatusLabel = when {
                            config.demoMode -> "Demo preview"
                            openClawConnection.status == GatewayConnectionStatus.CONNECTED ->
                                if (config.openClawAuthMode == OpenClawAuthMode.OIDC_BEARER && config.openClawRefreshToken.isNotBlank()) {
                                    "Connected · auto-refresh active"
                                } else {
                                    "Connected (${config.openClawAuthMode.name.lowercase()})"
                                }
                            openClawConnection.status == GatewayConnectionStatus.CONNECTING -> "Connecting…"
                            else -> openClawConnection.detail.ifBlank { "Sign-in required" }
                        }
                        AccountStatusCard(
                            title = "OpenClaw Gateway",
                            status = clawStatusLabel,
                            isConnected = !config.demoMode && openClawConnection.status == GatewayConnectionStatus.CONNECTED,
                            accent = LauncherColors.OpenClawCyan,
                            signInLabel = if (openClawOidcClientId.isNotBlank()) "Sign in (Passkey)" else "Sign in",
                            showSignOut = clawHasAuth,
                            onSignIn = ::triggerOpenClawSignIn,
                            onSignOut = runtime::clearOpenClawAuth
                        )

                        val haHasAuth = config.homeAssistantToken.isNotBlank() || config.homeAssistantRefreshToken.isNotBlank()
                        val haStatusLabel = when {
                            config.demoMode -> "Demo preview"
                            haConnection.status == HaConnectionStatus.CONNECTED ->
                                if (config.homeAssistantRefreshToken.isNotBlank()) "Connected · auto-refresh active"
                                else "Connected (access token)"
                            haConnection.status == HaConnectionStatus.CONNECTING -> "Connecting…"
                            else -> haConnection.detail.ifBlank { "Sign-in required" }
                        }
                        AccountStatusCard(
                            title = "Home Assistant",
                            status = haStatusLabel,
                            isConnected = !config.demoMode && haConnection.status == HaConnectionStatus.CONNECTED,
                            accent = LauncherColors.HomeEmerald,
                            signInLabel = "Sign in",
                            showSignOut = haHasAuth,
                            onSignIn = ::triggerHaSignIn,
                            onSignOut = runtime::clearHomeAssistantAuth
                        )

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = LauncherColors.Surface,
                            border = BorderStroke(0.75.dp, LauncherColors.Border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Demo Preview Mode",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = LauncherColors.TextPrimary
                                    )
                                    Text(
                                        text = "Preview OpenClaw & Home Assistant without live credentials.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = LauncherColors.TextSecondary
                                    )
                                }
                                Switch(
                                    checked = demoMode,
                                    onCheckedChange = { enabled ->
                                        demoMode = enabled
                                        runtime.setDemoMode(enabled)
                                    },
                                    colors = SwitchDefaults.colors(checkedTrackColor = LauncherColors.OpenClawCyan)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))
                        SectionHeading("OPENCLAW GATEWAY", LauncherColors.OpenClawCyan)

                        OutlinedTextField(
                            value = openClawUrl,
                            onValueChange = { openClawUrl = it },
                            label = { Text("Gateway WebSocket / HTTPS URL") },
                            singleLine = true,
                            colors = settingsFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = openClawOidcIssuer,
                            onValueChange = { openClawOidcIssuer = it },
                            label = { Text("Pocket ID OIDC Issuer URL") },
                            singleLine = true,
                            colors = settingsFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = openClawOidcClientId,
                            onValueChange = { openClawOidcClientId = it },
                            label = { Text("Pocket ID OIDC Client ID (for Passkey sign-in)") },
                            singleLine = true,
                            colors = settingsFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = defaultAgentId,
                            onValueChange = { defaultAgentId = it },
                            label = { Text("Default Resident ID (e.g. owner, household-group)") },
                            singleLine = true,
                            colors = settingsFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OpenClawAuthMode.entries.forEach { mode ->
                                val selected = mode == authMode
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) LauncherColors.OpenClawCyan.copy(alpha = 0.2f) else LauncherColors.Surface,
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) LauncherColors.OpenClawCyan else LauncherColors.Border
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { authMode = mode }
                                ) {
                                    Box(
                                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = when (mode) {
                                                OpenClawAuthMode.OIDC_BEARER -> "OIDC"
                                                OpenClawAuthMode.TOKEN -> "Token"
                                                OpenClawAuthMode.PASSWORD -> "Pass"
                                                OpenClawAuthMode.COOKIE -> "Cookie"
                                                OpenClawAuthMode.NONE -> "None"
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (selected) LauncherColors.OpenClawCyan else LauncherColors.TextSecondary
                                        )
                                    }
                                }
                            }
                        }

                        if (authMode != OpenClawAuthMode.NONE) {
                            OutlinedTextField(
                                value = openClawCred,
                                onValueChange = { openClawCred = it },
                                label = { Text(authMode.label) },
                                singleLine = true,
                                visualTransformation = if (showClawSecret) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(onClick = { showClawSecret = !showClawSecret }) {
                                        Icon(
                                            imageVector = if (showClawSecret) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                            contentDescription = null
                                        )
                                    }
                                },
                                colors = settingsFieldColors(),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Spacer(modifier = Modifier.height(4.dp))
                        SectionHeading("HOME ASSISTANT", LauncherColors.HomeEmerald)

                        OutlinedTextField(
                            value = haUrl,
                            onValueChange = { haUrl = it },
                            label = { Text("Home Assistant Base URL") },
                            singleLine = true,
                            colors = settingsFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = haToken,
                            onValueChange = { haToken = it },
                            label = { Text("Access Token (auto-filled by OAuth sign-in)") },
                            singleLine = true,
                            visualTransformation = if (showHaSecret) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showHaSecret = !showHaSecret }) {
                                    Icon(
                                        imageVector = if (showHaSecret) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = null
                                    )
                                }
                            },
                            colors = settingsFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(modifier = Modifier.height(4.dp))
                        SectionHeading("TMUX OVER SSH", LauncherColors.WarmAmber)

                        OutlinedTextField(
                            value = sshHost,
                            onValueChange = { sshHost = it },
                            label = { Text("SSH Host (e.g. nacho-idea or Tailscale IP)") },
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
                            label = { Text("SSH Password (if not using key)") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            colors = settingsFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = sshPrivateKey,
                            onValueChange = { sshPrivateKey = it },
                            label = { Text("SSH Private Key PEM (optional, encrypted in Keystore)") },
                            maxLines = 4,
                            colors = settingsFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(modifier = Modifier.height(4.dp))
                        SectionHeading("UPDATES & ABOUT", LauncherColors.OpenClawCyan)

                        Text(
                            text = "Installed version: v${runtime.appVersionName} (code ${runtime.appVersionCode})",
                            style = MaterialTheme.typography.bodyMedium,
                            color = LauncherColors.TextSecondary
                        )
                        OutlinedTextField(
                            value = updateFeedUrl,
                            onValueChange = { updateFeedUrl = it },
                            label = { Text("Update Manifest URL (update.json)") },
                            singleLine = true,
                            colors = settingsFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        val updateButtonLabel = when (val state = updateState) {
                            is UpdateState.Checking -> "Checking for updates…"
                            is UpdateState.UpToDate -> "Up to date (v${state.currentVersion}) — Check again"
                            is UpdateState.Available -> "Download & Install v${state.manifest.versionName}"
                            is UpdateState.Downloading -> "Downloading v${state.manifest.versionName}… ${state.progressPct}%"
                            is UpdateState.ReadyToInstall -> "Install v${state.manifest.versionName}"
                            is UpdateState.Error -> "Retry update check (${state.message})"
                            UpdateState.Idle -> "Check for Updates"
                        }
                        OutlinedButton(
                            onClick = {
                                when (updateState) {
                                    is UpdateState.Available, is UpdateState.ReadyToInstall -> triggerInstallUpdate()
                                    is UpdateState.Checking, is UpdateState.Downloading -> Unit
                                    else -> triggerCheckUpdates()
                                }
                            },
                            border = BorderStroke(1.dp, LauncherColors.OpenClawCyan.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(updateButtonLabel, color = LauncherColors.OpenClawCyan)
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Button(
                        onClick = ::saveAll,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LauncherColors.OpenClawCyan,
                            contentColor = LauncherColors.SolidObsidian
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Text("Save & Apply")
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
private fun AccountStatusCard(
    title: String,
    status: String,
    isConnected: Boolean,
    accent: Color,
    signInLabel: String,
    showSignOut: Boolean,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = LauncherColors.Surface,
        border = BorderStroke(
            width = 0.75.dp,
            color = if (isConnected) accent.copy(alpha = 0.55f) else LauncherColors.Border
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = LauncherColors.TextPrimary
                )
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isConnected) accent else LauncherColors.TextSecondary
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onSignIn,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = LauncherColors.SolidObsidian
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(signInLabel)
                }
                if (showSignOut) {
                    TextButton(onClick = onSignOut) {
                        Text("Sign out", color = LauncherColors.AlertCoral)
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeading(text: String, accent: Color) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = accent
    )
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
