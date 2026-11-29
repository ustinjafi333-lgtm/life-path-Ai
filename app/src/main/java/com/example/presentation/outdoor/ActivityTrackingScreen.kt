package com.example.presentation.outdoor

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.analytics.OutdoorMetricsEngine
import com.example.domain.model.OutdoorActivityType
import com.example.location.NearbyPlacesHelper
import com.example.location.OutdoorTrackingService
import com.example.location.OutdoorTrackingStateHolder
import com.example.presentation.LifePathViewModel
import com.example.ui.theme.LocalLifePathColors
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState

/**
 * Dedicated full-screen GPS Activity Tracking Composable.
 * Combines an interactive Google Map (with built-in GPS Route Canvas fallback if MAPS_API_KEY is unset),
 * start/pause/resume/stop controls, and real-time distance, duration, and pace/speed counters
 * powered by Android's Fused Location Provider via OutdoorTrackingService.
 */
@SuppressLint("MissingPermission")
@Composable
fun ActivityTrackingScreen(
    viewModel: LifePathViewModel? = null,
    onBack: () -> Unit = {}
) {
    val context = LocalContext.current
    val trackingState by (viewModel?.outdoorTrackingState ?: OutdoorTrackingStateHolder.sessionState)
        .collectAsStateWithLifecycle()

    val isMapsKeyConfigured = remember { NearbyPlacesHelper.isMapsKeyConfigured() }
    val fusedLocationClient = remember(context) {
        LocationServices.getFusedLocationProviderClient(context)
    }

    var hasLocationPermission by remember {
        mutableStateOf(hasTrackingLocationPermission(context))
    }
    var selectedType by remember { mutableStateOf(OutdoorActivityType.RUNNING) }
    var customTypeName by remember { mutableStateOf("") }
    var currentLatLng by remember { mutableStateOf(LatLng(37.7749, -122.4194)) }
    var pendingPermissionAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var statusNotice by remember { mutableStateOf<String?>(null) }

    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(currentLatLng, 15f)
    }

    fun recenterOnCurrentLocation() {
        if (!hasTrackingLocationPermission(context)) return
        val cts = CancellationTokenSource()
        fusedLocationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token)
            .addOnSuccessListener { loc ->
                if (loc != null) {
                    val target = LatLng(loc.latitude, loc.longitude)
                    currentLatLng = target
                    cameraPositionState.position = CameraPosition.fromLatLngZoom(target, 16f)
                } else {
                    fusedLocationClient.lastLocation.addOnSuccessListener { last ->
                        if (last != null) {
                            val target = LatLng(last.latitude, last.longitude)
                            currentLatLng = target
                            cameraPositionState.position = CameraPosition.fromLatLngZoom(target, 16f)
                        }
                    }
                }
            }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        hasLocationPermission = granted
        val action = pendingPermissionAction
        pendingPermissionAction = null
        if (granted) {
            statusNotice = null
            recenterOnCurrentLocation()
            action?.invoke()
        } else {
            val msg = "Location permission is needed to track GPS distance and route."
            statusNotice = msg
            viewModel?.showMessage(msg)
        }
    }

    fun requestPermissionsThen(includeNotifications: Boolean = false, action: () -> Unit) {
        if (hasTrackingLocationPermission(context)) {
            hasLocationPermission = true
            action()
        } else {
            pendingPermissionAction = action
            val perms = buildList {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                if (includeNotifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }.toTypedArray()
            permissionLauncher.launch(perms)
        }
    }

    // Automatically follow latest GPS fix while tracking
    LaunchedEffect(trackingState.routePoints.size) {
        trackingState.routePoints.lastOrNull()?.let { latest ->
            val target = LatLng(latest.lat, latest.lng)
            currentLatLng = target
            cameraPositionState.position = CameraPosition.fromLatLngZoom(target, 16.5f)
        }
    }

    val routeLatLngs = remember(trackingState.routePoints) {
        trackingState.routePoints.map { LatLng(it.lat, it.lng) }
    }
    val ext = LocalLifePathColors.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("activity_tracking_screen")
    ) {
        // Full-bleed interactive Google Map (or built-in GPS Route Canvas if MAPS_API_KEY is unset)
        if (isMapsKeyConfigured) {
            GoogleMap(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("activity_tracking_map"),
                cameraPositionState = cameraPositionState,
                properties = MapProperties(isMyLocationEnabled = hasLocationPermission),
                uiSettings = MapUiSettings(
                    myLocationButtonEnabled = false,
                    zoomControlsEnabled = false,
                    compassEnabled = true
                )
            ) {
                if (routeLatLngs.size >= 2) {
                    Polyline(
                        points = routeLatLngs,
                        color = MaterialTheme.colorScheme.primary,
                        width = 12f
                    )
                }
                routeLatLngs.firstOrNull()?.let { startPt ->
                    Marker(
                        state = MarkerState(position = startPt),
                        title = "Start",
                        icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_GREEN)
                    )
                }
                if (routeLatLngs.size >= 2) {
                    routeLatLngs.lastOrNull()?.let { livePt ->
                        Marker(
                            state = MarkerState(position = livePt),
                            title = if (trackingState.isActive) "Current Position" else "Finish",
                            icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE)
                        )
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 84.dp, start = 16.dp, end = 16.dp, bottom = 270.dp)
            ) {
                GpsRouteCanvasCard(
                    routePoints = trackingState.routePoints,
                    isLiveTracking = trackingState.isActive && !trackingState.isPaused,
                    distanceMeters = trackingState.distanceMeters,
                    height = 420.dp,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("activity_tracking_map"),
                    footerNote = null
                )
            }
        }

        // Top Floating Header Bar (Back + Live GPS Signal Pill + Recenter Button)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            FilledTonalIconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("activity_tracking_back")
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                tonalElevation = 4.dp,
                shadowElevation = 2.dp,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                modifier = Modifier
                    .weight(1f, fill = false)
                    .padding(horizontal = 10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GpsFixed,
                        contentDescription = null,
                        tint = when {
                            trackingState.isActive && !trackingState.isPaused -> ext.success
                            trackingState.isPaused -> ext.warning
                            else -> MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (trackingState.isActive) trackingState.signalStatus else "Live GPS Tracker",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            FilledTonalIconButton(
                onClick = {
                    requestPermissionsThen { recenterOnCurrentLocation() }
                },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("activity_tracking_recenter")
            ) {
                Icon(Icons.Rounded.MyLocation, contentDescription = "Center on my location")
            }
        }

        // Bottom Floating Live Metrics & Start/Stop Control Panel
        ElevatedCard(
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Status header & live point count
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val activityLabel = if (trackingState.isActive) {
                        if (trackingState.activityType == OutdoorActivityType.OTHER_OUTDOOR && trackingState.customTypeName.isNotBlank()) {
                            trackingState.customTypeName
                        } else {
                            trackingState.activityType.label
                        }
                    } else {
                        selectedType.label
                    }
                    Text(
                        text = if (trackingState.isActive) activityLabel else "Track Outdoor Activity",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Surface(
                        color = when {
                            trackingState.isActive && !trackingState.isPaused -> ext.successContainer
                            trackingState.isPaused -> ext.warningContainer
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        },
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = when {
                                trackingState.isActive && trackingState.isPaused -> "Paused"
                                trackingState.isActive -> "Recording • ${trackingState.routePoints.size} pts"
                                else -> "Ready"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                trackingState.isActive && !trackingState.isPaused -> ext.success
                                trackingState.isPaused -> ext.warning
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                // Real-time Distance, Duration & Pace/Speed Counters
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TrackingMetricReadout(
                        label = "Distance (GPS est.)",
                        value = OutdoorMetricsEngine.formatDistanceKm(trackingState.distanceMeters),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("activity_tracking_distance")
                    )
                    TrackingMetricReadout(
                        label = "Duration",
                        value = OutdoorMetricsEngine.formatDuration(trackingState.elapsedSeconds),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("activity_tracking_duration")
                    )
                    val activeType = if (trackingState.isActive) trackingState.activityType else selectedType
                    TrackingMetricReadout(
                        label = if (activeType.supportsPace) "Avg Pace" else "Avg Speed",
                        value = if (activeType.supportsPace) {
                            OutdoorMetricsEngine.formatPace(trackingState.avgPaceMinPerKm)
                        } else {
                            OutdoorMetricsEngine.formatSpeed(trackingState.avgSpeedKmh)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }

                HorizontalDivider()

                // Activity type selector when idle
                AnimatedVisibility(
                    visible = !trackingState.isActive,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutdoorActivityType.entries.forEach { type ->
                                FilterChip(
                                    selected = selectedType == type,
                                    onClick = { selectedType = type },
                                    label = { Text(type.label) },
                                    modifier = Modifier.testTag("activity_tracking_type_${type.name.lowercase()}")
                                )
                            }
                        }
                        if (selectedType == OutdoorActivityType.OTHER_OUTDOOR) {
                            OutlinedTextField(
                                value = customTypeName,
                                onValueChange = { customTypeName = it.take(60) },
                                label = { Text("Custom activity name") },
                                placeholder = { Text("e.g., Trail Skating, Rowing") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                statusNotice?.let { notice ->
                    Text(
                        text = notice,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                // Start / Pause / Stop Controls
                if (!trackingState.isActive) {
                    Button(
                        onClick = {
                            requestPermissionsThen(includeNotifications = true) {
                                if (viewModel != null) {
                                    viewModel.startOutdoorTracking(context, selectedType, customTypeName)
                                } else {
                                    OutdoorTrackingService.start(context, selectedType, customTypeName)
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("activity_tracking_start_button")
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Start Tracking")
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = {
                                if (trackingState.isPaused) {
                                    if (viewModel != null) viewModel.resumeOutdoorTracking(context)
                                    else OutdoorTrackingService.sendAction(context, OutdoorTrackingService.ACTION_RESUME)
                                } else {
                                    if (viewModel != null) viewModel.pauseOutdoorTracking(context)
                                    else OutdoorTrackingService.sendAction(context, OutdoorTrackingService.ACTION_PAUSE)
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .testTag("activity_tracking_pause_resume_button")
                        ) {
                            Icon(
                                imageVector = if (trackingState.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                contentDescription = null
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (trackingState.isPaused) "Resume" else "Pause")
                        }

                        Button(
                            onClick = {
                                if (viewModel != null) {
                                    showSaveDialog = true
                                } else {
                                    OutdoorTrackingService.sendAction(context, OutdoorTrackingService.ACTION_FINISH)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .testTag("activity_tracking_stop_button")
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Stop")
                        }

                        FilledTonalIconButton(
                            onClick = { showDiscardDialog = true },
                            shape = CircleShape,
                            modifier = Modifier
                                .size(52.dp)
                                .testTag("activity_tracking_discard_button")
                        ) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Cancel and discard session",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSaveDialog && viewModel != null) {
        val defaultTitle = remember(trackingState.activityType, trackingState.customTypeName) {
            val base = if (trackingState.activityType == OutdoorActivityType.OTHER_OUTDOOR && trackingState.customTypeName.isNotBlank()) {
                trackingState.customTypeName
            } else {
                trackingState.activityType.label
            }
            "$base Session"
        }
        var title by remember { mutableStateOf(defaultTitle) }
        var locationLabel by remember { mutableStateOf("") }
        var notes by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Stop & Save Activity") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "${OutdoorMetricsEngine.formatDistanceKm(trackingState.distanceMeters)} (GPS est.) • ${OutdoorMetricsEngine.formatDuration(trackingState.elapsedSeconds)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it.take(140) },
                        label = { Text("Activity Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = locationLabel,
                        onValueChange = { locationLabel = it.take(140) },
                        label = { Text("Location / Park (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it.take(800) },
                        label = { Text("Notes (optional)") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSaveDialog = false
                        viewModel.finishAndSaveOutdoorTracking(
                            context = context,
                            title = title,
                            locationLabel = locationLabel,
                            notes = notes,
                            linkedGoalId = null
                        )
                    }
                ) { Text("Save Session") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("Keep Tracking") }
            }
        )
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text("Discard Active Session?") },
            text = { Text("GPS tracking will stop and this session's recorded distance and route will be discarded.") },
            confirmButton = {
                Button(
                    onClick = {
                        showDiscardDialog = false
                        if (viewModel != null) {
                            viewModel.cancelOutdoorTracking(context)
                        } else {
                            OutdoorTrackingService.sendAction(context, OutdoorTrackingService.ACTION_CANCEL)
                        }
                    }
                ) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) { Text("Keep Tracking") }
            }
        )
    }
}

@Composable
private fun TrackingMetricReadout(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

private fun hasTrackingLocationPermission(context: Context): Boolean {
    return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
}
