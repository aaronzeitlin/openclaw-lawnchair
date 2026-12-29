package app.lawnchair.gestures.handlers

import android.content.Context
import app.lawnchair.LawnchairLauncher
import com.android.launcher3.BuildConfig
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaFilterCategory

class DictateGestureHandler(context: Context) : GestureHandler(context) {
    override suspend fun onTrigger(launcher: LawnchairLauncher) {
        if (BuildConfig.FLAVOR_channel == "openclaw") launcher.dictateToOpenClaw()
    }
}

class HomeSecurityGestureHandler(context: Context) : GestureHandler(context) {
    override suspend fun onTrigger(launcher: LawnchairLauncher) {
        if (BuildConfig.FLAVOR_channel == "openclaw") launcher.deckHandoff.openHomeCard(HaFilterCategory.SECURITY)
    }
}
