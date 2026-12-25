package app.lawnchair.allapps.views

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserHandle
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import app.lawnchair.LawnchairLauncher
import app.lawnchair.allapps.views.SearchResultView.Companion.FLAG_HIDE_SUBTITLE
import app.lawnchair.font.FontManager
import app.lawnchair.launcherNullable
import app.lawnchair.search.adapter.CALCULATOR
import app.lawnchair.search.adapter.HISTORY
import app.lawnchair.search.adapter.SETTINGS
import app.lawnchair.search.adapter.SearchTargetCompat
import app.lawnchair.search.adapter.SearchTargetFactory
import app.lawnchair.search.adapter.WEB_SUGGESTION
import app.lawnchair.util.copyToClipboard
import app.lawnchair.utility.NativeUtilityPlatformBridge
import com.android.app.search.LayoutType
import com.android.launcher3.LauncherState
import com.android.launcher3.R
import com.android.launcher3.views.BubbleTextHolder
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawDeckTab
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime

class SearchResultIconRow(context: Context, attrs: AttributeSet?) :
    LinearLayout(context, attrs),
    SearchResultView,
    BubbleTextHolder {

    private var isSmall = false
    private lateinit var icon: SearchResultIcon
    private lateinit var title: TextView
    private lateinit var subtitle: TextView
    private var delimiter: View? = null
    private lateinit var shortcutIcons: Array<SearchResultIcon>

    private var flags = 0

    override fun onFinishInflate() {
        super.onFinishInflate()
        isSmall = id == R.id.search_result_small_icon_row
        icon = ViewCompat.requireViewById(this, R.id.icon)
        icon.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        val iconSize = icon.iconSize
        icon.layoutParams.apply {
            width = iconSize
            height = iconSize
        }
        icon.setTextVisibility(false)
        title = ViewCompat.requireViewById(this, R.id.title)
        subtitle = ViewCompat.requireViewById(this, R.id.subtitle)
        subtitle.isVisible = false
        FontManager.INSTANCE.get(context).setCustomFont(title, R.id.font_heading)
        FontManager.INSTANCE.get(context).setCustomFont(subtitle, R.id.font_body)
        delimiter = findViewById(R.id.delimiter)
        setOnClickListener(icon)

        shortcutIcons = listOf(
            R.id.shortcut_0,
            R.id.shortcut_1,
            R.id.shortcut_2,
        )
            .mapNotNull { findViewById<SearchResultIcon>(it) }
            .toTypedArray()
        shortcutIcons.forEach {
            it.setTextVisibility(false)
            it.layoutParams.apply {
                width = icon.iconSize
                height = icon.iconSize
            }
        }
    }

    override val isQuickLaunch get() = icon.isQuickLaunch || hasFlag(flags, SearchResultView.FLAG_QUICK_LAUNCH)
    override val titleText get() = if (icon.titleText != "") icon.titleText else title.text

    override fun launch(): Boolean {
        performClick()
        return true
    }

    override fun bind(target: SearchTargetCompat, shortcuts: List<SearchTargetCompat>) {
        flags = getFlags(target.extras)

        icon.bind(target) {
            title.text = it.title
            tag = it
        }
        val isSuggestion = (target.layoutType == LayoutType.HORIZONTAL_MEDIUM_TEXT || target.layoutType == LayoutType.WIDGET_LIVE) &&
            target.resultType == SearchTargetCompat.RESULT_TYPE_SUGGESTIONS &&
            (target.packageName == WEB_SUGGESTION || target.packageName == HISTORY)

        val isSetting = target.layoutType == LayoutType.ICON_SLICE &&
            target.resultType == SearchTargetCompat.RESULT_TYPE_SETTING_TILE &&
            target.packageName == SETTINGS

        val isCalculator = target.layoutType == LayoutType.CALCULATOR &&
            target.resultType == SearchTargetCompat.RESULT_TYPE_CALCULATOR &&
            target.packageName == CALCULATOR

        bindShortcuts(shortcuts)
        var showDelimiter = true
        if (isSmall) {
            val textRows = ViewCompat.requireViewById<LinearLayout>(this, R.id.text_rows)
            if (target.layoutType == LayoutType.HORIZONTAL_MEDIUM_TEXT) {
                showDelimiter = false
                layoutParams.height = resources.getDimensionPixelSize(R.dimen.search_result_row_medium_height)
                textRows.orientation = VERTICAL
                subtitle.setPadding(0, 0, 0, 0)
            } else {
                layoutParams.height = resources.getDimensionPixelSize(R.dimen.search_result_small_row_height)
                textRows.orientation = HORIZONTAL
                val subtitleStartPadding = resources.getDimensionPixelSize(R.dimen.search_result_subtitle_padding_start)
                subtitle.setPaddingRelative(subtitleStartPadding, 0, 0, 0)
            }
        }
        setSubtitleText(target.searchAction?.subtitle, showDelimiter)
        if (shouldHandleClick(target) && !isSmall) {
            setOnClickListener {
                target.searchAction?.intent?.let { intent -> handleSearchTargetClick(context, intent) }
            }
        }
        if (isSuggestion || isSetting) {
            layoutParams.height = resources.getDimensionPixelSize(R.dimen.search_result_small_row_height)
            setOnClickListener {
                target.searchAction?.intent?.let { intent -> handleSearchTargetClick(context, intent) }
            }
        }
        if (isCalculator) {
            setOnClickListener {
                copyToClipboard(
                    context = context,
                    text = target.extras.getString("result").toString(),
                    toastMessage = context.getString(R.string.calculator_search_result_copied_toast),
                )
            }
        }
        // Restore default icon click handling on recycled rows before applying target overrides
        icon.setOnClickListener(icon)
        if (target.packageName == SearchTargetFactory.OPENCLAW) {
            val openClawListener = OnClickListener {
                target.searchAction?.intent?.let { intent -> handleOpenClawClick(intent) }
            }
            setOnClickListener(openClawListener)
            icon.setOnClickListener(openClawListener)
        }
        if (target.packageName == SearchTargetFactory.NATIVE_UTILITY) {
            val utilityListener = OnClickListener {
                target.searchAction?.intent?.let { intent -> handleNativeUtilityClick(intent) }
            }
            setOnClickListener(utilityListener)
            icon.setOnClickListener(utilityListener)
        }
    }

    private fun handleNativeUtilityClick(intent: Intent) {
        val pkg = intent.getStringExtra(SearchTargetFactory.EXTRA_UTILITY_PACKAGE) ?: return
        val shortcutId = intent.getStringExtra(SearchTargetFactory.EXTRA_UTILITY_SHORTCUT_ID)
        val userHandle: UserHandle? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_USER, UserHandle::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_USER)
        }
        if (!shortcutId.isNullOrBlank()) {
            NativeUtilityPlatformBridge.launchPublishedShortcut(context, pkg, shortcutId, userHandle)
        } else {
            NativeUtilityPlatformBridge.launchUtilityApp(context, pkg, userHandle)
        }
    }

    private fun handleOpenClawClick(intent: Intent) {
        val resultType = intent.getStringExtra(SearchTargetFactory.EXTRA_OPENCLAW_RESULT_TYPE) ?: return
        val targetId = intent.getStringExtra(SearchTargetFactory.EXTRA_OPENCLAW_TARGET_ID) ?: return
        val runtime = OpenClawRuntime.getInstance(context)
        when (resultType) {
            SearchTargetFactory.OPENCLAW_TYPE_HOME_ENTITY -> {
                val entity = runtime.haEntities.value[targetId] ?: return
                runtime.toggleHaEntity(entity)
                Toast.makeText(context, "Toggled ${entity.friendlyName}", Toast.LENGTH_SHORT).show()
            }

            SearchTargetFactory.OPENCLAW_TYPE_AGENT -> {
                runtime.selectAgent(targetId)
                runtime.selectDeckTab(OpenClawDeckTab.OPENCLAW)
                openOpenClawOverlay()
            }

            SearchTargetFactory.OPENCLAW_TYPE_TMUX -> {
                runtime.selectTmuxWindow(targetId)
                runtime.selectDeckTab(OpenClawDeckTab.TMUX)
                openOpenClawOverlay()
            }
        }
    }

    private fun openOpenClawOverlay() {
        val launcher = context.launcherNullable ?: LawnchairLauncher.instance ?: return
        launcher.stateManager.goToState(LauncherState.NORMAL, false)
        launcher.overlayManager.openOverlay()
    }

    private fun setSubtitleText(subtitleText: CharSequence?, showDelimiter: Boolean) {
        if (subtitleText.isNullOrEmpty() || icon.hasFlag(FLAG_HIDE_SUBTITLE)) {
            subtitle.isVisible = false
            delimiter?.isVisible = false
        } else {
            subtitle.text = subtitleText
            subtitle.isVisible = true
            delimiter?.isVisible = showDelimiter
        }
    }

    private fun bindShortcuts(shortcuts: List<SearchTargetCompat>) {
        shortcutIcons.forEachIndexed { index, icon ->
            if (index < shortcuts.size) {
                icon.isVisible = true
                icon.bind(shortcuts[index], emptyList())
            } else {
                icon.isVisible = false
            }
        }
    }

    override fun getBubbleText() = icon
}
