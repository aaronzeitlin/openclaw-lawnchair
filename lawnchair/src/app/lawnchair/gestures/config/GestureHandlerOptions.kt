package app.lawnchair.gestures.config

import android.app.Activity
import android.content.Context
import com.android.launcher3.BuildConfig

internal val ghostGestureOptions = listOf(
    GestureHandlerOption.MorningBriefing,
    GestureHandlerOption.DictateOpenClaw,
    GestureHandlerOption.HomeSecurity,
    GestureHandlerOption.TmuxDesk,
)

val gestureHandlerOptions = buildList {
    add(GestureHandlerOption.NoOp)
    if (BuildConfig.FLAVOR_channel == "openclaw") addAll(ghostGestureOptions)
    add(GestureHandlerOption.Sleep)
    add(GestureHandlerOption.Recents)
    add(GestureHandlerOption.OpenNotifications)
    add(GestureHandlerOption.OpenQuickSettings)
    add(GestureHandlerOption.OpenAppDrawer)
    add(GestureHandlerOption.OpenAppSearch)
    add(GestureHandlerOption.OpenSearch)
    add(GestureHandlerOption.OpenApp)
    add(GestureHandlerOption.OpenAssistant)
}

private val optionsDisabledInDeckLayout = setOf(
    GestureHandlerOption.OpenAppDrawer,
    GestureHandlerOption.OpenAppSearch,
)

fun filterGestureHandlerOptions(deckLayoutEnabled: Boolean): List<GestureHandlerOption> {
    if (!deckLayoutEnabled) return gestureHandlerOptions
    return gestureHandlerOptions.filterNot { it in optionsDisabledInDeckLayout }
}

suspend fun GestureHandlerOption.buildConfigFrom(context: Context): GestureHandlerConfig? {
    val activity = context as? Activity ?: return null
    return buildConfig(activity)
}
