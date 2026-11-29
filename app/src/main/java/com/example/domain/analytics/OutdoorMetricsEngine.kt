package com.example.domain.analytics

import com.example.domain.model.OutdoorActivityRecord
import com.example.domain.model.OutdoorRecordKind
import com.example.domain.model.RoutePoint
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class OutdoorPeriodSummary(
    val periodDays: Int,
    val totalSessions: Int,
    val gpsSessionsCount: Int,
    val extracurricularCount: Int,
    val totalDistanceMeters: Double,
    val totalDurationSeconds: Long,
    val activeDaysCount: Int,
    val dailyDistanceKm: List<Pair<String, Float>>,
    val dailyDurationMin: List<Pair<String, Float>>
)

data class SessionComparison(
    val first: OutdoorActivityRecord,
    val second: OutdoorActivityRecord,
    val distanceDeltaMeters: Double,
    val durationDeltaSeconds: Long,
    val speedDeltaKmh: Double,
    val paceDeltaMinPerKm: Double
)

/**
 * Pure Kotlin analytics & GPS route filtering engine (JVM unit-testable).
 * Filters inaccurate GPS fixes, rejects teleportation spikes & stationary drift,
 * and computes transparent GPS-estimated distance, speed, pace, and summaries.
 */
object OutdoorMetricsEngine {

    const val MAX_ACCEPTABLE_ACCURACY_METERS = 35f
    const val MIN_STEP_DISTANCE_METERS = 2.0
    const val MAX_IMPLIED_SPEED_MPS = 25.0 // 90 km/h upper bound filters GPS jumps
    const val MAX_SERIALIZED_ROUTE_CHARS = 55_000
    private const val EARTH_RADIUS_METERS = 6_371_000.0

    fun haversineMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)
        val a = sin(dLat / 2.0).pow(2) + cos(rLat1) * cos(rLat2) * sin(dLng / 2.0).pow(2)
        val c = 2.0 * asin(sqrt(a.coerceIn(0.0, 1.0)))
        return EARTH_RADIUS_METERS * c
    }

    /**
     * Validates a candidate GPS sample against accuracy threshold, stationary drift,
     * and physically implausible speed spikes (e.g., tunnel exit / multipath jumps).
     */
    fun isValidSample(previous: RoutePoint?, candidate: RoutePoint): Boolean {
        if (candidate.lat !in -90.0..90.0 || candidate.lng !in -180.0..180.0) return false
        if (candidate.accuracyMeters <= 0f || candidate.accuracyMeters > MAX_ACCEPTABLE_ACCURACY_METERS) return false
        if (previous == null) return true

        val distance = haversineMeters(previous.lat, previous.lng, candidate.lat, candidate.lng)
        if (distance < MIN_STEP_DISTANCE_METERS) return false

        val dtSeconds = ((candidate.timestampMillis - previous.timestampMillis) / 1000.0).coerceAtLeast(0.5)
        val impliedSpeedMps = distance / dtSeconds
        if (impliedSpeedMps > MAX_IMPLIED_SPEED_MPS) return false
        return true
    }

    fun filterValidRoutePoints(rawPoints: List<RoutePoint>): List<RoutePoint> {
        val filtered = mutableListOf<RoutePoint>()
        for (pt in rawPoints) {
            val prev = filtered.lastOrNull()
            if (isValidSample(prev, pt)) {
                filtered.add(pt)
            }
        }
        return filtered
    }

    fun computeRouteDistanceMeters(points: List<RoutePoint>): Double {
        if (points.size < 2) return 0.0
        var total = 0.0
        for (i in 1 until points.size) {
            total += haversineMeters(points[i - 1].lat, points[i - 1].lng, points[i].lat, points[i].lng)
        }
        return total
    }

    fun computeAvgSpeedKmh(distanceMeters: Double, durationSeconds: Long): Double {
        if (distanceMeters <= 0.0 || durationSeconds <= 0L) return 0.0
        val hours = durationSeconds / 3600.0
        return (distanceMeters / 1000.0) / hours
    }

    /**
     * Average pace in minutes per kilometer (returns 0.0 when distance is negligible).
     */
    fun computeAvgPaceMinPerKm(distanceMeters: Double, durationSeconds: Long): Double {
        if (distanceMeters < 20.0 || durationSeconds <= 0L) return 0.0
        val km = distanceMeters / 1000.0
        val minutes = durationSeconds / 60.0
        return minutes / km
    }

    fun downsampleRoutePoints(points: List<RoutePoint>, maxPoints: Int = 400): List<RoutePoint> {
        if (points.size <= maxPoints || maxPoints < 2) return points
        val result = ArrayList<RoutePoint>(maxPoints)
        val step = (points.size - 1).toDouble() / (maxPoints - 1).toDouble()
        for (i in 0 until maxPoints) {
            val idx = (i * step).toInt().coerceIn(0, points.lastIndex)
            result.add(points[idx])
        }
        return result
    }

    fun serializeRoutePoints(points: List<RoutePoint>): String {
        if (points.isEmpty()) return "[]"
        val compact = downsampleRoutePoints(points, 400)
        val sb = StringBuilder(compact.size * 40)
        sb.append('[')
        compact.forEachIndexed { index, p ->
            if (index > 0) sb.append(',')
            val lat = Math.round(p.lat * 1_000_000.0) / 1_000_000.0
            val lng = Math.round(p.lng * 1_000_000.0) / 1_000_000.0
            val acc = Math.round(p.accuracyMeters * 10.0) / 10.0
            sb.append('[')
            sb.append(lat).append(',')
            sb.append(lng).append(',')
            sb.append(p.timestampMillis).append(',')
            sb.append(acc)
            sb.append(']')
        }
        sb.append(']')
        val encoded = sb.toString()
        if (encoded.length <= MAX_SERIALIZED_ROUTE_CHARS) return encoded
        // Further downsample if very long timestamps push above budget
        return serializeRoutePoints(downsampleRoutePoints(compact, 200))
    }

    fun deserializeRoutePoints(rawJson: String): List<RoutePoint> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty() || trimmed == "[]") return emptyList()
        return try {
            val list = mutableListOf<RoutePoint>()
            var idx = 0
            val len = trimmed.length
            while (idx < len) {
                val start = trimmed.indexOf('[', idx)
                if (start < 0) break
                // Skip outer opening bracket when immediately followed by another '['
                if (start == 0 && start + 1 < len && trimmed[start + 1] == '[') {
                    idx = start + 1
                    continue
                }
                val end = trimmed.indexOf(']', start + 1)
                if (end < 0) break
                val inner = trimmed.substring(start + 1, end)
                val parts = inner.split(',')
                if (parts.size >= 3) {
                    val lat = parts[0].trim().toDoubleOrNull()
                    val lng = parts[1].trim().toDoubleOrNull()
                    val ts = parts[2].trim().toLongOrNull() ?: 0L
                    val acc = parts.getOrNull(3)?.trim()?.toFloatOrNull() ?: 10f
                    if (lat != null && lng != null && lat.isFinite() && lng.isFinite()) {
                        list.add(RoutePoint(lat, lng, ts, acc))
                    }
                }
                idx = end + 1
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun computePeriodSummary(
        records: List<OutdoorActivityRecord>,
        days: Int,
        todayEpochDay: Long = LocalDate.now().toEpochDay()
    ): OutdoorPeriodSummary {
        val startEpoch = todayEpochDay - (days - 1).coerceAtLeast(0)
        val inWindow = records.filter { it.dateEpochDay in startEpoch..todayEpochDay }
        val gpsCount = inWindow.count { it.recordKind == OutdoorRecordKind.GPS_OUTDOOR }
        val extraCount = inWindow.count { it.recordKind == OutdoorRecordKind.EXTRACURRICULAR }
        val totalDist = inWindow.sumOf { it.distanceMeters }
        val totalDur = inWindow.sumOf { it.durationSeconds }
        val activeDays = inWindow.map { it.dateEpochDay }.distinct().size

        val chartWindow = days.coerceAtMost(7)
        val chartStart = todayEpochDay - (chartWindow - 1)
        val dailyDist = mutableListOf<Pair<String, Float>>()
        val dailyDur = mutableListOf<Pair<String, Float>>()
        for (d in chartStart..todayEpochDay) {
            val dayRecs = inWindow.filter { it.dateEpochDay == d }
            val label = LocalDate.ofEpochDay(d).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()).take(3)
            dailyDist.add(label to (dayRecs.sumOf { it.distanceMeters } / 1000.0).toFloat())
            dailyDur.add(label to (dayRecs.sumOf { it.durationSeconds } / 60.0).toFloat())
        }

        return OutdoorPeriodSummary(
            periodDays = days,
            totalSessions = inWindow.size,
            gpsSessionsCount = gpsCount,
            extracurricularCount = extraCount,
            totalDistanceMeters = totalDist,
            totalDurationSeconds = totalDur,
            activeDaysCount = activeDays,
            dailyDistanceKm = dailyDist,
            dailyDurationMin = dailyDur
        )
    }

    fun compareSessions(first: OutdoorActivityRecord, second: OutdoorActivityRecord): SessionComparison {
        return SessionComparison(
            first = first,
            second = second,
            distanceDeltaMeters = second.distanceMeters - first.distanceMeters,
            durationDeltaSeconds = second.durationSeconds - first.durationSeconds,
            speedDeltaKmh = second.avgSpeedKmh - first.avgSpeedKmh,
            paceDeltaMinPerKm = second.avgPaceMinPerKm - first.avgPaceMinPerKm
        )
    }

    fun formatDuration(totalSeconds: Long): String {
        val safe = totalSeconds.coerceAtLeast(0L)
        val hours = safe / 3600L
        val mins = (safe % 3600L) / 60L
        val secs = safe % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    fun formatDistanceKm(meters: Double): String {
        val km = (meters.coerceAtLeast(0.0)) / 1000.0
        return String.format(Locale.US, "%.2f km", km)
    }

    fun formatSpeed(kmh: Double): String {
        return String.format(Locale.US, "%.1f km/h", kmh.coerceAtLeast(0.0))
    }

    fun formatPace(minPerKm: Double): String {
        if (minPerKm <= 0.0 || minPerKm > 60.0) return "--:-- /km"
        val wholeMins = minPerKm.toInt()
        val secs = ((minPerKm - wholeMins) * 60.0).toInt().coerceIn(0, 59)
        return String.format(Locale.US, "%d:%02d /km", wholeMins, secs)
    }
}
