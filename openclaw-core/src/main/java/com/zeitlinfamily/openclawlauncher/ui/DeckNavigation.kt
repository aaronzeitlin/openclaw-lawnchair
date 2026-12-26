package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState

/** Launcher routes both button and predictive Back through onStateBack. Each overlay owns a dispatcher. */
class DeckBackDispatcher {
    private val handlers = mutableListOf<() -> Boolean>()

    internal fun register(handler: () -> Boolean): () -> Unit {
        handlers.add(handler)
        return { handlers.remove(handler) }
    }

    /** Fall through to the overlay's normal dismissal when no nested screen consumes Back. */
    fun dispatchBack(): Boolean = handlers.asReversed().any { it() }
}

@Composable
internal fun DeckBackHandler(dispatcher: DeckBackDispatcher, onBack: () -> Boolean) {
    val currentHandler by rememberUpdatedState(onBack)
    DisposableEffect(dispatcher) {
        val unregister = dispatcher.register { currentHandler() }
        onDispose { unregister() }
    }
}

/** Record explicit chat navigation only. Sending a message can also change the active session key. */
internal class ConversationHistory {
    private val previous = ArrayDeque<Pair<String, String?>>()

    fun push(conversation: Pair<String, String?>) {
        if (previous.lastOrNull() != conversation) previous.addLast(conversation)
    }

    fun pop(current: Pair<String, String?>, available: (Pair<String, String?>) -> Boolean): Pair<String, String?>? {
        while (previous.isNotEmpty()) {
            val target = previous.removeLast()
            if (target != current && available(target)) return target
        }
        return null
    }
}

/** Only remember an anchor, never the transcript or a previous screen's list state. */
internal class ChatReadingPositions {
    private data class Anchor(val id: String, val offset: Int)
    private val anchors = linkedMapOf<Pair<String, String?>, Anchor>()

    fun save(chat: Pair<String, String?>, id: String?, offset: Int) {
        anchors.remove(chat)
        if (chat.second == null || id == null || id == "streaming") return
        anchors[chat] = Anchor(id, offset)
        if (anchors.size > 16) anchors.remove(anchors.keys.first())
    }

    fun restore(chat: Pair<String, String?>, count: Int, streaming: Boolean, idAt: (Int) -> String): Pair<Int, Int>? {
        val anchor = anchors[chat] ?: return null
        val index = (0 until count).lastOrNull { idAt(it) == anchor.id } ?: return null
        return (count - 1 - index + if (streaming) 1 else 0) to anchor.offset
    }
}
