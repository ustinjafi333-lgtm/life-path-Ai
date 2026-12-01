package com.example.domain.model

import java.time.LocalDate

enum class GoalCategory(val label: String) {
    EDUCATION("Education & Learning"),
    CAREER("Career Development"),
    BUSINESS("Business Development"),
    FINANCE("Financial Literacy"),
    FITNESS("Fitness & Wellness"),
    SKILLS("Skill Development"),
    PRODUCTIVITY("Productivity"),
    TIME_MANAGEMENT("Time Management"),
    HABITS("Positive Habits"),
    PERSONAL_GROWTH("Personal Growth"),
    LIFESTYLE("Lifestyle"),
    LONG_TERM("Long-Term Goals");

    companion object {
        fun fromName(raw: String?): GoalCategory =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) || it.label.equals(raw, ignoreCase = true) }
                ?: PERSONAL_GROWTH
    }
}

enum class Priority(val label: String) {
    LOW("Low"),
    MEDIUM("Medium"),
    HIGH("High"),
    CRITICAL("Critical");

    companion object {
        fun fromName(raw: String?): Priority =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: MEDIUM
    }
}

enum class GoalStatus(val label: String) {
    ACTIVE("Active"),
    PAUSED("Paused"),
    COMPLETED("Completed");

    companion object {
        fun fromName(raw: String?): GoalStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: ACTIVE
    }
}

enum class GoalFilter(val label: String) {
    ALL("All"),
    ACTIVE("Active"),
    COMPLETED("Completed"),
    PAUSED("Paused"),
    OVERDUE("Overdue")
}

enum class TaskStatus(val label: String) {
    PENDING("Pending"),
    COMPLETED("Completed"),
    SKIPPED("Skipped");

    companion object {
        fun fromName(raw: String?): TaskStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PENDING
    }
}

enum class ActivityStatus(val label: String) {
    COMPLETED("Completed"),
    SKIPPED("Skipped"),
    PARTIAL("Partial");

    companion object {
        fun fromName(raw: String?): ActivityStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: COMPLETED
    }
}

enum class WellnessLogType(val label: String, val defaultUnit: String) {
    WORKOUT("Workout", "min"),
    MEAL("Meal & Nutrition", "meal"),
    WATER("Water Intake", "glasses"),
    SLEEP("Sleep", "hours"),
    LIFESTYLE("Lifestyle", "min");

    companion object {
        fun fromName(raw: String?): WellnessLogType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: WORKOUT
    }
}

enum class FocusRecordType(val label: String) {
    FOCUS_SESSION("Focus Session"),
    DISTRACTION("Distraction");

    companion object {
        fun fromName(raw: String?): FocusRecordType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: FOCUS_SESSION
    }
}

enum class CoachSender {
    USER,
    COACH;

    companion object {
        fun fromName(raw: String?): CoachSender =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: USER
    }
}

enum class PreferredTimeOfDay(val label: String) {
    MORNING("Morning"),
    AFTERNOON("Afternoon"),
    EVENING("Evening"),
    FLEXIBLE("Flexible");

    companion object {
        fun fromName(raw: String?): PreferredTimeOfDay =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: MORNING
    }
}

enum class AiTone(val label: String) {
    ENCOURAGING("Encouraging"),
    DIRECT("Direct & Actionable"),
    ANALYTICAL("Analytical");

    companion object {
        fun fromName(raw: String?): AiTone =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: ENCOURAGING
    }
}

enum class ThemePreference(val label: String) {
    SYSTEM("System Default"),
    LIGHT("Light"),
    DARK("Dark")
}

enum class SyncState {
    PENDING,
    SYNCED,
    FAILED;

    companion object {
        fun fromName(raw: String?): SyncState =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PENDING
    }
}

enum class IntegrationState(val label: String) {
    NOT_CONFIGURED("Not Configured"),
    CONFIGURED("Configured"),
    ACTIVE("Active")
}

sealed interface UiState<out T> {
    data object Idle : UiState<Nothing>
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

data class UserProfile(
    val userId: String,
    val displayName: String,
    val email: String,
    val onboardingCompleted: Boolean = false,
    val availableDailyHours: Double = 2.0,
    val preferredTimeOfDay: PreferredTimeOfDay = PreferredTimeOfDay.MORNING,
    val ambition: String = "",
    val mainGoalsSummary: String = "",
    val currentSkills: String = "",
    val challenges: String = "",
    val focusAreas: List<String> = emptyList(),
    val aiTone: AiTone = AiTone.ENCOURAGING,
    val dailyRemindersEnabled: Boolean = true,
    val weeklyReviewEnabled: Boolean = true,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val syncState: SyncState = SyncState.PENDING
)

data class Goal(
    val id: String,
    val userId: String,
    val title: String,
    val description: String,
    val category: GoalCategory,
    val priority: Priority,
    val status: GoalStatus,
    val startDateEpochDay: Long = LocalDate.now().toEpochDay(),
    val targetDateEpochDay: Long = LocalDate.now().plusDays(30).toEpochDay(),
    val completionPercent: Int = 0,
    val aiSummary: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val syncState: SyncState = SyncState.PENDING
) {
    fun isOverdue(todayEpochDay: Long = LocalDate.now().toEpochDay()): Boolean =
        status == GoalStatus.ACTIVE && targetDateEpochDay < todayEpochDay
}

data class Milestone(
    val id: String,
    val userId: String,
    val goalId: String,
    val title: String,
    val description: String,
    val orderIndex: Int,
    val completed: Boolean,
    val targetDateEpochDay: Long,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val syncState: SyncState = SyncState.PENDING
)

data class DailyTask(
    val id: String,
    val userId: String,
    val goalId: String? = null,
    val milestoneId: String? = null,
    val title: String,
    val description: String = "",
    val category: GoalCategory = GoalCategory.PRODUCTIVITY,
    val scheduledDateEpochDay: Long = LocalDate.now().toEpochDay(),
    val scheduledTimeLabel: String = "09:00 AM",
    val plannedMinutes: Int = 30,
    val actualMinutes: Int = 0,
    val priority: Priority = Priority.MEDIUM,
    val status: TaskStatus = TaskStatus.PENDING,
    val notes: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val syncState: SyncState = SyncState.PENDING
)

data class ActivityLog(
    val id: String,
    val userId: String,
    val goalId: String? = null,
    val taskId: String? = null,
    val title: String,
    val category: GoalCategory,
    val dateEpochDay: Long = LocalDate.now().toEpochDay(),
    val plannedMinutes: Int,
    val actualMinutes: Int,
    val status: ActivityStatus,
    val notes: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val syncState: SyncState = SyncState.PENDING
)

data class WellnessLog(
    val id: String,
    val userId: String,
    val logType: WellnessLogType,
    val title: String,
    val dateEpochDay: Long = LocalDate.now().toEpochDay(),
    val valueAmount: Double,
    val unit: String,
    val notes: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val syncState: SyncState = SyncState.PENDING
)

data class FocusRecord(
    val id: String,
    val userId: String,
    val goalId: String? = null,
    val recordType: FocusRecordType,
    val title: String,
    val dateEpochDay: Long = LocalDate.now().toEpochDay(),
    val durationMinutes: Int,
    val notes: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val syncState: SyncState = SyncState.PENDING
)

data class AiReport(
    val id: String,
    val userId: String,
    val periodDays: Int,
    val title: String,
    val summary: String,
    val completionRate: Int,
    val completedCount: Int,
    val pendingCount: Int,
    val skippedCount: Int,
    val totalFocusMinutes: Int,
    val strengths: List<String>,
    val improvements: List<String>,
    val obstacles: List<String>,
    val recommendations: List<String>,
    val nextPeriodPlan: String,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val syncState: SyncState = SyncState.PENDING
)

data class CoachMessage(
    val id: String,
    val userId: String,
    val conversationId: String = "default",
    val sender: CoachSender,
    val content: String,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val syncState: SyncState = SyncState.PENDING
)

// AI Structured Draft & Analysis Models

data class DraftTask(
    val id: String,
    val title: String,
    val description: String,
    val plannedMinutes: Int,
    val priority: Priority,
    val dayOffset: Int = 0,
    val scheduledTimeLabel: String = "09:00 AM",
    val included: Boolean = true
)

data class DraftMilestone(
    val id: String,
    val title: String,
    val description: String,
    val targetWeek: Int,
    val included: Boolean = true,
    val tasks: List<DraftTask> = emptyList()
)

data class GoalBreakdownDraft(
    val goalId: String?,
    val goalTitle: String,
    val goalDescription: String,
    val category: GoalCategory,
    val priority: Priority,
    val targetDateEpochDay: Long,
    val suggestedTimeline: String,
    val weeklyPlanSummary: List<String>,
    val milestones: List<DraftMilestone>
)

data class DailyPlanDraft(
    val dateEpochDay: Long,
    val summary: String,
    val tasks: List<DraftTask>
)

data class PerformanceAnalysisResult(
    val periodDays: Int,
    val hasSufficientData: Boolean,
    val measuredCompletionRate: Int,
    val measuredCompleted: Int,
    val measuredPending: Int,
    val measuredSkipped: Int,
    val measuredFocusMinutes: Int,
    val strengths: List<String>,
    val improvementAreas: List<String>,
    val productivityPatterns: List<String>,
    val recommendations: List<String>
)

data class GoalPrediction(
    val hasSufficientData: Boolean,
    val currentProgressPercent: Int,
    val expectedProgressPercent: Int,
    val onTrack: Boolean,
    val estimatedCompletionDateLabel: String,
    val remainingTasksCount: Int,
    val confidenceLevel: String,
    val methodExplanation: String,
    val potentialProblems: List<String>,
    val suggestedAdjustments: List<String>
)

data class RecoveryPlan(
    val goalId: String?,
    val goalTitle: String,
    val missedCount: Int,
    val explanation: String,
    val adjustedTasks: List<DraftTask>
)

data class DayActivityPoint(
    val epochDay: Long,
    val dayLabel: String,
    val completed: Int,
    val total: Int
)

data class AppUsageStatItem(
    val packageName: String,
    val appLabel: String,
    val minutesToday: Int
)

data class IntegrationStatusItem(
    val name: String,
    val description: String,
    val status: IntegrationState
)

enum class CoachModelMode(
    val label: String,
    val modelName: String,
    val zaiModelName: String = "glm-4.5"
) {
    BALANCED("Balanced", "gemini-3.5-flash-lite", "glm-4.5"),
    FAST("Fast", "gemini-3.5-flash-lite", "glm-4.5-air"),
    DEEP("Deep Coach", "gemini-3.6-flash", "glm-4.5")
}

enum class AiBackendProvider(val wireValue: String, val label: String) {
    AUTO("auto", "Auto (Server Default)"),
    ZAI("zai", "Z.AI GLM-4.5"),
    GEMINI("gemini", "Google Gemini");

    companion object {
        fun fromWireValue(raw: String?): AiBackendProvider =
            entries.firstOrNull {
                it.wireValue.equals(raw?.trim(), ignoreCase = true) ||
                    it.name.equals(raw?.trim(), ignoreCase = true)
            } ?: AUTO
    }
}

enum class DirectAiProvider(val wireValue: String, val label: String) {
    GEMINI("gemini", "Google Gemini"),
    OPENAI_COMPATIBLE("openai_compatible", "Z.AI / OpenAI-Compatible");

    companion object {
        fun fromWireValue(raw: String?): DirectAiProvider =
            entries.firstOrNull {
                it.wireValue.equals(raw?.trim(), ignoreCase = true) ||
                    it.name.equals(raw?.trim(), ignoreCase = true)
            } ?: GEMINI
    }
}

interface LiveVoiceSession : AutoCloseable {
    fun startAudioConversation()
    fun stopAudioConversation()
    override fun close()
}

data class GroundedSource(
    val title: String,
    val uri: String
)

data class CoachChatChunk(
    val text: String,
    val sources: List<GroundedSource> = emptyList(),
    val searchQueries: List<String> = emptyList()
)

sealed interface LiveVoiceState {
    data object Idle : LiveVoiceState
    data object Connecting : LiveVoiceState
    data object Active : LiveVoiceState
    data class Error(val message: String) : LiveVoiceState
}

data class FocusSpot(
    val id: String,
    val name: String,
    val category: String,
    val latitude: Double,
    val longitude: Double,
    val notes: String = ""
)

// --- OUTDOOR ACTIVITY & EXTRACURRICULAR MODELS ---

enum class OutdoorRecordKind(val label: String) {
    GPS_OUTDOOR("GPS Tracked"),
    EXTRACURRICULAR("Extracurricular");

    companion object {
        fun fromName(raw: String?): OutdoorRecordKind =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: GPS_OUTDOOR
    }
}

enum class OutdoorActivityType(val label: String, val supportsPace: Boolean) {
    RUNNING("Running", true),
    WALKING("Walking", true),
    CYCLING("Cycling", false),
    HIKING("Hiking", true),
    OTHER_OUTDOOR("Other Outdoor", false);

    companion object {
        fun fromName(raw: String?): OutdoorActivityType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) || it.label.equals(raw, ignoreCase = true) }
                ?: OTHER_OUTDOOR
    }
}

enum class ExtracurricularCategory(val label: String) {
    SPORTS_PRACTICE("Sports Practice"),
    COMPETITION("Competition"),
    OUTDOOR_EVENT("Outdoor Event"),
    EDUCATIONAL("Educational Activity"),
    VOLUNTEERING("Volunteering"),
    WORKSHOP("Workshop"),
    PERSONAL_DEVELOPMENT("Personal Development");

    companion object {
        fun fromName(raw: String?): ExtracurricularCategory? =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) || it.label.equals(raw, ignoreCase = true) }
    }
}

enum class AttendanceStatus(val label: String) {
    ATTENDED("Attended"),
    PARTIAL("Partial"),
    MISSED("Missed"),
    SCHEDULED("Scheduled");

    companion object {
        fun fromName(raw: String?): AttendanceStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: ATTENDED
    }
}

enum class OutdoorCompletionStatus(val label: String) {
    COMPLETED("Completed"),
    PAUSED("Paused"),
    CANCELLED("Cancelled");

    companion object {
        fun fromName(raw: String?): OutdoorCompletionStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: COMPLETED
    }
}

data class RoutePoint(
    val lat: Double,
    val lng: Double,
    val timestampMillis: Long,
    val accuracyMeters: Float = 10f
)

data class OutdoorActivityRecord(
    val id: String,
    val userId: String,
    val recordKind: OutdoorRecordKind = OutdoorRecordKind.GPS_OUTDOOR,
    val activityType: OutdoorActivityType = OutdoorActivityType.RUNNING,
    val customTypeName: String = "",
    val title: String = "",
    val extracurricularCategory: ExtracurricularCategory? = null,
    val startTimeMillis: Long = System.currentTimeMillis(),
    val endTimeMillis: Long = System.currentTimeMillis(),
    val dateEpochDay: Long = LocalDate.now().toEpochDay(),
    val durationSeconds: Long = 0L,
    val distanceMeters: Double = 0.0,
    val avgSpeedKmh: Double = 0.0,
    val avgPaceMinPerKm: Double = 0.0,
    val routePoints: List<RoutePoint> = emptyList(),
    val locationLabel: String = "",
    val description: String = "",
    val attendanceStatus: AttendanceStatus = AttendanceStatus.ATTENDED,
    val notes: String = "",
    val completionStatus: OutdoorCompletionStatus = OutdoorCompletionStatus.COMPLETED,
    val linkedGoalId: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val syncState: SyncState = SyncState.PENDING
) {
    fun displayTypeLabel(): String = when (recordKind) {
        OutdoorRecordKind.GPS_OUTDOOR -> {
            if (activityType == OutdoorActivityType.OTHER_OUTDOOR && customTypeName.isNotBlank()) {
                customTypeName
            } else {
                activityType.label
            }
        }
        OutdoorRecordKind.EXTRACURRICULAR -> extracurricularCategory?.label ?: "Extracurricular"
    }

    fun displayTitle(): String = title.ifBlank { displayTypeLabel() }
}

data class NearbyPlaceItem(
    val id: String,
    val name: String,
    val category: String,
    val address: String,
    val lat: Double,
    val lng: Double
)

data class OutdoorAiAnalysisResult(
    val hasSufficientData: Boolean,
    val totalSessions: Int,
    val gpsSessionsCount: Int,
    val extracurricularCount: Int,
    val totalDistanceKm: Double,
    val totalDurationMinutes: Int,
    val summary: String,
    val strengths: List<String>,
    val paceAndConsistencyTrends: List<String>,
    val participationPatterns: List<String>,
    val recommendations: List<String>
)


