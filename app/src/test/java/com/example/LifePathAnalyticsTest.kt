package com.example

import com.example.domain.analytics.GoalPredictionEngine
import com.example.domain.analytics.PerformanceAnalyticsEngine
import com.example.domain.model.DailyTask
import com.example.domain.model.FocusRecord
import com.example.domain.model.FocusRecordType
import com.example.domain.model.Goal
import com.example.domain.model.GoalCategory
import com.example.domain.model.GoalStatus
import com.example.domain.model.Milestone
import com.example.domain.model.Priority
import com.example.domain.model.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LifePathAnalyticsTest {

    private val today = LocalDate.of(2026, 6, 15).toEpochDay()

    @Test
    fun computePeriodMetrics_accuratelyCountsTasksAndFocus() {
        val tasks = listOf(
            DailyTask(id = "t1", userId = "u1", title = "Study Kotlin", scheduledDateEpochDay = today, status = TaskStatus.COMPLETED),
            DailyTask(id = "t2", userId = "u1", title = "Write tests", scheduledDateEpochDay = today - 1, status = TaskStatus.COMPLETED),
            DailyTask(id = "t3", userId = "u1", title = "Read book", scheduledDateEpochDay = today - 2, status = TaskStatus.SKIPPED),
            DailyTask(id = "t4", userId = "u1", title = "Review notes", scheduledDateEpochDay = today, status = TaskStatus.PENDING),
            DailyTask(id = "t5", userId = "u1", title = "Outside window", scheduledDateEpochDay = today - 20, status = TaskStatus.COMPLETED)
        )
        val focus = listOf(
            FocusRecord(id = "f1", userId = "u1", recordType = FocusRecordType.FOCUS_SESSION, title = "Deep work", dateEpochDay = today, durationMinutes = 45),
            FocusRecord(id = "f2", userId = "u1", recordType = FocusRecordType.DISTRACTION, title = "Social media", dateEpochDay = today, durationMinutes = 15)
        )

        val metrics = PerformanceAnalyticsEngine.computePeriodMetrics(
            tasks = tasks,
            activityLogs = emptyList(),
            focusRecords = focus,
            periodDays = 7,
            todayEpochDay = today
        )

        assertEquals(4, metrics.totalPlanned)
        assertEquals(2, metrics.completedCount)
        assertEquals(1, metrics.pendingCount)
        assertEquals(1, metrics.skippedCount)
        assertEquals(50, metrics.completionRate)
        assertEquals(45, metrics.totalFocusMinutes)
        assertEquals(15, metrics.totalDistractionMinutes)
        assertEquals(7, metrics.dailyPoints.size)
    }

    @Test
    fun goalPrediction_reportsInsufficientDataWhenNoCompletedWork() {
        val goal = Goal(
            id = "g1",
            userId = "u1",
            title = "Launch Portfolio",
            description = "",
            category = GoalCategory.CAREER,
            priority = Priority.HIGH,
            status = GoalStatus.ACTIVE,
            startDateEpochDay = today - 2,
            targetDateEpochDay = today + 28
        )
        val prediction = GoalPredictionEngine.estimateGoalProgress(
            goal = goal,
            milestones = emptyList(),
            tasks = listOf(DailyTask(id = "t1", userId = "u1", goalId = "g1", title = "Setup", status = TaskStatus.PENDING)),
            todayEpochDay = today
        )

        assertFalse(prediction.hasSufficientData)
        assertEquals("Insufficient data", prediction.estimatedCompletionDateLabel)
    }

    @Test
    fun goalPrediction_calculatesOnTrackVelocityWhenSufficientDataExists() {
        val goal = Goal(
            id = "g1",
            userId = "u1",
            title = "Complete Course",
            description = "",
            category = GoalCategory.EDUCATION,
            priority = Priority.HIGH,
            status = GoalStatus.ACTIVE,
            startDateEpochDay = today - 9,
            targetDateEpochDay = today + 20
        )
        val milestones = listOf(
            Milestone("m1", "u1", "g1", "Module 1", "", 0, true, today - 2),
            Milestone("m2", "u1", "g1", "Module 2", "", 1, false, today + 15)
        )
        val tasks = listOf(
            DailyTask(id = "t1", userId = "u1", goalId = "g1", title = "Lesson 1", status = TaskStatus.COMPLETED),
            DailyTask(id = "t2", userId = "u1", goalId = "g1", title = "Lesson 2", status = TaskStatus.COMPLETED),
            DailyTask(id = "t3", userId = "u1", goalId = "g1", title = "Lesson 3", status = TaskStatus.PENDING)
        )

        val prediction = GoalPredictionEngine.estimateGoalProgress(goal, milestones, tasks, today)

        assertTrue(prediction.hasSufficientData)
        assertTrue(prediction.currentProgressPercent > 50)
        assertTrue(prediction.onTrack)
        assertEquals(1, prediction.remainingTasksCount)
    }

    @Test
    fun enumSafeParsers_handleUnknownStringsGracefully() {
        assertEquals(GoalCategory.PERSONAL_GROWTH, GoalCategory.fromName("UNKNOWN_VALUE"))
        assertEquals(Priority.MEDIUM, Priority.fromName(null))
        assertEquals(GoalStatus.ACTIVE, GoalStatus.fromName("invalid"))
        assertEquals(TaskStatus.PENDING, TaskStatus.fromName(""))
    }
}
