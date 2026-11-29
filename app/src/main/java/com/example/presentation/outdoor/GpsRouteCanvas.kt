package com.example.presentation.outdoor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.domain.analytics.OutdoorMetricsEngine
import com.example.domain.model.RoutePoint
import com.example.ui.theme.LocalLifePathColors
import kotlin.math.cos
import kotlin.math.max

/**
 * Built-in responsive GPS Route Canvas visualizer.
 * Renders real recorded GPS coordinates scaled to their geographic bounding box
 * so users can visualize live and historical routes even when MAPS_API_KEY is skipped.
 */
@Composable
fun GpsRouteCanvasCard(
    routePoints: List<RoutePoint>,
    isLiveTracking: Boolean,
    distanceMeters: Double,
    modifier: Modifier = Modifier,
    height: Dp = 240.dp,
    footerNote: String? = "Built-in GPS Route Canvas active • Optional Google Maps tiles activate automatically if MAPS_API_KEY is added later."
) {
    val ext = LocalLifePathColors.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val surfaceTop = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
    val surfaceBottom = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
    val gridColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.14f)
    val startColor = ext.success

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .clip(MaterialTheme.shapes.large)
                .background(Brush.verticalGradient(listOf(surfaceTop, surfaceBottom)))
                .testTag("gps_route_canvas")
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height

                // Topographic grid lines
                val cols = 8
                val rows = 5
                for (i in 1 until cols) {
                    val x = w * (i.toFloat() / cols)
                    drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1.dp.toPx())
                }
                for (j in 1 until rows) {
                    val y = h * (j.toFloat() / rows)
                    drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1.dp.toPx())
                }

                if (routePoints.isEmpty()) {
                    // Radar/compass reticle for ready state
                    val center = Offset(w / 2f, h / 2f)
                    val baseR = minOf(w, h) * 0.14f
                    drawCircle(
                        color = primaryColor.copy(alpha = 0.16f),
                        radius = baseR * 2.1f,
                        center = center,
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                    drawCircle(
                        color = primaryColor.copy(alpha = 0.28f),
                        radius = baseR * 1.25f,
                        center = center,
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                    drawCircle(
                        color = primaryColor.copy(alpha = 0.18f),
                        radius = baseR * 0.6f,
                        center = center
                    )
                    drawCircle(
                        color = primaryColor,
                        radius = 6.dp.toPx(),
                        center = center
                    )
                } else {
                    val padX = w * 0.14f
                    val padY = h * 0.22f
                    val usableW = max(1f, w - padX * 2f)
                    val usableH = max(1f, h - padY * 2f)

                    val avgLatRad = Math.toRadians(routePoints.map { it.lat }.average())
                    val lngScale = cos(avgLatRad).coerceAtLeast(0.2)

                    val xs = routePoints.map { it.lng * lngScale }
                    val ys = routePoints.map { it.lat }
                    val minX = xs.minOrNull() ?: 0.0
                    val maxX = xs.maxOrNull() ?: 0.0
                    val minY = ys.minOrNull() ?: 0.0
                    val maxY = ys.maxOrNull() ?: 0.0

                    val spanX = maxX - minX
                    val spanY = maxY - minY

                    val projected: List<Offset> = if (spanX < 1e-7 && spanY < 1e-7) {
                        routePoints.map { Offset(w / 2f, h / 2f) }
                    } else {
                        val scale = minOf(
                            if (spanX > 1e-7) usableW / spanX.toFloat() else Float.MAX_VALUE,
                            if (spanY > 1e-7) usableH / spanY.toFloat() else Float.MAX_VALUE
                        )
                        val contentW = (spanX * scale).toFloat()
                        val contentH = (spanY * scale).toFloat()
                        val offsetX = padX + (usableW - contentW) / 2f
                        val offsetY = padY + (usableH - contentH) / 2f

                        routePoints.mapIndexed { idx, _ ->
                            val px = offsetX + ((xs[idx] - minX) * scale).toFloat()
                            val py = offsetY + contentH - ((ys[idx] - minY) * scale).toFloat()
                            Offset(px, py)
                        }
                    }

                    if (projected.size >= 2) {
                        val routePath = Path().apply {
                            moveTo(projected.first().x, projected.first().y)
                            for (i in 1 until projected.size) {
                                lineTo(projected[i].x, projected[i].y)
                            }
                        }
                        // Outer soft glow
                        drawPath(
                            path = routePath,
                            color = primaryColor.copy(alpha = 0.26f),
                            style = Stroke(
                                width = 10.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                        // Crisp route stroke
                        drawPath(
                            path = routePath,
                            color = primaryColor,
                            style = Stroke(
                                width = 4.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                    }

                    // Start marker (green)
                    val startPt = projected.first()
                    drawCircle(Color.White, radius = 8.dp.toPx(), center = startPt)
                    drawCircle(startColor, radius = 5.5.dp.toPx(), center = startPt)

                    // Finish / Live position marker
                    if (projected.size >= 2) {
                        val endPt = projected.last()
                        val endColor = if (isLiveTracking) primaryColor else secondaryColor
                        if (isLiveTracking) {
                            drawCircle(endColor.copy(alpha = 0.25f), radius = 14.dp.toPx(), center = endPt)
                        }
                        drawCircle(Color.White, radius = 8.dp.toPx(), center = endPt)
                        drawCircle(endColor, radius = 5.5.dp.toPx(), center = endPt)
                    }
                }
            }

            // Top-left live/status pill
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (isLiveTracking) Icons.Rounded.MyLocation else Icons.Rounded.Explore,
                        contentDescription = null,
                        tint = if (isLiveTracking) ext.success else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = when {
                            isLiveTracking -> "Live GPS Route • ${routePoints.size} pts"
                            routePoints.isNotEmpty() -> "Recorded Route • ${routePoints.size} pts"
                            else -> "GPS Route Canvas Ready"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Top-right North compass badge
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
            ) {
                Text(
                    text = "N ↑",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            // Bottom overlay pill
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(12.dp)
            ) {
                if (routePoints.isEmpty()) {
                    Text(
                        text = "Tap Start below to plot your real-time GPS route here",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                } else {
                    val first = routePoints.first()
                    val last = routePoints.last()
                    Text(
                        text = "${OutdoorMetricsEngine.formatDistanceKm(distanceMeters)} est. • Start ${"%.4f".format(first.lat)}, ${"%.4f".format(first.lng)} → ${"%.4f".format(last.lat)}, ${"%.4f".format(last.lng)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        if (!footerNote.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = footerNote,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
