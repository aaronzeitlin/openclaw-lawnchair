package app.lawnchair.smartspace.provider

import android.content.Context
import android.graphics.drawable.Icon
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import app.lawnchair.LawnchairLauncher
import app.lawnchair.smartspace.model.SmartspaceAction
import app.lawnchair.smartspace.model.SmartspaceTarget
import com.android.launcher3.R
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaFilterCategory
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeSummary
import com.zeitlinfamily.openclawlauncher.data.openclaw.ExecApprovalRequest
import com.zeitlinfamily.openclawlauncher.data.openclaw.GatewayConnectionState
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAgent
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession
import com.zeitlinfamily.openclawlauncher.data.tmux.TmuxConnectionState
import com.zeitlinfamily.openclawlauncher.data.tmux.TmuxConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.tmux.TmuxWindow
import com.zeitlinfamily.openclawlauncher.data.update.UpdateState
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawDeckTab
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import com.zeitlinfamily.openclawlauncher.smartspace.GlanceHome
import com.zeitlinfamily.openclawlauncher.smartspace.GlanceResult
import com.zeitlinfamily.openclawlauncher.smartspace.glanceHome
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

enum class OpenClawSmartspaceCardKind {
    LATE_GARAGE,
    TASK_COMPLETE,
    PENDING_APPROVAL,
    ACTIVE_STREAM,
    HOME_ATTENTION,
    OTA_UPDATE,
    TMUX_LIVE,
    HOUSEHOLD_GLANCE,
}

data class OpenClawSmartspaceSnapshot(
    val pendingApprovals: List<ExecApprovalRequest> = emptyList(),
    val streamingBySession: Map<String, String> = emptyMap(),
    val sessions: List<OpenClawSession> = emptyList(),
    val agents: List<OpenClawAgent> = emptyList(),
    val selectedAgentId: String = "",
    val haSummary: HomeSummary = HomeSummary(),
    val openClawConnection: GatewayConnectionState = GatewayConnectionState(),
    val tmuxConnection: TmuxConnectionState = TmuxConnectionState(),
    val tmuxWindows: List<TmuxWindow> = emptyList(),
    val updateState: UpdateState = UpdateState.Idle,
    val isDemoMode: Boolean = false,
    val garageOpenLate: Boolean = false,
    val result: GlanceResult? = null,
)

data class OpenClawSmartspaceCard(
    val id: String,
    val kind: OpenClawSmartspaceCardKind,
    val title: String,
    val subtitle: String?,
    val score: Float,
    val targetTab: OpenClawDeckTab,
    val result: GlanceResult? = null,
)

/**
 * Pure-Kotlin mapper turning a point-in-time [OpenClawSmartspaceSnapshot] into
 * priority-ordered glanceable cards for Lawnchair Smartspace.
 */
object OpenClawSmartspaceMapper {

    const val SCORE_PENDING_APPROVAL = 14f
    const val SCORE_ACTIVE_STREAM = 13f
    const val SCORE_HA_ALERT = 12f
    const val SCORE_OTA_UPDATE = 9f
    const val SCORE_TMUX_LIVE = 4f
    const val SCORE_HOUSEHOLD_GLANCE = 2.5f

    private const val MAX_SUBTITLE_LENGTH = 48
    private const val MAX_TITLE_SEGMENT_LENGTH = 28

    fun map(snapshot: OpenClawSmartspaceSnapshot): List<OpenClawSmartspaceCard> {
        val cards = mutableListOf<OpenClawSmartspaceCard>()

        val approvalCard = buildPendingApprovalCard(snapshot.pendingApprovals)
        if (approvalCard != null) {
            cards.add(approvalCard)
        }

        val streamCard = buildActiveStreamCard(
            streamingBySession = snapshot.streamingBySession,
            sessions = snapshot.sessions,
            agents = snapshot.agents,
            selectedAgentId = snapshot.selectedAgentId,
        )
        if (streamCard != null) {
            cards.add(streamCard)
        }

        val haAlertCard = if (snapshot.garageOpenLate) {
            OpenClawSmartspaceCard(
                id = "openclaw_late_garage",
                kind = OpenClawSmartspaceCardKind.LATE_GARAGE,
                title = "Garage 1 open",
                subtitle = null,
                score = 15f,
                targetTab = OpenClawDeckTab.HOME_ASSISTANT,
            )
        } else {
            buildHomeAttentionCard(snapshot.haSummary)
        }
        if (haAlertCard != null) {
            cards.add(if (snapshot.isDemoMode) haAlertCard.copy(title = "Preview · ${haAlertCard.title}") else haAlertCard)
        }

        snapshot.result?.let { result ->
            cards.add(
                OpenClawSmartspaceCard(
                    id = "openclaw_task_complete",
                    kind = OpenClawSmartspaceCardKind.TASK_COMPLETE,
                    title = "Task complete",
                    subtitle = null,
                    score = 8f,
                    targetTab = OpenClawDeckTab.OPENCLAW,
                    result = result,
                ),
            )
        }

        val updateCard = buildUpdateCard(snapshot.updateState)
        if (updateCard != null) {
            cards.add(updateCard)
        }

        val hasHigherPriorityAlerts = approvalCard != null || streamCard != null || haAlertCard != null
        val tmuxCard = buildTmuxCard(
            tmuxConnection = snapshot.tmuxConnection,
            tmuxWindows = snapshot.tmuxWindows,
            isDemoMode = snapshot.isDemoMode,
            hasHigherPriorityAlerts = hasHigherPriorityAlerts,
        )
        if (tmuxCard != null) {
            cards.add(tmuxCard)
        }

        if (haAlertCard == null) {
            val glanceCard = buildHouseholdGlanceCard(snapshot.haSummary)
            if (glanceCard != null) {
                cards.add(glanceCard)
            }
        }

        return cards.sortedByDescending { it.score }
    }

    private fun buildPendingApprovalCard(
        pendingApprovals: List<ExecApprovalRequest>,
    ): OpenClawSmartspaceCard? {
        if (pendingApprovals.isEmpty()) return null
        val count = pendingApprovals.size
        val title = if (count == 1) {
            "1 OpenClaw approval pending"
        } else {
            "$count OpenClaw approvals pending"
        }
        return OpenClawSmartspaceCard(
            id = "openclaw_pending_approvals",
            kind = OpenClawSmartspaceCardKind.PENDING_APPROVAL,
            title = title,
            subtitle = "Tap to review",
            score = SCORE_PENDING_APPROVAL,
            targetTab = OpenClawDeckTab.OPENCLAW,
        )
    }

    private fun buildActiveStreamCard(
        streamingBySession: Map<String, String>,
        sessions: List<OpenClawSession>,
        agents: List<OpenClawAgent>,
        selectedAgentId: String,
    ): OpenClawSmartspaceCard? {
        val activeEntry = streamingBySession.entries.firstOrNull { it.value.isNotBlank() } ?: return null
        val agentName = resolveStreamingAgentName(
            sessionKey = activeEntry.key,
            sessions = sessions,
            agents = agents,
            selectedAgentId = selectedAgentId,
        )
        return OpenClawSmartspaceCard(
            id = "openclaw_active_stream",
            kind = OpenClawSmartspaceCardKind.ACTIVE_STREAM,
            title = "OpenClaw agent working",
            subtitle = agentName ?: "Tap to view stream",
            score = SCORE_ACTIVE_STREAM,
            targetTab = OpenClawDeckTab.OPENCLAW,
        )
    }

    private fun resolveStreamingAgentName(
        sessionKey: String,
        sessions: List<OpenClawSession>,
        agents: List<OpenClawAgent>,
        selectedAgentId: String,
    ): String? {
        val session = sessions.firstOrNull { it.key == sessionKey }
        val candidateAgentId = session?.agentId?.takeIf { it.isNotBlank() }
            ?: selectedAgentId.takeIf { it.isNotBlank() }

        val matchedAgent = candidateAgentId?.let { id ->
            agents.firstOrNull { it.id.equals(id, ignoreCase = true) }
        }
        if (matchedAgent != null && matchedAgent.displayName.isNotBlank()) {
            return truncate(normalizeSingleLine(matchedAgent.displayName), MAX_SUBTITLE_LENGTH)
        }
        return null
    }

    private fun buildHomeAttentionCard(haSummary: HomeSummary): OpenClawSmartspaceCard? {
        if (!haSummary.hasAttentionAlerts) return null

        val doors = haSummary.openDoors
        val locks = haSummary.unlockedLocks
        val batteries = haSummary.lowBatteries
        val activeCategoryCount = listOf(doors, locks, batteries).count { it.isNotEmpty() }

        val title = if (activeCategoryCount == 1) {
            when {
                doors.size == 1 -> "Open: ${truncate(normalizeSingleLine(doors.first().friendlyName), MAX_TITLE_SEGMENT_LENGTH)}"
                doors.size > 1 -> "${doors.size} doors open"
                locks.size == 1 -> "Unlocked: ${truncate(normalizeSingleLine(locks.first().friendlyName), MAX_TITLE_SEGMENT_LENGTH)}"
                locks.size > 1 -> "${locks.size} locks unlocked"
                batteries.size == 1 -> "Low battery: ${truncate(normalizeSingleLine(batteries.first().friendlyName), MAX_TITLE_SEGMENT_LENGTH)}"
                else -> "${batteries.size} low batteries"
            }
        } else {
            val parts = buildList {
                if (doors.isNotEmpty()) {
                    add(if (doors.size == 1) "1 open door" else "${doors.size} open doors")
                }
                if (locks.isNotEmpty()) {
                    add(if (locks.size == 1) "1 unlocked lock" else "${locks.size} unlocked locks")
                }
                if (batteries.isNotEmpty()) {
                    add(if (batteries.size == 1) "1 low battery" else "${batteries.size} low batteries")
                }
            }
            truncate(parts.joinToString(" · "), MAX_SUBTITLE_LENGTH)
        }

        return OpenClawSmartspaceCard(
            id = "openclaw_ha_attention",
            kind = OpenClawSmartspaceCardKind.HOME_ATTENTION,
            title = title,
            subtitle = "Tap to open Home",
            score = SCORE_HA_ALERT,
            targetTab = OpenClawDeckTab.HOME_ASSISTANT,
        )
    }

    private fun buildUpdateCard(updateState: UpdateState): OpenClawSmartspaceCard? = when (updateState) {
        is UpdateState.Available -> OpenClawSmartspaceCard(
            id = "openclaw_ota_available",
            kind = OpenClawSmartspaceCardKind.OTA_UPDATE,
            title = "Update available · v${updateState.manifest.versionName}",
            subtitle = "Tap to install",
            score = SCORE_OTA_UPDATE,
            targetTab = OpenClawDeckTab.OPENCLAW,
        )

        is UpdateState.Downloading -> OpenClawSmartspaceCard(
            id = "openclaw_ota_downloading",
            kind = OpenClawSmartspaceCardKind.OTA_UPDATE,
            title = "Downloading v${updateState.manifest.versionName}",
            subtitle = "${updateState.progressPct}%",
            score = SCORE_OTA_UPDATE,
            targetTab = OpenClawDeckTab.OPENCLAW,
        )

        is UpdateState.ReadyToInstall -> OpenClawSmartspaceCard(
            id = "openclaw_ota_ready",
            kind = OpenClawSmartspaceCardKind.OTA_UPDATE,
            title = "Ready to install v${updateState.manifest.versionName}",
            subtitle = "Tap to install",
            score = SCORE_OTA_UPDATE,
            targetTab = OpenClawDeckTab.OPENCLAW,
        )

        else -> null
    }

    private fun buildTmuxCard(
        tmuxConnection: TmuxConnectionState,
        tmuxWindows: List<TmuxWindow>,
        isDemoMode: Boolean,
        hasHigherPriorityAlerts: Boolean,
    ): OpenClawSmartspaceCard? {
        if (hasHigherPriorityAlerts) return null
        if (isDemoMode || tmuxConnection.isDemoMode) return null
        if (tmuxConnection.status != TmuxConnectionStatus.CONNECTED) return null

        val host = normalizeSingleLine(tmuxConnection.hostLabel)
        val title = if (host.isNotEmpty()) {
            "tmux · ${truncate(host, MAX_TITLE_SEGMENT_LENGTH)}"
        } else {
            "tmux connected"
        }

        val subtitle = if (tmuxWindows.isNotEmpty()) {
            if (tmuxWindows.size == 1) "1 window" else "${tmuxWindows.size} windows"
        } else {
            "Tap to open terminal"
        }

        return OpenClawSmartspaceCard(
            id = "openclaw_tmux_live",
            kind = OpenClawSmartspaceCardKind.TMUX_LIVE,
            title = title,
            subtitle = subtitle,
            score = SCORE_TMUX_LIVE,
            targetTab = OpenClawDeckTab.TMUX,
        )
    }

    private fun buildHouseholdGlanceCard(haSummary: HomeSummary): OpenClawSmartspaceCard? {
        val parts = buildList {
            if (haSummary.lightsOnCount > 0) {
                add(if (haSummary.lightsOnCount == 1) "1 light on" else "${haSummary.lightsOnCount} lights on")
            }
            haSummary.dinnerSummary?.let(::normalizeSingleLine)?.takeIf { it.isNotEmpty() }?.let { add(it) }
        }
        if (parts.isEmpty()) return null

        val indoorTemp = haSummary.primaryClimate?.currentTemp?.let { "${it.toInt()}°" }
        return OpenClawSmartspaceCard(
            id = "openclaw_household_glance",
            kind = OpenClawSmartspaceCardKind.HOUSEHOLD_GLANCE,
            title = truncate(parts.joinToString(" · "), MAX_SUBTITLE_LENGTH),
            subtitle = indoorTemp,
            score = SCORE_HOUSEHOLD_GLANCE,
            targetTab = OpenClawDeckTab.HOME_ASSISTANT,
        )
    }

    private fun normalizeSingleLine(text: String): String = text.trim().replace(WHITESPACE_REGEX, " ")

    private fun truncate(text: String, maxLength: Int): String {
        if (text.length <= maxLength) return text
        return text.take((maxLength - 1).coerceAtLeast(1)).trimEnd() + "…"
    }

    private val WHITESPACE_REGEX = Regex("\\s+")
}

class OpenClawSmartspaceProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.openclaw_smartspace_provider,
        { enableSmartspaceOpenClaw },
    ) {

    override val internalTargets: Flow<List<SmartspaceTarget>> = flow {
        val runtime = OpenClawRuntime.getInstance(context)
        val openClawStateFlow = combine(
            runtime.pendingApprovals,
            runtime.streamingBySession,
            runtime.sessions,
            runtime.agents,
            runtime.selectedAgentId,
        ) { approvals, streaming, sessions, agents, selectedAgentId ->
            OpenClawSlice(
                pendingApprovals = approvals,
                streamingBySession = streaming,
                sessions = sessions,
                agents = agents,
                selectedAgentId = selectedAgentId,
            )
        }
        val environmentStateFlow = combine(
            runtime.glanceHome(context),
            runtime.openClawConnection,
            runtime.tmuxConnection,
            runtime.tmuxWindows,
            runtime.updateState,
        ) { home, openClawConnection, tmuxConnection, tmuxWindows, updateState ->
            EnvironmentSlice(
                home = home,
                openClawConnection = openClawConnection,
                tmuxConnection = tmuxConnection,
                tmuxWindows = tmuxWindows,
                updateState = updateState,
            )
        }

        emitAll(
            combine(openClawStateFlow, environmentStateFlow, runtime.config, runtime.glance.results) { claw, env, cfg, results ->
                OpenClawSmartspaceMapper.map(
                    OpenClawSmartspaceSnapshot(
                        pendingApprovals = claw.pendingApprovals,
                        streamingBySession = claw.streamingBySession,
                        sessions = claw.sessions,
                        agents = claw.agents,
                        selectedAgentId = claw.selectedAgentId,
                        haSummary = env.home.summary,
                        garageOpenLate = env.home.garageOpenLate,
                        result = results.firstOrNull { it.sessionIn(claw.sessions) != null },
                        openClawConnection = env.openClawConnection,
                        tmuxConnection = env.tmuxConnection,
                        tmuxWindows = env.tmuxWindows,
                        updateState = env.updateState,
                        isDemoMode = cfg.demoMode,
                    ),
                )
            }
                .distinctUntilChanged()
                .map { cards ->
                    cards.map { card ->
                        toSmartspaceTarget(runtime, card)
                    }
                },
        )
    }.catch {
        emit(emptyList())
    }

    private fun toSmartspaceTarget(
        runtime: OpenClawRuntime,
        card: OpenClawSmartspaceCard,
    ): SmartspaceTarget {
        val iconRes = when (card.kind) {
            OpenClawSmartspaceCardKind.LATE_GARAGE,
            OpenClawSmartspaceCardKind.TASK_COMPLETE,
            -> null

            OpenClawSmartspaceCardKind.PENDING_APPROVAL -> R.drawable.ic_warning

            OpenClawSmartspaceCardKind.ACTIVE_STREAM -> R.drawable.ic_smartspace

            OpenClawSmartspaceCardKind.HOME_ATTENTION -> R.drawable.ic_warning

            OpenClawSmartspaceCardKind.OTA_UPDATE -> R.drawable.info_24px

            OpenClawSmartspaceCardKind.TMUX_LIVE -> R.drawable.info_24px

            OpenClawSmartspaceCardKind.HOUSEHOLD_GLANCE -> R.drawable.ic_home_screen
        }
        val featureType = when (card.kind) {
            OpenClawSmartspaceCardKind.LATE_GARAGE,
            OpenClawSmartspaceCardKind.PENDING_APPROVAL,
            OpenClawSmartspaceCardKind.HOME_ATTENTION,
            -> SmartspaceTarget.FeatureType.FEATURE_SAFETY_CHECK

            else -> SmartspaceTarget.FeatureType.FEATURE_TIPS
        }
        val clickHandler = View.OnClickListener {
            when (card.kind) {
                OpenClawSmartspaceCardKind.OTA_UPDATE -> handleUpdateTap(runtime)

                OpenClawSmartspaceCardKind.TASK_COMPLETE -> {
                    val result = card.result ?: return@OnClickListener
                    val session = runtime.glance.request(result, runtime.sessions.value) ?: return@OnClickListener
                    runtime.selectSession(session)
                    openDeck(runtime, card.targetTab)
                }

                OpenClawSmartspaceCardKind.LATE_GARAGE -> {
                    runtime.setHaFilter(HaFilterCategory.SECURITY)
                    openDeck(runtime, card.targetTab)
                }

                else -> openDeck(runtime, card.targetTab)
            }
        }
        val accent = when (card.kind) {
            OpenClawSmartspaceCardKind.LATE_GARAGE -> 0xFFFFB74D.toInt()
            OpenClawSmartspaceCardKind.TASK_COMPLETE -> 0xFF38BDF8.toInt()
            else -> null
        }

        return SmartspaceTarget(
            id = card.id,
            headerAction = SmartspaceAction(
                id = "${card.id}_action",
                icon = iconRes?.let { Icon.createWithResource(context, it) },
                title = if (accent == null) {
                    card.title
                } else {
                    SpannableString("•  ${card.title}").apply {
                        setSpan(ForegroundColorSpan(accent), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                },
                subtitle = card.subtitle,
                onClick = clickHandler,
            ),
            score = card.score,
            featureType = featureType,
        )
    }

    private fun openDeck(runtime: OpenClawRuntime, tab: OpenClawDeckTab) {
        runtime.selectDeckTab(tab)
        LawnchairLauncher.instance?.openOpenClawDeck(tab)
    }

    private fun handleUpdateTap(runtime: OpenClawRuntime) {
        when (val state = runtime.updateState.value) {
            is UpdateState.Available -> runtime.downloadAndInstallUpdate(context, state.manifest)
            is UpdateState.ReadyToInstall -> runtime.installDownloadedUpdate(context, state.apkFile)
            else -> openDeck(runtime, OpenClawDeckTab.OPENCLAW)
        }
    }

    private data class OpenClawSlice(
        val pendingApprovals: List<ExecApprovalRequest>,
        val streamingBySession: Map<String, String>,
        val sessions: List<OpenClawSession>,
        val agents: List<OpenClawAgent>,
        val selectedAgentId: String,
    )

    private data class EnvironmentSlice(
        val home: GlanceHome,
        val openClawConnection: GatewayConnectionState,
        val tmuxConnection: TmuxConnectionState,
        val tmuxWindows: List<TmuxWindow>,
        val updateState: UpdateState,
    )
}
