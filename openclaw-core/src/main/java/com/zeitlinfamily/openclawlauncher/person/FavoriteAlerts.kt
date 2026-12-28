package com.zeitlinfamily.openclawlauncher.person

import android.app.KeyguardManager
import android.app.Notification
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.distinctUntilChanged

internal data class Sender(val phone: String?, val conversation: String?) {
    fun verifiedForReply(person: FavoritePerson) =
        !person.unavailable && person.alerts && phone != null && phoneNumber(phone) == person.number

    fun matches(person: FavoritePerson): Boolean {
        if (!person.alerts || person.unavailable) return false
        // A supplied phone number always takes precedence over a previously linked shortcut.
        if (phone != null) return phoneNumber(phone) == person.number
        return !conversation.isNullOrBlank() && person.conversation == conversation
    }
}

data class FavoriteAlert(
    val key: String,
    val posted: Long,
    val preview: String?,
    val canReply: Boolean
)

private fun Notification.replyAction() = actions.orEmpty().singleOrNull { action ->
    Build.VERSION.SDK_INT >= 31 && action.actionIntent?.isImmutable == false &&
        action.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY &&
        action.actionIntent?.creatorPackage == MESSAGES && action.actionIntent?.creatorUserHandle == Process.myUserHandle() &&
        action.remoteInputs.orEmpty().count { it.allowFreeFormInput } == 1
}

internal data class DirectMessage(val sender: Sender, val label: String, val text: String?)

internal fun StatusBarNotification.directMessage(): DirectMessage? {
    if (Build.VERSION.SDK_INT < 30 || packageName != MESSAGES || user != Process.myUserHandle() || isOngoing ||
        notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 || notification.category != Notification.CATEGORY_MESSAGE
    ) return null
    return runCatching {
        val style = androidx.core.app.NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification) ?: return null
        if (style.isGroupConversation || !style.conversationTitle.isNullOrBlank()) return null
        val latest = style.messages.lastOrNull() ?: return null
        val sender = latest.person ?: return null
        if (style.messages.mapNotNull { it.person }.any { it.uri != sender.uri || it.key != sender.key || it.name?.toString() != sender.name?.toString() }) return null
        val uri = sender.uri
        val phone = uri?.takeIf { it.startsWith("tel:", true) }?.substring(4)
        val shortcut = notification.shortcutId?.takeIf { it.isNotBlank() }
        DirectMessage(Sender(phone, shortcut), sender.name?.toString().orEmpty().take(60),
            latest.text?.toString()?.replace('\n', ' ')?.take(100))
    }.getOrNull()
}

fun FavoritePerson.alert(active: List<StatusBarNotification>): FavoriteAlert? =
    active.mapNotNull { sbn ->
        val direct = sbn.directMessage()?.takeIf { it.sender.matches(this) } ?: return@mapNotNull null
        FavoriteAlert(sbn.key, sbn.postTime, direct.text.takeIf { preview },
            direct.sender.verifiedForReply(this) && sbn.notification.replyAction() != null)
    }.maxByOrNull { it.posted }

// Only the explicit Send button in an unlocked, foreground sheet calls this.
// Resolve the current action again. A cancelled, replaced or grouped notification
// must never route text to a different conversation.
internal fun FavoritePerson.reply(
    context: Context,
    active: List<StatusBarNotification>,
    reviewed: FavoriteAlert,
    text: String
): Boolean {
    if (text.isBlank() || context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked != false ||
        !reviewed.canReply || alert(active) != reviewed
    ) return false
    val notification = active.singleOrNull { it.key == reviewed.key && it.postTime == reviewed.posted }?.notification
        ?: return false
    val action = notification.replyAction() ?: return false
    val input = action.remoteInputs.single { it.allowFreeFormInput }
    val intent = Intent()
    RemoteInput.addResultsToIntent(arrayOf(input), intent, Bundle().apply { putCharSequence(input.resultKey, text) })
    return runCatching { action.actionIntent.send(context, 0, intent) }.isSuccess
}

data class PersonAlert(val id: String, val label: String, val alert: FavoriteAlert)

fun favoriteAlerts(context: Context, notifications: kotlinx.coroutines.flow.StateFlow<List<StatusBarNotification>>) =
    kotlinx.coroutines.flow.combine(FavoriteStore.people(context), notifications) { people, active ->
        people.filter { it.alerts && !it.unavailable }.mapNotNull { person ->
            person.alert(active)?.let { PersonAlert(person.id, person.label, it) }
        }
    }.distinctUntilChanged()
