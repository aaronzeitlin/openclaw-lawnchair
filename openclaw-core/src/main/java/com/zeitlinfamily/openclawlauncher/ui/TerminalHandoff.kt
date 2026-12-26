package com.zeitlinfamily.openclawlauncher.ui

import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession

private val credential = Regex(
    """(?i)(?:pass(?:word|phrase|wd)|\bpwd\s*[:=]|secret|token|api[-_ ]?key|private[-_ ]?key|authorization|cookie|\bbearer\b|\b(?:otp|pin|mfa|2fa)\b|verification code|one[- ]time|recovery code|security code|auth(?:entication)? code)"""
)
private val secretValue = Regex(
    """(?i)(?:\w{1,16}://[^/\s]+@|(?:sk-|gh[pousr]_|github_pat_|xox[baprs]-|AKIA|ASIA|AIza|eyJ)[\w./+-]{8,}|[\w/+_=-]{32,}|(?:^|\s)(?:-p|-u)\s*\S+)"""
)
private val escapeSequence = Regex(
    """(?:\x1B\]|\x9D)[^\x07\x1B\x9C]*(?:\x07|\x1B\\|\x9C|$)|(?:\x1B\[|\x9B)[0-?]*[ -/]*[@-~]|\x1B[ -/]*[@-~]"""
)

private fun Char.unsafeTerminalCharacter() =
    isISOControl() || category == CharCategory.FORMAT || this == '\u2028' || this == '\u2029'

// Never flatten a code block. In a PTY even one embedded line break can dispatch a command.
internal fun canInsertTerminalLine(text: String): Boolean =
    text.length in 1..1024 && text.isNotBlank() && text.none { it.unsafeTerminalCharacter() }

// Compare the session object by identity. The same host and target label can survive a reconnect.
internal class TerminalReviewTarget<T : Any>(val session: T, val label: String, private val revision: Int) {
    fun matches(current: T, name: String, output: Int): Boolean =
        current === session && name == label && output == revision
}

// Match our local PS1 and a conventional user@host:path prompt. A trailing
// punctuation character alone (e.g. "Downloading 85%") says nothing about readiness.
private val prompt = Regex("""(?:~(?:/[\w./-]+)? [$]|[\w.-]+@[\w.-]+:[~/][\w./-]*[$#]) *""")

internal fun emptyShellPrompt(row: String): Boolean =
    !credential.containsMatchIn(row) && prompt.matches(row)

internal fun sanitizeTerminalExcerpt(raw: String): String {
    // Drop the whole line, including any prefix, rather than guessing the end of a quoted secret.
    var privateKey = false
    var skipReply = false
    return escapeSequence.replace(raw, "").lineSequence().mapNotNull { source ->
        val line = source.filterNot { it.unsafeTerminalCharacter() }
        val wasReply = skipReply
        skipReply = false
        when {
            line.contains("-----BEGIN ") && line.contains("PRIVATE KEY") -> {
                privateKey = true
                null
            }
            line.contains("-----END ") && line.contains("PRIVATE KEY") -> {
                privateKey = false
                null
            }
            privateKey -> null
            credential.containsMatchIn(line) -> {
                skipReply = line.trimEnd().endsWith(':')
                null
            }
            wasReply -> null
            secretValue.containsMatchIn(line) -> "[redacted]"
            else -> line
        }
    }.joinToString("\n").trimEnd()
}

internal fun TerminalEmulator.recentRows(): String {
    val last = if (isAlternateBufferActive) mRows - 1 else cursorRow
    val earliest = if (isAlternateBufferActive) 0 else -screen.activeTranscriptRows
    var first = maxOf(earliest, last - 49)
    // Omit a partial first line. The hidden prefix may have contained a credential label.
    while (first > earliest && first <= last && screen.getLineWrap(first - 1)) first++
    if (first > last) return ""
    // Termux joins soft wraps so a split token is scrubbed as a unit.
    return screen.getSelectedText(0, first, mColumns - 1, last)
}

internal fun TerminalEmulator.cursorLine(): String =
    screen.getSelectedText(0, cursorRow, mColumns - 1, cursorRow)

internal fun TerminalEmulator.credentialPrompt(): Boolean =
    credential.containsMatchIn(cursorLine())

internal fun TerminalSession.readyForInsertion(): Boolean {
    val display = emulator ?: return false
    // A raw interactive SSH channel cannot identify a pane inside a full-screen program.
    // Never guess which pane or application would receive keystrokes.
    if (!isRunning || display.isAlternateBufferActive || display.isMouseTrackingActive ||
        !display.isCursorEnabled || display.cursorCol == 0
    ) return false
    if (display.cursorRow > -display.screen.activeTranscriptRows &&
        display.screen.getLineWrap(display.cursorRow - 1)
    ) return false
    val line = display.cursorLine()
    val beforeCursor = display.screen.getSelectedText(0, display.cursorRow, display.cursorCol - 1, display.cursorRow)
    return line.trimEnd() == beforeCursor.trimEnd() && emptyShellPrompt(line)
}
