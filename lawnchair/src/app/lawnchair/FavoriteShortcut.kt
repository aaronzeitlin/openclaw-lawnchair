package app.lawnchair

import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.os.Process
import android.os.SystemClock
import android.view.View
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.android.launcher3.BubbleTextView
import com.android.launcher3.BuildConfig
import com.android.launcher3.LauncherSettings
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.android.launcher3.notification.NotificationListener
import com.zeitlinfamily.openclawlauncher.person.FAVORITE_ID
import com.zeitlinfamily.openclawlauncher.person.FavoritePanel
import com.zeitlinfamily.openclawlauncher.person.FavoriteStore
import com.zeitlinfamily.openclawlauncher.person.favoriteAlerts
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawDeckTab
import java.util.WeakHashMap
import kotlinx.coroutines.launch

internal fun View.isFavoriteShortcut(): Boolean {
    if (BuildConfig.FLAVOR_channel != "openclaw") return false
    val item = tag as? WorkspaceItemInfo ?: return false
    return item.deepShortcutId == FAVORITE_ID && item.targetPackage == context.packageName && item.user == Process.myUserHandle()
}

internal class FavoriteShortcut(private val launcher: LawnchairLauncher) {
    private val panel = FavoritePanel()
    private var moveUntil = 0L
    private var configured = false
    private var unread = false
    private val icons = WeakHashMap<BubbleTextView, Boolean>()
    private val bounds = Rect()
    private val portrait = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val transform = Matrix()
    private var photoWidth = 0
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFC4DE.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2 * launcher.resources.displayMetrics.density
    }

    fun observe() {
        launcher.lifecycleScope.launch {
            FavoriteStore.observe(launcher).collect { person ->
                configured = person != null
                val photo = person?.avatar
                photoWidth = photo?.width ?: 0
                portrait.shader = photo?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
                icons.keys.toList().forEach { view -> view.invalidate() }
            }
        }
        launcher.lifecycleScope.launch {
            favoriteAlerts(launcher, NotificationManager.INSTANCE.get(launcher).notifications).collect {
                unread = it != null
                icons.keys.toList().forEach { view -> view.invalidate() }
            }
        }
    }

    fun draw(view: BubbleTextView, canvas: Canvas) {
        icons[view] = true
        if (!unread && photoWidth == 0) return
        view.getIconBounds(bounds)
        val x = bounds.exactCenterX()
        val y = bounds.exactCenterY()
        val radius = bounds.width() / 2f
        portrait.shader?.let { image ->
            val scale = bounds.width().toFloat() / photoWidth
            transform.setScale(scale, scale)
            transform.postTranslate(bounds.left.toFloat(), bounds.top.toFloat())
            image.setLocalMatrix(transform)
            canvas.drawCircle(x, y, radius, portrait)
        }
        if (unread) canvas.drawCircle(x, y, radius + ring.strokeWidth, ring)
    }

    fun hold(view: View): Boolean {
        if (!configured ||
            (view.tag as WorkspaceItemInfo).container != LauncherSettings.Favorites.CONTAINER_HOTSEAT
        ) {
            return false
        }
        if (SystemClock.elapsedRealtime() < moveUntil) {
            moveUntil = 0
            return false
        }
        show(false)
        return true
    }

    fun show(quick: Boolean) {
        if (!configured) {
            Toast.makeText(launcher, "Set up Gabby in Ghost Launcher → Connections", Toast.LENGTH_SHORT).show()
            return
        }
        panel.show(
            launcher,
            quick,
            NotificationManager.INSTANCE.get(launcher).notifications,
            { runCatching { NotificationListener.getInstanceIfConnected()?.activeNotifications?.toList() }.getOrNull().orEmpty() },
            launcher.deckHandoff,
            { launcher.openOpenClawDeck(OpenClawDeckTab.OPENCLAW) },
        ) {
            moveUntil = SystemClock.elapsedRealtime() + 10000
            Toast.makeText(launcher, "Touch and hold Gabby again to drag", Toast.LENGTH_LONG).show()
        }
    }

    fun close() = panel.close()
}
