package com.zeitlinfamily.openclawlauncher.search

import androidx.compose.runtime.Immutable
import com.zeitlinfamily.openclawlauncher.model.LauncherAppRef
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaEntity
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAgent
import com.zeitlinfamily.openclawlauncher.data.tmux.TmuxWindow

@Immutable
data class SearchIndex(
    val apps: List<LauncherAppRef> = emptyList(),
    val entities: List<HaEntity> = emptyList(),
    val agents: List<OpenClawAgent> = emptyList(),
    val tmuxWindows: List<TmuxWindow> = emptyList()
)

@Immutable
sealed interface SearchResult {
    val id: String
    val label: String
    val score: Int

    @Immutable
    data class App(val app: LauncherAppRef, override val score: Int) : SearchResult {
        override val id: String get() = "app:${app.stableKey}"
        override val label: String get() = app.label
    }

    @Immutable
    data class HomeEntity(val entity: HaEntity, override val score: Int) : SearchResult {
        override val id: String get() = "ha:${entity.entityId}"
        override val label: String get() = "${entity.friendlyName} · ${entity.displayState}"
    }

    @Immutable
    data class Agent(val agent: OpenClawAgent, override val score: Int) : SearchResult {
        override val id: String get() = "agent:${agent.id}"
        override val label: String get() = "@${agent.displayName}"
    }

    @Immutable
    data class Tmux(val window: TmuxWindow, override val score: Int) : SearchResult {
        override val id: String get() = "tmux:${window.target}"
        override val label: String get() = "tmux · ${window.label}"
    }
}

interface SearchProvider {
    fun search(query: String, index: SearchIndex): List<SearchResult>
}
