package com.zeitlinfamily.openclawlauncher.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import com.zeitlinfamily.openclawlauncher.data.tmux.TerminalExtraKey
import com.zeitlinfamily.openclawlauncher.data.tmux.TerminalKeyEncoder
import com.zeitlinfamily.openclawlauncher.data.tmux.isValidSshCommandHost
import com.zeitlinfamily.openclawlauncher.data.tmux.resolveSshShortcut
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors
import kotlin.math.roundToInt

@Composable
fun TmuxScreen(
    terminalSession: TerminalSession,
    isRunning: Boolean,
    isActivePage: Boolean = true,
    onAttachSessionClient: (TerminalSessionClient?) -> Unit,
    onRestartSession: (() -> Unit)?,
    onSendBytes: (ByteArray) -> Unit,
    onShowToast: (String) -> Unit,
    switchLabel: String = "",
    onSwitchTerminal: (() -> Unit)? = null,
    terminalLabel: String? = null,
    terminalDetail: String? = null,
    onResize: ((Int, Int) -> Unit)? = null,
    onTrustHost: (() -> Unit)? = null,
    onRetrySsh: (() -> Unit)? = null,
    onEditSsh: (() -> Unit)? = null,
    sshCommand: String = "",
    onSshCommandChange: (String) -> Unit = {},
    retrySsh: Boolean = false,
    onRetrySshHandled: () -> Unit = {},
    editSsh: Boolean = false,
    onEditSshHandled: () -> Unit = {},
    defaultSshUser: String = "",
    configuredSshHost: String = "",
    sshAlias: String = "",
    onConnectSsh: ((String, String, String) -> Unit)? = null
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current

    var ctrlArmed by remember { mutableStateOf(false) }
    var altArmed by remember { mutableStateOf(false) }
    var fontSizePx by remember { mutableIntStateOf(30) }
    var showLineInput by remember(terminalSession) { mutableStateOf(false) }
    val terminalViewHolder = remember { object { var view: TerminalView? = null } }

    LaunchedEffect(isActivePage) {
        if (!isActivePage) {
            terminalViewHolder.view?.let { tv ->
                tv.clearFocus()
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.hideSoftInputFromWindow(tv.windowToken, 0)
            }
        }
    }

    LaunchedEffect(terminalSession) {
        ctrlArmed = false
        altArmed = false
    }

    LaunchedEffect(isRunning, terminalSession) {
        if (terminalLabel != null && isActivePage && isRunning) {
            terminalViewHolder.view?.let { view ->
                view.requestFocus()
                val keyboard = context.getSystemService(InputMethodManager::class.java)
                keyboard?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }

    val latestCtrl by rememberUpdatedState(ctrlArmed)
    val latestAlt by rememberUpdatedState(altArmed)
    val latestToast by rememberUpdatedState(onShowToast)
    val latestResize by rememberUpdatedState(onResize)

    val sessionClient = remember(context) {
        object : TerminalSessionClient {
            override fun onTextChanged(changedSession: TerminalSession) {
                terminalViewHolder.view?.onScreenUpdated()
            }

            override fun onTitleChanged(changedSession: TerminalSession) = Unit

            override fun onSessionFinished(finishedSession: TerminalSession) {
                terminalViewHolder.view?.onScreenUpdated()
            }

            override fun onCopyTextToClipboard(session: TerminalSession, text: String?) {
                if (text.isNullOrEmpty()) return
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("Terminal", text))
                latestToast("Copied selection")
            }

            override fun onPasteTextFromClipboard(session: TerminalSession?) {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                val clip = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                if (!clip.isNullOrEmpty()) {
                    session?.emulator?.paste(clip)
                }
            }

            override fun onBell(session: TerminalSession) = Unit

            override fun onColorsChanged(session: TerminalSession) {
                terminalViewHolder.view?.onScreenUpdated()
            }

            override fun onTerminalCursorStateChange(state: Boolean) {
                terminalViewHolder.view?.setTerminalCursorBlinkerState(state, true)
            }

            override fun getTerminalCursorStyle(): Int = 0
            override fun logError(tag: String?, message: String?) = Unit
            override fun logWarn(tag: String?, message: String?) = Unit
            override fun logInfo(tag: String?, message: String?) = Unit
            override fun logDebug(tag: String?, message: String?) = Unit
            override fun logVerbose(tag: String?, message: String?) = Unit
            override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) = Unit
            override fun logStackTrace(tag: String?, e: Exception?) = Unit
        }
    }

    DisposableEffect(sessionClient, terminalSession) {
        onAttachSessionClient(sessionClient)
        onDispose {
            onAttachSessionClient(null)
        }
    }

    val viewClient = remember(context) {
        object : TerminalViewClient {
            override fun onScale(scale: Float): Float {
                if (scale < 0.9f || scale > 1.1f) {
                    val next = (fontSizePx * scale).roundToInt().coerceIn(20, 60)
                    if (next != fontSizePx) {
                        fontSizePx = next
                        terminalViewHolder.view?.setTextSize(next)
                    }
                    return 1.0f
                }
                return scale
            }

            override fun onSingleTapUp(e: MotionEvent) {
                val view = terminalViewHolder.view ?: return
                view.requestFocus()
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
            }

            override fun shouldBackButtonBeMappedToEscape(): Boolean = false
            override fun shouldEnforceCharBasedInput(): Boolean = true
            override fun shouldUseCtrlSpaceWorkaround(): Boolean = false
            override fun isTerminalViewSelected(): Boolean = true
            override fun copyModeChanged(copyMode: Boolean) = Unit

            override fun onKeyDown(keyCode: Int, e: KeyEvent, session: TerminalSession): Boolean = false
            override fun onKeyUp(keyCode: Int, e: KeyEvent): Boolean = false

            override fun onLongPress(event: MotionEvent): Boolean {
                terminalViewHolder.view?.parent?.requestDisallowInterceptTouchEvent(true)
                terminalViewHolder.view?.startTextSelectionMode(event)
                return true
            }

            override fun readControlKey(): Boolean {
                val armed = latestCtrl
                if (armed) ctrlArmed = false
                return armed
            }

            override fun readAltKey(): Boolean {
                val armed = latestAlt
                if (armed) altArmed = false
                return armed
            }

            override fun readShiftKey(): Boolean = false
            override fun readFnKey(): Boolean = false

            override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession): Boolean = false

            override fun onEmulatorSet() = Unit

            override fun logError(tag: String?, message: String?) = Unit
            override fun logWarn(tag: String?, message: String?) = Unit
            override fun logInfo(tag: String?, message: String?) = Unit
            override fun logDebug(tag: String?, message: String?) = Unit
            override fun logVerbose(tag: String?, message: String?) = Unit
            override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) = Unit
            override fun logStackTrace(tag: String?, e: Exception?) = Unit
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LauncherColors.SolidObsidian)
            .statusBarsPadding()
            .imePadding()
    ) {
        // Minimal top bar: status dot + shell label + restart shell button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(LauncherColors.Surface)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (isRunning) LauncherColors.HomeEmerald else LauncherColors.TextMuted)
                )
                Text(
                    text = terminalLabel ?: if (isRunning) "Local shell" else "Local shell (exited)",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = LauncherColors.TextPrimary
                )
            }

            IconButton(enabled = isRunning, onClick = { showLineInput = true }) {
                Icon(Icons.Rounded.Edit, contentDescription = "Type or paste a line")
            }
            if (onSwitchTerminal != null) {
                TextButton(onClick = onSwitchTerminal) { Text(switchLabel) }
            }
            if (onRestartSession != null) IconButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onRestartSession()
                },
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = if (terminalLabel == null) "New shell session" else "Reconnect SSH",
                    tint = LauncherColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (onConnectSsh != null) {
            SshCommandPrompt(
                command = sshCommand,
                onCommandChange = onSshCommandChange,
                defaultUser = defaultSshUser,
                configuredHost = configuredSshHost,
                alias = sshAlias,
                retry = retrySsh,
                onRetryHandled = onRetrySshHandled,
                edit = editSsh,
                onEditHandled = onEditSshHandled,
                onConnect = onConnectSsh
            )
        }

        if (!isRunning && terminalDetail != null) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(terminalDetail, color = LauncherColors.TextSecondary)
                if (onTrustHost != null) {
                    TextButton(onClick = onTrustHost) { Text("Trust fingerprint") }
                } else if (onRetrySsh != null) {
                    Row {
                        TextButton(onClick = onRetrySsh) { Text("Retry") }
                        if (onEditSsh != null) {
                            TextButton(onClick = onEditSsh) { Text("Edit command") }
                        }
                    }
                }
            }
        }

        // Embedded Termux TerminalView canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(LauncherColors.SolidObsidian)
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    TerminalView(ctx, null).apply {
                        setBackgroundColor(LauncherColors.SolidObsidian.toArgb())
                        setTextSize(fontSizePx)
                        setTypeface(Typeface.MONOSPACE)
                        isFocusable = true
                        isFocusableInTouchMode = true
                        setTerminalViewClient(viewClient)
                        attachSession(terminalSession)
                        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                            currentSession?.emulator?.let { latestResize?.invoke(it.mColumns, it.mRows) }
                        }
                        setOnTouchListener { v, event ->
                            val tv = v as? TerminalView
                            if (tv != null && (tv.isSelectingText || event.pointerCount > 1)) {
                                tv.parent?.requestDisallowInterceptTouchEvent(true)
                            }
                            false
                        }
                        terminalViewHolder.view = this
                    }
                },
                update = { view ->
                    terminalViewHolder.view = view
                    if (view.currentSession !== terminalSession) {
                        if (view.isSelectingText) view.stopTextSelectionMode()
                        view.attachSession(terminalSession)
                        terminalSession.emulator?.let { latestResize?.invoke(it.mColumns, it.mRows) }
                    }
                    view.onScreenUpdated()
                },
                onRelease = { view ->
                    if (terminalViewHolder.view === view) {
                        terminalViewHolder.view = null
                    }
                }
            )
        }

        // Compact Termux-style Extra-Keys Bar pinned directly above the soft keyboard
        TerminalExtraKeysBar(
            ctrlArmed = ctrlArmed,
            altArmed = altArmed,
            onKeyPress = { key ->
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                when (key) {
                    TerminalExtraKey.CTRL -> ctrlArmed = !ctrlArmed
                    TerminalExtraKey.ALT -> altArmed = !altArmed
                    else -> {
                        val bytes = TerminalKeyEncoder.encode(
                            key = key,
                            ctrlActive = ctrlArmed,
                            altActive = altArmed
                        )
                        if (bytes != null) {
                            onSendBytes(bytes)
                        }
                        ctrlArmed = false
                        altArmed = false
                    }
                }
            }
        )
    }

    if (showLineInput && isRunning) {
        TerminalLineInput(
            onDismiss = { showLineInput = false },
            onSend = { line ->
                onSendBytes((line + "\r").toByteArray(Charsets.UTF_8))
                showLineInput = false
            }
        )
    }
}

@Composable
private fun TerminalLineInput(onDismiss: () -> Unit, onSend: (String) -> Unit) {
    var line by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Type or paste a line") },
        text = {
            OutlinedTextField(
                value = line,
                onValueChange = { text -> line = text.replace(Regex("""[\r\n]+"""), " ").filter { it >= ' ' && it != '\u007f' } },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                label = { Text("Terminal input") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (line.isNotEmpty()) onSend(line) })
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = { TextButton(enabled = line.isNotEmpty(), onClick = { onSend(line) }) { Text("Send") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun SshCommandPrompt(
    command: String,
    onCommandChange: (String) -> Unit,
    defaultUser: String,
    configuredHost: String,
    alias: String,
    retry: Boolean,
    onRetryHandled: () -> Unit,
    edit: Boolean,
    onEditHandled: () -> Unit,
    onConnect: (String, String, String) -> Unit
) {
    var destination by remember { mutableStateOf<Pair<String, String>?>(null) }
    var invalidCommand by remember { mutableStateOf(false) }
    val submitCommand = {
        val parts = command.trim().split(Regex("""\s+"""))
        val target = parts.getOrNull(1).orEmpty()
        val user = target.substringBefore('@', defaultUser)
        val typedHost = target.substringAfter('@')
        val host = resolveSshShortcut(typedHost, alias, configuredHost)
        if (command.length <= 512 && parts.size == 2 && parts.first() == "ssh" &&
            user.matches(Regex("[A-Za-z0-9_.-]+")) &&
            isValidSshCommandHost(typedHost) && isValidSshCommandHost(host)
        ) {
            destination = host to user
            invalidCommand = false
        } else {
            invalidCommand = true
        }
    }

    val commandFocus = remember { FocusRequester() }
    LaunchedEffect(edit) {
        if (edit) {
            commandFocus.requestFocus()
            onEditHandled()
        }
    }
    LaunchedEffect(retry) {
        if (retry) {
            submitCommand()
            onRetryHandled()
        }
    }

    OutlinedTextField(
        value = command,
        onValueChange = {
            onCommandChange(it)
            invalidCommand = false
        },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).focusRequester(commandFocus),
        label = { Text("SSH command") },
        placeholder = { Text("ssh nacho-idea") },
        singleLine = true,
        isError = invalidCommand,
        supportingText = when {
            invalidCommand -> ({ Text("Enter ssh host or ssh user@host") })
            command.isBlank() -> ({ Text("Example: ssh nacho-idea") })
            else -> null
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { submitCommand() }),
        trailingIcon = { TextButton(onClick = submitCommand) { Text("Go") } }
    )

    destination?.let { (host, user) ->
        var password by remember { mutableStateOf("") }
        val passwordFocus = remember { FocusRequester() }
        fun connect() {
            if (password.isEmpty()) return
            onConnect(host, user, password)
            password = ""
            destination = null
        }

        AlertDialog(
            onDismissRequest = { destination = null },
            title = { Text("Connect to $user@$host") },
            text = {
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    modifier = Modifier.focusRequester(passwordFocus),
                    label = { Text("SSH password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { connect() })
                )
                LaunchedEffect(Unit) { passwordFocus.requestFocus() }
            },
            confirmButton = {
                TextButton(enabled = password.isNotEmpty(), onClick = ::connect) { Text("Connect") }
            },
            dismissButton = {
                TextButton(onClick = { destination = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun TerminalExtraKeysBar(
    ctrlArmed: Boolean,
    altArmed: Boolean,
    onKeyPress: (TerminalExtraKey) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(LauncherColors.Surface)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 6.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TerminalExtraKey.entries.forEach { key ->
            val isArmed = (key == TerminalExtraKey.CTRL && ctrlArmed) ||
                (key == TerminalExtraKey.ALT && altArmed)
            val bgColor = when {
                isArmed -> LauncherColors.OpenClawCyan.copy(alpha = 0.25f)
                else -> LauncherColors.SurfaceElevated
            }
            val borderColor = when {
                isArmed -> LauncherColors.OpenClawCyan
                else -> LauncherColors.BorderSubtle
            }
            val textColor = when {
                isArmed -> LauncherColors.OpenClawCyan
                key.isModifier -> LauncherColors.WarmAmber
                else -> LauncherColors.TextPrimary
            }

            Surface(
                shape = RoundedCornerShape(7.dp),
                color = bgColor,
                border = BorderStroke(0.75.dp, borderColor),
                modifier = Modifier
                    .height(34.dp)
                    .clickable { onKeyPress(key) }
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 10.dp)
                ) {
                    Text(
                        text = key.label,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = if (isArmed) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 12.sp,
                        color = textColor
                    )
                }
            }
        }
    }
}
