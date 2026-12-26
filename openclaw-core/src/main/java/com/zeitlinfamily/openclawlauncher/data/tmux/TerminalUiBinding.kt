package com.zeitlinfamily.openclawlauncher.data.tmux

/** A recycled pager or old Activity may dispose after its replacement has attached. */
internal class TerminalUiBinding<T>(private val update: (T?) -> Unit) {
    private var owner: Any? = null

    fun attach(client: T): () -> Unit {
        val token = Any()
        owner = token
        update(client)
        return {
            if (owner === token) {
                owner = null
                update(null)
            }
        }
    }
}
