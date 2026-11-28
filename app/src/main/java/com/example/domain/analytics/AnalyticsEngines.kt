package com.example.domain.analytics

import com.example.domain.model.ActivityLog
import com.example.domain.model.DailyTask
import com.example.domain.model.DayActivityPoint
import com.example.domain.model.FocusRecord
import com.example.domain.model.FocusRecordType
import com.example.domain.model.Goal
import com.example.domain.model.GoalPrediction
import com.example.domain.model.Milestone
import com.example.domain.model.TaskStatus
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

data class PeriodMetrics(
    val periodDays: Int,
    val totalPlanned: Int,
    val completedCount: Int,
    val pendingCount: Int,
    val skippedCount: Int,
    val completionRate: Int,
    val totalFocusMinutes: Int,
    val totalDistractionMinutes: Int,
    val activeDaysCount: Int,
    val dailyPoints: List<DayActivityPoint>
)

object PerformanceAnalyticsEngine {

    fun computePeriodMetrics(
        tasks: List<DailyTask>,
        activityLogs: List<ActivityLog>,
        focusRecords: List<FocusRecord>,
        periodDays: Int,
        todayEpochDay: Long = LocalDate.now().toEpochDay()
    ): PeriodMetrics {
        val startDay = todayEpochDay - (periodDays - 1)
        val windowTasks = tasks.filter { it.scheduledDateEpochDay in startDay..todayEpochDay }
        val completed = windowTasks.count { it.status == TaskStatus.COMPLETED }
        val skipped = windowTasks.count { it.status == TaskStatus.SKIPPED }
        val pending = windowTasks.count { it.status == TaskStatus.PENDING }
        val total = windowTasks.size
        val rate = if (total > 0) ((completed.toDouble() / total) * 100.0).roundToInt() else 0

        val windowFocus = focusRecords.filter { it.dateEpochDay in startDay..todayEpochDay }
        val focusMins = windowFocus
            .filter { it.recordType == FocusRecordType.FOCUS_SESSION }
            .sumOf { it.durationMinutes }
        val distractionMins = windowFocus
            .filter { it.recordType == FocusRecordType.DISTRACTION }
            .sumOf { it.durationMinutes }

        val activeDays = (windowTasks.filter { it.status == TaskStatus.COMPLETED }.map { it.scheduledDateEpochDay } +
            activityLogs.filter { it.dateEpochDay in startDay..todayEpochDay }.map { it.dateEpochDay }).toSet().size

        val chartDays = minOf(periodDays, 7)
        val chartStart = todayEpochDay - (chartDays - 1)
        val points = (chartStart..todayEpochDay).map { day ->
            val dayTasks = tasks.filter { it.scheduledDateEpochDay == day }
            val date = LocalDate.ofEpochDay(day)
            DayActivityPoint(
                epochDay = day,
                dayLabel = date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()).take(3),
                completed = dayTasks.count { it.status == TaskStatus.COMPLETED },
                total = dayTasks.size
            )
        }

        return PeriodMetrics(
            periodDays = periodDays,
            totalPlanned = total,
            completedCount = completed,
            pendingCount = pending,
            skippedCount = skipped,
            completionRate = rate,
            totalFocusMinutes = focusMins,
            totalDistractionMinutes = distractionMins,
            activeDaysCount = activeDays,
            dailyPoints = points
        )
    }

    fun calculateGoalCompletion(milestones: List<Milestone>, tasks: List<DailyTask>): Int {
        val totalUnits = milestones.size * 2 + tasks.size
        if (totalUnits == 0) return 0
        val completedUnits = milestones.count { it.completed } * 2 + tasks.count { it.status == TaskStatus.COMPLETED }
        return ((completedUnits.toDouble() / totalUnits) * 100.0).roundToInt().coerceIn(0, 100)
    }

    fun detectMissedPatternCount(tasks: List<DailyTask>, todayEpochDay: Long = LocalDate.now().toEpochDay()): Int {
        val last7Start = todayEpochDay - 6
        return tasks.count {
            it.scheduledDateEpochDay in last7Start..todayEpochDay &&
                (it.status == TaskStatus.SKIPPED || (it.status == TaskStatus.PENDING && it.scheduledDateEpochDay < todayEpochDay))
        }
    }
}

object GoalPredictionEngine {

    private val dateFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault())

    /**
     * Transparent statistical linear-velocity estimator based purely on saved historical records.
     * Never fabricates predictions when records are insufficient.
     */
    fun estimateGoalProgress(
        goal: Goal,
        milestones: List<Milestone>,
        tasks: List<DailyTask>,
        todayEpochDay: Long = LocalDate.now().toEpochDay()
    ): GoalPrediction {
        val totalTasks = tasks.size
        val completedTasks = tasks.count { it.status == TaskStatus.COMPLETED }
        val remainingTasks = tasks.count { it.status != TaskStatus.COMPLETED }
        val skippedTasks = tasks.count { it.status == TaskStatus.SKIPPED }
        val currentProgress = if (milestones.isNotEmpty() || tasks.isNotEmpty()) {
            PerformanceAnalyticsEngine.calculateGoalCompletion(milestones, tasks)
        } else {
            goal.completionPercent
        }

        val totalSpanDays = max(1L, goal.targetDateEpochDay - goal.startDateEpochDay)
        val elapsedDays = (todayEpochDay - goal.startDateEpochDay).coerceIn(0L, totalSpanDays)
        val expectedProgress = ((elapsedDays.toDouble() / totalSpanDays.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)

        // Minimum evidence rule: require at least 2 tracked tasks or milestones and at least 1 completed unit
        val hasEnoughData = (totalTasks + milestones.size) >= 2 && (completedTasks > 0 || milestones.any { it.completed })

        if (!hasEnoughData) {
            return GoalPrediction(
                hasSufficientData = false,
                currentProgressPercent = currentProgress,
                expectedProgressPercent = expectedProgress,
                onTrack = true,
                estimatedCompletionDateLabel = "Insufficient data",
                remainingTasksCount = remainingTasks,
                confidenceLevel = "Insufficient Data",
                methodExplanation = "Complete at least 1 task or milestone across 2+ planned items so LifePath AI can calculate your statistical completion velocity.",
                potentialProblems = emptyList(),
                suggestedAdjustments = listOf(
                    "Use AI Goal Breakdown to add structured milestones and tasks.",
                    "Log your first completed session to unlock pace forecasting."
                )
            )
        }

        val effectiveElapsed = max(1L, todayEpochDay - goal.startDateEpochDay + 1L)
        val progressPerDay = currentProgress.toDouble() / effectiveElapsed.toDouble()
        val remainingPercent = max(0, 100 - currentProgress)
        val estimatedDaysRemaining = if (progressPerDay > 0.01) {
            ceil(remainingPercent / progressPerDay).toLong().coerceAtMost(730L)
        } else {
            max(1L, goal.targetDateEpochDay - todayEpochDay)
        }

        val estimatedEpochDay = todayEpochDay + estimatedDaysRemaining
        val estimatedDate = LocalDate.ofEpochDay(estimatedEpochDay)
        val onTrack = estimatedEpochDay <= goal.targetDateEpochDay || currentProgress >= expectedProgress

        val confidence = when {
            totalTasks >= 8 && effectiveElapsed >= 7 -> "High (8+ tracked tasks)"
            totalTasks >= 4 -> "Medium (4-7 tracked tasks)"
            else -> "Low (early data sample)"
        }

        val problems = buildList {
            if (!onTrack) add("Current pace ($currentProgress%) is trailing linear target ($expectedProgress%).")
            if (skippedTasks >= 2) add("$skippedTasks skipped tasks detected — session lengths may be too ambitious.")
            if (goal.targetDateEpochDay < todayEpochDay && currentProgress < 100) {
                add("Target deadline has passed; consider adjusting your deadline sustainably.")
            }
        }

        val adjustments = buildList {
            if (!onTrack) add("Split remaining tasks into smaller 25-minute blocks or extend deadline by ${max(3L, estimatedEpochDay - goal.targetDateEpochDay)} days.")
            if (skippedTasks >= 2) add("Run Smart Recovery to reschedule missed items without overloading tomorrow.")
            if (onTrack) add("Maintain your current cadence — you are tracking well toward ${LocalDate.ofEpochDay(goal.targetDateEpochDay).format(dateFormatter)}.")
        }

        return GoalPrediction(
            hasSufficientData = true,
            currentProgressPercent = currentProgress,
            expectedProgressPercent = expectedProgress,
            onTrack = onTrack,
            estimatedCompletionDateLabel = estimatedDate.format(dateFormatter),
            remainingTasksCount = remainingTasks,
            confidenceLevel = confidence,
            methodExplanation = "Linear pace estimate: $currentProgress% achieved across $effectiveElapsed elapsed day(s) (~${"%.1f".format(progressPerDay)}%/day). Estimates are projections, not guarantees.",
            potentialProblems = problems,
            suggestedAdjustments = adjustments
        )
    }
}
