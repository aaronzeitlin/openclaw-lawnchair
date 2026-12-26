package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HaEntity
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeAssistantDashboard
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors

@Composable
internal fun HomeAssistantQuickActions(
    dashboard: HomeAssistantDashboard,
    homeAssistantUrl: String,
    onToggle: (HaEntity) -> Unit,
    onLivingRoomTvPower: () -> Unit,
    onPreviewSignIn: (() -> Unit)?,
    onShowToast: (String) -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    val camerasUrl = dashboard.camerasUrl(homeAssistantUrl)
    val spacing = Arrangement.spacedBy(10.dp)
    Column(verticalArrangement = spacing) {
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = spacing) {
            val goodnight = dashboard.goodnight
            ActionTile(
                title = "Goodnight",
                subtitle = when (goodnight?.state) {
                    "on" -> "Running…"
                    "off" -> "TV & lights off"
                    else -> "Unavailable"
                },
                icon = Icons.Rounded.Bedtime,
                accent = LauncherColors.OpenClawCyan,
                active = goodnight?.isActive == true,
                enabled = dashboard.canRunGoodnight,
                modifier = Modifier.weight(1f),
                onClick = { goodnight?.let(onToggle) },
            )
            ActionTile(
                title = "Cameras",
                subtitle = when {
                    camerasUrl != null -> "Open live views"
                    onPreviewSignIn != null -> "Sign in to view"
                    else -> "Unavailable"
                },
                icon = Icons.Rounded.Videocam,
                accent = LauncherColors.HomeEmerald,
                enabled = dashboard.online && (camerasUrl != null || onPreviewSignIn != null),
                modifier = Modifier.weight(1f),
                onClick = {
                    if (camerasUrl != null) {
                        runCatching { uriHandler.openUri(camerasUrl) }
                            .onFailure { onShowToast("Couldn’t open the camera dashboard") }
                    } else {
                        onPreviewSignIn?.invoke()
                    }
                },
            )
        }
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = spacing) {
            LightTile(
                title = if (dashboard.livingRoomLight?.domain == "light") "Living room lights" else "Living room lamp",
                light = dashboard.livingRoomLight,
                dashboard = dashboard,
                onToggle = onToggle,
                modifier = Modifier.weight(1f),
            )
            val tv = dashboard.tv
            ActionTile(
                title = "Living room TV",
                subtitle = when {
                    tv == null -> "Unavailable"
                    dashboard.online && !dashboard.canPowerTv -> "Unavailable"
                    tv.state == "off" -> "Off"
                    else -> tv.displayState
                },
                icon = Icons.Rounded.Tv,
                accent = LauncherColors.HomeEmerald,
                active = tv?.isActive == true,
                enabled = dashboard.canPowerTv,
                modifier = Modifier.weight(1f),
                showPower = true,
                onClick = onLivingRoomTvPower,
            )
        }
        if (dashboard.entryLamp != null || dashboard.sunRoomLights != null) {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = spacing) {
                LightTile("Entry lamp", dashboard.entryLamp, dashboard, onToggle, Modifier.weight(1f))
                LightTile("Sun room lights", dashboard.sunRoomLights, dashboard, onToggle, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun LightTile(
    title: String,
    light: HaEntity?,
    dashboard: HomeAssistantDashboard,
    onToggle: (HaEntity) -> Unit,
    modifier: Modifier,
) {
    ActionTile(
        title = title,
        subtitle = light?.displayState ?: "Unavailable",
        icon = Icons.Rounded.Lightbulb,
        accent = LauncherColors.WarmAmber,
        active = light?.isActive == true,
        enabled = dashboard.canToggleLight(light),
        modifier = modifier,
        showPower = true,
        onClick = { light?.let(onToggle) },
    )
}

@Composable
private fun ActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    enabled: Boolean,
    modifier: Modifier,
    active: Boolean = false,
    showPower: Boolean = false,
    onClick: () -> Unit,
) {
    val highlight = enabled && active
    val tint = if (enabled) accent else LauncherColors.TextMuted
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxHeight(),
        shape = RoundedCornerShape(20.dp),
        color = if (highlight) accent.copy(alpha = 0.13f) else LauncherColors.SurfaceElevated,
        border = BorderStroke(1.dp, if (highlight) accent.copy(alpha = 0.4f) else LauncherColors.BorderSubtle),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    modifier = Modifier.size(32.dp).background(tint.copy(alpha = 0.14f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                }
                if (showPower) {
                    Icon(
                        Icons.Rounded.PowerSettingsNew,
                        contentDescription = null,
                        tint = if (highlight) tint else LauncherColors.TextMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = if (enabled) LauncherColors.TextPrimary else LauncherColors.TextSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = if (highlight) tint else LauncherColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
