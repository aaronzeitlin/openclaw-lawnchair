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
import com.zeitlinfamily.openclawlauncher.person.FavoritePanel
import com.zeitlinfamily.openclawlauncher.person.FavoriteStore
import com.zeitlinfamily.openclawlauncher.person.favoriteAlerts
import com.zeitlinfamily.openclawlauncher.person.isFavoriteId
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawDeckTab
import java.util.WeakHashMap
import kotlinx.coroutines.launch

internal fun View.isFavoriteShortcut(): Boolean {
    if (BuildConfig.FLAVOR_channel != "openclaw") return false
    val item = tag as? WorkspaceItemInfo ?: return false
    return isFavoriteId(item.deepShortcutId) && item.targetPackage == context.packageName && item.user == Process.myUserHandle()
}

internal class FavoriteShortcut(private val launcher: LawnchairLauncher) {
    private val panel = FavoritePanel()
    private var moveUntil = 0L
    private var names = emptyMap<String, String>()
    private var unread = emptySet<String>()
    private val icons = WeakHashMap<BubbleTextView, Boolean>()
    private val bounds = Rect()
    private val portrait = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val transform = Matrix()
    private var photos = emptyMap<String, BitmapShader>()
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFC4DE.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2 * launcher.resources.displayMetrics.density
    }

    fun observe() {
        launcher.lifecycleScope.launch {
            FavoriteStore.people(launcher).collect { people ->
                names = people.associate { it.id to it.label }
                photos = people.mapNotNull { person ->
                    person.avatar?.let { person.id to BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
                }.toMap()
                portrait.shader = null
                icons.keys.toList().forEach { view -> view.invalidate() }
            }
        }
        launcher.lifecycleScope.launch {
            favoriteAlerts(launcher, NotificationManager.INSTANCE.get(launcher).notifications).collect {
                unread = it.map { entry -> entry.id }.toSet()
                icons.keys.toList().forEach { view -> view.invalidate() }
            }
        }
    }

    fun draw(view: BubbleTextView, canvas: Canvas) {
        icons[view] = true
        val id = (view.tag as WorkspaceItemInfo).deepShortcutId ?: return
        val photo = photos[id]
        if (id !in unread && photo == null) return
        view.getIconBounds(bounds)
        val x = bounds.exactCenterX()
        val y = bounds.exactCenterY()
        val radius = bounds.width() / 2f
        photo?.let { image ->
            portrait.shader = image
            val scale = bounds.width().toFloat() / 216f
            transform.setScale(scale, scale)
            transform.postTranslate(bounds.left.toFloat(), bounds.top.toFloat())
            image.setLocalMatrix(transform)
            canvas.drawCircle(x, y, radius, portrait)
        }
        if (id in unread) canvas.drawCircle(x, y, radius + ring.strokeWidth, ring)
    }

    fun hold(view: View): Boolean {
        val id = (view.tag as WorkspaceItemInfo).deepShortcutId ?: return false
        if (id !in names ||
            (view.tag as WorkspaceItemInfo).container != LauncherSettings.Favorites.CONTAINER_HOTSEAT
        ) {
            return false
        }
        if (SystemClock.elapsedRealtime() < moveUntil) {
            moveUntil = 0
            return false
        }
        show(id, false)
        return true
    }

    fun show(id: String, quick: Boolean) {
        if (id !in names) {
            Toast.makeText(launcher, "Open Connections → Favorite People to set up this shortcut", Toast.LENGTH_SHORT).show()
            return
        }
        panel.show(
            launcher,
            id,
            quick,
            NotificationManager.INSTANCE.get(launcher).notifications,
            { runCatching { NotificationListener.getInstanceIfConnected()?.activeNotifications?.toList() }.getOrNull().orEmpty() },
            launcher.deckHandoff,
            { launcher.openOpenClawDeck(OpenClawDeckTab.OPENCLAW) },
        ) {
            moveUntil = SystemClock.elapsedRealtime() + 10000
            Toast.makeText(launcher, "Touch and hold the shortcut again to drag", Toast.LENGTH_LONG).show()
        }
    }

    fun close() = panel.close()
}
