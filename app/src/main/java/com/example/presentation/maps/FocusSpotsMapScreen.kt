package com.example.presentation.maps

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Place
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.presentation.LifePathViewModel
import com.example.ui.components.EmptyStateView
import com.example.ui.components.LifePathCard
import com.example.ui.components.SectionHeader
import com.google.android.gms.location.LocationServices
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.rememberCameraPositionState

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("MissingPermission")
@Composable
fun FocusSpotsMapScreen(
    viewModel: LifePathViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val spots by viewModel.focusSpots.collectAsStateWithLifecycle()

    val isMapsKeyConfigured = remember {
        val key = BuildConfig.MAPS_API_KEY
        key.isNotBlank() && key != "YOUR_GOOGLE_MAPS_API_KEY"
    }

    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        )
    }

    var currentLatLng by remember { mutableStateOf(LatLng(37.7749, -122.4194)) }
    var pendingPinLatLng by remember { mutableStateOf<LatLng?>(null) }

    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(currentLatLng, 13f)
    }

    fun fetchLastKnownLocation() {
        if (!hasLocationPermission) return
        val client = LocationServices.getFusedLocationProviderClient(context)
        client.lastLocation.addOnSuccessListener { loc ->
            if (loc != null) {
                val target = LatLng(loc.latitude, loc.longitude)
                currentLatLng = target
                cameraPositionState.position = CameraPosition.fromLatLngZoom(target, 14f)
            }
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasLocationPermission = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (hasLocationPermission) {
            fetchLastKnownLocation()
        }
    }

    LaunchedEffect(hasLocationPermission) {
        if (hasLocationPermission) {
            fetchLastKnownLocation()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Focus & Growth Spots") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("maps_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            if (hasLocationPermission) fetchLastKnownLocation()
                            else locationPermissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        },
                        modifier = Modifier.testTag("maps_my_location_button")
                    ) {
                        Icon(Icons.Rounded.MyLocation, contentDescription = "Center on my location")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { pendingPinLatLng = currentLatLng },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("maps_add_spot_fab")
            ) {
                Icon(Icons.Rounded.AddLocationAlt, contentDescription = "Pin New Focus Spot")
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
            // Interactive Google Map or Graceful Key Setup Card
            item {
                if (isMapsKeyConfigured) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(290.dp)
                            .clip(MaterialTheme.shapes.large)
                            .testTag("google_map_container")
                    ) {
                        GoogleMap(
                            modifier = Modifier.fillMaxSize(),
                            cameraPositionState = cameraPositionState,
                            properties = MapProperties(isMyLocationEnabled = hasLocationPermission),
                            uiSettings = MapUiSettings(
                                myLocationButtonEnabled = hasLocationPermission,
                                zoomControlsEnabled = true
                            ),
                            onMapClick = { tappedLatLng ->
                                pendingPinLatLng = tappedLatLng
                            }
                        ) {
                            spots.forEach { spot ->
                                Marker(
                                    state = MarkerState(position = LatLng(spot.latitude, spot.longitude)),
                                    title = spot.name,
                                    snippet = "${spot.category}${if (spot.notes.isNotBlank()) " • ${spot.notes}" else ""}"
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Tip: Tap anywhere on the map to pin a quiet library, coworking café, or workout spot.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LifePathCard(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)) {
                        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Focus Spots Ready (Optional Map Tiles)", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "Pin your favorite libraries, cafés, and parks below and launch turn-by-turn directions in Google Maps right now. In-app map tiles activate automatically if MAPS_API_KEY is added later.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            if (!hasLocationPermission) {
                item {
                    OutlinedButton(
                        onClick = {
                            locationPermissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("maps_enable_location_button")
                    ) {
                        Icon(Icons.Rounded.MyLocation, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Enable Location for Nearby Pinning")
                    }
                }
            }

            item {
                SectionHeader(title = "Saved Focus & Wellness Spots (${spots.size})")
            }

            if (spots.isEmpty()) {
                item {
                    EmptyStateView(
                        icon = Icons.Rounded.Place,
                        title = "No pinned spots yet",
                        subtitle = "Save your favorite study libraries, deep-work cafés, parks, or gyms so you always have an environment built for focus.",
                        action = {
                            Button(onClick = { pendingPinLatLng = currentLatLng }) {
                                Text("Pin Current Location")
                            }
                        }
                    )
                }
            } else {
                items(spots, key = { it.id }) { spot ->
                    LifePathCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(spot.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "${spot.category} • ${"%.4f".format(spot.latitude)}, ${"%.4f".format(spot.longitude)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (spot.notes.isNotBlank()) {
                                    Text(spot.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Row {
                                IconButton(
                                    onClick = {
                                        val geoUri = Uri.parse(
                                            "geo:${spot.latitude},${spot.longitude}?q=${spot.latitude},${spot.longitude}(${Uri.encode(spot.name)})"
                                        )
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, geoUri))
                                        }
                                    }
                                ) {
                                    Icon(Icons.Rounded.Directions, contentDescription = "Open in Google Maps", tint = MaterialTheme.colorScheme.primary)
                                }
                                IconButton(onClick = { viewModel.removeFocusSpot(spot.id) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Remove spot", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(72.dp)) }
        }
    }

    val pinLatLng = pendingPinLatLng
    if (pinLatLng != null) {
        var name by remember { mutableStateOf("") }
        var category by remember { mutableStateOf("Study Spot") }
        var notes by remember { mutableStateOf("") }
        val categories = listOf("Study Spot", "Library", "Deep Work Café", "Gym & Wellness", "Quiet Park")

        AlertDialog(
            onDismissRequest = { pendingPinLatLng = null },
            title = { Text("Pin Focus Spot") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Place Name") },
                        placeholder = { Text("e.g., Central Public Library") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        categories.forEach { cat ->
                            FilterChip(
                                selected = category == cat,
                                onClick = { category = cat },
                                label = { Text(cat) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Why this spot works well (optional)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.addFocusSpot(
                            name = name.ifBlank { category },
                            category = category,
                            latitude = pinLatLng.latitude,
                            longitude = pinLatLng.longitude,
                            notes = notes
                        )
                        pendingPinLatLng = null
                    }
                ) { Text("Pin Spot") }
            },
            dismissButton = {
                TextButton(onClick = { pendingPinLatLng = null }) { Text("Cancel") }
            }
        )
    }
}
