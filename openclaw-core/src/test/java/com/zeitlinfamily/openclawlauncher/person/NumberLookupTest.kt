package com.zeitlinfamily.openclawlauncher.person

import org.junit.Assert.*
import org.junit.Test

class NumberLookupTest {
    private val target = "+12025550147"
    private fun candidate(raw: String?, normalized: String? = null, name: String? = "Gabrielle",
        id: Long? = 1L, lookup: String? = "primary") = exactMatch(target, raw, normalized, name, id, lookup)

    @Test fun uniqueAndSharedLinesKeepTheSelectedIdentity() {
        val first = candidate("(202)\u00a0555\u20110147", target)
        assertEquals(NumberMatch("Gabrielle", ContactLink(1, "primary", true)), first)
        assertEquals(first, candidate("202-555-0147"))
        assertEquals(2, setOf(first, candidate(target), candidate(target, name = "Alex", id = 2, lookup = "secondary")).size)
    }

    @Test fun rejectsPartialContradictoryAndInvalidMatches() {
        for (value in listOf(null, "", "5550147", "+14255550147", "+442025550147", "2025550147;1")) {
            assertNull(candidate(value))
        }
        assertNull(candidate(target, "+12025550148"))
        assertNull(exactMatch("5550147", target, target, "Someone", 1, "primary"))
    }

    @Test fun requiresANameAndConcreteLink() {
        assertNull(candidate(target, lookup = " "))
        assertNull(candidate(target, id = 0))
        assertNull(candidate(target, name = "\u200b"))
    }
}
