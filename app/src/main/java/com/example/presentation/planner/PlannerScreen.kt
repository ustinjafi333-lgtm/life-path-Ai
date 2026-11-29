package com.example.presentation.planner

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.EventNote
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Healing
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.analytics.OutdoorMetricsEngine
import com.example.domain.analytics.PerformanceAnalyticsEngine
import com.example.domain.model.DailyTask
import com.example.domain.model.OutdoorRecordKind
import com.example.domain.model.TaskStatus
import com.example.domain.model.UiState
import com.example.presentation.LifePathViewModel
import com.example.ui.components.EmptyStateView
import com.example.ui.components.LifePathCard
import com.example.ui.components.OfflineBanner
import com.example.ui.components.PriorityBadge
import com.example.ui.theme.LocalLifePathColors
import com.example.utils.DateFormatUtils
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlannerScreen(
    viewModel: LifePathViewModel,
    isOnline: Boolean,
    onCreateTask: (Long) -> Unit,
    onTaskClick: (String) -> Unit,
    onOpenOutdoor: () -> Unit = {},
    onOpenExtracurricular: () -> Unit = {}
) {
    val allTasks by viewModel.tasks.collectAsStateWithLifecycle()
    val outdoorRecords by viewModel.outdoorActivities.collectAsStateWithLifecycle()
    val dailyPlanDraftState by viewModel.dailyPlanDraftState.collectAsStateWithLifecycle()
    val recoveryPlanState by viewModel.recoveryPlanState.collectAsStateWithLifecycle()

    val today = remember { LocalDate.now() }
    val todayEpoch = remember(today) { today.toEpochDay() }
    var selectedEpochDay by remember { mutableLongStateOf(todayEpoch) }

    val weekDays = remember(today) {
        (-1L..5L).map { offset -> today.plusDays(offset) }
    }

    val dayTasks = remember(allTasks, selectedEpochDay) {
        allTasks.filter { it.scheduledDateEpochDay == selectedEpochDay }
            .sortedWith(compareBy<DailyTask> { it.status == TaskStatus.COMPLETED }.thenBy { it.scheduledTimeLabel })
    }
    val completedCount = dayTasks.count { it.status == TaskStatus.COMPLETED }
    val dayProgress = if (dayTasks.isNotEmpty()) completedCount.toFloat() / dayTasks.size.toFloat() else 0f
    val missedCount = remember(allTasks, todayEpoch) {
        PerformanceAnalyticsEngine.detectMissedPatternCount(allTasks, todayEpoch)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Planner") },
                actions = {
                    FilledTonalButton(
                        onClick = { viewModel.generateAiDailyPlan(selectedEpochDay) },
                        enabled = isOnline,
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .testTag("planner_ai_generate_button")
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("AI Plan")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { onCreateTask(selectedEpochDay) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("planner_add_task_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add Task")
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!isOnline) {
                item { OfflineBanner(isOnline = false) }
            }

            // 7-Day Interactive Strip
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    weekDays.forEach { date ->
                        val epoch = date.toEpochDay()
                        val selected = epoch == selectedEpochDay
                        val isToday = epoch == todayEpoch
                        val hasTasks = allTasks.any { it.scheduledDateEpochDay == epoch }
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { selectedEpochDay = epoch }
                                .testTag("planner_day_$epoch"),
                            shape = MaterialTheme.shapes.medium,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (isToday && !selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()).take(3),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = date.dayOfMonth.toString(),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (hasTasks) "•" else " ",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }

            // Selected Day Summary Progress Card
            item {
                LifePathCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = DateFormatUtils.formatFull(selectedEpochDay),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "$completedCount of ${dayTasks.size} tasks completed",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "${(dayProgress * 100).toInt()}%",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { dayProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp),
                        color = LocalLifePathColors.current.success,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        strokeCap = StrokeCap.Round
                    )
                }
            }

            // Smart Recovery Banner if missed/skipped tasks exist
            if (missedCount > 0) {
                item {
                    LifePathCard(containerColor = LocalLifePathColors.current.warningContainer) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "$missedCount missed or skipped task(s) detected",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Let Gemini AI sustainably rebalance your schedule.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = { viewModel.requestSmartRecovery(null) },
                                enabled = isOnline,
                                modifier = Modifier.testTag("planner_smart_recovery_button")
                            ) {
                                Icon(Icons.Rounded.Healing, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Recover")
                            }
                        }
                    }
                }
            }

            if (dayTasks.isEmpty()) {
                item {
                    EmptyStateView(
                        icon = Icons.Rounded.CalendarMonth,
                        title = "No tasks scheduled",
                        subtitle = "Add a task manually or tap AI Plan to build a realistic schedule for this day.",
                        action = {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(onClick = { onCreateTask(selectedEpochDay) }) {
                                    Text("Add Task")
                                }
                                Button(
                                    onClick = { viewModel.generateAiDailyPlan(selectedEpochDay) },
                                    enabled = isOnline
                                ) {
                                    Text("AI Generate Plan")
                                }
                            }
                        }
                    )
                }
            } else {
                items(dayTasks, key = { it.id }) { task ->
                    PlannerTaskCard(
                        task = task,
                        onClick = { onTaskClick(task.id) },
                        onComplete = { viewModel.completeTask(task) },
                        onSkip = { viewModel.skipTask(task) },
                        onReschedule = { viewModel.rescheduleTaskToTomorrow(task) },
                        onDelete = { viewModel.deleteTask(task) }
                    )
                }
            }

            // Outdoor & Extracurricular Activities for Selected Day + Quick Shortcuts
            item {
                val dayOutdoor = outdoorRecords.filter { it.dateEpochDay == selectedEpochDay }
                LifePathCard {
                    Text("Outdoor & Extracurricular", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    if (dayOutdoor.isEmpty()) {
                        Text(
                            text = "No outdoor GPS or extracurricular activities recorded for this day.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        dayOutdoor.forEach { rec ->
                            Text(
                                text = if (rec.recordKind == OutdoorRecordKind.GPS_OUTDOOR) {
                                    "• ${rec.displayTitle()} (${OutdoorMetricsEngine.formatDistanceKm(rec.distanceMeters)}, ${OutdoorMetricsEngine.formatDuration(rec.durationSeconds)})"
                                } else {
                                    "• ${rec.displayTitle()} (${rec.displayTypeLabel()}, ${rec.durationSeconds / 60}m)"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = onOpenOutdoor,
                            modifier = Modifier.weight(1f).testTag("planner_open_outdoor")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.DirectionsRun, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("GPS Track")
                        }
                        OutlinedButton(
                            onClick = onOpenExtracurricular,
                            modifier = Modifier.weight(1f).testTag("planner_open_extracurricular")
                        ) {
                            Icon(Icons.Rounded.EventNote, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Log Activity")
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(72.dp)) }
        }
    }

    // AI Daily Plan Review Dialog
    when (val planState = dailyPlanDraftState) {
        is UiState.Loading -> {
            AlertDialog(
                onDismissRequest = { viewModel.dismissDailyPlanDraft() },
                title = { Text("Generating AI Daily Plan") },
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                        Text("Planning focused blocks aligned with your active goals...")
                    }
                },
                confirmButton = {}
            )
        }
        is UiState.Error -> {
            AlertDialog(
                onDismissRequest = { viewModel.dismissDailyPlanDraft() },
                title = { Text("AI Daily Plan") },
                text = { Text(planState.message) },
                confirmButton = { TextButton(onClick = { viewModel.dismissDailyPlanDraft() }) { Text("OK") } }
            )
        }
        is UiState.Success -> {
            val draft = planState.data
            AlertDialog(
                onDismissRequest = { viewModel.dismissDailyPlanDraft() },
                title = { Text("Approve Daily Plan") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(draft.summary, style = MaterialTheme.typography.bodyMedium)
                        draft.tasks.forEach { t ->
                            Text(
                                text = "• ${t.scheduledTimeLabel}: ${t.title} (${t.plannedMinutes} min)",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { viewModel.approveDailyPlanDraft() },
                        modifier = Modifier.testTag("planner_approve_ai_plan_button")
                    ) { Text("Add to Planner") }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.dismissDailyPlanDraft() }) { Text("Cancel") }
                }
            )
        }
        UiState.Idle -> Unit
    }

    // Smart Recovery Modal
    when (val recState = recoveryPlanState) {
        is UiState.Loading -> {
            AlertDialog(
                onDismissRequest = { viewModel.dismissRecoveryPlan() },
                title = { Text("Smart Recovery") },
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                        Text("Rebalancing missed items...")
                    }
                },
                confirmButton = {}
            )
        }
        is UiState.Error -> {
            AlertDialog(
                onDismissRequest = { viewModel.dismissRecoveryPlan() },
                title = { Text("Smart Recovery") },
                text = { Text(recState.message) },
                confirmButton = { TextButton(onClick = { viewModel.dismissRecoveryPlan() }) { Text("OK") } }
            )
        }
        is UiState.Success -> {
            val plan = recState.data
            AlertDialog(
                onDismissRequest = { viewModel.dismissRecoveryPlan() },
                title = { Text("Approve Recovery Plan") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(plan.explanation, style = MaterialTheme.typography.bodyMedium)
                        plan.adjustedTasks.forEach { t ->
                            Text("• ${t.title} (${t.plannedMinutes}m, +${t.dayOffset}d)", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = { viewModel.approveRecoveryPlan() }) { Text("Approve") }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.dismissRecoveryPlan() }) { Text("Decline") }
                }
            )
        }
        UiState.Idle -> Unit
    }
}

@Composable
private fun PlannerTaskCard(
    task: DailyTask,
    onClick: () -> Unit,
    onComplete: () -> Unit,
    onSkip: () -> Unit,
    onReschedule: () -> Unit,
    onDelete: () -> Unit
) {
    val ext = LocalLifePathColors.current
    val isCompleted = task.status == TaskStatus.COMPLETED
    LifePathCard(
        onClick = onClick,
        modifier = Modifier.testTag("planner_task_${task.id}")
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onComplete, modifier = Modifier.testTag("planner_complete_${task.id}")) {
                Icon(
                    imageVector = if (isCompleted) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = "Complete task",
                    tint = if (isCompleted) ext.success else MaterialTheme.colorScheme.primary
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.titleSmall,
                    textDecoration = if (isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${task.scheduledTimeLabel} • ${task.plannedMinutes} min • ${task.category.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            PriorityBadge(task.priority)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            if (!isCompleted && task.status != TaskStatus.SKIPPED) {
                TextButton(onClick = onSkip) {
                    Icon(Icons.Rounded.FastForward, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Skip")
                }
                TextButton(onClick = onReschedule) {
                    Icon(Icons.Rounded.EventRepeat, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Tomorrow")
                }
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Rounded.Delete, contentDescription = "Delete task", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
        }
    }
}
