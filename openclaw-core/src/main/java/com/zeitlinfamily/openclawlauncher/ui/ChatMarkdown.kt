package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

private val listMarker = Regex("""^(\s*)[-*+]\s+""")
private val heading = Regex("""^#{1,6}\s+""")
private val strong = SpanStyle(fontWeight = FontWeight.Bold)
private val emphasis = SpanStyle(fontStyle = FontStyle.Italic)
private val code = SpanStyle(fontFamily = FontFamily.Monospace)

// Render text only. No WebView, remote resources or automatic URL handling.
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

private fun AnnotatedString.Builder.inlineText(line: String) {
    var i = 0
    var plain = 0
    while (i < line.length) {
        val marker = when {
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
        withStyle(style) { append(line.substring(start, end)) }
        i = end + marker.length
        plain = i
    }
    if (plain < line.length) append(line.substring(plain))
}
