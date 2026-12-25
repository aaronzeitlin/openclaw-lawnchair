package app.lawnchair.search.algorithms.engine.provider

import android.content.Context
import app.lawnchair.search.algorithms.engine.SearchProvider
import app.lawnchair.search.algorithms.engine.SearchResult
import app.lawnchair.utility.NativeUtilityApp
import app.lawnchair.utility.NativeUtilityPlatformBridge
import app.lawnchair.utility.NativeUtilityRegistry
import app.lawnchair.utility.UtilityShortcutEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

sealed interface NativeUtilitySearchItem {
    val id: String
    val utility: NativeUtilityApp

    data class LaunchApp(
        override val utility: NativeUtilityApp,
    ) : NativeUtilitySearchItem {
        override val id: String = "app:${utility.id}"
    }

    data class PublishedShortcut(
        val entry: UtilityShortcutEntry,
    ) : NativeUtilitySearchItem {
        override val utility: NativeUtilityApp = entry.utility
        override val id: String = "shortcut:${entry.utility.id}:${entry.shortcutId}:${entry.userHandle.hashCode()}"
    }
}

/**
 * Local-only Global Search provider for registered native utility apps and their
 * Android-published dynamic/manifest app shortcuts.
 */
object NativeUtilitySearchProvider : SearchProvider {

    override val id: String = "native_utility"

    override fun search(
        context: Context,
        query: String,
    ): Flow<List<SearchResult>> = flow {
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            emit(emptyList())
            return@flow
        }

        val items = runCatching {
            val installed = NativeUtilityPlatformBridge.getInstalledUtilityPackages(context)
            val matched = NativeUtilityRegistry.matchUtilitiesForQuery(trimmed, installed)
            val results = mutableListOf<SearchResult.NativeUtility>()
            for (utility in matched) {
                results.add(SearchResult.NativeUtility(NativeUtilitySearchItem.LaunchApp(utility)))
                val shortcuts = NativeUtilityPlatformBridge.queryPublishedShortcuts(
                    context = context,
                    utility = utility,
                    maxCount = 3,
                )
                shortcuts.forEach { entry ->
                    results.add(SearchResult.NativeUtility(NativeUtilitySearchItem.PublishedShortcut(entry)))
                }
            }
            results.take(8)
        }.getOrDefault(emptyList())

        emit(items)
    }
}
