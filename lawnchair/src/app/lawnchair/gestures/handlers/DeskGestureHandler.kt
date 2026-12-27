package app.lawnchair.gestures.handlers

import android.content.Context
import app.lawnchair.LawnchairLauncher
import com.android.launcher3.BuildConfig

class DeskGestureHandler(context: Context) : GestureHandler(context) {
    override suspend fun onTrigger(launcher: LawnchairLauncher) {
        if (BuildConfig.FLAVOR_channel == "openclaw") launcher.deckHandoff.openDesk()
    }
}
