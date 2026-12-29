package com.zeitlinfamily.openclawlauncher.person

import org.junit.Assert.*
import org.junit.Test

class PhoneSelectionTest {
    private val link = ContactLink(1, "gabby", synced = true)
    private val mobile = PhoneLine("(202)\u00a0555\u20110147", "+12025550147", link.lookup, 2)
    private val work = PhoneLine("(202) 555-0141", null, link.lookup, 3)
    private val extension = PhoneLine("(202) 555-0141;123", "+12025550141", link.lookup)

    private fun selection(vararg lines: PhoneLine) =
        phoneOptions(FAVORITE_ID, link, "Gabrielle", lines.toList())

    @Test fun pickerAcceptsOnlyLocalContactsAuthorities() {
        assertTrue(isLocalContactsAuthority("0@com.android.contacts", isSystemUser = true))
        assertFalse(isLocalContactsAuthority("0@com.android.contacts", isSystemUser = false))
        for (systemUser in listOf(true, false)) {
            assertTrue(isLocalContactsAuthority("com.android.contacts", systemUser))
            for (authority in listOf(
                null, "10@com.android.contacts", "00@com.android.contacts", "other@com.android.contacts",
                "0%40com.android.contacts", "0@other", "0@com.android.contacts:42", "other@0@com.android.contacts"
            )) {
                assertFalse(authority, isLocalContactsAuthority(authority, systemUser))
            }
        }
    }

    @Test fun onlyConcreteItemsAreAccepted() {
        for (path in listOf("contacts", "data", "data/phones", "contacts/filter/A", "contacts/lookup", "data/0", "data/phones/filter/1")) {
            assertNull(path, pickedItem(path.split('/')))
        }
        for (path in listOf("contacts/3", "contacts/lookup/a/3", "contacts/lookup/a")) {
            assertEquals(PickedItem.PERSON, pickedItem(path.split('/')))
        }
        for (path in listOf("data/7", "data/phones/7")) {
            assertEquals(PickedItem.PHONE, pickedItem(path.split('/')))
        }
    }

    @Test fun inconsistentIdentityInvalidatesTheEntireSelection() {
        assertEquals(PhoneSelection.Failure.LINK, selection(work, mobile.copy(lookup = "other")))
        assertEquals(PhoneSelection.Failure.LINK, selection(work, mobile.copy(lookup = null)))
    }

    @Test fun missingNumberIsDifferentFromUnsupportedLine() {
        assertEquals(PhoneSelection.Failure.NO_NUMBER, selection())
        assertEquals(PhoneSelection.Failure.INVALID, selection(extension))
    }

    @Test fun allDistinctNumbersAreOfferedWithTheSelectedContactIdentity() {
        val options = selection(work, mobile, PhoneLine("+12025550147", null, link.lookup)) as PhoneSelection.Options
        assertEquals(listOf("+12025550141", "+12025550147"), options.lines.map { it.person.number })
        assertEquals(listOf(3, 2), options.lines.map { it.type })
        assertTrue(options.lines.map { it.person }.all { it.name == "Gabrielle" && it.isGabby && it.contact == link })
        assertFalse(options.hasInvalid)
    }

    @Test fun partialResultNeverChoosesAnotherLineSilently() {
        val options = selection(extension, mobile) as PhoneSelection.Options
        assertTrue(options.hasInvalid)
        assertEquals("+12025550147", options.lines.single().person.number)
    }

    @Test fun selectingASecondPersonPreservesThePinIdentity() {
        val id = newFavoriteId()
        val line = (phoneOptions(id, link, "Alex", listOf(work)) as PhoneSelection.Options).lines.single().person
        assertEquals(id, line.id)
        assertEquals("Alex", line.label)
        assertFalse(line.alerts)
    }
}
