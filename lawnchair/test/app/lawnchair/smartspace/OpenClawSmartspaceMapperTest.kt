package app.lawnchair.smartspace

import app.lawnchair.smartspace.provider.OpenClawSmartspaceCardKind
import app.lawnchair.smartspace.provider.OpenClawSmartspaceMapper
import app.lawnchair.smartspace.provider.OpenClawSmartspaceSnapshot
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaEntity
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeSummary
import com.zeitlinfamily.openclawlauncher.data.openclaw.ExecApprovalRequest
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAgent
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession
import com.zeitlinfamily.openclawlauncher.data.tmux.TmuxConnectionState
import com.zeitlinfamily.openclawlauncher.data.tmux.TmuxConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.tmux.TmuxWindow
import com.zeitlinfamily.openclawlauncher.data.update.UpdateManifest
import com.zeitlinfamily.openclawlauncher.data.update.UpdateState
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawDeckTab
import com.zeitlinfamily.openclawlauncher.smartspace.GlanceResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenClawSmartspaceMapperTest {

    @Test
    fun map_emptySnapshot_returnsNoCards() {
        val cards = OpenClawSmartspaceMapper.map(OpenClawSmartspaceSnapshot())
        assertTrue(cards.isEmpty())
    }

    @Test
    fun map_pendingApprovals_useGenericCopyAndHideCommands() {
        val single = OpenClawSmartspaceMapper.map(
            OpenClawSmartspaceSnapshot(
                pendingApprovals = listOf(
                    ExecApprovalRequest(
                        id = "req-1",
                        command = "rm -rf /tmp/build-cache && ./gradlew assembleDebug",
                    ),
                ),
            ),
        )
        assertEquals(1, single.size)
        assertEquals(OpenClawSmartspaceCardKind.PENDING_APPROVAL, single[0].kind)
        assertEquals("1 approval", single[0].title)
        assertEquals("Tap to review", single[0].subtitle)
        assertEquals(OpenClawDeckTab.OPENCLAW, single[0].targetTab)
        assertEquals(OpenClawSmartspaceMapper.SCORE_PENDING_APPROVAL, single[0].score)

        val plural = OpenClawSmartspaceMapper.map(
            OpenClawSmartspaceSnapshot(
                pendingApprovals = listOf(
                    ExecApprovalRequest(id = "req-1", kind = "tool", command = "deploy\n  prod"),
                    ExecApprovalRequest(id = "req-2", command = "git push"),
                ),
            ),
        )
        assertEquals(1, plural.size)
        assertEquals("2 approvals", plural[0].title)
        assertEquals("Tap to review", plural[0].subtitle)
        assertEquals(OpenClawDeckTab.OPENCLAW, plural[0].targetTab)

        val fallback = OpenClawSmartspaceMapper.map(
            OpenClawSmartspaceSnapshot(
                pendingApprovals = listOf(
                    ExecApprovalRequest(id = "req-3", kind = "", command = "   "),
                ),
            ),
        )
        assertEquals("Tap to review", fallback[0].subtitle)
    }

    @Test
    fun map_lateGarageOpensSecurityBeforeRoutineCards() {
        val cards = OpenClawSmartspaceMapper.map(
            OpenClawSmartspaceSnapshot(
                garageOpenLate = true,
                result = GlanceResult("session", "private-session", "private-row", null),
                pendingApprovals = listOf(ExecApprovalRequest(id = "req-1", command = "private")),
                haSummary = HomeSummary(openDoors = listOf(HaEntity("cover.garage_door_1", "open", "Garage Door 1"))),
            ),
        )
        assertEquals(3, cards.size)
        assertEquals("Garage 1 open", cards.first().title)
        assertEquals(OpenClawDeckTab.HOME_ASSISTANT, cards.first().targetTab)
        assertEquals(OpenClawSmartspaceCardKind.PENDING_APPROVAL, cards[1].kind)
        assertEquals("Task complete", cards.last().title)
        assertEquals(OpenClawDeckTab.OPENCLAW, cards.last().targetTab)
        assertEquals("session", cards.last().result?.key)
    }

    @Test
    fun map_activeStream_resolvesAgentNameAndIgnoresBlankStreams() {
        val blankOnly = OpenClawSmartspaceMapper.map(
            OpenClawSmartspaceSnapshot(
                streamingBySession = mapOf("sess-1" to "   \n  "),
            ),
        )
        assertTrue(blankOnly.isEmpty())

        val withAgent = OpenClawSmartspaceMapper.map(
            OpenClawSmartspaceSnapshot(
                streamingBySession = mapOf("sess-1" to "Checking cluster status..."),
                sessions = listOf(OpenClawSession(key = "sess-1", agentId = "owner", sessionId = "current")),
                agents = listOf(OpenClawAgent(id = "owner", displayName = "Space Ghost")),
            ),
        )
        assertEquals(1, withAgent.size)
        assertEquals(OpenClawSmartspaceCardKind.ACTIVE_STREAM, withAgent[0].kind)
        assertEquals("Space Ghost", withAgent[0].title)
        assertEquals("Working…", withAgent[0].subtitle)
        assertEquals(OpenClawDeckTab.OPENCLAW, withAgent[0].targetTab)

        val target = requireNotNull(withAgent.single().conversation)
        val matched = OpenClawSession(key = "sess-1", agentId = "owner", sessionId = "current")
        assertEquals(matched, target.sessionIn(listOf(matched)))
        assertEquals(null, target.sessionIn(listOf(matched.copy(sessionId = "replacement"))))
        assertEquals(null, target.sessionIn(listOf(matched.copy(agentId = "guest"))))

        val fallbackSubtitle = OpenClawSmartspaceMapper.map(
            OpenClawSmartspaceSnapshot(
                streamingBySession = mapOf("sess-unknown" to "Working..."),
                sessions = listOf(OpenClawSession(key = "sess-unknown", agentId = "guest", label = "Private chat")),
            ),
        )
        assertEquals(1, fallbackSubtitle.size)
        assertEquals("OpenClaw", fallbackSubtitle.single().title)
        assertEquals(null, fallbackSubtitle.single().conversation)
        assertEquals("Working…", fallbackSubtitle[0].subtitle)
        assertEquals(OpenClawDeckTab.OPENCLAW, fallbackSubtitle[0].targetTab)
    }

    @Test
    fun activeStreamSkipsOtherProfilesAndNeverShowsPrivateContent() {
        val snapshot = OpenClawSmartspaceSnapshot(
            sessions = listOf(
                OpenClawSession("hidden", "private", "parent"),
                OpenClawSession("current", "current-id", "owner", label = "Private chat"),
            ),
            agents = listOf(OpenClawAgent(id = "owner", displayName = "Space Ghost")),
            streamingBySession = mapOf("hidden" to "private reply", "current" to "Typing…"),
        )
        val card = OpenClawSmartspaceMapper.map(snapshot).single()
        assertEquals("Space Ghost", card.title)
        assertEquals("Typing…", card.subtitle)
        assertEquals("current", card.conversation?.key)
        assertTrue(OpenClawSmartspaceMapper.map(snapshot.copy(sessions = snapshot.sessions.take(1))).isEmpty())
    }

    @Test
    fun map_homeAssistantAttentionAlerts_formatsSinglePluralAndCombined() {
        val garageDoor = HaEntity(
            entityId = "cover.garage_door",
            state = "open",
            friendlyName = "Garage Door",
        )
        val patioDoor = HaEntity(
            entityId = "binary_sensor.patio_door",
            state = "on",
            friendlyName = "Patio Door",
        )
        val frontLock = HaEntity(
            entityId = "lock.front_door",
            state = "unlocked",
            friendlyName = "Front Door",
        )
        val sensorBattery = HaEntity(
            entityId = "sensor.motion_battery",
            state = "8",
            friendlyName = "Hall Motion",
        )

        val singleDoor = OpenClawSmartspaceMapper.map(
            OpenClawSmartspaceSnapshot(
                haSummary = HomeSummary(openDoors = listOf(garageDoor)),
            ),
        )
        assertEquals(1, singleDoor.size)
        assertEquals(OpenClawSmartspaceCardKind.HOME_ATTENTION, singleDoor[0].kind)
        assertEquals("Garage Door", singleDoor[0].title)
        assertEquals("Open", singleDoor[0].subtitle)
        assertEquals(OpenClawDeckTab.HOME_ASSISTANT, singleDoor[0].targetTab)

        val multiDoors = OpenClawSmartspaceMapper.map(
            OpenClawSmartspaceSnapshot(
                haSummary = HomeSummary(openDoors = listOf(garageDoor, patioDoor)),
            ),
        )
        assertEquals("2 doors open", multiDoors[0].title)

        val combined = OpenClawSmartspaceMapper.map(
            OpenClawSmartspaceSnapshot(
                haSummary = HomeSummary(
                    openDoors = listOf(garageDoor),
                    unlockedLocks = listOf(frontLock),
                    lowBatteries = listOf(sensorBattery),
                ),
            ),
        )
        assertEquals(1, combined.size)
        assertEquals("Garage Door", combined[0].title)
        assertEquals("Open · 2 more", combined[0].subtitle)
        assertEquals(OpenClawDeckTab.HOME_ASSISTANT, combined[0].targetTab)
    }

    @Test
    fun map_tmuxCard_shownOnlyWhenConnectedLiveAndNoHigherAlerts() {
        val connectedLive = TmuxConnectionState(
            status = TmuxConnectionStatus.CONNECTED,
            hostLabel = "nacho-idea",
            isDemoMode = false,
        )
        val windows = listOf(
            TmuxWindow(sessionName = "desk", windowIndex = 0, windowName = "shell", paneId = "%0", active = false),
            TmuxWindow(sessionName = "desk", windowIndex = 1, windowName = "claude", paneId = "%1", active = true),
        )

        val liveCards = OpenClawSmartspaceMapper.map(
            OpenClawSmartspaceSnapshot(
                tmuxConnection = connectedLive,
                tmuxWindows = windows,
                isDemoMode = false,
            ),
        )
        assertEquals(1, liveCards.size)
        assertEquals(OpenClawSmartspaceCardKind.TMUX_LIVE, liveCards[0].kind)
        assertEquals("tmux · nacho-idea", liveCards[0].title)
        assertEquals("2 windows", liveCards[0].subtitle)
        assertEquals(OpenClawDeckTab.TMUX, liveCards[0].targetTab)

        val demoConfigCards = OpenClawSmartspaceMapper.map(
            OpenClawSmartspaceSnapshot(
                tmuxConnection = connectedLive,
                tmuxWindows = windows,
                isDemoMode = true,
            ),
        )
        assertTrue(demoConfigCards.isEmpty())

        val demoTmuxCards = OpenClawSmartspaceMapper.map(
            OpenClawSmartspaceSnapshot(
                tmuxConnection = connectedLive.copy(isDemoMode = true),
                tmuxWindows = windows,
                isDemoMode = false,
            ),
        )
        assertTrue(demoTmuxCards.isEmpty())

        val disconnectedCards = OpenClawSmartspaceMapper.map(
            OpenClawSmartspaceSnapshot(
                tmuxConnection = connectedLive.copy(status = TmuxConnectionStatus.DISCONNECTED),
                tmuxWindows = windows,
            ),
        )
        assertTrue(disconnectedCards.isEmpty())
    }

    @Test
    fun map_priorityOrdering_placesApprovalsThenStreamThenHaThenOtaAndSuppressesTmux() {
        val snapshot = OpenClawSmartspaceSnapshot(
            pendingApprovals = listOf(ExecApprovalRequest(id = "req-1", command = "kubectl apply")),
            streamingBySession = mapOf("sess-1" to "Drafting summary..."),
            sessions = listOf(OpenClawSession(key = "sess-1", agentId = "moltar")),
            agents = listOf(OpenClawAgent(id = "moltar", displayName = "Moltar")),
            haSummary = HomeSummary(
                lightsOnCount = 3,
                unlockedLocks = listOf(
                    HaEntity(entityId = "lock.front_door", state = "unlocked", friendlyName = "Front Door"),
                ),
            ),
            tmuxConnection = TmuxConnectionState(
                status = TmuxConnectionStatus.CONNECTED,
                hostLabel = "nacho-idea",
                isDemoMode = false,
            ),
            tmuxWindows = listOf(
                TmuxWindow(sessionName = "desk", windowIndex = 0, windowName = "main", paneId = "%0", active = true),
            ),
            updateState = UpdateState.Available(
                UpdateManifest(versionCode = 200, versionName = "1.2.3", apkUrl = "https://example.invalid/app.apk"),
            ),
            isDemoMode = false,
        )

        val cards = OpenClawSmartspaceMapper.map(snapshot)
        assertEquals(
            listOf(
                OpenClawSmartspaceCardKind.PENDING_APPROVAL,
                OpenClawSmartspaceCardKind.ACTIVE_STREAM,
                OpenClawSmartspaceCardKind.HOME_ATTENTION,
                OpenClawSmartspaceCardKind.OTA_UPDATE,
            ),
            cards.map { it.kind },
        )
        assertEquals(
            listOf(
                OpenClawDeckTab.OPENCLAW,
                OpenClawDeckTab.OPENCLAW,
                OpenClawDeckTab.HOME_ASSISTANT,
                OpenClawDeckTab.OPENCLAW,
            ),
            cards.map { it.targetTab },
        )
        assertTrue(cards[0].score > cards[1].score)
        assertTrue(cards[1].score > cards[2].score)
        assertTrue(cards[2].score > cards[3].score)
        assertEquals("Build 200", cards[3].title)
        assertEquals("View update", cards[3].subtitle)
    }

    @Test
    fun map_householdGlance_shownOnlyWithoutAttentionAlerts() {
        val glanceOnly = OpenClawSmartspaceMapper.map(
            OpenClawSmartspaceSnapshot(
                haSummary = HomeSummary(
                    lightsOnCount = 1,
                    dinnerSummary = "Tacos",
                    primaryClimate = HaEntity(
                        entityId = "climate.main",
                        state = "heat",
                        friendlyName = "Thermostat",
                        currentTemp = 71.0,
                    ),
                ),
            ),
        )
        assertEquals(1, glanceOnly.size)
        assertEquals(OpenClawSmartspaceCardKind.HOUSEHOLD_GLANCE, glanceOnly[0].kind)
        assertEquals("1 light on · 71°", glanceOnly[0].title)
        assertEquals("Tacos", glanceOnly[0].subtitle)
        assertEquals(OpenClawDeckTab.HOME_ASSISTANT, glanceOnly[0].targetTab)
    }
}
