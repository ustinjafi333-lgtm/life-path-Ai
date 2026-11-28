package com.example.presentation.wellness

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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.WellnessLogType
import com.example.presentation.LifePathViewModel
import com.example.ui.charts.SimpleValueTrendChart
import com.example.ui.components.EmptyStateView
import com.example.ui.components.LifePathCard
import com.example.ui.components.SectionHeader
import com.example.ui.theme.LocalLifePathColors
import com.example.utils.DateFormatUtils
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WellnessScreen(
    viewModel: LifePathViewModel,
    onBack: () -> Unit
) {
    val logs by viewModel.wellnessLogs.collectAsStateWithLifecycle()
    var showLogDialog by remember { mutableStateOf(false) }

    val today = remember { LocalDate.now() }
    val todayEpoch = remember(today) { today.toEpochDay() }
    val waterToday = remember(logs, todayEpoch) {
        logs.filter { it.dateEpochDay == todayEpoch && it.logType == WellnessLogType.WATER }.sumOf { it.valueAmount }
    }
    val sleepToday = remember(logs, todayEpoch) {
        logs.filter { it.dateEpochDay == todayEpoch && it.logType == WellnessLogType.SLEEP }.sumOf { it.valueAmount }
    }

    val waterTrend = remember(logs, today) {
        (6L downTo 0L).map { offset ->
            val d = today.minusDays(offset)
            val ep = d.toEpochDay()
            val total = logs.filter { it.dateEpochDay == ep && it.logType == WellnessLogType.WATER }
                .sumOf { it.valueAmount }.toFloat()
            d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()).take(3) to total
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Wellness & Fitness") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("wellness_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showLogDialog = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("wellness_add_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Log Wellness Activity")
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // General Wellness Notice
            item {
                LifePathCard(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.Info, contentDescription = "General Wellness Info", tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = "General wellness & habit tracking only — not medical advice, diagnosis, or treatment.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Quick Hydration & Sleep Cards
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LifePathCard(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.WaterDrop, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(20.dp))
                            Text("Hydration", style = MaterialTheme.typography.titleSmall)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("${"%.0f".format(waterToday)} glasses", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { viewModel.addWellnessLog(WellnessLogType.WATER, "Water Glass", 1.0, "glasses", "") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("wellness_quick_water")
                        ) { Text("+1 Glass") }
                    }
                    LifePathCard(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.Bedtime, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(20.dp))
                            Text("Sleep Today", style = MaterialTheme.typography.titleSmall)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (sleepToday > 0) "${"%.1f".format(sleepToday)} hrs" else "Not logged",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { viewModel.addWellnessLog(WellnessLogType.SLEEP, "Night Sleep", 7.5, "hours", "") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("wellness_quick_sleep")
                        ) { Text("+7.5 hrs") }
                    }
                }
            }

            // 7-Day Hydration Trend
            item {
                LifePathCard {
                    Text("7-Day Hydration Trend", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))
                    SimpleValueTrendChart(
                        values = waterTrend,
                        barColor = MaterialTheme.colorScheme.secondary,
                        unitSuffix = "g"
                    )
                }
            }

            item { SectionHeader(title = "Recent Wellness Logs (${logs.size})") }

            if (logs.isEmpty()) {
                item {
                    EmptyStateView(
                        icon = Icons.Rounded.FitnessCenter,
                        title = "No wellness logs yet",
                        subtitle = "Track workouts, meals, hydration, sleep, and daily lifestyle habits to support sustainable growth.",
                        action = {
                            Button(onClick = { showLogDialog = true }) { Text("Log First Entry") }
                        }
                    )
                }
            } else {
                items(logs, key = { it.id }) { log ->
                    LifePathCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(log.title, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "${log.logType.label} • ${"%.1f".format(log.valueAmount)} ${log.unit} • ${DateFormatUtils.formatShort(log.dateEpochDay)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = LocalLifePathColors.current.success
                                )
                                if (log.notes.isNotBlank()) {
                                    Text(log.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            IconButton(onClick = { viewModel.deleteWellnessLog(log.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete wellness log", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(72.dp)) }
        }
    }

    if (showLogDialog) {
        var selectedType by remember { mutableStateOf(WellnessLogType.WORKOUT) }
        var title by remember { mutableStateOf("") }
        var amountText by remember { mutableStateOf("30") }
        var notes by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showLogDialog = false },
            title = { Text("Log Wellness Entry") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        WellnessLogType.entries.forEach { t ->
                            FilterChip(
                                selected = selectedType == t,
                                onClick = { selectedType = t },
                                label = { Text(t.label) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Title") },
                        placeholder = { Text("e.g., Morning Run, Healthy Lunch") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text("Amount (${selectedType.defaultUnit})") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Notes (optional)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val amt = amountText.toDoubleOrNull() ?: 1.0
                        viewModel.addWellnessLog(selectedType, title, amt, selectedType.defaultUnit, notes)
                        showLogDialog = false
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showLogDialog = false }) { Text("Cancel") }
            }
        )
    }
}
