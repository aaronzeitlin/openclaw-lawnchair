package com.zeitlinfamily.openclawlauncher.data.tmux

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
