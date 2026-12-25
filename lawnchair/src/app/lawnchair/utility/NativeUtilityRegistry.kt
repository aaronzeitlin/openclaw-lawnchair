package app.lawnchair.utility

enum class UtilityCategory {
    AUTHENTICATION,
    SECURITY,
    DEVELOPER,
    SYSTEM,
}

/**
 * Declarative descriptor for a native Android utility app integrated into Lawnchair
 * via supported Android APIs (published app shortcuts, standard launch intents, and
 * local-only NotificationListener status cards).
 */
data class NativeUtilityApp(
    val id: String,
    val packageName: String,
    val displayName: String,
    val quickAccessLabel: String,
    val category: UtilityCategory,
    val searchKeywords: Set<String>,
    val surfaceNotificationsInSmartspace: Boolean = false,
    val notificationCardTitle: String = "",
    val notificationCardSubtitle: String = "",
    val smartspaceScore: Float = 15f,
)

/**
 * Pure Kotlin registry and deterministic matching engine for native utility apps.
 *
 * Intentionally decoupled from OpenClaw, Gateway, telemetry, and agent context:
 * all matching and notification filtering happens strictly locally inside Lawnchair.
 */
object NativeUtilityRegistry {

    val BITWARDEN = NativeUtilityApp(
        id = "bitwarden",
        packageName = "com.x8bit.bitwarden",
        displayName = "Bitwarden",
        quickAccessLabel = "Bitwarden",
        category = UtilityCategory.AUTHENTICATION,
        searchKeywords = setOf(
            "bitwarden",
            "bw",
            "vault",
            "password",
            "passwords",
            "pass",
            "passkey",
            "login",
            "2fa",
            "otp",
            "totp",
            "auth",
        ),
        surfaceNotificationsInSmartspace = true,
        notificationCardTitle = "Sign-in request · Bitwarden",
        notificationCardSubtitle = "Tap to open Bitwarden",
        smartspaceScore = 15f,
    )

    val MICROSOFT_AUTHENTICATOR = NativeUtilityApp(
        id = "ms_authenticator",
        packageName = "com.azure.authenticator",
        displayName = "Microsoft Authenticator",
        quickAccessLabel = "MS Auth",
        category = UtilityCategory.AUTHENTICATION,
        searchKeywords = setOf(
            "authenticator",
            "msauth",
            "ms auth",
            "microsoft",
            "otp",
            "totp",
            "2fa",
            "mfa",
            "code",
            "auth",
            "approve",
        ),
        surfaceNotificationsInSmartspace = true,
        notificationCardTitle = "Sign-in approval · Authenticator",
        notificationCardSubtitle = "Tap to open Microsoft Authenticator",
        smartspaceScore = 15.5f,
    )

    val TAILSCALE = NativeUtilityApp(
        id = "tailscale",
        packageName = "com.tailscale.ipn",
        displayName = "Tailscale",
        quickAccessLabel = "Tailscale",
        category = UtilityCategory.SYSTEM,
        searchKeywords = setOf(
            "tailscale",
            "vpn",
            "tailnet",
            "mesh",
            "exit node",
        ),
        surfaceNotificationsInSmartspace = false,
    )

    val TERMUX = NativeUtilityApp(
        id = "termux",
        packageName = "com.termux",
        displayName = "Termux",
        quickAccessLabel = "Termux",
        category = UtilityCategory.DEVELOPER,
        searchKeywords = setOf(
            "termux",
            "terminal",
            "shell",
            "ssh",
            "bash",
            "cli",
        ),
        surfaceNotificationsInSmartspace = false,
    )

    val HOME_ASSISTANT = NativeUtilityApp(
        id = "home_assistant",
        packageName = "io.homeassistant.companion.android",
        displayName = "Home Assistant",
        quickAccessLabel = "HA App",
        category = UtilityCategory.SYSTEM,
        searchKeywords = setOf(
            "home assistant",
            "hass",
            "companion",
            "smart home",
        ),
        surfaceNotificationsInSmartspace = false,
    )

    val defaultUtilities: List<NativeUtilityApp> = listOf(
        BITWARDEN,
        MICROSOFT_AUTHENTICATOR,
        TAILSCALE,
        TERMUX,
        HOME_ASSISTANT,
    )

    fun findByPackage(
        packageName: String,
        utilities: List<NativeUtilityApp> = defaultUtilities,
    ): NativeUtilityApp? = utilities.firstOrNull { it.packageName == packageName }

    /**
     * Matches installed utilities for a global search query based on display name or keywords.
     * Requires at least 2 characters so single-letter typing doesn't clutter app search.
     */
    fun matchUtilitiesForQuery(
        rawQuery: String,
        installedPackages: Set<String>,
        utilities: List<NativeUtilityApp> = defaultUtilities,
    ): List<NativeUtilityApp> {
        val q = rawQuery.trim().lowercase()
        if (q.length < 2) return emptyList()
        return utilities
            .asSequence()
            .filter { it.packageName in installedPackages }
            .mapNotNull { utility ->
                val score = scoreMatch(q, utility)
                if (score > 0) utility to score else null
            }
            .sortedByDescending { it.second }
            .map { it.first }
            .toList()
    }

    /**
     * Determines whether an active local notification should surface a privacy-safe
     * Smartspace card. Ongoing notifications and group summaries are excluded so only
     * actionable alerts (e.g., sign-in approval prompts) appear.
     */
    fun matchNotificationUtility(
        packageName: String,
        isOngoing: Boolean,
        isGroupSummary: Boolean,
        utilities: List<NativeUtilityApp> = defaultUtilities,
    ): NativeUtilityApp? {
        if (isOngoing || isGroupSummary) return null
        val utility = findByPackage(packageName, utilities) ?: return null
        return if (utility.surfaceNotificationsInSmartspace) utility else null
    }

    fun filterQuickAccessUtilities(
        installedPackages: Set<String>,
        disabledQuickAccessIds: Set<String> = emptySet(),
        utilities: List<NativeUtilityApp> = defaultUtilities,
    ): List<NativeUtilityApp> = utilities.filter {
        it.packageName in installedPackages && it.id !in disabledQuickAccessIds
    }

    private fun scoreMatch(query: String, utility: NativeUtilityApp): Int {
        val nameLower = utility.displayName.lowercase()
        if (nameLower == query) return 100
        if (utility.searchKeywords.any { it == query }) return 95
        if (nameLower.startsWith(query)) return 85
        if (utility.searchKeywords.any { it.startsWith(query) }) return 80
        if (nameLower.contains(query)) return 60
        if (utility.searchKeywords.any { it.contains(query) }) return 50
        return 0
    }
}
