package com.example.presentation.focus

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
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.AppUsageStatItem
import com.example.domain.model.FocusRecordType
import com.example.presentation.LifePathViewModel
import com.example.ui.charts.SimpleValueTrendChart
import com.example.ui.components.EmptyStateView
import com.example.ui.components.LifePathCard
import com.example.ui.components.ProgressRingIndicator
import com.example.ui.components.SectionHeader
import com.example.ui.theme.LocalLifePathColors
import com.example.utils.DateFormatUtils
import com.example.utils.UsageAccessHelper
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FocusScreen(
    viewModel: LifePathViewModel,
    onBack: () -> Unit,
    onOpenFocusMap: () -> Unit
) {
    val context = LocalContext.current
    val records by viewModel.focusRecords.collectAsStateWithLifecycle()

    var presetMinutes by remember { mutableIntStateOf(25) }
    var remainingSeconds by remember { mutableIntStateOf(25 * 60) }
    var isRunning by remember { mutableStateOf(false) }
    var sessionTitle by remember { mutableStateOf("Deep Work Session") }
    var showDistractionDialog by remember { mutableStateOf(false) }

    var hasUsagePermission by remember { mutableStateOf(UsageAccessHelper.hasUsageStatsPermission(context)) }
    var appUsageStats by remember { mutableStateOf<List<AppUsageStatItem>>(emptyList()) }

    LaunchedEffect(hasUsagePermission) {
        if (hasUsagePermission) {
            appUsageStats = UsageAccessHelper.loadTodayAppUsage(context)
        }
    }

    LaunchedEffect(isRunning) {
        while (isRunning && remainingSeconds > 0) {
            delay(1000L)
            remainingSeconds -= 1
            if (remainingSeconds == 0) {
                isRunning = false
                viewModel.addFocusRecord(
                    type = FocusRecordType.FOCUS_SESSION,
                    title = sessionTitle,
                    durationMinutes = presetMinutes,
                    goalId = null,
                    notes = "Completed timed focus session"
                )
            }
        }
    }

    val totalSeconds = presetMinutes * 60
    val progress = if (totalSeconds > 0) (totalSeconds - remainingSeconds).toFloat() / totalSeconds.toFloat() else 0f
    val formattedTimer = "%02d:%02d".format(remainingSeconds / 60, remainingSeconds % 60)

    val today = remember { LocalDate.now() }
    val focusTrend = remember(records, today) {
        (6L downTo 0L).map { offset ->
            val d = today.minusDays(offset)
            val ep = d.toEpochDay()
            val mins = records.filter { it.dateEpochDay == ep && it.recordType == FocusRecordType.FOCUS_SESSION }
                .sumOf { it.durationMinutes }.toFloat()
            d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()).take(3) to mins
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Focus & Screen Time") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("focus_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenFocusMap,
                        modifier = Modifier.testTag("focus_open_map_button")
                    ) {
                        Icon(Icons.Rounded.Map, contentDescription = "Open Focus Spots Map")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Focus Timer Card
            item {
                LifePathCard {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(15, 25, 45).forEach { mins ->
                                FilterChip(
                                    selected = presetMinutes == mins,
                                    onClick = {
                                        if (!isRunning) {
                                            presetMinutes = mins
                                            remainingSeconds = mins * 60
                                        }
                                    },
                                    label = { Text("${mins}m") }
                                )
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        ProgressRingIndicator(
                            progress = progress,
                            size = 148.dp,
                            strokeWidth = 10.dp,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            progressColor = MaterialTheme.colorScheme.primary,
                            centerLabel = formattedTimer
                        )
                        Spacer(Modifier.height(14.dp))
                        OutlinedTextField(
                            value = sessionTitle,
                            onValueChange = { sessionTitle = it },
                            label = { Text("Session Focus Label") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { isRunning = !isRunning },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("focus_start_pause_button")
                            ) {
                                Icon(if (isRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(if (isRunning) "Pause" else "Start")
                            }
                            OutlinedButton(
                                onClick = {
                                    isRunning = false
                                    remainingSeconds = presetMinutes * 60
                                },
                                modifier = Modifier.testTag("focus_reset_button")
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Reset Timer")
                            }
                            OutlinedButton(
                                onClick = {
                                    val elapsedMins = ((totalSeconds - remainingSeconds) / 60).coerceAtLeast(1)
                                    isRunning = false
                                    remainingSeconds = presetMinutes * 60
                                    viewModel.addFocusRecord(
                                        type = FocusRecordType.FOCUS_SESSION,
                                        title = sessionTitle,
                                        durationMinutes = elapsedMins,
                                        goalId = null,
                                        notes = "Manually saved focus session"
                                    )
                                },
                                modifier = Modifier.testTag("focus_save_session_button")
                            ) {
                                Icon(Icons.Rounded.Save, contentDescription = "Save Session")
                            }
                        }
                    }
                }
            }

            // Log Distraction Action
            item {
                OutlinedButton(
                    onClick = { showDistractionDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("focus_log_distraction_button")
                ) {
                    Icon(Icons.Rounded.NotificationsOff, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Log Distraction or Interruption")
                }
            }

            // Android UsageStatsManager Screen-Time Card (Transparent & Safe)
            item {
                LifePathCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Android Screen-Time Insights", style = MaterialTheme.typography.titleMedium)
                        }
                        TextButton(
                            onClick = {
                                hasUsagePermission = UsageAccessHelper.hasUsageStatsPermission(context)
                                if (hasUsagePermission) {
                                    appUsageStats = UsageAccessHelper.loadTodayAppUsage(context)
                                }
                            }
                        ) { Text("Refresh") }
                    }
                    Spacer(Modifier.height(6.dp))
                    if (!hasUsagePermission) {
                        Text(
                            text = "Optional: Grant Android Usage Access in system settings to view real foreground app time today. Without this permission, you can continue logging focus & distractions manually.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = { UsageAccessHelper.openUsageAccessSettings(context) },
                            modifier = Modifier.testTag("focus_open_usage_settings")
                        ) {
                            Text("Open Usage Access Settings")
                        }
                    } else if (appUsageStats.isEmpty()) {
                        Text(
                            text = "Usage Access is active. No foreground app usage above 1 minute recorded yet today.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        appUsageStats.forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(item.appLabel, style = MaterialTheme.typography.bodyMedium)
                                Text("${item.minutesToday} min", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }

            // 7-Day Focus Trend
            item {
                LifePathCard {
                    Text("7-Day Focus Trend (Minutes)", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))
                    SimpleValueTrendChart(
                        values = focusTrend,
                        barColor = MaterialTheme.colorScheme.primary,
                        unitSuffix = "m"
                    )
                }
            }

            item { SectionHeader(title = "Focus & Distraction History (${records.size})") }

            if (records.isEmpty()) {
                item {
                    EmptyStateView(
                        icon = Icons.Rounded.Timer,
                        title = "No focus records yet",
                        subtitle = "Start the focus timer above or log distractions to spot your peak productivity hours."
                    )
                }
            } else {
                items(records, key = { it.id }) { rec ->
                    val isFocus = rec.recordType == FocusRecordType.FOCUS_SESSION
                    LifePathCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(rec.title, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "${rec.recordType.label} • ${rec.durationMinutes} min • ${DateFormatUtils.formatShort(rec.dateEpochDay)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isFocus) LocalLifePathColors.current.success else LocalLifePathColors.current.warning
                                )
                                if (rec.notes.isNotBlank()) {
                                    Text(rec.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            IconButton(onClick = { viewModel.deleteFocusRecord(rec.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete focus record", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    if (showDistractionDialog) {
        var title by remember { mutableStateOf("") }
        var minsText by remember { mutableStateOf("15") }
        var notes by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showDistractionDialog = false },
            title = { Text("Log Distraction") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Distraction Source") },
                        placeholder = { Text("e.g., Social media scroll, unexpected call") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = minsText,
                        onValueChange = { minsText = it.filter { c -> c.isDigit() } },
                        label = { Text("Duration (minutes)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Trigger or Note (optional)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.addFocusRecord(
                            type = FocusRecordType.DISTRACTION,
                            title = title.ifBlank { "Distraction" },
                            durationMinutes = minsText.toIntOrNull() ?: 15,
                            goalId = null,
                            notes = notes
                        )
                        showDistractionDialog = false
                    }
                ) { Text("Log") }
            },
            dismissButton = {
                TextButton(onClick = { showDistractionDialog = false }) { Text("Cancel") }
            }
        )
    }
}
