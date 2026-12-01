package com.example.data.repository

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.data.ai.security.AndroidKeystoreSecretStore
import com.example.data.local.ActivityLogEntity
import com.example.data.local.CoachMessageEntity
import com.example.data.local.FocusRecordEntity
import com.example.data.local.GoalEntity
import com.example.data.local.LifePathDatabase
import com.example.data.local.MilestoneEntity
import com.example.data.local.PreferencesManager
import com.example.data.local.ReportEntity
import com.example.data.local.TaskEntity
import com.example.data.local.OutdoorActivityEntity
import com.example.data.local.UserEntity
import com.example.data.local.WellnessLogEntity
import com.example.data.remote.FirestoreDataSource
import com.example.domain.analytics.OutdoorMetricsEngine
import com.example.domain.analytics.PerformanceAnalyticsEngine
import com.example.domain.model.ActivityLog
import com.example.domain.model.OutdoorActivityRecord
import com.example.domain.model.ActivityStatus
import com.example.domain.model.AiReport
import com.example.domain.model.CoachMessage
import com.example.domain.model.CoachSender
import com.example.domain.model.DailyPlanDraft
import com.example.domain.model.DailyTask
import com.example.domain.model.FocusRecord
import com.example.domain.model.Goal
import com.example.domain.model.GoalBreakdownDraft
import com.example.domain.model.GoalCategory
import com.example.domain.model.GoalStatus
import com.example.domain.model.Milestone
import com.example.domain.model.Priority
import com.example.domain.model.RecoveryPlan
import com.example.domain.model.SyncState
import com.example.domain.model.TaskStatus
import com.example.domain.model.UserProfile
import com.example.domain.model.WellnessLog
import com.example.workers.SyncWorker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.TimeUnit

class LifePathRepository(
    private val context: Context,
    private val db: LifePathDatabase,
    private val remote: FirestoreDataSource,
    private val preferences: PreferencesManager,
    private val secretStore: AndroidKeystoreSecretStore? = null
) {
    private fun newId(prefix: String): String =
        "${prefix}_${UUID.randomUUID().toString().replace("-", "").take(16)}"

    // --- LOCAL-FIRST OBSERVATION FLOWS ---

    fun observeUserProfile(userId: String): Flow<UserProfile?> =
        db.userDao().observeUser(userId).map { it?.toDomain() }

    fun observeGoals(userId: String): Flow<List<Goal>> =
        db.goalDao().observeGoals(userId).map { list -> list.map { it.toDomain() } }

    fun observeGoal(userId: String, goalId: String): Flow<Goal?> =
        db.goalDao().observeGoal(userId, goalId).map { it?.toDomain() }

    fun observeAllMilestones(userId: String): Flow<List<Milestone>> =
        db.milestoneDao().observeAllMilestones(userId).map { list -> list.map { it.toDomain() } }

    fun observeMilestonesForGoal(userId: String, goalId: String): Flow<List<Milestone>> =
        db.milestoneDao().observeMilestonesForGoal(userId, goalId).map { list -> list.map { it.toDomain() } }

    fun observeAllTasks(userId: String): Flow<List<DailyTask>> =
        db.taskDao().observeAllTasks(userId).map { list -> list.map { it.toDomain() } }

    fun observeTask(userId: String, taskId: String): Flow<DailyTask?> =
        db.taskDao().observeTask(userId, taskId).map { it?.toDomain() }

    fun observeTasksForGoal(userId: String, goalId: String): Flow<List<DailyTask>> =
        db.taskDao().observeTasksForGoal(userId, goalId).map { list -> list.map { it.toDomain() } }

    fun observeActivityLogs(userId: String): Flow<List<ActivityLog>> =
        db.activityLogDao().observeLogs(userId).map { list -> list.map { it.toDomain() } }

    fun observeWellnessLogs(userId: String): Flow<List<WellnessLog>> =
        db.wellnessLogDao().observeLogs(userId).map { list -> list.map { it.toDomain() } }

    fun observeFocusRecords(userId: String): Flow<List<FocusRecord>> =
        db.focusRecordDao().observeRecords(userId).map { list -> list.map { it.toDomain() } }

    fun observeCoachMessages(userId: String): Flow<List<CoachMessage>> =
        db.coachMessageDao().observeMessages(userId).map { list -> list.map { it.toDomain() } }

    fun observeReports(userId: String): Flow<List<AiReport>> =
        db.reportDao().observeReports(userId).map { list -> list.map { it.toDomain() } }

    fun observeReport(userId: String, reportId: String): Flow<AiReport?> =
        db.reportDao().observeReport(userId, reportId).map { it?.toDomain() }

    fun observeOutdoorActivities(userId: String): Flow<List<OutdoorActivityRecord>> =
        db.outdoorActivityDao().observeAll(userId).map { list -> list.map { it.toDomain() } }

    // --- USER PROFILE & ONBOARDING ---

    suspend fun ensureUserProfile(userId: String, displayName: String, email: String): UserProfile {
        val local = db.userDao().getUser(userId)?.toDomain()
        val remoteResult = withTimeoutOrNull(3_500L) {
            remote.fetchUserProfile(userId).getOrNull()
        }
        val resolved = when {
            remoteResult != null && (local == null || remoteResult.updatedAtMillis >= local.updatedAtMillis) -> remoteResult
            local != null -> local
            else -> UserProfile(
                userId = userId,
                displayName = displayName.ifBlank { "LifePath Member" },
                email = email,
                onboardingCompleted = false
            )
        }
        db.userDao().upsert(UserEntity.fromDomain(resolved))
        if (remoteResult == null) {
            val res = withTimeoutOrNull(3_500L) {
                remote.upsertUserProfile(resolved)
            }
            if (res?.isSuccess == true) {
                db.userDao().upsert(UserEntity.fromDomain(resolved.copy(syncState = SyncState.SYNCED)))
            } else {
                scheduleBackgroundSync(userId)
            }
        }
        return resolved
    }

    suspend fun saveUserProfile(profile: UserProfile): Result<Unit> {
        val updated = profile.copy(updatedAtMillis = System.currentTimeMillis(), syncState = SyncState.PENDING)
        db.userDao().upsert(UserEntity.fromDomain(updated))
        val res = remote.upsertUserProfile(updated)
        if (res.isSuccess) {
            db.userDao().upsert(UserEntity.fromDomain(updated.copy(syncState = SyncState.SYNCED)))
        } else {
            db.userDao().upsert(UserEntity.fromDomain(updated.copy(syncState = SyncState.FAILED)))
            scheduleBackgroundSync(profile.userId)
        }
        return res
    }

    // --- GOALS & MILESTONES ---

    suspend fun saveGoal(goal: Goal): Goal {
        val now = System.currentTimeMillis()
        val finalGoal = goal.copy(
            id = goal.id.ifBlank { newId("goal") },
            updatedAtMillis = now,
            syncState = SyncState.PENDING
        )
        db.goalDao().upsert(GoalEntity.fromDomain(finalGoal))
        val res = remote.upsertGoal(finalGoal)
        if (res.isSuccess) {
            db.goalDao().upsert(GoalEntity.fromDomain(finalGoal.copy(syncState = SyncState.SYNCED)))
        } else {
            db.goalDao().upsert(GoalEntity.fromDomain(finalGoal.copy(syncState = SyncState.FAILED)))
            scheduleBackgroundSync(finalGoal.userId)
        }
        return finalGoal
    }

    suspend fun updateGoalStatus(userId: String, goalId: String, status: GoalStatus) {
        val existing = db.goalDao().getGoal(userId, goalId)?.toDomain() ?: return
        val newPercent = if (status == GoalStatus.COMPLETED) 100 else existing.completionPercent
        saveGoal(existing.copy(status = status, completionPercent = newPercent))
    }

    suspend fun deleteGoal(userId: String, goalId: String) {
        val now = System.currentTimeMillis()
        db.goalDao().markDeleted(userId, goalId, now)
        val res = remote.deleteDoc(userId, "goals", goalId)
        if (res.isSuccess) {
            db.goalDao().hardDelete(userId, goalId)
        } else {
            scheduleBackgroundSync(userId)
        }
    }

    suspend fun saveMilestone(milestone: Milestone): Milestone {
        val now = System.currentTimeMillis()
        val item = milestone.copy(
            id = milestone.id.ifBlank { newId("ms") },
            updatedAtMillis = now,
            syncState = SyncState.PENDING
        )
        db.milestoneDao().upsert(MilestoneEntity.fromDomain(item))
        recalculateGoalCompletion(item.userId, item.goalId)
        val res = remote.upsertMilestone(item)
        if (res.isSuccess) {
            db.milestoneDao().upsert(MilestoneEntity.fromDomain(item.copy(syncState = SyncState.SYNCED)))
        } else {
            scheduleBackgroundSync(item.userId)
        }
        return item
    }

    suspend fun toggleMilestone(userId: String, milestone: Milestone) {
        saveMilestone(milestone.copy(completed = !milestone.completed))
    }

    suspend fun deleteMilestone(userId: String, milestone: Milestone) {
        db.milestoneDao().markDeleted(userId, milestone.id, System.currentTimeMillis())
        recalculateGoalCompletion(userId, milestone.goalId)
        if (remote.deleteDoc(userId, "milestones", milestone.id).isSuccess) {
            db.milestoneDao().hardDelete(userId, milestone.id)
        } else {
            scheduleBackgroundSync(userId)
        }
    }

    /**
     * Commits an approved AI Goal Breakdown roadmap (goal + selected milestones + daily tasks).
     */
    suspend fun approveGoalBreakdown(userId: String, draft: GoalBreakdownDraft): Goal {
        val now = System.currentTimeMillis()
        val today = LocalDate.now().toEpochDay()
        val existing = draft.goalId?.let { db.goalDao().getGoal(userId, it)?.toDomain() }
        val goal = saveGoal(
            existing?.copy(
                title = draft.goalTitle,
                description = draft.goalDescription,
                category = draft.category,
                priority = draft.priority,
                targetDateEpochDay = draft.targetDateEpochDay,
                aiSummary = draft.suggestedTimeline.take(580)
            ) ?: Goal(
                id = newId("goal"),
                userId = userId,
                title = draft.goalTitle,
                description = draft.goalDescription,
                category = draft.category,
                priority = draft.priority,
                status = GoalStatus.ACTIVE,
                startDateEpochDay = today,
                targetDateEpochDay = draft.targetDateEpochDay,
                completionPercent = 0,
                aiSummary = draft.suggestedTimeline.take(580),
                createdAtMillis = now,
                updatedAtMillis = now
            )
        )

        draft.milestones.filter { it.included }.forEachIndexed { idx, dm ->
            val milestone = saveMilestone(
                Milestone(
                    id = newId("ms"),
                    userId = userId,
                    goalId = goal.id,
                    title = dm.title,
                    description = dm.description,
                    orderIndex = idx,
                    completed = false,
                    targetDateEpochDay = today + (dm.targetWeek * 7L),
                    createdAtMillis = now,
                    updatedAtMillis = now
                )
            )
            dm.tasks.filter { it.included }.forEach { dt ->
                saveTask(
                    DailyTask(
                        id = newId("task"),
                        userId = userId,
                        goalId = goal.id,
                        milestoneId = milestone.id,
                        title = dt.title,
                        description = dt.description,
                        category = draft.category,
                        scheduledDateEpochDay = today + dt.dayOffset.toLong(),
                        scheduledTimeLabel = dt.scheduledTimeLabel,
                        plannedMinutes = dt.plannedMinutes,
                        priority = dt.priority,
                        status = TaskStatus.PENDING,
                        createdAtMillis = now,
                        updatedAtMillis = now
                    )
                )
            }
        }
        recalculateGoalCompletion(userId, goal.id)
        return goal
    }

    // --- DAILY TASKS & ACTIVITY TRACKING ---

    suspend fun saveTask(task: DailyTask): DailyTask {
        val now = System.currentTimeMillis()
        val item = task.copy(
            id = task.id.ifBlank { newId("task") },
            updatedAtMillis = now,
            syncState = SyncState.PENDING
        )
        db.taskDao().upsert(TaskEntity.fromDomain(item))
        item.goalId?.let { recalculateGoalCompletion(item.userId, it) }
        val res = remote.upsertTask(item)
        if (res.isSuccess) {
            db.taskDao().upsert(TaskEntity.fromDomain(item.copy(syncState = SyncState.SYNCED)))
        } else {
            scheduleBackgroundSync(item.userId)
        }
        return item
    }

    suspend fun setTaskStatus(task: DailyTask, newStatus: TaskStatus, actualMinutesOverride: Int? = null) {
        val actual = actualMinutesOverride ?: if (newStatus == TaskStatus.COMPLETED) {
            if (task.actualMinutes > 0) task.actualMinutes else task.plannedMinutes
        } else {
            task.actualMinutes
        }
        val updated = saveTask(task.copy(status = newStatus, actualMinutes = actual))
        if (newStatus == TaskStatus.COMPLETED || newStatus == TaskStatus.SKIPPED) {
            logActivity(
                ActivityLog(
                    id = newId("act"),
                    userId = task.userId,
                    goalId = task.goalId,
                    taskId = task.id,
                    title = task.title,
                    category = task.category,
                    dateEpochDay = task.scheduledDateEpochDay,
                    plannedMinutes = task.plannedMinutes,
                    actualMinutes = if (newStatus == TaskStatus.COMPLETED) actual else 0,
                    status = if (newStatus == TaskStatus.COMPLETED) ActivityStatus.COMPLETED else ActivityStatus.SKIPPED,
                    notes = task.notes
                )
            )
        }
        updated.goalId?.let { recalculateGoalCompletion(task.userId, it) }
    }

    suspend fun rescheduleTask(task: DailyTask, newEpochDay: Long) {
        saveTask(task.copy(scheduledDateEpochDay = newEpochDay, status = TaskStatus.PENDING))
    }

    suspend fun deleteTask(userId: String, task: DailyTask) {
        db.taskDao().markDeleted(userId, task.id, System.currentTimeMillis())
        task.goalId?.let { recalculateGoalCompletion(userId, it) }
        if (remote.deleteDoc(userId, "tasks", task.id).isSuccess) {
            db.taskDao().hardDelete(userId, task.id)
        } else {
            scheduleBackgroundSync(userId)
        }
    }

    suspend fun approveDailyPlan(userId: String, draft: DailyPlanDraft, primaryGoalId: String?) {
        val now = System.currentTimeMillis()
        draft.tasks.filter { it.included }.forEach { dt ->
            saveTask(
                DailyTask(
                    id = newId("task"),
                    userId = userId,
                    goalId = primaryGoalId,
                    title = dt.title,
                    description = dt.description,
                    category = GoalCategory.PRODUCTIVITY,
                    scheduledDateEpochDay = draft.dateEpochDay,
                    scheduledTimeLabel = dt.scheduledTimeLabel,
                    plannedMinutes = dt.plannedMinutes,
                    priority = dt.priority,
                    status = TaskStatus.PENDING,
                    createdAtMillis = now,
                    updatedAtMillis = now
                )
            )
        }
    }

    suspend fun approveRecoveryPlan(userId: String, plan: RecoveryPlan) {
        val today = LocalDate.now().toEpochDay()
        val now = System.currentTimeMillis()
        plan.adjustedTasks.filter { it.included }.forEach { dt ->
            saveTask(
                DailyTask(
                    id = newId("task"),
                    userId = userId,
                    goalId = plan.goalId,
                    title = dt.title,
                    description = dt.description,
                    category = GoalCategory.PRODUCTIVITY,
                    scheduledDateEpochDay = today + dt.dayOffset.toLong(),
                    scheduledTimeLabel = dt.scheduledTimeLabel,
                    plannedMinutes = dt.plannedMinutes,
                    priority = dt.priority,
                    status = TaskStatus.PENDING,
                    notes = "Added via Smart Recovery",
                    createdAtMillis = now,
                    updatedAtMillis = now
                )
            )
        }
    }

    suspend fun logActivity(log: ActivityLog): ActivityLog {
        val item = log.copy(
            id = log.id.ifBlank { newId("act") },
            updatedAtMillis = System.currentTimeMillis(),
            syncState = SyncState.PENDING
        )
        db.activityLogDao().upsert(ActivityLogEntity.fromDomain(item))
        if (remote.upsertActivityLog(item).isSuccess) {
            db.activityLogDao().upsert(ActivityLogEntity.fromDomain(item.copy(syncState = SyncState.SYNCED)))
        } else {
            scheduleBackgroundSync(item.userId)
        }
        return item
    }

    // --- WELLNESS ---

    suspend fun saveWellnessLog(log: WellnessLog): WellnessLog {
        val item = log.copy(
            id = log.id.ifBlank { newId("well") },
            updatedAtMillis = System.currentTimeMillis(),
            syncState = SyncState.PENDING
        )
        db.wellnessLogDao().upsert(WellnessLogEntity.fromDomain(item))
        if (remote.upsertWellnessLog(item).isSuccess) {
            db.wellnessLogDao().upsert(WellnessLogEntity.fromDomain(item.copy(syncState = SyncState.SYNCED)))
        } else {
            scheduleBackgroundSync(item.userId)
        }
        return item
    }

    suspend fun deleteWellnessLog(userId: String, id: String) {
        db.wellnessLogDao().markDeleted(userId, id, System.currentTimeMillis())
        if (remote.deleteDoc(userId, "wellness_logs", id).isSuccess) {
            db.wellnessLogDao().hardDelete(userId, id)
        } else {
            scheduleBackgroundSync(userId)
        }
    }

    // --- FOCUS RECORDS ---

    suspend fun saveFocusRecord(record: FocusRecord): FocusRecord {
        val item = record.copy(
            id = record.id.ifBlank { newId("foc") },
            updatedAtMillis = System.currentTimeMillis(),
            syncState = SyncState.PENDING
        )
        db.focusRecordDao().upsert(FocusRecordEntity.fromDomain(item))
        if (remote.upsertFocusRecord(item).isSuccess) {
            db.focusRecordDao().upsert(FocusRecordEntity.fromDomain(item.copy(syncState = SyncState.SYNCED)))
        } else {
            scheduleBackgroundSync(item.userId)
        }
        return item
    }

    suspend fun deleteFocusRecord(userId: String, id: String) {
        db.focusRecordDao().markDeleted(userId, id, System.currentTimeMillis())
        if (remote.deleteDoc(userId, "focus_records", id).isSuccess) {
            db.focusRecordDao().hardDelete(userId, id)
        } else {
            scheduleBackgroundSync(userId)
        }
    }

    // --- COACH MESSAGES ---

    suspend fun addCoachMessage(userId: String, sender: CoachSender, content: String): CoachMessage {
        val now = System.currentTimeMillis()
        val msg = CoachMessage(
            id = newId("msg"),
            userId = userId,
            conversationId = "default",
            sender = sender,
            content = content,
            createdAtMillis = now,
            updatedAtMillis = now,
            syncState = SyncState.PENDING
        )
        db.coachMessageDao().upsert(CoachMessageEntity.fromDomain(msg))
        if (remote.createCoachMessage(msg).isSuccess) {
            db.coachMessageDao().upsert(CoachMessageEntity.fromDomain(msg.copy(syncState = SyncState.SYNCED)))
        } else {
            scheduleBackgroundSync(userId)
        }
        return msg
    }

    suspend fun clearCoachConversation(userId: String) {
        db.coachMessageDao().clearAllForUser(userId)
        remote.deleteCollection(userId, "coach_messages")
    }

    // --- REPORTS ---

    suspend fun saveReport(report: AiReport): AiReport {
        val item = report.copy(
            id = report.id.ifBlank { newId("rep") },
            syncState = SyncState.PENDING
        )
        db.reportDao().upsert(ReportEntity.fromDomain(item))
        if (remote.createReport(item).isSuccess) {
            db.reportDao().upsert(ReportEntity.fromDomain(item.copy(syncState = SyncState.SYNCED)))
        } else {
            scheduleBackgroundSync(item.userId)
        }
        return item
    }

    suspend fun deleteReport(userId: String, reportId: String) {
        db.reportDao().hardDelete(userId, reportId)
        remote.deleteDoc(userId, "ai_reports", reportId)
    }

    // --- OUTDOOR & EXTRACURRICULAR ACTIVITIES ---

    suspend fun saveOutdoorActivity(record: OutdoorActivityRecord): OutdoorActivityRecord {
        val now = System.currentTimeMillis()
        val item = record.copy(
            id = record.id.ifBlank { newId("out") },
            updatedAtMillis = now,
            syncState = SyncState.PENDING
        )
        db.outdoorActivityDao().upsert(OutdoorActivityEntity.fromDomain(item))
        if (remote.upsertOutdoorActivity(item).isSuccess) {
            db.outdoorActivityDao().upsert(OutdoorActivityEntity.fromDomain(item.copy(syncState = SyncState.SYNCED)))
        } else {
            scheduleBackgroundSync(item.userId)
        }
        return item
    }

    suspend fun deleteOutdoorActivity(userId: String, activityId: String) {
        db.outdoorActivityDao().markDeleted(userId, activityId, System.currentTimeMillis())
        if (remote.deleteDoc(userId, "outdoor_activities", activityId).isSuccess) {
            db.outdoorActivityDao().hardDelete(userId, activityId)
        } else {
            scheduleBackgroundSync(userId)
        }
    }

    // --- GOAL COMPLETION RECALCULATION ---

    private suspend fun recalculateGoalCompletion(userId: String, goalId: String) {
        val goal = db.goalDao().getGoal(userId, goalId)?.toDomain() ?: return
        val milestones = db.milestoneDao().getMilestonesForGoal(userId, goalId).map { it.toDomain() }
        val tasks = db.taskDao().getTasksForGoal(userId, goalId).map { it.toDomain() }
        if (milestones.isEmpty() && tasks.isEmpty()) return
        val newPercent = PerformanceAnalyticsEngine.calculateGoalCompletion(milestones, tasks)
        if (newPercent != goal.completionPercent) {
            val updated = goal.copy(
                completionPercent = newPercent,
                status = if (newPercent == 100) GoalStatus.COMPLETED else goal.status,
                updatedAtMillis = System.currentTimeMillis(),
                syncState = SyncState.PENDING
            )
            db.goalDao().upsert(GoalEntity.fromDomain(updated))
            if (remote.upsertGoal(updated).isSuccess) {
                db.goalDao().upsert(GoalEntity.fromDomain(updated.copy(syncState = SyncState.SYNCED)))
            }
        }
    }

    // --- COMPACT AI CONTEXT SUMMARY (AUTHORITATIVE RECORDS) ---

    suspend fun buildCompactAiContext(userId: String): String {
        val profile = db.userDao().getUser(userId)?.toDomain()
        val goals = db.goalDao().getGoals(userId).map { it.toDomain() }
        val tasks = db.taskDao().getAllTasks(userId).map { it.toDomain() }
        val activities = db.activityLogDao().getLogs(userId).map { it.toDomain() }
        val focus = db.focusRecordDao().getRecords(userId).map { it.toDomain() }
        val wellness = db.wellnessLogDao().getLogs(userId).map { it.toDomain() }
        val reports = db.reportDao().getReports(userId).map { it.toDomain() }
        val outdoor = db.outdoorActivityDao().getAll(userId).map { it.toDomain() }

        val today = LocalDate.now().toEpochDay()
        val todayTasks = tasks.filter { it.scheduledDateEpochDay == today }
        val weekMetrics = PerformanceAnalyticsEngine.computePeriodMetrics(tasks, activities, focus, 7, today)
        val outdoorWeek = OutdoorMetricsEngine.computePeriodSummary(outdoor, 7, today)

        return buildString {
            appendLine("Date: ${LocalDate.now()}")
            if (profile != null) {
                appendLine("User: ${profile.displayName} | Daily Hours: ${profile.availableDailyHours}h | Preferred: ${profile.preferredTimeOfDay.label} | Tone: ${profile.aiTone.label}")
                if (profile.ambition.isNotBlank()) appendLine("Ambition: ${profile.ambition}")
                if (profile.challenges.isNotBlank()) appendLine("Challenges: ${profile.challenges}")
                if (profile.focusAreas.isNotEmpty()) appendLine("Focus Areas: ${profile.focusAreas.joinToString()}")
            }
            appendLine("Goals (${goals.size}): " + if (goals.isEmpty()) "None yet." else goals.take(8).joinToString(" | ") {
                "${it.title} [${it.status.label}, ${it.priority.label}, ${it.completionPercent}%]"
            })
            appendLine("Today's Tasks (${todayTasks.size}): " + if (todayTasks.isEmpty()) "None scheduled." else todayTasks.take(8).joinToString(" | ") {
                "${it.title} (${it.status.label}, ${it.plannedMinutes}m)"
            })
            appendLine("Last 7 Days Measured: ${weekMetrics.completedCount}/${weekMetrics.totalPlanned} completed (${weekMetrics.completionRate}%), ${weekMetrics.skippedCount} skipped, ${weekMetrics.totalFocusMinutes}m focus, ${weekMetrics.totalDistractionMinutes}m distractions.")
            if (outdoor.isNotEmpty()) {
                appendLine(
                    "Outdoor & Extracurricular (Last 7d): ${outdoorWeek.totalSessions} sessions (${outdoorWeek.gpsSessionsCount} GPS, ${outdoorWeek.extracurricularCount} extracurricular), " +
                        "${OutdoorMetricsEngine.formatDistanceKm(outdoorWeek.totalDistanceMeters)} GPS est., ${outdoorWeek.totalDurationSeconds / 60}m total."
                )
            }
            if (wellness.isNotEmpty()) {
                val recentW = wellness.take(5).joinToString { "${it.logType.label}: ${it.valueAmount} ${it.unit}" }
                appendLine("Recent Wellness Logs: $recentW")
            }
            reports.firstOrNull()?.let { r ->
                appendLine("Latest Saved Report (${r.periodDays}d): ${r.completionRate}% completion — ${r.summary.take(200)}")
            }
        }
    }

    // --- SYNCHRONIZATION (WORKMANAGER + MANUAL) ---

    fun scheduleBackgroundSync(userId: String) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .setInputData(workDataOf(SyncWorker.KEY_USER_ID to userId))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "lifepath_sync_$userId",
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    /**
     * Full bidirectional sync:
     * 1. Push pending local creates/updates/deletes.
     * 2. Pull server state using last-write-wins timestamp check so offline edits never silently clobber newer server docs.
     */
    suspend fun syncAll(userId: String): Result<Unit> {
        return try {
            // 1. Push pending
            db.userDao().getUser(userId)?.let { u ->
                if (u.syncState != SyncState.SYNCED.name) {
                    if (remote.upsertUserProfile(u.toDomain()).isSuccess) {
                        db.userDao().upsert(u.copy(syncState = SyncState.SYNCED.name))
                    }
                }
            }
            db.goalDao().getPendingSync(userId).forEach { g ->
                if (g.deleted) {
                    if (remote.deleteDoc(userId, "goals", g.id).isSuccess) db.goalDao().hardDelete(userId, g.id)
                } else if (remote.upsertGoal(g.toDomain()).isSuccess) {
                    db.goalDao().upsert(g.copy(syncState = SyncState.SYNCED.name))
                }
            }
            db.milestoneDao().getPendingSync(userId).forEach { m ->
                if (m.deleted) {
                    if (remote.deleteDoc(userId, "milestones", m.id).isSuccess) db.milestoneDao().hardDelete(userId, m.id)
                } else if (remote.upsertMilestone(m.toDomain()).isSuccess) {
                    db.milestoneDao().upsert(m.copy(syncState = SyncState.SYNCED.name))
                }
            }
            db.taskDao().getPendingSync(userId).forEach { t ->
                if (t.deleted) {
                    if (remote.deleteDoc(userId, "tasks", t.id).isSuccess) db.taskDao().hardDelete(userId, t.id)
                } else if (remote.upsertTask(t.toDomain()).isSuccess) {
                    db.taskDao().upsert(t.copy(syncState = SyncState.SYNCED.name))
                }
            }
            db.activityLogDao().getPendingSync(userId).forEach { a ->
                if (remote.upsertActivityLog(a.toDomain()).isSuccess) {
                    db.activityLogDao().upsert(a.copy(syncState = SyncState.SYNCED.name))
                }
            }
            db.wellnessLogDao().getPendingSync(userId).forEach { w ->
                if (w.deleted) {
                    if (remote.deleteDoc(userId, "wellness_logs", w.id).isSuccess) db.wellnessLogDao().hardDelete(userId, w.id)
                } else if (remote.upsertWellnessLog(w.toDomain()).isSuccess) {
                    db.wellnessLogDao().upsert(w.copy(syncState = SyncState.SYNCED.name))
                }
            }
            db.focusRecordDao().getPendingSync(userId).forEach { f ->
                if (f.deleted) {
                    if (remote.deleteDoc(userId, "focus_records", f.id).isSuccess) db.focusRecordDao().hardDelete(userId, f.id)
                } else if (remote.upsertFocusRecord(f.toDomain()).isSuccess) {
                    db.focusRecordDao().upsert(f.copy(syncState = SyncState.SYNCED.name))
                }
            }
            db.coachMessageDao().getPendingSync(userId).forEach { c ->
                if (remote.createCoachMessage(c.toDomain()).isSuccess) {
                    db.coachMessageDao().upsert(c.copy(syncState = SyncState.SYNCED.name))
                }
            }
            db.reportDao().getPendingSync(userId).forEach { r ->
                if (remote.createReport(r.toDomain()).isSuccess) {
                    db.reportDao().upsert(r.copy(syncState = SyncState.SYNCED.name))
                }
            }
            db.outdoorActivityDao().getPendingSync(userId).forEach { o ->
                if (o.deleted) {
                    if (remote.deleteDoc(userId, "outdoor_activities", o.id).isSuccess) {
                        db.outdoorActivityDao().hardDelete(userId, o.id)
                    }
                } else if (remote.upsertOutdoorActivity(o.toDomain()).isSuccess) {
                    db.outdoorActivityDao().upsert(o.copy(syncState = SyncState.SYNCED.name))
                }
            }

            // 2. Pull remote collections and merge non-destructively (server wins if newer or local is synced)
            remote.fetchUserProfile(userId).getOrNull()?.let { srv ->
                val local = db.userDao().getUser(userId)
                if (local == null || local.syncState == SyncState.SYNCED.name || srv.updatedAtMillis >= local.updatedAt) {
                    db.userDao().upsert(UserEntity.fromDomain(srv))
                }
            }
            remote.fetchGoals(userId).getOrNull()?.forEach { srv ->
                val local = db.goalDao().getGoal(userId, srv.id)
                if (local == null || (!local.deleted && (local.syncState == SyncState.SYNCED.name || srv.updatedAtMillis >= local.updatedAt))) {
                    db.goalDao().upsert(GoalEntity.fromDomain(srv))
                }
            }
            remote.fetchMilestones(userId).getOrNull()?.let { list ->
                if (list.isNotEmpty()) db.milestoneDao().upsertAll(list.map { MilestoneEntity.fromDomain(it) })
            }
            remote.fetchTasks(userId).getOrNull()?.forEach { srv ->
                val local = db.taskDao().getTask(userId, srv.id)
                if (local == null || (!local.deleted && (local.syncState == SyncState.SYNCED.name || srv.updatedAtMillis >= local.updatedAt))) {
                    db.taskDao().upsert(TaskEntity.fromDomain(srv))
                }
            }
            remote.fetchActivityLogs(userId).getOrNull()?.let { list ->
                if (list.isNotEmpty()) db.activityLogDao().upsertAll(list.map { ActivityLogEntity.fromDomain(it) })
            }
            remote.fetchWellnessLogs(userId).getOrNull()?.let { list ->
                if (list.isNotEmpty()) db.wellnessLogDao().upsertAll(list.map { WellnessLogEntity.fromDomain(it) })
            }
            remote.fetchFocusRecords(userId).getOrNull()?.let { list ->
                if (list.isNotEmpty()) db.focusRecordDao().upsertAll(list.map { FocusRecordEntity.fromDomain(it) })
            }
            remote.fetchCoachMessages(userId).getOrNull()?.let { list ->
                if (list.isNotEmpty()) db.coachMessageDao().upsertAll(list.map { CoachMessageEntity.fromDomain(it) })
            }
            remote.fetchReports(userId).getOrNull()?.let { list ->
                if (list.isNotEmpty()) db.reportDao().upsertAll(list.map { ReportEntity.fromDomain(it) })
            }
            remote.fetchOutdoorActivities(userId).getOrNull()?.forEach { srv ->
                val local = db.outdoorActivityDao().getById(userId, srv.id)
                if (local == null || (!local.deleted && (local.syncState == SyncState.SYNCED.name || srv.updatedAtMillis >= local.updatedAt))) {
                    db.outdoorActivityDao().upsert(OutdoorActivityEntity.fromDomain(srv))
                }
            }

            preferences.setLastSyncMillis(System.currentTimeMillis())
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // --- DATA EXPORT & ACCOUNT DATA DELETION ---

    suspend fun exportUserDataJson(userId: String): String {
        val root = JSONObject()
        root.put("exportedAt", System.currentTimeMillis())
        root.put("app", "LifePath AI v1.0.0")
        db.userDao().getUser(userId)?.let { u ->
            root.put("profile", JSONObject().apply {
                put("displayName", u.displayName)
                put("email", u.email)
                put("ambition", u.ambition)
                put("availableDailyHours", u.availableDailyHours)
                put("preferredTimeOfDay", u.preferredTimeOfDay)
            })
        }
        val goalsArr = JSONArray()
        db.goalDao().getGoals(userId).forEach { g ->
            goalsArr.put(JSONObject().apply {
                put("title", g.title)
                put("category", g.category)
                put("status", g.status)
                put("completionPercent", g.completionPercent)
            })
        }
        root.put("goals", goalsArr)
        val tasksArr = JSONArray()
        db.taskDao().getAllTasks(userId).forEach { t ->
            tasksArr.put(JSONObject().apply {
                put("title", t.title)
                put("status", t.status)
                put("plannedMinutes", t.plannedMinutes)
                put("actualMinutes", t.actualMinutes)
            })
        }
        root.put("tasks", tasksArr)
        val wellnessArr = JSONArray()
        db.wellnessLogDao().getLogs(userId).forEach { w ->
            wellnessArr.put(JSONObject().apply {
                put("type", w.logType)
                put("title", w.title)
                put("value", w.valueAmount)
                put("unit", w.unit)
            })
        }
        root.put("wellnessLogs", wellnessArr)
        val focusArr = JSONArray()
        db.focusRecordDao().getRecords(userId).forEach { f ->
            focusArr.put(JSONObject().apply {
                put("type", f.recordType)
                put("title", f.title)
                put("durationMinutes", f.durationMinutes)
            })
        }
        root.put("focusRecords", focusArr)
        val outdoorArr = JSONArray()
        db.outdoorActivityDao().getAll(userId).forEach { o ->
            outdoorArr.put(JSONObject().apply {
                put("recordKind", o.recordKind)
                put("activityType", o.activityType)
                put("title", o.title)
                put("durationSeconds", o.durationSeconds)
                put("distanceMeters", o.distanceMeters)
                put("locationLabel", o.locationLabel)
            })
        }
        root.put("outdoorActivities", outdoorArr)
        return root.toString(2)
    }

    suspend fun deleteAllUserData(userId: String): Result<Unit> {
        db.goalDao().clearAllForUser(userId)
        db.milestoneDao().clearAllForUser(userId)
        db.taskDao().clearAllForUser(userId)
        db.activityLogDao().clearAllForUser(userId)
        db.wellnessLogDao().clearAllForUser(userId)
        db.focusRecordDao().clearAllForUser(userId)
        db.coachMessageDao().clearAllForUser(userId)
        db.reportDao().clearAllForUser(userId)
        db.outdoorActivityDao().clearAllForUser(userId)
        db.aiConnectionDao().clearAllForUser(userId)
        db.userDao().deleteUser(userId)
        secretStore?.deleteAllForUser(userId)
        return remote.deleteAllUserData(userId)
    }
}
