package com.ataglance.widget.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ataglance.widget.data.WidgetStateStore
import com.ataglance.widget.data.tasks.GoogleTasksRepository
import com.ataglance.widget.domain.TaskSummaryCalculator
import com.ataglance.widget.model.TaskItem
import com.ataglance.widget.ui.theme.AtAGlanceTheme
import com.ataglance.widget.util.KeepShareHelper
import com.ataglance.widget.widget.AtAGlanceWidgetRenderer
import kotlinx.coroutines.launch
import java.time.LocalDate

class QuickTaskClearActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = WidgetStateStore(applicationContext)
        val googleTasksRepo = GoogleTasksRepository(applicationContext)

        setContent {
            AtAGlanceTheme {
                val snapshot by store.snapshotFlow.collectAsState(initial = null)
                val today = remember { LocalDate.now() }
                val activeTasks = remember(snapshot) {
                    snapshot?.tasks.orEmpty().filter { !it.completed }
                }

                QuickTaskClearSheet(
                    tasks = activeTasks,
                    today = today,
                    onToggleTask = { task ->
                        val settings = store.getSettings()
                        val updated = store.toggleTaskCompleted(task.id)
                        if (updated != null) {
                            googleTasksRepo.markRemoteTaskCompleted(settings, updated.id, updated.completed)
                        }
                        AtAGlanceWidgetRenderer.updateAllWidgets(applicationContext)
                    },
                    onTriageToDate = { task, dueDateIso ->
                        val settings = store.getSettings()
                        val remote = googleTasksRepo.createRemoteTask(
                            settings = settings,
                            title = task.title,
                            dueDateIso = dueDateIso,
                            notes = task.notes
                        )
                        store.triageInboxDump(
                            taskId = task.id,
                            dueDateIso = dueDateIso,
                            syncedReplacement = remote
                        )
                        AtAGlanceWidgetRenderer.updateAllWidgets(applicationContext)
                    },
                    onSendToKeep = { task ->
                        val shared = KeepShareHelper.sendToKeep(
                            context = this@QuickTaskClearActivity,
                            text = task.title
                        )
                        if (shared) {
                            store.deleteTask(task.id)
                            AtAGlanceWidgetRenderer.updateAllWidgets(applicationContext)
                        }
                    },
                    onDeleteTask = { task ->
                        val settings = store.getSettings()
                        if (task.syncedWithGoogle) {
                            googleTasksRepo.deleteRemoteTask(settings, task.id)
                        }
                        store.deleteTask(task.id)
                        AtAGlanceWidgetRenderer.updateAllWidgets(applicationContext)
                    },
                    onQuickAdd = {
                        startActivity(Intent(this, QuickBrainDumpActivity::class.java))
                        finish()
                    },
                    onOpenGoogleTasks = {
                        val launch = packageManager.getLaunchIntentForPackage("com.google.android.apps.tasks")
                        if (launch != null) {
                            startActivity(launch)
                        } else {
                            Toast.makeText(
                                this,
                                "Google Tasks app is not installed",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        finish()
                    },
                    onDismiss = { finish() }
                )
            }
        }
    }
}

@Composable
private fun QuickTaskClearSheet(
    tasks: List<TaskItem>,
    today: LocalDate,
    onToggleTask: suspend (TaskItem) -> Unit,
    onTriageToDate: suspend (TaskItem, String) -> Unit,
    onSendToKeep: suspend (TaskItem) -> Unit,
    onDeleteTask: suspend (TaskItem) -> Unit,
    onQuickAdd: () -> Unit,
    onOpenGoogleTasks: () -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val counts = TaskSummaryCalculator.compute(tasks, today)
    val inboxDumps = remember(tasks) {
        tasks.filter { it.isInboxDump }.sortedByDescending { it.createdAtEpochMs }
    }
    val scheduledTasks = remember(tasks) {
        tasks.filter { !it.isInboxDump }.sortedBy { it.dueDateIso.ifBlank { "9999-12-31" } }
    }
    val todayIso = remember(today) { today.toString() }
    val tomorrowIso = remember(today) { today.plusDays(1).toString() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() }
            ) { onDismiss() }
            .navigationBarsPadding()
            .padding(12.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() }
                ) {},
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        counts.overdue > 0 -> Color(0xFFFF5E3A)
                                        counts.inbox > 0 -> Color(0xFF8B5CF6)
                                        else -> Color(0xFFF59E0B)
                                    }
                                )
                        )
                        Text(
                            text = if (inboxDumps.isNotEmpty()) "Tasks & Inbox Triage" else "Quick Clear Tasks",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    TextButton(onClick = onDismiss) {
                        Text("Done")
                    }
                }

                Text(
                    text = buildString {
                        append("${counts.overdue} overdue · ${counts.dueToday} due today")
                        if (counts.inbox > 0) append(" · ${counts.inbox} inbox")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(12.dp))

                if (tasks.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "All caught up! Your nag pill is now clear.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (inboxDumps.isNotEmpty()) {
                            item(key = "header_inbox") {
                                Text(
                                    text = "Brain Dump Inbox · Triage to Tasks or Keep",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 2.dp, bottom = 2.dp)
                                )
                            }
                            items(inboxDumps, key = { it.id }) { dump ->
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = dump.title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                modifier = Modifier.weight(1f)
                                            )
                                            IconButton(
                                                onClick = { scope.launch { onDeleteTask(dump) } },
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteOutline,
                                                    contentDescription = "Delete brain dump",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            FilledTonalButton(
                                                onClick = { scope.launch { onTriageToDate(dump, todayIso) } },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text("Today", style = MaterialTheme.typography.labelSmall)
                                            }
                                            FilledTonalButton(
                                                onClick = { scope.launch { onTriageToDate(dump, tomorrowIso) } },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text("Tomorrow", style = MaterialTheme.typography.labelSmall)
                                            }
                                            OutlinedButton(
                                                onClick = { scope.launch { onSendToKeep(dump) } },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text("Keep", style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (scheduledTasks.isNotEmpty()) {
                            if (inboxDumps.isNotEmpty()) {
                                item(key = "header_tasks") {
                                    Text(
                                        text = "Scheduled Tasks",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                                    )
                                }
                            }
                            items(scheduledTasks, key = { it.id }) { task ->
                                val isOverdue = TaskSummaryCalculator.isOverdue(task, today)
                                val isDueToday = TaskSummaryCalculator.isDueToday(task, today)
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { scope.launch { onToggleTask(task) } }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = task.completed,
                                            onCheckedChange = { scope.launch { onToggleTask(task) } }
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = task.title,
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                            if (task.dueDateIso.isNotBlank()) {
                                                Text(
                                                    text = task.dueDateIso,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        val badgeColor = when {
                                            isOverdue -> Color(0xFFFF5E3A)
                                            isDueToday -> Color(0xFFD97706)
                                            else -> MaterialTheme.colorScheme.secondary
                                        }
                                        val badgeLabel = when {
                                            isOverdue -> "Overdue"
                                            isDueToday -> "Today"
                                            else -> "Later"
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = badgeColor.copy(alpha = 0.18f)
                                        ) {
                                            Text(
                                                text = badgeLabel,
                                                color = badgeColor,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onQuickAdd,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("+ Brain Dump")
                    }
                    OutlinedButton(
                        onClick = onOpenGoogleTasks,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Open Tasks App")
                    }
                }
            }
        }
    }
}
