package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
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
                val uri = runCatching { URI(url) }.getOrNull() ?: return null
                if (uri.scheme?.lowercase() !in setOf("https", "http") || uri.host.isNullOrBlank() || uri.rawUserInfo != null) return null
                return WebLink(label, url, i + 1)
            }
            else -> if (line[i].isWhitespace()) return null
        }
    }
    return null
}

internal fun chatMarkdown(source: String): AnnotatedString = buildAnnotatedString {
    var fenced = false
    var first = true
    for (line in source.lineSequence()) {
        if (line.trimStart().startsWith("```")) {
            fenced = !fenced
            continue
        }
        if (!first) append('\n')
        first = false
        when {
            fenced -> withStyle(code) { append(line) }
            heading.containsMatchIn(line) -> withStyle(strong) { inlineText(line.replaceFirst(heading, "")) }
            else -> {
                val bullet = listMarker.find(line)
                if (bullet != null) append(bullet.groupValues[1] + "•  ")
                inlineText(if (bullet == null) line else line.substring(bullet.range.last + 1))
            }
        }
    }
}

private fun AnnotatedString.Builder.inlineText(line: String, links: Boolean = true, styles: Boolean = true) {
    var i = 0
    var plain = 0
    while (i < line.length) {
        if (links && line[i] == '[') {
            val link = webLinkAt(line, i)
            if (link != null) {
                if (i > plain) append(line.substring(plain, i))
                withLink(LinkAnnotation.Url(link.url, linkStyle)) { inlineText(link.label, links = false) }
                i = link.end
                plain = i
                continue
            }
        }
        val marker = when {
            !styles -> { i++; continue }
            line[i] == '`' -> "`"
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
            if (style == code || !links) append(content) else inlineText(content, styles = false)
        }
        i = end + marker.length
        plain = i
    }
    if (plain < line.length) append(line.substring(plain))
}
