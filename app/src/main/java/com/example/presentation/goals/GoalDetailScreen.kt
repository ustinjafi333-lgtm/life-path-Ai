package com.example.presentation.goals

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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Healing
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.analytics.OutdoorMetricsEngine
import com.example.domain.model.GoalStatus
import com.example.domain.model.OutdoorRecordKind
import com.example.domain.model.TaskStatus
import com.example.domain.model.UiState
import com.example.presentation.LifePathViewModel
import com.example.ui.components.AiBadgeChip
import com.example.ui.components.EmptyStateView
import com.example.ui.components.GoalStatusBadge
import com.example.ui.components.LifePathCard
import com.example.ui.components.PriorityBadge
import com.example.ui.components.SectionHeader
import com.example.ui.theme.LocalLifePathColors
import com.example.utils.DateFormatUtils
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoalDetailScreen(
    goalId: String,
    viewModel: LifePathViewModel,
    isOnline: Boolean,
    onBack: () -> Unit,
    onEditGoal: (String) -> Unit,
    onOpenBreakdownReview: () -> Unit,
    onTaskClick: (String) -> Unit,
    onOpenOutdoor: () -> Unit = {}
) {
    val goals by viewModel.goals.collectAsStateWithLifecycle()
    val allMilestones by viewModel.milestones.collectAsStateWithLifecycle()
    val allTasks by viewModel.tasks.collectAsStateWithLifecycle()
    val allOutdoor by viewModel.outdoorActivities.collectAsStateWithLifecycle()
    val predictionState by viewModel.predictionState.collectAsStateWithLifecycle()
    val recoveryState by viewModel.recoveryPlanState.collectAsStateWithLifecycle()

    val goal = remember(goals, goalId) { goals.firstOrNull { it.id == goalId } }
    val goalMilestones = remember(allMilestones, goalId) { allMilestones.filter { it.goalId == goalId }.sortedBy { it.orderIndex } }
    val goalTasks = remember(allTasks, goalId) { allTasks.filter { it.goalId == goalId }.sortedBy { it.scheduledDateEpochDay } }
    val goalOutdoor = remember(allOutdoor, goalId) { allOutdoor.filter { it.linkedGoalId == goalId } }

    var showAddMilestoneDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(goal?.id, goalMilestones.size, goalTasks.size) {
        if (goal != null) {
            viewModel.requestGoalPrediction(goal)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            viewModel.clearPrediction()
            viewModel.dismissRecoveryPlan()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(goal?.title ?: "Goal Details", maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("goal_detail_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (goal != null) {
                        IconButton(
                            onClick = { onEditGoal(goal.id) },
                            modifier = Modifier.testTag("goal_detail_edit")
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Edit Goal")
                        }
                        IconButton(
                            onClick = { showDeleteConfirm = true },
                            modifier = Modifier.testTag("goal_detail_delete")
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete Goal", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (goal == null) {
            EmptyStateView(
                icon = Icons.Rounded.Insights,
                title = "Goal not found",
                subtitle = "This goal may have been removed.",
                modifier = Modifier.padding(innerPadding),
                action = { Button(onClick = onBack) { Text("Back to Goals") } }
            )
            return@Scaffold
        }

        val today = LocalDate.now().toEpochDay()
        val isOverdue = goal.isOverdue(today)
        val ext = LocalLifePathColors.current

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Summary Card
            item {
                LifePathCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(goal.category.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PriorityBadge(goal.priority)
                            GoalStatusBadge(goal.status, isOverdue)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(goal.title, style = MaterialTheme.typography.titleLarge)
                    if (goal.description.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(goal.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Start: ${DateFormatUtils.formatShort(goal.startDateEpochDay)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Target: ${DateFormatUtils.formatWithYear(goal.targetDateEpochDay)}", style = MaterialTheme.typography.bodySmall, color = if (isOverdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { goal.completionPercent / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp),
                        color = if (goal.status == GoalStatus.COMPLETED) ext.success else MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        strokeCap = StrokeCap.Round
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("${goal.completionPercent}% complete", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(14.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val nextStatus = when (goal.status) {
                            GoalStatus.ACTIVE -> GoalStatus.PAUSED
                            GoalStatus.PAUSED -> GoalStatus.ACTIVE
                            GoalStatus.COMPLETED -> GoalStatus.ACTIVE
                        }
                        OutlinedButton(
                            onClick = { viewModel.updateGoalStatus(goal.id, nextStatus) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("goal_toggle_pause")
                        ) {
                            Icon(
                                if (goal.status == GoalStatus.ACTIVE) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (goal.status == GoalStatus.ACTIVE) "Pause" else "Resume")
                        }
                        if (goal.status != GoalStatus.COMPLETED) {
                            Button(
                                onClick = { viewModel.updateGoalStatus(goal.id, GoalStatus.COMPLETED) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("goal_mark_complete")
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Complete")
                            }
                        }
                    }
                }
            }

            // AI Actions Row
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilledTonalButton(
                        onClick = {
                            viewModel.requestGoalBreakdown(
                                goalId = goal.id,
                                title = goal.title,
                                description = goal.description,
                                category = goal.category,
                                priority = goal.priority,
                                targetDateEpochDay = goal.targetDateEpochDay
                            )
                            onOpenBreakdownReview()
                        },
                        enabled = isOnline,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("goal_ai_breakdown_button")
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("AI Breakdown")
                    }
                    OutlinedButton(
                        onClick = { viewModel.requestSmartRecovery(goal) },
                        enabled = isOnline,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("goal_smart_recovery_button")
                    ) {
                        Icon(Icons.Rounded.Healing, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Smart Recovery")
                    }
                }
            }

            // Goal Progress Prediction Card
            item {
                when (val pred = predictionState) {
                    is UiState.Success -> {
                        val p = pred.data
                        LifePathCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Progress Forecast", style = MaterialTheme.typography.titleMedium)
                                AiBadgeChip(label = if (p.hasSufficientData) p.confidenceLevel else "Early Stage")
                            }
                            Spacer(Modifier.height(8.dp))
                            if (!p.hasSufficientData) {
                                Text(p.methodExplanation, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                Text(
                                    text = if (p.onTrack) "On Track • Est. ${p.estimatedCompletionDateLabel}" else "Behind Pace • Est. ${p.estimatedCompletionDateLabel}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (p.onTrack) ext.success else ext.warning
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "Actual ${p.currentProgressPercent}% vs Expected ${p.expectedProgressPercent}% • ${p.remainingTasksCount} task(s) left",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(p.methodExplanation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (p.potentialProblems.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Text("Potential Risks", style = MaterialTheme.typography.labelLarge, color = ext.warning)
                                p.potentialProblems.forEach { risk ->
                                    Text("• $risk", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            if (p.suggestedAdjustments.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Text("Suggested Adjustments", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                p.suggestedAdjustments.forEach { adj ->
                                    Text("• $adj", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    else -> Unit
                }
            }

            // Milestones Section
            item {
                SectionHeader(
                    title = "Milestones (${goalMilestones.count { it.completed }}/${goalMilestones.size})",
                    actionLabel = "Add",
                    onActionClick = { showAddMilestoneDialog = true }
                )
            }

            if (goalMilestones.isEmpty()) {
                item {
                    LifePathCard {
                        Text(
                            text = "No milestones yet. Tap Add or run AI Breakdown to generate step-by-step milestones.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(goalMilestones, key = { it.id }) { m ->
                    LifePathCard {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Checkbox(
                                checked = m.completed,
                                onCheckedChange = { viewModel.toggleMilestone(m) },
                                modifier = Modifier.testTag("milestone_check_${m.id}")
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = m.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    textDecoration = if (m.completed) TextDecoration.LineThrough else TextDecoration.None
                                )
                                if (m.description.isNotBlank()) {
                                    Text(m.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text("Target: ${DateFormatUtils.formatShort(m.targetDateEpochDay)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                            IconButton(onClick = { viewModel.deleteMilestone(m) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete milestone", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            // Linked Tasks Section
            item {
                SectionHeader(title = "Linked Tasks (${goalTasks.size})")
            }

            if (goalTasks.isEmpty()) {
                item {
                    LifePathCard {
                        Text(
                            text = "No scheduled tasks linked to this goal yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(goalTasks, key = { it.id }) { task ->
                    LifePathCard(onClick = { onTaskClick(task.id) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { viewModel.completeTask(task) }) {
                                Icon(
                                    if (task.status == TaskStatus.COMPLETED) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                    contentDescription = "Toggle task",
                                    tint = if (task.status == TaskStatus.COMPLETED) ext.success else MaterialTheme.colorScheme.primary
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = task.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    textDecoration = if (task.status == TaskStatus.COMPLETED) TextDecoration.LineThrough else TextDecoration.None
                                )
                                Text(
                                    text = "${DateFormatUtils.formatShort(task.scheduledDateEpochDay)} • ${task.scheduledTimeLabel} • ${task.plannedMinutes}m • ${task.status.label}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Linked Outdoor & Extracurricular Activities
            item {
                SectionHeader(
                    title = "Outdoor & Extracurricular (${goalOutdoor.size})",
                    actionLabel = "Track / Log",
                    onActionClick = onOpenOutdoor
                )
            }
            if (goalOutdoor.isEmpty()) {
                item {
                    LifePathCard {
                        Text(
                            text = "Link GPS outdoor workouts or extracurricular sessions to this goal when saving them.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(goalOutdoor, key = { it.id }) { item ->
                    LifePathCard {
                        Text(item.displayTitle(), style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = if (item.recordKind == OutdoorRecordKind.GPS_OUTDOOR) {
                                "${item.displayTypeLabel()} • ${OutdoorMetricsEngine.formatDistanceKm(item.distanceMeters)} (est.) • ${OutdoorMetricsEngine.formatDuration(item.durationSeconds)}"
                            } else {
                                "${item.displayTypeLabel()} • ${item.durationSeconds / 60}m • ${item.attendanceStatus.label}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    if (showAddMilestoneDialog) {
        var title by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        var daysOut by remember { mutableStateOf("14") }
        AlertDialog(
            onDismissRequest = { showAddMilestoneDialog = false },
            title = { Text("Add Milestone") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Milestone Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = desc,
                        onValueChange = { desc = it },
                        label = { Text("Description (optional)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = daysOut,
                        onValueChange = { daysOut = it.filter { c -> c.isDigit() } },
                        label = { Text("Target days from today") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (title.isNotBlank()) {
                            val d = daysOut.toLongOrNull()?.coerceIn(1L, 730L) ?: 14L
                            viewModel.addManualMilestone(goalId, title, desc, LocalDate.now().plusDays(d).toEpochDay())
                            showAddMilestoneDialog = false
                        }
                    }
                ) { Text("Add") }
            },
            dismissButton = {
                TextButton(onClick = { showAddMilestoneDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Goal?") },
            text = { Text("This will delete the goal and its milestones from your workspace. Linked history remains safely intact.") },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        viewModel.deleteGoal(goalId, onDeleted = onBack)
                    }
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }

    // Smart Recovery Modal
    when (val rec = recoveryState) {
        is UiState.Loading -> {
            AlertDialog(
                onDismissRequest = { viewModel.dismissRecoveryPlan() },
                title = { Text("Building Smart Recovery Plan") },
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                        Text("Gemini AI is rebalancing your missed tasks sustainably...")
                    }
                },
                confirmButton = {}
            )
        }
        is UiState.Error -> {
            AlertDialog(
                onDismissRequest = { viewModel.dismissRecoveryPlan() },
                title = { Text("Smart Recovery") },
                text = { Text(rec.message) },
                confirmButton = { TextButton(onClick = { viewModel.dismissRecoveryPlan() }) { Text("OK") } }
            )
        }
        is UiState.Success -> {
            val plan = rec.data
            AlertDialog(
                onDismissRequest = { viewModel.dismissRecoveryPlan() },
                title = { Text("Review Smart Recovery Plan") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(plan.explanation, style = MaterialTheme.typography.bodyMedium)
                        plan.adjustedTasks.forEach { task ->
                            Text(
                                text = "• ${task.title} (${task.plannedMinutes}m, +${task.dayOffset}d at ${task.scheduledTimeLabel})",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { viewModel.approveRecoveryPlan() },
                        modifier = Modifier.testTag("recovery_approve_button")
                    ) { Text("Approve Schedule") }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.dismissRecoveryPlan() }) { Text("Decline") }
                }
            )
        }
        UiState.Idle -> Unit
    }
}
