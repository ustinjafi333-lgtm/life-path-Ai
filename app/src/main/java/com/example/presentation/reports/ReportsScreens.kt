package com.example.presentation.reports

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
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.analytics.OutdoorMetricsEngine
import com.example.domain.analytics.PerformanceAnalyticsEngine
import com.example.domain.model.UiState
import com.example.presentation.LifePathViewModel
import com.example.ui.charts.GoalProgressChart
import com.example.ui.charts.WeeklyActivityBarChart
import com.example.ui.components.AiBadgeChip
import com.example.ui.components.EmptyStateView
import com.example.ui.components.LifePathCard
import com.example.ui.components.MetricTile
import com.example.ui.components.OfflineBanner
import com.example.ui.components.ProgressRingIndicator
import com.example.ui.components.SectionHeader
import com.example.ui.theme.LocalLifePathColors
import com.example.utils.DateFormatUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsScreen(
    viewModel: LifePathViewModel,
    isOnline: Boolean,
    onReportClick: (String) -> Unit,
    onOpenOutdoorDashboard: () -> Unit = {},
    onOpenOutdoorHistory: () -> Unit = {}
) {
    val tasks by viewModel.tasks.collectAsStateWithLifecycle()
    val activityLogs by viewModel.activityLogs.collectAsStateWithLifecycle()
    val focusRecords by viewModel.focusRecords.collectAsStateWithLifecycle()
    val outdoorRecords by viewModel.outdoorActivities.collectAsStateWithLifecycle()
    val goals by viewModel.goals.collectAsStateWithLifecycle()
    val reports by viewModel.reports.collectAsStateWithLifecycle()
    val analysisState by viewModel.performanceAnalysisState.collectAsStateWithLifecycle()
    val reportGenState by viewModel.reportGenState.collectAsStateWithLifecycle()

    var selectedPeriod by remember { mutableIntStateOf(7) }
    val periods = listOf(7 to "7 Days", 10 to "10 Days", 30 to "30 Days")

    val metrics = remember(tasks, activityLogs, focusRecords, selectedPeriod) {
        PerformanceAnalyticsEngine.computePeriodMetrics(
            tasks = tasks,
            activityLogs = activityLogs,
            focusRecords = focusRecords,
            periodDays = selectedPeriod
        )
    }
    val outdoorSummary = remember(outdoorRecords, selectedPeriod) {
        OutdoorMetricsEngine.computePeriodSummary(outdoorRecords, selectedPeriod)
    }

    val ext = LocalLifePathColors.current

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Reports & Analytics") })
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (!isOnline) {
                item { OfflineBanner(isOnline = false) }
            }

            // Period Selector
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    periods.forEach { (days, label) ->
                        FilterChip(
                            selected = selectedPeriod == days,
                            onClick = { selectedPeriod = days },
                            label = { Text(label) },
                            modifier = Modifier.testTag("reports_period_$days")
                        )
                    }
                }
            }

            // Measured Facts Tiles
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "Measured Facts ($selectedPeriod-Day Window)")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MetricTile(
                            label = "Completion",
                            value = "${metrics.completionRate}%",
                            icon = Icons.Rounded.CheckCircle,
                            tint = ext.success,
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "Focus Time",
                            value = "${metrics.totalFocusMinutes}m",
                            icon = Icons.Rounded.Timer,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MetricTile(
                            label = "Completed",
                            value = "${metrics.completedCount}/${metrics.totalPlanned}",
                            icon = Icons.Rounded.Assessment,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "Active Days",
                            value = "${metrics.activeDaysCount}d",
                            icon = Icons.Rounded.Insights,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Weekly Activity Bar Chart
            item {
                LifePathCard {
                    Text("Daily Completion Trend", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(12.dp))
                    WeeklyActivityBarChart(points = metrics.dailyPoints)
                }
            }

            // Goal Progress Chart
            if (goals.isNotEmpty()) {
                item {
                    LifePathCard {
                        Text("Goal Progress Breakdown", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(12.dp))
                        GoalProgressChart(goals = goals)
                    }
                }
            }

            // Outdoor & Extracurricular Summary Card
            item {
                LifePathCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Outdoor & Extracurricular ($selectedPeriod-Day)", style = MaterialTheme.typography.titleMedium)
                        Icon(Icons.AutoMirrored.Rounded.DirectionsRun, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "${outdoorSummary.totalSessions} session(s) (${outdoorSummary.gpsSessionsCount} GPS, ${outdoorSummary.extracurricularCount} extracurricular) • ${OutdoorMetricsEngine.formatDistanceKm(outdoorSummary.totalDistanceMeters)} est. • ${outdoorSummary.totalDurationSeconds / 60} min active",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = onOpenOutdoorHistory,
                            modifier = Modifier.weight(1f).testTag("reports_open_outdoor_history")
                        ) {
                            Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("History")
                        }
                        FilledTonalButton(
                            onClick = onOpenOutdoorDashboard,
                            modifier = Modifier.weight(1f).testTag("reports_open_outdoor_ai")
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Outdoor AI")
                        }
                    }
                }
            }

            // AI Actions
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = { viewModel.runPerformanceAnalysis(selectedPeriod) },
                        enabled = isOnline && analysisState !is UiState.Loading,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("reports_ai_analyse_button")
                    ) {
                        Icon(Icons.Rounded.Insights, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("AI Analysis")
                    }
                    Button(
                        onClick = {
                            viewModel.generateAndSaveReport(selectedPeriod) { saved ->
                                onReportClick(saved.id)
                            }
                        },
                        enabled = isOnline && reportGenState !is UiState.Loading,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("reports_generate_report_button")
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save AI Report")
                    }
                }
            }

            // Report Generation Loading/Error feedback
            when (val rState = reportGenState) {
                UiState.Loading -> {
                    item {
                        LifePathCard {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                Text("Generating and saving your $selectedPeriod-day AI report...")
                            }
                        }
                    }
                }
                is UiState.Error -> {
                    item {
                        LifePathCard(containerColor = MaterialTheme.colorScheme.errorContainer) {
                            Text(rState.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                }
                else -> Unit
            }

            // AI Performance Analysis Results
            when (val aState = analysisState) {
                UiState.Loading -> {
                    item {
                        LifePathCard {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                Text("Gemini AI is analyzing your $selectedPeriod-day performance patterns...")
                            }
                        }
                    }
                }
                is UiState.Error -> {
                    item {
                        LifePathCard(containerColor = MaterialTheme.colorScheme.errorContainer) {
                            Text(aState.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                }
                is UiState.Success -> {
                    val res = aState.data
                    item {
                        LifePathCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("AI Insights (${res.periodDays}d)", style = MaterialTheme.typography.titleMedium)
                                AiBadgeChip(label = if (res.hasSufficientData) "Grounded Analysis" else "Early Stage")
                            }
                            Spacer(Modifier.height(10.dp))
                            BulletSection("Strengths", res.strengths)
                            BulletSection("Areas for Improvement", res.improvementAreas)
                            BulletSection("Observed Patterns", res.productivityPatterns)
                            BulletSection("Next Recommendations", res.recommendations)
                        }
                    }
                }
                UiState.Idle -> Unit
            }

            // Historical Reports List
            item {
                SectionHeader(title = "Saved AI Reports (${reports.size})")
            }

            if (reports.isEmpty()) {
                item {
                    EmptyStateView(
                        icon = Icons.Rounded.Assessment,
                        title = "No saved reports yet",
                        subtitle = "Complete tasks or focus sessions, then tap Save AI Report to build your personal progress archive."
                    )
                }
            } else {
                items(reports, key = { it.id }) { report ->
                    LifePathCard(
                        onClick = { onReportClick(report.id) },
                        modifier = Modifier.testTag("report_card_${report.id}")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(report.title, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "${report.periodDays}-Day Review • ${DateFormatUtils.formatMillis(report.createdAtMillis)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = "${report.completionRate}%",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(report.summary, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportDetailScreen(
    reportId: String,
    viewModel: LifePathViewModel,
    onBack: () -> Unit
) {
    val reports by viewModel.reports.collectAsStateWithLifecycle()
    val report = remember(reports, reportId) { reports.firstOrNull { it.id == reportId } }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(report?.title ?: "AI Report", maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("report_detail_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (report != null) {
                        IconButton(
                            onClick = { showDeleteConfirm = true },
                            modifier = Modifier.testTag("report_detail_delete")
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete Report", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (report == null) {
            EmptyStateView(
                icon = Icons.Rounded.Assessment,
                title = "Report not found",
                subtitle = "This report may have been deleted.",
                modifier = Modifier.padding(innerPadding),
                action = { Button(onClick = onBack) { Text("Back") } }
            )
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                LifePathCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            AiBadgeChip(label = "${report.periodDays}-Day Review")
                            Spacer(Modifier.height(8.dp))
                            Text(report.title, style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = DateFormatUtils.formatMillis(report.createdAtMillis),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        ProgressRingIndicator(
                            progress = report.completionRate / 100f,
                            size = 76.dp,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            progressColor = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(report.summary, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Completed: ${report.completedCount} • Pending: ${report.pendingCount} • Skipped: ${report.skippedCount} • Focus: ${report.totalFocusMinutes}m",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            item {
                LifePathCard {
                    BulletSection("Key Strengths", report.strengths)
                    BulletSection("Areas to Improve", report.improvements)
                    BulletSection("Identified Obstacles", report.obstacles)
                    BulletSection("AI Recommendations", report.recommendations)
                }
            }

            if (report.nextPeriodPlan.isNotBlank()) {
                item {
                    LifePathCard {
                        Text("Next Period Action Plan", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(report.nextPeriodPlan, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }

    if (showDeleteConfirm && report != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Report?") },
            text = { Text("Remove this saved report permanently?") },
            confirmButton = {
                Button(onClick = {
                    showDeleteConfirm = false
                    viewModel.deleteReport(report.id, onDeleted = onBack)
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun BulletSection(title: String, items: List<String>) {
    if (items.isEmpty()) return
    Column(modifier = Modifier.padding(bottom = 10.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(4.dp))
        items.forEach { line ->
            Text("• $line", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp))
        }
    }
}
