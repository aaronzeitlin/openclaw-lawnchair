package com.zeitlinfamily.openclawlauncher.work

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri

internal fun WorkItem.alertKey(): String? {
    if (!follow.alerts || session == null) return null
    val key = when {
        phase == Phase.DECISION && decision != null -> fingerprint("decision", decision)
        phase == Phase.CHECK && receipts.any { it.status == "failed" } -> resultId
        phase == Phase.REVIEW && !follow.attentionOnly -> resultId
        else -> null
    }
    return key?.takeUnless { it == follow.notified }
}

/** Content-free even on an unlocked notification shade. Taps always re-enter Activity. */
internal class WorkAlerts(private val context: Context) {
    private val manager get() = context.getSystemService(NotificationManager::class.java)
    private val channel = "followed-work"

    fun available(): Boolean {
        val service = manager ?: return false
        service.createNotificationChannel(NotificationChannel(channel, "Followed work", NotificationManager.IMPORTANCE_DEFAULT))
        return service.areNotificationsEnabled() && service.getNotificationChannel(channel)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun cancel(id: String) { manager?.cancel("work-$id", 1) }

    fun show(id: String): Boolean {
        if (!available()) return false
        val intent = Intent(OPEN_WORK).setClassName(context, "app.lawnchair.LawnchairLauncher")
            .setData(Uri.parse("ghost-work://review/$id"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val tap = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = Notification.Builder(context, channel)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Ghost · Followed work")
            .setContentText("An update is ready to review")
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setAutoCancel(true).setOnlyAlertOnce(true).setContentIntent(tap)
            .addAction(Notification.Action.Builder(null, "Review", tap).build())
            .build()
        return try {
            manager?.notify("work-$id", 1, notification)
            true
        } catch (_: SecurityException) { false }
    }
}

private const val OPEN_WORK = "com.zeitlinfamily.openclawlauncher.REVIEW_WORK"

fun Intent.workLink(): String? {
    if (action != OPEN_WORK || flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
    val uri = data ?: return null
    if (uri.scheme != "ghost-work" || uri.authority != "review" || uri.pathSegments.size != 1) return null
    return uri.lastPathSegment?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }
}
