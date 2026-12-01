package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.domain.ai.model.AiAuthMethod
import com.example.domain.ai.model.AiCapabilities
import com.example.domain.ai.model.AiConnectionMetadata
import com.example.domain.ai.model.AiConnectionStatus
import com.example.domain.ai.model.AiExecutionMode
import com.example.domain.ai.model.AiProviderType
import com.example.domain.ai.model.AiSecretStorageLocation
import com.example.domain.model.ActivityLog
import com.example.domain.model.ActivityStatus
import com.example.domain.model.AiReport
import com.example.domain.model.AiTone
import com.example.domain.model.CoachMessage
import com.example.domain.model.CoachSender
import com.example.domain.model.DailyTask
import com.example.domain.model.FocusRecord
import com.example.domain.model.FocusRecordType
import com.example.domain.model.Goal
import com.example.domain.model.GoalCategory
import com.example.domain.model.GoalStatus
import com.example.domain.model.Milestone
import com.example.domain.model.PreferredTimeOfDay
import com.example.domain.model.Priority
import com.example.domain.model.SyncState
import com.example.domain.model.TaskStatus
import com.example.domain.analytics.OutdoorMetricsEngine
import com.example.domain.model.AttendanceStatus
import com.example.domain.model.ExtracurricularCategory
import com.example.domain.model.OutdoorActivityRecord
import com.example.domain.model.OutdoorActivityType
import com.example.domain.model.OutdoorCompletionStatus
import com.example.domain.model.OutdoorRecordKind
import com.example.domain.model.UserProfile
import com.example.domain.model.WellnessLog
import com.example.domain.model.WellnessLogType
import org.json.JSONArray

private fun List<String>.encodeJsonList(): String = JSONArray(this).toString()

private fun String.decodeJsonList(): List<String> = try {
    val arr = JSONArray(this)
    (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
} catch (_: Exception) {
    emptyList()
}

@Entity(tableName = "users")
data class UserEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val displayName: String,
    val email: String,
    val onboardingCompleted: Boolean,
    val availableDailyHours: Double,
    val preferredTimeOfDay: String,
    val ambition: String,
    val mainGoalsSummary: String,
    val currentSkills: String,
    val challenges: String,
    val focusAreasJson: String,
    val aiTone: String,
    val dailyRemindersEnabled: Boolean,
    val weeklyReviewEnabled: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    val syncState: String
) {
    fun toDomain(): UserProfile = UserProfile(
        userId = userId,
        displayName = displayName,
        email = email,
        onboardingCompleted = onboardingCompleted,
        availableDailyHours = availableDailyHours,
        preferredTimeOfDay = PreferredTimeOfDay.fromName(preferredTimeOfDay),
        ambition = ambition,
        mainGoalsSummary = mainGoalsSummary,
        currentSkills = currentSkills,
        challenges = challenges,
        focusAreas = focusAreasJson.decodeJsonList(),
        aiTone = AiTone.fromName(aiTone),
        dailyRemindersEnabled = dailyRemindersEnabled,
        weeklyReviewEnabled = weeklyReviewEnabled,
        createdAtMillis = createdAt,
        updatedAtMillis = updatedAt,
        syncState = SyncState.fromName(syncState)
    )

    companion object {
        fun fromDomain(profile: UserProfile): UserEntity = UserEntity(
            id = profile.userId,
            userId = profile.userId,
            displayName = profile.displayName,
            email = profile.email,
            onboardingCompleted = profile.onboardingCompleted,
            availableDailyHours = profile.availableDailyHours,
            preferredTimeOfDay = profile.preferredTimeOfDay.name,
            ambition = profile.ambition,
            mainGoalsSummary = profile.mainGoalsSummary,
            currentSkills = profile.currentSkills,
            challenges = profile.challenges,
            focusAreasJson = profile.focusAreas.encodeJsonList(),
            aiTone = profile.aiTone.name,
            dailyRemindersEnabled = profile.dailyRemindersEnabled,
            weeklyReviewEnabled = profile.weeklyReviewEnabled,
            createdAt = profile.createdAtMillis,
            updatedAt = profile.updatedAtMillis,
            syncState = profile.syncState.name
        )
    }
}

@Entity(tableName = "goals")
data class GoalEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val title: String,
    val description: String,
    val category: String,
    val priority: String,
    val status: String,
    val startDateEpochDay: Long,
    val targetDateEpochDay: Long,
    val completionPercent: Int,
    val aiSummary: String,
    val createdAt: Long,
    val updatedAt: Long,
    val syncState: String,
    val deleted: Boolean = false
) {
    fun toDomain(): Goal = Goal(
        id = id,
        userId = userId,
        title = title,
        description = description,
        category = GoalCategory.fromName(category),
        priority = Priority.fromName(priority),
        status = GoalStatus.fromName(status),
        startDateEpochDay = startDateEpochDay,
        targetDateEpochDay = targetDateEpochDay,
        completionPercent = completionPercent,
        aiSummary = aiSummary,
        createdAtMillis = createdAt,
        updatedAtMillis = updatedAt,
        syncState = SyncState.fromName(syncState)
    )

    companion object {
        fun fromDomain(goal: Goal, deleted: Boolean = false): GoalEntity = GoalEntity(
            id = goal.id,
            userId = goal.userId,
            title = goal.title,
            description = goal.description,
            category = goal.category.name,
            priority = goal.priority.name,
            status = goal.status.name,
            startDateEpochDay = goal.startDateEpochDay,
            targetDateEpochDay = goal.targetDateEpochDay,
            completionPercent = goal.completionPercent,
            aiSummary = goal.aiSummary,
            createdAt = goal.createdAtMillis,
            updatedAt = goal.updatedAtMillis,
            syncState = goal.syncState.name,
            deleted = deleted
        )
    }
}

@Entity(tableName = "milestones")
data class MilestoneEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val goalId: String,
    val title: String,
    val description: String,
    val orderIndex: Int,
    val completed: Boolean,
    val targetDateEpochDay: Long,
    val createdAt: Long,
    val updatedAt: Long,
    val syncState: String,
    val deleted: Boolean = false
) {
    fun toDomain(): Milestone = Milestone(
        id = id,
        userId = userId,
        goalId = goalId,
        title = title,
        description = description,
        orderIndex = orderIndex,
        completed = completed,
        targetDateEpochDay = targetDateEpochDay,
        createdAtMillis = createdAt,
        updatedAtMillis = updatedAt,
        syncState = SyncState.fromName(syncState)
    )

    companion object {
        fun fromDomain(m: Milestone, deleted: Boolean = false): MilestoneEntity = MilestoneEntity(
            id = m.id,
            userId = m.userId,
            goalId = m.goalId,
            title = m.title,
            description = m.description,
            orderIndex = m.orderIndex,
            completed = m.completed,
            targetDateEpochDay = m.targetDateEpochDay,
            createdAt = m.createdAtMillis,
            updatedAt = m.updatedAtMillis,
            syncState = m.syncState.name,
            deleted = deleted
        )
    }
}

@Entity(tableName = "tasks")
data class TaskEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val goalId: String?,
    val milestoneId: String?,
    val title: String,
    val description: String,
    val category: String,
    val scheduledDateEpochDay: Long,
    val scheduledTimeLabel: String,
    val plannedMinutes: Int,
    val actualMinutes: Int,
    val priority: String,
    val status: String,
    val notes: String,
    val createdAt: Long,
    val updatedAt: Long,
    val syncState: String,
    val deleted: Boolean = false
) {
    fun toDomain(): DailyTask = DailyTask(
        id = id,
        userId = userId,
        goalId = goalId,
        milestoneId = milestoneId,
        title = title,
        description = description,
        category = GoalCategory.fromName(category),
        scheduledDateEpochDay = scheduledDateEpochDay,
        scheduledTimeLabel = scheduledTimeLabel,
        plannedMinutes = plannedMinutes,
        actualMinutes = actualMinutes,
        priority = Priority.fromName(priority),
        status = TaskStatus.fromName(status),
        notes = notes,
        createdAtMillis = createdAt,
        updatedAtMillis = updatedAt,
        syncState = SyncState.fromName(syncState)
    )

    companion object {
        fun fromDomain(t: DailyTask, deleted: Boolean = false): TaskEntity = TaskEntity(
            id = t.id,
            userId = t.userId,
            goalId = t.goalId,
            milestoneId = t.milestoneId,
            title = t.title,
            description = t.description,
            category = t.category.name,
            scheduledDateEpochDay = t.scheduledDateEpochDay,
            scheduledTimeLabel = t.scheduledTimeLabel,
            plannedMinutes = t.plannedMinutes,
            actualMinutes = t.actualMinutes,
            priority = t.priority.name,
            status = t.status.name,
            notes = t.notes,
            createdAt = t.createdAtMillis,
            updatedAt = t.updatedAtMillis,
            syncState = t.syncState.name,
            deleted = deleted
        )
    }
}

@Entity(tableName = "activity_logs")
data class ActivityLogEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val goalId: String?,
    val taskId: String?,
    val title: String,
    val category: String,
    val dateEpochDay: Long,
    val plannedMinutes: Int,
    val actualMinutes: Int,
    val status: String,
    val notes: String,
    val createdAt: Long,
    val updatedAt: Long,
    val syncState: String,
    val deleted: Boolean = false
) {
    fun toDomain(): ActivityLog = ActivityLog(
        id = id,
        userId = userId,
        goalId = goalId,
        taskId = taskId,
        title = title,
        category = GoalCategory.fromName(category),
        dateEpochDay = dateEpochDay,
        plannedMinutes = plannedMinutes,
        actualMinutes = actualMinutes,
        status = ActivityStatus.fromName(status),
        notes = notes,
        createdAtMillis = createdAt,
        updatedAtMillis = updatedAt,
        syncState = SyncState.fromName(syncState)
    )

    companion object {
        fun fromDomain(a: ActivityLog, deleted: Boolean = false): ActivityLogEntity = ActivityLogEntity(
            id = a.id,
            userId = a.userId,
            goalId = a.goalId,
            taskId = a.taskId,
            title = a.title,
            category = a.category.name,
            dateEpochDay = a.dateEpochDay,
            plannedMinutes = a.plannedMinutes,
            actualMinutes = a.actualMinutes,
            status = a.status.name,
            notes = a.notes,
            createdAt = a.createdAtMillis,
            updatedAt = a.updatedAtMillis,
            syncState = a.syncState.name,
            deleted = deleted
        )
    }
}

@Entity(tableName = "wellness_logs")
data class WellnessLogEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val logType: String,
    val title: String,
    val dateEpochDay: Long,
    val valueAmount: Double,
    val unit: String,
    val notes: String,
    val createdAt: Long,
    val updatedAt: Long,
    val syncState: String,
    val deleted: Boolean = false
) {
    fun toDomain(): WellnessLog = WellnessLog(
        id = id,
        userId = userId,
        logType = WellnessLogType.fromName(logType),
        title = title,
        dateEpochDay = dateEpochDay,
        valueAmount = valueAmount,
        unit = unit,
        notes = notes,
        createdAtMillis = createdAt,
        updatedAtMillis = updatedAt,
        syncState = SyncState.fromName(syncState)
    )

    companion object {
        fun fromDomain(w: WellnessLog, deleted: Boolean = false): WellnessLogEntity = WellnessLogEntity(
            id = w.id,
            userId = w.userId,
            logType = w.logType.name,
            title = w.title,
            dateEpochDay = w.dateEpochDay,
            valueAmount = w.valueAmount,
            unit = w.unit,
            notes = w.notes,
            createdAt = w.createdAtMillis,
            updatedAt = w.updatedAtMillis,
            syncState = w.syncState.name,
            deleted = deleted
        )
    }
}

@Entity(tableName = "focus_records")
data class FocusRecordEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val goalId: String?,
    val recordType: String,
    val title: String,
    val dateEpochDay: Long,
    val durationMinutes: Int,
    val notes: String,
    val createdAt: Long,
    val updatedAt: Long,
    val syncState: String,
    val deleted: Boolean = false
) {
    fun toDomain(): FocusRecord = FocusRecord(
        id = id,
        userId = userId,
        goalId = goalId,
        recordType = FocusRecordType.fromName(recordType),
        title = title,
        dateEpochDay = dateEpochDay,
        durationMinutes = durationMinutes,
        notes = notes,
        createdAtMillis = createdAt,
        updatedAtMillis = updatedAt,
        syncState = SyncState.fromName(syncState)
    )

    companion object {
        fun fromDomain(f: FocusRecord, deleted: Boolean = false): FocusRecordEntity = FocusRecordEntity(
            id = f.id,
            userId = f.userId,
            goalId = f.goalId,
            recordType = f.recordType.name,
            title = f.title,
            dateEpochDay = f.dateEpochDay,
            durationMinutes = f.durationMinutes,
            notes = f.notes,
            createdAt = f.createdAtMillis,
            updatedAt = f.updatedAtMillis,
            syncState = f.syncState.name,
            deleted = deleted
        )
    }
}

@Entity(tableName = "coach_messages")
data class CoachMessageEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val conversationId: String,
    val sender: String,
    val content: String,
    val createdAt: Long,
    val updatedAt: Long,
    val syncState: String,
    val deleted: Boolean = false
) {
    fun toDomain(): CoachMessage = CoachMessage(
        id = id,
        userId = userId,
        conversationId = conversationId,
        sender = CoachSender.fromName(sender),
        content = content,
        createdAtMillis = createdAt,
        updatedAtMillis = updatedAt,
        syncState = SyncState.fromName(syncState)
    )

    companion object {
        fun fromDomain(c: CoachMessage, deleted: Boolean = false): CoachMessageEntity = CoachMessageEntity(
            id = c.id,
            userId = c.userId,
            conversationId = c.conversationId,
            sender = c.sender.name,
            content = c.content,
            createdAt = c.createdAtMillis,
            updatedAt = c.updatedAtMillis,
            syncState = c.syncState.name,
            deleted = deleted
        )
    }
}

@Entity(tableName = "reports")
data class ReportEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val periodDays: Int,
    val title: String,
    val summary: String,
    val completionRate: Int,
    val completedCount: Int,
    val pendingCount: Int,
    val skippedCount: Int,
    val totalFocusMinutes: Int,
    val strengthsJson: String,
    val improvementsJson: String,
    val obstaclesJson: String,
    val recommendationsJson: String,
    val nextPeriodPlan: String,
    val createdAt: Long,
    val updatedAt: Long,
    val syncState: String,
    val deleted: Boolean = false
) {
    fun toDomain(): AiReport = AiReport(
        id = id,
        userId = userId,
        periodDays = periodDays,
        title = title,
        summary = summary,
        completionRate = completionRate,
        completedCount = completedCount,
        pendingCount = pendingCount,
        skippedCount = skippedCount,
        totalFocusMinutes = totalFocusMinutes,
        strengths = strengthsJson.decodeJsonList(),
        improvements = improvementsJson.decodeJsonList(),
        obstacles = obstaclesJson.decodeJsonList(),
        recommendations = recommendationsJson.decodeJsonList(),
        nextPeriodPlan = nextPeriodPlan,
        createdAtMillis = createdAt,
        updatedAtMillis = updatedAt,
        syncState = SyncState.fromName(syncState)
    )

    companion object {
        fun fromDomain(r: AiReport, deleted: Boolean = false): ReportEntity = ReportEntity(
            id = r.id,
            userId = r.userId,
            periodDays = r.periodDays,
            title = r.title,
            summary = r.summary,
            completionRate = r.completionRate,
            completedCount = r.completedCount,
            pendingCount = r.pendingCount,
            skippedCount = r.skippedCount,
            totalFocusMinutes = r.totalFocusMinutes,
            strengthsJson = r.strengths.encodeJsonList(),
            improvementsJson = r.improvements.encodeJsonList(),
            obstaclesJson = r.obstacles.encodeJsonList(),
            recommendationsJson = r.recommendations.encodeJsonList(),
            nextPeriodPlan = r.nextPeriodPlan,
            createdAt = r.createdAtMillis,
            updatedAt = r.updatedAtMillis,
            syncState = r.syncState.name,
            deleted = deleted
        )
    }
}

@Entity(tableName = "outdoor_activities")
data class OutdoorActivityEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val recordKind: String,
    val activityType: String,
    val customTypeName: String,
    val title: String,
    val extracurricularCategory: String?,
    val startTimeMillis: Long,
    val endTimeMillis: Long,
    val dateEpochDay: Long,
    val durationSeconds: Long,
    val distanceMeters: Double,
    val avgSpeedKmh: Double,
    val avgPaceMinPerKm: Double,
    val routePointsJson: String,
    val locationLabel: String,
    val description: String,
    val attendanceStatus: String,
    val notes: String,
    val completionStatus: String,
    val linkedGoalId: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val syncState: String,
    val deleted: Boolean = false
) {
    fun toDomain(): OutdoorActivityRecord = OutdoorActivityRecord(
        id = id,
        userId = userId,
        recordKind = OutdoorRecordKind.fromName(recordKind),
        activityType = OutdoorActivityType.fromName(activityType),
        customTypeName = customTypeName,
        title = title,
        extracurricularCategory = ExtracurricularCategory.fromName(extracurricularCategory),
        startTimeMillis = startTimeMillis,
        endTimeMillis = endTimeMillis,
        dateEpochDay = dateEpochDay,
        durationSeconds = durationSeconds,
        distanceMeters = distanceMeters,
        avgSpeedKmh = avgSpeedKmh,
        avgPaceMinPerKm = avgPaceMinPerKm,
        routePoints = OutdoorMetricsEngine.deserializeRoutePoints(routePointsJson),
        locationLabel = locationLabel,
        description = description,
        attendanceStatus = AttendanceStatus.fromName(attendanceStatus),
        notes = notes,
        completionStatus = OutdoorCompletionStatus.fromName(completionStatus),
        linkedGoalId = linkedGoalId,
        createdAtMillis = createdAt,
        updatedAtMillis = updatedAt,
        syncState = SyncState.fromName(syncState)
    )

    companion object {
        fun fromDomain(o: OutdoorActivityRecord, deleted: Boolean = false): OutdoorActivityEntity = OutdoorActivityEntity(
            id = o.id,
            userId = o.userId,
            recordKind = o.recordKind.name,
            activityType = o.activityType.name,
            customTypeName = o.customTypeName,
            title = o.title,
            extracurricularCategory = o.extracurricularCategory?.name,
            startTimeMillis = o.startTimeMillis,
            endTimeMillis = o.endTimeMillis,
            dateEpochDay = o.dateEpochDay,
            durationSeconds = o.durationSeconds,
            distanceMeters = o.distanceMeters,
            avgSpeedKmh = o.avgSpeedKmh,
            avgPaceMinPerKm = o.avgPaceMinPerKm,
            routePointsJson = OutdoorMetricsEngine.serializeRoutePoints(o.routePoints),
            locationLabel = o.locationLabel,
            description = o.description,
            attendanceStatus = o.attendanceStatus.name,
            notes = o.notes,
            completionStatus = o.completionStatus.name,
            linkedGoalId = o.linkedGoalId,
            createdAt = o.createdAtMillis,
            updatedAt = o.updatedAtMillis,
            syncState = o.syncState.name,
            deleted = deleted
        )
    }
}

@Entity(tableName = "ai_connections")
data class AiConnectionEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val providerType: String,
    val authMethod: String,
    val displayName: String,
    val endpointUrl: String?,
    val selectedModel: String,
    val customAuthHeaderName: String?,
    val secretKeyHint: String,
    val storageLocation: String,
    val executionMode: String,
    val capabilitiesJson: String,
    val status: String,
    val isDefault: Boolean,
    val lastTestedAtMillis: Long,
    val lastErrorSummary: String,
    val createdAt: Long,
    val updatedAt: Long,
    val syncState: String,
    val deleted: Boolean = false
) {
    fun toDomain(): AiConnectionMetadata = AiConnectionMetadata(
        id = id,
        userId = userId,
        providerType = AiProviderType.fromName(providerType),
        authMethod = AiAuthMethod.fromName(authMethod),
        displayName = displayName,
        endpointUrl = endpointUrl,
        selectedModel = selectedModel,
        customAuthHeaderName = customAuthHeaderName,
        secretKeyHint = secretKeyHint,
        storageLocation = AiSecretStorageLocation.fromName(storageLocation),
        executionMode = AiExecutionMode.fromName(executionMode),
        capabilities = AiCapabilities.fromJsonString(capabilitiesJson),
        status = AiConnectionStatus.fromName(status),
        isDefault = isDefault,
        lastTestedAtMillis = lastTestedAtMillis,
        lastErrorSummary = lastErrorSummary,
        createdAtMillis = createdAt,
        updatedAtMillis = updatedAt,
        syncState = SyncState.fromName(syncState)
    )

    companion object {
        fun fromDomain(c: AiConnectionMetadata, deleted: Boolean = false): AiConnectionEntity = AiConnectionEntity(
            id = c.id,
            userId = c.userId,
            providerType = c.providerType.name,
            authMethod = c.authMethod.name,
            displayName = c.displayName,
            endpointUrl = c.endpointUrl,
            selectedModel = c.selectedModel,
            customAuthHeaderName = c.customAuthHeaderName,
            secretKeyHint = c.secretKeyHint,
            storageLocation = c.storageLocation.name,
            executionMode = c.executionMode.name,
            capabilitiesJson = c.capabilities.toJsonString(),
            status = c.status.name,
            isDefault = c.isDefault,
            lastTestedAtMillis = c.lastTestedAtMillis,
            lastErrorSummary = c.lastErrorSummary,
            createdAt = c.createdAtMillis,
            updatedAt = c.updatedAtMillis,
            syncState = c.syncState.name,
            deleted = deleted
        )
    }
}
