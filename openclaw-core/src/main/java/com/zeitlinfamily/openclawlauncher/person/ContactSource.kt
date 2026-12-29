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
import android.os.UserManager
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

internal sealed interface PhoneSelection {
    data class Options(val lines: List<PhoneChoice>, val hasInvalid: Boolean) : PhoneSelection
    enum class Failure(val message: String) : PhoneSelection {
        NO_RESULT("Contacts didn’t share a selection."),
        ACCESS("Contacts didn’t allow Ghost to read this selection."),
        LINK("Contacts didn’t share a link to this person."),
        NO_NUMBER("This contact has no phone number."),
        INVALID("Check the country code and remove any extension in Contacts."),
        AMBIGUOUS("Choose one contact or phone number at a time."),
        FORMAT("This Contacts app shared a link Ghost can’t open."),
        NOT_PHONE("Contacts didn’t share a phone number."),
        UNREADABLE("Ghost couldn’t read this selection. Try a different picker or enter the number.")
    }
}

internal data class PhoneLine(val raw: String?, val normalized: String?, val lookup: String?, val type: Int? = null)
internal data class PhoneChoice(val person: FavoritePerson, val type: Int?)

internal enum class PickedItem { PERSON, PHONE }

// Android 17's picker can explicitly qualify the local provider with user 0.
// Keep the original grant URI and never follow a link into another profile.
internal fun isLocalContactsAuthority(encodedAuthority: String?, isSystemUser: Boolean): Boolean =
    encodedAuthority == ContactsContract.AUTHORITY ||
        (isSystemUser && encodedAuthority == "0@${ContactsContract.AUTHORITY}")

internal fun pickedItem(path: List<String>): PickedItem? {
    fun positiveId(index: Int) = (path.getOrNull(index)?.toLongOrNull() ?: 0L) > 0
    return when {
        path.size == 2 && path[0] == "contacts" && positiveId(1) -> PickedItem.PERSON
        path.size in 3..4 && path[0] == "contacts" && path[1] == "lookup" &&
            path[2].isNotBlank() && (path.size == 3 || positiveId(3)) -> PickedItem.PERSON
        path.size == 2 && path[0] == "data" && positiveId(1) -> PickedItem.PHONE
        path.size == 3 && path[0] == "data" && path[1] == "phones" && positiveId(2) -> PickedItem.PHONE
        else -> null
    }
}

internal fun phoneOptions(
    id: String,
    link: ContactLink,
    name: String?,
    lines: List<PhoneLine>
): PhoneSelection {
    if (lines.isEmpty()) return PhoneSelection.Failure.NO_NUMBER
    if (lines.any { it.lookup != link.lookup }) return PhoneSelection.Failure.LINK
    val label = displayName(name).ifBlank { if (id == FAVORITE_ID) "Gabby" else "Favorite" }
    val options = lines.mapNotNull { line ->
        val number = contactNumber(line.raw, line.normalized) ?: return@mapNotNull null
        PhoneChoice(FavoritePerson(number, id = id, name = label, contact = link), line.type)
    }
    if (options.isEmpty()) return PhoneSelection.Failure.INVALID
    return PhoneSelection.Options(options.distinctBy { it.person.number }, options.size != lines.size)
}

// With Contacts access, request a person and read only their lines. Without
// access, use the temporary grant for the specific phone row the user picked.
internal suspend fun pickedPhones(context: Context, uri: Uri?, id: String): PhoneSelection = withContext(Dispatchers.IO) {
    if (uri == null) return@withContext PhoneSelection.Failure.NO_RESULT
    if (uri.scheme != "content" || !isFavoriteId(id)) {
        return@withContext PhoneSelection.Failure.FORMAT
    }
    val resolver = context.contentResolver
    val synced = context.canSyncFavorites()
    try {
        val isSystemUser = context.getSystemService(UserManager::class.java)?.isSystemUser == true
        if (!isLocalContactsAuthority(uri.encodedAuthority, isSystemUser)) return@withContext PhoneSelection.Failure.FORMAT
        val item = pickedItem(uri.pathSegments) ?: return@withContext PhoneSelection.Failure.FORMAT
        val personUri = item == PickedItem.PERSON
        if (personUri && !synced) return@withContext PhoneSelection.Failure.ACCESS
        // Some phone-only views reject a generic Data.MIMETYPE projection. Retry
        // only the exact same item, and only when Contacts confirms the row type.
        val phoneFields = arrayOf(Phone.NUMBER, Phone.NORMALIZED_NUMBER, Phone.DISPLAY_NAME, Phone.CONTACT_ID, Phone.LOOKUP_KEY)
        val cursor = if (personUri) {
            val fields = arrayOf(Contacts._ID, Contacts.LOOKUP_KEY, Contacts.DISPLAY_NAME)
            resolver.query(uri, fields, null, null, null)
        } else {
            try {
                resolver.query(uri, phoneFields + Data.MIMETYPE, null, null, null)
            } catch (_: IllegalArgumentException) {
                if (resolver.getType(uri) != Phone.CONTENT_ITEM_TYPE) return@withContext PhoneSelection.Failure.NOT_PHONE
                resolver.query(uri, phoneFields, null, null, null)
            }
        }
        cursor?.use { row ->
            if (!row.moveToFirst()) return@use PhoneSelection.Failure.NO_RESULT
            if (row.count != 1) return@use PhoneSelection.Failure.AMBIGUOUS
            val name = row.value(Contacts.DISPLAY_NAME)
            val key = row.value(Contacts.LOOKUP_KEY)?.takeIf { it.isNotBlank() } ?: return@use PhoneSelection.Failure.LINK
            val contactId = row.value(if (personUri) Contacts._ID else Phone.CONTACT_ID)
                ?.toLongOrNull()?.takeIf { it > 0 } ?: return@use PhoneSelection.Failure.LINK
            val link = ContactLink(contactId, key, synced)
            if (!personUri) {
                if ((row.value(Data.MIMETYPE) ?: resolver.getType(uri)) != Phone.CONTENT_ITEM_TYPE) return@use PhoneSelection.Failure.NOT_PHONE
                return@use phoneOptions(id, link, name, listOf(row.phoneLine()))
            }
            val lines = resolver.query(
                Phone.CONTENT_URI, arrayOf(Phone.NUMBER, Phone.NORMALIZED_NUMBER, Phone.LOOKUP_KEY, Phone.TYPE),
                "${Phone.CONTACT_ID}=?", arrayOf(contactId.toString()), null
            )?.use { phones ->
                buildList<PhoneLine> {
                    while (phones.moveToNext()) add(phones.phoneLine())
                }
            } ?: return@use PhoneSelection.Failure.UNREADABLE
            phoneOptions(id, link, name, lines)
        } ?: PhoneSelection.Failure.UNREADABLE
    } catch (_: SecurityException) {
        PhoneSelection.Failure.ACCESS
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: RuntimeException) {
        PhoneSelection.Failure.UNREADABLE
    }
}

private fun Cursor.phoneLine() = PhoneLine(
    value(Phone.NUMBER), value(Phone.NORMALIZED_NUMBER), value(Phone.LOOKUP_KEY), value(Phone.TYPE)?.toIntOrNull()
)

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
