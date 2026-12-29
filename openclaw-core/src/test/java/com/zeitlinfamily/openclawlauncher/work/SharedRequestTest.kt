package com.zeitlinfamily.openclawlauncher.work

import com.zeitlinfamily.openclawlauncher.ui.sharedDraft
import org.junit.Assert.*
import org.junit.Test

class SharedRequestTest {
    @Test fun onlyBoundedPlainInputGetsAReviewDraft() {
        assertNull(sharedDraft("text/html", "<script>"))
        assertNull(sharedDraft("text/plain", " ".repeat(50)))
        assertNull(sharedDraft("text/plain", "a".repeat(16385)))
        for (input in listOf("@group hello", "/ha close garage", "https://example.com")) {
            val draft = requireNotNull(sharedDraft("text/plain", input))
            assertFalse(draft.startsWith(input))
            assertTrue(draft.endsWith(input))
        }
    }
}
