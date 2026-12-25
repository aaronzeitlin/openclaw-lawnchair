package app.lawnchair.smartspace.provider

import android.content.Context
import android.graphics.drawable.Icon
import app.lawnchair.LawnchairLauncher
import app.lawnchair.smartspace.model.SmartspaceAction
import app.lawnchair.smartspace.model.SmartspaceTarget
import com.android.launcher3.R
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeSummary
import com.zeitlinfamily.openclawlauncher.data.openclaw.ExecApprovalRequest
import com.zeitlinfamily.openclawlauncher.data.update.UpdateState
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawDeckTab
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import com.zeitlinfamily.openclawlauncher.smartspace.SmartspaceContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

class OpenClawSmartspaceProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.openclaw_smartspace_provider,
        { enableSmartspaceOpenClaw },
    ) {

    override val internalTargets: Flow<List<SmartspaceTarget>> = flow {
        val runtime = OpenClawRuntime.getInstance(context)
        emitAll(
            combine(
                runtime.haSummary,
                runtime.updateState,
                runtime.pendingApprovals,
            ) { haSummary, updateState, pendingApprovals ->
                buildTargets(runtime, haSummary, updateState, pendingApprovals)
            },
        )
    }.catch {
        emit(emptyList())
    }

    private fun buildTargets(
        runtime: OpenClawRuntime,
        haSummary: HomeSummary,
        updateState: UpdateState,
        pendingApprovals: List<ExecApprovalRequest>,
    ): List<SmartspaceTarget> {
        val model = runtime.smartspaceEngine.evaluate(
            SmartspaceContext(
                dateLabel = "",
                homeSummary = haSummary,
                updateState = updateState,
            ),
        )
        val targets = mutableListOf<SmartspaceTarget>()

        if (pendingApprovals.isNotEmpty()) {
            val first = pendingApprovals.first()
            val title = if (pendingApprovals.size > 1) {
                "Exec approvals (${pendingApprovals.size})"
            } else {
                "Exec approval needed"
            }
            val subtitle = listOfNotNull(
                first.agentId.takeIf { it.isNotBlank() },
                first.command.takeIf { it.isNotBlank() },
            ).joinToString(" · ").ifBlank { "Tap to review in OpenClaw" }

            targets.add(
                SmartspaceTarget(
                    id = "openclaw_exec_approval_${first.id}",
                    headerAction = SmartspaceAction(
                        id = "openclaw_exec_approval_action",
                        icon = Icon.createWithResource(context, R.drawable.ic_warning),
                        title = title,
                        subtitle = subtitle,
                        onClick = Runnable { openDeck(runtime, OpenClawDeckTab.OPENCLAW) },
                    ),
                    score = SCORE_EXEC_APPROVAL,
                    featureType = SmartspaceTarget.FeatureType.FEATURE_SAFETY_CHECK,
                ),
            )
        }

        val primary = model.primaryTarget
        if (primary.isAlert) {
            targets.add(
                SmartspaceTarget(
                    id = "openclaw_${primary.id}",
                    headerAction = SmartspaceAction(
                        id = "openclaw_${primary.id}_action",
                        icon = Icon.createWithResource(context, R.drawable.ic_warning),
                        title = primary.title,
                        subtitle = primary.subtitle,
                        onClick = Runnable { openDeck(runtime, OpenClawDeckTab.HOME_ASSISTANT) },
                    ),
                    score = SCORE_SECURITY_ALERT,
                    featureType = SmartspaceTarget.FeatureType.FEATURE_SAFETY_CHECK,
                ),
            )
        } else if (primary.title.isNotBlank()) {
            val indoorTemp = haSummary.primaryClimate?.currentTemp?.let { "${it.toInt()}°" }
            val subtitle = primary.subtitle ?: indoorTemp
            targets.add(
                SmartspaceTarget(
                    id = "openclaw_${primary.id}",
                    headerAction = SmartspaceAction(
                        id = "openclaw_${primary.id}_action",
                        icon = Icon.createWithResource(context, R.drawable.ic_home_screen),
                        title = primary.title,
                        subtitle = subtitle,
                        onClick = Runnable { openDeck(runtime, OpenClawDeckTab.HOME_ASSISTANT) },
                    ),
                    score = SCORE_HOUSEHOLD_GLANCE,
                    featureType = SmartspaceTarget.FeatureType.FEATURE_TIPS,
                ),
            )
        }

        model.badgeTarget?.let { badge ->
            targets.add(
                SmartspaceTarget(
                    id = "openclaw_${badge.id}",
                    headerAction = SmartspaceAction(
                        id = "openclaw_${badge.id}_action",
                        icon = Icon.createWithResource(context, R.drawable.info_24px),
                        title = badge.title,
                        subtitle = badge.subtitle,
                        onClick = Runnable { handleUpdateTap(runtime, updateState) },
                    ),
                    score = SCORE_OTA_UPDATE,
                    featureType = SmartspaceTarget.FeatureType.FEATURE_TIPS,
                ),
            )
        }

        return targets
    }

    private fun openDeck(runtime: OpenClawRuntime, tab: OpenClawDeckTab) {
        runtime.selectDeckTab(tab)
        LawnchairLauncher.instance?.openOpenClawDeck(tab)
    }

    private fun handleUpdateTap(runtime: OpenClawRuntime, state: UpdateState) {
        when (state) {
            is UpdateState.Available -> runtime.downloadAndInstallUpdate(context, state.manifest)
            is UpdateState.ReadyToInstall -> runtime.installDownloadedUpdate(context, state.apkFile)
            else -> openDeck(runtime, OpenClawDeckTab.OPENCLAW)
        }
    }

    companion object {
        private const val SCORE_EXEC_APPROVAL = 14f
        private const val SCORE_SECURITY_ALERT = 12f
        private const val SCORE_OTA_UPDATE = 9f
        private const val SCORE_HOUSEHOLD_GLANCE = 2.5f
    }
}
