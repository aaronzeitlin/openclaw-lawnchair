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
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val MESSAGES = "com.google.android.apps.messaging"
const val FAVORITE_ID = "ghost.favorite.person"
private val numberKey = stringPreferencesKey("number")
private val alertsKey = booleanPreferencesKey("priority")
private val previewKey = booleanPreferencesKey("preview")
private val photoKey = byteArrayPreferencesKey("avatar")
private val conversationKey = stringPreferencesKey("conversation")

// Accept a US number or an explicit international number. No extensions, pauses,
// service codes, multiple recipients, or matching on trailing digits.
internal fun phoneNumber(raw: String): String? {
    val digits = raw.replace(Regex("""[ ().-]"""), "")
    return when {
        digits.matches(Regex("""\+[1-9][0-9]{7,14}""")) -> digits
        digits.matches(Regex("""1[2-9][0-9]{9}""")) -> "+$digits"
        digits.matches(Regex("""[2-9][0-9]{9}""")) -> "+1$digits"
        else -> null
    }
}

data class FavoritePerson(
    val number: String,
    val alerts: Boolean = false,
    val preview: Boolean = false,
    val conversation: String? = null,
    val avatar: Bitmap? = null
) {
    fun message(context: Context, draft: String = "") {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))
            .setPackage(MESSAGES)
        if (draft.isNotBlank()) intent.putExtra("sms_body", draft)
        context.openFavoriteIntent(intent, "Google Messages is unavailable")
    }

    fun dial(context: Context, video: Boolean) {
        val intent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))
        if (video) intent.putExtra(TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE, VideoProfile.STATE_BIDIRECTIONAL)
        context.openFavoriteIntent(intent, "No dialer available")
    }

    fun pin(context: Context, update: Boolean): Boolean = runCatching {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return false
        if (update && manager.pinnedShortcuts.none { it.id == FAVORITE_ID }) return true
        val info = ShortcutInfo.Builder(context, FAVORITE_ID)
            .setShortLabel("Gabby")
            .setLongLabel("Message Gabby")
            .setIcon(Icon.createWithAdaptiveBitmap(avatar ?: initial()))
            .setIntent(Intent(context, FavoriteMessageActivity::class.java).setAction(Intent.ACTION_VIEW))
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
        canvas.drawText("G", 108f, 108f - (paint.descent() + paint.ascent()) / 2, paint)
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

    fun observe(context: Context): Flow<FavoritePerson?> = data(context).data.map { prefs ->
        val number = phoneNumber(prefs[numberKey].orEmpty()) ?: return@map null
        val avatar = prefs[photoKey]?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        FavoritePerson(number, prefs[alertsKey] == true, prefs[previewKey] == true, prefs[conversationKey], avatar)
    }.catch { emit(null) }.distinctUntilChanged().flowOn(Dispatchers.IO)

    // A Back gesture during disconnect must not leave the personal photo on a
    // pinned shortcut after the local record has already been cleared.
    internal suspend fun save(context: Context, person: FavoritePerson?, icon: FavoritePerson?) =
        withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
            data(context).edit { prefs ->
                prefs.clear()
                if (person != null) {
                    prefs[numberKey] = requireNotNull(phoneNumber(person.number))
                    prefs[alertsKey] = person.alerts
                    prefs[previewKey] = person.alerts && person.preview
                    if (person.alerts) person.conversation?.let { prefs[conversationKey] = it }
                    person.avatar?.let { image ->
                        val out = java.io.ByteArrayOutputStream()
                        check(image.compress(Bitmap.CompressFormat.PNG, 100, out))
                        prefs[photoKey] = out.toByteArray()
                    }
                }
            }
            icon?.pin(context, update = true) == true
        }
}

// Only our own pinned shortcut starts this activity. Never accept a destination or
// message from the incoming intent, even if a different launcher invokes it.
class FavoriteMessageActivity : Activity() {
    private val scope = kotlinx.coroutines.MainScope()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scope.launch {
            val favorite = FavoriteStore.observe(applicationContext).first()
            if (favorite != null) favorite.message(this@FavoriteMessageActivity)
            else Toast.makeText(applicationContext, "Set up Gabby in Ghost Launcher → Connections", Toast.LENGTH_LONG).show()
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
