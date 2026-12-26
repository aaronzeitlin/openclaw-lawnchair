package com.zeitlinfamily.openclawlauncher.ui

/** The displayed block and its actions always refer to the same bytes. */
internal sealed interface ChatBlock {
    data class Prose(val text: String) : ChatBlock

    data class Code(val text: String, val language: String, val complete: Boolean) : ChatBlock {
        val canReview: Boolean
            get() = complete && text.isNotBlank() && text.length <= 4096 &&
                language in setOf("", "sh", "shell", "bash", "zsh", "console")
    }
}

private val openingFence = Regex("""^(`{3,}|~{3,})(.*)$""")

internal class CodeFence {
    private var marker = ""
    var language = ""
        private set

    val inside get() = marker.isNotEmpty()

    /** Consume a delimiter line and return true only for a transition. */
    fun consume(line: String): Boolean {
        val trimmed = line.trim()
        if (inside) {
            if (trimmed.length < marker.length || trimmed.any { it != marker.first() }) return false
            marker = ""
        } else {
            val opening = openingFence.matchEntire(trimmed) ?: return false
            if (trimmed.startsWith('`') && '`' in opening.groupValues[2]) return false
            marker = opening.groupValues[1]
            language = opening.groupValues[2].trim().lowercase()
        }
        return true
    }
}

internal fun chatBlocks(text: String): List<ChatBlock> = buildList {
    if ("```" !in text && "~~~" !in text) {
        add(ChatBlock.Prose(text))
        return@buildList
    }
    val lines = ArrayList<String>()
    val fence = CodeFence()
    fun flushProse() {
        val body = lines.joinToString("\n").trim('\n')
        if (body.isNotBlank()) add(ChatBlock.Prose(body))
        lines.clear()
    }
    for (line in text.lineSequence()) {
        when {
            !fence.consume(line) -> lines.add(line)
            fence.inside -> flushProse()
            else -> {
                if (lines.isNotEmpty()) add(ChatBlock.Code(lines.joinToString("\n"), fence.language, complete = true))
                lines.clear()
            }
        }
    }
    if (!fence.inside) flushProse()
    else if (lines.isNotEmpty()) add(ChatBlock.Code(lines.joinToString("\n"), fence.language, complete = false))
}
