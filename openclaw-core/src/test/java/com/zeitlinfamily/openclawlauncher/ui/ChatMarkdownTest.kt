package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMarkdownTest {
    @Test fun datesAndEmphasisRenderWithoutMarkers() {
        val body = chatMarkdown("Recent:\n\n- **2026-12-24** — Updates\n- **2026-12-23** — Notes\n\nWhat did *you* do?")
        assertEquals("Recent:\n\n•  2026-12-24 — Updates\n•  2026-12-23 — Notes\n\nWhat did you do?", body.text)
        assertEquals(2, body.spanStyles.count { it.item.fontWeight == FontWeight.Bold })
        assertTrue(body.spanStyles.any { it.item.fontStyle == FontStyle.Italic && body.text.substring(it.start, it.end) == "you" })
    }

    @Test fun codeAndIncompleteStreamAreLiteral() {
        assertEquals("**hello**\n- **literal**", chatMarkdown("`**hello**`\n```sh\n- **literal**\n```").text)
        assertEquals("Partial **date", chatMarkdown("Partial **date").text)
        assertEquals("a * b * c", chatMarkdown("a * b * c").text)
    }

    @Test fun linksPreserveQueryAndNestedParenthesesWithoutShowingMarkup() {
        val settings = "https://example.org/settings/integrations"
        val run = "https://example.org/task_(daily)?job=abc&run=cron%3Aabc%3A123#result"
        val body = chatMarkdown("- See [Monarch connections]($settings).\n[**Inspect run**]($run)")
        assertEquals("•  See Monarch connections.\nInspect run", body.text)
        val links = body.getLinkAnnotations(0, body.length)
        assertEquals(listOf(settings, run), links.map { (it.item as LinkAnnotation.Url).url })
        assertEquals(listOf("Monarch connections", "Inspect run"), links.map { body.text.substring(it.start, it.end) })
        assertEquals(FontWeight.Bold, body.spanStyles.last().item.fontWeight)
    }

    @Test fun unsafeCodeImageAndUnfinishedLinksStayInert() {
        val url = "https://example.org"
        for (text in listOf("[bad](javascript:foo)", "[local](file:///tmp/test)", "[bad](https://host@other.com)",
            "[link]($url", "![image]($url)", "`[example]($url)`", "```\n[a]($url)\n```")) {
            val body = chatMarkdown(text)
            assertTrue(body.getLinkAnnotations(0, body.length).isEmpty())
        }
        assertEquals("[link]($url", chatMarkdown("[link]($url").text)
    }
}
