package com.zeitlinfamily.openclawlauncher.ui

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
}
