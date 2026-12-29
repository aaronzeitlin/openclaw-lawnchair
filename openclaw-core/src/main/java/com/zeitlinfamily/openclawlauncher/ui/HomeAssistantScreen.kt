package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.animation.AnimatedVisibility
import com.zeitlinfamily.openclawlauncher.data.homeassistant.closableGarage
import com.zeitlinfamily.openclawlauncher.data.homeassistant.includesGarage
import com.zeitlinfamily.openclawlauncher.data.homeassistant.openGarageOne
import com.zeitlinfamily.openclawlauncher.data.homeassistant.AlertKind
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeAlert
import com.zeitlinfamily.openclawlauncher.data.homeassistant.AlertAction
import com.zeitlinfamily.openclawlauncher.data.homeassistant.alerts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HOUSE_GOODNIGHT
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaConnectionState
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaEntity
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaFilterCategory
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaTodoItem
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeAssistantDashboard
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeSummary
import com.zeitlinfamily.openclawlauncher.data.homeassistant.degrees
import com.zeitlinfamily.openclawlauncher.data.homeassistant.hasKnownState
import com.zeitlinfamily.openclawlauncher.data.homeassistant.isDashboardLight
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors

private val ClimateDomains = setOf("climate", "fan", "humidifier")
private val SecurityDomains = setOf("lock", "cover")
private val SecurityDeviceClasses = setOf("door", "garage_door", "window", "opening", "battery")
private val MediaVacuumDomains = setOf("media_player", "vacuum")
private val SceneDomains = setOf("scene", "script", "automation")

@Composable
fun HomeAssistantScreen(
    backDispatcher: DeckBackDispatcher,
    accountGeneration: Int,
    onAlert: (HomeAlert, AlertAction) -> Unit,
    connection: HaConnectionState,
    homeAssistantUrl: String,
    onLivingRoomTvPower: () -> Unit,
    isActive: Boolean,
    summary: HomeSummary,
    entities: Map<String, HaEntity>,
    pinnedEntityIds: Set<String>,
    selectedFilter: HaFilterCategory,
    homeVisit: Int,
    todoItems: Map<String, List<HaTodoItem>>,
    onSelectFilter: (HaFilterCategory) -> Unit,
    onToggleEntity: (HaEntity) -> Unit,
    onCloseGarage: (HomeAlert, HaEntity, Int) -> Unit,
    onSetLightBrightness: (String, Int) -> Unit,
    onSetClimateTemp: (String, Double) -> Unit,
    onTogglePin: (String) -> Unit,
    onAddTodoItem: (String, String, (Boolean) -> Unit) -> Unit,
    onSetTodoCompleted: (String, HaTodoItem, Boolean) -> Unit,
    onReconnect: () -> Unit,
    lastUpdateMs: Long?,
    onAskOpenClaw: (String) -> Unit,
    networkButton: @Composable () -> Unit = {},
    onPreviewSignIn: (() -> Unit)? = null,
    onShowToast: (String) -> Unit = {}
) {
    // Lazy cards are disposed on filter changes. Keep private input in memory only.
    val drafts = remember(accountGeneration, homeAssistantUrl, connection.isDemoMode) { HomeTodoDrafts() }
    val dashboard = remember(entities, connection) { HomeAssistantDashboard(entities, connection) }
    val offline = prolongedOutage(dashboard.online)
    var confirmGoodnight by remember(homeAssistantUrl, connection.isDemoMode, dashboard.canRunGoodnight, isActive) {
        mutableStateOf(false)
    }
    val garageAlert = remember(entities) {
        entities.values.openGarageOne()?.let { HomeAlert(AlertKind.DOOR, it) }
    }
    val garage = garageAlert?.let { entities.closableGarage(it) }?.takeIf { dashboard.online && isActive }
    var confirmClose by remember(garageAlert, garage, accountGeneration, selectedFilter) { mutableStateOf(false) }
    if (confirmClose && garage != null) {
        AlertDialog(
            onDismissRequest = { confirmClose = false },
            title = { Text("Close Garage Door 1?") },
            text = { Text("Check that the doorway is clear and you can see the door before closing it.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClose = false
                    onCloseGarage(garageAlert, garage, accountGeneration)
                }) { Text("Close door") }
            },
            dismissButton = { TextButton(onClick = { confirmClose = false }) { Text("Cancel") } },
            containerColor = LauncherColors.SolidObsidian
        )
    }
    // Keep confirmation in the common path, including pinned and all-device tiles.
    val requestToggle: (HaEntity) -> Unit = { entity ->
        if (entities.includesGarage(entity)) {
            if (garage != null && garage == entity) confirmClose = true else onShowToast("Use the garage controls in Home Assistant")
        } else if (entity.entityId == HOUSE_GOODNIGHT) {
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
            HaFilterCategory.LIGHTS -> list.filter { it.isDashboardLight }
            HaFilterCategory.CLIMATE -> list.filter { it.domain in ClimateDomains }
            HaFilterCategory.SECURITY -> list.filter {
                it.domain in SecurityDomains ||
                    (it.domain == "binary_sensor" && it.deviceClass in SecurityDeviceClasses)
            }
            HaFilterCategory.MEDIA_VACUUM -> list.filter { it.domain in MediaVacuumDomains }
            HaFilterCategory.SCENES -> list.filter { it.domain in SceneDomains }
            HaFilterCategory.LISTS -> list.filter { it.domain == "todo" }
            HaFilterCategory.ALL -> list.filter { it.isControllable || it.domain == "binary_sensor" || it.domain == "todo" }
        }.sortedWith(compareByDescending<HaEntity> {
            selectedFilter == HaFilterCategory.LIGHTS && it.hasKnownState && it.isActive
        }.thenByDescending { it.entityId in pinnedEntityIds }.thenBy { it.friendlyName.lowercase() })
    }

    // Each compact tile needs a 48dp star target, padding and room for a legible name.
    val windowWidth = LocalWindowInfo.current.containerSize.width
    val pairCompact = with(LocalDensity.current) {
        (windowWidth.toDp() - 32.dp - 10.dp) / 2 >= 64.dp + 96.sp.toDp()
    }
    val entityRows = remember(filteredEntities, pairCompact, selectedFilter) {
        if (selectedFilter == HaFilterCategory.ALL) emptyList() else homeDeviceRows(filteredEntities, pairCompact)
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
            val showLights = dashboard.online && summary.lightsTotalCount > 0 && selectedFilter != HaFilterCategory.LIGHTS
            Column(modifier = Modifier.weight(1f).then(
                if (showLights) Modifier.clickable(onClickLabel = "Show lights") { onSelectFilter(HaFilterCategory.LIGHTS) }
                else Modifier
            )) {
                Text(
                    text = "Home",
                    style = MaterialTheme.typography.headlineSmall,
                    color = LauncherColors.TextPrimary,
                )
                Text(
                    text = when {
                        connection.isDemoMode -> "Preview · ${summary.lightsOnCount} lights on"
                        dashboard.online && summary.lightsTotalCount > 0 ->
                            if (summary.lightsOnCount == 1) "Connected · 1 light on" else "Connected · ${summary.lightsOnCount} lights on"
                        dashboard.online -> "Connected"
                        offline -> "Offline · last update ${shortTime(lastUpdateMs)}"
                        entities.isEmpty() -> "Connecting…"
                        else -> "Checking…"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (dashboard.online) LauncherColors.HomeEmerald else LauncherColors.TextSecondary,
                )
            }
            networkButton()
            if (onPreviewSignIn != null) {
                TextButton(onClick = onPreviewSignIn) {
                    Text("Sign in", color = LauncherColors.HomeEmerald)
                }
            } else if (offline) {
                IconButton(onClick = onReconnect) {
                    Icon(Icons.Rounded.Refresh, "Reconnect Home Assistant", tint = LauncherColors.TextSecondary)
                }
            }
            FullAppButton(FullApp.HOME_ASSISTANT, homeAssistantUrl, onShowToast)
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (selectedFilter == HaFilterCategory.ALL) {
            key(drafts) {
                DeviceDirectory(
                    devices = filteredEntities, pins = pinnedEntityIds, online = dashboard.online,
                    active = isActive, backDispatcher = backDispatcher, onToggle = requestToggle,
                    onPin = onTogglePin, onBrightness = onSetLightBrightness, onTemperature = onSetClimateTemp,
                    onLists = { onSelectFilter(HaFilterCategory.LISTS) }, modifier = Modifier.weight(1f)
                )
            }
            HomeFilters(selectedFilter, onSelectFilter)
            return@Column
        }

        // Entity / Todo List
        LazyColumn(
            state = key(selectedFilter, homeVisit) { rememberLazyListState() },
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

            if (selectedFilter == HaFilterCategory.FAVORITES || selectedFilter == HaFilterCategory.SECURITY) {
                val alerts = summary.alerts
                if (alerts.isNotEmpty()) item(key = "attention_heading") {
                    Text("Attention · ${alerts.size}", style = MaterialTheme.typography.titleMedium, color = LauncherColors.AlertCoral)
                }
                items(alerts, key = { "alert:" + it.key }) { alert ->
                    val close = if (garage != null && alert == garageAlert) ({ confirmClose = true }) else null
                    AttentionRow(alert, { onAlert(alert, it) }, close) {
                        val time = if (dashboard.online) System.currentTimeMillis() else lastUpdateMs
                        onAskOpenClaw(alert.summary().alertDraft(dashboard.online, shortTime(time)))
                    }
                }
                if (summary.snoozed.isNotEmpty() || summary.dismissed.isNotEmpty()) item(key = "quiet_alerts") {
                    HiddenAlerts(summary.snoozed, summary.dismissed) { onAlert(it, AlertAction.RESTORE) }
                }
            }

            if (selectedFilter == HaFilterCategory.FAVORITES) {
                item(key = "favorites_heading") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (filteredEntities.isNotEmpty()) {
                            Text("Pinned", style = MaterialTheme.typography.titleMedium, color = LauncherColors.TextPrimary)
                        }
                        TextButton(onClick = { onSelectFilter(HaFilterCategory.ALL) }) {
                            Text("All devices", color = LauncherColors.HomeEmerald)
                        }
                        if (filteredEntities.isEmpty() && summary.lightsOnCount > 0 && dashboard.online) {
                            TextButton(onClick = { onSelectFilter(HaFilterCategory.LIGHTS) }) {
                                Text("View lights", color = LauncherColors.WarmAmber)
                            }
                        }
                    }
                }
            }
            if (selectedFilter == HaFilterCategory.LISTS) {
                items(filteredEntities, key = { it.entityId }) { todoEntity ->
                    HaTodoListCard(
                        online = dashboard.online,
                        todoEntity = todoEntity,
                        items = todoItems[todoEntity.entityId].orEmpty(),
                        drafts = drafts,
                        onAddTodoItem = onAddTodoItem,
                        onSetCompleted = { item, done -> onSetTodoCompleted(todoEntity.entityId, item, done) }
                    )
                }
            } else {
                items(
                    items = entityRows,
                    key = { row -> row.joinToString("|") { it.entityId } }
                ) { row ->
                    val first = row.first()
                    if (first.hasInlineControls) {
                        HaEntityExpandedCard(
                            online = dashboard.online,
                            entity = first,
                            isPinned = first.entityId in pinnedEntityIds,
                            onToggle = { requestToggle(first) },
                            onTogglePin = { onTogglePin(first.entityId) },
                            onBrightnessChange = { pct -> onSetLightBrightness(first.entityId, pct) },
                            onTempAdjust = { nextTemp -> onSetClimateTemp(first.entityId, nextTemp) }
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            row.forEach { entity ->
                                HaCompactTile(
                                    online = dashboard.online,
                                    entity = entity,
                                    isPinned = entity.entityId in pinnedEntityIds,
                                    onToggle = { requestToggle(entity) },
                                    onTogglePin = { onTogglePin(entity.entityId) },
                                    modifier = Modifier.weight(1f).fillMaxHeight()
                                )
                            }
                        }
                    }
                }
            }
        }

        HomeFilters(selectedFilter, onSelectFilter)
    }
}

// A swipe through the filters should stop at the last chip, even inside the deck pager.
internal object HomeFilterScroll : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
        Offset(available.x, 0f)

    override suspend fun onPostFling(consumed: Velocity, available: Velocity) =
        Velocity(available.x, 0f)
}

@Composable
private fun HomeFilters(selectedFilter: HaFilterCategory, onSelectFilter: (HaFilterCategory) -> Unit) {
    val state = rememberLazyListState()
    // All devices and Back change the filter from outside this strip.
    LaunchedEffect(selectedFilter) {
        val index = HaFilterCategory.entries.indexOf(selectedFilter)
        val layout = state.layoutInfo
        val item = layout.visibleItemsInfo.firstOrNull { it.index == index }
        when {
            item == null -> state.animateScrollToItem(index)
            item.offset < 0 -> state.animateScrollBy(item.offset.toFloat())
            item.offset + item.size > layout.viewportEndOffset ->
                state.animateScrollBy((item.offset + item.size - layout.viewportEndOffset).toFloat())
        }
    }
    LazyRow(
        state = state,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).nestedScroll(HomeFilterScroll),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items(HaFilterCategory.entries, key = { it.name }) { cat ->
            val selected = cat == selectedFilter
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .selectable(selected, role = Role.Tab) { onSelectFilter(cat) },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (selected) LauncherColors.HomeEmerald.copy(alpha = 0.22f) else LauncherColors.Surface,
                    border = BorderStroke(1.dp, if (selected) LauncherColors.HomeEmerald else LauncherColors.Border)
                ) {
                    Text(
                        text = if (cat == HaFilterCategory.FAVORITES) "Home" else cat.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) LauncherColors.HomeEmerald else LauncherColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PinDevice(entity: HaEntity, isPinned: Boolean, onTogglePin: () -> Unit) {
    IconButton(onClick = onTogglePin) {
        Icon(
            imageVector = if (isPinned) Icons.Rounded.Star else Icons.Rounded.StarBorder,
            contentDescription = if (isPinned) "Unpin ${entity.friendlyName}" else "Pin ${entity.friendlyName}",
            tint = if (isPinned) LauncherColors.WarmAmber else LauncherColors.TextMuted,
            modifier = Modifier.size(20.dp)
        )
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
    val area = entity.areaName?.takeUnless { it.isBlank() || it.equals(entity.friendlyName, true) }
    val subtitle = listOfNotNull(entity.displayState, area).joinToString(" · ")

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
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = entity.friendlyName,
                    style = MaterialTheme.typography.titleSmall,
                    color = LauncherColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (entity.isActive) accent else LauncherColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            PinDevice(entity, isPinned, onTogglePin)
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
    val area = entity.areaName?.takeUnless { it.isBlank() || it.equals(entity.friendlyName, true) }
    val subtitle = if (dimmable) {
        area ?: "On"
    } else {
        val current = entity.currentTemp?.let { "Now ${it.degrees()}" } ?: entity.state.replaceFirstChar { it.uppercase() }
        listOfNotNull(area, current).joinToString(" · ")
    }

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
        Column(modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)) {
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
                        maxLines = 2,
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
                PinDevice(entity, isPinned, onTogglePin)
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
                TargetTemperature(entity.targetTemp, online, onTempAdjust)
            }
        }
    }
}

@Composable
private fun HaTodoListCard(
    online: Boolean,
    todoEntity: HaEntity,
    items: List<HaTodoItem>,
    drafts: HomeTodoDrafts,
    onAddTodoItem: (String, String, (Boolean) -> Unit) -> Unit,
    onSetCompleted: (HaTodoItem, Boolean) -> Unit
) {
    val listId = todoEntity.entityId
    val submit = { drafts.submit(listId, online, onAddTodoItem) }
    val completed = remember(items) { items.filter { it.isCompleted } }
    val remaining = items.size - completed.size
    val visible = items.filterNotTo(mutableListOf()) { it.isCompleted }
    var expanded by remember(drafts, listId) { mutableStateOf(false) }
    var limit by remember(expanded) { mutableStateOf(10) }
    var recent by remember(drafts, listId) { mutableStateOf<RecentCheck?>(null) }
    // Keep the checked row in place briefly so a double tap cannot hit its neighbor.
    val undo = recent?.insertForUndo(visible, completed)
    LaunchedEffect(recent, undo) {
        if (recent != null) {
            kotlinx.coroutines.delay(if (undo == null) 30000L else 6000L)
            recent = null
        }
    }
    val update: (HaTodoItem) -> Unit = { item ->
        recent = if (item.isCompleted) null else RecentCheck(item, visible.indexOf(item))
        onSetCompleted(item, !item.isCompleted)
    }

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
            Text(
                if (remaining == 1) "1 item remaining" else "$remaining items remaining",
                style = MaterialTheme.typography.bodySmall,
                color = LauncherColors.TextSecondary
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = drafts[listId],
                    onValueChange = { drafts[listId] = it },
                    placeholder = { Text("Add to ${todoEntity.friendlyName}…", color = LauncherColors.TextMuted) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LauncherColors.HomeEmerald,
                        unfocusedBorderColor = LauncherColors.Border,
                        focusedTextColor = LauncherColors.TextPrimary,
                        unfocusedTextColor = LauncherColors.TextPrimary
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.weight(1f)
                )
                IconButton(enabled = drafts.canSubmit(listId, online), onClick = submit) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Add item",
                        tint = LauncherColors.HomeEmerald
                    )
                }
            }
            visible.forEach { item ->
                TodoRow(item, online, undo = item == undo, update = update)
            }
            val history = completed.filterNot { it == undo }
            if (history.isNotEmpty()) {
                TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
                    Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
                    Text("Completed", Modifier.weight(1f))
                    Text(history.size.toString())
                }
                if (expanded) {
                    history.take(limit).forEach { TodoRow(it, online, undo = false, update = update) }
                    if (history.size > limit) TextButton(onClick = { limit += 10 }) { Text("Show more") }
                }
            }
        }
    }
}

@Composable
private fun TodoRow(item: HaTodoItem, online: Boolean, undo: Boolean, update: (HaTodoItem) -> Unit) {
    val haptic = LocalHapticFeedback.current
    // A tap on the name or whitespace must never write to Home Assistant.
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val icon = if (item.isCompleted) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked
        if (undo) {
            Icon(icon, null, Modifier.padding(12.dp).size(24.dp), tint = LauncherColors.HomeEmerald)
        } else {
            IconButton(
                enabled = online,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    update(item)
                }
            ) {
                val action = if (item.isCompleted) "Restore" else "Complete"
                Icon(icon, "$action ${item.summary}", tint = if (online) LauncherColors.HomeEmerald else LauncherColors.TextMuted)
            }
        }
        Text(
            item.summary, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
            color = if (item.isCompleted) LauncherColors.TextSecondary else LauncherColors.TextPrimary,
            textDecoration = if (item.isCompleted) androidx.compose.ui.text.style.TextDecoration.LineThrough else null
        )
        if (undo) TextButton(onClick = { update(item) }, enabled = online) { Text("Undo") }
    }
}

internal fun entityAccentColor(entity: HaEntity): Color = when (entity.domain) {
    "light" -> LauncherColors.WarmAmber
    "lock" -> if (entity.state == "locked") LauncherColors.HomeEmerald else LauncherColors.AlertCoral
    "climate", "media_player", "vacuum" -> LauncherColors.OpenClawCyan
    else -> LauncherColors.HomeEmerald
}

@Composable
internal fun TargetTemperature(target: Double, online: Boolean, onTempAdjust: (Double) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Target ${target.degrees()}",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
            color = LauncherColors.OpenClawCyan
        )
        val colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = LauncherColors.OpenClawCyan.copy(alpha = 0.15f),
            contentColor = LauncherColors.OpenClawCyan
        )
        FilledTonalIconButton(enabled = online, colors = colors, onClick = { onTempAdjust(target - 1.0) }) {
            Icon(Icons.Rounded.Remove, "Decrease temp", modifier = Modifier.size(20.dp))
        }
        FilledTonalIconButton(enabled = online, colors = colors, onClick = { onTempAdjust(target + 1.0) }) {
            Icon(Icons.Rounded.Add, "Increase temp", modifier = Modifier.size(20.dp))
        }
    }
}
