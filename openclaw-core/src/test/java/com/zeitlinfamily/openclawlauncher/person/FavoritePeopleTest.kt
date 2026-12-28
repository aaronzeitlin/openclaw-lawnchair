package com.zeitlinfamily.openclawlauncher.person

import androidx.datastore.preferences.core.*
import org.junit.Assert.*
import org.junit.Test

class FavoritePeopleTest {
    private val row = newFavoriteId()
    private val alex = FavoritePerson("+12025550148", true, false, "alex", id = row, name = "Alex",
        contact = ContactLink(7, "lookup-for-alex"))

    @Test fun manual158FavoriteSurvivesAddingAndRemovingAPerson() {
        val prefs = mutablePreferencesOf(
            stringPreferencesKey("number") to "+12025550147",
            booleanPreferencesKey("priority") to true,
            booleanPreferencesKey("preview") to true,
            stringPreferencesKey("conversation") to "existing-chat"
        )
        val original = prefs.readPerson(FAVORITE_ID)
        assertEquals(FavoritePerson("+12025550147", true, true, "existing-chat"), original)
        prefs.writePerson(row, alex)
        assertEquals(alex, prefs.readPerson(row))
        assertEquals(original, prefs.readPerson(FAVORITE_ID))
        prefs.writePerson(row, null)
        assertNull(prefs.readPerson(row))
        assertEquals(original, prefs.readPerson(FAVORITE_ID))
        assertTrue(prefs.asMap().keys.none { it.name.startsWith(row) })
    }

    @Test fun personLookupIsExactAndIndependentOfOrder() {
        val prefs = mutablePreferencesOf()
        prefs.writePerson(row, alex)
        val other = alex.copy(id = newFavoriteId(), name = "Alex", number = "+12025550149")
        prefs.writePerson(other.id, other)
        assertEquals(alex, prefs.readPerson(row))
        prefs.writePerson(row, null)
        assertNull(prefs.readPerson(row))
        assertEquals(other, prefs.readPerson(other.id))
        assertNull(prefs.readPerson(FAVORITE_ID))
        assertFalse(isFavoriteId(null))
        assertFalse(isFavoriteId("$FAVORITE_ID."))
        assertFalse(isFavoriteId("$row/number"))
        assertFalse(isFavoriteId("some.other.package"))
    }

    @Test fun disconnectOnlyRemovesTheSelectedRecord() {
        val prefs = mutablePreferencesOf()
        prefs.writePerson(row, alex)
        prefs.writePerson(FAVORITE_ID, FavoritePerson("+12025550147", contact = ContactLink(22, "g")))
        prefs.writePerson(FAVORITE_ID, null)
        assertNull(prefs.readPerson(FAVORITE_ID))
        assertEquals(alex, prefs.readPerson(row))
    }

    @Test fun unavailableContactsCannotReceiveAlertsOrDirectReplies() {
        val sender = Sender(alex.number, alex.conversation)
        assertTrue(sender.verifiedForReply(alex))
        assertFalse(sender.matches(alex.copy(unavailable = true)))
        assertFalse(sender.verifiedForReply(alex.copy(unavailable = true)))
        assertFalse(sender.verifiedForReply(alex.copy(number = "+12025550149")))
    }

    @Test fun displayNameStripsControlsAndIsBounded() {
        assertEquals("Gabby", displayName("  Ga\u202ebb\ny "))
        assertTrue(displayName("A".repeat(120)).length <= 80)
    }

    @Test fun formattedLinesMatchAcrossPickerManualEntryAndMessages() {
        val number = "+12025550147"
        val recipient = FavoritePerson(number, alerts = true)
        for (raw in listOf(
            "(202) 555-0147", "(202)\u00a0555\u20110147", "(202)\u202f555\u20100147",
            "\u200e+1 (202) 555\u20130147\u200e", "1 (202) 555-0147"
        )) {
            assertEquals(raw, number, phoneNumber(raw))
            assertEquals(raw, number, contactNumber(raw, null))
            assertEquals(raw, number, contactNumber(raw, number))
            assertTrue(Sender(raw, null).verifiedForReply(recipient))
        }
        assertEquals("+11231231234", enteredNumber("(123) 123-1234"))
        assertEquals("+11231231234", contactNumber("(123) 123-1234", null))
        val example = FavoritePerson("+11231231234", alerts = true)
        assertFalse(Sender("1231231234", null).verifiedForReply(example))
        assertFalse(Sender("1231231234", null).matches(example))
    }

    @Test fun providersMayReturnTheSameNumberWithoutAnInternationalPlus() {
        val raw = "(202) 555-0147"
        for (provider in listOf("", " ", "\u00a0", "2025550147", "12025550147", "+1 (202) 555-0147")) {
            assertEquals("+12025550147", contactNumber(raw, provider))
        }
        assertNull(contactNumber(raw, "12025550148"))
        assertNull(contactNumber(raw, "5550147"))
        assertNull(contactNumber(raw, "+12025550147;123"))
    }

    @Test fun formattingNeverHidesExtensionsOrOtherRecipients() {
        for (extra in listOf(";123", ",1", " x123", "\n", "\u202e", "/2025550148", "#", "?body=test")) {
            val raw = "(202)\u00a0555\u20110147$extra"
            assertNull(phoneNumber(raw))
            assertNull(contactNumber(raw, "+12025550147"))
        }
    }

    @Test fun honorInternationalProviderFormatButRejectConflictsAndExtensions() {
        assertEquals("+442012345678", contactNumber("20 1234 5678", "+442012345678"))
        assertEquals("+442012345678", contactNumber("020 1234 5678", "+442012345678"))
        assertNull(contactNumber("+12025550147", "+12025550148"))
        assertNull(contactNumber("2025550147;123", "+12025550147"))
        assertNull(contactNumber("2025550147", "+442012345678"))
        assertEquals("+12025550147", contactNumber("(202) 555-0147", null))
    }

    @Test fun neverReassignAnExtraPinToAnotherContact() {
        assertFalse(samePerson(alex, alex.copy(contact = ContactLink(8, "different"))))
        assertTrue(samePerson(alex, alex.copy(number = "+12025550141")))
        assertFalse(samePerson(alex, alex.copy(id = newFavoriteId())))
        val prefs = mutablePreferencesOf()
        prefs.writePerson(row, alex.copy(contact = alex.contact!!.copy(synced = true)))
        assertTrue(prefs.readPerson(row)!!.contact!!.synced)
    }
}
