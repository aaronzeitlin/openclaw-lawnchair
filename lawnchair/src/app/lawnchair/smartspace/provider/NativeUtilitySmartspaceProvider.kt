package app.lawnchair.smartspace.provider

import android.app.Notification
import android.content.Context
import android.graphics.drawable.Icon
import android.service.notification.StatusBarNotification
import android.view.View
import app.lawnchair.NotificationManager
import app.lawnchair.smartspace.model.SmartspaceAction
import app.lawnchair.smartspace.model.SmartspaceTarget
import app.lawnchair.utility.NativeUtilityPlatformBridge
import app.lawnchair.utility.NativeUtilityRegistry
import com.android.launcher3.R
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/**
 * Local-only Smartspace provider surfacing active notifications from registered
 * native utility apps (e.g., Bitwarden and Microsoft Authenticator sign-in prompts).
 *
 * Security invariants:
 * - Reads strictly from Lawnchair's local in-process [NotificationManager].
 * - Never logs, persists, or forwards notification content to OpenClaw, Gateway,
 *   telemetry, or agent context.
 * - Uses privacy-safe generic titles (never exposing OTP codes or prompt bodies).
 * - Tapping opens the originating application directly via [NativeUtilityPlatformBridge]
 *   (no automated MFA approvals).
 */
class NativeUtilitySmartspaceProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.native_utility_smartspace_provider,
        { enableSmartspaceUtilityAlerts },
    ) {

    override val internalTargets: Flow<List<SmartspaceTarget>> =
        NotificationManager.INSTANCE.get(context).notifications
            .map { active -> buildTargets(active) }
            .catch { emit(emptyList()) }

    private fun buildTargets(activeNotifications: List<StatusBarNotification>): List<SmartspaceTarget> {
        if (activeNotifications.isEmpty()) return emptyList()

        // Keep at most one card per utility app (most recent active actionable notification)
        val latestByUtilityId = LinkedHashMap<String, Pair<app.lawnchair.utility.NativeUtilityApp, StatusBarNotification>>()
        for (sbn in activeNotifications.sortedByDescending { it.postTime }) {
            val flags = sbn.notification?.flags ?: 0
            val isOngoing = sbn.isOngoing || (flags and Notification.FLAG_ONGOING_EVENT) != 0
            val isGroupSummary = (flags and Notification.FLAG_GROUP_SUMMARY) != 0
            val utility = NativeUtilityRegistry.matchNotificationUtility(
                packageName = sbn.packageName,
                isOngoing = isOngoing,
                isGroupSummary = isGroupSummary,
            ) ?: continue
            latestByUtilityId.putIfAbsent(utility.id, utility to sbn)
        }

        return latestByUtilityId.values.map { (utility, sbn) ->
            val icon = NativeUtilityPlatformBridge.resolveAppIcon(context, utility.packageName)
                ?: Icon.createWithResource(context, R.drawable.ic_warning)
            SmartspaceTarget(
                id = "native_utility_${utility.id}_${sbn.id}",
                headerAction = SmartspaceAction(
                    id = "native_utility_${utility.id}_open",
                    icon = icon,
                    title = utility.notificationCardTitle.ifBlank { utility.displayName },
                    subtitle = utility.notificationCardSubtitle.ifBlank { "Tap to open ${utility.displayName}" },
                    onClick = View.OnClickListener {
                        NativeUtilityPlatformBridge.openOriginatingNotificationApp(context, sbn)
                    },
                ),
                score = utility.smartspaceScore,
                featureType = SmartspaceTarget.FeatureType.FEATURE_TIPS,
            )
        }
    }
}
