package com.zeitlinfamily.openclawlauncher.person

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

data class ContactLink(val id: Long, val lookup: String, val synced: Boolean = false) {
    val uri: Uri get() = Contacts.getLookupUri(id, lookup)
}

fun Context.canSyncFavorites() = checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

internal val accessChanges = MutableStateFlow(0)
fun refreshFavoriteContacts() = accessChanges.update { it + 1 }

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal fun contactChanges(context: Context) = accessChanges.flatMapLatest {
    callbackFlow {
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) { trySend(Unit) }
        }
        val watching = context.canSyncFavorites() && runCatching {
            context.contentResolver.registerContentObserver(ContactsContract.AUTHORITY_URI, true, observer)
        }.isSuccess
        trySend(Unit)
        awaitClose { if (watching) context.contentResolver.unregisterContentObserver(observer) }
    }.conflate()
}

internal fun displayName(value: String?) = value?.replace(Regex("[\\p{Cc}\\p{Cf}]"), "")?.trim()?.take(80).orEmpty()

internal fun contactNumber(raw: String?, normalized: String?): String? {
    val compact = compactPhone(raw ?: return null)
    if (!compact.matches(Regex("""\+?[0-9]{7,15}"""))) return null
    if (normalized == null || normalized.all { it.category == CharCategory.SPACE_SEPARATOR }) return enteredNumber(compact)
    val provider = compactPhone(normalized)
    // A digits-only provider value must agree with the entire chosen line.
    if (!provider.startsWith('+')) {
        return enteredNumber(compact)?.takeIf { provider == compact || provider == it.drop(1) }
    }
    if (!provider.matches(Regex("""\+[1-9][0-9]{7,14}"""))) return null
    // Reject contradictory international formats. Local numbers can carry a
    // national trunk prefix which isn't present in the provider's E.164 form.
    if (compact.startsWith('+')) return provider.takeIf { it == compact }
    val national = compact.trimStart('0')
    return provider.takeIf { national.length >= 7 && it.endsWith(national) }
}

internal fun samePerson(current: FavoritePerson, next: FavoritePerson): Boolean =
    current.id == next.id && (current.isGabby ||
        (current.contact != null && current.contact.lookup == next.contact?.lookup))

private fun Cursor.value(column: String) = getColumnIndex(column).takeIf { it >= 0 }?.let(::getString)

// ACTION_PICK grants temporary read access to a single phone row. Only retain
// its confirmed number, display name and stable lookup reference.
suspend fun pickedPerson(context: Context, uri: Uri, id: String): FavoritePerson? = withContext(Dispatchers.IO) {
    if (uri.scheme != "content" || uri.authority != ContactsContract.AUTHORITY || !isFavoriteId(id)) return@withContext null
    runCatching {
        val fields = arrayOf(Phone.NUMBER, Phone.NORMALIZED_NUMBER, Phone.DISPLAY_NAME, Phone.CONTACT_ID, Phone.LOOKUP_KEY, Data.MIMETYPE)
        context.contentResolver.query(uri, fields, null, null, null)?.use { row ->
            if (row.count != 1 || !row.moveToFirst()) return@use null
            // Verify the actual selected row, even if the picker URI has a generic MIME type.
            if (row.value(Data.MIMETYPE) != Phone.CONTENT_ITEM_TYPE) return@use null
            val number = contactNumber(row.value(Phone.NUMBER), row.value(Phone.NORMALIZED_NUMBER)) ?: return@use null
            val name = displayName(row.value(Phone.DISPLAY_NAME)).ifBlank { if (id == FAVORITE_ID) "Gabby" else "Favorite" }
            val key = row.value(Phone.LOOKUP_KEY)?.takeIf { it.isNotBlank() } ?: return@use null
            val contactId = row.value(Phone.CONTACT_ID)?.toLongOrNull()?.takeIf { it > 0 } ?: return@use null
            val contact = ContactLink(contactId, key, context.canSyncFavorites())
            refreshContact(context, FavoritePerson(number, id = id, name = name, contact = contact))
        }
    }.getOrNull()
}

// Never pick the first phone on an aggregate contact or silently redirect an
// existing shortcut. If the approved line was removed, require a new selection.
internal fun refreshContact(context: Context, person: FavoritePerson): FavoritePerson {
    val link = person.contact ?: return person
    if (!context.canSyncFavorites()) return if (link.synced) person.copy(unavailable = true) else person
    val resolver = context.contentResolver
    val paused = person.copy(unavailable = true)
    return runCatching {
        val contactUri = Contacts.lookupContact(resolver, link.uri) ?: return paused
        val actualId = ContentUris.parseId(contactUri)
        val fields = arrayOf(Data.MIMETYPE, Data.DATA1, Data.DATA4, Data.DISPLAY_NAME, Data.IS_SUPER_PRIMARY)
        var email: String? = null
        var confirmedName: String? = null
        resolver.query(Data.CONTENT_URI, fields,
            "${Data.CONTACT_ID}=? AND ${Data.MIMETYPE} IN (?,?)",
            arrayOf(actualId.toString(), Phone.CONTENT_ITEM_TYPE, Email.CONTENT_ITEM_TYPE), null)?.use { rows ->
            while (rows.moveToNext()) {
                val value = rows.value(Data.DATA1) ?: continue
                when (rows.value(Data.MIMETYPE)) {
                    Phone.CONTENT_ITEM_TYPE -> if (contactNumber(value, rows.value(Data.DATA4)) == person.number) {
                        confirmedName = displayName(rows.value(Data.DISPLAY_NAME)).ifBlank { person.name }
                    }
                    Email.CONTENT_ITEM_TYPE -> if ((email == null || rows.value(Data.IS_SUPER_PRIMARY) == "1") &&
                        android.util.Patterns.EMAIL_ADDRESS.matcher(value).matches()) email = value
                }
            }
        }
        val name = confirmedName ?: return paused
        val photo = if (person.customPhoto) person.avatar else runCatching {
            Contacts.openContactPhotoInputStream(resolver, contactUri)?.use { stream ->
                BitmapFactory.decodeStream(stream)?.let { android.media.ThumbnailUtils.extractThumbnail(it, 216, 216) }
            }
        }.getOrNull()
        person.copy(name = name, email = email, avatar = photo, contact = link.copy(synced = true), unavailable = false)
    }.getOrDefault(paused)
}

internal fun ContactLink.open(context: Context, edit: Boolean = false) {
    val intent = Intent(if (edit) Intent.ACTION_EDIT else Intent.ACTION_VIEW).setDataAndType(uri, Contacts.CONTENT_ITEM_TYPE)
    context.openFavoriteIntent(intent, "Open Contacts to view this person")
}
