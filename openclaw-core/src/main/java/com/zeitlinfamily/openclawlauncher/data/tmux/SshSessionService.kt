package com.zeitlinfamily.openclawlauncher.data.tmux

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Keep the existing interactive PTY alive while the launcher is behind another app. */
class SshSessionService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observer: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val runtime = OpenClawRuntime.getInstance(applicationContext)
        val promoted = try {
            promote()
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        }
        if (!promoted) {
            stopSelf(startId)
            runtime.showBanner("Android restricted background SSH. Keep Terminal open.")
            return START_NOT_STICKY
        }
        observer?.cancel()
        observer = scope.launch {
            runtime.sshTerminal?.connectionState?.first {
                it.status != TerminalConnectionStatus.CONNECTING && it.status != TerminalConnectionStatus.CONNECTED
            }
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun promote(): Boolean {
        val manager = getSystemService(NotificationManager::class.java) ?: return false
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "SSH sessions", NotificationManager.IMPORTANCE_LOW)
        )
        // Neither the notification nor the service intent contains a host, command or credential.
        val notice = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle("SSH terminal active")
            .setContentText("Long-press Esc in Terminal to disconnect.")
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .build()
        startForeground(FOREGROUND_ID, notice)
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "ssh_session"
        private const val FOREGROUND_ID = 20421

        fun start(context: Context): Boolean = try {
            context.startForegroundService(Intent(context, SshSessionService::class.java)) != null
        } catch (_: IllegalStateException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
