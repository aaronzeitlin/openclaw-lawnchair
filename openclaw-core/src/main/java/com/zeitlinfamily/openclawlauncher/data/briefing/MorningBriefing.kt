package com.zeitlinfamily.openclawlauncher.data.briefing

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.core.text.HtmlCompat
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal data class BriefingState(
    val edition: LocalDate,
    val issue: BriefingIssue? = null,
    val automatic: Boolean = false,
    val loading: Boolean = false,
    val failed: Boolean = false
) {
    val current: Boolean get() = issue?.edition == edition
}

internal class MorningBriefing(
    private val scope: CoroutineScope,
    private val read: () -> Pair<String?, Boolean>,
    private val save: (String) -> Unit,
    private val setAutomatic: (Boolean) -> Unit,
    private val now: () -> Instant = Instant::now,
    val replies: suspend (Discussion) -> List<ReplyExcerpt> = { emptyList() },
    private val fetch: suspend () -> List<Discussion>
) {
    private val mutable = MutableStateFlow(BriefingState(editionAt(now())))
    val state = mutable.asStateFlow()
    private var initialized = false
    private var requested = false
    private var retryAfter = Instant.MIN

    init {
        scope.launch {
            val (raw, automatic) = withContext(Dispatchers.IO) { read() }
            val cached = raw?.let { runCatching { Json.decodeFromString<BriefingIssue>(it) }.getOrNull() }
            mutable.value = mutable.value.copy(issue = cached, automatic = automatic)
            initialized = true
            refresh(explicit = requested)
        }
    }

    fun autoSave(enabled: Boolean) {
        if (!initialized) return
        mutable.value = mutable.value.copy(automatic = enabled)
        setAutomatic(enabled)
        if (enabled) refresh(explicit = true)
    }

    // Called on the main thread. Background checks never wake the phone or poll the network.
    fun refresh(explicit: Boolean = false) {
        if (!initialized) {
            requested = requested || explicit
            return
        }
        val instant = now()
        val edition = editionAt(instant)
        val previous = mutable.value
        if (previous.edition != edition) {
            retryAfter = Instant.MIN
            mutable.value = previous.copy(edition = edition, failed = false)
        }
        val snapshot = mutable.value
        if (snapshot.loading || snapshot.current) return
        if (!explicit && (!snapshot.automatic || instant < retryAfter)) return
        mutable.value = snapshot.copy(loading = true, failed = false)
        scope.launch {
            try {
                val issue = BriefingIssue(instant.toEpochMilli(), fetch())
                save(Json.encodeToString(issue))
                mutable.value = mutable.value.copy(issue = issue, loading = false)
                if (editionAt(now()) != edition) refresh(explicit = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                retryAfter = now().plusSeconds(30 * 60)
                mutable.value = mutable.value.copy(failed = true, loading = false)
            }
        }
    }
}

// Process scoped like the existing Smartspace clock. Only the five public stories are cached.
internal fun Context.morningBriefing(scope: CoroutineScope): MorningBriefing {
    val prefs = getSharedPreferences("morning_briefing", Context.MODE_PRIVATE)
    val news = HackerNews { HtmlCompat.fromHtml(it, HtmlCompat.FROM_HTML_MODE_COMPACT).toString() }
    val briefing = MorningBriefing(
        scope,
        read = { prefs.getString("edition", null) to prefs.getBoolean("automatic", false) },
        save = { prefs.edit().putString("edition", it).apply() },
        setAutomatic = { prefs.edit().putBoolean("automatic", it).apply() },
        replies = news::replies,
        fetch = news::fetch
    )
    val filter = IntentFilter(Intent.ACTION_TIME_TICK).apply {
        addAction(Intent.ACTION_TIME_CHANGED)
        addAction(Intent.ACTION_SCREEN_ON)
    }
    ContextCompat.registerReceiver(this, object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = briefing.refresh()
    }, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    return briefing
}
