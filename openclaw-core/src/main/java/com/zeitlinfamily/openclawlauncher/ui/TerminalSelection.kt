package com.zeitlinfamily.openclawlauncher.ui

import android.content.Context
import android.view.ActionMode
import android.view.View
import android.widget.FrameLayout
import com.termux.view.TerminalView

/**
 * Extend Termux's floating menu without replacing its handles, native copy or paste.
 * Termux v0.118.1 exposes the selection only via the synchronous Copy callback.
 * Divert that callback into a preview for this single invocation, bypassing the clipboard.
 */
internal class TerminalSelection(
    context: Context,
    val terminal: TerminalView,
    private val preview: (String, String) -> Unit
) : FrameLayout(context) {
    var capturing = false
        private set

    init {
        addView(terminal)
    }

    override fun startActionModeForChild(child: View, callback: ActionMode.Callback, type: Int): ActionMode? {
        val mode = super.startActionModeForChild(child, callback, type) ?: return null
        if (child !== terminal || type != ActionMode.TYPE_FLOATING) return mode
        val session = terminal.currentSession ?: return mode
        val copy = mode.menu.findItem(1) ?: return mode
        fun stillSelecting() = terminal.isShown && terminal.isSelectingText && terminal.currentSession === session
        mode.menu.add(0, 101, 1, "Ask OpenClaw about selection").setOnMenuItemClickListener {
            if (!stillSelecting()) return@setOnMenuItemClickListener true
            capturing = true
            try {
                callback.onActionItemClicked(mode, copy)
            } finally {
                capturing = false
            }
            true
        }
        val visible = terminal.currentSession?.emulator?.isAlternateBufferActive == true
        val label = if (visible) "Visible screen · up to 50 rows" else "Last 50 rows"
        mode.menu.add(0, 102, 2, "Ask OpenClaw · $label").setOnMenuItemClickListener {
            val display = terminal.currentSession?.emulator
            if (stillSelecting() && display != null && display.isAlternateBufferActive == visible) {
                preview(label, display.recentRows())
            }
            terminal.stopTextSelectionMode()
            true
        }
        mode.invalidate()
        return mode
    }
}
