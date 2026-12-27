package com.zeitlinfamily.openclawlauncher.data.tmux

import com.jcraft.jsch.Channel
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.termux.terminal.SshTerminalBridge
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.zeitlinfamily.openclawlauncher.preferences.SecretStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.OutputStream
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Properties
import java.util.concurrent.atomic.AtomicLong

/**
 * Persistent SSH PTY transport bridged to Termux's [TerminalSession] / [TerminalEmulator].
 *
 * Held at Application scope so brief backgrounding, pager swipes, or Activity recreation
 * never drops the active interactive shell.
 */
class SshTerminalManager(
    private val secretStore: SecretStore,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    private val lock = Any()
    private val connectionGen = AtomicLong(0L)

    private var sshSession: Session? = null
    private var shellChannel: Channel? = null
    private var remoteOut: OutputStream? = null
    private var readerJob: Job? = null

    private var sshHost: String = "nacho-idea"
    private var sshUser: String = "az"
    private var sshPassword: String = ""
    private var sshPrivateKey: String = ""
    private var acceptedHostKey: UntrustedSshHostKey? = null
    private var lastCols: Int = 80
    private var lastRows: Int = 24

    private val _activeTarget = MutableStateFlow(TerminalTarget.SHELL)
    val activeTarget: StateFlow<TerminalTarget> = _activeTarget.asStateFlow()

    private val _connectionState = MutableStateFlow(TerminalConnectionState())
    val connectionState: StateFlow<TerminalConnectionState> = _connectionState.asStateFlow()

    private val defaultSessionClient = object : TerminalSessionClient {
        override fun onTextChanged(changedSession: TerminalSession) = Unit
        override fun onTitleChanged(changedSession: TerminalSession) = Unit
        override fun onSessionFinished(finishedSession: TerminalSession) = Unit
        override fun onCopyTextToClipboard(session: TerminalSession, text: String?) = Unit
        override fun onPasteTextFromClipboard(session: TerminalSession?) = Unit
        override fun onBell(session: TerminalSession) = Unit
        override fun onColorsChanged(session: TerminalSession) = Unit
        override fun onTerminalCursorStateChange(state: Boolean) = Unit
        override fun getTerminalCursorStyle(): Int = 0
        override fun logError(tag: String?, message: String?) = Unit
        override fun logWarn(tag: String?, message: String?) = Unit
        override fun logInfo(tag: String?, message: String?) = Unit
        override fun logDebug(tag: String?, message: String?) = Unit
        override fun logVerbose(tag: String?, message: String?) = Unit
        override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) = Unit
        override fun logStackTrace(tag: String?, e: Exception?) = Unit
    }

    private fun newBridge(generation: Long) = SshTerminalBridge(
        initialCols = lastCols,
        initialRows = lastRows,
        onSendBytes = { bytes, offset, length -> handleLocalInput(generation, bytes, offset, length) },
        client = defaultSessionClient
    )

    private var bridge = newBridge(connectionGen.get())
    private val _terminalSession = MutableStateFlow(bridge.session)
    val terminalSession = _terminalSession.asStateFlow()
    internal val outputRevision get() = bridge.outputRevision

    // Input queues and their writer threads belong to one connection. A delayed write
    // from a lost socket must never reach a shell opened by a later retry.
    private fun replaceBridge(generation: Long): SshTerminalBridge {
        val previous = bridge
        bridge = newBridge(generation)
        _terminalSession.value = bridge.session
        previous.close()
        return bridge
    }

    private val binding = TerminalUiBinding<TerminalSessionClient> {
        bridge.updateClient(it ?: defaultSessionClient)
    }

    fun attachUiClient(client: TerminalSessionClient) = binding.attach(client)

    fun enableDemoMode() {
        disconnect(clearStatus = false)
        val bridge = replaceBridge(connectionGen.get())
        val target = _activeTarget.value
        val (user, host) = synchronized(lock) { sshUser to resolveHostLocked(target) }
        _connectionState.value = TerminalConnectionState(
            status = TerminalConnectionStatus.CONNECTED,
            detail = "Demo preview",
            hostLabel = "$user@$host",
            target = target,
            isDemoMode = true
        )
        bridge.appendLocalAnsi(
            "\u001B[36mOpenClaw Embedded Terminal\u001B[0m \u001B[90m(demo preview)\u001B[0m\n" +
                "\u001B[32m$user@$host\u001B[0m:\u001B[34m~\u001B[0m$ ${target.startupCommand ?: "bash"}\n" +
                "\u001B[90mConfigure SSH Host, Username, and Key/Password in Settings → Embedded Terminal (SSH) to connect live.\u001B[0m\n" +
                "\u001B[33m[${target.label}]\u001B[0m $ "
        )
    }

    fun configure(host: String, user: String, password: String, privateKey: String) {
        val snapshot = synchronized(lock) {
            val newHost = host.trim().ifBlank { "nacho-idea" }
            val newUser = user.trim().ifBlank { "az" }
            val newKey = privateKey.trim()
            sshHost = newHost
            sshUser = newUser
            sshPassword = password
            sshPrivateKey = newKey
            ConfigSnapshot(
                host = newHost,
                user = newUser,
                hasCreds = password.isNotBlank() || newKey.isNotBlank()
            )
        }

        if (!snapshot.hasCreds) {
            disconnect(clearStatus = false)
            val bridge = replaceBridge(connectionGen.get())
            val target = _activeTarget.value
            val label = "${snapshot.user}@${target.overrideHost ?: snapshot.host}"
            _connectionState.value = TerminalConnectionState(
                status = TerminalConnectionStatus.DISCONNECTED,
                detail = "Set SSH key or password in Settings",
                hostLabel = label,
                target = target,
                isDemoMode = false
            )
            bridge.appendLocalAnsi(
                "\u001B[33m[ssh]\u001B[0m Not configured for \u001B[1m$label\u001B[0m.\n" +
                    "\u001B[90mOpen Settings → Embedded Terminal (SSH) to add your Ed25519 private key or password.\u001B[0m\n"
            )
            return
        }

        connect(_activeTarget.value)
    }

    fun selectTarget(target: TerminalTarget) {
        _activeTarget.value = target
        if (_connectionState.value.isDemoMode) {
            enableDemoMode()
            return
        }
        connect(target)
    }

    fun reconnect() {
        if (_connectionState.value.isDemoMode) {
            enableDemoMode()
            return
        }
        connect(_activeTarget.value)
    }

    fun resetHostKeyAndReconnect() {
        val mismatchHost = _connectionState.value.hostKeyMismatchHost
            ?: synchronized(lock) { resolveHostLocked(_activeTarget.value) }
        TofuHostKeyRepository(secretStore).clearHost(mismatchHost)
        connect(_activeTarget.value)
    }

    fun resize(cols: Int, rows: Int) {
        val safeCols = cols.coerceIn(20, 400)
        val safeRows = rows.coerceIn(5, 200)
        val channelToResize = synchronized(lock) {
            if (safeCols == lastCols && safeRows == lastRows) return
            lastCols = safeCols
            lastRows = safeRows
            shellChannel
        }
        if (channelToResize != null && channelToResize.isConnected) {
            scope.launch {
                runCatching {
                    when (channelToResize) {
                        is ChannelExec -> channelToResize.setPtySize(safeCols, safeRows, 0, 0)
                        is ChannelShell -> channelToResize.setPtySize(safeCols, safeRows, 0, 0)
                        else -> Unit
                    }
                }
            }
        }
    }

    fun sendBytes(bytes: ByteArray) {
        bridge.writeInput(bytes)
    }

    fun approveHostKey(key: UntrustedSshHostKey) {
        synchronized(lock) {
            if (_connectionState.value.untrustedHostKey == key) acceptedHostKey = key
        }
    }

    fun connectWithPassword(host: String, user: String, password: String, desk: Boolean = false) {
        synchronized(lock) {
            sshHost = host
            sshUser = user
        }
        connect(if (desk) TerminalTarget.DESK else TerminalTarget.SHELL, password)
    }

    fun connect(target: TerminalTarget = _activeTarget.value, passwordOverride: String? = null) {
        _activeTarget.value = target
        val creds = synchronized(lock) {
            SshCredentials(
                host = resolveHostLocked(target),
                user = sshUser,
                password = passwordOverride ?: sshPassword,
                privateKey = if (passwordOverride == null) sshPrivateKey else "",
                cols = lastCols,
                rows = lastRows
            )
        }
        val approvedKey = synchronized(lock) {
            acceptedHostKey.also { acceptedHostKey = null }
        }
        val hostLabel = "${creds.user}@${creds.host}"

        if (creds.password.isBlank() && creds.privateKey.isBlank()) {
            _connectionState.value = TerminalConnectionState(
                status = TerminalConnectionStatus.DISCONNECTED,
                detail = "Set SSH key or password in Settings",
                hostLabel = hostLabel,
                target = target
            )
            return
        }

        disconnect(clearStatus = false)
        val myGen = connectionGen.incrementAndGet()
        val bridge = replaceBridge(myGen)
        _connectionState.value = TerminalConnectionState(
            status = TerminalConnectionStatus.CONNECTING,
            detail = "Connecting to $hostLabel…",
            hostLabel = hostLabel,
            target = target
        )
        if (passwordOverride == null) {
            bridge.appendLocalAnsi("\u001B[90m[ssh] Connecting to $hostLabel (${target.label})…\u001B[0m\n")
        }

        val job = scope.launch {
            var attemptSession: Session? = null
            var attemptChannel: Channel? = null
            var attemptOut: OutputStream? = null
            var attemptMismatchHost: String? = null
            var untrustedHostKey: UntrustedSshHostKey? = null

            val attemptHostKeyRepo = TofuHostKeyRepository(
                store = secretStore,
                onFirstTrust = { h, fp ->
                    if (connectionGen.get() == myGen) {
                        if (passwordOverride == null) {
                            bridge.appendLocalAnsi("\u001B[90m[ssh] Trusted host key for $h ($fp)\u001B[0m\n")
                        }
                    }
                },
                onKeyMismatch = { h, expectedFp, actualFp ->
                    attemptMismatchHost = h
                    if (connectionGen.get() == myGen) {
                        bridge.appendLocalAnsi(
                            "\u001B[31m[ssh] WARNING: Host key changed for $h!\n" +
                                "  Expected: $expectedFp\n" +
                                "  Received: $actualFp\n" +
                                "  Connection refused. Verify the server identity before attempting to reconnect.\u001B[0m\n"
                        )
                    }
                },
                allowFirstTrust = { host, fingerprint ->
                    val candidate = UntrustedSshHostKey(host, fingerprint)
                    val approved = connectionGen.get() == myGen &&
                        (passwordOverride == null || approvedKey == candidate)
                    if (!approved) untrustedHostKey = candidate
                    approved
                }
            )

            try {
                val (hostOnly, port) = TmuxQuickTargets.parseHostAndPort(creds.host)
                val jsch = JSch()
                jsch.hostKeyRepository = attemptHostKeyRepo
                if (creds.privateKey.isNotBlank()) {
                    jsch.addIdentity(
                        "openclaw-launcher",
                        creds.privateKey.toByteArray(Charsets.UTF_8),
                        null,
                        null
                    )
                }

                val session = jsch.getSession(creds.user, hostOnly, port).apply {
                    if (creds.password.isNotBlank() && creds.privateKey.isBlank()) {
                        setPassword(creds.password)
                    }
                    val config = Properties().apply {
                        put("StrictHostKeyChecking", "yes")
                        put("PreferredAuthentications", "publickey,keyboard-interactive,password")
                    }
                    setConfig(config)
                    // Keep the original TCP connection through short network handoffs.
                    // Never replay credentials or commands into a replacement shell.
                    serverAliveInterval = 15_000
                    serverAliveCountMax = 12
                    connect(12_000)
                }
                attemptSession = session

                // If superseded while connect() was blocking, abort and close cleanly in finally
                if (!isActive || connectionGen.get() != myGen) return@launch

                val (cols, rows) = synchronized(lock) { lastCols to lastRows }
                // Request a dedicated PTY for a fixed startup command. Typing a command
                // into a login shell could send it to a profile prompt or another program.
                val startup = target.startupCommand
                val channel: Channel = if (startup != null) {
                    (session.openChannel("exec") as ChannelExec).apply {
                        setCommand(startup)
                        setPty(true)
                        setPtyType("xterm-256color", cols, rows, 0, 0)
                    }
                } else {
                    (session.openChannel("shell") as ChannelShell).apply {
                        setPty(true)
                        setPtyType("xterm-256color", cols, rows, 0, 0)
                    }
                }
                val input = channel.inputStream
                val output = channel.outputStream
                channel.connect(8_000)
                attemptChannel = channel
                attemptOut = output

                val installed = synchronized(lock) {
                    if (!isActive || connectionGen.get() != myGen) {
                        false
                    } else {
                        sshSession = session
                        shellChannel = channel
                        remoteOut = output
                        true
                    }
                }
                if (!installed) return@launch

                _connectionState.value = TerminalConnectionState(
                    status = TerminalConnectionStatus.CONNECTED,
                    detail = "${target.label} · $hostLabel",
                    hostLabel = hostLabel,
                    target = target,
                    isDemoMode = false
                )

                val buffer = ByteArray(4096)
                // A closed channel may still have unread PTY output. Drain through EOF.
                while (isActive && connectionGen.get() == myGen) {
                    val n = input.read(buffer)
                    if (n <= 0) break
                    if (connectionGen.get() == myGen) {
                        bridge.feedRemoteBytes(buffer, n)
                    }
                }

                if (isActive && connectionGen.get() == myGen) {
                    val exit = channel.exitStatus
                    val detail = when {
                        exit < 0 -> "SSH connection lost. Retry to open a new shell."
                        exit == 0 && target == TerminalTarget.DESK -> "Detached from desk"
                        exit == 0 -> "Session closed"
                        target == TerminalTarget.DESK -> "Couldn’t start desk. Check tmux on ${creds.host} (exit $exit)."
                        else -> "Shell exited with status $exit"
                    }
                    _connectionState.value = TerminalConnectionState(
                        status = TerminalConnectionStatus.DISCONNECTED,
                        detail = detail,
                        hostLabel = hostLabel,
                        target = target
                    )
                }
            } catch (err: Throwable) {
                if (!isActive || connectionGen.get() != myGen) return@launch
                val host = TmuxQuickTargets.parseHostAndPort(creds.host).first
                val causes = generateSequence(err) { it.cause }.toList()
                val msg = when {
                    attemptMismatchHost != null -> "Host key changed. Verify the server identity before connecting again."
                    causes.any { it is UnknownHostException } ->
                        "Can’t find $host. Check Tailscale DNS or edit the command to use the full hostname or IP address."
                    causes.any { it is SocketTimeoutException } ||
                        err.message.orEmpty().contains("timeout", ignoreCase = true) ->
                        "Couldn’t reach $host. Check that OpenClaw is routed through Tailscale, then retry."
                    err.message.orEmpty().startsWith("Auth fail", ignoreCase = true) ->
                        "Sign-in failed. Check the SSH username and password, then retry."
                    else -> "Couldn’t connect to $host. Check that SSH is running and the port is correct."
                }
                if (passwordOverride == null) {
                    bridge.appendLocalAnsi("\n\u001B[31m[ssh] Error: $msg\u001B[0m\n")
                }
                _connectionState.value = TerminalConnectionState(
                    status = TerminalConnectionStatus.ERROR,
                    detail = msg,
                    hostLabel = hostLabel,
                    target = target,
                    hostKeyMismatchHost = attemptMismatchHost,
                    untrustedHostKey = untrustedHostKey
                )
            } finally {
                synchronized(lock) {
                    if (sshSession === attemptSession) sshSession = null
                    if (shellChannel === attemptChannel) shellChannel = null
                    if (remoteOut === attemptOut) remoteOut = null
                }
                runCatching { attemptOut?.close() }
                runCatching { attemptChannel?.disconnect() }
                runCatching { attemptSession?.disconnect() }
            }
        }

        synchronized(lock) {
            readerJob = job
        }
    }

    fun disconnect(clearStatus: Boolean = true) {
        connectionGen.incrementAndGet()
        val (job, out, chan, sess) = synchronized(lock) {
            val j = readerJob
            val o = remoteOut
            val c = shellChannel
            val s = sshSession
            readerJob = null
            remoteOut = null
            shellChannel = null
            sshSession = null
            Quad(j, o, c, s)
        }
        job?.cancel()
        // Close sockets off the calling thread so Main thread never blocks on network IO
        if (out != null || chan != null || sess != null) {
            scope.launch {
                runCatching { out?.close() }
                runCatching { chan?.disconnect() }
                runCatching { sess?.disconnect() }
            }
        }
        if (clearStatus) {
            val target = _activeTarget.value
            val (user, host) = synchronized(lock) { sshUser to resolveHostLocked(target) }
            _connectionState.value = TerminalConnectionState(
                status = TerminalConnectionStatus.DISCONNECTED,
                detail = "Disconnected",
                hostLabel = "$user@$host",
                target = target
            )
        }
    }

    private fun handleLocalInput(generation: Long, bytes: ByteArray, offset: Int, length: Int) {
        if (generation != connectionGen.get()) return
        if (_connectionState.value.isDemoMode) {
            val text = String(bytes, offset, length, Charsets.UTF_8)
            val echoed = text.replace("\r", "\n\u001B[33m[${_activeTarget.value.label}]\u001B[0m $ ")
            bridge.appendLocalAnsi(echoed)
            return
        }
        val out = synchronized(lock) {
            if (generation != connectionGen.get()) return
            remoteOut
        } ?: return
        runCatching {
            out.write(bytes, offset, length)
            out.flush()
        }
    }

    private fun resolveHostLocked(target: TerminalTarget): String =
        target.overrideHost ?: sshHost

    private data class ConfigSnapshot(
        val host: String,
        val user: String,
        val hasCreds: Boolean
    )

    private data class SshCredentials(
        val host: String,
        val user: String,
        val password: String,
        val privateKey: String,
        val cols: Int,
        val rows: Int
    )

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}
