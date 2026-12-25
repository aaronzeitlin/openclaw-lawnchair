package com.zeitlinfamily.openclawlauncher.data.tmux

import android.content.Context
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Persistent local Android phone shell powered by Termux's native [TerminalSession] PTY.
 *
 * Launches `/system/bin/sh` directly on the device with `TERM=xterm-256color`, surviving
 * brief backgrounding and tab swipes without dropping the interactive shell.
 */
class LocalTerminalManager(context: Context) {
    private val appContext = context.applicationContext
    private val homeDir: String = File(appContext.filesDir, "home").apply { mkdirs() }.absolutePath
    private val tmpDir: String = appContext.cacheDir.absolutePath

    @Volatile
    private var uiClient: TerminalSessionClient? = null

    private val _isRunning = MutableStateFlow(true)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val delegatingClient = object : TerminalSessionClient {
        override fun onTextChanged(changedSession: TerminalSession) {
            uiClient?.onTextChanged(changedSession)
        }

        override fun onTitleChanged(changedSession: TerminalSession) {
            uiClient?.onTitleChanged(changedSession)
        }

        override fun onSessionFinished(finishedSession: TerminalSession) {
            if (finishedSession === _session.value) {
                _isRunning.value = false
            }
            uiClient?.onSessionFinished(finishedSession)
        }

        override fun onCopyTextToClipboard(session: TerminalSession, text: String?) {
            uiClient?.onCopyTextToClipboard(session, text)
        }

        override fun onPasteTextFromClipboard(session: TerminalSession?) {
            uiClient?.onPasteTextFromClipboard(session)
        }

        override fun onBell(session: TerminalSession) {
            uiClient?.onBell(session)
        }

        override fun onColorsChanged(session: TerminalSession) {
            uiClient?.onColorsChanged(session)
        }

        override fun onTerminalCursorStateChange(state: Boolean) {
            uiClient?.onTerminalCursorStateChange(state)
        }

        override fun getTerminalCursorStyle(): Int = uiClient?.getTerminalCursorStyle() ?: 0
        override fun logError(tag: String?, message: String?) = Unit
        override fun logWarn(tag: String?, message: String?) = Unit
        override fun logInfo(tag: String?, message: String?) = Unit
        override fun logDebug(tag: String?, message: String?) = Unit
        override fun logVerbose(tag: String?, message: String?) = Unit
        override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) = Unit
        override fun logStackTrace(tag: String?, e: Exception?) = Unit
    }

    private val _session = MutableStateFlow(createLocalShellSession())
    val session: StateFlow<TerminalSession> = _session.asStateFlow()

    fun attachUiClient(client: TerminalSessionClient?) {
        uiClient = client
    }

    fun restartSession() {
        val old = _session.value
        runCatching { old.finishIfRunning() }
        _isRunning.value = true
        _session.value = createLocalShellSession()
    }

    fun sendBytes(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        val active = _session.value
        if (active.isRunning) {
            active.write(bytes, 0, bytes.size)
        }
    }

    private fun createLocalShellSession(): TerminalSession {
        val shellPath = "/system/bin/sh"
        val existingPath = System.getenv("PATH").orEmpty()
        val pathParts = listOf(
            "/system/bin",
            "/system/xbin",
            "/vendor/bin",
            "/product/bin",
            existingPath
        ).filter { it.isNotBlank() }.joinToString(":")

        val env = arrayOf(
            "TERM=xterm-256color",
            "COLORTERM=truecolor",
            "HOME=$homeDir",
            "TMPDIR=$tmpDir",
            "PATH=$pathParts",
            "PS1=\$ "
        )

        return TerminalSession(
            shellPath,
            homeDir,
            arrayOf(shellPath, "-i"),
            env,
            2000,
            delegatingClient
        )
    }
}
