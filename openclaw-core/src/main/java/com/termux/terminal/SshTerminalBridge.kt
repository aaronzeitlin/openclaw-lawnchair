package com.termux.terminal

import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Bridges an arbitrary byte stream (SSH PTY InputStream/OutputStream) into Termux's
 * [TerminalSession] and [TerminalEmulator] without spawning a local JNI subprocess.
 *
 * Uses Termux's bounded [ByteQueue] (`mProcessToTerminalIOQueue`) with coalesced
 * main-thread draining so heavy remote output never floods the main Looper or OOMs,
 * and tracks a screen generation so stale bytes never bleed across [clearScreen].
 */
class SshTerminalBridge(
    initialCols: Int = 80,
    initialRows: Int = 24,
    transcriptRows: Int = 2000,
    private val onSendBytes: (ByteArray, Int, Int) -> Unit,
    client: TerminalSessionClient
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val closed = AtomicBoolean(false)
    private val drainScheduled = AtomicBoolean(false)
    private val screenGen = AtomicLong(0L)
    private val drainBuffer = ByteArray(16 * 1024)

    // Publish after the emulator applies a batch, including cursor-only updates.
    // A newly visible view immediately receives the latest frame without polling.
    private val _outputRevision = MutableStateFlow(0)
    val outputRevision = _outputRevision.asStateFlow()

    val session: TerminalSession = TerminalSession(
        "",
        "",
        emptyArray(),
        emptyArray(),
        transcriptRows,
        client
    ).apply {
        // Ensure mTerminalFileDescriptor is -1 so TerminalSession.updateSize()
        // never calls ioctl on fd 0 (stdin).
        runCatching {
            val fdField = TerminalSession::class.java.getDeclaredField("mTerminalFileDescriptor")
            fdField.isAccessible = true
            fdField.setInt(this, -1)
        }
        mShellPid = 1
        mEmulator = TerminalEmulator(
            this,
            initialCols.coerceAtLeast(20),
            initialRows.coerceAtLeast(8),
            transcriptRows,
            client
        )
    }

    private val writerThread = Thread({
        val buffer = ByteArray(4096)
        while (!closed.get()) {
            val bytesRead = session.mTerminalToProcessIOQueue.read(buffer, true)
            if (bytesRead <= 0) break
            runCatching { onSendBytes(buffer, 0, bytesRead) }
        }
    }, "SshTerminalWriter").apply {
        isDaemon = true
        start()
    }

    fun updateClient(client: TerminalSessionClient) {
        session.updateTerminalSessionClient(client)
    }

    /**
     * Feeds remote PTY bytes into the bounded queue (providing backpressure to the SSH reader)
     * and schedules a single coalesced drain onto the main thread.
     */
    fun feedRemoteBytes(bytes: ByteArray, length: Int) {
        if (closed.get() || length <= 0) return
        val gen = screenGen.get()
        if (!session.mProcessToTerminalIOQueue.write(bytes, 0, length)) return
        scheduleDrain(gen)
    }

    private fun scheduleDrain(expectedGen: Long) {
        if (drainScheduled.compareAndSet(false, true)) {
            mainHandler.post {
                drainScheduled.set(false)
                if (closed.get()) return@post
                val bytesRead = session.mProcessToTerminalIOQueue.read(drainBuffer, false)
                if (bytesRead > 0 && screenGen.get() == expectedGen) {
                    session.mEmulator?.append(drainBuffer, bytesRead)
                    _outputRevision.value++
                    session.notifyScreenUpdate()
                }
                // If more data arrived while draining, schedule another coalesced pass
                if (bytesRead == drainBuffer.size && !closed.get()) {
                    scheduleDrain(screenGen.get())
                }
            }
        }
    }

    /**
     * Writes local status/diagnostic text (with optional ANSI styling) directly to the screen.
     */
    fun appendLocalAnsi(text: String) {
        val normalized = text.replace("\r\n", "\n").replace("\n", "\r\n")
        val bytes = normalized.toByteArray(Charsets.UTF_8)
        feedRemoteBytes(bytes, bytes.size)
    }

    /**
     * Sends keystrokes or extra-key escape sequences through the session input queue.
     */
    fun writeInput(bytes: ByteArray) {
        if (closed.get() || bytes.isEmpty()) return
        session.write(bytes, 0, bytes.size)
    }

    fun clearScreen() {
        screenGen.incrementAndGet()
        mainHandler.post {
            if (closed.get()) return@post
            // Flush any queued bytes from the previous session before resetting
            while (session.mProcessToTerminalIOQueue.read(drainBuffer, false) > 0) {
                // discard stale bytes
            }
            session.mEmulator?.reset()
            _outputRevision.value++
            session.notifyScreenUpdate()
        }
    }

    fun close() {
        if (closed.compareAndSet(false, true)) {
            session.mShellPid = -1
            session.mTerminalToProcessIOQueue.close()
            session.mProcessToTerminalIOQueue.close()
            writerThread.interrupt()
        }
    }
}
