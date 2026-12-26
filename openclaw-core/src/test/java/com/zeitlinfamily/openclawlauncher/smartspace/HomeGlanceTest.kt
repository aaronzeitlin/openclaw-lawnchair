package com.zeitlinfamily.openclawlauncher.smartspace

import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaConnectionState
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaEntity
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeAssistantClient
import com.zeitlinfamily.openclawlauncher.data.openclaw.MessageRole
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawMessage
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeGlanceTest {
    private val live = HaConnectionState(HaConnectionStatus.CONNECTED)
    private val garage = HaEntity("binary_sensor.garage_door_1", "on", "Garage Door 1")
    private val worker = OpenClawSession("agent:owner:subagent:task", "run", "owner", label = "Private topic")
    private val resultRow = OpenClawMessage("row", MessageRole.ASSISTANT, "Private result", 123, messageId = "row")

    @Test
    fun nightUsesPacificTimeAcrossMidnightAndDaylightSavings() {
        assertFalse(isLate(Instant.parse("2026-12-27T05:59:59Z")))
        assertTrue(isLate(Instant.parse("2026-12-27T06:00:00Z")))
        assertTrue(isLate(Instant.parse("2026-12-27T13:59:59Z")))
        assertFalse(isLate(Instant.parse("2026-12-27T14:00:00Z")))
        assertTrue(isLate(Instant.parse("2026-07-01T05:00:00Z")))
    }

    @Test
    fun onlyFreshUnambiguousGarageOneGetsAnAccent() {
        val group = HaEntity("group.exterior_doors", "off", "Exterior", groupMembers = listOf("binary_sensor.back"))
        fun summary(vararg entities: HaEntity) =
            HomeAssistantClient.computeSummary((listOf(group) + entities).associateBy { it.entityId })
        val cover = HaEntity("cover.garage_door_1", "open", "Garage Door 1")
        assertTrue(glanceHome(live, summary(garage), true).garageOpenLate)
        assertFalse(glanceHome(live.copy(isDemoMode = true), summary(garage), true).garageOpenLate)
        assertTrue(glanceHome(live, summary(cover), true).garageOpenLate)
        assertEquals(listOf(garage), summary(garage, cover).openDoors)
        assertFalse(glanceHome(live, summary(garage), false).garageOpenLate)
        assertFalse(glanceHome(live, summary(garage.copy(state = "off")), true).garageOpenLate)
        assertFalse(glanceHome(live, summary(garage, cover.copy(state = "closing")), true).garageOpenLate)
        assertFalse(glanceHome(live, summary(garage.copy(state = "unavailable")), true).garageOpenLate)
        assertFalse(glanceHome(live, summary(HaEntity("cover.garage_door_10", "open", "Garage Door 10")), true).garageOpenLate)
        assertEquals(GlanceHome(), glanceHome(HaConnectionState(HaConnectionStatus.CONNECTING), summary(garage), true))
    }

    @Test
    fun successfulTaskOpensExactSessionAndClearsOnlyOnRead() {
        val glance = HomeGlance()
        glance.completed(worker, resultRow)
        val result = glance.results.value.single()
        assertFalse(result.toString().contains("Private"))
        assertNull(glance.request(result, listOf(worker.copy(sessionId = "replacement"))))
        val renamed = worker.copy(label = "Changed")
        assertEquals(renamed, glance.request(result, listOf(renamed)))
        val target = glance.results.value.single()
        assertTrue(target.requested)
        assertFalse(target.matches(resultRow.copy(id = "different")))
        assertTrue(target.matches(resultRow))
        glance.markRead(target)
        assertTrue(glance.results.value.isEmpty())
        assertNull(glance.request(target, listOf(worker)))
    }

    @Test
    fun liveAssistantResultsOnlyAndUnreadStateIsAccountScoped() {
        val glance = HomeGlance()
        glance.completed(worker, resultRow.copy(role = MessageRole.SYSTEM))
        glance.completed(worker, resultRow.copy(role = MessageRole.TOOL))
        glance.completed(worker, resultRow.copy(isStreaming = true))
        glance.completed(worker.copy(key = "agent:owner:telegram:123"), resultRow)
        assertTrue(glance.results.value.isEmpty())
        glance.completed(worker, resultRow)
        val first = glance.results.value.single()
        glance.completed(worker, resultRow.copy(id = "new", timestampMs = 333, messageId = null))
        glance.markRead(first)
        assertTrue(glance.results.value.single().matches(resultRow.copy(id = "canonical", timestampMs = 333)))
        glance.completed(worker.copy(key = "agent:owner:dashboard:chat"), resultRow)
        assertEquals(2, glance.results.value.size)
        glance.clear()
        assertTrue(glance.results.value.isEmpty())
    }
}
