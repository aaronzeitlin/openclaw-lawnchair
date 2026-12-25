package com.zeitlinfamily.openclawlauncher.data.tmux

import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.util.Properties

/**
 * Direct native SSH PTY client for tmux (`ssh az@nacho-idea` -> `tmux new-session -A -s phone`).
 * Zero bridge daemon required on the host.
 */
class TmuxClient(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    private var session: Session? = null
    private var channel: ChannelShell? = null
    private var outputStream: OutputStream? = null
    private var readerJob: Job? = null

    private var lastHost: String = "nacho-idea"
    private var lastUser: String = "az"
    private var lastPassword: String = ""
    private var lastPrivateKey: String = ""
    private var activeSessionName: String = "phone"

    private val _connectionState = MutableStateFlow(TmuxConnectionState())
    val connectionState: StateFlow<TmuxConnectionState> = _connectionState.asStateFlow()

    private val _windows = MutableStateFlow(defaultSessionPills("phone"))
    val windows: StateFlow<List<TmuxWindow>> = _windows.asStateFlow()

    private val _selectedTarget = MutableStateFlow<String?>("phone")
    val selectedTarget: StateFlow<String?> = _selectedTarget.asStateFlow()

    private val _paneOutput = MutableStateFlow("")
    val paneOutput: StateFlow<String> = _paneOutput.asStateFlow()

    fun enableDemoMode() {
        disconnect(clearStatus = false)
        _windows.value = defaultSessionPills("phone")
        _selectedTarget.value = "phone"
        _paneOutput.value = """
            az@nacho-idea:~$ tmux new-session -A -s phone
            [phone] ready (demo preview)

            Configure SSH Host (default: nacho-idea), Username (az), and Password or
            Ed25519 Private Key in Settings, then tap Connect.
        """.trimIndent()
        _connectionState.value = TmuxConnectionState(
            status = TmuxConnectionStatus.CONNECTED,
            detail = "Demo preview",
            hostLabel = "az@nacho-idea",
            isDemoMode = true
        )
    }

    fun configure(host: String, user: String, password: String, privateKey: String) {
        lastHost = host.trim().ifBlank { "nacho-idea" }
        lastUser = user.trim().ifBlank { "az" }
        lastPassword = password
        lastPrivateKey = privateKey.trim()

        if (lastPassword.isBlank() && lastPrivateKey.isBlank()) {
            disconnect(clearStatus = false)
            _connectionState.value = TmuxConnectionState(
                status = TmuxConnectionStatus.DISCONNECTED,
                detail = "Set SSH key or password in Settings",
                hostLabel = "$lastUser@$lastHost"
            )
            return
        }

        connect(activeSessionName)
    }

    fun connect(sessionName: String = activeSessionName) {
        activeSessionName = sessionName.trim().ifBlank { "phone" }
        _selectedTarget.value = activeSessionName
        _windows.value = defaultSessionPills(activeSessionName)

        if (_connectionState.value.isDemoMode) return
        if (lastHost.isBlank() || lastUser.isBlank()) return

        disconnect(clearStatus = false)
        _connectionState.value = TmuxConnectionState(
            status = TmuxConnectionStatus.CONNECTING,
            detail = "ssh $lastUser@$lastHost…",
            hostLabel = "$lastUser@$lastHost"
        )

        readerJob = scope.launch {
            runCatching {
                val (hostOnly, port) = parseHostAndPort(lastHost)
                val jsch = JSch()
                if (lastPrivateKey.isNotBlank()) {
                    jsch.addIdentity(
                        "openclaw-phone",
                        lastPrivateKey.toByteArray(Charsets.UTF_8),
                        null,
                        null
                    )
                }

                val sshSession = jsch.getSession(lastUser, hostOnly, port).apply {
                    if (lastPassword.isNotBlank() && lastPrivateKey.isBlank()) {
                        setPassword(lastPassword)
                    }
                    val config = Properties().apply {
                        put("StrictHostKeyChecking", "no")
                        put("PreferredAuthentications", "publickey,keyboard-interactive,password")
                    }
                    setConfig(config)
                    serverAliveInterval = 20_000
                    connect(12_000)
                }

                val shell = (sshSession.openChannel("shell") as ChannelShell).apply {
                    setPty(true)
                    setPtyType("xterm-256color", 90, 32, 0, 0)
                }
                val input = shell.inputStream
                val out = shell.outputStream
                shell.connect(8_000)

                session = sshSession
                channel = shell
                outputStream = out

                _connectionState.value = TmuxConnectionState(
                    status = TmuxConnectionStatus.CONNECTED,
                    detail = "tmux · $activeSessionName",
                    hostLabel = "$lastUser@$lastHost",
                    isDemoMode = false
                )
                _paneOutput.value = ""

                // Immediately open/attach a clean tmux session on the remote host
                out.write("tmux new-session -A -s $activeSessionName\r".toByteArray(Charsets.UTF_8))
                out.flush()

                val buffer = ByteArray(4096)
                val acc = StringBuilder()
                while (isActive && !shell.isClosed) {
                    val n = input.read(buffer)
                    if (n <= 0) break
                    val chunk = stripAnsi(String(buffer, 0, n, Charsets.UTF_8))
                    if (chunk.isNotEmpty()) {
                        acc.append(chunk)
                        if (acc.length > MAX_BUFFER_CHARS) {
                            acc.delete(0, acc.length - MAX_BUFFER_CHARS)
                        }
                        _paneOutput.value = acc.toString()
                    }
                }
                if (isActive) {
                    _connectionState.value = TmuxConnectionState(
                        status = TmuxConnectionStatus.DISCONNECTED,
                        detail = "Session ended — tap Refresh to reconnect",
                        hostLabel = "$lastUser@$lastHost"
                    )
                }
            }.onFailure { err ->
                _connectionState.value = TmuxConnectionState(
                    status = TmuxConnectionStatus.ERROR,
                    detail = err.message ?: "SSH connection failed",
                    hostLabel = "$lastUser@$lastHost"
                )
            }
        }
    }

    fun selectWindow(target: String) {
        if (_connectionState.value.isDemoMode) {
            _selectedTarget.value = target
            _paneOutput.value = "az@nacho-idea:~$ tmux new-session -A -s $target (demo)\n"
            return
        }
        connect(target)
    }

    fun refreshNow() {
        if (_connectionState.value.isDemoMode) return
        connect(activeSessionName)
    }

    suspend fun sendKeys(text: String = "", enter: Boolean = true, specialKey: String? = null): Result<Unit> {
        if (_connectionState.value.isDemoMode) {
            val shown = specialKey?.let { "<$it>" } ?: text
            _paneOutput.value = _paneOutput.value + "\n$ $shown"
            return Result.success(Unit)
        }
        val out = outputStream ?: return Result.failure(IllegalStateException("SSH not connected"))
        return withContext(Dispatchers.IO) {
            runCatching {
                val payload = when (specialKey) {
                    "C-c" -> "\u0003"
                    "C-d" -> "\u0004"
                    "Escape" -> "\u001B"
                    "Tab" -> "\t"
                    "Up" -> "\u001B[A"
                    "Down" -> "\u001B[B"
                    "Enter" -> "\r"
                    "tmux-new-win" -> "\u0002c"
                    "tmux-next-win" -> "\u0002n"
                    "tmux-prev-win" -> "\u0002p"
                    else -> if (enter) "$text\r" else text
                }
                out.write(payload.toByteArray(Charsets.UTF_8))
                out.flush()
            }
        }
    }

    suspend fun createNewWindow(): Result<Unit> = sendKeys(specialKey = "tmux-new-win")

    fun disconnect(clearStatus: Boolean = true) {
        readerJob?.cancel()
        readerJob = null
        runCatching { outputStream?.close() }
        runCatching { channel?.disconnect() }
        runCatching { session?.disconnect() }
        outputStream = null
        channel = null
        session = null
        if (clearStatus) {
            _connectionState.value = TmuxConnectionState(
                status = TmuxConnectionStatus.DISCONNECTED,
                detail = "Disconnected",
                hostLabel = "$lastUser@$lastHost"
            )
        }
    }

    companion object {
        private const val MAX_BUFFER_CHARS = 18_000
        private val ANSI_REGEX = Regex("""\u001B(?:\[[0-9;?]*[ -/]*[@-~]|\][^\u0007\u001B]*(?:\u0007|\u001B\\)|[@-Z\\-_])""")

        fun stripAnsi(raw: String): String =
            raw.replace(ANSI_REGEX, "").replace("\r\n", "\n").replace('\r', '\n')

        fun parseHostAndPort(raw: String): Pair<String, Int> {
            val clean = raw.trim()
            val idx = clean.lastIndexOf(':')
            if (idx > 0 && idx < clean.lastIndex) {
                val port = clean.substring(idx + 1).toIntOrNull()
                if (port != null) return clean.substring(0, idx) to port
            }
            return clean to 22
        }

        private fun defaultSessionPills(active: String): List<TmuxWindow> = listOf(
            TmuxWindow("phone", 0, "phone", "%0", active = active == "phone"),
            TmuxWindow("desk", 0, "desk", "%1", active = active == "desk")
        )
    }
}
