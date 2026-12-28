package com.zeitlinfamily.openclawlauncher.person

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract.PhoneLookup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// PhoneLookup can return approximate matches. Never use a suffix match to choose a recipient.
internal data class NumberMatch(val name: String, val link: ContactLink)

internal fun exactMatch(
    number: String,
    raw: String?,
    normalized: String?,
    name: String?,
    contactId: Long?,
    lookup: String?
): NumberMatch? {
    if (contactId == null || contactId <= 0 || lookup.isNullOrBlank()) return null
    if (phoneNumber(number) != number || contactNumber(raw, normalized) != number) return null
    val label = displayName(name).ifBlank { return null }
    return NumberMatch(label, ContactLink(contactId, lookup, synced = true))
}

// Use the personal profile's phone index only on explicit request. No address-book
// enumeration, enterprise lookup, or persistence of candidates.
internal suspend fun exactMatches(context: Context, number: String): List<NumberMatch>? = withContext(Dispatchers.IO) {
    if (!context.canSyncFavorites() || phoneNumber(number) != number) return@withContext null
    val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
    val fields = arrayOf(PhoneLookup.NUMBER, PhoneLookup.NORMALIZED_NUMBER, PhoneLookup.DISPLAY_NAME,
        PhoneLookup.CONTACT_ID, PhoneLookup.LOOKUP_KEY)
    try {
        context.contentResolver.query(uri, fields, null, null, null)?.use { rows ->
            val results = mutableSetOf<NumberMatch>()
            while (rows.moveToNext()) {
                exactMatch(number, rows.getString(0), rows.getString(1), rows.getString(2),
                    rows.getString(3)?.toLongOrNull(), rows.getString(4))?.let { results.add(it) }
            }
            results.sortedBy { it.name.lowercase() }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: RuntimeException) {
        null
    }
}
