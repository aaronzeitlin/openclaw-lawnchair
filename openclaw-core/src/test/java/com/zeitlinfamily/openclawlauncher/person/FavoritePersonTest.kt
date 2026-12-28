package com.zeitlinfamily.openclawlauncher.person

import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeAssistantClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class FavoritePersonTest {
    private val gabby = FavoritePerson("+12025550147", alerts = true, conversation = "direct")

    @Test fun normalizedNumbersMatchAcrossDisplayFormats() {
        for (raw in listOf("1 (202) 555-0147", "+1 202 555 0147", "202.555.0147")) {
            assertTrue(Sender(raw, null).matches(gabby))
        }
        assertEquals("+442012345678", phoneNumber("+44 20 1234 5678"))
    }

    @Test fun incompleteAndCompoundDestinationsAreRejected() {
        for (raw in listOf("5550147", "2025550147,123", "2025550147;2025550148", "2025550147?body=x",
            "*123#", "2025550147\n", "++12025550147", "", "tel:2025550147", "+02025550147")) {
            assertNull(raw, phoneNumber(raw))
        }
    }

    @Test fun neverGuessBySuffixNameOrConflictingLink() {
        for (raw in listOf("5550147", "+442025550147", "Gabby", "", "+12025550148")) {
            assertFalse(Sender(raw, "direct").matches(gabby))
        }
        assertFalse(Sender(null, "other").matches(gabby))
        assertFalse(Sender(null, null).matches(gabby.copy(conversation = null)))
        assertTrue(Sender(null, "direct").matches(gabby))
    }

    @Test fun aLinkedConversationAloneNeverAuthorizesSending() {
        assertFalse(Sender(null, "direct").verifiedForReply(gabby))
        assertFalse(Sender("+12025550148", "direct").verifiedForReply(gabby))
        assertFalse(Sender(gabby.number, "direct").verifiedForReply(gabby.copy(alerts = false)))
        assertTrue(Sender("2025550147", null).verifiedForReply(gabby))
    }

    @Test fun alertsRequireExplicitOptIn() {
        assertFalse(Sender(gabby.number, "direct").matches(gabby.copy(alerts = false)))
        assertFalse(Sender(null, "direct").matches(gabby.copy(alerts = false)))
        assertFalse(FavoritePerson(gabby.number).preview)
    }

    @Test fun onlySharedCalendarEntitiesCanSupplyAnEvent() {
        fun event(id: String) = HomeAssistantClient.parseEntity(Json.parseToJsonElement(
            """{"entity_id":"$id","state":"on","attributes":{"message":"Dinner"}}"""
        ).jsonObject)?.familyEvent
        assertEquals("Dinner", event("calendar.family"))
        assertEquals("Dinner", event("calendar.household"))
        assertNull(event("calendar.personal"))
        assertNull(event("sensor.family"))
    }
}
