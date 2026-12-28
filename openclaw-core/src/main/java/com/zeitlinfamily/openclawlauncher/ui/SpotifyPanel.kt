package com.zeitlinfamily.openclawlauncher.ui

import com.zeitlinfamily.openclawlauncher.person.FavoriteDraft
import com.zeitlinfamily.openclawlauncher.person.favoritePerson
import android.app.Activity
import android.app.Notification
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.core.os.BundleCompat
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors
import com.zeitlinfamily.openclawlauncher.ui.theme.OpenClawLauncherTheme
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonPrimitive

// Only observe the session behind the selected Now Playing notification, while its sheet is open.
class SpotifyPanel {
    companion object {
        private const val APP = "com.spotify.music"
        fun matches(notificationPackage: String, controllerPackage: String?) =
            notificationPackage == APP && controllerPackage == APP
    }

    private var attached = false
    private var current by mutableStateOf<Selection?>(null)
    private class Selection(val controller: MediaController, val notificationTitle: CharSequence?, val returnToPlayer: () -> Unit)

    fun close() { current = null }

    fun show(activity: Activity, notification: StatusBarNotification?, handoff: DeckHandoff, returnToPlayer: () -> Unit) {
        val extras = notification?.notification?.extras
        val controller = if (notification?.packageName == APP && extras != null) runCatching {
            val token = BundleCompat.getParcelable(extras, Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java)
            token?.let { MediaController(activity, it) }?.takeIf { matches(notification.packageName, it.packageName) }
        }.getOrNull() else null
        val notificationTitle = extras?.getCharSequence(Notification.EXTRA_TITLE)
        if (controller == null || controller.track(notificationTitle) == null) {
            Toast.makeText(activity, "Spotify session ended", Toast.LENGTH_SHORT).show()
            return
        }
        if (!attached) {
            val host = ComposeView(activity).apply {
                setContent {
                    val selected = current ?: return@setContent
                    key(selected) {
                        OpenClawLauncherTheme {
                            PlayerSheet(
                                selected.controller, selected.notificationTitle, { if (current === selected) close() },
                                open = {
                                    val intent = activity.packageManager.getLaunchIntentForPackage(APP)
                                    if (intent != null && runCatching { activity.startActivity(intent) }.isSuccess) close()
                                    else Toast.makeText(activity, "Couldn’t open Spotify", Toast.LENGTH_SHORT).show()
                                },
                                ask = { track ->
                                    if (!handoff.ask(null, track.draft(), selected.returnToPlayer)) {
                                        Toast.makeText(activity, "Open your personal OpenClaw chat first", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            )
                        }
                    }
                }
            }
            activity.addContentView(host, ViewGroup.LayoutParams(0, 0))
            attached = true
        }
        current = Selection(controller, notificationTitle, returnToPlayer)
    }
}

internal data class ListeningTrack(
    val title: String,
    val artist: String,
    val duration: Long,
    val playing: Boolean,
    val actions: Long,
    val position: Long,
    val updated: Long,
    val speed: Float,
    val loading: Boolean = false,
    val mediaId: String? = null
) {
    fun shareText(): String {
        val label = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" — ")
        val id = mediaId?.let { Regex("spotify:track:([A-Za-z0-9]{22})").matchEntire(it)?.groupValues?.get(1) }
        val path = if (id != null) "track/$id" else "search/" + java.net.URLEncoder.encode(label, "UTF-8").replace("+", "%20")
        return "$label\nhttps://open.spotify.com/$path"
    }

    fun supports(action: Long) = actions and action != 0L

    fun progress(now: Long): Long {
        val elapsed = if (playing && updated > 0) (now - updated).coerceAtLeast(0L) else 0L
        return (position + (elapsed * speed).toLong()).coerceIn(0L, duration.coerceAtLeast(0L))
    }

    fun draft(): String {
        fun field(value: String) = JsonPrimitive(value.take(180)).toString()
        val credit = if (artist.isBlank()) "" else " by ${field(artist)}"
        return "Five more like ${field(title)}$credit\n" +
            "Pick Spotify tracks from familiar to surprising. One line each."
    }
}

internal fun trackTitle(metadata: CharSequence?, notification: CharSequence?): String? =
    (metadata?.takeIf { it.isNotBlank() } ?: notification?.takeIf { it.isNotBlank() })?.toString()

private fun MediaController.track(notificationTitle: CharSequence?): ListeningTrack? {
    val info = metadata
    val title = trackTitle(info?.getText(MediaMetadata.METADATA_KEY_TITLE), notificationTitle) ?: return null
    val playback = playbackState ?: return null
    if (playback.state !in listOf(PlaybackState.STATE_PLAYING, PlaybackState.STATE_PAUSED, PlaybackState.STATE_BUFFERING,
            PlaybackState.STATE_SKIPPING_TO_NEXT, PlaybackState.STATE_SKIPPING_TO_PREVIOUS, PlaybackState.STATE_CONNECTING)) return null
    return ListeningTrack(
        title, info?.getText(MediaMetadata.METADATA_KEY_ARTIST)?.toString().orEmpty(),
        info?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L, playback.state == PlaybackState.STATE_PLAYING,
        playback.actions, playback.position, playback.lastPositionUpdateTime, playback.playbackSpeed,
        playback.state != PlaybackState.STATE_PLAYING && playback.state != PlaybackState.STATE_PAUSED,
        info?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerSheet(controller: MediaController, notificationTitle: CharSequence?, close: () -> Unit, open: () -> Unit, ask: (ListeningTrack) -> Unit) {
    var track by remember(controller) { mutableStateOf(controller.track(notificationTitle)) }
    val dismiss by rememberUpdatedState(close)
    DisposableEffect(controller) {
        // The notification can arrive first. Retire its title once real metadata
        // arrives so a subsequent skip cannot bring back the previous song.
        var fallback = notificationTitle
        fun refresh() {
            if (!controller.metadata?.getText(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank()) fallback = null
            track = controller.track(fallback)
        }
        val callback = object : MediaController.Callback() {
            override fun onMetadataChanged(metadata: MediaMetadata?) = refresh()
            override fun onPlaybackStateChanged(state: PlaybackState?) = refresh()
            override fun onSessionDestroyed() = dismiss()
        }
        controller.registerCallback(callback)
        refresh()
        onDispose { controller.unregisterCallback(callback) }
    }
    val item = track
    // During a skip Android can deliver the playback and metadata callbacks separately.
    if (item == null) {
        LaunchedEffect(Unit) { delay(1200); if (track == null) dismiss() }
        return
    }
    val green = LauncherColors.HomeEmerald
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = LauncherColors.SolidObsidian,
        properties = ModalBottomSheetProperties(isAppearanceLightStatusBars = false, isAppearanceLightNavigationBars = false)
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.GraphicEq, null, tint = green)
                Text(if (item.loading) "Loading…" else if (item.playing) "Now playing" else "Paused", Modifier.weight(1f).padding(start = 8.dp),
                    style = MaterialTheme.typography.titleSmall, color = green)
                TextButton(onClick = open) {
                    Text("Open Spotify")
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.padding(start = 6.dp).size(16.dp))
                }
            }
            Text(item.title, Modifier.fillMaxWidth().padding(top = 12.dp), style = MaterialTheme.typography.headlineSmall,
                color = LauncherColors.TextPrimary)
            if (item.artist.isNotBlank()) Text(item.artist, Modifier.fillMaxWidth().padding(top = 3.dp),
                style = MaterialTheme.typography.bodyLarge, color = LauncherColors.TextSecondary)
            if (item.duration > 0 && item.position >= 0) TrackProgress(item)
            val controls = controller.transportControls
            val skipColors = IconButtonDefaults.iconButtonColors(
                contentColor = LauncherColors.TextPrimary, disabledContentColor = LauncherColors.TextMuted.copy(alpha = 0.5f)
            )
            Row(Modifier.padding(vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(22.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(colors = skipColors, enabled = !item.loading && item.supports(PlaybackState.ACTION_SKIP_TO_PREVIOUS), onClick = { controls.skipToPrevious() }) {
                    Icon(Icons.Rounded.SkipPrevious, "Previous track", Modifier.size(32.dp))
                }
                val playAction = if (item.playing) PlaybackState.ACTION_PAUSE else PlaybackState.ACTION_PLAY
                FilledIconButton(
                    onClick = { if (item.playing) controls.pause() else controls.play() },
                    enabled = !item.loading && item.supports(playAction or PlaybackState.ACTION_PLAY_PAUSE),
                    modifier = Modifier.size(64.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = green, contentColor = LauncherColors.SolidObsidian)
                ) {
                    Icon(if (item.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (item.playing) "Pause" else "Play", Modifier.size(34.dp))
                }
                IconButton(colors = skipColors, enabled = !item.loading && item.supports(PlaybackState.ACTION_SKIP_TO_NEXT), onClick = { controls.skipToNext() }) {
                    Icon(Icons.Rounded.SkipNext, "Next track", Modifier.size(32.dp))
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth(), onClick = { ask(item) }, enabled = !item.loading,
                color = LauncherColors.Surface, shape = MaterialTheme.shapes.large
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Forum, null, tint = LauncherColors.OpenClawCyan)
                    Column(Modifier.padding(start = 14.dp)) {
                        Text("Five more like this", style = MaterialTheme.typography.titleMedium, color = LauncherColors.TextPrimary)
                        Text("Draft a request in OpenClaw", style = MaterialTheme.typography.bodySmall, color = LauncherColors.TextSecondary)
                    }
                }
            }
            if (!item.loading) favoritePerson()?.let { FavoriteDraft(it, item.shareText()) }
        }
    }
}

@Composable
private fun TrackProgress(item: ListeningTrack) {
    var elapsed by remember(item) { mutableLongStateOf(item.progress(SystemClock.elapsedRealtime())) }
    LaunchedEffect(item) {
        while (item.playing && elapsed < item.duration) {
            delay(1000)
            elapsed = item.progress(SystemClock.elapsedRealtime())
        }
    }
    fun time(ms: Long) = "${ms / 60000}:${(ms / 1000 % 60).toString().padStart(2, '0')}"
    LinearProgressIndicator(
        progress = { elapsed.toFloat() / item.duration }, color = LauncherColors.HomeEmerald,
        trackColor = LauncherColors.Border, modifier = Modifier.fillMaxWidth().padding(top = 22.dp)
    )
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(time(elapsed), color = LauncherColors.TextSecondary, style = MaterialTheme.typography.labelMedium)
        Text(time(item.duration), color = LauncherColors.TextSecondary, style = MaterialTheme.typography.labelMedium)
    }
}
