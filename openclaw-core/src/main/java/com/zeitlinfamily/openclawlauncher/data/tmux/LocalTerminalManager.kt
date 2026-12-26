package com.zeitlinfamily.openclawlauncher.data.tmux

import android.content.Context
import android.os.FileObserver
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import java.io.File
import java.io.IOException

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
    private val sshDirectory = File(appContext.cacheDir, "terminal-ssh").apply { mkdirs() }
    private val shellProfile = File(sshDirectory, "profile").apply {
        appContext.assets.open("openclaw-terminal.sh").use { source ->
            outputStream().use { destination -> source.copyTo(destination) }
        }
    }

    private val sshRequestChannel = Channel<String>(Channel.CONFLATED)
    val sshRequests = sshRequestChannel.receiveAsFlow()
    private val requestName = Regex("command\\.[A-Za-z0-9]{8}\\.ready")

    @Suppress("DEPRECATION") // The File constructor requires Android 10.
    private val requestObserver = object : FileObserver(sshDirectory.absolutePath, MOVED_TO) {
        override fun onEvent(event: Int, path: String?) {
            if (path == null || !requestName.matches(path)) return
            val request = File(sshDirectory, path)
            val target = try {
                if (request.length() in 1L..500L) request.readText() else null
            } catch (_: IOException) {
                null
            } finally {
                request.delete()
            }
            target?.let { sshRequestChannel.trySend(it) }
        }
    }.apply { startWatching() }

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

    private val binding = TerminalUiBinding<TerminalSessionClient> { uiClient = it }

    fun attachUiClient(client: TerminalSessionClient) = binding.attach(client)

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
            "ENV=${shellProfile.absolutePath}",
            "OPENCLAW_SSH_DIR=${sshDirectory.absolutePath}"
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
