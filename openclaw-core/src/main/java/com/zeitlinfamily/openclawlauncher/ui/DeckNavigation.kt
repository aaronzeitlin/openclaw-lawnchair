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
