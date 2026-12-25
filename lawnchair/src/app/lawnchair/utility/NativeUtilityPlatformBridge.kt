package app.lawnchair.utility

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.service.notification.StatusBarNotification

data class UtilityShortcutEntry(
    val utility: NativeUtilityApp,
    val shortcutId: String,
    val label: String,
    val userHandle: UserHandle,
    val shortcutInfo: ShortcutInfo? = null,
)

/**
 * Local-only Android platform bridge for [NativeUtilityRegistry].
 *
 * Uses only supported Android APIs:
 * - [LauncherApps.getActivityList] / [PackageManager.getLaunchIntentForPackage]
 * - [LauncherApps.getShortcuts] / [LauncherApps.startShortcut] (published app shortcuts)
 * - [StatusBarNotification.getNotification.contentIntent] to open the originating app
 *
 * Never reads vault contents, never stores TOTP seeds, never invokes automated MFA actions,
 * and never transmits notification content outside the local launcher process.
 */
object NativeUtilityPlatformBridge {

    fun getInstalledUtilityPackages(
        context: Context,
        utilities: List<NativeUtilityApp> = NativeUtilityRegistry.defaultUtilities,
    ): Set<String> {
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
        val userManager = context.getSystemService(Context.USER_SERVICE) as? UserManager
        val profiles = runCatching { userManager?.userProfiles }.getOrNull().orEmpty()
            .ifEmpty { listOf(Process.myUserHandle()) }
        val pm = context.packageManager

        val installed = LinkedHashSet<String>()
        for (utility in utilities) {
            val foundViaLauncherApps = launcherApps != null && profiles.any { user ->
                runCatching { launcherApps.getActivityList(utility.packageName, user).isNotEmpty() }
                    .getOrDefault(false)
            }
            if (foundViaLauncherApps || pm.getLaunchIntentForPackage(utility.packageName) != null) {
                installed.add(utility.packageName)
            }
        }
        return installed
    }

    fun queryPublishedShortcuts(
        context: Context,
        utility: NativeUtilityApp,
        maxCount: Int = 3,
    ): List<UtilityShortcutEntry> {
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
            ?: return emptyList()
        if (!runCatching { launcherApps.hasShortcutHostPermission() }.getOrDefault(false)) {
            return emptyList()
        }
        val userManager = context.getSystemService(Context.USER_SERVICE) as? UserManager
        val profiles = runCatching { userManager?.userProfiles }.getOrNull().orEmpty()
            .ifEmpty { listOf(Process.myUserHandle()) }

        val query = LauncherApps.ShortcutQuery().apply {
            setPackage(utility.packageName)
            setQueryFlags(
                LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST,
            )
        }

        val results = mutableListOf<UtilityShortcutEntry>()
        for (user in profiles) {
            val shortcuts = runCatching { launcherApps.getShortcuts(query, user) }.getOrNull().orEmpty()
            shortcuts
                .filter { it.isEnabled }
                .sortedWith(compareByDescending<ShortcutInfo> { it.isDynamic }.thenBy { it.rank })
                .forEach { info ->
                    if (results.size >= maxCount) return@forEach
                    val label = (info.shortLabel ?: info.longLabel)?.toString()?.trim().orEmpty()
                    if (label.isNotEmpty() && results.none { it.shortcutId == info.id && it.userHandle == user }) {
                        results.add(
                            UtilityShortcutEntry(
                                utility = utility,
                                shortcutId = info.id,
                                label = label,
                                userHandle = user,
                                shortcutInfo = info,
                            ),
                        )
                    }
                }
        }
        return results
    }

    fun launchUtilityApp(
        context: Context,
        packageName: String,
        userHandle: UserHandle? = null,
    ): Boolean {
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
        if (launcherApps != null) {
            val candidateUsers = if (userHandle != null) {
                listOf(userHandle)
            } else {
                val userManager = context.getSystemService(Context.USER_SERVICE) as? UserManager
                buildList {
                    add(Process.myUserHandle())
                    userManager?.userProfiles?.forEach { profile ->
                        if (profile !in this) add(profile)
                    }
                }
            }
            for (candidate in candidateUsers) {
                val activity = runCatching {
                    launcherApps.getActivityList(packageName, candidate).firstOrNull()
                }.getOrNull()
                if (activity != null) {
                    val started = runCatching {
                        launcherApps.startMainActivity(activity.componentName, candidate, null, null)
                        true
                    }.getOrDefault(false)
                    if (started) return true
                }
            }
        }
        val fallback = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(fallback)
            true
        }.getOrDefault(false)
    }

    fun launchPublishedShortcut(
        context: Context,
        packageName: String,
        shortcutId: String,
        userHandle: UserHandle? = null,
    ): Boolean {
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
        val targetUser = userHandle ?: Process.myUserHandle()
        if (launcherApps != null && runCatching { launcherApps.hasShortcutHostPermission() }.getOrDefault(false)) {
            val started = runCatching {
                launcherApps.startShortcut(packageName, shortcutId, null, null, targetUser)
                true
            }.getOrDefault(false)
            if (started) return true
        }
        return launchUtilityApp(context, packageName, targetUser)
    }

    /**
     * Opens the originating application for an active notification via its [PendingIntent]
     * (`contentIntent`), falling back to launching the originating app directly.
     * Never triggers notification action buttons or automated approvals.
     */
    fun openOriginatingNotificationApp(
        context: Context,
        sbn: StatusBarNotification,
    ): Boolean {
        val contentIntent = sbn.notification?.contentIntent
        if (contentIntent != null) {
            val sent = runCatching {
                sendPendingIntentSafely(contentIntent)
                true
            }.getOrDefault(false)
            if (sent) return true
        }
        return launchUtilityApp(context, sbn.packageName, sbn.user)
    }

    fun resolveAppIcon(context: Context, packageName: String): Icon? {
        runCatching {
            val appInfo = context.packageManager.getApplicationInfo(packageName, 0)
            if (appInfo.icon != 0) return Icon.createWithResource(packageName, appInfo.icon)
        }
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps ?: return null
        val userManager = context.getSystemService(Context.USER_SERVICE) as? UserManager ?: return null
        for (profile in userManager.userProfiles) {
            val icon = runCatching {
                val appInfo = launcherApps.getApplicationInfo(packageName, 0, profile)
                if (appInfo.icon != 0) Icon.createWithResource(packageName, appInfo.icon) else null
            }.getOrNull()
            if (icon != null) return icon
        }
        return null
    }

    private fun sendPendingIntentSafely(pendingIntent: PendingIntent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val opts = ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED,
                )
            pendingIntent.send(opts.toBundle())
        } else {
            pendingIntent.send()
        }
    }
}
