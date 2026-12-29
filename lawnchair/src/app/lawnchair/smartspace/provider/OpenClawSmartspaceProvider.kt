package app.lawnchair.smartspace.provider

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import app.lawnchair.launcherNullable
import app.lawnchair.smartspace.model.SmartspaceAction
import app.lawnchair.smartspace.model.SmartspaceTarget
import app.lawnchair.storage.StoragePressure
import app.lawnchair.ui.preferences.PreferenceActivity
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
import com.zeitlinfamily.openclawlauncher.smartspace.GlanceConversation
import com.zeitlinfamily.openclawlauncher.smartspace.GlanceHome
import com.zeitlinfamily.openclawlauncher.smartspace.GlanceResult
import com.zeitlinfamily.openclawlauncher.smartspace.attentionCopy
import com.zeitlinfamily.openclawlauncher.smartspace.glanceCopy
import com.zeitlinfamily.openclawlauncher.smartspace.glanceHome
import com.zeitlinfamily.openclawlauncher.smartspace.householdCopy
import com.zeitlinfamily.openclawlauncher.ui.visibleInActivity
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
    FOLLOWED_WORK,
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
    val haSummary: HomeSummary = HomeSummary(),
    val openClawConnection: GatewayConnectionState = GatewayConnectionState(),
    val tmuxConnection: TmuxConnectionState = TmuxConnectionState(),
    val tmuxWindows: List<TmuxWindow> = emptyList(),
    val updateState: UpdateState = UpdateState.Idle,
    val isDemoMode: Boolean = false,
    val garageOpenLate: Boolean = false,
    val workId: String? = null,
    val result: GlanceResult? = null,
)

data class OpenClawSmartspaceCard(
    val id: String,
    val kind: OpenClawSmartspaceCardKind,
    val title: String,
    val subtitle: String?,
    val score: Float,
    val targetTab: OpenClawDeckTab,
    val workId: String? = null,
    val result: GlanceResult? = null,
    val conversation: GlanceConversation? = null,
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

    private const val MAX_TITLE_SEGMENT_LENGTH = 28

    fun map(snapshot: OpenClawSmartspaceSnapshot): List<OpenClawSmartspaceCard> {
        val cards = mutableListOf<OpenClawSmartspaceCard>()

        val approvalCard = buildPendingApprovalCard(snapshot.pendingApprovals)
        if (approvalCard != null) {
            cards.add(approvalCard)
        }

        snapshot.workId?.let { id ->
            cards.add(
                OpenClawSmartspaceCard(
                    id = "openclaw_followed",
                    kind = OpenClawSmartspaceCardKind.FOLLOWED_WORK,
                    title = "Following",
                    subtitle = "Review update",
                    score = 11.5f,
                    targetTab = OpenClawDeckTab.OPENCLAW,
                    workId = id,
                ),
            )
        }

        val streamCard = buildActiveStreamCard(
            streamingBySession = snapshot.streamingBySession,
            sessions = snapshot.sessions,
            agents = snapshot.agents,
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
            cards.add(if (snapshot.isDemoMode) haAlertCard.copy(subtitle = listOfNotNull("Preview", haAlertCard.subtitle).joinToString(" · ")) else haAlertCard)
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
            "1 approval"
        } else {
            "$count approvals"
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
    ): OpenClawSmartspaceCard? {
        val session = sessions.firstOrNull { it.visibleInActivity && !streamingBySession[it.key].isNullOrBlank() } ?: return null
        val agent = agents.firstOrNull { it.id == session.agentId }
        val name = agent?.displayName?.let(::normalizeSingleLine)?.takeIf { it.isNotEmpty() }
        return OpenClawSmartspaceCard(
            id = "openclaw_active_stream",
            kind = OpenClawSmartspaceCardKind.ACTIVE_STREAM,
            title = name ?: "OpenClaw",
            subtitle = if (streamingBySession[session.key] == "Typing…") "Typing…" else "Working…",
            score = SCORE_ACTIVE_STREAM,
            targetTab = OpenClawDeckTab.OPENCLAW,
            conversation = if (agent != null) GlanceConversation(session.key, session.sessionId, session.agentId) else null,
        )
    }

    private fun buildHomeAttentionCard(haSummary: HomeSummary): OpenClawSmartspaceCard? {
        val copy = haSummary.attentionCopy() ?: return null
        return OpenClawSmartspaceCard(
            id = "openclaw_ha_attention",
            kind = OpenClawSmartspaceCardKind.HOME_ATTENTION,
            title = copy.title,
            subtitle = copy.detail,
            score = SCORE_HA_ALERT,
            targetTab = OpenClawDeckTab.HOME_ASSISTANT,
        )
    }

    private fun buildUpdateCard(updateState: UpdateState): OpenClawSmartspaceCard? {
        val copy = updateState.glanceCopy() ?: return null
        return OpenClawSmartspaceCard(
            id = "openclaw_ota",
            kind = OpenClawSmartspaceCardKind.OTA_UPDATE,
            title = copy.title,
            subtitle = copy.detail,
            score = SCORE_OTA_UPDATE,
            targetTab = OpenClawDeckTab.OPENCLAW,
        )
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
        val copy = haSummary.householdCopy() ?: return null
        return OpenClawSmartspaceCard(
            id = "openclaw_household_glance",
            kind = OpenClawSmartspaceCardKind.HOUSEHOLD_GLANCE,
            title = copy.title,
            subtitle = copy.detail,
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
        ) { approvals, streaming, sessions, agents ->
            OpenClawSlice(
                pendingApprovals = approvals,
                streamingBySession = streaming,
                sessions = sessions,
                agents = agents,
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
            combine(openClawStateFlow, environmentStateFlow, runtime.config, runtime.glance.results, runtime.followedWork) { claw, env, cfg, results, workId ->
                OpenClawSmartspaceMapper.map(
                    OpenClawSmartspaceSnapshot(
                        workId = workId,
                        pendingApprovals = claw.pendingApprovals,
                        streamingBySession = claw.streamingBySession,
                        sessions = claw.sessions,
                        agents = claw.agents,
                        haSummary = env.home.summary,
                        garageOpenLate = env.home.garageOpenLate,
                        result = results.firstOrNull { it.sessionIn(claw.sessions)?.visibleInActivity == true },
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
                }.combine(
                    if (com.android.launcher3.BuildConfig.FLAVOR_channel == "openclaw") {
                        com.zeitlinfamily.openclawlauncher.person.favoriteAlerts(context, app.lawnchair.NotificationManager.INSTANCE.get(context).notifications)
                    } else {
                        kotlinx.coroutines.flow.flowOf(emptyList())
                    },
                ) { targets, alerts ->
                    targets + alerts.map { entry ->
                        SmartspaceTarget(
                            id = entry.id,
                            headerAction = SmartspaceAction(
                                id = "${entry.id}.reply",
                                icon = Icon.createWithResource(context, android.R.drawable.ic_dialog_email),
                                title = entry.label,
                                subtitle = entry.alert.preview ?: "New message · Tap to reply",
                                onClick = View.OnClickListener { it.context.launcherNullable?.showFavorite(entry.id) },
                            ),
                            score = 11f,
                            featureType = SmartspaceTarget.FeatureType.FEATURE_TIPS,
                        )
                    }
                }.combine(StoragePressure.low) { targets, low ->
                    if (!low || com.android.launcher3.BuildConfig.FLAVOR_channel != "openclaw") {
                        targets
                    } else {
                        targets + SmartspaceTarget(
                            id = "openclaw_low_storage",
                            headerAction = SmartspaceAction(
                                id = "openclaw_low_storage.manage",
                                icon = Icon.createWithResource(context, R.drawable.ic_warning),
                                title = "Low storage",
                                subtitle = "Tap to free up space",
                                onClick = View.OnClickListener { it.context.launcherNullable?.showStorage() },
                            ),
                            score = 10f,
                            featureType = SmartspaceTarget.FeatureType.FEATURE_TIPS,
                        )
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
            OpenClawSmartspaceCardKind.FOLLOWED_WORK,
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
        val clickHandler = View.OnClickListener { view ->
            val launcher = view.context.launcherNullable ?: return@OnClickListener
            val handoff = launcher.deckHandoff
            when (card.kind) {
                OpenClawSmartspaceCardKind.OTA_UPDATE ->
                    launcher.startActivity(Intent(launcher, PreferenceActivity::class.java))

                OpenClawSmartspaceCardKind.PENDING_APPROVAL -> handoff.openActivity()

                OpenClawSmartspaceCardKind.FOLLOWED_WORK -> card.workId?.let(handoff::openWork)

                OpenClawSmartspaceCardKind.ACTIVE_STREAM,
                OpenClawSmartspaceCardKind.TASK_COMPLETE,
                -> {
                    val sessions = runtime.sessions.value
                    val session = card.conversation?.sessionIn(sessions)
                        ?: card.result?.let { runtime.glance.request(it, sessions) }
                    if (session == null) {
                        handoff.openActivity()
                    } else {
                        runtime.selectSession(session)
                        launcher.openOpenClawDeck(card.targetTab)
                    }
                }

                OpenClawSmartspaceCardKind.HOME_ATTENTION,
                OpenClawSmartspaceCardKind.LATE_GARAGE,
                -> handoff.openHomeCard(HaFilterCategory.SECURITY)

                OpenClawSmartspaceCardKind.HOUSEHOLD_GLANCE ->
                    handoff.openHomeCard(HaFilterCategory.FAVORITES)

                OpenClawSmartspaceCardKind.TMUX_LIVE -> launcher.openOpenClawDeck(card.targetTab)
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

    private data class OpenClawSlice(
        val pendingApprovals: List<ExecApprovalRequest>,
        val streamingBySession: Map<String, String>,
        val sessions: List<OpenClawSession>,
        val agents: List<OpenClawAgent>,
    )

    private data class EnvironmentSlice(
        val home: GlanceHome,
        val openClawConnection: GatewayConnectionState,
        val tmuxConnection: TmuxConnectionState,
        val tmuxWindows: List<TmuxWindow>,
        val updateState: UpdateState,
    )
}
