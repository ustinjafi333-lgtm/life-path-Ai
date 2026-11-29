package com.example.presentation.outdoor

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EventNote
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import com.example.domain.model.AttendanceStatus
import com.example.domain.model.ExtracurricularCategory
import com.example.domain.model.Goal
import com.example.domain.model.OutdoorActivityRecord
import com.example.domain.model.OutdoorRecordKind
import com.example.presentation.LifePathViewModel
import com.example.ui.components.EmptyStateView
import com.example.ui.components.LifePathCard
import com.example.ui.components.MetricTile
import com.example.ui.components.SectionHeader
import com.example.ui.theme.LocalLifePathColors
import com.example.utils.DateFormatUtils
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtracurricularScreen(
    viewModel: LifePathViewModel,
    onBack: () -> Unit
) {
    val allRecords by viewModel.outdoorActivities.collectAsStateWithLifecycle()
    val goals by viewModel.goals.collectAsStateWithLifecycle()

    val extraRecords = remember(allRecords) {
        allRecords.filter { it.recordKind == OutdoorRecordKind.EXTRACURRICULAR }
    }

    var selectedCategory by remember { mutableStateOf<ExtracurricularCategory?>(null) }
    var editingRecord by remember { mutableStateOf<OutdoorActivityRecord?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }

    val filtered = remember(extraRecords, selectedCategory) {
        if (selectedCategory == null) extraRecords
        else extraRecords.filter { it.extracurricularCategory == selectedCategory }
    }

    val attendedCount = remember(extraRecords) { extraRecords.count { it.attendanceStatus == AttendanceStatus.ATTENDED } }
    val totalMinutes = remember(extraRecords) { (extraRecords.sumOf { it.durationSeconds } / 60L).toInt() }
    val ext = LocalLifePathColors.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Extracurricular Log") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("extra_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingRecord = null
                    showAddDialog = true
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("extra_add_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Log Extracurricular Activity")
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("extracurricular_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricTile(
                        label = "Attended",
                        value = "$attendedCount/${extraRecords.size}",
                        icon = Icons.Rounded.CheckCircle,
                        tint = ext.success,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = "Total Time",
                        value = "${totalMinutes}m",
                        icon = Icons.Rounded.Schedule,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Category Filter Chips
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                        label = { Text("All") },
                        modifier = Modifier.testTag("extra_filter_all")
                    )
                    ExtracurricularCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(cat.label) },
                            modifier = Modifier.testTag("extra_filter_${cat.name.lowercase()}")
                        )
                    }
                }
            }

            item {
                SectionHeader(title = "Manual Activities (${filtered.size})")
            }

            if (filtered.isEmpty()) {
                item {
                    EmptyStateView(
                        icon = Icons.Rounded.EventNote,
                        title = "No extracurricular entries yet",
                        subtitle = "Log sports practice, competitions, volunteering, workshops, or educational events — no GPS required.",
                        action = {
                            Button(
                                onClick = {
                                    editingRecord = null
                                    showAddDialog = true
                                },
                                modifier = Modifier.testTag("extra_empty_add_button")
                            ) {
                                Text("Log Extracurricular Activity")
                            }
                        }
                    )
                }
            } else {
                items(filtered, key = { it.id }) { item ->
                    val linkedGoalTitle = remember(goals, item.linkedGoalId) {
                        item.linkedGoalId?.let { gid -> goals.firstOrNull { it.id == gid }?.title }
                    }
                    LifePathCard(modifier = Modifier.testTag("extra_card_${item.id}")) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = MaterialTheme.shapes.extraSmall
                                ) {
                                    Text(
                                        text = item.displayTypeLabel(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                AttendanceBadge(status = item.attendanceStatus)
                            }
                            Row {
                                IconButton(
                                    onClick = {
                                        editingRecord = item
                                        showAddDialog = true
                                    }
                                ) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "Edit activity", modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { viewModel.deleteOutdoorActivity(item.id) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete activity", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(item.displayTitle(), style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${DateFormatUtils.formatWithYear(item.dateEpochDay)} • ${item.durationSeconds / 60} min",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (item.locationLabel.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(Icons.Rounded.Place, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(item.locationLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (item.description.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(item.description, style = MaterialTheme.typography.bodySmall)
                        }
                        if (!linkedGoalTitle.isNullOrBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text("Goal: $linkedGoalTitle", style = MaterialTheme.typography.labelSmall, color = ext.success)
                        }
                        if (item.notes.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text("Notes: ${item.notes}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(72.dp)) }
        }
    }

    if (showAddDialog) {
        ExtracurricularEntryDialog(
            existing = editingRecord,
            goals = goals,
            onDismiss = {
                showAddDialog = false
                editingRecord = null
            },
            onSave = { title, cat, dateEpoch, durationMin, location, desc, attendance, notes, goalId ->
                viewModel.saveExtracurricularActivity(
                    existingId = editingRecord?.id,
                    title = title,
                    category = cat,
                    dateEpochDay = dateEpoch,
                    durationMinutes = durationMin,
                    locationLabel = location,
                    description = desc,
                    attendanceStatus = attendance,
                    notes = notes,
                    linkedGoalId = goalId
                )
                showAddDialog = false
                editingRecord = null
            }
        )
    }
}

@Composable
private fun AttendanceBadge(status: AttendanceStatus) {
    val ext = LocalLifePathColors.current
    val (bg, fg) = when (status) {
        AttendanceStatus.ATTENDED -> ext.successContainer to ext.success
        AttendanceStatus.PARTIAL -> ext.warningContainer to ext.warning
        AttendanceStatus.MISSED -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.error
        AttendanceStatus.SCHEDULED -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.secondary
    }
    Surface(color = bg, shape = MaterialTheme.shapes.extraSmall) {
        Text(
            text = status.label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExtracurricularEntryDialog(
    existing: OutdoorActivityRecord?,
    goals: List<Goal>,
    onDismiss: () -> Unit,
    onSave: (
        title: String,
        category: ExtracurricularCategory,
        dateEpochDay: Long,
        durationMinutes: Int,
        location: String,
        description: String,
        attendance: AttendanceStatus,
        notes: String,
        goalId: String?
    ) -> Unit
) {
    val today = remember { LocalDate.now().toEpochDay() }
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var category by remember { mutableStateOf(existing?.extracurricularCategory ?: ExtracurricularCategory.SPORTS_PRACTICE) }
    var catExpanded by remember { mutableStateOf(false) }
    var selectedDateEpoch by remember { mutableLongStateOf(existing?.dateEpochDay ?: today) }
    var durationText by remember { mutableStateOf(((existing?.durationSeconds ?: 3600L) / 60L).coerceAtLeast(15L).toString()) }
    var location by remember { mutableStateOf(existing?.locationLabel ?: "") }
    var description by remember { mutableStateOf(existing?.description ?: "") }
    var attendance by remember { mutableStateOf(existing?.attendanceStatus ?: AttendanceStatus.ATTENDED) }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var selectedGoalId by remember { mutableStateOf(existing?.linkedGoalId) }
    var goalExpanded by remember { mutableStateOf(false) }

    val selectedGoalTitle = goals.firstOrNull { it.id == selectedGoalId }?.title ?: "None (Optional)"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Log Extracurricular Activity" else "Edit Activity") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(140) },
                    label = { Text("Activity Name *") },
                    placeholder = { Text("e.g., Robotics Workshop, Soccer Practice") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("extra_title_input")
                )

                ExposedDropdownMenuBox(
                    expanded = catExpanded,
                    onExpandedChange = { catExpanded = !catExpanded }
                ) {
                    OutlinedTextField(
                        value = category.label,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Category") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = catExpanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = catExpanded, onDismissRequest = { catExpanded = false }) {
                        ExtracurricularCategory.entries.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(cat.label) },
                                onClick = {
                                    category = cat
                                    catExpanded = false
                                }
                            )
                        }
                    }
                }

                // Quick Date selector
                Text("Date: ${DateFormatUtils.formatWithYear(selectedDateEpoch)}", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(-2L to "2d ago", -1L to "Yesterday", 0L to "Today", 1L to "Tomorrow").forEach { (offset, label) ->
                        val epoch = today + offset
                        FilterChip(
                            selected = selectedDateEpoch == epoch,
                            onClick = { selectedDateEpoch = epoch },
                            label = { Text(label) }
                        )
                    }
                }

                OutlinedTextField(
                    value = durationText,
                    onValueChange = { durationText = it.filter { c -> c.isDigit() }.take(4) },
                    label = { Text("Duration (minutes)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("extra_duration_input")
                )

                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it.take(160) },
                    label = { Text("Location (optional)") },
                    placeholder = { Text("e.g., Community Center, School Field") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it.take(800) },
                    label = { Text("Description (optional)") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Attendance Status", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AttendanceStatus.entries.forEach { st ->
                        FilterChip(
                            selected = attendance == st,
                            onClick = { attendance = st },
                            label = { Text(st.label) }
                        )
                    }
                }

                if (goals.isNotEmpty()) {
                    ExposedDropdownMenuBox(
                        expanded = goalExpanded,
                        onExpandedChange = { goalExpanded = !goalExpanded }
                    ) {
                        OutlinedTextField(
                            value = selectedGoalTitle,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Link to Goal") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = goalExpanded) },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = goalExpanded, onDismissRequest = { goalExpanded = false }) {
                            DropdownMenuItem(
                                text = { Text("None") },
                                onClick = {
                                    selectedGoalId = null
                                    goalExpanded = false
                                }
                            )
                            goals.forEach { g ->
                                DropdownMenuItem(
                                    text = { Text(g.title) },
                                    onClick = {
                                        selectedGoalId = g.id
                                        goalExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it.take(800) },
                    label = { Text("Personal Notes (optional)") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val mins = (durationText.toIntOrNull() ?: 60).coerceIn(1, 1440)
                    onSave(title, category, selectedDateEpoch, mins, location, description, attendance, notes, selectedGoalId)
                },
                enabled = title.isNotBlank(),
                modifier = Modifier.testTag("extra_save_button")
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
