package com.zeitlinfamily.openclawlauncher.data.openclaw

import okhttp3.FormBody
import org.junit.Assert.*
import org.junit.Test

class HouseholdReviewsTest {
    private val id = "aaaaaaaa-aaaa-4aaa-8aaa-bbbbbbbbbbbb"
    private val ticket = "a".repeat(24)
    private val expires = System.currentTimeMillis() + 180_000
    private val card = """{"id":"$id","title":"Send Gmail draft","summary":"To: reader@example.test","verb":"Send email","expires":$expires,"ticket":"$ticket","quick":true}"""
    private val client = requireNotNull(HouseholdReviews.connect("wss://claw.example", OpenClawAuthMode.OIDC_BEARER, "fixture"))

    private fun parse(s: String) = HouseholdReviews.parse("""{"cards":[$s]}""", System.currentTimeMillis())

    @Test fun privateSessionAndExactOriginOnly() {
        for (url in listOf("ws://claw.example", "http://claw.example", "https://user@claw.example",
            "wss://claw.example/path", "wss://claw.example?next=elsewhere")) {
            assertNull(HouseholdReviews.connect(url, OpenClawAuthMode.COOKIE, "fixture"))
        }
        for (mode in listOf(OpenClawAuthMode.TOKEN, OpenClawAuthMode.PASSWORD, OpenClawAuthMode.NONE)) {
            assertNull(HouseholdReviews.connect("https://claw.example", mode, "fixture"))
        }
        val request = client.decision(parse(card).single(), true)
        assertEquals("https://claw.example/api/household-reviews", request.url.toString())
        assertEquals("Bearer fixture", request.header("Authorization"))
        assertEquals("https://claw.example", request.header("Origin"))
        assertEquals("android", request.header("X-Household-Review"))
        val data = request.body as FormBody
        assertEquals(2, data.size)
        assertEquals(ticket, data.value(0))
        assertEquals("approve", data.value(1))
    }

    @Test fun detailedDecisionsRequireBrowserWithoutCredentialsOrTicket() {
        val item = parse(card.replace("true", "false")).single()
        assertThrows(IllegalArgumentException::class.java) { client.decision(item, true) }
        assertEquals("deny", (client.decision(item, false).body as FormBody).value(1))
        assertEquals("https://claw.example/api/household-reviews?id=$id", client.browserUrl(item))
    }

    @Test fun rejectsStaleTruncatedAndAmbiguousProposals() {
        assertTrue(parse(card.replace("$expires", "1")).isEmpty())
        assertTrue(parse(card.replace(id, id + "&file=1")).isEmpty())
        assertTrue(parse(card.replace("To:", "x".repeat(650))).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { parse("$card,$card") }
        assertThrows(IllegalArgumentException::class.java) { parse(card.replace("true", "true,\"url\":\"https://other.example\"")) }
    }
}
