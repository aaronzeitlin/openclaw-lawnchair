package com.zeitlinfamily.openclawlauncher.person

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.widget.Toast
import androidx.datastore.preferences.core.*
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val MESSAGES = "com.google.android.apps.messaging"
const val FAVORITE_ID = "ghost.favorite.person"
private val extraIds = stringSetPreferencesKey("people")
private val favoriteSuffix = Regex("[a-f0-9]{32}")

fun isFavoriteId(id: String?): Boolean = id == FAVORITE_ID ||
    (id != null && id.startsWith("$FAVORITE_ID.") && id.removePrefix("$FAVORITE_ID.").matches(favoriteSuffix))

internal fun newFavoriteId() = "$FAVORITE_ID." + java.util.UUID.randomUUID().toString().replace("-", "")

// Contact apps can supply nonbreaking spaces and hyphens, or wrap a number
// in direction marks. Strip only display formatting, never dialing controls.
private val phoneFormatting = Regex("""[\p{Zs}().\u2010-\u2015\u2212-]""")
internal fun compactPhone(raw: String) =
    raw.replace(phoneFormatting, "").trim('\u200e', '\u200f')

// Accept a US number or an explicit international number. No extensions, pauses,
// service codes, multiple recipients, or matching on trailing digits.
internal fun phoneNumber(raw: String): String? {
    val digits = compactPhone(raw)
    return when {
        digits.matches(Regex("""\+[1-9][0-9]{7,14}""")) -> digits
        digits.matches(Regex("""1[2-9][0-9]{9}""")) -> "+$digits"
        digits.matches(Regex("""[2-9][0-9]{9}""")) -> "+1$digits"
        else -> null
    }
}

// An explicitly chosen ten-digit line can be reviewed in Settings. Never
// extend this tolerance to implicit sender matching or direct replies.
internal fun enteredNumber(raw: String): String? {
    val compact = compactPhone(raw)
    return if (compact.matches(Regex("""1[0-9]{9}"""))) "+1$compact" else phoneNumber(compact)
}

data class FavoritePerson(
    val number: String,
    val alerts: Boolean = false,
    val preview: Boolean = false,
    val conversation: String? = null,
    val avatar: Bitmap? = null,
    val id: String = FAVORITE_ID,
    val name: String = "Gabby",
    val contact: ContactLink? = null,
    val email: String? = null,
    val customPhoto: Boolean = avatar != null,
    val unavailable: Boolean = false
) {
    val isGabby get() = id == FAVORITE_ID
    val label get() = if (isGabby) "Gabby" else name
    val initial get() = label.take(1).uppercase()

    fun message(context: Context, draft: String = "") {
        if (unavailable) return
        val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))
            .setPackage(MESSAGES)
        if (draft.isNotBlank()) intent.putExtra("sms_body", draft)
        context.openFavoriteIntent(intent, "Google Messages is unavailable")
    }

    fun dial(context: Context, video: Boolean) {
        if (unavailable) return
        val intent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))
        if (video) intent.putExtra(TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE, VideoProfile.STATE_BIDIRECTIONAL)
        context.openFavoriteIntent(intent, "No dialer available")
    }

    fun pin(context: Context, update: Boolean = false): Boolean = runCatching {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return false
        // Keep the photo out of Android’s shortcut database and launcher icon cache.
        val info = ShortcutInfo.Builder(context, id)
            .setShortLabel(label)
            .setLongLabel("Message $label")
            .setIcon(Icon.createWithAdaptiveBitmap(initial()))
            .setIntent(Intent(context, FavoriteMessageActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(PERSON_KEY, id))
            .build()
        if (update) manager.updateShortcuts(listOf(info))
        else manager.isRequestPinShortcutSupported && manager.requestPinShortcut(info, null)
    }.getOrDefault(false)

    private fun initial(): Bitmap = Bitmap.createBitmap(216, 216, Bitmap.Config.ARGB_8888).also {
        val canvas = Canvas(it)
        canvas.drawColor(Color.rgb(77, 52, 88))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 217, 240)
            textAlign = Paint.Align.CENTER
            textSize = 96f
        }
        canvas.drawText(initial, 108f, 108f - (paint.descent() + paint.ascent()) / 2, paint)
    }
}

internal fun Context.openFavoriteIntent(intent: Intent, fallback: String) {
    try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: RuntimeException) {
        Toast.makeText(this, fallback, Toast.LENGTH_SHORT).show()
    }
}

// Kept out of launcher backup, HA, OpenClaw and shortcut intents.
object FavoriteStore {
    private var store: androidx.datastore.core.DataStore<Preferences>? = null
    @Synchronized
    private fun data(context: Context) = store ?: PreferenceDataStoreFactory.create {
        File(context.applicationContext.noBackupFilesDir, "favorite.preferences_pb")
    }.also { store = it }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var shared: Flow<List<FavoritePerson>>? = null

    // Keep 158's unprefixed keys and shortcut ID for Gabby. Every other pin has a
    // random, non-reusable ID so removing or sorting people never redirects it.
    @Synchronized
    fun people(context: Context): Flow<List<FavoritePerson>> {
        shared?.let { return it }
        val app = context.applicationContext
        return combine(data(app).data, contactChanges(app)) { prefs, _ ->
            val ids = listOf(FAVORITE_ID) + prefs[extraIds].orEmpty().sorted()
            val saved = ids.mapNotNull { prefs.readPerson(it) }
            // Record sync before relying on it. Revoking access must never
            // reactivate a number that disappeared from a linked contact.
            if (saved.any { it.contact?.synced == false } && app.canSyncFavorites()) {
                data(app).edit { live ->
                    saved.filter { it.contact?.synced == false }.forEach {
                        if (live[stringPreferencesKey(field(it.id, "lookup"))] == it.contact?.lookup) {
                            live[booleanPreferencesKey(field(it.id, "synced"))] = true
                        }
                    }
                }
            }
            val people = saved.map { refreshContact(app, it) }
            if (people.any { !it.isGabby && !it.unavailable }) runCatching {
                val pinned = app.getSystemService(ShortcutManager::class.java)?.pinnedShortcuts.orEmpty()
                for (person in people) {
                    if (!person.unavailable && pinned.any { it.id == person.id && it.shortLabel?.toString() != person.label }) {
                        person.pin(app, update = true)
                    }
                }
            }
            people.sortedWith(compareBy({ !it.isGabby }, { it.name.lowercase() }, { it.id }))
        }.catch { emit(emptyList()) }
            .shareIn(scope, SharingStarted.WhileSubscribed(0, 0), replay = 1)
            .also { shared = it }
    }

    fun observe(context: Context, id: String = FAVORITE_ID) =
        people(context).map { list -> list.singleOrNull { it.id == id } }.distinctUntilChanged()

    internal suspend fun resolve(context: Context, id: String): FavoritePerson? = withContext(Dispatchers.IO) {
        data(context).data.first().readPerson(id)?.let { refreshContact(context, it) }
    }

    internal suspend fun save(context: Context, id: String, person: FavoritePerson?) =
        withContext(Dispatchers.IO) {
            require(isFavoriteId(id) && (person == null || id == person.id))
            data(context).edit { prefs ->
                if (person != null) {
                    prefs.readPerson(id)?.let { require(samePerson(it, person)) }
                    require(phoneNumber(person.number) == person.number && person.name.isNotBlank())
                    for (other in prefs[extraIds].orEmpty() + FAVORITE_ID) {
                        if (other == id) continue
                        require(prefs[stringPreferencesKey(field(other, "number"))] != person.number)
                        if (person.conversation != null) {
                            require(prefs[stringPreferencesKey(field(other, "conversation"))] != person.conversation)
                        }
                    }
                }
                prefs.writePerson(id, person)
            }
            Unit
        }
}

private fun field(id: String, key: String) = if (id == FAVORITE_ID) key else "$id/$key"

internal fun Preferences.readPerson(id: String): FavoritePerson? {
    if (!isFavoriteId(id)) return null
    fun value(key: String) = this[stringPreferencesKey(field(id, key))]
    val number = phoneNumber(value("number").orEmpty()) ?: return null
    val name = value("name") ?: if (id == FAVORITE_ID) "Gabby" else return null
    val link = value("lookup")?.let { key ->
        value("contactId")?.toLongOrNull()?.let { ContactLink(it, key, this[booleanPreferencesKey(field(id, "synced"))] == true) }
    }
    val avatar = this[byteArrayPreferencesKey(field(id, "avatar"))]?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
    return FavoritePerson(number, this[booleanPreferencesKey(field(id, "priority"))] == true,
        this[booleanPreferencesKey(field(id, "preview"))] == true, value("conversation"), avatar, id, name, link)
}

internal fun MutablePreferences.writePerson(id: String, person: FavoritePerson?) {
    if (id != FAVORITE_ID) {
        val ids = this[extraIds].orEmpty()
        this[extraIds] = if (person == null) ids - id else ids + id
    }
    for (key in listOf("number", "name", "lookup", "contactId", "conversation")) {
        remove(stringPreferencesKey(field(id, key)))
    }
    for (key in listOf("priority", "preview", "synced")) remove(booleanPreferencesKey(field(id, key)))
    remove(byteArrayPreferencesKey(field(id, "avatar")))
    if (person == null) return
    fun put(key: String, text: String) { this[stringPreferencesKey(field(id, key))] = text }
    put("name", person.name)
    put("number", person.number)
    person.contact?.let {
        put("lookup", it.lookup)
        put("contactId", it.id.toString())
        this[booleanPreferencesKey(field(id, "synced"))] = it.synced
    }
    this[booleanPreferencesKey(field(id, "priority"))] = person.alerts
    this[booleanPreferencesKey(field(id, "preview"))] = person.alerts && person.preview
    if (person.alerts) person.conversation?.let { put("conversation", it) }
    person.avatar?.takeIf { person.customPhoto }?.let { image ->
        val out = java.io.ByteArrayOutputStream()
        check(image.compress(Bitmap.CompressFormat.PNG, 100, out))
        this[byteArrayPreferencesKey(field(id, "avatar"))] = out.toByteArray()
    }
}

private const val PERSON_KEY = "favoriteId"

// Only our own pinned shortcut starts this activity. Never accept a destination or
// message from the incoming intent, even if a different launcher invokes it.
class FavoriteMessageActivity : Activity() {
    private val scope = kotlinx.coroutines.MainScope()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scope.launch {
            // A 158 shortcut has no ID extra. Never interpret a malformed new ID as Gabby.
            val id = if (intent.hasExtra(PERSON_KEY)) intent.getStringExtra(PERSON_KEY) else FAVORITE_ID
            val favorite = if (id == null || !isFavoriteId(id)) null else runCatching {
                FavoriteStore.resolve(applicationContext, id)
            }.getOrNull()?.takeUnless { it.unavailable }
            if (favorite != null) favorite.message(this@FavoriteMessageActivity)
            else Toast.makeText(applicationContext, "Choose a number in Connections → Favorite People", Toast.LENGTH_LONG).show()
            finish()
        }
    }
    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

@androidx.annotation.RequiresApi(28)
suspend fun favoritePhoto(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
    if (uri.scheme != "content") return@withContext null
    runCatching {
        val source = android.graphics.ImageDecoder.createSource(context.contentResolver, uri)
        val image = android.graphics.ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize((maxOf(info.size.width, info.size.height) / 512).coerceAtLeast(1))
        }
        android.media.ThumbnailUtils.extractThumbnail(image, 216, 216)
    }.getOrNull()
}
