package com.example.location

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.domain.analytics.OutdoorMetricsEngine
import com.example.domain.model.OutdoorActivityType
import com.example.domain.model.RoutePoint
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationAvailability
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TAG = "OutdoorTrackingService"

/**
 * Play-Policy-compliant foreground location service for user-initiated outdoor activities.
 * - Starts ONLY when the user explicitly starts an outdoor session.
 * - Shows a persistent, transparent notification with a direct "Stop Tracking" action.
 * - Never tracks passively or requests ACCESS_BACKGROUND_LOCATION.
 * - Filters inaccurate GPS samples and handles temporary GPS signal interruptions gracefully.
 */
class OutdoorTrackingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var fusedClient: FusedLocationProviderClient
    private var locationCallback: LocationCallback? = null
    private var timerJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        fusedClient = LocationServices.getFusedLocationProviderClient(this)
        ensureNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val typeName = intent.getStringExtra(EXTRA_ACTIVITY_TYPE)
                val customName = intent.getStringExtra(EXTRA_CUSTOM_TYPE_NAME).orEmpty()
                val type = OutdoorActivityType.fromName(typeName)
                startTrackingSession(type, customName)
            }
            ACTION_PAUSE -> pauseTracking()
            ACTION_RESUME -> resumeTracking()
            ACTION_FINISH -> finishTracking(fromNotification = false)
            ACTION_STOP_FROM_NOTIFICATION -> finishTracking(fromNotification = true)
            ACTION_CANCEL -> cancelTracking()
        }
        return START_NOT_STICKY
    }

    private fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    private fun startTrackingSession(type: OutdoorActivityType, customName: String) {
        if (!hasLocationPermission()) {
            Log.w(TAG, "Cannot start outdoor tracking without location permission.")
            OutdoorTrackingStateHolder.reset()
            stopSelf()
            return
        }
        val now = System.currentTimeMillis()
        OutdoorTrackingStateHolder.updateState {
            OutdoorTrackingSessionState(
                isActive = true,
                isPaused = false,
                activityType = type,
                customTypeName = customName.trim().take(60),
                startTimeMillis = now,
                elapsedSeconds = 0L,
                distanceMeters = 0.0,
                avgSpeedKmh = 0.0,
                avgPaceMinPerKm = 0.0,
                routePoints = emptyList(),
                lastAccuracyMeters = null,
                signalStatus = "Acquiring GPS signal..."
            )
        }

        val notification = buildTrackingNotification(OutdoorTrackingStateHolder.sessionState.value)
        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            0
        }
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgType)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to enter foreground location service", e)
            OutdoorTrackingStateHolder.reset()
            stopSelf()
            return
        }

        startLocationUpdates()
        startElapsedTimer()
    }

    private fun pauseTracking() {
        if (!OutdoorTrackingStateHolder.sessionState.value.isActive) return
        stopLocationUpdates()
        OutdoorTrackingStateHolder.updateState {
            it.copy(isPaused = true, signalStatus = "Tracking paused")
        }
        refreshNotification()
    }

    private fun resumeTracking() {
        if (!OutdoorTrackingStateHolder.sessionState.value.isActive) return
        if (!hasLocationPermission()) return
        OutdoorTrackingStateHolder.updateState {
            it.copy(isPaused = false, signalStatus = "Resuming GPS signal...")
        }
        startLocationUpdates()
        refreshNotification()
    }

    private fun finishTracking(fromNotification: Boolean) {
        val current = OutdoorTrackingStateHolder.sessionState.value
        stopLocationUpdates()
        timerJob?.cancel()
        timerJob = null

        if (fromNotification && current.isActive) {
            val endMillis = System.currentTimeMillis()
            OutdoorTrackingStateHolder.emitAutoSaveSnapshot(
                CompletedTrackingSnapshot(
                    activityType = current.activityType,
                    customTypeName = current.customTypeName,
                    startTimeMillis = if (current.startTimeMillis > 0L) current.startTimeMillis else endMillis,
                    endTimeMillis = endMillis,
                    durationSeconds = current.elapsedSeconds,
                    distanceMeters = current.distanceMeters,
                    avgSpeedKmh = current.avgSpeedKmh,
                    avgPaceMinPerKm = current.avgPaceMinPerKm,
                    routePoints = current.routePoints
                )
            )
        }
        OutdoorTrackingStateHolder.reset()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cancelTracking() {
        stopLocationUpdates()
        timerJob?.cancel()
        timerJob = null
        OutdoorTrackingStateHolder.reset()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        if (!hasLocationPermission()) return
        stopLocationUpdates()

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3000L)
            .setMinUpdateIntervalMillis(2000L)
            .setMinUpdateDistanceMeters(2f)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationAvailability(availability: LocationAvailability) {
                if (!availability.isLocationAvailable) {
                    OutdoorTrackingStateHolder.updateState {
                        if (it.isActive && !it.isPaused) {
                            it.copy(signalStatus = "GPS temporarily interrupted — waiting for lock")
                        } else it
                    }
                }
            }

            override fun onLocationResult(result: LocationResult) {
                val state = OutdoorTrackingStateHolder.sessionState.value
                if (!state.isActive || state.isPaused) return

                var updatedPoints = state.routePoints
                var addedAny = false
                var dropped = state.droppedSamplesCount
                var latestAccuracy = state.lastAccuracyMeters

                for (loc in result.locations) {
                    latestAccuracy = loc.accuracy
                    val candidate = RoutePoint(
                        lat = loc.latitude,
                        lng = loc.longitude,
                        timestampMillis = if (loc.time > 0L) loc.time else System.currentTimeMillis(),
                        accuracyMeters = loc.accuracy
                    )
                    if (OutdoorMetricsEngine.isValidSample(updatedPoints.lastOrNull(), candidate)) {
                        updatedPoints = updatedPoints + candidate
                        addedAny = true
                    } else if (loc.accuracy > OutdoorMetricsEngine.MAX_ACCEPTABLE_ACCURACY_METERS) {
                        dropped++
                    }
                }

                val newDistance = if (addedAny) OutdoorMetricsEngine.computeRouteDistanceMeters(updatedPoints) else state.distanceMeters
                val speed = OutdoorMetricsEngine.computeAvgSpeedKmh(newDistance, state.elapsedSeconds)
                val pace = OutdoorMetricsEngine.computeAvgPaceMinPerKm(newDistance, state.elapsedSeconds)
                val statusLabel = when {
                    latestAccuracy != null && latestAccuracy <= 12f -> "GPS locked (±${latestAccuracy.toInt()}m)"
                    latestAccuracy != null && latestAccuracy <= OutdoorMetricsEngine.MAX_ACCEPTABLE_ACCURACY_METERS ->
                        "GPS active (±${latestAccuracy.toInt()}m estimate)"
                    latestAccuracy != null -> "Low GPS accuracy (±${latestAccuracy.toInt()}m) — filtering noise"
                    else -> "Acquiring GPS signal..."
                }

                OutdoorTrackingStateHolder.updateState {
                    it.copy(
                        distanceMeters = newDistance,
                        avgSpeedKmh = speed,
                        avgPaceMinPerKm = pace,
                        routePoints = updatedPoints,
                        lastAccuracyMeters = latestAccuracy,
                        signalStatus = statusLabel,
                        droppedSamplesCount = dropped
                    )
                }
            }
        }

        locationCallback = callback
        try {
            fusedClient.requestLocationUpdates(request, callback, Looper.getMainLooper())
        } catch (e: SecurityException) {
            Log.e(TAG, "Location permission revoked while starting updates", e)
            cancelTracking()
        }
    }

    private fun stopLocationUpdates() {
        locationCallback?.let { cb ->
            runCatching { fusedClient.removeLocationUpdates(cb) }
        }
        locationCallback = null
    }

    private fun startElapsedTimer() {
        timerJob?.cancel()
        timerJob = serviceScope.launch {
            while (isActive) {
                delay(1000L)
                val cur = OutdoorTrackingStateHolder.sessionState.value
                if (!cur.isActive) break
                if (!cur.isPaused) {
                    val nextElapsed = cur.elapsedSeconds + 1L
                    val speed = OutdoorMetricsEngine.computeAvgSpeedKmh(cur.distanceMeters, nextElapsed)
                    val pace = OutdoorMetricsEngine.computeAvgPaceMinPerKm(cur.distanceMeters, nextElapsed)
                    OutdoorTrackingStateHolder.updateState {
                        it.copy(
                            elapsedSeconds = nextElapsed,
                            avgSpeedKmh = speed,
                            avgPaceMinPerKm = pace
                        )
                    }
                    if (nextElapsed % 3L == 0L) {
                        refreshNotification()
                    }
                }
            }
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Outdoor Activity Tracking",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Visible notification while LifePath AI records an active GPS outdoor session."
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun refreshNotification() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildTrackingNotification(OutdoorTrackingStateHolder.sessionState.value))
    }

    private fun buildTrackingNotification(state: OutdoorTrackingSessionState): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            100,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, OutdoorTrackingService::class.java).apply {
            action = ACTION_STOP_FROM_NOTIFICATION
        }
        val stopPending = PendingIntent.getService(
            this,
            101,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val label = if (state.activityType == OutdoorActivityType.OTHER_OUTDOOR && state.customTypeName.isNotBlank()) {
            state.customTypeName
        } else {
            state.activityType.label
        }
        val statusPrefix = if (state.isPaused) "Paused" else "Tracking"
        val body = "${OutdoorMetricsEngine.formatDistanceKm(state.distanceMeters)} • ${OutdoorMetricsEngine.formatDuration(state.elapsedSeconds)} (GPS est.)"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("LifePath AI • $statusPrefix $label")
            .setContentText(body)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop Tracking", stopPending)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .build()
    }

    override fun onDestroy() {
        stopLocationUpdates()
        timerJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "lifepath_outdoor_tracking"
        private const val NOTIFICATION_ID = 4107

        const val ACTION_START = "com.example.location.ACTION_START"
        const val ACTION_PAUSE = "com.example.location.ACTION_PAUSE"
        const val ACTION_RESUME = "com.example.location.ACTION_RESUME"
        const val ACTION_FINISH = "com.example.location.ACTION_FINISH"
        const val ACTION_STOP_FROM_NOTIFICATION = "com.example.location.ACTION_STOP_FROM_NOTIFICATION"
        const val ACTION_CANCEL = "com.example.location.ACTION_CANCEL"

        const val EXTRA_ACTIVITY_TYPE = "extra_activity_type"
        const val EXTRA_CUSTOM_TYPE_NAME = "extra_custom_type_name"

        fun start(context: Context, activityType: OutdoorActivityType, customTypeName: String = "") {
            val intent = Intent(context, OutdoorTrackingService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_ACTIVITY_TYPE, activityType.name)
                putExtra(EXTRA_CUSTOM_TYPE_NAME, customTypeName)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun sendAction(context: Context, action: String) {
            val intent = Intent(context, OutdoorTrackingService::class.java).apply {
                this.action = action
            }
            context.startService(intent)
        }
    }
}
