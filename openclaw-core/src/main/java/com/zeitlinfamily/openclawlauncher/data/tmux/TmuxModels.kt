package com.zeitlinfamily.openclawlauncher.data.tmux

import androidx.compose.runtime.Immutable

enum class TmuxConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

data class TmuxConnectionState(
    val status: TmuxConnectionStatus = TmuxConnectionStatus.DISCONNECTED,
    val detail: String = "Not configured",
    val hostLabel: String = "",
    val isDemoMode: Boolean = false
)

data class TmuxWindow(
    val sessionName: String,
    val windowIndex: Int,
    val windowName: String,
    val paneId: String,
    val active: Boolean = false,
    val command: String = ""
) {
    val target: String get() = "$sessionName:$windowIndex"
    val label: String get() = "$sessionName:$windowIndex · $windowName"
}

@Immutable
enum class TerminalTarget(
    val id: String,
    val label: String,
    val startupCommand: String?,
    val overrideHost: String? = null
) {
    PHONE("phone", "phone", "tmux new-session -A -s phone"),
    DESK("desk", "desk", "tmux new-session -A -s desk"),
    SHELL("shell", "SSH shell", null),
    SERVER("server", "nacho-server", null, overrideHost = "nacho-server");

    companion object {
        fun fromIdOrTarget(raw: String?): TerminalTarget {
            val clean = raw?.trim()?.lowercase()?.substringBefore(':') ?: return PHONE
            return entries.firstOrNull { it.id == clean || it.label == clean } ?: PHONE
        }
    }
}

enum class TerminalConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

@Immutable
data class TerminalConnectionState(
    val status: TerminalConnectionStatus = TerminalConnectionStatus.DISCONNECTED,
    val detail: String = "Not configured",
    val hostLabel: String = "",
    val target: TerminalTarget = TerminalTarget.PHONE,
    val hostKeyMismatchHost: String? = null,
    val isDemoMode: Boolean = false,
    val untrustedHostKey: UntrustedSshHostKey? = null
)

// Only a launcher-managed desk has its own tmux client as the remote foreground process.
internal val TerminalConnectionState.canDetachDesk: Boolean
    get() = target == TerminalTarget.DESK && status == TerminalConnectionStatus.CONNECTED &&
        !isDemoMode && untrustedHostKey == null && hostKeyMismatchHost == null

data class UntrustedSshHostKey(val host: String, val fingerprint: String)

private val sshCommandHostPattern = Regex("[A-Za-z0-9][A-Za-z0-9.-]*(?::[0-9]{1,5})?")

internal fun isValidSshCommandHost(value: String): Boolean {
    if (!sshCommandHostPattern.matches(value)) return false
    val port = value.substringAfter(':', "")
    return port.isEmpty() || port.toInt() in 1..65535
}

/** Resolves an explicitly configured shortcut. An explicit host or port stays as typed. */
internal fun resolveSshShortcut(host: String, alias: String, configuredHost: String): String =
    if (alias.isNotBlank() && ':' !in host && host.equals(alias, ignoreCase = true)) {
        configuredHost
    } else {
        host
    }

internal data class SshDestination(
    val command: String,
    val host: String,
    val user: String,
    val desk: Boolean = false
)

// The saved host is already the destination. Never resolve it through another alias on retry.
internal fun deskDestination(user: String, host: String): SshDestination? {
    if (!isValidSshCommandHost(host)) return null
    return parseSshDestination("ssh $user@$host", "", "", "")
        ?.takeIf { it.user == user && it.host == host }
        ?.copy(desk = true)
}

internal enum class DeskAction { START, RESUME, KEEP_SHELL, VERIFY_HOST }

internal fun deskAction(connection: TerminalConnectionState?): DeskAction = when {
    connection == null -> DeskAction.START
    connection.untrustedHostKey != null || connection.hostKeyMismatchHost != null -> DeskAction.VERIFY_HOST
    connection.status == TerminalConnectionStatus.CONNECTING || connection.status == TerminalConnectionStatus.CONNECTED ->
        if (connection.target == TerminalTarget.DESK) DeskAction.RESUME else DeskAction.KEEP_SHELL
    else -> DeskAction.START
}

internal fun parseSshDestination(
    command: String,
    defaultUser: String,
    alias: String,
    configuredHost: String
): SshDestination? {
    if (command.length > 512) return null
    val parts = command.trim().split(Regex("""\s+"""))
    if (parts.size != 2 || parts.first() != "ssh") return null
    val target = parts[1]
    val user = target.substringBefore('@', defaultUser)
    val typedHost = target.substringAfter('@')
    val host = resolveSshShortcut(typedHost, alias, configuredHost)
    if (!user.matches(Regex("[A-Za-z0-9_.-]+")) ||
        !isValidSshCommandHost(typedHost) || !isValidSshCommandHost(host)
    ) return null
    return SshDestination("ssh $target", host, user)
}

object TmuxQuickTargets {
    fun parseHostAndPort(raw: String): Pair<String, Int> {
        val clean = raw.trim()
        if (clean.startsWith("[")) {
            val closeIdx = clean.indexOf(']')
            if (closeIdx > 1) {
                val host = clean.substring(1, closeIdx)
                val rest = clean.substring(closeIdx + 1)
                if (rest.startsWith(":")) {
                    val port = rest.substring(1).toIntOrNull()
                    if (port != null && port in 1..65535) return host to port
                }
                return host to 22
            }
        }
        val firstColon = clean.indexOf(':')
        val lastColon = clean.lastIndexOf(':')
        if (firstColon > 0 && firstColon == lastColon && lastColon < clean.lastIndex) {
            val port = clean.substring(lastColon + 1).toIntOrNull()
            if (port != null && port in 1..65535) return clean.substring(0, lastColon) to port
        }
        return clean to 22
    }
}
