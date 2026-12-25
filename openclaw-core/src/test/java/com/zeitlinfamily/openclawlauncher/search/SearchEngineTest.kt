package com.zeitlinfamily.openclawlauncher.search

import com.zeitlinfamily.openclawlauncher.model.LauncherAppRef
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaEntity
import com.zeitlinfamily.openclawlauncher.data.openclaw.HouseholdRoster
import com.zeitlinfamily.openclawlauncher.data.tmux.TmuxWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchEngineTest {

    private val index = SearchIndex(
        apps = listOf(
            LauncherAppRef("Camera", "com.android.camera", "Main"),
            LauncherAppRef("Calendar", "com.android.calendar", "Main"),
            LauncherAppRef("Google Calendar", "com.google.android.calendar", "Main"),
            LauncherAppRef("YouTube", "com.google.android.youtube", "Main"),
            LauncherAppRef("Home Assistant", "io.homeassistant.companion.android", "Main")
        ),
        entities = listOf(
            HaEntity("light.kitchen", "off", "Kitchen Lights", areaName = "Kitchen"),
            HaEntity("sensor.temp", "70", "Temp")
        ),
        agents = HouseholdRoster.defaultAgents,
        tmuxWindows = listOf(
            TmuxWindow("desk", 2, "claude", "%2", command = "claude")
        )
    )

    @Test
    fun ranksAppsEntitiesAgentsAndTmuxWindows() {
        val engine = SearchEngine()

        val appMatches = engine.search("cam", index)
        assertTrue(appMatches.first() is SearchResult.App)
        assertEquals("Camera", appMatches.first().label)

        val agentMatches = engine.search("@ros", index)
        assertTrue(agentMatches.first() is SearchResult.Agent)
        assertEquals("@Rosie", agentMatches.first().label)

        val haMatches = engine.search("kit", index)
        assertTrue(haMatches.any { it is SearchResult.HomeEntity && it.entity.entityId == "light.kitchen" })

        val tmuxMatches = engine.search("clau", index)
        assertTrue(tmuxMatches.any { it is SearchResult.Tmux && it.window.target == "desk:2" })
    }

    @Test
    fun fuzzyMatcherScoresExactPrefixWordPrefixSubstringAndSubsequenceInOrder() {
        val exact = FuzzyMatcher.scoreMatch("camera", "Camera")
        val prefix = FuzzyMatcher.scoreMatch("cam", "Camera")
        val wordPrefix = FuzzyMatcher.scoreMatch("cal", "Google Calendar")
        val substring = FuzzyMatcher.scoreMatch("mera", "Camera")
        val subsequence = FuzzyMatcher.scoreMatch("gcl", "Google Calendar")

        assertNotNull(exact)
        assertNotNull(prefix)
        assertNotNull(wordPrefix)
        assertNotNull(substring)
        assertNotNull(subsequence)

        assertTrue(exact!! > prefix!!)
        assertTrue(prefix > wordPrefix!!)
        assertTrue(wordPrefix > substring!!)
        assertTrue(substring > subsequence!!)
        assertNull(FuzzyMatcher.scoreMatch("xyz", "Camera"))
    }

    @Test
    fun fuzzySubsequenceMatchesAppsAndRanksBestMatchFirst() {
        val engine = SearchEngine()

        val gclMatches = engine.search("gcl", index)
        assertTrue(gclMatches.any { it is SearchResult.App && it.app.label == "Google Calendar" })

        val ytbMatches = engine.search("ytb", index)
        assertTrue(ytbMatches.first() is SearchResult.App)
        assertEquals("YouTube", ytbMatches.first().label)

        val drawerFiltered = FuzzyMatcher.filterAndRankApps(index.apps, "cal")
        assertEquals("Calendar", drawerFiltered.first().label)
        assertEquals("Google Calendar", drawerFiltered[1].label)

        val drawerFuzzy = FuzzyMatcher.filterAndRankApps(index.apps, "ha")
        assertEquals("Home Assistant", drawerFuzzy.first().label)
    }

    @Test
    fun fuzzyMatchesAgentsEntitiesAndTmuxWindows() {
        val engine = SearchEngine()

        val haFuzzy = engine.search("ktl", index)
        assertTrue(haFuzzy.any { it is SearchResult.HomeEntity && it.entity.entityId == "light.kitchen" })

        val tmuxFuzzy = engine.search("cld", index)
        assertTrue(tmuxFuzzy.any { it is SearchResult.Tmux && it.window.target == "desk:2" })
    }
}
