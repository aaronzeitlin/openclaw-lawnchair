package com.zeitlinfamily.openclawlauncher.search

import com.zeitlinfamily.openclawlauncher.model.LauncherAppRef
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HOUSE_GOODNIGHT
import com.zeitlinfamily.openclawlauncher.data.openclaw.isWorker

/**
 * Pure Kotlin fuzzy/subsequence matcher shared by universal search and App Drawer filtering.
 *
 * Score tiers (higher is better):
 * - Exact match: 120
 * - Prefix match: 100
 * - Word-boundary prefix match: 85
 * - Substring match: 70
 * - Subsequence / fuzzy match (e.g. "gcl" -> "Google Calendar"): 40..65
 */
object FuzzyMatcher {
    fun scoreMatch(query: String, candidate: String): Int? {
        val q = query.trim().lowercase()
        val c = candidate.trim().lowercase()
        if (q.isEmpty() || c.isEmpty()) return null

        if (c == q) return 120
        if (c.startsWith(q)) return 100
        if (matchesWordPrefix(q, c)) return 85
        if (c.contains(q)) return 70
        if (q.length >= 2) {
            return scoreSubsequence(q, candidate.trim(), c)
        }
        return null
    }

    fun filterAndRankApps(apps: List<LauncherAppRef>, rawQuery: String): List<LauncherAppRef> {
        val q = rawQuery.trim()
        if (q.isEmpty()) return apps
        return apps.mapNotNull { app ->
            val score = scoreMatch(q, app.label) ?: return@mapNotNull null
            app to score
        }
            .sortedWith(
                compareByDescending<Pair<LauncherAppRef, Int>> { it.second }
                    .thenBy { it.first.label.lowercase() }
            )
            .map { it.first }
    }

    private fun matchesWordPrefix(q: String, c: String): Boolean {
        var i = 0
        while (i < c.length) {
            val isBoundary = i == 0 || !c[i - 1].isLetterOrDigit()
            if (isBoundary && c.startsWith(q, startIndex = i)) {
                return true
            }
            i++
        }
        return false
    }

    private fun scoreSubsequence(q: String, original: String, lower: String): Int? {
        var qi = 0
        var firstMatch = -1
        var lastMatch = -1
        var boundaryHits = 0
        var consecutiveHits = 0
        var prevMatchIdx = -2

        for (ci in lower.indices) {
            if (lower[ci] == q[qi]) {
                if (firstMatch < 0) firstMatch = ci
                lastMatch = ci
                val isBoundary = ci == 0 ||
                    !lower[ci - 1].isLetterOrDigit() ||
                    (original[ci].isUpperCase() && !original[ci - 1].isUpperCase())
                if (isBoundary) boundaryHits++
                if (ci == prevMatchIdx + 1) consecutiveHits++
                prevMatchIdx = ci
                qi++
                if (qi == q.length) break
            }
        }
        if (qi < q.length) return null

        val span = (lastMatch - firstMatch + 1).coerceAtLeast(q.length)
        val compactness = (q.length * 10) / span // 1..10
        val boundaryBonus = (boundaryHits * 4).coerceAtMost(12)
        val consecutiveBonus = (consecutiveHits * 2).coerceAtMost(8)
        return (35 + compactness + boundaryBonus + consecutiveBonus).coerceIn(40, 65)
    }
}

/**
 * Pluggable unified search engine modeled after Lawnchair's `search/algorithms/` pattern.
 * Ranks installed Android apps, Home Assistant controls, OpenClaw residents, and tmux windows.
 */
class SearchEngine(
    private val providers: List<SearchProvider> = defaultProviders()
) {
    fun search(rawQuery: String, index: SearchIndex, limit: Int = 6): List<SearchResult> {
        val query = rawQuery.trim()
        if (query.length < 2 || query.startsWith("/")) return emptyList()
        return providers
            .flatMap { it.search(query, index) }
            .sortedWith(
                compareByDescending<SearchResult> { it.score }
                    .thenBy { it.label.lowercase() }
            )
            .take(limit)
    }

    companion object {
        fun defaultProviders(): List<SearchProvider> = listOf(
            InstalledAppsSearchProvider(),
            OpenClawAgentSearchProvider(),
            HomeAssistantEntitySearchProvider(),
            TmuxWindowSearchProvider()
        )
    }
}

class InstalledAppsSearchProvider : SearchProvider {
    override fun search(query: String, index: SearchIndex): List<SearchResult> {
        if (query.startsWith("@")) return emptyList()
        return index.apps.mapNotNull { app ->
            val score = FuzzyMatcher.scoreMatch(query, app.label) ?: return@mapNotNull null
            SearchResult.App(app, score = score)
        }
    }
}

class OpenClawAgentSearchProvider : SearchProvider {
    override fun search(query: String, index: SearchIndex): List<SearchResult> {
        val clean = query.removePrefix("@")
        if (clean.isEmpty()) return emptyList()
        val boost = if (query.startsWith("@")) 30 else 0
        return index.agents.filterNot { it.isWorker }.mapNotNull { agent ->
            val baseScore = when {
                agent.shortHandle.startsWith(clean, ignoreCase = true) -> 95
                agent.displayName.startsWith(clean, ignoreCase = true) -> 90
                agent.displayName.contains(clean, ignoreCase = true) -> 60
                else -> maxOf(
                    FuzzyMatcher.scoreMatch(clean, agent.shortHandle) ?: 0,
                    FuzzyMatcher.scoreMatch(clean, agent.displayName) ?: 0
                ).takeIf { it > 0 }?.coerceAtMost(55)
            }
            baseScore?.let { SearchResult.Agent(agent, score = it + boost) }
        }
    }
}

class HomeAssistantEntitySearchProvider : SearchProvider {
    override fun search(query: String, index: SearchIndex): List<SearchResult> {
        if (query.startsWith("@")) return emptyList()
        return index.entities
            .filter { it.isControllable && it.entityId != HOUSE_GOODNIGHT }
            .mapNotNull { entity ->
                val score = when {
                    entity.friendlyName.startsWith(query, ignoreCase = true) -> 85
                    entity.friendlyName.contains(query, ignoreCase = true) ||
                        entity.areaName?.contains(query, ignoreCase = true) == true -> 55
                    else -> maxOf(
                        FuzzyMatcher.scoreMatch(query, entity.friendlyName) ?: 0,
                        entity.areaName?.let { FuzzyMatcher.scoreMatch(query, it) } ?: 0
                    ).takeIf { it > 0 }?.coerceAtMost(50)
                }
                score?.let { SearchResult.HomeEntity(entity, score = it) }
            }
    }
}

class TmuxWindowSearchProvider : SearchProvider {
    override fun search(query: String, index: SearchIndex): List<SearchResult> {
        if (query.startsWith("@")) return emptyList()
        return index.tmuxWindows.mapNotNull { win ->
            val score = when {
                win.windowName.startsWith(query, ignoreCase = true) ||
                    win.target.startsWith(query, ignoreCase = true) -> 80
                win.windowName.contains(query, ignoreCase = true) ||
                    win.command.contains(query, ignoreCase = true) -> 50
                else -> maxOf(
                    FuzzyMatcher.scoreMatch(query, win.windowName) ?: 0,
                    FuzzyMatcher.scoreMatch(query, win.command) ?: 0
                ).takeIf { it > 0 }?.coerceAtMost(45)
            }
            score?.let { SearchResult.Tmux(win, score = it) }
        }
    }
}
