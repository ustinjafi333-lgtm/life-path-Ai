package com.example.presentation.outdoor

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.analytics.OutdoorMetricsEngine
import com.example.domain.model.OutdoorActivityRecord
import com.example.domain.model.OutdoorActivityType
import com.example.domain.model.OutdoorRecordKind
import com.example.location.NearbyPlacesHelper
import com.example.presentation.LifePathViewModel
import com.example.ui.charts.SimpleValueTrendChart
import com.example.ui.components.EmptyStateView
import com.example.ui.components.LifePathCard
import com.example.ui.components.MetricTile
import com.example.ui.components.SectionHeader
import com.example.ui.theme.LocalLifePathColors
import com.example.utils.DateFormatUtils
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState

private enum class HistoryTypeFilter(val label: String) {
    ALL("All"),
    RUNNING("Running"),
    WALKING("Walking"),
    CYCLING("Cycling"),
    HIKING("Hiking"),
    OTHER_OUTDOOR("Other Outdoor"),
    EXTRACURRICULAR("Extracurricular")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OutdoorHistoryScreen(
    viewModel: LifePathViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val records by viewModel.outdoorActivities.collectAsStateWithLifecycle()
    val goals by viewModel.goals.collectAsStateWithLifecycle()

    var summaryWindowDays by remember { mutableIntStateOf(7) }
    var chartShowsDistance by remember { mutableStateOf(true) }
    var activeFilter by remember { mutableStateOf(HistoryTypeFilter.ALL) }
    var compareMode by remember { mutableStateOf(false) }
    var selectedCompareIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var routeModalRecord by remember { mutableStateOf<OutdoorActivityRecord?>(null) }
    var pendingDeleteRecord by remember { mutableStateOf<OutdoorActivityRecord?>(null) }

    val summary = remember(records, summaryWindowDays) {
        OutdoorMetricsEngine.computePeriodSummary(records, summaryWindowDays)
    }

    val filteredRecords = remember(records, activeFilter) {
        when (activeFilter) {
            HistoryTypeFilter.ALL -> records
            HistoryTypeFilter.EXTRACURRICULAR -> records.filter { it.recordKind == OutdoorRecordKind.EXTRACURRICULAR }
            HistoryTypeFilter.RUNNING -> records.filter { it.recordKind == OutdoorRecordKind.GPS_OUTDOOR && it.activityType == OutdoorActivityType.RUNNING }
            HistoryTypeFilter.WALKING -> records.filter { it.recordKind == OutdoorRecordKind.GPS_OUTDOOR && it.activityType == OutdoorActivityType.WALKING }
            HistoryTypeFilter.CYCLING -> records.filter { it.recordKind == OutdoorRecordKind.GPS_OUTDOOR && it.activityType == OutdoorActivityType.CYCLING }
            HistoryTypeFilter.HIKING -> records.filter { it.recordKind == OutdoorRecordKind.GPS_OUTDOOR && it.activityType == OutdoorActivityType.HIKING }
            HistoryTypeFilter.OTHER_OUTDOOR -> records.filter { it.recordKind == OutdoorRecordKind.GPS_OUTDOOR && it.activityType == OutdoorActivityType.OTHER_OUTDOOR }
        }
    }

    val comparison = remember(selectedCompareIds, records) {
        if (selectedCompareIds.size == 2) {
            val a = records.firstOrNull { it.id == selectedCompareIds[0] }
            val b = records.firstOrNull { it.id == selectedCompareIds[1] }
            if (a != null && b != null) OutdoorMetricsEngine.compareSessions(a, b) else null
        } else null
    }

    val ext = LocalLifePathColors.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Activity History") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("history_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(
                        onClick = {
                            compareMode = !compareMode
                            if (!compareMode) selectedCompareIds = emptyList()
                        },
                        modifier = Modifier.testTag("history_compare_toggle")
                    ) {
                        Icon(Icons.Rounded.CompareArrows, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (compareMode) "Done" else "Compare")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("outdoor_history_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Weekly / Monthly Summary Window Selector
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = summaryWindowDays == 7,
                        onClick = { summaryWindowDays = 7 },
                        label = { Text("Weekly (7d)") },
                        modifier = Modifier.testTag("history_window_7")
                    )
                    FilterChip(
                        selected = summaryWindowDays == 30,
                        onClick = { summaryWindowDays = 30 },
                        label = { Text("Monthly (30d)") },
                        modifier = Modifier.testTag("history_window_30")
                    )
                }
            }

            // Summary Tiles
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricTile(
                        label = "Est. Distance",
                        value = OutdoorMetricsEngine.formatDistanceKm(summary.totalDistanceMeters),
                        icon = Icons.Rounded.Route,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = "Total Time",
                        value = "${summary.totalDurationSeconds / 60}m",
                        icon = Icons.Rounded.Timer,
                        tint = ext.success,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Distance & Duration Trend Chart
            item {
                LifePathCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (chartShowsDistance) "7-Day Distance Trend (km)" else "7-Day Duration Trend (min)",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = chartShowsDistance,
                                onClick = { chartShowsDistance = true },
                                label = { Text("Dist") }
                            )
                            FilterChip(
                                selected = !chartShowsDistance,
                                onClick = { chartShowsDistance = false },
                                label = { Text("Time") }
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    SimpleValueTrendChart(
                        values = if (chartShowsDistance) summary.dailyDistanceKm else summary.dailyDurationMin,
                        barColor = if (chartShowsDistance) MaterialTheme.colorScheme.primary else ext.success,
                        unitSuffix = if (chartShowsDistance) "km" else "m"
                    )
                }
            }

            // Session Comparison Card (when 2 sessions selected)
            if (compareMode) {
                item {
                    LifePathCard(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)) {
                        Text("Session Comparison (${selectedCompareIds.size}/2 selected)", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(6.dp))
                        if (comparison == null) {
                            Text(
                                text = "Select any two activities below to compare distance, duration, and pace/speed.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Text(
                                text = "${comparison.first.displayTitle()} vs ${comparison.second.displayTitle()}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.height(6.dp))
                            val distSign = if (comparison.distanceDeltaMeters >= 0) "+" else ""
                            val durSign = if (comparison.durationDeltaSeconds >= 0) "+" else "-"
                            Text(
                                text = "• Distance diff: $distSign${"%.2f".format(comparison.distanceDeltaMeters / 1000.0)} km",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                text = "• Duration diff: $durSign${OutdoorMetricsEngine.formatDuration(kotlin.math.abs(comparison.durationDeltaSeconds))}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (comparison.first.avgSpeedKmh > 0.0 || comparison.second.avgSpeedKmh > 0.0) {
                                val spdSign = if (comparison.speedDeltaKmh >= 0) "+" else ""
                                Text(
                                    text = "• Speed diff: $spdSign${"%.1f".format(comparison.speedDeltaKmh)} km/h",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }

            // Filter Chips
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HistoryTypeFilter.entries.forEach { f ->
                        FilterChip(
                            selected = activeFilter == f,
                            onClick = { activeFilter = f },
                            label = { Text(f.label) },
                            modifier = Modifier.testTag("history_filter_${f.name.lowercase()}")
                        )
                    }
                }
            }

            item {
                SectionHeader(title = "Completed Sessions (${filteredRecords.size})")
            }

            if (filteredRecords.isEmpty()) {
                item {
                    EmptyStateView(
                        icon = Icons.Rounded.History,
                        title = "No matching activities",
                        subtitle = "Start a GPS outdoor session or log an extracurricular activity to build your history."
                    )
                }
            } else {
                items(filteredRecords, key = { it.id }) { rec ->
                    val linkedGoalTitle = remember(goals, rec.linkedGoalId) {
                        rec.linkedGoalId?.let { gid -> goals.firstOrNull { it.id == gid }?.title }
                    }
                    val isSelectedForCompare = rec.id in selectedCompareIds
                    LifePathCard(modifier = Modifier.testTag("history_item_${rec.id}")) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                if (compareMode) {
                                    Checkbox(
                                        checked = isSelectedForCompare,
                                        onCheckedChange = { checked ->
                                            selectedCompareIds = if (checked) {
                                                (selectedCompareIds + rec.id).takeLast(2)
                                            } else {
                                                selectedCompareIds - rec.id
                                            }
                                        }
                                    )
                                }
                                Column {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Surface(
                                            color = if (rec.recordKind == OutdoorRecordKind.GPS_OUTDOOR) {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.tertiaryContainer
                                            },
                                            shape = MaterialTheme.shapes.extraSmall
                                        ) {
                                            Text(
                                                text = rec.displayTypeLabel(),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (rec.recordKind == OutdoorRecordKind.GPS_OUTDOOR) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.tertiary
                                                },
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Text(
                                            text = DateFormatUtils.formatShort(rec.dateEpochDay),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(rec.displayTitle(), style = MaterialTheme.typography.titleSmall)
                                }
                            }
                            IconButton(
                                onClick = { pendingDeleteRecord = rec },
                                modifier = Modifier.testTag("history_delete_${rec.id}")
                            ) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete activity", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }

                        Spacer(Modifier.height(6.dp))
                        if (rec.recordKind == OutdoorRecordKind.GPS_OUTDOOR) {
                            val paceOrSpeed = if (rec.activityType.supportsPace && rec.avgPaceMinPerKm > 0.0) {
                                OutdoorMetricsEngine.formatPace(rec.avgPaceMinPerKm)
                            } else {
                                OutdoorMetricsEngine.formatSpeed(rec.avgSpeedKmh)
                            }
                            Text(
                                text = "${OutdoorMetricsEngine.formatDistanceKm(rec.distanceMeters)} (est.) • ${OutdoorMetricsEngine.formatDuration(rec.durationSeconds)} • $paceOrSpeed",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Text(
                                text = "${rec.durationSeconds / 60} min • ${rec.attendanceStatus.label}${if (rec.locationLabel.isNotBlank()) " • ${rec.locationLabel}" else ""}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }

                        if (!linkedGoalTitle.isNullOrBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Linked Goal: $linkedGoalTitle",
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.success
                            )
                        }
                        if (rec.notes.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(rec.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (rec.recordKind == OutdoorRecordKind.GPS_OUTDOOR) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { routeModalRecord = rec },
                                modifier = Modifier.testTag("history_view_route_${rec.id}")
                            ) {
                                Icon(Icons.Rounded.Map, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("View Route (${rec.routePoints.size} pts)")
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    // Historical Route Map Modal
    val routeRecord = routeModalRecord
    if (routeRecord != null) {
        HistoricalRouteDialog(
            record = routeRecord,
            onDismiss = { routeModalRecord = null },
            onOpenExternalMaps = { lat, lng, label ->
                val uri = Uri.parse("geo:$lat,$lng?q=$lat,$lng(${Uri.encode(label)})")
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            }
        )
    }

    // Delete Confirmation Dialog
    val delRecord = pendingDeleteRecord
    if (delRecord != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteRecord = null },
            title = { Text("Delete Activity Record?") },
            text = { Text("This permanently removes \"${delRecord.displayTitle()}\" and any recorded GPS route from your device and cloud storage.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteOutdoorActivity(delRecord.id)
                        selectedCompareIds = selectedCompareIds - delRecord.id
                        pendingDeleteRecord = null
                    }
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteRecord = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun HistoricalRouteDialog(
    record: OutdoorActivityRecord,
    onDismiss: () -> Unit,
    onOpenExternalMaps: (Double, Double, String) -> Unit
) {
    val isMapsKeyConfigured = remember { NearbyPlacesHelper.isMapsKeyConfigured() }
    val latLngs = remember(record.routePoints) { record.routePoints.map { LatLng(it.lat, it.lng) } }
    val firstPt = latLngs.firstOrNull()
    val cameraState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(firstPt ?: LatLng(37.7749, -122.4194), 15f)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(record.displayTitle()) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${record.displayTypeLabel()} • ${DateFormatUtils.formatWithYear(record.dateEpochDay)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${OutdoorMetricsEngine.formatDistanceKm(record.distanceMeters)} (GPS est.) • ${OutdoorMetricsEngine.formatDuration(record.durationSeconds)} • ${OutdoorMetricsEngine.formatSpeed(record.avgSpeedKmh)}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                if (latLngs.isEmpty()) {
                    Text(
                        text = "No GPS route coordinates were captured during this session (e.g., indoor signal or short session).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else if (isMapsKeyConfigured) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .clip(MaterialTheme.shapes.medium)
                    ) {
                        GoogleMap(
                            modifier = Modifier.fillMaxSize(),
                            cameraPositionState = cameraState,
                            uiSettings = MapUiSettings(zoomControlsEnabled = true)
                        ) {
                            if (latLngs.size >= 2) {
                                Polyline(points = latLngs, color = MaterialTheme.colorScheme.primary, width = 10f)
                            }
                            Marker(
                                state = MarkerState(position = latLngs.first()),
                                title = "Start",
                                icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_GREEN)
                            )
                            if (latLngs.size >= 2) {
                                Marker(
                                    state = MarkerState(position = latLngs.last()),
                                    title = "Finish",
                                    icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_RED)
                                )
                            }
                        }
                    }
                } else {
                    GpsRouteCanvasCard(
                        routePoints = record.routePoints,
                        isLiveTracking = false,
                        distanceMeters = record.distanceMeters,
                        height = 200.dp,
                        footerNote = null
                    )
                }
                if (firstPt != null) {
                    OutlinedButton(
                        onClick = { onOpenExternalMaps(firstPt.latitude, firstPt.longitude, record.displayTitle()) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Directions, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open Start Location in Google Maps")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
