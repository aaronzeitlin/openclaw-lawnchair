package app.lawnchair.smartspace.provider

import android.app.Activity
import android.content.Context
import android.graphics.drawable.Icon
import android.media.session.PlaybackState
import android.view.View
import app.lawnchair.BlankActivity
import app.lawnchair.getAppName
import app.lawnchair.launcherNullable
import app.lawnchair.smartspace.model.SmartspaceAction
import app.lawnchair.smartspace.model.SmartspaceScores
import app.lawnchair.smartspace.model.SmartspaceTarget
import app.lawnchair.ui.preferences.PreferenceActivity
import app.lawnchair.ui.preferences.components.isNotificationServiceEnabled
import app.lawnchair.ui.preferences.components.notificationDotsEnabled
import app.lawnchair.ui.preferences.navigation.General
import com.android.launcher3.BuildConfig
import com.android.launcher3.R
import com.zeitlinfamily.openclawlauncher.ui.SpotifyPanel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first

class NowPlayingProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_now_playing,
        { smartspaceNowPlaying },
    ) {

    private val defaultIcon = Icon.createWithResource(context, R.drawable.ic_music_note)

    override val internalTargets = callbackFlow {
        val mediaListener = MediaListener(context) {
            trySend(listOfNotNull(getSmartspaceTarget(it)))
        }
        mediaListener.onResume()
        awaitClose { mediaListener.onPause() }
    }

    private fun getSmartspaceTarget(media: MediaListener): SmartspaceTarget? {
        val ghost = BuildConfig.FLAVOR_channel == "openclaw"
        val playing = media.tracking
        // Keep resume one swipe away while Spotify still has a paused session.
        val tracking = playing ?: media.sessions.firstOrNull {
            ghost && SpotifyPanel.matches(it.sbn.packageName, it.packageName) &&
                it.controller.playbackState?.state == PlaybackState.STATE_PAUSED
        } ?: return null
        val title = tracking.info?.title ?: return null

        val sbn = tracking.sbn
        val icon = sbn.notification.smallIcon ?: defaultIcon

        val mediaInfo = tracking.info
        val subtitle = mediaInfo.artist?.takeIf { it.isNotEmpty() }
            ?: sbn?.getAppName(context)
            ?: context.getAppName(tracking.packageName)
        val spotify = tracking.controller.takeIf { ghost && SpotifyPanel.matches(sbn.packageName, it.packageName) }
        val intent = sbn.notification.contentIntent.takeIf { spotify == null }
        // Keep the touch target attached across track and playback updates.
        val cardKey = if (spotify != null) sbn.key else mediaInfo.hashCode().toString()
        return SmartspaceTarget(
            id = "nowPlaying-$cardKey",
            headerAction = SmartspaceAction(
                id = "nowPlayingAction-$cardKey",
                icon = icon,
                title = title,
                subtitle = if (playing == null) "Paused · $subtitle" else subtitle,
                pendingIntent = intent,
                onClick = when {
                    spotify != null -> View.OnClickListener { it.context.launcherNullable?.showSpotify(cardKey) }
                    intent == null -> View.OnClickListener { media.toggle(true) }
                    else -> null
                },
            ),
            score = if (spotify != null && playing != null) 5f else SmartspaceScores.SCORE_MEDIA,
            featureType = SmartspaceTarget.FeatureType.FEATURE_MEDIA,
        )
    }

    override suspend fun requiresSetup(): Boolean = isNotificationServiceEnabled(context = context).not() ||
        notificationDotsEnabled(context = context).first().not()

    override suspend fun startSetup(activity: Activity) {
        val intent = PreferenceActivity.createIntent(activity, General)
        val message = activity.getString(
            R.string.event_provider_missing_notification_dots,
            activity.getString(providerName),
        )
        BlankActivity.startBlankActivityDialog(
            activity,
            intent,
            activity.getString(R.string.title_missing_notification_access),
            message,
            context.getString(R.string.title_change_settings),
        )
    }
}
