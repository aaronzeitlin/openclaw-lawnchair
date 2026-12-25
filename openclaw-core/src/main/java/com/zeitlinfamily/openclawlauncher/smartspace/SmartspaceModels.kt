package com.zeitlinfamily.openclawlauncher.smartspace

import androidx.compose.runtime.Immutable
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeSummary
import com.zeitlinfamily.openclawlauncher.data.update.UpdateState

enum class SmartspaceAction {
    OPEN_HOME_DECK,
    TRIGGER_UPDATE
}

@Immutable
data class SmartspaceTarget(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val priority: Int = 0,
    val isAlert: Boolean = false,
    val action: SmartspaceAction = SmartspaceAction.OPEN_HOME_DECK
)

@Immutable
data class SmartspaceContext(
    val dateLabel: String,
    val homeSummary: HomeSummary,
    val updateState: UpdateState
)

@Immutable
data class SmartspaceUiModel(
    val headline: String,
    val primaryTarget: SmartspaceTarget,
    val badgeTarget: SmartspaceTarget? = null
)

interface SmartspaceProvider {
    fun provide(context: SmartspaceContext): SmartspaceTarget?
}
