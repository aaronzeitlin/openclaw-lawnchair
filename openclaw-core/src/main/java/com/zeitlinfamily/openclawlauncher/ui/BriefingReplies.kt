package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.briefing.ReplyExcerpt
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors

@Composable
internal fun BriefingReplies(
    replies: Result<List<ReplyExcerpt>>?,
    retry: () -> Unit,
    open: () -> Unit,
    share: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(end = 8.dp, bottom = 12.dp),
        color = LauncherColors.SurfaceElevated, shape = RoundedCornerShape(18.dp)
    ) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 4.dp)) {
            when {
                replies == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                replies.isFailure -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Couldn’t load replies", Modifier.weight(1f), color = LauncherColors.TextSecondary)
                    TextButton(onClick = retry) { Text("Retry") }
                }
                replies.getOrThrow().isEmpty() -> Text("No replies to preview", color = LauncherColors.TextSecondary)
                else -> replies.getOrThrow().forEachIndexed { index, reply ->
                    if (index > 0) HorizontalDivider(Modifier.padding(vertical = 10.dp), color = LauncherColors.Border)
                    Text(reply.author, color = LauncherColors.WarmAmber, style = MaterialTheme.typography.labelMedium)
                    Text(reply.text, Modifier.padding(top = 3.dp), color = LauncherColors.TextPrimary,
                        style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = open) { Text("Full discussion") }
                share()
            }
        }
    }
}
