package com.example

import com.example.domain.analytics.OutdoorMetricsEngine
import com.example.domain.model.OutdoorActivityRecord
import com.example.domain.model.OutdoorActivityType
import com.example.domain.model.OutdoorRecordKind
import com.example.domain.model.RoutePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class OutdoorTrackingTest {

    @Test
    fun `filters low accuracy, stationary drift, and unrealistic GPS jumps`() {
        val baseTs = 1_700_000_000_000L
        val raw = listOf(
            RoutePoint(37.7749, -122.4194, baseTs, accuracyMeters = 8f), // valid start
            RoutePoint(37.774905, -122.419405, baseTs + 3000L, accuracyMeters = 8f), // <2m drift -> reject
            RoutePoint(37.7752, -122.4194, baseTs + 6000L, accuracyMeters = 60f), // accuracy > 35m -> reject
            RoutePoint(37.8500, -122.4194, baseTs + 9000L, accuracyMeters = 10f), // ~8.3km in 9s jump -> reject
            RoutePoint(37.7751, -122.4194, baseTs + 10_000L, accuracyMeters = 10f), // ~22m in 10s -> valid
            RoutePoint(37.7754, -122.4194, baseTs + 20_000L, accuracyMeters = 12f) // ~33m in 10s -> valid
        )

        val valid = OutdoorMetricsEngine.filterValidRoutePoints(raw)
        assertEquals(3, valid.size)

        val dist = OutdoorMetricsEngine.computeRouteDistanceMeters(valid)
        assertTrue("Expected ~55m distance, got $dist", dist in 45.0..65.0)
    }

    @Test
    fun `computes accurate speed and pace from distance and duration`() {
        // 5 km in 30 minutes = 10.0 km/h, 6:00 /km
        val speed = OutdoorMetricsEngine.computeAvgSpeedKmh(5000.0, 1800L)
        val pace = OutdoorMetricsEngine.computeAvgPaceMinPerKm(5000.0, 1800L)

        assertEquals(10.0, speed, 0.01)
        assertEquals(6.0, pace, 0.01)
        assertEquals("6:00 /km", OutdoorMetricsEngine.formatPace(pace))
        assertEquals("5.00 km", OutdoorMetricsEngine.formatDistanceKm(5000.0))
        assertEquals("30:00", OutdoorMetricsEngine.formatDuration(1800L))
    }

    @Test
    fun `serializes, deserializes, and downsamples route points safely`() {
        val pts = (0 until 500).map { i ->
            RoutePoint(
                lat = 37.77 + i * 0.0001,
                lng = -122.41 - i * 0.0001,
                timestampMillis = 1_700_000_000_000L + i * 3000L,
                accuracyMeters = 7.5f
            )
        }
        val encoded = OutdoorMetricsEngine.serializeRoutePoints(pts)
        assertTrue(encoded.length <= OutdoorMetricsEngine.MAX_SERIALIZED_ROUTE_CHARS)
        val decoded = OutdoorMetricsEngine.deserializeRoutePoints(encoded)
        assertEquals(400, decoded.size)
        assertEquals(pts.first().lat, decoded.first().lat, 0.00001)
        assertEquals(pts.last().lat, decoded.last().lat, 0.00001)
    }

    @Test
    fun `computes weekly summary and compares two sessions`() {
        val today = LocalDate.of(2026, 11, 28).toEpochDay()
        val s1 = OutdoorActivityRecord(
            id = "o1",
            userId = "u1",
            recordKind = OutdoorRecordKind.GPS_OUTDOOR,
            activityType = OutdoorActivityType.RUNNING,
            title = "Morning Run",
            dateEpochDay = today - 2,
            durationSeconds = 1200L,
            distanceMeters = 3000.0,
            avgSpeedKmh = 9.0,
            avgPaceMinPerKm = 6.67
        )
        val s2 = OutdoorActivityRecord(
            id = "o2",
            userId = "u1",
            recordKind = OutdoorRecordKind.GPS_OUTDOOR,
            activityType = OutdoorActivityType.RUNNING,
            title = "Tempo Run",
            dateEpochDay = today,
            durationSeconds = 1500L,
            distanceMeters = 4500.0,
            avgSpeedKmh = 10.8,
            avgPaceMinPerKm = 5.55
        )
        val extra = OutdoorActivityRecord(
            id = "o3",
            userId = "u1",
            recordKind = OutdoorRecordKind.EXTRACURRICULAR,
            title = "Volunteering",
            dateEpochDay = today - 1,
            durationSeconds = 3600L
        )
        val old = OutdoorActivityRecord(
            id = "o4",
            userId = "u1",
            recordKind = OutdoorRecordKind.GPS_OUTDOOR,
            dateEpochDay = today - 20,
            durationSeconds = 1000L,
            distanceMeters = 2000.0
        )

        val week = OutdoorMetricsEngine.computePeriodSummary(listOf(s1, s2, extra, old), 7, today)
        assertEquals(3, week.totalSessions)
        assertEquals(2, week.gpsSessionsCount)
        assertEquals(1, week.extracurricularCount)
        assertEquals(7500.0, week.totalDistanceMeters, 0.01)
        assertEquals(3, week.activeDaysCount)

        val month = OutdoorMetricsEngine.computePeriodSummary(listOf(s1, s2, extra, old), 30, today)
        assertEquals(4, month.totalSessions)
        assertEquals(9500.0, month.totalDistanceMeters, 0.01)

        val cmp = OutdoorMetricsEngine.compareSessions(s1, s2)
        assertEquals(1500.0, cmp.distanceDeltaMeters, 0.01)
        assertEquals(300L, cmp.durationDeltaSeconds)
        assertTrue(cmp.speedDeltaKmh > 0.0)
        assertFalse(OutdoorMetricsEngine.isValidSample(null, RoutePoint(95.0, 0.0, 1L, 5f)))
    }
}
