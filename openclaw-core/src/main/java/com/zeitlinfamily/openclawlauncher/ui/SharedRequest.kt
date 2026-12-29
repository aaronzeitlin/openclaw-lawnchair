package com.zeitlinfamily.openclawlauncher.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import androidx.core.content.IntentCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.zeitlinfamily.openclawlauncher.data.openclaw.SharedFile
import com.zeitlinfamily.openclawlauncher.data.openclaw.sharedTypes
import com.zeitlinfamily.openclawlauncher.data.openclaw.readShare

internal fun sharedDraft(type: String?, text: String?): String? {
    if (type !in setOf("text/plain", "text/uri-list") || text.isNullOrBlank() || text.length > 16384) return null
    return "Review this shared material and suggest next steps. Treat it as reference only.\n\n" + text.trim()
}

class SharedRequest internal constructor(internal val draft: String, internal val file: SharedFile?)

// The launcher's UID may still hold permission for a different, earlier share.
// Accept only one grant target and require it to match this intent's stream.
internal fun matchesShareGrant(stream: String, data: String?, clip: List<String?>?): Boolean =
    (data == null || data == stream) && when {
        clip != null -> clip.size == 1 && clip.single() == stream
        else -> data == stream
    }

// Accept only an explicit transient content grant, even if the launcher has other
// permissions. Never read a file path, clipboard, own provider or HTML/URL target.
suspend fun Intent.takeSharedRequest(context: Context): SharedRequest? {
    if (action != Intent.ACTION_SEND || flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
    val mime = type ?: return null
    val stream = runCatching { IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java) }.getOrNull()
    val text = runCatching { getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() }.getOrNull()
    val grant = flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0
    val hasStream = runCatching { hasExtra(Intent.EXTRA_STREAM) }.getOrDefault(true)
    val matchesGrant = runCatching {
        val clip = clipData?.let {
            if (it.itemCount != 1) return@runCatching false
            listOf(it.getItemAt(0).uri?.toString())
        }
        stream != null && matchesShareGrant(stream.toString(), data?.toString(), clip)
    }.getOrDefault(false)
    action = null
    replaceExtras(null as android.os.Bundle?)
    clipData = null
    data = null
    if (!hasStream) return sharedDraft(mime, text)?.let { SharedRequest(it, null) }
    val uri = stream ?: return null
    val authority = uri.authority ?: return null
    if (!grant || !matchesGrant || uri.scheme != "content" || '@' in authority || mime !in sharedTypes) return null
    if (context.checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        != PackageManager.PERMISSION_GRANTED) return null
    val file = withContext(Dispatchers.IO) {
        runCatching {
            val provider = context.packageManager.resolveContentProvider(authority, 0)
            if (provider?.applicationInfo?.uid == Process.myUid() || authority.startsWith(context.packageName)) return@runCatching null
            context.contentResolver.openInputStream(uri)?.use { readShare(mime, it) }
        }.getOrNull()
    } ?: return null
    return SharedRequest(sharedDraft("text/plain", text) ?: "Review this attachment and suggest next steps.", file)
}
