package com.zeitlinfamily.openclawlauncher.ui

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddReaction
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zeitlinfamily.openclawlauncher.data.openclaw.MessageReaction
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAgent
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.sin

private fun decodePortrait(source: String) = runCatching {
    val bytes = Base64.decode(source.substringAfter(','), Base64.DEFAULT)
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    require(options.outHeight in 1..8192 && options.outWidth in 1..8192)
    options.inJustDecodeBounds = false
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize.coerceAtLeast(1) > 256) {
        options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
    }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
}.getOrNull()

@Composable
internal fun AgentPortrait(agent: OpenClawAgent, modifier: Modifier = Modifier) {
    val accent = Color(agent.accentHex)
    val source = agent.portrait
    val portrait by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, source) {
        value = null
        if (source != null) value = withContext(Dispatchers.Default) { decodePortrait(source) }
    }
    Box(modifier.clip(CircleShape).background(accent.copy(alpha = 0.17f)), contentAlignment = Alignment.Center) {
        val bitmap = portrait
        if (bitmap != null) {
            Image(bitmap, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            val initials = agent.displayName.split(' ').mapNotNull { it.firstOrNull() }.take(2).joinToString("")
            Text(agent.emoji?.takeIf { it.isNotBlank() } ?: initials, color = accent, maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 14.sp))
        }
    }
}

@Composable
internal fun ReplyIndicator(name: String, working: Boolean, accent: Color) {
    val transition = rememberInfiniteTransition(label = "Reply")
    val progress by transition.animateFloat(
        0f, 1f, infiniteRepeatable(tween(1050, easing = LinearEasing)), label = "Typing dots"
    )
    Row(
        Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(3) { index ->
            Box(Modifier.size(6.dp).graphicsLayer {
                alpha = 0.6f + 0.4f * sin(2 * PI * (progress - index * 0.16)).toFloat()
            }.background(accent, CircleShape))
        }
        Text(
            if (working) "$name is working…" else "$name is typing…",
            modifier = Modifier.padding(start = 6.dp),
            color = LauncherColors.TextSecondary, style = MaterialTheme.typography.bodySmall
        )
    }
}

private val quickReactions = listOf("👍", "❤️", "😂", "😮", "🙏", "👎")

@Composable
internal fun ReactionBar(
    reactions: List<MessageReaction>,
    showAction: Boolean,
    connected: Boolean,
    shareText: String?,
    onReact: (String, Boolean) -> Unit
) {
    var expanded by remember(connected, showAction) { mutableStateOf(false) }
    val canReact = showAction && connected
    fun toggle(emoji: String) {
        if (!canReact) return
        expanded = false
        onReact(emoji, reactions.any { it.emoji == emoji && it.mine })
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        reactions.forEach { reaction ->
            val color = if (reaction.mine) LauncherColors.OpenClawCyan.copy(alpha = 0.2f) else LauncherColors.SurfaceElevated
            Text(
                if (reaction.count > 1) "${reaction.emoji} ${reaction.count}" else reaction.emoji,
                color = LauncherColors.TextPrimary, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.clip(CircleShape).background(color)
                    .clickable(enabled = canReact, onClickLabel = if (reaction.mine) "Remove reaction" else "React") {
                        toggle(reaction.emoji)
                    }.padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }
        if (showAction) {
            Box {
                IconButton(enabled = connected, onClick = { expanded = true }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.AddReaction, contentDescription = "Add reaction",
                        tint = if (connected) LauncherColors.TextSecondary else LauncherColors.TextMuted,
                        modifier = Modifier.size(19.dp))
                }
                DropdownMenu(expanded = expanded && connected, onDismissRequest = { expanded = false },
                    shape = MaterialTheme.shapes.extraLarge, containerColor = LauncherColors.SurfaceElevated.copy(alpha = 1f)) {
                    Row(Modifier.padding(horizontal = 4.dp)) {
                        quickReactions.forEach { emoji ->
                            val selected = reactions.any { it.emoji == emoji && it.mine }
                            val action = if (selected) "Remove $emoji" else "React with $emoji"
                            IconButton(
                                onClick = { toggle(emoji) },
                                modifier = Modifier.size(44.dp).semantics { contentDescription = action }
                                    .background(if (selected) LauncherColors.OpenClawCyan.copy(alpha = 0.2f) else Color.Transparent, CircleShape)
                            ) { Text(emoji, maxLines = 1, autoSize = TextAutoSize.StepBased(10.sp, 21.sp)) }
                        }
                    }
                    if (shareText != null) com.zeitlinfamily.openclawlauncher.person.favoritePerson()?.let {
                        com.zeitlinfamily.openclawlauncher.person.FavoriteDraft(it, shareText)
                    }
                }
            }
        }
    }
}
