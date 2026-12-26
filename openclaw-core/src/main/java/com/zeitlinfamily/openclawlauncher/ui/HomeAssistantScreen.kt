package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HOUSE_GOODNIGHT
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaAssistResult
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaConnectionState
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaConnectionStatus
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaEntity
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaFilterCategory
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaTodoItem
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeAssistantDashboard
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeSummary
import com.zeitlinfamily.openclawlauncher.data.homeassistant.hasKnownState
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors

private val ClimateDomains = setOf("climate", "fan", "humidifier")
private val SecurityDomains = setOf("lock", "cover")
private val SecurityDeviceClasses = setOf("door", "garage_door", "window", "opening", "battery")
private val MediaVacuumDomains = setOf("media_player", "vacuum")
private val SceneDomains = setOf("scene", "script", "automation")

@Composable
fun HomeAssistantScreen(
    connection: HaConnectionState,
    homeAssistantUrl: String,
    onLivingRoomTvPower: () -> Unit,
    onOpenSettings: () -> Unit,
    onCloseOverlay: () -> Unit,
    summary: HomeSummary,
    entities: Map<String, HaEntity>,
    pinnedEntityIds: Set<String>,
    selectedFilter: HaFilterCategory,
    todoItems: Map<String, List<HaTodoItem>>,
    lastAssistResult: HaAssistResult?,
    onSelectFilter: (HaFilterCategory) -> Unit,
    onToggleEntity: (HaEntity) -> Unit,
    onSetLightBrightness: (String, Int) -> Unit,
    onSetClimateTemp: (String, Double) -> Unit,
    onTogglePin: (String) -> Unit,
    onAddTodoItem: (String, String) -> Unit,
    onCompleteTodoItem: (String, String) -> Unit = { _, _ -> },
    onSendAssist: (String) -> Unit,
    onVoiceAssist: (() -> Unit)? = null,
    onReconnect: () -> Unit,
    onPreviewSignIn: (() -> Unit)? = null,
    onShowToast: (String) -> Unit = {}
) {
    var assistText by remember { mutableStateOf("") }
    val dashboard = remember(entities, connection) { HomeAssistantDashboard(entities, connection) }
    var confirmGoodnight by remember(homeAssistantUrl, connection.isDemoMode, dashboard.canRunGoodnight) {
        mutableStateOf(false)
    }
    // Keep confirmation in the common path, including pinned and all-device tiles.
    val requestToggle: (HaEntity) -> Unit = { entity ->
        if (entity.entityId == HOUSE_GOODNIGHT) {
            confirmGoodnight = dashboard.canRunGoodnight
        } else {
            onToggleEntity(entity)
        }
    }
    if (confirmGoodnight) {
        AlertDialog(
            onDismissRequest = { confirmGoodnight = false },
            title = { Text("Run Goodnight?") },
            text = { Text("Turn off the evening lights and living room TV, then check the exterior doors.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmGoodnight = false
                    if (dashboard.canRunGoodnight) dashboard.goodnight?.let(onToggleEntity)
                }) {
                    Text("Run Goodnight")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmGoodnight = false }) { Text("Cancel") }
            },
            containerColor = LauncherColors.SolidObsidian,
        )
    }

    val filteredEntities = remember(entities, pinnedEntityIds, selectedFilter) {
        val list = entities.values.toList()
        when (selectedFilter) {
            HaFilterCategory.FAVORITES -> list.filter { it.entityId in pinnedEntityIds }
            HaFilterCategory.LIGHTS -> list.filter { it.domain == "light" }
            HaFilterCategory.CLIMATE -> list.filter { it.domain in ClimateDomains }
            HaFilterCategory.SECURITY -> list.filter {
                it.domain in SecurityDomains ||
                    (it.domain == "binary_sensor" && it.deviceClass in SecurityDeviceClasses)
            }
            HaFilterCategory.MEDIA_VACUUM -> list.filter { it.domain in MediaVacuumDomains }
            HaFilterCategory.SCENES -> list.filter { it.domain in SceneDomains }
            HaFilterCategory.LISTS -> list.filter { it.domain == "todo" }
            HaFilterCategory.ALL -> list.filter { it.isControllable || it.domain == "binary_sensor" || it.domain == "todo" }
        }.sortedWith(compareByDescending<HaEntity> { it.entityId in pinnedEntityIds }.thenBy { it.friendlyName.lowercase() })
    }

    // Separate full-width active sliders/climate from compact 2-column quick tiles
    val entityRows = remember(filteredEntities) {
        val rows = mutableListOf<List<HaEntity>>()
        val pendingCompact = mutableListOf<HaEntity>()
        for (entity in filteredEntities) {
            val needsFullWidth = (entity.domain == "light" && entity.isActive) ||
                (entity.domain == "climate" && entity.hasKnownState && entity.targetTemp != null)
            if (needsFullWidth) {
                if (pendingCompact.isNotEmpty()) {
                    rows.add(pendingCompact.toList())
                    pendingCompact.clear()
                }
                rows.add(listOf(entity))
            } else {
                pendingCompact.add(entity)
                if (pendingCompact.size == 2) {
                    rows.add(pendingCompact.toList())
                    pendingCompact.clear()
                }
            }
        }
        if (pendingCompact.isNotEmpty()) {
            rows.add(pendingCompact.toList())
        }
        rows
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Home",
                    style = MaterialTheme.typography.headlineSmall,
                    color = LauncherColors.TextPrimary,
                )
                Text(
                    text = when {
                        connection.isDemoMode -> "Preview"
                        dashboard.online -> "Connected"
                        entities.isEmpty() -> "Connecting…"
                        else -> "Reconnecting · last known states"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (dashboard.online) LauncherColors.HomeEmerald else LauncherColors.TextSecondary,
                )
            }
            if (onPreviewSignIn != null) {
                TextButton(onClick = onPreviewSignIn) {
                    Text("Sign in", color = LauncherColors.HomeEmerald)
                }
            } else {
                IconButton(onClick = onReconnect) {
                    Icon(Icons.Rounded.Refresh, "Reconnect Home Assistant", tint = LauncherColors.TextSecondary)
                }
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Rounded.Settings, "Settings", tint = LauncherColors.TextSecondary)
            }
            IconButton(onClick = onCloseOverlay) {
                Icon(Icons.Rounded.Close, "Return to launcher", tint = LauncherColors.TextSecondary)
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Entity / Todo List
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 12.dp)
        ) {
            if (selectedFilter == HaFilterCategory.FAVORITES) {
                item(key = "quick_actions") {
                    HomeAssistantQuickActions(
                        dashboard = dashboard,
                        homeAssistantUrl = homeAssistantUrl,
                        onToggle = requestToggle,
                        onLivingRoomTvPower = onLivingRoomTvPower,
                        onPreviewSignIn = onPreviewSignIn,
                        onShowToast = onShowToast,
                    )
                }
            }

            if (summary.hasAttentionAlerts && (selectedFilter == HaFilterCategory.FAVORITES || selectedFilter == HaFilterCategory.SECURITY)) {
                item(key = "attention_card") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = LauncherColors.AlertCoral.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, LauncherColors.AlertCoral.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "ATTENTION",
                                style = MaterialTheme.typography.labelMedium,
                                color = LauncherColors.AlertCoral
                            )
                            if (summary.openDoors.isNotEmpty()) {
                                Text(
                                    text = "Open doors: ${summary.openDoors.joinToString { it.friendlyName }}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = LauncherColors.TextPrimary
                                )
                            }
                            if (summary.unlockedLocks.isNotEmpty()) {
                                Text(
                                    text = "Unlocked: ${summary.unlockedLocks.joinToString { it.friendlyName }}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = LauncherColors.TextPrimary
                                )
                            }
                            if (summary.lowBatteries.isNotEmpty()) {
                                Text(
                                    text = "Low battery: ${summary.lowBatteries.joinToString { it.friendlyName }}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = LauncherColors.TextPrimary
                                )
                            }
                        }
                    }
                }
            }

            if (selectedFilter == HaFilterCategory.FAVORITES) {
                item(key = "favorites_heading") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Pinned", style = MaterialTheme.typography.titleMedium, color = LauncherColors.TextPrimary)
                        TextButton(onClick = { onSelectFilter(HaFilterCategory.ALL) }) {
                            Text("All devices", color = LauncherColors.HomeEmerald)
                        }
                    }
                    if (filteredEntities.isEmpty()) {
                        Text(
                            "Star a device to pin it here.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = LauncherColors.TextSecondary,
                        )
                    }
                }
            }
            if (selectedFilter == HaFilterCategory.LISTS) {
                items(filteredEntities, key = { it.entityId }) { todoEntity ->
                    HaTodoListCard(
                        online = dashboard.online,
                        todoEntity = todoEntity,
                        items = todoItems[todoEntity.entityId].orEmpty(),
                        onAddTodoItem = { text -> onAddTodoItem(todoEntity.entityId, text) },
                        onCompleteTodoItem = { summaryText -> onCompleteTodoItem(todoEntity.entityId, summaryText) }
                    )
                }
            } else {
                items(
                    items = entityRows,
                    key = { row -> row.joinToString("|") { it.entityId } }
                ) { row ->
                    if (row.size == 2) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            row.forEach { entity ->
                                HaCompactTile(
                                    online = dashboard.online,
                                    entity = entity,
                                    isPinned = entity.entityId in pinnedEntityIds,
                                    onToggle = { requestToggle(entity) },
                                    onTogglePin = { onTogglePin(entity.entityId) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    } else {
                        val entity = row.first()
                        val needsFullWidth = (entity.domain == "light" && entity.isActive) ||
                            (entity.domain == "climate" && entity.hasKnownState && entity.targetTemp != null)
                        if (needsFullWidth) {
                            HaEntityExpandedCard(
                                online = dashboard.online,
                                entity = entity,
                                isPinned = entity.entityId in pinnedEntityIds,
                                onToggle = { requestToggle(entity) },
                                onTogglePin = { onTogglePin(entity.entityId) },
                                onBrightnessChange = { pct -> onSetLightBrightness(entity.entityId, pct) },
                                onTempAdjust = { nextTemp -> onSetClimateTemp(entity.entityId, nextTemp) }
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                HaCompactTile(
                                    online = dashboard.online,
                                    entity = entity,
                                    isPinned = entity.entityId in pinnedEntityIds,
                                    onToggle = { requestToggle(entity) },
                                    onTogglePin = { onTogglePin(entity.entityId) },
                                    modifier = Modifier.weight(1f)
                                )
                                Box(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }


        // Bottom thumb-zone: Assist speech result, Category Filter pills, and HA Assist composer
        lastAssistResult?.let { assist ->
            Text(
                text = "Assist: ${assist.speech}",
                style = MaterialTheme.typography.labelMedium,
                color = LauncherColors.HomeEmerald,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(vertical = 4.dp, horizontal = 4.dp)
            )
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(end = 8.dp)
        ) {
            items(HaFilterCategory.entries, key = { it.name }) { cat ->
                val selected = cat == selectedFilter
                Surface(
                    shape = CircleShape,
                    color = if (selected) LauncherColors.HomeEmerald.copy(alpha = 0.22f) else LauncherColors.Surface,
                    border = BorderStroke(1.dp, if (selected) LauncherColors.HomeEmerald else LauncherColors.Border),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { onSelectFilter(cat) }
                ) {
                    Text(
                        text = if (cat == HaFilterCategory.FAVORITES) "Home" else cat.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) LauncherColors.HomeEmerald else LauncherColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Bottom-anchored HA Assist Command Bar with right-side Mic + Send
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = LauncherColors.SurfaceElevated,
            border = BorderStroke(1.dp, LauncherColors.HomeEmerald.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 10.dp, end = 4.dp)
            ) {
                OutlinedTextField(
                    value = assistText,
                    onValueChange = { assistText = it },
                    placeholder = {
                        Text(
                            text = "Ask Home Assistant…",
                            color = LauncherColors.TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedTextColor = LauncherColors.TextPrimary,
                        unfocusedTextColor = LauncherColors.TextPrimary,
                        cursorColor = LauncherColors.HomeEmerald
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = {
                        if (dashboard.online && assistText.isNotBlank()) {
                            onSendAssist(assistText)
                            assistText = ""
                        }
                    }),
                    modifier = Modifier.weight(1f)
                )
                if (onVoiceAssist != null) {
                    IconButton(enabled = dashboard.online, onClick = onVoiceAssist) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = "Voice Assist",
                            tint = LauncherColors.HomeEmerald
                        )
                    }
                }
                IconButton(enabled = dashboard.online, onClick = {
                    if (dashboard.online && assistText.isNotBlank()) {
                        onSendAssist(assistText)
                        assistText = ""
                    }
                }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Run Assist",
                        tint = if (dashboard.online && assistText.isNotBlank()) LauncherColors.HomeEmerald else LauncherColors.TextMuted
                    )
                }
            }
        }
    }
}

@Composable
private fun HaCompactTile(
    online: Boolean,
    entity: HaEntity,
    isPinned: Boolean,
    onToggle: () -> Unit,
    onTogglePin: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val accent = entityAccentColor(entity)
    val subtitle = remember(entity.areaName, entity.displayState) {
        listOfNotNull(entity.displayState, entity.areaName).joinToString(" · ")
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (entity.isActive) accent.copy(alpha = 0.14f) else LauncherColors.Surface,
        border = BorderStroke(
            1.dp,
            if (entity.isActive) accent.copy(alpha = 0.55f) else LauncherColors.Border
        ),
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = online && entity.isControllable && entity.hasKnownState) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggle()
            }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = entity.friendlyName,
                    style = MaterialTheme.typography.titleSmall,
                    color = LauncherColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (isPinned) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    contentDescription = "Pin favorite",
                    tint = if (isPinned) LauncherColors.WarmAmber else LauncherColors.TextMuted,
                    modifier = Modifier
                        .size(18.dp)
                        .clickable { onTogglePin() }
                )
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = if (entity.isActive) accent else LauncherColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HaEntityExpandedCard(
    online: Boolean,
    entity: HaEntity,
    isPinned: Boolean,
    onToggle: () -> Unit,
    onTogglePin: () -> Unit,
    onBrightnessChange: (Int) -> Unit,
    onTempAdjust: (Double) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val accent = entityAccentColor(entity)
    val dimmable = entity.domain == "light" && entity.isActive
    var adjusting by remember(entity.entityId) { mutableStateOf(false) }
    var sliderVal by remember(entity.entityId, entity.brightnessPct) {
        mutableFloatStateOf((entity.brightnessPct ?: 80).toFloat())
    }
    val subtitle = if (dimmable) entity.areaName ?: "On" else
        listOfNotNull(entity.areaName, entity.displayState).joinToString(" · ")

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (entity.isActive) accent.copy(alpha = 0.12f) else LauncherColors.Surface,
        border = BorderStroke(
            1.dp,
            if (entity.isActive) accent.copy(alpha = 0.5f) else LauncherColors.Border
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = online && entity.isControllable && entity.hasKnownState) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggle()
            }
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entity.friendlyName,
                        style = MaterialTheme.typography.titleMedium,
                        color = LauncherColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (entity.isActive) accent else LauncherColors.TextSecondary
                    )
                }

                if (dimmable) {
                    TextButton(
                        enabled = online,
                        onClick = { adjusting = !adjusting },
                        shape = CircleShape,
                        colors = ButtonDefaults.textButtonColors(
                            containerColor = accent.copy(alpha = if (adjusting) 0.24f else 0.12f),
                            contentColor = accent
                        )
                    ) {
                        Text(if (entity.brightnessPct == null && !adjusting) "Dim" else "${sliderVal.toInt()}%")
                        Icon(
                            imageVector = if (adjusting) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (adjusting) "Hide brightness" else "Adjust brightness",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                IconButton(onClick = onTogglePin, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = if (isPinned) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = "Pin favorite",
                        tint = if (isPinned) LauncherColors.WarmAmber else LauncherColors.TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            AnimatedVisibility(visible = dimmable && adjusting) {
                Slider(
                    enabled = online,
                    value = sliderVal,
                    onValueChange = { sliderVal = it },
                    onValueChangeFinished = {
                        onBrightnessChange(sliderVal.toInt())
                        adjusting = false
                    },
                    valueRange = 5f..100f,
                    colors = SliderDefaults.colors(
                        thumbColor = LauncherColors.WarmAmber,
                        activeTrackColor = LauncherColors.WarmAmber
                    ),
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            if (entity.domain == "climate" && entity.hasKnownState && entity.targetTemp != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Target ${entity.targetTemp.toInt()}°",
                        style = MaterialTheme.typography.labelMedium,
                        color = LauncherColors.OpenClawCyan
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = LauncherColors.SurfaceElevated,
                        modifier = Modifier.clickable(enabled = online) { onTempAdjust(entity.targetTemp - 1.0) }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Remove,
                            contentDescription = "Decrease temp",
                            tint = LauncherColors.TextPrimary,
                            modifier = Modifier.padding(8.dp).size(18.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = LauncherColors.SurfaceElevated,
                        modifier = Modifier.clickable(enabled = online) { onTempAdjust(entity.targetTemp + 1.0) }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Increase temp",
                            tint = LauncherColors.TextPrimary,
                            modifier = Modifier.padding(8.dp).size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HaTodoListCard(
    online: Boolean,
    todoEntity: HaEntity,
    items: List<HaTodoItem>,
    onAddTodoItem: (String) -> Unit,
    onCompleteTodoItem: (String) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var newTodoText by remember(todoEntity.entityId) { mutableStateOf("") }
    val activeItems = remember(items) { items.filterNot { it.isCompleted } }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = LauncherColors.Surface,
        border = BorderStroke(1.dp, LauncherColors.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = todoEntity.friendlyName,
                style = MaterialTheme.typography.titleMedium,
                color = LauncherColors.TextPrimary
            )
            activeItems.forEach { item ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = online) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onCompleteTodoItem(item.summary)
                        }
                        .padding(vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = if (item.isCompleted) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                        contentDescription = "Complete ${item.summary}",
                        tint = LauncherColors.HomeEmerald,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = item.summary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = LauncherColors.TextPrimary
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = newTodoText,
                    onValueChange = { newTodoText = it },
                    placeholder = { Text("Add to ${todoEntity.friendlyName}…", color = LauncherColors.TextMuted) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LauncherColors.HomeEmerald,
                        unfocusedBorderColor = LauncherColors.Border,
                        focusedTextColor = LauncherColors.TextPrimary,
                        unfocusedTextColor = LauncherColors.TextPrimary
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        if (online && newTodoText.isNotBlank()) {
                            onAddTodoItem(newTodoText)
                            newTodoText = ""
                        }
                    }),
                    modifier = Modifier.weight(1f)
                )
                IconButton(enabled = online, onClick = {
                    if (online && newTodoText.isNotBlank()) {
                        onAddTodoItem(newTodoText)
                        newTodoText = ""
                    }
                }) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Add item",
                        tint = LauncherColors.HomeEmerald
                    )
                }
            }
        }
    }
}

private fun entityAccentColor(entity: HaEntity): Color = when (entity.domain) {
    "light" -> LauncherColors.WarmAmber
    "lock" -> if (entity.state == "locked") LauncherColors.HomeEmerald else LauncherColors.AlertCoral
    "climate", "media_player", "vacuum" -> LauncherColors.OpenClawCyan
    else -> LauncherColors.HomeEmerald
}
