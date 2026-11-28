package com.example.presentation.goals

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.Goal
import com.example.domain.model.GoalFilter
import com.example.domain.model.GoalStatus
import com.example.presentation.LifePathViewModel
import com.example.ui.components.EmptyStateView
import com.example.ui.components.GoalStatusBadge
import com.example.ui.components.LifePathCard
import com.example.ui.components.OfflineBanner
import com.example.ui.components.PriorityBadge
import com.example.ui.theme.LocalLifePathColors
import com.example.utils.DateFormatUtils
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoalsScreen(
    viewModel: LifePathViewModel,
    isOnline: Boolean,
    onCreateGoal: () -> Unit,
    onGoalClick: (String) -> Unit
) {
    val goals by viewModel.goals.collectAsStateWithLifecycle()
    val milestones by viewModel.milestones.collectAsStateWithLifecycle()
    var selectedFilter by remember { mutableStateOf(GoalFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    val today = remember { LocalDate.now().toEpochDay() }

    val filteredGoals = remember(goals, selectedFilter, searchQuery, today) {
        goals.filter { goal ->
            val matchesFilter = when (selectedFilter) {
                GoalFilter.ALL -> true
                GoalFilter.ACTIVE -> goal.status == GoalStatus.ACTIVE && !goal.isOverdue(today)
                GoalFilter.COMPLETED -> goal.status == GoalStatus.COMPLETED
                GoalFilter.PAUSED -> goal.status == GoalStatus.PAUSED
                GoalFilter.OVERDUE -> goal.isOverdue(today)
            }
            val matchesSearch = searchQuery.isBlank() ||
                goal.title.contains(searchQuery, ignoreCase = true) ||
                goal.category.label.contains(searchQuery, ignoreCase = true) ||
                goal.description.contains(searchQuery, ignoreCase = true)
            matchesFilter && matchesSearch
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Goals") }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onCreateGoal,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("goals_create_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Create New Goal")
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!isOnline) {
                item { OfflineBanner(isOnline = false) }
            }

            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("goals_search_input"),
                    placeholder = { Text("Search goals or categories...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = "Search") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium
                )
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GoalFilter.entries.forEach { filter ->
                        val count = when (filter) {
                            GoalFilter.ALL -> goals.size
                            GoalFilter.ACTIVE -> goals.count { it.status == GoalStatus.ACTIVE && !it.isOverdue(today) }
                            GoalFilter.COMPLETED -> goals.count { it.status == GoalStatus.COMPLETED }
                            GoalFilter.PAUSED -> goals.count { it.status == GoalStatus.PAUSED }
                            GoalFilter.OVERDUE -> goals.count { it.isOverdue(today) }
                        }
                        FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { selectedFilter = filter },
                            label = { Text("${filter.label} ($count)") },
                            modifier = Modifier.testTag("goals_filter_${filter.name.lowercase()}")
                        )
                    }
                }
            }

            if (filteredGoals.isEmpty()) {
                item {
                    EmptyStateView(
                        icon = Icons.Rounded.Flag,
                        title = if (goals.isEmpty()) "No goals yet" else "No goals match this filter",
                        subtitle = if (goals.isEmpty()) {
                            "Create your first goal and let Gemini AI break it down into milestones and daily steps."
                        } else {
                            "Try switching filter tabs or clearing your search."
                        },
                        action = {
                            Button(
                                onClick = onCreateGoal,
                                modifier = Modifier.testTag("goals_empty_create_button")
                            ) {
                                Text("Create Goal")
                            }
                        }
                    )
                }
            } else {
                items(filteredGoals, key = { it.id }) { goal ->
                    val goalMilestones = milestones.filter { it.goalId == goal.id }
                    val completedMilestones = goalMilestones.count { it.completed }
                    GoalListCard(
                        goal = goal,
                        completedMilestones = completedMilestones,
                        totalMilestones = goalMilestones.size,
                        isOverdue = goal.isOverdue(today),
                        onClick = { onGoalClick(goal.id) }
                    )
                }
            }

            item { Spacer(Modifier.height(72.dp)) }
        }
    }
}

@Composable
private fun GoalListCard(
    goal: Goal,
    completedMilestones: Int,
    totalMilestones: Int,
    isOverdue: Boolean,
    onClick: () -> Unit
) {
    val ext = LocalLifePathColors.current
    val progressColor = when {
        goal.status == GoalStatus.COMPLETED -> ext.success
        isOverdue -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }

    LifePathCard(
        onClick = onClick,
        modifier = Modifier.testTag("goal_card_${goal.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = goal.category.label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PriorityBadge(priority = goal.priority)
                GoalStatusBadge(status = goal.status, isOverdue = isOverdue)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = goal.title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (goal.description.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = goal.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(
                    Icons.Rounded.CalendarToday,
                    contentDescription = "Target date",
                    tint = if (isOverdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Due ${DateFormatUtils.formatWithYear(goal.targetDateEpochDay)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isOverdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = if (totalMilestones > 0) {
                    "$completedMilestones/$totalMilestones milestones • ${goal.completionPercent}%"
                } else {
                    "${goal.completionPercent}%"
                },
                style = MaterialTheme.typography.labelMedium,
                color = progressColor
            )
        }
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { goal.completionPercent / 100f },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp),
            color = progressColor,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            strokeCap = StrokeCap.Round
        )
    }
}
