package com.example.presentation.planner

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.GoalCategory
import com.example.domain.model.Priority
import com.example.domain.model.TaskStatus
import com.example.presentation.LifePathViewModel
import com.example.utils.DateFormatUtils
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskDetailScreen(
    taskId: String?,
    defaultEpochDay: Long,
    viewModel: LifePathViewModel,
    onBack: () -> Unit
) {
    val tasks by viewModel.tasks.collectAsStateWithLifecycle()
    val goals by viewModel.goals.collectAsStateWithLifecycle()
    val existing = remember(tasks, taskId) { taskId?.let { id -> tasks.firstOrNull { it.id == id } } }

    var title by remember(existing?.id) { mutableStateOf(existing?.title ?: "") }
    var description by remember(existing?.id) { mutableStateOf(existing?.description ?: "") }
    var selectedGoalId by remember(existing?.id) { mutableStateOf(existing?.goalId) }
    var selectedCategory by remember(existing?.id) { mutableStateOf(existing?.category ?: GoalCategory.PRODUCTIVITY) }
    var scheduledEpochDay by remember(existing?.id) { mutableLongStateOf(existing?.scheduledDateEpochDay ?: defaultEpochDay) }
    var scheduledTime by remember(existing?.id) { mutableStateOf(existing?.scheduledTimeLabel ?: "09:00 AM") }
    var plannedMinsText by remember(existing?.id) { mutableStateOf((existing?.plannedMinutes ?: 30).toString()) }
    var actualMinsText by remember(existing?.id) { mutableStateOf((existing?.actualMinutes ?: 0).toString()) }
    var priority by remember(existing?.id) { mutableStateOf(existing?.priority ?: Priority.MEDIUM) }
    var status by remember(existing?.id) { mutableStateOf(existing?.status ?: TaskStatus.PENDING) }
    var notes by remember(existing?.id) { mutableStateOf(existing?.notes ?: "") }
    var titleError by remember { mutableStateOf<String?>(null) }

    val timeSlots = listOf("07:30 AM", "09:00 AM", "11:00 AM", "02:00 PM", "05:00 PM", "08:00 PM")

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (existing == null) "New Task" else "Task Details") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("task_detail_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (existing != null) {
                        IconButton(
                            onClick = { viewModel.deleteTask(existing, onDeleted = onBack) },
                            modifier = Modifier.testTag("task_detail_delete")
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete Task", tint = MaterialTheme.colorScheme.error)
                        }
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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            OutlinedTextField(
                value = title,
                onValueChange = {
                    title = it
                    titleError = null
                },
                label = { Text("Task Title") },
                isError = titleError != null,
                supportingText = titleError?.let { msg -> { Text(msg) } },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("task_title_input")
            )

            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("Description") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth()
            )

            if (goals.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Linked Goal", style = MaterialTheme.typography.titleSmall)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = selectedGoalId == null,
                            onClick = { selectedGoalId = null },
                            label = { Text("None") }
                        )
                        goals.forEach { goal ->
                            FilterChip(
                                selected = selectedGoalId == goal.id,
                                onClick = {
                                    selectedGoalId = goal.id
                                    selectedCategory = goal.category
                                },
                                label = { Text(goal.title) }
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Scheduled Date: ${DateFormatUtils.formatFull(scheduledEpochDay)}", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val today = LocalDate.now()
                    listOf(0L to "Today", 1L to "Tomorrow", 2L to "+2 Days", 3L to "+3 Days", 7L to "Next Week").forEach { (offset, label) ->
                        val epoch = today.plusDays(offset).toEpochDay()
                        FilterChip(
                            selected = scheduledEpochDay == epoch,
                            onClick = { scheduledEpochDay = epoch },
                            label = { Text(label) }
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Time Slot", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    timeSlots.forEach { slot ->
                        FilterChip(
                            selected = scheduledTime == slot,
                            onClick = { scheduledTime = slot },
                            label = { Text(slot) }
                        )
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = plannedMinsText,
                    onValueChange = { plannedMinsText = it.filter { c -> c.isDigit() } },
                    label = { Text("Planned (min)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = actualMinsText,
                    onValueChange = { actualMinsText = it.filter { c -> c.isDigit() } },
                    label = { Text("Actual (min)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Priority", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Priority.entries.forEach { p ->
                        FilterChip(
                            selected = priority == p,
                            onClick = { priority = p },
                            label = { Text(p.label) }
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Status", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TaskStatus.entries.forEach { st ->
                        FilterChip(
                            selected = status == st,
                            onClick = { status = st },
                            label = { Text(st.label) }
                        )
                    }
                }
            }

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Notes & Reflections") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(6.dp))

            Button(
                onClick = {
                    if (title.isBlank()) {
                        titleError = "Please enter a task title."
                        return@Button
                    }
                    viewModel.saveTask(
                        existingId = existing?.id,
                        title = title,
                        description = description,
                        goalId = selectedGoalId,
                        category = selectedCategory,
                        scheduledDateEpochDay = scheduledEpochDay,
                        scheduledTimeLabel = scheduledTime,
                        plannedMinutes = plannedMinsText.toIntOrNull() ?: 30,
                        actualMinutes = actualMinsText.toIntOrNull() ?: 0,
                        priority = priority,
                        status = status,
                        notes = notes,
                        onSaved = onBack
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("task_save_button")
            ) {
                Icon(Icons.Rounded.Check, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (existing == null) "Save Task" else "Update Task")
            }
        }
    }
}
