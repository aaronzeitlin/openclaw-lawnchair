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
        assertEquals("Recent:\n•  2026-12-24 — Updates\n•  2026-12-23 — Notes\nWhat did you do?", body.text)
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

    @Test fun standaloneAddressesKeepBalancedParenthesesAndEncodedQueries() {
        val docs = "https://example.org/help_(mobile)?job=42&run=cron%3Aabc#usage"
        val search = "HTTP://example.org/find?q=one+two"
        val body = chatMarkdown("See ($docs). Also <$search>, then '$docs'.")
        assertEquals("See ($docs). Also $search, then '$docs'.", body.text)
        val links = body.getLinkAnnotations(0, body.length)
        assertEquals(listOf(docs, search, docs), links.map { (it.item as LinkAnnotation.Url).url })
        for (link in links) assertEquals((link.item as LinkAnnotation.Url).url, body.text.substring(link.start, link.end))
    }

    @Test fun automaticLinksIgnoreUnsafeDestinationsAndCode() {
        val url = "https://example.org"
        for (literal in listOf(
            "https://user@example.org", "https://example.org/(partial", "http://", "mailto:test@example.org", "file:///tmp/example",
            "intent://example.org", "ftp://example.org", "word$url", "<$url", "![img](<$url>)",
            "[incomplete](<$url>", "[incomplete]($url", "`$url`", "```\n$url\n```"
        )) {
            val body = chatMarkdown(literal)
            assertTrue(literal, body.getLinkAnnotations(0, body.length).isEmpty())
        }
    }

    @Test fun bareLinksWaitForTheStreamToFinish() {
        val url = "https://example.org/getting-started"
        val partial = chatMarkdown("**See $url**", autoLink = false)
        assertTrue(partial.getLinkAnnotations(0, partial.length).isEmpty())
        val complete = chatMarkdown("**See $url**")
        assertEquals(url, (complete.getLinkAnnotations(0, complete.length).single().item as LinkAnnotation.Url).url)
        assertEquals("See $url", complete.text)
    }

    @Test fun onlyBulletParagraphsIndentTheirWrappedLines() {
        val body = chatMarkdown("Daily brief\n- **Budget** overview\n- [Run](https://example.org)\n\nDone.")
        assertEquals("Daily brief\n•  Budget overview\n•  Run\nDone.", body.text)
        assertEquals(listOf("•  Budget overview\n•  Run\n"), body.paragraphStyles.map { body.text.substring(it.start, it.end) })
        assertTrue(body.paragraphStyles.all { it.item.textIndent != null })
    }

    @Test fun listSpacingStaysCompactWithoutCollapsingProseOrCode() {
        val tight = chatMarkdown("Intro\n- One\n- Two\nNext")
        val loose = chatMarkdown("Intro\n\n- One\n\n- Two\n\nNext")
        assertEquals("Intro\n•  One\n•  Two\nNext", tight.text)
        assertEquals(tight, loose)
        val prose = chatMarkdown("Start\n\nEnd\n```\n- raw\n\n- code\n```")
        assertEquals("Start\n\nEnd\n- raw\n\n- code", prose.text)
        assertTrue(prose.paragraphStyles.isEmpty())
    }

    @Test fun whitespaceInImageOrUnfinishedDestinationKeepsAddressesLiteral() {
        for (url in listOf("https://example.org", "<https://example.org>")) {
            for (line in listOf("![image]( $url )", "[unfinished]( $url", "[unfinished](\t$url")) {
                val body = chatMarkdown(line)
                assertTrue(line, body.getLinkAnnotations(0, body.length).isEmpty())
            }
        }
    }

    @Test fun codeInsideEmphasisStaysLiteralWhileNearbyAddressesWork() {
        val url = "https://example.org"
        val body = chatMarkdown("**Run `curl $url`** or ($url)")
        assertEquals("Run curl $url or ($url)", body.text)
        assertEquals(body.text.lastIndexOf(url), body.getLinkAnnotations(0, body.length).single().start)
    }
}
