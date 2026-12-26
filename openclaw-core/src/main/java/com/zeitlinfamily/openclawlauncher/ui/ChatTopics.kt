package com.zeitlinfamily.openclawlauncher.ui

import com.zeitlinfamily.openclawlauncher.data.openclaw.MessageRole
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawMessage
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession
import com.zeitlinfamily.openclawlauncher.data.openclaw.isBackgroundSession
import com.zeitlinfamily.openclawlauncher.data.openclaw.isDashboardChat
import com.zeitlinfamily.openclawlauncher.data.openclaw.isToolPreview

private val internalId = Regex("""(?i)(?:\bagent:|\bresident-(?:owner|parent)-|\b[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\b)""")
private val recipient = Regex("""(?i)^(?:telegram|whatsapp|discord|signal|slack|sms|imessage):|^\+?[0-9 -]{7,}$""")
private val transport = Regex("""(?i)^telegram\s*[-·:]\s*(individual|group)$""")
private val generatedPrefix = Regex("""(?i)^(?:cron|automation|subagent|heartbeat):\s*""")
private val placeholders = setOf("new conversation", "new chat", "untitled", "main", "chat", "conversation")
private val spaces = Regex("""\s+""")
private val webAddress = Regex("""(?i)https?://\S+""")
private val introduction = Regex(
    """(?i)^(?:@\S+\s+)?(?:(?:can|could|would) you |please |help me |i (?:want|need) (?:to |you to )?|let's |now |show me |tell me about |give me |what (?:is|are) |the |a |an )+"""
)
private val filler = setOf("yes", "no", "ok", "okay", "thanks", "thank", "you", "please", "continue", "go", "ahead",
    "do", "it", "that", "this", "looks", "good", "great", "approved", "ship", "more", "keep", "going", "same", "again",
    "and", "for", "to", "a", "an", "in", "of", "on", "with", "the", "is", "i", "can", "we", "make", "better")

private fun OpenClawSession.clean(value: String): String? {
    val text = value.trim().replace(generatedPrefix, "").trim()
    if (text.isEmpty() || text == key || text == sessionId || text == agentId ||
        internalId.containsMatchIn(text) || recipient.containsMatchIn(text) || text.startsWith("{") || text.startsWith("[{") ||
        text.startsWith('`') || isToolPreview(text)
    ) return null
    return chatMarkdown(text.take(480)).text.replace(webAddress, "").replace(spaces, " ").trim().ifBlank { null }
}

internal val OpenClawSession.channelName: String?
    get() = when (transport.matchEntire(label.trim())?.groupValues?.get(1)?.lowercase()) {
        "individual" -> "Telegram direct"
        "group" -> "Telegram group"
        else -> null
    }

internal fun OpenClawSession.visibleLabel(): String? =
    clean(label)?.takeUnless { channelName != null || it.lowercase() in placeholders }

private fun String.shortTitle(): String {
    if (length <= 56) return this
    val end = lastIndexOf(' ', 56).takeIf { it >= 26 } ?: 56
    return take(end).trimEnd() + "…"
}

private fun String.topicTerms(): Set<String> =
    lowercase().split(spaces).map { it.trim('.', ',', '?', '!') }.filter { it.length >= 2 && it !in filler }.toSet()

// Offline demos and older gateways without native titles get a fallback. Only look at
// user turns, so acknowledgements, model responses and tools cannot rename chats.
private fun OpenClawSession.promptTitle(messages: List<OpenClawMessage>): String? {
    var title: String? = null
    var terms = emptySet<String>()
    for (message in messages) {
        if (message.role != MessageRole.USER) continue
        val first = message.text.trim().lineSequence().first().substringBefore(". ").substringBefore("? ")
        if (first.startsWith('/') || first.startsWith('[') || first.startsWith('<')) continue
        val subject = clean(first)?.replace(introduction, "")?.trim(' ', '.', '?', '!', ':', ',') ?: continue
        val candidate = subject.topicTerms()
        if (candidate.size < 2) continue
        if (terms.isEmpty()) {
            if (title == null) title = subject.replaceFirstChar { it.uppercase() }
            terms = candidate + title.topicTerms()
        } else if (candidate.none(terms::contains)) {
            title = subject.replaceFirstChar { it.uppercase() }
            terms = candidate
        }
    }
    return title
}

// Enrich only the display copy. Never patch labels or use a title for session routing.
internal fun OpenClawSession.forDisplay(messages: List<OpenClawMessage>): OpenClawSession {
    val last = messages.lastOrNull { it.role == MessageRole.ASSISTANT || it.role == MessageRole.USER }
    val current = last?.takeIf { it.timestampMs >= updatedAtMs }?.let { clean(it.text) }
    val summary = current ?: clean(preview) ?: last?.let { clean(it.text) }
    val shared = if (isDashboardChat) {
        label.ifBlank { topic }.takeIf { it.isNotBlank() }
    } else {
        visibleLabel() ?: clean(topic)?.takeUnless { it.lowercase() in placeholders }
    }
    val title = shared ?: (if (isBackgroundSession) null else promptTitle(messages))
        ?: summary?.takeIf { it.topicTerms().size >= 2 }
    return copy(
        topic = title?.shortTitle().orEmpty(),
        preview = summary?.takeUnless { it == title }.orEmpty(),
        updatedAtMs = if (last?.id?.startsWith("demo-") == true) updatedAtMs else maxOf(updatedAtMs, last?.timestampMs ?: 0L)
    )
}
