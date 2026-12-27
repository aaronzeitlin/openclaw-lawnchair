package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.em
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors
import java.net.URI

private val listMarker = Regex("""^(\s*)[-*+]\s+""")
private val heading = Regex("""^#{1,6}\s+""")
private val strong = SpanStyle(fontWeight = FontWeight.Bold)
private val emphasis = SpanStyle(fontStyle = FontStyle.Italic)
private val code = SpanStyle(fontFamily = FontFamily.Monospace)

private val linkStyle = TextLinkStyles(
    style = SpanStyle(color = LauncherColors.OpenClawCyan, textDecoration = TextDecoration.Underline)
)
private val linkStart = Regex("""\[([^\[\]]+)]\(""")

private data class WebLink(val label: String, val url: String, val end: Int)

// Preserve signed/encoded queries verbatim. Never launch an arbitrary Android intent
// from a message or fetch anything while rendering a link.
private fun isWebAddress(url: String): Boolean {
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    return (uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) &&
        !uri.host.isNullOrBlank() && uri.rawUserInfo == null
}

private fun webLinkAt(line: String, start: Int): WebLink? {
    val prefix = linkStart.matchAt(line, start) ?: return null
    val label = prefix.groupValues[1].trim()
    if (label.isEmpty() || line.getOrNull(start - 1) in listOf('!', '\\')) return null
    val from = prefix.range.last + 1
    var depth = 1
    for (i in from until line.length) {
        when (line[i]) {
            '(' -> depth++
            ')' -> if (--depth == 0) {
                val url = line.substring(from, i).removeSurrounding("<", ">")
                if (!isWebAddress(url)) return null
                return WebLink(label, url, i + 1)
            }
            else -> if (line[i].isWhitespace()) return null
        }
    }
    return null
}

// An address may contain balanced parentheses. Stop before an enclosing
// sentence's punctuation, but preserve the exact destination inside <...>.
private fun addressAt(line: String, start: Int): WebLink? {
    val wrapped = line[start] == '<'
    val from = if (wrapped) start + 1 else start
    if (!line.startsWith("https://", from, ignoreCase = true) &&
        !line.startsWith("http://", from, ignoreCase = true)
    ) return null
    val previous = line.getOrNull(start - 1)
    if (previous != null && !previous.isWhitespace() && previous !in "(\"'“‘") return null
    // Incomplete Markdown and images must never gain a nested active target.
    var prefix = start
    while (prefix > 0 && line[prefix - 1].isWhitespace()) prefix--
    if (line.startsWith("](", prefix - 2)) return null

    var end = from
    var depth = 0
    while (end < line.length) {
        val ch = line[end]
        if (ch.isWhitespace() || ch in "<>\"`“”‘’") break
        if (!wrapped) {
            if (ch == '(') depth++
            if (ch == ')') {
                if (depth == 0) break
                depth--
            }
            if (ch == '\'' && previous == '\'') break
        }
        end++
    }
    if (wrapped) {
        if (line.getOrNull(end) != '>') return null
    } else {
        if (depth != 0) return null
        while (end > from && line[end - 1] in ".,;:!?") end--
    }
    val url = line.substring(from, end)
    if (!isWebAddress(url)) return null
    return WebLink(url, url, if (wrapped) end + 1 else end)
}

internal fun chatMarkdown(source: String, autoLink: Boolean = true): AnnotatedString = buildAnnotatedString {
    var first = true
    var blankLine = false
    var listStart = -1
    fun finishList() {
        if (listStart >= 0 && length > listStart) {
            addStyle(ParagraphStyle(textIndent = TextIndent(restLine = 1.em)), listStart, length)
            listStart = -1
        }
    }
    for (block in chatBlocks(source)) {
        if (block is ChatBlock.Code) {
            finishList()
            if (!first) append('\n')
            withStyle(code) { append(block.text) }
            first = false
            blankLine = false
            continue
        }
        for (line in (block as ChatBlock.Prose).text.lineSequence()) {
            val bullet = listMarker.find(line)
            // Compose adds a break at both edges of a paragraph style. Keep the
            // text newline for copying, but let the style supply the blank line
            // around a list. Loose and tight bullets share one compact block.
            if (listStart >= 0 && line.isBlank()) continue
            if (!first && !(blankLine && bullet != null)) append('\n')
            if (bullet == null) finishList()
            blankLine = line.isEmpty()
            first = false
            when {
                heading.containsMatchIn(line) -> withStyle(strong) { inlineText(line.replaceFirst(heading, ""), autoLink = autoLink) }
                else -> {
                    if (bullet != null) {
                        if (listStart < 0) listStart = length
                        append(bullet.groupValues[1] + "•  ")
                    }
                    inlineText(if (bullet == null) line else line.substring(bullet.range.last + 1), autoLink = autoLink)
                }
            }
        }
    }
    finishList()
}

private fun AnnotatedString.Builder.inlineText(
    line: String,
    links: Boolean = true,
    styles: Boolean = true,
    autoLink: Boolean = true
) {
    var i = 0
    var plain = 0
    while (i < line.length) {
        if (links) {
            val link = when (line[i]) {
                '[' -> webLinkAt(line, i)
                '<', 'h', 'H' -> if (autoLink) addressAt(line, i) else null
                else -> null
            }
            if (link != null) {
                if (i > plain) append(line.substring(plain, i))
                withLink(LinkAnnotation.Url(link.url, linkStyle)) {
                    if (line[i] == '[') inlineText(link.label, links = false) else append(link.label)
                }
                i = link.end
                plain = i
                continue
            }
        }
        val marker = when {
            line[i] == '`' -> "`"
            !styles -> { i++; continue }
            line.startsWith("**", i) -> "**"
            line[i] == '*' -> "*"
            else -> { i++; continue }
        }
        val start = i + marker.length
        val end = line.indexOf(marker, start)
        if (end <= start || line[start].isWhitespace() || line[end - 1].isWhitespace()) {
            i = start
            continue
        }
        if (i > plain) append(line.substring(plain, i))
        val style = when (marker) {
            "`" -> code
            "**" -> strong
            else -> emphasis
        }
        withStyle(style) {
            val content = line.substring(start, end)
            if (style == code || !links) append(content) else inlineText(content, styles = false, autoLink = autoLink)
        }
        i = end + marker.length
        plain = i
    }
    if (plain < line.length) append(line.substring(plain))
}

/** Preserve the exact message the user typed, even if it contains Markdown syntax. */
internal fun sentMessage(text: String): AnnotatedString = buildAnnotatedString {
    append(text)
    val fence = CodeFence()
    var ticks = 0
    for (match in Regex("""[^\r\n]+""").findAll(text)) {
        val line = match.value
        if (fence.consume(line) || fence.inside) {
            ticks = 0
            continue
        }
        var i = 0
        while (i < line.length) {
            if (line[i] == '`') {
                val start = i
                while (line.getOrNull(i) == '`') i++
                if (ticks == 0) ticks = i - start else if (ticks == i - start) ticks = 0
                continue
            }
            if (ticks == 0 && line[i] in "<hH") {
                val link = addressAt(line, i)
                if (link != null) {
                    val start = match.range.first + i + if (line[i] == '<') 1 else 0
                    addLink(LinkAnnotation.Url(link.url, linkStyle), start, start + link.url.length)
                    i = link.end
                    continue
                }
            }
            i++
        }
    }
}
