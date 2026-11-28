package com.example.ui.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.DayActivityPoint
import com.example.domain.model.Goal
import com.example.ui.theme.LocalLifePathColors
import kotlin.math.max

@Composable
fun WeeklyActivityBarChart(
    points: List<DayActivityPoint>,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    val success = LocalLifePathColors.current.success

    if (points.isEmpty()) return
    val maxTotal = max(1, points.maxOf { max(it.total, it.completed) })

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(128.dp)
                .padding(horizontal = 4.dp)
        ) {
            val count = points.size
            val slotWidth = size.width / count
            val barWidth = (slotWidth * 0.48f).coerceAtMost(28.dp.toPx())
            val maxBarHeight = size.height - 8.dp.toPx()

            // Subtle baseline
            drawLine(
                color = track,
                start = Offset(0f, size.height),
                end = Offset(size.width, size.height),
                strokeWidth = 1.dp.toPx()
            )

            points.forEachIndexed { idx, pt ->
                val centerX = slotWidth * idx + slotWidth / 2f
                val left = centerX - barWidth / 2f
                val totalHeight = if (pt.total > 0) (pt.total.toFloat() / maxTotal) * maxBarHeight else 6.dp.toPx()
                val completedHeight = if (pt.completed > 0) (pt.completed.toFloat() / maxTotal) * maxBarHeight else 0f

                drawRoundRect(
                    color = track,
                    topLeft = Offset(left, size.height - totalHeight),
                    size = Size(barWidth, totalHeight),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                )
                if (completedHeight > 0f) {
                    val barColor = if (pt.total > 0 && pt.completed >= pt.total) success else primary
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(left, size.height - completedHeight),
                        size = Size(barWidth, completedHeight),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            points.forEach { pt ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = pt.dayLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${pt.completed}/${pt.total}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
fun GoalProgressChart(
    goals: List<Goal>,
    modifier: Modifier = Modifier
) {
    val ext = LocalLifePathColors.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        goals.take(6).forEach { goal ->
            val color = when {
                goal.completionPercent >= 100 -> ext.success
                goal.completionPercent >= 50 -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.tertiary
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = goal.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${goal.completionPercent}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = color
                    )
                }
                LinearProgressIndicator(
                    progress = { goal.completionPercent / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp),
                    color = color,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    strokeCap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
fun SimpleValueTrendChart(
    values: List<Pair<String, Float>>,
    barColor: Color,
    unitSuffix: String,
    modifier: Modifier = Modifier
) {
    if (values.isEmpty()) return
    val maxVal = max(1f, values.maxOf { it.second })
    val track = MaterialTheme.colorScheme.surfaceVariant

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(96.dp)
        ) {
            val slot = size.width / values.size
            val bw = (slot * 0.45f).coerceAtMost(24.dp.toPx())
            values.forEachIndexed { i, (_, v) ->
                val x = slot * i + (slot - bw) / 2f
                val h = if (v > 0f) (v / maxVal) * (size.height - 6.dp.toPx()) else 4.dp.toPx()
                drawRoundRect(
                    color = if (v > 0f) barColor else track,
                    topLeft = Offset(x, size.height - h),
                    size = Size(bw, h),
                    cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            values.forEach { (label, v) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = if (v > 0f) "${"%.1f".format(v)}$unitSuffix" else "-",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}
