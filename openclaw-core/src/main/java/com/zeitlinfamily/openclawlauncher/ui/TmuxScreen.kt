package com.zeitlinfamily.openclawlauncher.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewTreeObserver
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.editableText
import androidx.compose.ui.semantics.inputText
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import com.zeitlinfamily.openclawlauncher.data.tmux.TerminalExtraKey
import com.zeitlinfamily.openclawlauncher.data.tmux.TerminalKeyEncoder
import com.zeitlinfamily.openclawlauncher.data.tmux.SshDestination
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors
import kotlinx.coroutines.flow.StateFlow

@Composable
internal fun TmuxScreen(
    onHome: () -> Unit,
    route: com.zeitlinfamily.openclawlauncher.runtime.Route?,
    backDispatcher: DeckBackDispatcher,
    terminalSession: TerminalSession,
    sshOutputRevision: StateFlow<Int>?,
    isRunning: Boolean,
    isActivePage: Boolean = true,
    onAttachSessionClient: (TerminalSessionClient) -> (() -> Unit),
    onRestartSession: (() -> Unit)?,
    onSendBytes: (ByteArray) -> Unit,
    onShowToast: (String) -> Unit,
    sshPrompt: SshDestination?,
    onDismissPrompt: () -> Unit,
    onConnect: (String) -> Unit,
    onSwitchTerminal: (() -> Unit)? = null,
    onDetachDesk: (() -> Unit)? = null,
    terminalDetail: String? = null,
    onResize: ((Int, Int) -> Unit)? = null,
    onTrustHost: (() -> Unit)? = null,
    onRetrySsh: (() -> Unit)? = null,
    onEditSsh: (() -> Unit)? = null,
    onAskOpenClaw: (String) -> Unit,
    reviewCode: String?,
    startingLocalShell: Boolean,
    terminalTargetLabel: String,
    isReviewCurrent: () -> Boolean,
    onReviewClosed: () -> Unit
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current

    val density = LocalDensity.current
    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    val acceptsInput = isActivePage && isRunning && sshPrompt == null
    var composing by remember(terminalSession, acceptsInput) { mutableStateOf(false) }
    var confirmDisconnect by remember(terminalSession, acceptsInput) { mutableStateOf(false) }
    var excerpt by remember(terminalSession, acceptsInput) { mutableStateOf<String?>(null) }
    val reviewing = excerpt != null || reviewCode != null
    val directInput = acceptsInput && !composing && !confirmDisconnect && !reviewing
    var dismissed by rememberSaveable(isActivePage) { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    var wasOpen by remember(directInput) { mutableStateOf(false) }
    LaunchedEffect(directInput, imeVisible) {
        if (directInput) {
            if (wasOpen && !imeVisible) dismissed = true
            if (imeVisible) dismissed = false
            wasOpen = imeVisible
        }
    }
    val question = when {
        !isActivePage || sshPrompt != null -> null
        confirmDisconnect -> ShellPrompt.DISCONNECT
        isRunning -> null
        onTrustHost != null -> ShellPrompt.TRUST
        onRetrySsh != null -> if (onEditSsh == null) ShellPrompt.DESK else ShellPrompt.RECOVER
        onRestartSession != null -> ShellPrompt.RESTART
        else -> null
    }
    val cancelInput: () -> Unit = {
        when {
            sshPrompt != null -> onDismissPrompt()
            composing -> composing = false
            confirmDisconnect -> confirmDisconnect = false
            else -> onSwitchTerminal?.invoke()
        }
    }
    // Only cancel inline editing. Back must never disconnect an active SSH session.
    DeckBackHandler(backDispatcher) {
        when {
            !isActivePage -> return@DeckBackHandler false
            excerpt != null -> excerpt = null
            reviewCode != null -> onReviewClosed()
            imeVisible -> {
                if (directInput) dismissed = true
                keyboard?.hide()
            }
            sshPrompt != null || composing || confirmDisconnect -> cancelInput()
            else -> return@DeckBackHandler false
        }
        true
    }
    val activeInput by rememberUpdatedState(directInput)
    val keyboardOpen by rememberUpdatedState(imeVisible)
    val localRevision = remember { mutableIntStateOf(0) }
    val remote = sshOutputRevision != null
    val screenRevision = if (sshOutputRevision != null && isActivePage) sshOutputRevision.collectAsState() else localRevision
    // The Android view client outlives a keyboard or SSH session. Both the bar and
    // the client must consume the same current latch, even within one IME commit.
    val modifiers by rememberUpdatedState(remember(terminalSession, directInput, imeVisible) { TerminalModifiers() })
    // About 80 columns on a portrait phone. Apply Android font scaling to pinch limits too.
    var fontSizeSp by rememberSaveable { mutableStateOf(8f) }
    val style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = fontSizeSp.sp, color = Color.White)
    val fontSizePx = with(density) { fontSizeSp.sp.roundToPx() }
    val terminalViewHolder = remember {
        object {
            var view: TerminalView? = null
            var selection: TerminalSelection? = null
            var scroll: TerminalScroll? = null
            var appliedSize = 0
            var lastRevision = -1
            var lastLayoutMs = 0L
        }
    }
    var readingHistory by remember { mutableStateOf(false) }
    fun followPrompt() {
        terminalViewHolder.scroll?.stop()
        terminalViewHolder.view?.followPrompt()
        readingHistory = (terminalViewHolder.view?.topRow ?: 0) < 0
    }
    val promptTop = remember { mutableIntStateOf(0) }
    val prompting by rememberUpdatedState(sshPrompt != null)
    val editing by rememberUpdatedState(isActivePage && !directInput)

    fun updatePromptPosition(view: TerminalView) {
        if (prompting) {
            val row = view.currentSession?.emulator?.cursorRow ?: return
            promptTop.intValue = view.getPointY(row)
        }
    }

    fun focusTerminal(view: TerminalView) {
        if (!activeInput || !view.isAttachedToWindow || !view.hasWindowFocus()) return
        view.requestFocus()
        if (!dismissed && view.hasFocus()) {
            context.getSystemService(InputMethodManager::class.java)
                ?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    DisposableEffect(terminalSession, directInput) {
        val view = terminalViewHolder.view
        if (directInput && view != null) {
            // Arrival can precede the launcher window gaining focus. Retry on focus only
            // while this page owns input, never on an output refresh or IME dismissal.
            val listener = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
                if (focused) focusTerminal(view)
            }
            val request = Runnable { focusTerminal(view) }
            view.viewTreeObserver.addOnWindowFocusChangeListener(listener)
            view.post(request)
            onDispose {
                view.removeCallbacks(request)
                view.viewTreeObserver.removeOnWindowFocusChangeListener(listener)
            }
        } else {
            onDispose {}
        }
    }

    DisposableEffect(isActivePage) {
        onDispose {
            if (isActivePage) {
                terminalViewHolder.view?.let { view ->
                    view.clearFocus()
                    context.getSystemService(InputMethodManager::class.java)
                        ?.hideSoftInputFromWindow(view.windowToken, 0)
                }
            }
        }
    }

    val latestToast by rememberUpdatedState(onShowToast)
    val latestResize by rememberUpdatedState(onResize)

    val preview by rememberUpdatedState<(String, String) -> Unit> { label, raw ->
        val display = terminalSession.emulator
        when {
            !activeInput || display == null || display.credentialPrompt() -> latestToast("Sharing unavailable at this prompt")
            raw.length > 32768 -> latestToast("Select a smaller excerpt")
            else -> {
                val cleaned = sanitizeTerminalExcerpt(raw)
                if (cleaned.isBlank()) latestToast("No shareable text")
                else excerpt = "Terminal · $label\n$cleaned"
            }
        }
    }

    val sessionClient = remember(context, remote) {
        object : TerminalSessionClient {
            override fun onTextChanged(changedSession: TerminalSession) {
                if (!remote && terminalViewHolder.view?.currentSession === changedSession) {
                    localRevision.intValue++
                }
            }

            override fun onTitleChanged(changedSession: TerminalSession) = Unit

            override fun onSessionFinished(finishedSession: TerminalSession) {
                terminalViewHolder.view?.refreshOutput()
            }

            override fun onCopyTextToClipboard(session: TerminalSession, text: String?) {
                if (text.isNullOrEmpty()) return
                if (terminalViewHolder.selection?.capturing == true) {
                    if (terminalViewHolder.view?.currentSession === session) preview("Selection", text)
                    return
                }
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
                terminalViewHolder.view?.refreshOutput()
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

    if (isActivePage) {
        DisposableEffect(sessionClient, terminalSession) {
            val detach = onAttachSessionClient(sessionClient)
            terminalViewHolder.view?.refreshOutput()
            onDispose(detach)
        }
    }

    val reopenKeyboard by rememberUpdatedState<(TerminalView) -> Unit> { view ->
        dismissed = false
        focusTerminal(view)
    }

    val viewClient = remember(context) {
        object : TerminalViewClient {
            override fun onScale(scale: Float): Float {
                if (scale < 0.94f || scale > 1.06f) {
                    fontSizeSp = (fontSizeSp * scale).coerceIn(6f, 24f)
                    return 1.0f
                }
                return scale
            }

            override fun onSingleTapUp(e: MotionEvent) {
                if (!activeInput) return
                val view = terminalViewHolder.view ?: return
                if (view.topRow != 0 || view.isSelectingText) return
                reopenKeyboard(view)
            }

            override fun shouldBackButtonBeMappedToEscape(): Boolean = false
            override fun shouldEnforceCharBasedInput(): Boolean = true
            override fun shouldUseCtrlSpaceWorkaround(): Boolean = false
            override fun isTerminalViewSelected(): Boolean = activeInput
            override fun copyModeChanged(copyMode: Boolean) = Unit

            override fun onKeyDown(keyCode: Int, e: KeyEvent, session: TerminalSession): Boolean {
                if (activeInput && !e.isSystem && !KeyEvent.isModifierKey(keyCode)) {
                    followPrompt()
                }
                return !activeInput
            }
            override fun onKeyUp(keyCode: Int, e: KeyEvent): Boolean = false

            override fun onLongPress(event: MotionEvent): Boolean {
                terminalViewHolder.view?.parent?.requestDisallowInterceptTouchEvent(true)
                terminalViewHolder.view?.startTextSelectionMode(event)
                return true
            }

            override fun readControlKey(): Boolean = modifiers.takeCtrl()
            override fun readAltKey(): Boolean = modifiers.takeAlt()
            override fun readShiftKey(): Boolean = false
            override fun readFnKey(): Boolean = false

            override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession): Boolean {
                if (activeInput) followPrompt()
                return !activeInput
            }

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
            .background(Color.Black)
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        TerminalHeader(
            target = terminalTargetLabel,
            route = route,
            onHome = {
                keyboard?.hide()
                onHome()
            },
            onLatest = if (directInput && readingHistory) ::followPrompt else null,
            onPreview = if (!directInput) null else ({
                val display = terminalSession.emulator
                if (display != null && terminalSession.isRunning && !display.credentialPrompt()) {
                    preview(recentRowsLabel(display.isAlternateBufferActive), display.recentRows())
                } else onShowToast("Sharing unavailable at this prompt")
            })
        )
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            AndroidView(
                modifier = Modifier.fillMaxSize().drawWithContent {
                    screenRevision.value
                    drawContent()
                },
                factory = { ctx ->
                    val terminal = TerminalView(ctx, null).apply {
                        setBackgroundColor(Color.Black.toArgb())
                        setTextSize(fontSizePx)
                        terminalViewHolder.appliedSize = fontSizePx
                        setTypeface(Typeface.MONOSPACE)
                        setTerminalViewClient(viewClient)
                        attachSession(terminalSession)
                        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                            updatePromptPosition(this)
                            currentSession?.emulator?.let { latestResize?.invoke(it.mColumns, it.mRows) }
                        }
                        val scroll = TerminalScroll(this) { readingHistory = it }
                        terminalViewHolder.scroll = scroll
                        setOnTouchListener { v, event ->
                            if (editing) {
                                if (event.actionMasked == MotionEvent.ACTION_UP) keyboard?.show()
                                return@setOnTouchListener true
                            }
                            if (!activeInput) return@setOnTouchListener false
                            val tv = v as? TerminalView
                            if (tv != null && (tv.isSelectingText || event.pointerCount > 1)) {
                                tv.parent?.requestDisallowInterceptTouchEvent(true)
                            }
                            scroll.consume(event, !keyboardOpen) {
                                viewClient.onSingleTapUp(event)
                            }
                        }
                        terminalViewHolder.view = this
                    }
                    TerminalSelection(ctx, terminal) { label, raw -> preview(label, raw) }
                        .also { terminalViewHolder.selection = it }
                },
                update = { container ->
                    val view = container.terminal
                    terminalViewHolder.view = view
                    if (!directInput || view.currentSession !== terminalSession || terminalViewHolder.appliedSize != fontSizePx) {
                        terminalViewHolder.scroll?.stop()
                    }
                    if (view.isSelectingText && (!acceptsInput || view.currentSession !== terminalSession)) {
                        view.stopTextSelectionMode()
                    }
                    if (terminalViewHolder.appliedSize != fontSizePx) {
                        terminalViewHolder.appliedSize = fontSizePx
                        view.setTextSize(fontSizePx)
                        view.currentSession?.emulator?.let { latestResize?.invoke(it.mColumns, it.mRows) }
                    }
                    view.isFocusableInTouchMode = directInput
                    view.isFocusable = directInput
                    if (view.currentSession !== terminalSession) {
                        view.attachSession(terminalSession)
                        terminalSession.emulator?.let { latestResize?.invoke(it.mColumns, it.mRows) }
                    }
                    // Read the revision in AndroidView.update as well as in the draw layer.
                    // This also repaints in-place progress updates without a keyboard resize.
                    val revision = screenRevision.value
                    view.refreshOutput()
                    readingHistory = view.topRow < 0
                    if (revision != terminalViewHolder.lastRevision && isActivePage) {
                        terminalViewHolder.lastRevision = revision
                        view.postInvalidateOnAnimation()
                        // Some devices retain the embedded view's display list until layout.
                        // Bound remeasurement during bursts and do nothing on an idle shell.
                        val now = SystemClock.uptimeMillis()
                        if (remote && terminalViewHolder.scroll?.scrolling != true && now - terminalViewHolder.lastLayoutMs >= 250L) {
                            terminalViewHolder.lastLayoutMs = now
                            view.requestLayout()
                        }
                    }
                    updatePromptPosition(view)
                },
                onRelease = { container ->
                    if (terminalViewHolder.view === container.terminal) {
                        terminalViewHolder.selection = null
                        terminalViewHolder.scroll?.stop()
                        terminalViewHolder.scroll = null
                        terminalViewHolder.view = null
                    }
                }
            )
            if (isActivePage && sshPrompt != null) {
                // Cover the local shell's next prompt. Keep the password out of both PTYs.
                SshPasswordPrompt(
                    destination = sshPrompt,
                    style = style,
                    onDismiss = onDismissPrompt,
                    onConnect = onConnect,
                    modifier = Modifier.layout { measurable, constraints ->
                        val prompt = measurable.measure(constraints)
                        layout(prompt.width, constraints.maxHeight) {
                            val top = promptTop.intValue.coerceIn(0, constraints.maxHeight - prompt.height)
                            prompt.placeRelative(0, top)
                        }
                    }
                )
            }
        }

        TerminalCommands(
            visible = directInput && imeVisible,
            session = terminalSession,
            remote = remote,
            output = screenRevision,
            canType = {
                val view = terminalViewHolder.view
                activeInput && keyboardOpen && view != null && !view.isSelectingText &&
                    view.currentSession === terminalSession &&
                    (sshOutputRevision == null || sshOutputRevision.value == screenRevision.value)
            },
            onInsert = {
                modifiers.takeCtrl()
                modifiers.takeAlt()
                followPrompt()
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        )

        if (isActivePage && !directInput && !reviewing) {
            // At large zoom, scroll long host details and their question together.
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                if (!isRunning && sshPrompt == null) {
                    Text(
                        terminalDetail ?: "Local shell exited.",
                        modifier = Modifier.fillMaxWidth(),
                        style = style
                    )
                }
                if (question != null) {
                    // Replacing a connection or fingerprint must discard any partial reply.
                    key(terminalSession, question, terminalDetail) {
                        TerminalTextInput(
                            style = style,
                            prompt = question,
                            onCancel = cancelInput,
                            onReply = { reply ->
                                when (reply) {
                                    ShellReply.CANCEL -> cancelInput()
                                    ShellReply.RETRY -> onRetrySsh?.invoke()
                                    ShellReply.EDIT -> onEditSsh?.invoke()
                                    ShellReply.CONFIRM -> when (question) {
                                        ShellPrompt.TRUST -> onTrustHost?.invoke()
                                        ShellPrompt.DISCONNECT -> onSwitchTerminal?.invoke()
                                        ShellPrompt.RESTART -> onRestartSession?.invoke()
                                        ShellPrompt.DESK, ShellPrompt.RECOVER -> Unit
                                    }
                                }
                            }
                        )
                    }
                } else if (acceptsInput && composing) {
                    key(terminalSession) {
                        TerminalTextInput(
                            style = style,
                            onCancel = cancelInput,
                            onInsert = { text ->
                                if (composing && terminalViewHolder.view?.currentSession === terminalSession) {
                                    followPrompt()
                                    terminalSession.emulator?.paste(text)
                                    composing = false
                                }
                            }
                        )
                    }
                }
                if (question != ShellPrompt.RESTART) {
                    // Keep Escape reachable with a floating or hidden keyboard.
                    Box(
                        Modifier.height(44.dp).combinedClickable(onClick = cancelInput).padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("ESC", fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = Color.White)
                    }
                }
            }
        } else if (directInput && imeVisible) {
            TerminalExtraKeysBar(
                onCompose = {
                    composing = true
                },
                onDetachDesk = onDetachDesk,
                onDisconnect = if (onSwitchTerminal != null) ({ confirmDisconnect = true }) else null,
                ctrlArmed = modifiers.ctrl,
                altArmed = modifiers.alt,
                onKeyPress = { key ->
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    when (key) {
                        TerminalExtraKey.CTRL -> modifiers.ctrl = !modifiers.ctrl
                        TerminalExtraKey.ALT -> modifiers.alt = !modifiers.alt
                        else -> {
                            val bytes = TerminalKeyEncoder.encode(
                                key = key,
                                ctrlActive = modifiers.takeCtrl(),
                                altActive = modifiers.takeAlt()
                            )
                            if (bytes != null) {
                                followPrompt()
                                onSendBytes(bytes)
                            }
                        }
                    }
                }
            )
        }
    }

    if (reviewCode != null && acceptsInput) {
        TerminalCodeReview(
            code = reviewCode,
            startingLocalShell = startingLocalShell,
            label = terminalTargetLabel,
            session = terminalSession,
            currentRevision = {
                val rendered = screenRevision.value
                sshOutputRevision?.value ?: rendered
            },
            isCurrent = isReviewCurrent,
            close = onReviewClosed,
            showToast = onShowToast
        )
    } else if (reviewCode != null && isActivePage) {
        LaunchedEffect(reviewCode) {
            onReviewClosed()
            onShowToast("Terminal unavailable. Nothing inserted.")
        }
    } else {
        excerpt?.let { attachment ->
            TerminalExcerptReview(attachment, cancel = { excerpt = null }) {
                if (excerpt == attachment && acceptsInput && terminalSession.isRunning &&
                    terminalSession.emulator?.credentialPrompt() == false
                ) onAskOpenClaw(attachment)
                else onShowToast("Terminal changed. Nothing shared.")
                excerpt = null
            }
        }
    }
}

@Composable
private fun SshPasswordPrompt(
    destination: SshDestination,
    style: TextStyle,
    onDismiss: () -> Unit,
    onConnect: (String) -> Unit,
    modifier: Modifier
) {
    // Never save the credential into activity state or reveal the last typed character.
    val password = remember(destination) { TextFieldState() }
    val focus = remember { FocusRequester() }
    DisposableEffect(password) {
        onDispose { password.clearText() }
    }

    Box(modifier.fillMaxWidth().background(Color.Black).verticalScroll(rememberScrollState())) {
        // The cursor stays put, even during selection or paste. Never draw the editor.
        val prefix = if (destination.desk) "tmux · desk\n" else ""
        Text("$prefix${destination.user}@${destination.host}'s password: █", style = style)
        BasicSecureTextField(
            state = password,
            modifier = Modifier
                .matchParentSize()
                .focusRequester(focus)
                .cancelOnEscape(onDismiss)
                .drawWithContent { }
                .semantics {
                    contentDescription = "SSH password"
                    // Keep edit actions and offsets without exposing the credential.
                    val masked = AnnotatedString("•".repeat(password.text.length))
                    editableText = masked
                    inputText = masked
                },
            textStyle = style,
            cursorBrush = SolidColor(Color.Transparent),
            textObfuscationMode = TextObfuscationMode.Hidden,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Go
            ),
            onKeyboardAction = {
                if (password.text.isNotEmpty()) {
                    val submitted = password.text.toString()
                    password.clearText()
                    onConnect(submitted)
                }
            }
        )
    }
    LaunchedEffect(password) { focus.requestFocus() }
}

// The empty slot switches to the keyboard's normal swipe/dictation editor.
private val terminalKeys = listOf(
    listOf(
        TerminalExtraKey.ESC, TerminalExtraKey.SLASH, TerminalExtraKey.DASH, TerminalExtraKey.PIPE,
        TerminalExtraKey.HOME, TerminalExtraKey.UP, TerminalExtraKey.END, TerminalExtraKey.PAGE_UP
    ),
    listOf(
        TerminalExtraKey.TAB, TerminalExtraKey.CTRL, TerminalExtraKey.ALT, null,
        TerminalExtraKey.LEFT, TerminalExtraKey.DOWN, TerminalExtraKey.RIGHT, TerminalExtraKey.PAGE_DOWN
    )
)

@Composable
private fun TerminalExtraKeysBar(
    onCompose: () -> Unit,
    ctrlArmed: Boolean,
    altArmed: Boolean,
    onDisconnect: (() -> Unit)?,
    onDetachDesk: (() -> Unit)?,
    onKeyPress: (TerminalExtraKey) -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            TerminalKeyRows(onCompose, ctrlArmed, altArmed, onDisconnect, onKeyPress)
        }
        if (onDetachDesk != null) {
            Box(
                modifier = Modifier.width(52.dp).height(72.dp)
                    .semantics { contentDescription = "Detach from tmux desk" }
                    .combinedClickable(onClick = onDetachDesk),
                contentAlignment = Alignment.Center
            ) {
                BasicText(
                    text = "DETACH",
                    style = TextStyle(fontFamily = FontFamily.Monospace, color = LauncherColors.OpenClawCyan),
                    autoSize = TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = 12.sp),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun TerminalKeyRows(
    onCompose: () -> Unit,
    ctrlArmed: Boolean,
    altArmed: Boolean,
    onDisconnect: (() -> Unit)?,
    onKeyPress: (TerminalExtraKey) -> Unit
) {
    // Keep names like CTRL and PGDN intact on compact screens with large text.
    val keySize = remember { TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = 12.sp, stepSize = 0.5.sp) }
    terminalKeys.forEach { row ->
        Row(modifier = Modifier.fillMaxWidth()) {
            row.forEach { key ->
                val armed = (key == TerminalExtraKey.CTRL && ctrlArmed) ||
                    (key == TerminalExtraKey.ALT && altArmed)
                val label = key?.label ?: "Aa"
                Box(
                    modifier = Modifier.weight(1f).height(44.dp)
                        .semantics {
                            when (key) {
                                null -> contentDescription = "Type, swipe or dictate"
                                TerminalExtraKey.CTRL -> contentDescription = "Control"
                                TerminalExtraKey.PAGE_UP -> contentDescription = "Page up"
                                TerminalExtraKey.PAGE_DOWN -> contentDescription = "Page down"
                                TerminalExtraKey.ESC -> contentDescription = "Escape"
                                TerminalExtraKey.UP -> contentDescription = "Up arrow"
                                TerminalExtraKey.DOWN -> contentDescription = "Down arrow"
                                TerminalExtraKey.LEFT -> contentDescription = "Left arrow"
                                TerminalExtraKey.RIGHT -> contentDescription = "Right arrow"
                                else -> Unit
                            }
                            if (key?.isModifier == true) stateDescription = if (armed) "On for next key" else "Off"
                        }
                        .combinedClickable(
                            onClick = { if (key == null) onCompose() else onKeyPress(key) },
                            onLongClickLabel = "Disconnect SSH",
                            onLongClick = if (key == TerminalExtraKey.ESC) onDisconnect else null
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    BasicText(
                        modifier = Modifier.padding(horizontal = 2.dp),
                        text = label,
                        style = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = if (armed) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 17.sp,
                            textDecoration = if (armed) TextDecoration.Underline else null,
                            color = if (armed) LauncherColors.OpenClawCyan else Color.White
                        ),
                        autoSize = if (label.length > 1) keySize else null,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
