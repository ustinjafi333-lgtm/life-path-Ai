package com.example.location

import com.example.domain.model.OutdoorActivityType
import com.example.domain.model.RoutePoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class OutdoorTrackingSessionState(
    val isActive: Boolean = false,
    val isPaused: Boolean = false,
    val activityType: OutdoorActivityType = OutdoorActivityType.RUNNING,
    val customTypeName: String = "",
    val startTimeMillis: Long = 0L,
    val elapsedSeconds: Long = 0L,
    val distanceMeters: Double = 0.0,
    val avgSpeedKmh: Double = 0.0,
    val avgPaceMinPerKm: Double = 0.0,
    val routePoints: List<RoutePoint> = emptyList(),
    val lastAccuracyMeters: Float? = null,
    val signalStatus: String = "Ready to track",
    val droppedSamplesCount: Int = 0
)

data class CompletedTrackingSnapshot(
    val activityType: OutdoorActivityType,
    val customTypeName: String,
    val startTimeMillis: Long,
    val endTimeMillis: Long,
    val durationSeconds: Long,
    val distanceMeters: Double,
    val avgSpeedKmh: Double,
    val avgPaceMinPerKm: Double,
    val routePoints: List<RoutePoint>
)

/**
 * Process-scoped state holder bridging OutdoorTrackingService (Foreground Service)
 * and Compose UI / LifePathViewModel.
 */
object OutdoorTrackingStateHolder {

    private val _sessionState = MutableStateFlow(OutdoorTrackingSessionState())
    val sessionState: StateFlow<OutdoorTrackingSessionState> = _sessionState.asStateFlow()

    private val _pendingAutoSaveSnapshot = MutableStateFlow<CompletedTrackingSnapshot?>(null)
    val pendingAutoSaveSnapshot: StateFlow<CompletedTrackingSnapshot?> = _pendingAutoSaveSnapshot.asStateFlow()

    fun updateState(transform: (OutdoorTrackingSessionState) -> OutdoorTrackingSessionState) {
        _sessionState.update(transform)
    }

    fun emitAutoSaveSnapshot(snapshot: CompletedTrackingSnapshot) {
        _pendingAutoSaveSnapshot.value = snapshot
    }

    fun consumeAutoSaveSnapshot() {
        _pendingAutoSaveSnapshot.value = null
    }

    fun reset() {
        _sessionState.value = OutdoorTrackingSessionState()
    }
}
