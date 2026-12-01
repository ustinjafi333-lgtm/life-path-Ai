package com.example.presentation.outdoor

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.EventNote
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.analytics.OutdoorMetricsEngine
import com.example.domain.model.Goal
import com.example.domain.model.NearbyPlaceItem
import com.example.domain.model.OutdoorActivityType
import com.example.domain.model.OutdoorRecordKind
import com.example.domain.model.UiState
import com.example.location.NearbyDiscoveryCategory
import com.example.location.NearbyDiscoveryResult
import com.example.location.NearbyPlacesHelper
import com.example.presentation.LifePathViewModel
import com.example.ui.components.AiBadgeChip
import com.example.ui.components.LifePathCard
import com.example.ui.components.MetricTile
import com.example.ui.components.OfflineBanner
import com.example.ui.components.SectionHeader
import com.example.ui.theme.LocalLifePathColors
import com.google.android.gms.location.LocationServices
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("MissingPermission")
@Composable
fun OutdoorDashboardScreen(
    viewModel: LifePathViewModel,
    isOnline: Boolean,
    onBack: () -> Unit,
    onOpenLiveTracker: () -> Unit = {},
    onOpenHistory: () -> Unit,
    onOpenExtracurricular: () -> Unit
) {
    val context = LocalContext.current
    val trackingState by viewModel.outdoorTrackingState.collectAsStateWithLifecycle()
    val records by viewModel.outdoorActivities.collectAsStateWithLifecycle()
    val goals by viewModel.goals.collectAsStateWithLifecycle()
    val aiAnalysisState by viewModel.outdoorAiAnalysisState.collectAsStateWithLifecycle()
    val nearbyState by viewModel.nearbyDiscoveryState.collectAsStateWithLifecycle()

    val isMapsKeyConfigured = remember { NearbyPlacesHelper.isMapsKeyConfigured() }

    var hasLocationPermission by remember {
        mutableStateOf(hasAnyLocationPermission(context))
    }
    var selectedType by remember { mutableStateOf(OutdoorActivityType.RUNNING) }
    var customTypeName by remember { mutableStateOf("") }
    var currentLatLng by remember { mutableStateOf(LatLng(37.7749, -122.4194)) }
    var selectedDiscoveryCategory by remember { mutableStateOf<NearbyDiscoveryCategory?>(null) }
    var pendingActionAfterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showFinishDialog by remember { mutableStateOf(false) }
    var showCancelConfirm by remember { mutableStateOf(false) }

    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(currentLatLng, 14f)
    }

    fun fetchLastLocation(onLocated: ((LatLng) -> Unit)? = null) {
        if (!hasLocationPermission) return
        val client = LocationServices.getFusedLocationProviderClient(context)
        client.lastLocation.addOnSuccessListener { loc ->
            if (loc != null) {
                val target = LatLng(loc.latitude, loc.longitude)
                currentLatLng = target
                cameraPositionState.position = CameraPosition.fromLatLngZoom(target, 15f)
                onLocated?.invoke(target)
            } else {
                onLocated?.invoke(currentLatLng)
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        hasLocationPermission = granted
        val action = pendingActionAfterPermission
        pendingActionAfterPermission = null
        if (granted) {
            fetchLastLocation()
            action?.invoke()
        } else {
            viewModel.showMessage("Location permission is required for GPS tracking and nearby discovery.")
        }
    }

    fun requestLocationAndRun(includeNotificationPerm: Boolean = false, action: () -> Unit) {
        if (hasAnyLocationPermission(context)) {
            hasLocationPermission = true
            action()
        } else {
            pendingActionAfterPermission = action
            val perms = buildList {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                if (includeNotificationPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }.toTypedArray()
            permissionLauncher.launch(perms)
        }
    }

    // Center camera on latest live GPS point while tracking
    LaunchedEffect(trackingState.routePoints.size) {
        trackingState.routePoints.lastOrNull()?.let { pt ->
            val latLng = LatLng(pt.lat, pt.lng)
            currentLatLng = latLng
            cameraPositionState.position = CameraPosition.fromLatLngZoom(latLng, 16f)
        }
    }

    val weekSummary = remember(records) { OutdoorMetricsEngine.computePeriodSummary(records, 7) }
    val latestGpsRecord = remember(records) {
        records.firstOrNull { it.recordKind == OutdoorRecordKind.GPS_OUTDOOR && it.routePoints.isNotEmpty() }
    }
    val displayedRoute = remember(trackingState.isActive, trackingState.routePoints, latestGpsRecord) {
        if (trackingState.isActive) {
            trackingState.routePoints.map { LatLng(it.lat, it.lng) }
        } else {
            latestGpsRecord?.routePoints?.map { LatLng(it.lat, it.lng) }.orEmpty()
        }
    }
    val discoveredPlaces: List<NearbyPlaceItem> = remember(nearbyState) {
        val result = (nearbyState as? UiState.Success)?.data
        (result as? NearbyDiscoveryResult.Success)?.places.orEmpty()
    }

    val ext = LocalLifePathColors.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Outdoor & GPS") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("outdoor_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { requestLocationAndRun { fetchLastLocation() } },
                        modifier = Modifier.testTag("outdoor_locate_button")
                    ) {
                        Icon(Icons.Rounded.MyLocation, contentDescription = "Center on my location")
                    }
                    IconButton(
                        onClick = onOpenExtracurricular,
                        modifier = Modifier.testTag("outdoor_open_extracurricular_icon")
                    ) {
                        Icon(Icons.Rounded.EventNote, contentDescription = "Extracurricular activities")
                    }
                    IconButton(
                        onClick = onOpenHistory,
                        modifier = Modifier.testTag("outdoor_open_history_icon")
                    ) {
                        Icon(Icons.Rounded.History, contentDescription = "Activity history")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("outdoor_dashboard_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (!isOnline) {
                item { OfflineBanner(isOnline = false) }
            }

            // Interactive Google Map & Route Visualization
            item {
                if (isMapsKeyConfigured) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(270.dp)
                            .clip(MaterialTheme.shapes.large)
                            .testTag("outdoor_google_map")
                    ) {
                        GoogleMap(
                            modifier = Modifier.fillMaxSize(),
                            cameraPositionState = cameraPositionState,
                            properties = MapProperties(isMyLocationEnabled = hasLocationPermission),
                            uiSettings = MapUiSettings(
                                myLocationButtonEnabled = hasLocationPermission,
                                zoomControlsEnabled = true,
                                compassEnabled = true
                            )
                        ) {
                            if (displayedRoute.size >= 2) {
                                Polyline(
                                    points = displayedRoute,
                                    color = MaterialTheme.colorScheme.primary,
                                    width = 11f
                                )
                            }
                            displayedRoute.firstOrNull()?.let { startPt ->
                                Marker(
                                    state = MarkerState(position = startPt),
                                    title = if (trackingState.isActive) "Start" else "Last Route Start",
                                    icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_GREEN)
                                )
                            }
                            if (displayedRoute.size >= 2) {
                                displayedRoute.lastOrNull()?.let { endPt ->
                                    Marker(
                                        state = MarkerState(position = endPt),
                                        title = if (trackingState.isActive) "Current Position" else "Finish",
                                        icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE)
                                    )
                                }
                            }
                            discoveredPlaces.forEach { place ->
                                Marker(
                                    state = MarkerState(position = LatLng(place.lat, place.lng)),
                                    title = place.name,
                                    snippet = "${place.category}${if (place.address.isNotBlank()) " • ${place.address}" else ""}",
                                    icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_ORANGE)
                                )
                            }
                        }
                    }
                } else {
                    val canvasRoutePoints = if (trackingState.isActive) {
                        trackingState.routePoints
                    } else {
                        latestGpsRecord?.routePoints.orEmpty()
                    }
                    val canvasDistance = if (trackingState.isActive) {
                        trackingState.distanceMeters
                    } else {
                        latestGpsRecord?.distanceMeters ?: 0.0
                    }
                    GpsRouteCanvasCard(
                        routePoints = canvasRoutePoints,
                        isLiveTracking = trackingState.isActive,
                        distanceMeters = canvasDistance
                    )
                }
            }

            // GPS Tracking Controller Card
            item {
                LifePathCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (trackingState.isActive) "Active GPS Session" else "Start Outdoor Tracking",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Surface(
                            color = if (trackingState.isActive) ext.successContainer else MaterialTheme.colorScheme.surfaceVariant,
                            shape = MaterialTheme.shapes.small
                        ) {
                            Text(
                                text = when {
                                    trackingState.isActive && trackingState.isPaused -> "Paused"
                                    trackingState.isActive -> "Recording"
                                    else -> "Idle"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (trackingState.isActive) ext.success else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    if (!trackingState.isActive) {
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
                                    modifier = Modifier.testTag("outdoor_type_${type.name.lowercase()}")
                                )
                            }
                        }
                        if (selectedType == OutdoorActivityType.OTHER_OUTDOOR) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = customTypeName,
                                onValueChange = { customTypeName = it.take(60) },
                                label = { Text("Custom outdoor activity") },
                                placeholder = { Text("e.g., Trail Skating, Rowing") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("outdoor_custom_type_input")
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Location is only accessed when you start tracking or tap Discover. A visible notification remains active during tracking so you stay in full control.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = {
                                requestLocationAndRun(includeNotificationPerm = true) {
                                    viewModel.startOutdoorTracking(context, selectedType, customTypeName)
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("outdoor_start_button")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Start ${if (selectedType == OutdoorActivityType.OTHER_OUTDOOR && customTypeName.isNotBlank()) customTypeName else selectedType.label}")
                        }
                    } else {
                        // Live GPS metrics readout
                        val activeType = trackingState.activityType
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            LiveMetricColumn(
                                label = "Est. Distance",
                                value = OutdoorMetricsEngine.formatDistanceKm(trackingState.distanceMeters)
                            )
                            LiveMetricColumn(
                                label = "Duration",
                                value = OutdoorMetricsEngine.formatDuration(trackingState.elapsedSeconds)
                            )
                            LiveMetricColumn(
                                label = if (activeType.supportsPace) "Avg Pace" else "Avg Speed",
                                value = if (activeType.supportsPace) {
                                    OutdoorMetricsEngine.formatPace(trackingState.avgPaceMinPerKm)
                                } else {
                                    OutdoorMetricsEngine.formatSpeed(trackingState.avgSpeedKmh)
                                }
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "${trackingState.signalStatus} • ${trackingState.routePoints.size} valid GPS pts (GPS values are estimates)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    if (trackingState.isPaused) viewModel.resumeOutdoorTracking(context)
                                    else viewModel.pauseOutdoorTracking(context)
                                },
                                modifier = Modifier.weight(1f).testTag("outdoor_pause_resume_button")
                            ) {
                                Icon(
                                    if (trackingState.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(if (trackingState.isPaused) "Resume" else "Pause")
                            }
                            Button(
                                onClick = { showFinishDialog = true },
                                modifier = Modifier.weight(1f).testTag("outdoor_finish_button")
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Finish")
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        TextButton(
                            onClick = { showCancelConfirm = true },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.align(Alignment.End).testTag("outdoor_cancel_button")
                        ) {
                            Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Cancel Session")
                        }
                    }
                }
            }

            // Quick Navigation to Full-Screen Live Tracker, History & Extracurricular Management
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilledTonalButton(
                        onClick = onOpenLiveTracker,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("outdoor_open_live_tracker_button")
                    ) {
                        Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open Full-Screen Live Map Tracker")
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                    FilledTonalButton(
                        onClick = onOpenHistory,
                        modifier = Modifier.weight(1f).testTag("outdoor_history_nav_button")
                    ) {
                        Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("History (${records.size})")
                    }
                    OutlinedButton(
                        onClick = onOpenExtracurricular,
                        modifier = Modifier.weight(1f).testTag("outdoor_extracurricular_nav_button")
                    ) {
                        Icon(Icons.Rounded.EventNote, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Extracurricular")
                    }
                }
                }
            }

            // Weekly Outdoor Summary
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(
                        title = "Last 7 Days Summary",
                        actionLabel = "Full History",
                        onActionClick = onOpenHistory
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MetricTile(
                            label = "Est. Distance",
                            value = OutdoorMetricsEngine.formatDistanceKm(weekSummary.totalDistanceMeters),
                            icon = Icons.Rounded.Route,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "Active Time",
                            value = "${weekSummary.totalDurationSeconds / 60}m",
                            icon = Icons.Rounded.Timer,
                            tint = ext.success,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MetricTile(
                            label = "Sessions",
                            value = "${weekSummary.totalSessions}",
                            icon = Icons.AutoMirrored.Rounded.DirectionsRun,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "Active Days",
                            value = "${weekSummary.activeDaysCount}/7",
                            icon = Icons.Rounded.Explore,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Location-Based Discovery
            item {
                LifePathCard {
                    Text("Discover Nearby Activity Places", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Tap a category to search nearby parks, tracks, sports centres, libraries, and learning hubs.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        NearbyDiscoveryCategory.entries.forEach { cat ->
                            FilterChip(
                                selected = selectedDiscoveryCategory == cat,
                                onClick = {
                                    selectedDiscoveryCategory = cat
                                    requestLocationAndRun {
                                        fetchLastLocation { target ->
                                            viewModel.discoverNearbyPlaces(target.latitude, target.longitude, cat)
                                        }
                                    }
                                },
                                label = { Text(cat.label) },
                                modifier = Modifier.testTag("discover_${cat.name.lowercase()}")
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    when (val ds = nearbyState) {
                        UiState.Idle -> Unit
                        UiState.Loading -> {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                Text("Searching nearby places...", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        is UiState.Error -> {
                            Text(ds.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                        is UiState.Success -> {
                            when (val res = ds.data) {
                                is NearbyDiscoveryResult.Success -> {
                                    if (res.places.isEmpty()) {
                                        Text(
                                            text = "No ${res.category.label.lowercase()} returned in 5 km radius.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            res.places.forEach { place ->
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(place.name, style = MaterialTheme.typography.titleSmall)
                                                        if (place.address.isNotBlank()) {
                                                            Text(
                                                                place.address,
                                                                style = MaterialTheme.typography.bodySmall,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                        }
                                                    }
                                                    IconButton(
                                                        onClick = { openInGoogleMaps(context, place.lat, place.lng, place.name) }
                                                    ) {
                                                        Icon(Icons.Rounded.Directions, contentDescription = "Open in Google Maps", tint = MaterialTheme.colorScheme.primary)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                is NearbyDiscoveryResult.ApiUnavailable -> {
                                    Text(
                                        text = res.reason,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedButton(
                                        onClick = {
                                            val uri = Uri.parse("geo:${currentLatLng.latitude},${currentLatLng.longitude}?q=${Uri.encode(res.category.mapsQuery)}")
                                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                                        },
                                        modifier = Modifier.testTag("discover_open_external_maps")
                                    ) {
                                        Icon(Icons.Rounded.Directions, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Open ${res.category.label} in Google Maps")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // AI Outdoor Activity Analysis Card
            item {
                LifePathCard(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AiBadgeChip("AI Outdoor Coach")
                        FilledTonalButton(
                            onClick = { viewModel.runOutdoorAiAnalysis() },
                            enabled = isOnline && aiAnalysisState !is UiState.Loading,
                            modifier = Modifier.testTag("outdoor_ai_analyze_button")
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Analyze")
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    when (val aState = aiAnalysisState) {
                        UiState.Idle -> {
                            Text(
                                text = "Tap Analyze for Gemini AI to review your real saved GPS sessions, pace trends, consistency, and extracurricular participation.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        UiState.Loading -> {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                Text("Reviewing your recorded outdoor & extracurricular history...")
                            }
                        }
                        is UiState.Error -> {
                            Text(aState.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                        is UiState.Success -> {
                            val data = aState.data
                            Text(data.summary, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(8.dp))
                            OutdoorBulletBlock("Strengths", data.strengths)
                            OutdoorBulletBlock("Pace & Consistency Trends", data.paceAndConsistencyTrends)
                            OutdoorBulletBlock("Participation Patterns", data.participationPatterns)
                            OutdoorBulletBlock("Balanced Recommendations", data.recommendations)
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    if (showFinishDialog) {
        FinishOutdoorSessionDialog(
            defaultTitle = "${if (trackingState.activityType == OutdoorActivityType.OTHER_OUTDOOR && trackingState.customTypeName.isNotBlank()) trackingState.customTypeName else trackingState.activityType.label} Session",
            goals = goals,
            distanceMeters = trackingState.distanceMeters,
            durationSeconds = trackingState.elapsedSeconds,
            onDismiss = { showFinishDialog = false },
            onSave = { title, locationLabel, notes, linkedGoalId ->
                showFinishDialog = false
                viewModel.finishAndSaveOutdoorTracking(
                    context = context,
                    title = title,
                    locationLabel = locationLabel,
                    notes = notes,
                    linkedGoalId = linkedGoalId
                )
            }
        )
    }

    if (showCancelConfirm) {
        AlertDialog(
            onDismissRequest = { showCancelConfirm = false },
            title = { Text("Cancel Active Session?") },
            text = { Text("GPS tracking will stop and this session's route will be discarded.") },
            confirmButton = {
                Button(
                    onClick = {
                        showCancelConfirm = false
                        viewModel.cancelOutdoorTracking(context)
                    }
                ) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { showCancelConfirm = false }) { Text("Keep Tracking") }
            }
        )
    }
}

@Composable
private fun LiveMetricColumn(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun OutdoorBulletBlock(title: String, items: List<String>) {
    if (items.isEmpty()) return
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        items.forEach { line ->
            Text("• $line", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FinishOutdoorSessionDialog(
    defaultTitle: String,
    goals: List<Goal>,
    distanceMeters: Double,
    durationSeconds: Long,
    onDismiss: () -> Unit,
    onSave: (title: String, locationLabel: String, notes: String, linkedGoalId: String?) -> Unit
) {
    var title by remember { mutableStateOf(defaultTitle) }
    var locationLabel by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var selectedGoalId by remember { mutableStateOf<String?>(null) }
    var goalExpanded by remember { mutableStateOf(false) }

    val selectedGoalTitle = goals.firstOrNull { it.id == selectedGoalId }?.title ?: "None (Optional)"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Finish & Save Activity") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${OutdoorMetricsEngine.formatDistanceKm(distanceMeters)} (GPS est.) • ${OutdoorMetricsEngine.formatDuration(durationSeconds)}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(140) },
                    label = { Text("Activity Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("finish_outdoor_title_input")
                )
                OutlinedTextField(
                    value = locationLabel,
                    onValueChange = { locationLabel = it.take(140) },
                    label = { Text("Location / Park (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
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
                    label = { Text("Session Notes (optional)") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title, locationLabel, notes, selectedGoalId) },
                modifier = Modifier.testTag("finish_outdoor_save_button")
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Keep Tracking") }
        }
    )
}

private fun hasAnyLocationPermission(context: Context): Boolean {
    return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
}

private fun openInGoogleMaps(context: Context, lat: Double, lng: Double, label: String) {
    val uri = Uri.parse("geo:$lat,$lng?q=$lat,$lng(${Uri.encode(label)})")
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
}
