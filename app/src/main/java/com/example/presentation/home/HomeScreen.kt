package com.example.presentation.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EventNote
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.analytics.OutdoorMetricsEngine
import com.example.domain.analytics.PerformanceAnalyticsEngine
import com.example.domain.model.DailyTask
import com.example.domain.model.Goal
import com.example.domain.model.GoalCategory
import com.example.domain.model.GoalStatus
import com.example.domain.model.TaskStatus
import com.example.domain.model.UiState
import com.example.presentation.LifePathViewModel
import com.example.ui.charts.WeeklyActivityBarChart
import com.example.ui.components.AiBadgeChip
import com.example.ui.components.EmptyStateView
import com.example.ui.components.GradientHeroCard
import com.example.ui.components.LifePathCard
import com.example.ui.components.OfflineBanner
import com.example.ui.components.PriorityBadge
import com.example.ui.components.ProgressRingIndicator
import com.example.ui.components.SectionHeader
import com.example.ui.theme.LocalLifePathColors
import com.example.utils.DateFormatUtils
import java.time.LocalDate
import java.time.LocalTime

// SCREEN 7: HomeScreen
@Composable
fun HomeScreen(
    viewModel: LifePathViewModel,
    isOnline: Boolean,
    onNavigateToCreateGoal: () -> Unit,
    onNavigateToGoalDetail: (String) -> Unit,
    onNavigateToTaskDetail: (String) -> Unit,
    onNavigateToPlanner: () -> Unit,
    onNavigateToGoals: () -> Unit,
    onNavigateToCoach: () -> Unit,
    onNavigateToWellness: () -> Unit,
    onNavigateToFocus: () -> Unit,
    onNavigateToFocusMap: () -> Unit,
    onNavigateToOutdoor: () -> Unit,
    onNavigateToExtracurricular: () -> Unit,
    onNavigateToProfile: () -> Unit,
    onNavigateToSettings: () -> Unit
) {
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()
    val goals by viewModel.goals.collectAsStateWithLifecycle()
    val milestones by viewModel.milestones.collectAsStateWithLifecycle()
    val tasks by viewModel.tasks.collectAsStateWithLifecycle()
    val activityLogs by viewModel.activityLogs.collectAsStateWithLifecycle()
    val focusRecords by viewModel.focusRecords.collectAsStateWithLifecycle()
    val outdoorRecords by viewModel.outdoorActivities.collectAsStateWithLifecycle()
    val trackingState by viewModel.outdoorTrackingState.collectAsStateWithLifecycle()
    val insightState by viewModel.dailyInsightState.collectAsStateWithLifecycle()

    var showQuickLogDialog by remember { mutableStateOf(false) }

    val todayEpoch = remember { LocalDate.now().toEpochDay() }
    val todayTasks = remember(tasks, todayEpoch) {
        tasks.filter { it.scheduledDateEpochDay == todayEpoch }
    }
    val completedToday = todayTasks.count { it.status == TaskStatus.COMPLETED }
    val pendingToday = todayTasks.count { it.status == TaskStatus.PENDING }
    val dailyCompletionRatio = if (todayTasks.isNotEmpty()) completedToday.toFloat() / todayTasks.size else 0f

    val activeGoals = remember(goals) { goals.filter { it.status == GoalStatus.ACTIVE } }
    val upcomingMilestones = remember(milestones) {
        milestones.filter { !it.completed }.sortedBy { it.targetDateEpochDay }.take(4)
    }
    val weekMetrics = remember(tasks, activityLogs, focusRecords, todayEpoch) {
        PerformanceAnalyticsEngine.computePeriodMetrics(tasks, activityLogs, focusRecords, 7, todayEpoch)
    }
    val outdoorWeekSummary = remember(outdoorRecords, todayEpoch) {
        OutdoorMetricsEngine.computePeriodSummary(outdoorRecords, 7, todayEpoch)
    }

    val greeting = remember {
        when (LocalTime.now().hour) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            else -> "Good evening"
        }
    }
    val firstName = (profile?.displayName ?: "Explorer").substringBefore(" ")

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("home_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$greeting, $firstName",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = DateFormatUtils.formatFull(todayEpoch),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = onNavigateToProfile,
                        modifier = Modifier.testTag("home_profile_button")
                    ) {
                        Icon(Icons.Rounded.Person, contentDescription = "Profile")
                    }
                    IconButton(
                        onClick = onNavigateToSettings,
                        modifier = Modifier.testTag("home_settings_button")
                    ) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Settings")
                    }
                }
            }
        }

        item { OfflineBanner(isOnline = isOnline) }

        // Hero Progress Card
        item {
            GradientHeroCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Today's Momentum",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (todayTasks.isEmpty()) "Plan your day" else "$completedToday of ${todayTasks.size} tasks done",
                            style = MaterialTheme.typography.headlineSmall,
                            color = Color.White
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            HeroStatItem("Pending", "$pendingToday")
                            HeroStatItem("Active Goals", "${activeGoals.size}")
                            HeroStatItem("7d Focus", "${weekMetrics.totalFocusMinutes}m")
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    ProgressRingIndicator(
                        progress = dailyCompletionRatio,
                        size = 82.dp,
                        strokeWidth = 8.dp
                    )
                }
            }
        }

        // Quick Actions Strip (New Goal, Quick Log, AI Coach, Wellness, Focus)
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    QuickActionPill(
                        label = "New Goal",
                        icon = Icons.Rounded.Add,
                        tint = MaterialTheme.colorScheme.primary,
                        tag = "home_quick_goal",
                        onClick = onNavigateToCreateGoal
                    )
                }
                item {
                    QuickActionPill(
                        label = "Log Activity",
                        icon = Icons.Rounded.CheckCircle,
                        tint = LocalLifePathColors.current.success,
                        tag = "home_quick_log",
                        onClick = { showQuickLogDialog = true }
                    )
                }
                item {
                    QuickActionPill(
                        label = "Outdoor GPS",
                        icon = Icons.AutoMirrored.Rounded.DirectionsRun,
                        tint = LocalLifePathColors.current.success,
                        tag = "home_quick_outdoor",
                        onClick = onNavigateToOutdoor
                    )
                }
                item {
                    QuickActionPill(
                        label = "Extracurricular",
                        icon = Icons.Rounded.EventNote,
                        tint = MaterialTheme.colorScheme.secondary,
                        tag = "home_quick_extracurricular",
                        onClick = onNavigateToExtracurricular
                    )
                }
                item {
                    QuickActionPill(
                        label = "AI Coach",
                        icon = Icons.Rounded.AutoAwesome,
                        tint = MaterialTheme.colorScheme.tertiary,
                        tag = "home_quick_coach",
                        onClick = onNavigateToCoach
                    )
                }
                item {
                    QuickActionPill(
                        label = "Wellness",
                        icon = Icons.Rounded.Favorite,
                        tint = MaterialTheme.colorScheme.secondary,
                        tag = "home_quick_wellness",
                        onClick = onNavigateToWellness
                    )
                }
                item {
                    QuickActionPill(
                        label = "Focus",
                        icon = Icons.Rounded.Timer,
                        tint = LocalLifePathColors.current.warning,
                        tag = "home_quick_focus",
                        onClick = onNavigateToFocus
                    )
                }
                item {
                    QuickActionPill(
                        label = "Focus Map",
                        icon = Icons.Rounded.Place,
                        tint = MaterialTheme.colorScheme.primary,
                        tag = "home_quick_focus_map",
                        onClick = onNavigateToFocusMap
                    )
                }
            }
        }

        // AI Daily Insight Card
        item {
            LifePathCard(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AiBadgeChip("Daily AI Insight")
                    IconButton(
                        onClick = { viewModel.refreshDailyInsight() },
                        enabled = isOnline && insightState !is UiState.Loading,
                        modifier = Modifier.testTag("home_refresh_insight_button")
                    ) {
                        if (insightState is UiState.Loading) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Generate daily insight")
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                when (val s = insightState) {
                    is UiState.Idle -> {
                        Text(
                            text = "Tap refresh to let Gemini AI analyze your active goals and today's schedule for a personalized coaching cue.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    is UiState.Loading -> {
                        Text(
                            text = "Synthesizing your latest activity and goal progress...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    is UiState.Success -> {
                        Text(
                            text = s.data,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    is UiState.Error -> {
                        Text(
                            text = s.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        // Today's Action Plan
        item {
            SectionHeader(
                title = "Today's Action Plan",
                actionLabel = "Planner",
                onActionClick = onNavigateToPlanner
            )
        }

        if (todayTasks.isEmpty()) {
            item {
                LifePathCard {
                    EmptyStateView(
                        icon = Icons.Rounded.AutoAwesome,
                        title = "No tasks scheduled today",
                        subtitle = "Create a goal with AI Breakdown or open Planner to build today's schedule.",
                        action = {
                            Button(
                                onClick = onNavigateToPlanner,
                                modifier = Modifier.testTag("home_open_planner_button")
                            ) {
                                Text("Open Intelligent Planner")
                            }
                        }
                    )
                }
            }
        } else {
            items(todayTasks.take(5), key = { it.id }) { task ->
                HomeTaskRow(
                    task = task,
                    onToggleComplete = { viewModel.completeTask(task) },
                    onClick = { onNavigateToTaskDetail(task.id) }
                )
            }
        }

        // Active Goals Carousel
        item {
            SectionHeader(
                title = "Active Goals",
                actionLabel = "See All",
                onActionClick = onNavigateToGoals
            )
        }

        if (activeGoals.isEmpty()) {
            item {
                LifePathCard {
                    EmptyStateView(
                        icon = Icons.Rounded.Flag,
                        title = "Start your first goal",
                        subtitle = "Tell LifePath AI what you want to achieve and review a custom milestone roadmap.",
                        action = {
                            Button(
                                onClick = onNavigateToCreateGoal,
                                modifier = Modifier.testTag("home_create_first_goal_button")
                            ) {
                                Text("Create Goal with AI")
                            }
                        }
                    )
                }
            }
        } else {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(activeGoals.take(6), key = { it.id }) { goal ->
                        HomeGoalCard(goal = goal, onClick = { onNavigateToGoalDetail(goal.id) })
                    }
                }
            }
        }

        // Upcoming Milestones
        if (upcomingMilestones.isNotEmpty()) {
            item {
                SectionHeader(title = "Upcoming Milestones")
            }
            item {
                LifePathCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        upcomingMilestones.forEach { ms ->
                            val goalName = goals.firstOrNull { it.id == ms.goalId }?.title ?: "Goal"
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(MaterialTheme.shapes.small)
                                    .clickable { onNavigateToGoalDetail(ms.goalId) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Flag,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(ms.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = "$goalName • Due ${DateFormatUtils.formatShort(ms.targetDateEpochDay)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Outdoor & Extracurricular Weekly Card
        item {
            SectionHeader(
                title = "Outdoor & Extracurricular",
                actionLabel = if (trackingState.isActive) "Live Session" else "Open GPS",
                onActionClick = onNavigateToOutdoor
            )
        }
        item {
            LifePathCard(
                onClick = onNavigateToOutdoor,
                containerColor = if (trackingState.isActive) LocalLifePathColors.current.successContainer else MaterialTheme.colorScheme.surface,
                modifier = Modifier.testTag("home_outdoor_summary_card")
            ) {
                if (trackingState.isActive) {
                    Text(
                        text = "GPS Tracking Active • ${trackingState.activityType.label}",
                        style = MaterialTheme.typography.titleSmall,
                        color = LocalLifePathColors.current.success
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${OutdoorMetricsEngine.formatDistanceKm(trackingState.distanceMeters)} (est.) • ${OutdoorMetricsEngine.formatDuration(trackingState.elapsedSeconds)} • Tap to view map",
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${outdoorWeekSummary.totalSessions} session(s) this week",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "${OutdoorMetricsEngine.formatDistanceKm(outdoorWeekSummary.totalDistanceMeters)} GPS est. • ${outdoorWeekSummary.totalDurationSeconds / 60} min active",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            Icons.AutoMirrored.Rounded.DirectionsRun,
                            contentDescription = "Outdoor GPS",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // Weekly Performance Chart
        item {
            SectionHeader(title = "Weekly Performance (${weekMetrics.completionRate}%)")
        }
        item {
            LifePathCard {
                WeeklyActivityBarChart(points = weekMetrics.dailyPoints)
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showQuickLogDialog) {
        QuickActivityLogDialog(
            goals = activeGoals,
            onDismiss = { showQuickLogDialog = false },
            onSave = { title, cat, mins, goalId, notes ->
                viewModel.logQuickActivity(title, cat, mins, goalId, notes)
                showQuickLogDialog = false
            }
        )
    }
}

@Composable
private fun HeroStatItem(label: String, value: String) {
    Column {
        Text(value, style = MaterialTheme.typography.titleMedium, color = Color.White)
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f))
    }
}

@Composable
private fun QuickActionPill(
    label: String,
    icon: ImageVector,
    tint: Color,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(tint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(16.dp))
            }
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun HomeTaskRow(
    task: DailyTask,
    onToggleComplete: () -> Unit,
    onClick: () -> Unit
) {
    val done = task.status == TaskStatus.COMPLETED
    val ext = LocalLifePathColors.current
    LifePathCard(onClick = onClick, modifier = Modifier.testTag("home_task_${task.id}")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onToggleComplete,
                modifier = Modifier.testTag("home_task_check_${task.id}")
            ) {
                Icon(
                    imageVector = if (done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = if (done) "Mark pending" else "Mark completed",
                    tint = if (done) ext.success else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(4.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.titleSmall,
                    textDecoration = if (done) TextDecoration.LineThrough else TextDecoration.None,
                    color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${task.scheduledTimeLabel} • ${task.plannedMinutes} min",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            PriorityBadge(priority = task.priority)
        }
    }
}

@Composable
private fun HomeGoalCard(goal: Goal, onClick: () -> Unit) {
    LifePathCard(
        onClick = onClick,
        modifier = Modifier
            .width(232.dp)
            .testTag("home_goal_${goal.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = goal.category.label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            PriorityBadge(priority = goal.priority)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = goal.title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { goal.completionPercent / 100f },
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp),
            strokeCap = StrokeCap.Round
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("${goal.completionPercent}% complete", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Due ${DateFormatUtils.formatShort(goal.targetDateEpochDay)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickActivityLogDialog(
    goals: List<Goal>,
    onDismiss: () -> Unit,
    onSave: (String, GoalCategory, Int, String?, String) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var minutesText by remember { mutableStateOf("30") }
    var notes by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(GoalCategory.PRODUCTIVITY) }
    var catExpanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quick Log Activity") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Activity name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("quick_log_title_input")
                )
                ExposedDropdownMenuBox(
                    expanded = catExpanded,
                    onExpandedChange = { catExpanded = !catExpanded }
                ) {
                    OutlinedTextField(
                        value = selectedCategory.label,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Category") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = catExpanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = catExpanded, onDismissRequest = { catExpanded = false }) {
                        GoalCategory.entries.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(cat.label) },
                                onClick = {
                                    selectedCategory = cat
                                    catExpanded = false
                                }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = minutesText,
                    onValueChange = { minutesText = it.filter { c -> c.isDigit() } },
                    label = { Text("Actual duration (minutes)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes (optional)") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 2
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val mins = (minutesText.toIntOrNull() ?: 30).coerceIn(5, 720)
                    onSave(title.ifBlank { "Focused Activity" }, selectedCategory, mins, goals.firstOrNull()?.id, notes)
                },
                enabled = title.isNotBlank(),
                modifier = Modifier.testTag("quick_log_save_button")
            ) {
                Text("Log")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
