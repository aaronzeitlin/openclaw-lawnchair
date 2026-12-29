package com.zeitlinfamily.openclawlauncher.work

import com.zeitlinfamily.openclawlauncher.ui.matchesShareGrant
import com.zeitlinfamily.openclawlauncher.ui.sharedDraft
import org.junit.Assert.*
import org.junit.Test

class SharedRequestTest {
    @Test fun onlyTheSingleGrantInThisIntentCanBeRead() {
        val stream = "content://example/one"
        val other = "content://example/two"
        assertTrue(matchesShareGrant(stream, stream, null))
        assertTrue(matchesShareGrant(stream, null, listOf(stream)))
        assertFalse(matchesShareGrant(stream, null, null))
        assertFalse(matchesShareGrant(stream, null, listOf(other)))
        assertFalse(matchesShareGrant(stream, other, listOf(stream)))
        assertFalse(matchesShareGrant(stream, stream, listOf(other)))
        assertFalse(matchesShareGrant(stream, stream, listOf(stream, other)))
        assertFalse(matchesShareGrant(stream, null, listOf(null)))
    }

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
