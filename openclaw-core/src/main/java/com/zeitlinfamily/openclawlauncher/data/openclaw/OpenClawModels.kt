package com.zeitlinfamily.openclawlauncher.data.openclaw

import kotlinx.serialization.Serializable

enum class OpenClawAuthMode(val label: String) {
    OIDC_BEARER("Pocket ID Passkey (OIDC)"),
    TOKEN("Gateway Token"),
    PASSWORD("Gateway Password"),
    COOKIE("Session Cookie (Pocket ID)"),
    NONE("No Auth (Trusted Proxy)")
}

enum class GatewayConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

data class GatewayConnectionState(
    val status: GatewayConnectionStatus = GatewayConnectionStatus.DISCONNECTED,
    val detail: String = "Not configured",
    val protocolVersion: Int? = null,
    val isDemoMode: Boolean = false,
    val requiresSignIn: Boolean = false,
    // Remains stable through a route probe. A replacement socket must start a new subscription.
    val feedId: Long? = null,
    val canPinReplyRoute: Boolean = false,
    val syncingSessions: Boolean = false
)

@Serializable
data class OpenClawAgent(
    val id: String,
    val displayName: String,
    val destination: String = "OpenClaw",
    val roleSummary: String = "",
    val shortHandle: String = id,
    val accentHex: Long = 0xFF38BDF8,
    val recommendedPrompts: List<String> = emptyList(),
    val isPrimary: Boolean = false,
    val portrait: String? = null,
    val emoji: String? = null,
    val email: String? = null
)

data class OpenClawSession(
    val key: String,
    val sessionId: String = "",
    val agentId: String,
    val label: String = "",
    val updatedAtMs: Long = 0L,
    val unread: Boolean = false,
    val pinned: Boolean = false,
    val topic: String = "",
    val preview: String = "",
    val hasWorktree: Boolean = false,
    val telegramGroupId: String? = null,
    val groupName: String? = null
)

enum class MessageRole {
    USER,
    ASSISTANT,
    TOOL,
    SYSTEM
}

data class OpenClawMessage(
    val id: String,
    val role: MessageRole,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val isStreaming: Boolean = false,
    val messageId: String? = null,
    val paper: PaperSnapshot? = null,
    val author: String? = null,
    val mine: Boolean = false,
    val automation: Boolean = false
)

enum class ExecApprovalDecision(val wireValue: String, val label: String) {
    ALLOW_ONCE("allow-once", "Allow once"),
    ALLOW_ALWAYS("allow-always", "Always allow"),
    DENY("deny", "Deny")
}

data class ExecApprovalRequest(
    val id: String,
    val kind: String = "exec",
    val command: String,
    val agentId: String = "",
    val nodeId: String = "",
    val cwd: String = "",
    val sessionKey: String = "",
    val expiresAtMs: Long = 0L,
    val allowedDecisions: List<ExecApprovalDecision> = listOf(
        ExecApprovalDecision.ALLOW_ONCE,
        ExecApprovalDecision.ALLOW_ALWAYS,
        ExecApprovalDecision.DENY
    ),
    val sessionId: String = ""
)

/**
 * Household resident metadata aligned with ~/Dev/lab/docs/OPENCLAW_ROSTER.md
 * and services/ghost-town/registry.json.
 */
object HouseholdRoster {
    val defaultAgents: List<OpenClawAgent> = listOf(
        OpenClawAgent(
            id = "owner",
            displayName = "Space Ghost",
            destination = "Aaron's House",
            roleSummary = "Personal organization, comms, planning & music",
            shortHandle = "ghost",
            accentHex = 0xFF38BDF8,
            recommendedPrompts = listOf(
                "What's on my plate today?",
                "Check my recent notes and priorities",
                "Help me plan the evening"
            ),
            isPrimary = true
        ),
        OpenClawAgent(
            id = "household-group",
            displayName = "Rosie",
            destination = "Town Square",
            roleSummary = "Household assistant: Home Assistant, meals, groceries & maintenance",
            shortHandle = "rosie",
            accentHex = 0xFF34D399,
            recommendedPrompts = listOf(
                "What's on the weekly dinner menu?",
                "Add milk and eggs to the grocery list",
                "Check exterior doors and house status"
            ),
            isPrimary = true
        ),
        OpenClawAgent(
            id = "resident-owner-forge",
            displayName = "Moltar",
            destination = "City Hall",
            roleSummary = "Lab engineering, daily health & recovery",
            shortHandle = "moltar",
            accentHex = 0xFFF59E0B,
            recommendedPrompts = listOf(
                "Summarize lab health today",
                "Check pending releases or alerts"
            ),
            isPrimary = true
        ),
        OpenClawAgent(
            id = "resident-owner-advisor",
            displayName = "Mr. Burns",
            destination = "Bank",
            roleSummary = "CFO, cash flow & budget reviews",
            shortHandle = "burns",
            accentHex = 0xFFA78BFA,
            recommendedPrompts = listOf(
                "How is this month's budget tracking?"
            )
        ),
        OpenClawAgent(
            id = "resident-owner-coach",
            displayName = "Huey Freeman",
            destination = "Career Center",
            roleSummary = "Career coaching, Scribe evidence & learning",
            shortHandle = "huey",
            accentHex = 0xFF60A5FA
        ),
        OpenClawAgent(
            id = "civic-sound",
            displayName = "Civic Sound",
            destination = "Newsroom",
            roleSummary = "Research, product, growth & local reporting",
            shortHandle = "civic",
            accentHex = 0xFF2DD4BF
        ),
        OpenClawAgent(
            id = "resident-owner-steward",
            displayName = "Hank Hill",
            destination = "Library",
            roleSummary = "Archivist, Paperless docs, warranties & renewals",
            shortHandle = "hank",
            accentHex = 0xFFFB923C
        ),
        OpenClawAgent(
            id = "resident-owner-scout",
            displayName = "Brak",
            destination = "Arena",
            roleSummary = "Outings, recreation & competitions",
            shortHandle = "brak",
            accentHex = 0xFFF472B6
        ),
        OpenClawAgent(
            id = "resident-owner-auditor",
            displayName = "Harvey Birdman",
            destination = "Inspector General",
            roleSummary = "Independent auditor of open claims",
            shortHandle = "harvey",
            accentHex = 0xFF94A3B8
        ),
        OpenClawAgent(
            id = "resident-owner-sterling",
            displayName = "Frylock",
            destination = "Stock Exchange",
            roleSummary = "Conservative paper strategy & Friday memo",
            shortHandle = "frylock",
            accentHex = 0xFFEF4444
        ),
        OpenClawAgent(
            id = "resident-owner-degen",
            displayName = "Master Shake",
            destination = "Stock Exchange",
            roleSummary = "Experimental trading & weekday diary",
            shortHandle = "shake",
            accentHex = 0xFFE879F9
        ),
        OpenClawAgent(
            id = "resident-owner-chaos",
            displayName = "Meatwad",
            destination = "Stock Exchange",
            roleSummary = "Seeded chaos paper portfolio",
            shortHandle = "meatwad",
            accentHex = 0xFFFBBF24
        ),
        OpenClawAgent(
            id = "parent",
            displayName = "Gab's Assistant",
            destination = "Gabby's House",
            roleSummary = "Personal organization & planning",
            shortHandle = "gab",
            accentHex = 0xFFC084FC
        ),
        OpenClawAgent(
            id = "hilltop-acres",
            displayName = "Hilltop Acres",
            destination = "Department Store",
            roleSummary = "Vintage resale, sourcing & inventory",
            shortHandle = "hilltop",
            accentHex = 0xFFF43F5E
        ),
        OpenClawAgent(
            id = "public-research",
            displayName = "Mr. Peabody",
            destination = "Library",
            roleSummary = "Public research with dated sources",
            shortHandle = "peabody",
            accentHex = 0xFF818CF8
        )
    )

    private val byId = defaultAgents.associateBy { it.id }

    fun enrich(
        id: String,
        gatewayName: String? = null,
        description: String? = null,
        recommendedPrompts: List<String> = emptyList()
    ): OpenClawAgent {
        val known = byId[id]
        return if (known != null) {
            known.copy(
                displayName = gatewayName?.takeIf { it.isNotBlank() } ?: known.displayName,
                roleSummary = description?.takeIf { it.isNotBlank() } ?: known.roleSummary,
                recommendedPrompts = recommendedPrompts.ifEmpty { known.recommendedPrompts }
            )
        } else {
            OpenClawAgent(
                id = id,
                displayName = gatewayName?.takeIf { it.isNotBlank() } ?: id,
                destination = "OpenClaw",
                roleSummary = description.orEmpty(),
                shortHandle = id.substringAfterLast('-'),
                recommendedPrompts = recommendedPrompts
            )
        }
    }

    fun matchByHandleOrId(query: String, agents: List<OpenClawAgent>): OpenClawAgent? {
        val clean = query.trim().removePrefix("@").lowercase()
        if (clean.isEmpty()) return null
        return agents.firstOrNull {
            it.id.equals(clean, ignoreCase = true) ||
                it.shortHandle.equals(clean, ignoreCase = true) ||
                it.displayName.lowercase().startsWith(clean)
        }
    }
}

internal fun kotlinx.serialization.json.JsonObject.contactEmail() = string("email")?.trim()?.takeIf {
    it.length <= 254 && it.matches(Regex("""[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}"""))
}
