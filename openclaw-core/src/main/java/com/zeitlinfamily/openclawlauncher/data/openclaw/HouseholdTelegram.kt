package com.zeitlinfamily.openclawlauncher.data.openclaw

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

private const val HOUSEHOLD_PREFIX = "agent:household-group:telegram:group:"
internal const val GHOST_POST = "From Ghost Launcher\n"

internal val String?.isHouseholdTelegram: Boolean
    get() = this?.startsWith(HOUSEHOLD_PREFIX) == true

// A title, an @mention or an agent alone never authorizes a post. Require the channel's
// original group, active delivery route and transcript to agree. No topic or DM fallback.
internal fun JsonObject.householdDestination(): String? {
    val key = string("key") ?: return null
    if (!key.isHouseholdTelegram || string("agentId") != "household-group" ||
        string("sessionId").isNullOrBlank() || string("chatType") != "group" ||
        string("channel") != "telegram" || string("archived") == "true"
    ) return null
    val id = key.removePrefix(HOUSEHOLD_PREFIX)
    if (!id.matches(Regex("-[1-9][0-9]{0,15}"))) return null
    val origin = this["origin"] as? JsonObject ?: return null
    val route = this["deliveryContext"] as? JsonObject ?: return null
    if (origin.string("provider") != "telegram" || origin.string("chatType") != "group" ||
        origin.string("from")?.let { it != "telegram:group:$id" } == true ||
        route.string("channel") != "telegram" || listOf(origin, route).any {
            it.string("accountId") != "group" || it.string("to") != "telegram:$id" ||
                it["threadId"]?.let { value -> value != JsonNull } == true
        }
    ) return null
    return id
}

internal fun List<OpenClawSession>.verifiedGroup(key: String?, sessionId: String?): OpenClawSession? =
    singleOrNull { it.key.isHouseholdTelegram }?.takeIf {
        it.key == key && it.sessionId == sessionId && !sessionId.isNullOrBlank() &&
            it.agentId == "household-group" && it.telegramGroupId != null
    }

internal data class GroupConfirmation(
    val key: String,
    val sessionId: String,
    val feedId: Long,
    val text: String,
    val postId: String = java.util.UUID.randomUUID().toString()
)

internal const val GROUP_TEXT_HINT = "Use a plain group message up to 4,000 characters."

internal fun String.isGroupText() = length in 1..4000 && !startsWith('/') && !startsWith('@')

internal class GroupAlreadyPosted : IllegalStateException(
    "Posted to Telegram. Rosie’s reply couldn’t be confirmed. Check the group before retrying."
)
