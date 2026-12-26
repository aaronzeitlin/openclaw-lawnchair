package com.zeitlinfamily.openclawlauncher.data.tmux

/**
 * Termux-style extra-keys bar definitions and VT100/xterm escape sequence encoding.
 */
enum class TerminalExtraKey(
    val label: String,
    val isModifier: Boolean = false
) {
    ESC("ESC"),
    CTRL("CTRL", isModifier = true),
    ALT("ALT", isModifier = true),
    TAB("TAB"),
    UP("↑"),
    DOWN("↓"),
    LEFT("←"),
    RIGHT("→"),
    HOME("HOME"),
    END("END"),
    PAGE_UP("PGUP"),
    PAGE_DOWN("PGDN"),
    SLASH("/"),
    DASH("-"),
    PIPE("|")
}

object TerminalKeyEncoder {
    /**
     * Encodes a non-modifier [TerminalExtraKey] with optional sticky CTRL / ALT modifiers
     * into UTF-8 bytes suitable for writing to an xterm-256color PTY.
     *
     * Returns `null` for modifier keys ([TerminalExtraKey.CTRL], [TerminalExtraKey.ALT]).
     */
    fun encode(
        key: TerminalExtraKey,
        ctrlActive: Boolean = false,
        altActive: Boolean = false
    ): ByteArray? {
        if (key.isModifier) return null

        val modifierParam = when {
            ctrlActive && altActive -> 7
            ctrlActive -> 5
            altActive -> 3
            else -> 1
        }

        val seq = when (key) {
            TerminalExtraKey.ESC -> "\u001B"
            TerminalExtraKey.TAB -> if (altActive) "\u001B\t" else "\t"
            TerminalExtraKey.UP -> encodeCursor('A', modifierParam)
            TerminalExtraKey.DOWN -> encodeCursor('B', modifierParam)
            TerminalExtraKey.RIGHT -> encodeCursor('C', modifierParam)
            TerminalExtraKey.LEFT -> encodeCursor('D', modifierParam)
            TerminalExtraKey.HOME -> encodeCursor('H', modifierParam)
            TerminalExtraKey.END -> encodeCursor('F', modifierParam)
            TerminalExtraKey.PAGE_UP -> encodePage(5, modifierParam)
            TerminalExtraKey.PAGE_DOWN -> encodePage(6, modifierParam)
            TerminalExtraKey.SLASH -> encodeChar('/', ctrlActive, altActive)
            TerminalExtraKey.DASH -> encodeChar('-', ctrlActive, altActive)
            TerminalExtraKey.PIPE -> encodeChar('|', ctrlActive, altActive)
            TerminalExtraKey.CTRL, TerminalExtraKey.ALT -> return null
        }
        return seq.toByteArray(Charsets.UTF_8)
    }

    private fun encodeCursor(code: Char, modifierParam: Int): String =
        if (modifierParam == 1) "\u001B[$code" else "\u001B[1;${modifierParam}$code"

    private fun encodePage(page: Int, modifier: Int): String =
        if (modifier == 1) "\u001B[$page~" else "\u001B[$page;$modifier~"

    private fun encodeChar(ch: Char, ctrlActive: Boolean, altActive: Boolean): String {
        val base = when {
            ctrlActive && ch == '/' -> "\u001F" // Ctrl+/ -> US (0x1F)
            ctrlActive && ch == '-' -> "\u001F"
            else -> ch.toString()
        }
        return if (altActive) "\u001B$base" else base
    }
}
