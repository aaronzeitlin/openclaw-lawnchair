package com.zeitlinfamily.openclawlauncher.ui

import com.zeitlinfamily.openclawlauncher.person.FavoriteDraft
import com.zeitlinfamily.openclawlauncher.person.favoritePerson
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CancellationException
import com.zeitlinfamily.openclawlauncher.data.briefing.ReplyExcerpt
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zeitlinfamily.openclawlauncher.data.briefing.Discussion
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors
import com.zeitlinfamily.openclawlauncher.ui.theme.OpenClawLauncherTheme
import java.time.format.DateTimeFormatter

/** One lazily attached host per Home activity. The modal owns Back and leaves no touch layer on Home. */
class BriefingPanel {
    private var attached = false
    private var visible by mutableStateOf(false)

    fun close() { visible = false }

    fun show(activity: Activity, handoff: DeckHandoff) {
        val runtime = OpenClawRuntime.getInstance(activity)
        if (!attached) {
            val host = ComposeView(activity).apply {
                setContent {
                    OpenClawLauncherTheme {
                        BriefingSheet(runtime, handoff, visible, ::close) { story ->
                            if (handoff.ask(null, story.draft)) close()
                            else Toast.makeText(activity, "Open your personal OpenClaw chat first", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            activity.addContentView(host, ViewGroup.LayoutParams(0, 0))
            attached = true
        }
        visible = true
    }
}

private fun Context.openThread(story: Discussion) {
    fun open(browser: String?): Boolean = try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(story.url))
            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(browser)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
    if (!open("org.mozilla.firefox") && !open(null)) {
        Toast.makeText(this, "No browser available", Toast.LENGTH_SHORT).show()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BriefingSheet(
    runtime: OpenClawRuntime,
    handoff: DeckHandoff,
    visible: Boolean,
    close: () -> Unit,
    ask: (Discussion) -> Unit
) {
    val briefing = runtime.briefing
    val state by briefing.state.collectAsState()
    val issue = state.issue
    val list = key(issue?.savedAt) { rememberLazyListState() }
    if (!visible) return
    // An open sheet should also refresh at the Pacific day boundary with auto-save off.
    LaunchedEffect(state.edition) { briefing.refresh(explicit = true) }
    val context = LocalContext.current
    val person = favoritePerson()
    var expanded by remember(issue?.savedAt) { mutableStateOf<Discussion?>(null) }
    val cache = remember(issue?.savedAt) { mutableStateMapOf<Long, Result<List<ReplyExcerpt>>>() }
    val selected = expanded
    if (selected != null && selected.id !in cache) {
        LaunchedEffect(selected.id) {
            cache[selected.id] = try {
                Result.success(briefing.replies(selected))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = LauncherColors.SolidObsidian,
        properties = ModalBottomSheetProperties(
            isAppearanceLightStatusBars = false, isAppearanceLightNavigationBars = false
        )
    ) {
        LazyColumn(state = list, contentPadding = PaddingValues(start = 20.dp, end = 12.dp, bottom = 20.dp)) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Morning briefing", style = MaterialTheme.typography.headlineSmall,
                        color = LauncherColors.TextPrimary, modifier = Modifier.weight(1f).semantics { heading() })
                    NetworkButton(runtime)
                }
                Spacer(Modifier.height(12.dp))
                BriefingToday(runtime, handoff, close)
                Spacer(Modifier.height(14.dp))
                val date = (issue?.edition ?: state.edition).format(DateTimeFormatter.ofPattern("EEE, MMM d"))
                Text("Hacker News · $date", color = LauncherColors.WarmAmber,
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
            }
            if (!state.current) item {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when {
                            issue != null && state.failed -> "Showing a saved edition. The latest is unavailable."
                            issue != null -> "Showing a saved edition while checking for updates…"
                            state.failed -> "Couldn’t load the discussions. Try again when connected."
                            else -> "Gathering five discussions…"
                        },
                        color = LauncherColors.TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    if (state.failed) {
                        TextButton(onClick = { briefing.refresh(explicit = true) }) { Text("Retry") }
                    } else {
                        CircularProgressIndicator(Modifier.padding(12.dp).size(22.dp), strokeWidth = 2.dp)
                    }
                }
            }
            if (issue != null) {
                itemsIndexed(issue.stories, key = { _, story -> story.id }) { rank, story ->
                    val showing = story == expanded
                    HorizontalDivider(color = LauncherColors.BorderSubtle)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.weight(1f)
                                .clickable(role = Role.Button, onClickLabel = if (showing) "Hide replies" else "Preview replies") {
                                    expanded = if (showing) null else story
                                    if (!showing) list.requestScrollToItem(rank + if (state.current) 1 else 2)
                                }
                                .padding(vertical = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text((rank + 1).toString(), style = MaterialTheme.typography.titleMedium,
                                color = LauncherColors.WarmAmber)
                            Column {
                                Text(story.title, style = MaterialTheme.typography.titleMedium,
                                    color = LauncherColors.TextPrimary)
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(top = 4.dp)) {
                                    Text(
                                        story.points.toString() + (if (story.points == 1) " point" else " points") +
                                            " · " + story.comments + (if (story.comments == 1) " comment" else " comments"),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = LauncherColors.TextSecondary,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Icon(if (showing) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, Modifier.size(18.dp),
                                        tint = LauncherColors.TextSecondary)
                                }
                            }
                        }
                        IconButton(onClick = { context.openThread(story) }) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Open discussion in browser", Modifier.size(19.dp),
                                tint = LauncherColors.TextSecondary)
                        }
                        IconButton(onClick = { ask(story) }) {
                            Icon(Icons.Rounded.Forum, "Ask OpenClaw about " + story.title,
                                tint = LauncherColors.OpenClawCyan, modifier = Modifier.size(20.dp))
                        }
                    }
                    if (showing) {
                        BriefingReplies(cache[story.id], { cache.remove(story.id) }, { context.openThread(story) }) {
                            if (person != null) FavoriteDraft(person, story.title + "\n" + story.url, compact = true)
                        }
                    }
                }
                item {
                    HorizontalDivider(color = LauncherColors.BorderSubtle)
                    Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.CheckCircle, null, Modifier.size(18.dp), tint = LauncherColors.HomeEmerald)
                        Text(if (state.current) "You’re caught up." else "End of saved edition",
                            color = LauncherColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().toggleable(state.automatic, role = Role.Switch, onValueChange = briefing::autoSave)
                    .padding(vertical = 8.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Auto-refresh briefing", color = LauncherColors.TextPrimary, style = MaterialTheme.typography.titleSmall)
                        Text(if (state.automatic) "Save five headlines on this phone at 7 AM Pacific or when Ghost next wakes."
                            else "Get the daily edition when you open the briefing.", color = LauncherColors.TextSecondary,
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = state.automatic, onCheckedChange = null)
                }
            }
        }
    }
}
