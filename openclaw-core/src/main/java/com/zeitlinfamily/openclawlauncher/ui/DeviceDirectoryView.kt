package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaEntity
import com.zeitlinfamily.openclawlauncher.data.homeassistant.hasKnownState
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors

@Composable
internal fun DeviceDirectory(
    devices: List<HaEntity>,
    pins: Set<String>,
    online: Boolean,
    active: Boolean,
    backDispatcher: DeckBackDispatcher,
    onToggle: (HaEntity) -> Unit,
    onPin: (String) -> Unit,
    onBrightness: (String, Int) -> Unit,
    onTemperature: (String, Double) -> Unit,
    onLists: () -> Unit,
    modifier: Modifier
) {
    var query by remember { mutableStateOf("") }
    var scope by remember { mutableStateOf(DeviceScope.DEVICES) }
    var expanded by remember(query, scope, active) { mutableStateOf<String?>(null) }
    val groups = remember(devices, scope, query) { directoryGroups(devices, scope, query) }
    val focus = LocalFocusManager.current
    fun clearSearch() {
        query = ""
        focus.clearFocus()
    }
    DeckBackHandler(backDispatcher) {
        when {
            !active -> return@DeckBackHandler false
            expanded != null -> expanded = null
            query.isNotEmpty() -> clearSearch()
            scope != DeviceScope.DEVICES -> scope = DeviceScope.DEVICES
            else -> return@DeckBackHandler false
        }
        true
    }
    Column(modifier) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = LauncherColors.TextSecondary) },
            trailingIcon = if (query.isEmpty()) null else {
                { IconButton(onClick = { clearSearch() }) { Icon(Icons.Rounded.Close, "Clear search") } }
            },
            placeholder = { Text("Search all devices", color = LauncherColors.TextSecondary) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = LauncherColors.HomeEmerald,
                unfocusedBorderColor = LauncherColors.Border,
                focusedTextColor = LauncherColors.TextPrimary,
                unfocusedTextColor = LauncherColors.TextPrimary
            ),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp)
        )
        if (query.isBlank()) {
            Row(Modifier.fillMaxWidth()) {
                DeviceScope.entries.forEach { tab ->
                    val selected = tab == scope
                    val tint = if (selected) LauncherColors.HomeEmerald else LauncherColors.TextSecondary
                    Column(
                        Modifier.weight(1f).selectable(selected, role = Role.Tab) {
                            focus.clearFocus()
                            scope = tab
                        },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                            Text(tab.label, style = MaterialTheme.typography.labelLarge, color = tint)
                        }
                        HorizontalDivider(color = if (selected) tint else LauncherColors.Border)
                    }
                }
            }
        } else {
            val count = groups.values.sumOf { it.size }
            Text(
                if (count == 1) "1 result across all devices" else "$count results across all devices",
                style = MaterialTheme.typography.labelMedium,
                color = LauncherColors.TextSecondary, modifier = Modifier.padding(vertical = 8.dp)
            )
        }
        LazyColumn(
            state = key(scope, query) { rememberLazyListState() },
            contentPadding = PaddingValues(bottom = 12.dp)
        ) {
            if (groups.isEmpty()) item {
                val hint = when {
                    query.isNotBlank() -> "Try a name, room or entity ID."
                    scope == DeviceScope.OFFLINE -> "No offline devices."
                    scope == DeviceScope.DETAILS -> "No additional controls or sensors."
                    else -> "No devices here. Try Details or Offline."
                }
                Text(hint, Modifier.padding(vertical = 20.dp), color = LauncherColors.TextSecondary)
            }
            groups.forEach { (heading, rows) ->
                item(key = "section:$heading") {
                    Text(
                        heading.title, Modifier.padding(top = 16.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.titleSmall, color = LauncherColors.HomeEmerald
                    )
                }
                items(rows, key = { it.entityId }) { entity ->
                    val id = entity.entityId
                    val open = expanded == id
                    val pinned = id in pins
                    Column {
                        Row(
                            Modifier.fillMaxWidth().clickable(
                                onClickLabel = if (open) "Hide controls" else "Show controls"
                            ) {
                                focus.clearFocus()
                                expanded = if (open) null else id
                            }.heightIn(min = 48.dp).padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (pinned) Icon(Icons.Rounded.Star, "Pinned", Modifier.size(16.dp), tint = LauncherColors.WarmAmber)
                            Text(
                                entity.friendlyName, Modifier.weight(1f), color = LauncherColors.TextPrimary,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = if (open) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis
                            )
                            val tint = when {
                                !entity.hasKnownState -> LauncherColors.TextMuted
                                heading == DeviceSection.ACCESS && entity.domain != "lock" && entity.isActive -> LauncherColors.WarmAmber
                                entity.domain == "lock" || entity.isActive -> entityAccentColor(entity)
                                else -> LauncherColors.TextSecondary
                            }
                            Text(
                                entity.displayState, Modifier.widthIn(max = 100.dp), color = tint,
                                style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null,
                                Modifier.size(18.dp), tint = LauncherColors.TextMuted)
                        }
                        if (open) {
                            val info = listOfNotNull(entity.areaName, id).joinToString(" · ")
                            Text(info, style = MaterialTheme.typography.bodySmall, color = LauncherColors.TextSecondary)
                            if (entity.domain == "light" && entity.isActive) {
                                var value by remember(entity.brightnessPct) { mutableFloatStateOf((entity.brightnessPct ?: 80).toFloat()) }
                                Slider(
                                    value = value, onValueChange = { value = it }, enabled = online,
                                    valueRange = 5f..100f, onValueChangeFinished = { onBrightness(id, value.toInt()) },
                                    modifier = Modifier.semantics { contentDescription = "Adjust brightness" }
                                )
                            }
                            if (entity.domain == "climate" && entity.hasKnownState && entity.targetTemp != null) {
                                TargetTemperature(entity.targetTemp, online) { onTemperature(id, it) }
                            }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                val action = entity.directoryAction
                                if (action != null) {
                                    TextButton(onClick = { onToggle(entity) }, enabled = online) { Text(action) }
                                } else if (entity.domain == "todo") {
                                    TextButton(onClick = onLists) { Text("Open lists") }
                                }
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = { onPin(id) }) {
                                    Icon(if (pinned) Icons.Rounded.Star else Icons.Rounded.StarBorder, null, Modifier.size(18.dp))
                                    Text(if (pinned) "Unpin" else "Pin to Home", Modifier.padding(start = 6.dp))
                                }
                            }
                        }
                        HorizontalDivider(color = LauncherColors.Border)
                    }
                }
            }
        }
    }
}
