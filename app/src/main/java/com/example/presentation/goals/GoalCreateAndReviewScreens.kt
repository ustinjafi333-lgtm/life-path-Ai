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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.GoalCategory
import com.example.domain.model.Priority
import com.example.domain.model.UiState
import com.example.presentation.LifePathViewModel
import com.example.ui.components.AiBadgeChip
import com.example.ui.components.EmptyStateView
import com.example.ui.components.LifePathCard
import com.example.ui.components.PriorityBadge
import com.example.utils.DateFormatUtils
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateGoalScreen(
    editGoalId: String?,
    viewModel: LifePathViewModel,
    isOnline: Boolean,
    onBack: () -> Unit,
    onSavedGoal: (String) -> Unit,
    onOpenBreakdownReview: () -> Unit
) {
    val goals by viewModel.goals.collectAsStateWithLifecycle()
    val existing = remember(goals, editGoalId) { editGoalId?.let { id -> goals.firstOrNull { it.id == id } } }

    var title by remember(existing?.id) { mutableStateOf(existing?.title ?: "") }
    var description by remember(existing?.id) { mutableStateOf(existing?.description ?: "") }
    var selectedCategory by remember(existing?.id) { mutableStateOf(existing?.category ?: GoalCategory.PERSONAL_GROWTH) }
    var selectedPriority by remember(existing?.id) { mutableStateOf(existing?.priority ?: Priority.HIGH) }
    var targetDateEpochDay by remember(existing?.id) {
        mutableLongStateOf(existing?.targetDateEpochDay ?: LocalDate.now().plusDays(30).toEpochDay())
    }
    var titleError by remember { mutableStateOf<String?>(null) }

    val horizonPresets = listOf(14L to "2 Weeks", 30L to "30 Days", 60L to "60 Days", 90L to "90 Days", 180L to "6 Months")

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (existing == null) "Create Goal" else "Edit Goal") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("create_goal_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            OutlinedTextField(
                value = title,
                onValueChange = {
                    title = it
                    titleError = null
                },
                label = { Text("Goal Title") },
                placeholder = { Text("e.g., Launch Android Portfolio App") },
                isError = titleError != null,
                supportingText = titleError?.let { msg -> { Text(msg) } },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("create_goal_title_input")
            )

            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("Description & Success Criteria") },
                placeholder = { Text("What does success look like? Any milestones you already have in mind?") },
                minLines = 3,
                maxLines = 5,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("create_goal_description_input")
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Category", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GoalCategory.entries.forEach { category ->
                        FilterChip(
                            selected = selectedCategory == category,
                            onClick = { selectedCategory = category },
                            label = { Text(category.label) }
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Priority", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Priority.entries.forEach { p ->
                        FilterChip(
                            selected = selectedPriority == p,
                            onClick = { selectedPriority = p },
                            label = { Text(p.label) }
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Target Date: ${DateFormatUtils.formatWithYear(targetDateEpochDay)}",
                    style = MaterialTheme.typography.titleSmall
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val today = LocalDate.now()
                    horizonPresets.forEach { (days, label) ->
                        val epoch = today.plusDays(days).toEpochDay()
                        FilterChip(
                            selected = targetDateEpochDay == epoch,
                            onClick = { targetDateEpochDay = epoch },
                            label = { Text(label) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            Button(
                onClick = {
                    if (title.isBlank()) {
                        titleError = "Please enter a goal title."
                        return@Button
                    }
                    viewModel.requestGoalBreakdown(
                        goalId = existing?.id,
                        title = title,
                        description = description,
                        category = selectedCategory,
                        priority = selectedPriority,
                        targetDateEpochDay = targetDateEpochDay
                    )
                    onOpenBreakdownReview()
                },
                enabled = isOnline,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("create_goal_ai_roadmap_button")
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Generate AI Roadmap")
            }

            OutlinedButton(
                onClick = {
                    if (title.isBlank()) {
                        titleError = "Please enter a goal title."
                        return@OutlinedButton
                    }
                    viewModel.saveGoalDirect(
                        existingId = existing?.id,
                        title = title,
                        description = description,
                        category = selectedCategory,
                        priority = selectedPriority,
                        targetDateEpochDay = targetDateEpochDay,
                        onSaved = { saved -> onSavedGoal(saved.id) }
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("create_goal_save_button")
            ) {
                Icon(Icons.Rounded.Check, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (existing == null) "Save Goal Manually" else "Save Changes")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoalBreakdownReviewScreen(
    viewModel: LifePathViewModel,
    onBack: () -> Unit,
    onApproved: (String) -> Unit
) {
    val breakdownState by viewModel.breakdownState.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Review AI Roadmap") },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            viewModel.discardBreakdown()
                            onBack()
                        },
                        modifier = Modifier.testTag("breakdown_back")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        when (val state = breakdownState) {
            UiState.Idle -> {
                EmptyStateView(
                    icon = Icons.Rounded.AutoAwesome,
                    title = "No roadmap draft active",
                    subtitle = "Create a goal and tap Generate AI Roadmap to preview milestones and tasks.",
                    modifier = Modifier.padding(innerPadding),
                    action = { Button(onClick = onBack) { Text("Back") } }
                )
            }
            UiState.Loading -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(16.dp))
                    Text("Crafting Your Personalized Roadmap", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Gemini AI is structuring milestones, weekly plans, and realistic daily tasks...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            is UiState.Error -> {
                EmptyStateView(
                    icon = Icons.Rounded.ErrorOutline,
                    title = "Couldn't Generate Roadmap",
                    subtitle = state.message,
                    modifier = Modifier.padding(innerPadding),
                    action = {
                        Button(onClick = {
                            viewModel.discardBreakdown()
                            onBack()
                        }) { Text("Go Back") }
                    }
                )
            }
            is UiState.Success -> {
                val draft = state.data
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        LifePathCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(draft.category.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                AiBadgeChip(label = "Review & Approve")
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(draft.goalTitle, style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.height(4.dp))
                            Text(draft.suggestedTimeline, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (draft.weeklyPlanSummary.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                Text("Weekly Rhythm", style = MaterialTheme.typography.labelLarge)
                                draft.weeklyPlanSummary.forEach { w ->
                                    Text("• $w", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }

                    item {
                        Text(
                            text = "Select milestones & tasks to include in your plan:",
                            style = MaterialTheme.typography.titleSmall
                        )
                    }

                    itemsIndexed(draft.milestones, key = { _, m -> m.id }) { mIndex, milestone ->
                        LifePathCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = milestone.included,
                                    onCheckedChange = { checked ->
                                        viewModel.updateBreakdownDraft { current ->
                                            current.copy(
                                                milestones = current.milestones.mapIndexed { i, item ->
                                                    if (i == mIndex) item.copy(included = checked) else item
                                                }
                                            )
                                        }
                                    }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(milestone.title, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "Week ${milestone.targetWeek} • ${milestone.description}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (milestone.included && milestone.tasks.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                milestone.tasks.forEachIndexed { tIndex, task ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 16.dp, top = 4.dp)
                                    ) {
                                        Checkbox(
                                            checked = task.included,
                                            onCheckedChange = { checked ->
                                                viewModel.updateBreakdownDraft { current ->
                                                    current.copy(
                                                        milestones = current.milestones.mapIndexed { i, m ->
                                                            if (i != mIndex) m else m.copy(
                                                                tasks = m.tasks.mapIndexed { j, t ->
                                                                    if (j == tIndex) t.copy(included = checked) else t
                                                                }
                                                            )
                                                        }
                                                    )
                                                }
                                            }
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(task.title, style = MaterialTheme.typography.bodyMedium)
                                            Text(
                                                "${task.plannedMinutes} min • Day +${task.dayOffset} • ${task.scheduledTimeLabel}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        PriorityBadge(task.priority)
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    viewModel.discardBreakdown()
                                    onBack()
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp)
                                    .testTag("breakdown_reject_button")
                            ) {
                                Text("Discard")
                            }
                            Button(
                                onClick = {
                                    viewModel.approveCurrentBreakdown { savedGoal ->
                                        onApproved(savedGoal.id)
                                    }
                                },
                                modifier = Modifier
                                    .weight(1.4f)
                                    .height(52.dp)
                                    .testTag("breakdown_approve_button")
                            ) {
                                Icon(Icons.Rounded.Check, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Approve & Save")
                            }
                        }
                    }

                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}
