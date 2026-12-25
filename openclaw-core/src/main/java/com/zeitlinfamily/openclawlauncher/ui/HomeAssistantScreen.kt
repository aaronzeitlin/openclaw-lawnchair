package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaAssistResult
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaConnectionState
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaEntity
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaFilterCategory
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaTodoItem
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeSummary
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors

private val ClimateDomains = setOf("climate", "fan", "humidifier")
private val SecurityDomains = setOf("lock", "cover")
private val SecurityDeviceClasses = setOf("door", "garage_door", "window", "opening", "battery")
private val MediaVacuumDomains = setOf("media_player", "vacuum")
private val SceneDomains = setOf("scene", "script", "automation")
private val SwitchableDomains = setOf("light", "switch", "fan", "input_boolean")

@Composable
fun HomeAssistantScreen(
    connection: HaConnectionState,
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
    onSendAssist: (String) -> Unit,
    onReconnect: () -> Unit
) {
    var assistText by remember { mutableStateOf("") }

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Home Assistant",
                    style = MaterialTheme.typography.headlineSmall,
                    color = LauncherColors.TextPrimary
                )
                Text(
                    text = "${connection.detail}${connection.haVersion?.let { " · v$it" }.orEmpty()}",
                    style = MaterialTheme.typography.labelMedium,
                    color = LauncherColors.HomeEmerald
                )
            }
            IconButton(onClick = onReconnect) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Reconnect Home Assistant",
                    tint = LauncherColors.TextSecondary
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // HA Assist Command Bar
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = LauncherColors.SurfaceElevated,
            border = BorderStroke(1.dp, LauncherColors.HomeEmerald.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 8.dp)
            ) {
                OutlinedTextField(
                    value = assistText,
                    onValueChange = { assistText = it },
                    placeholder = {
                        Text(
                            text = "Home Assistant Assist (e.g. turn off kitchen lights)…",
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
                        if (assistText.isNotBlank()) {
                            onSendAssist(assistText)
                            assistText = ""
                        }
                    }),
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = {
                    if (assistText.isNotBlank()) {
                        onSendAssist(assistText)
                        assistText = ""
                    }
                }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Run Assist",
                        tint = LauncherColors.HomeEmerald
                    )
                }
            }
        }

        lastAssistResult?.let { assist ->
            Text(
                text = "Assist: ${assist.speech}",
                style = MaterialTheme.typography.labelMedium,
                color = LauncherColors.HomeEmerald,
                modifier = Modifier.padding(top = 6.dp, start = 4.dp)
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Category Filter Row
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(end = 8.dp)
        ) {
            items(HaFilterCategory.entries, key = { it.name }) { cat ->
                val selected = cat == selectedFilter
                Surface(
                    shape = CircleShape,
                    color = if (selected) LauncherColors.HomeEmerald.copy(alpha = 0.2f) else LauncherColors.Surface,
                    border = BorderStroke(1.dp, if (selected) LauncherColors.HomeEmerald else LauncherColors.Border),
                    modifier = Modifier.clickable { onSelectFilter(cat) }
                ) {
                    Text(
                        text = cat.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) LauncherColors.HomeEmerald else LauncherColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Entity / Todo List
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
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

            if (selectedFilter == HaFilterCategory.LISTS) {
                items(filteredEntities, key = { it.entityId }) { todoEntity ->
                    HaTodoListCard(
                        todoEntity = todoEntity,
                        items = todoItems[todoEntity.entityId].orEmpty(),
                        onAddTodoItem = { text -> onAddTodoItem(todoEntity.entityId, text) }
                    )
                }
            } else {
                items(filteredEntities, key = { it.entityId }) { entity ->
                    HaEntityControlCard(
                        entity = entity,
                        isPinned = entity.entityId in pinnedEntityIds,
                        onToggle = { onToggleEntity(entity) },
                        onTogglePin = { onTogglePin(entity.entityId) },
                        onBrightnessChange = { pct -> onSetLightBrightness(entity.entityId, pct) },
                        onTempAdjust = { nextTemp -> onSetClimateTemp(entity.entityId, nextTemp) }
                    )
                }
            }
        }
    }
}

@Composable
private fun HaTodoListCard(
    todoEntity: HaEntity,
    items: List<HaTodoItem>,
    onAddTodoItem: (String) -> Unit
) {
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (item.isCompleted) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                        contentDescription = null,
                        tint = LauncherColors.HomeEmerald,
                        modifier = Modifier.size(16.dp)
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
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = {
                    if (newTodoText.isNotBlank()) {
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

@Composable
private fun HaEntityControlCard(
    entity: HaEntity,
    isPinned: Boolean,
    onToggle: () -> Unit,
    onTogglePin: () -> Unit,
    onBrightnessChange: (Int) -> Unit,
    onTempAdjust: (Double) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val accent = when (entity.domain) {
        "light" -> LauncherColors.WarmAmber
        "lock" -> if (entity.state == "locked") LauncherColors.HomeEmerald else LauncherColors.AlertCoral
        "climate", "media_player", "vacuum" -> LauncherColors.OpenClawCyan
        else -> LauncherColors.HomeEmerald
    }
    val subtitle = remember(entity.areaName, entity.displayState) {
        listOfNotNull(entity.areaName, entity.displayState).joinToString(" · ")
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = LauncherColors.Surface,
        border = BorderStroke(
            1.dp,
            if (entity.isActive) accent.copy(alpha = 0.45f) else LauncherColors.Border
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = entity.isControllable) {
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

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onTogglePin) {
                        Icon(
                            imageVector = if (isPinned) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            contentDescription = "Pin to home",
                            tint = if (isPinned) LauncherColors.WarmAmber else LauncherColors.TextMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    if (entity.domain in SwitchableDomains) {
                        Switch(
                            checked = entity.isActive,
                            onCheckedChange = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggle()
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = LauncherColors.SolidObsidian,
                                checkedTrackColor = accent
                            )
                        )
                    }
                }
            }

            if (entity.domain == "light" && entity.isActive) {
                var sliderVal by remember(entity.entityId, entity.brightnessPct) {
                    mutableFloatStateOf((entity.brightnessPct ?: 80).toFloat())
                }
                Slider(
                    value = sliderVal,
                    onValueChange = { sliderVal = it },
                    onValueChangeFinished = { onBrightnessChange(sliderVal.toInt()) },
                    valueRange = 5f..100f,
                    colors = SliderDefaults.colors(
                        thumbColor = LauncherColors.WarmAmber,
                        activeTrackColor = LauncherColors.WarmAmber
                    ),
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            if (entity.domain == "climate" && entity.targetTemp != null) {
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
                        modifier = Modifier.clickable { onTempAdjust(entity.targetTemp - 1.0) }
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
                        modifier = Modifier.clickable { onTempAdjust(entity.targetTemp + 1.0) }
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
