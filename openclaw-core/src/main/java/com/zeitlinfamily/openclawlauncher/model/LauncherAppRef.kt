package com.zeitlinfamily.openclawlauncher.model

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap

/**
 * Lightweight, launcher-agnostic reference to an installed Android app.
 * Decouples `:openclaw-core` (SearchEngine, TmuxScreen) from Launcher3/Lawnchair internals.
 */
@Immutable
data class LauncherAppRef(
    val label: String,
    val packageName: String,
    val activityName: String = "",
    val icon: ImageBitmap? = null,
    val userSerial: Long = 0L
) {
    val stableKey: String get() = "$packageName/$activityName/$userSerial"
}
