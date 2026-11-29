package com.example.data.remote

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
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/**
 * Zero-trust Cloud Firestore data source scoped strictly under /users/{uid}/...
 * Every payload matches firestore.rules 1:1 (no "id" key, FieldValue.serverTimestamp(),
 * createdAt immutability on updates, optional nulls omitted).
 */
class FirestoreDataSource(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private fun requireUserId(expectedUserId: String): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        check(uid == expectedUserId) { "Signed-in user mismatch; refusing cross-user Firestore operation." }
        return uid
    }

    private fun userDoc(uid: String) = db.collection("users").document(uid)

    private fun DocumentSnapshot.estimateMillis(field: String): Long =
        getTimestamp(field, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time
            ?: System.currentTimeMillis()

    @Suppress("UNCHECKED_CAST")
    private fun DocumentSnapshot.stringList(field: String): List<String> =
        (get(field) as? List<*>)?.mapNotNull { it as? String } ?: emptyList()

    // --- USER PROFILE ---

    suspend fun fetchUserProfile(userId: String): Result<UserProfile?> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId(userId)
            val snap = userDoc(uid).get().await()
            if (!snap.exists()) return Result.success(null)
            Result.success(
                UserProfile(
                    userId = uid,
                    displayName = snap.getString("displayName") ?: "Explorer",
                    email = snap.getString("email") ?: "",
                    onboardingCompleted = snap.getBoolean("onboardingCompleted") ?: false,
                    availableDailyHours = (snap.get("availableDailyHours") as? Number)?.toDouble() ?: 2.0,
                    preferredTimeOfDay = PreferredTimeOfDay.fromName(snap.getString("preferredTimeOfDay")),
                    ambition = snap.getString("ambition") ?: "",
                    mainGoalsSummary = snap.getString("mainGoalsSummary") ?: "",
                    currentSkills = snap.getString("currentSkills") ?: "",
                    challenges = snap.getString("challenges") ?: "",
                    focusAreas = snap.stringList("focusAreas"),
                    aiTone = AiTone.fromName(snap.getString("aiTone")),
                    dailyRemindersEnabled = snap.getBoolean("dailyRemindersEnabled") ?: true,
                    weeklyReviewEnabled = snap.getBoolean("weeklyReviewEnabled") ?: true,
                    createdAtMillis = snap.estimateMillis("createdAt"),
                    updatedAtMillis = snap.estimateMillis("updatedAt"),
                    syncState = SyncState.SYNCED
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun upsertUserProfile(profile: UserProfile): Result<Unit> {
        val path = "users/${profile.userId}"
        return try {
            val uid = requireUserId(profile.userId)
            val docRef = userDoc(uid)
            val exists = docRef.get().await().exists()
            val safeName = profile.displayName.trim().ifBlank { "LifePath Member" }.take(80)
            val common = buildMap<String, Any> {
                put("displayName", safeName)
                put("email", profile.email.take(150))
                put("onboardingCompleted", profile.onboardingCompleted)
                put("availableDailyHours", profile.availableDailyHours.coerceIn(0.5, 16.0))
                put("preferredTimeOfDay", profile.preferredTimeOfDay.name)
                put("ambition", profile.ambition.take(500))
                put("mainGoalsSummary", profile.mainGoalsSummary.take(500))
                put("currentSkills", profile.currentSkills.take(500))
                put("challenges", profile.challenges.take(500))
                put("focusAreas", profile.focusAreas.take(12))
                put("aiTone", profile.aiTone.name)
                put("dailyRemindersEnabled", profile.dailyRemindersEnabled)
                put("weeklyReviewEnabled", profile.weeklyReviewEnabled)
                put("updatedAt", FieldValue.serverTimestamp())
            }
            if (exists) {
                docRef.update(common).await()
            } else {
                val createPayload = common + mapOf(
                    "userId" to uid,
                    "createdAt" to FieldValue.serverTimestamp()
                )
                docRef.set(createPayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    // --- GOALS ---

    suspend fun fetchGoals(userId: String): Result<List<Goal>> {
        val path = "users/$userId/goals"
        return try {
            val uid = requireUserId(userId)
            val snaps = userDoc(uid).collection("goals").get().await()
            val list = snaps.documents.map { doc ->
                Goal(
                    id = doc.id,
                    userId = uid,
                    title = doc.getString("title") ?: "Untitled Goal",
                    description = doc.getString("description") ?: "",
                    category = GoalCategory.fromName(doc.getString("category")),
                    priority = Priority.fromName(doc.getString("priority")),
                    status = GoalStatus.fromName(doc.getString("status")),
                    startDateEpochDay = doc.getLong("startDateEpochDay") ?: 0L,
                    targetDateEpochDay = doc.getLong("targetDateEpochDay") ?: 0L,
                    completionPercent = (doc.getLong("completionPercent") ?: 0L).toInt().coerceIn(0, 100),
                    aiSummary = doc.getString("aiSummary") ?: "",
                    createdAtMillis = doc.estimateMillis("createdAt"),
                    updatedAtMillis = doc.estimateMillis("updatedAt"),
                    syncState = SyncState.SYNCED
                )
            }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    suspend fun upsertGoal(goal: Goal): Result<Unit> {
        val path = "users/${goal.userId}/goals/${goal.id}"
        return try {
            val uid = requireUserId(goal.userId)
            val docRef = userDoc(uid).collection("goals").document(goal.id)
            val exists = docRef.get().await().exists()
            val mutableFields = buildMap<String, Any> {
                put("title", goal.title.trim().ifBlank { "Goal" }.take(140))
                put("description", goal.description.take(1000))
                put("category", goal.category.name.take(40))
                put("priority", goal.priority.name)
                put("status", goal.status.name)
                put("startDateEpochDay", goal.startDateEpochDay)
                put("targetDateEpochDay", goal.targetDateEpochDay)
                put("completionPercent", goal.completionPercent.coerceIn(0, 100))
                if (goal.aiSummary.isNotBlank()) put("aiSummary", goal.aiSummary.take(600))
                put("updatedAt", FieldValue.serverTimestamp())
            }
            if (exists) {
                docRef.update(mutableFields).await()
            } else {
                docRef.set(
                    mutableFields + mapOf(
                        "userId" to uid,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteDoc(userId: String, collection: String, docId: String): Result<Unit> {
        val path = "users/$userId/$collection/$docId"
        return try {
            val uid = requireUserId(userId)
            userDoc(uid).collection(collection).document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- MILESTONES ---

    suspend fun fetchMilestones(userId: String): Result<List<Milestone>> {
        val path = "users/$userId/milestones"
        return try {
            val uid = requireUserId(userId)
            val snaps = userDoc(uid).collection("milestones").get().await()
            val list = snaps.documents.map { doc ->
                Milestone(
                    id = doc.id,
                    userId = uid,
                    goalId = doc.getString("goalId") ?: "",
                    title = doc.getString("title") ?: "Milestone",
                    description = doc.getString("description") ?: "",
                    orderIndex = (doc.getLong("orderIndex") ?: 0L).toInt().coerceIn(0, 200),
                    completed = doc.getBoolean("completed") ?: false,
                    targetDateEpochDay = doc.getLong("targetDateEpochDay") ?: 0L,
                    createdAtMillis = doc.estimateMillis("createdAt"),
                    updatedAtMillis = doc.estimateMillis("updatedAt"),
                    syncState = SyncState.SYNCED
                )
            }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    suspend fun upsertMilestone(m: Milestone): Result<Unit> {
        val path = "users/${m.userId}/milestones/${m.id}"
        return try {
            val uid = requireUserId(m.userId)
            val docRef = userDoc(uid).collection("milestones").document(m.id)
            val exists = docRef.get().await().exists()
            val mutable = mapOf(
                "title" to m.title.trim().ifBlank { "Milestone" }.take(140),
                "description" to m.description.take(600),
                "orderIndex" to m.orderIndex.coerceIn(0, 200),
                "completed" to m.completed,
                "targetDateEpochDay" to m.targetDateEpochDay,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (exists) {
                docRef.update(mutable).await()
            } else {
                docRef.set(
                    mutable + mapOf(
                        "userId" to uid,
                        "goalId" to m.goalId,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    // --- DAILY TASKS ---

    suspend fun fetchTasks(userId: String): Result<List<DailyTask>> {
        val path = "users/$userId/tasks"
        return try {
            val uid = requireUserId(userId)
            val snaps = userDoc(uid).collection("tasks").get().await()
            val list = snaps.documents.map { doc ->
                DailyTask(
                    id = doc.id,
                    userId = uid,
                    goalId = doc.getString("goalId"),
                    milestoneId = doc.getString("milestoneId"),
                    title = doc.getString("title") ?: "Task",
                    description = doc.getString("description") ?: "",
                    category = GoalCategory.fromName(doc.getString("category")),
                    scheduledDateEpochDay = doc.getLong("scheduledDateEpochDay") ?: 0L,
                    scheduledTimeLabel = doc.getString("scheduledTimeLabel") ?: "09:00 AM",
                    plannedMinutes = (doc.getLong("plannedMinutes") ?: 30L).toInt().coerceIn(5, 480),
                    actualMinutes = (doc.getLong("actualMinutes") ?: 0L).toInt().coerceIn(0, 720),
                    priority = Priority.fromName(doc.getString("priority")),
                    status = TaskStatus.fromName(doc.getString("status")),
                    notes = doc.getString("notes") ?: "",
                    createdAtMillis = doc.estimateMillis("createdAt"),
                    updatedAtMillis = doc.estimateMillis("updatedAt"),
                    syncState = SyncState.SYNCED
                )
            }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    suspend fun upsertTask(t: DailyTask): Result<Unit> {
        val path = "users/${t.userId}/tasks/${t.id}"
        return try {
            val uid = requireUserId(t.userId)
            val docRef = userDoc(uid).collection("tasks").document(t.id)
            val exists = docRef.get().await().exists()
            val mutable = buildMap<String, Any> {
                t.goalId?.takeIf { it.isNotBlank() }?.let { put("goalId", it.take(128)) }
                t.milestoneId?.takeIf { it.isNotBlank() }?.let { put("milestoneId", it.take(128)) }
                put("title", t.title.trim().ifBlank { "Task" }.take(160))
                put("description", t.description.take(800))
                put("category", t.category.name.take(40))
                put("scheduledDateEpochDay", t.scheduledDateEpochDay)
                put("scheduledTimeLabel", t.scheduledTimeLabel.take(30))
                put("plannedMinutes", t.plannedMinutes.coerceIn(5, 480))
                put("actualMinutes", t.actualMinutes.coerceIn(0, 720))
                put("priority", t.priority.name)
                put("status", t.status.name)
                put("notes", t.notes.take(1000))
                put("updatedAt", FieldValue.serverTimestamp())
            }
            if (exists) {
                docRef.update(mutable).await()
            } else {
                docRef.set(
                    mutable + mapOf(
                        "userId" to uid,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    // --- ACTIVITY LOGS ---

    suspend fun fetchActivityLogs(userId: String): Result<List<ActivityLog>> {
        val path = "users/$userId/activity_logs"
        return try {
            val uid = requireUserId(userId)
            val snaps = userDoc(uid).collection("activity_logs").get().await()
            val list = snaps.documents.map { doc ->
                ActivityLog(
                    id = doc.id,
                    userId = uid,
                    goalId = doc.getString("goalId"),
                    taskId = doc.getString("taskId"),
                    title = doc.getString("title") ?: "Activity",
                    category = GoalCategory.fromName(doc.getString("category")),
                    dateEpochDay = doc.getLong("dateEpochDay") ?: 0L,
                    plannedMinutes = (doc.getLong("plannedMinutes") ?: 0L).toInt().coerceIn(0, 720),
                    actualMinutes = (doc.getLong("actualMinutes") ?: 0L).toInt().coerceIn(0, 720),
                    status = ActivityStatus.fromName(doc.getString("status")),
                    notes = doc.getString("notes") ?: "",
                    createdAtMillis = doc.estimateMillis("createdAt"),
                    updatedAtMillis = doc.estimateMillis("updatedAt"),
                    syncState = SyncState.SYNCED
                )
            }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    suspend fun upsertActivityLog(a: ActivityLog): Result<Unit> {
        val path = "users/${a.userId}/activity_logs/${a.id}"
        return try {
            val uid = requireUserId(a.userId)
            val docRef = userDoc(uid).collection("activity_logs").document(a.id)
            val exists = docRef.get().await().exists()
            val mutable = buildMap<String, Any> {
                a.goalId?.takeIf { it.isNotBlank() }?.let { put("goalId", it.take(128)) }
                a.taskId?.takeIf { it.isNotBlank() }?.let { put("taskId", it.take(128)) }
                put("title", a.title.trim().ifBlank { "Activity" }.take(160))
                put("category", a.category.name.take(40))
                put("dateEpochDay", a.dateEpochDay)
                put("plannedMinutes", a.plannedMinutes.coerceIn(0, 720))
                put("actualMinutes", a.actualMinutes.coerceIn(0, 720))
                put("status", a.status.name)
                put("notes", a.notes.take(1000))
                put("updatedAt", FieldValue.serverTimestamp())
            }
            if (exists) {
                docRef.update(mutable).await()
            } else {
                docRef.set(mutable + mapOf("userId" to uid, "createdAt" to FieldValue.serverTimestamp())).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    // --- WELLNESS LOGS ---

    suspend fun fetchWellnessLogs(userId: String): Result<List<WellnessLog>> {
        val path = "users/$userId/wellness_logs"
        return try {
            val uid = requireUserId(userId)
            val snaps = userDoc(uid).collection("wellness_logs").get().await()
            val list = snaps.documents.map { doc ->
                WellnessLog(
                    id = doc.id,
                    userId = uid,
                    logType = WellnessLogType.fromName(doc.getString("logType")),
                    title = doc.getString("title") ?: "Wellness Entry",
                    dateEpochDay = doc.getLong("dateEpochDay") ?: 0L,
                    valueAmount = (doc.get("valueAmount") as? Number)?.toDouble() ?: 0.0,
                    unit = doc.getString("unit") ?: "units",
                    notes = doc.getString("notes") ?: "",
                    createdAtMillis = doc.estimateMillis("createdAt"),
                    updatedAtMillis = doc.estimateMillis("updatedAt"),
                    syncState = SyncState.SYNCED
                )
            }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    suspend fun upsertWellnessLog(w: WellnessLog): Result<Unit> {
        val path = "users/${w.userId}/wellness_logs/${w.id}"
        return try {
            val uid = requireUserId(w.userId)
            val docRef = userDoc(uid).collection("wellness_logs").document(w.id)
            val exists = docRef.get().await().exists()
            val mutable = mapOf(
                "logType" to w.logType.name,
                "title" to w.title.trim().ifBlank { w.logType.label }.take(140),
                "dateEpochDay" to w.dateEpochDay,
                "valueAmount" to w.valueAmount.coerceIn(0.0, 1440.0),
                "unit" to w.unit.ifBlank { w.logType.defaultUnit }.take(24),
                "notes" to w.notes.take(600),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (exists) {
                docRef.update(mutable).await()
            } else {
                docRef.set(mutable + mapOf("userId" to uid, "createdAt" to FieldValue.serverTimestamp())).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    // --- FOCUS RECORDS ---

    suspend fun fetchFocusRecords(userId: String): Result<List<FocusRecord>> {
        val path = "users/$userId/focus_records"
        return try {
            val uid = requireUserId(userId)
            val snaps = userDoc(uid).collection("focus_records").get().await()
            val list = snaps.documents.map { doc ->
                FocusRecord(
                    id = doc.id,
                    userId = uid,
                    goalId = doc.getString("goalId"),
                    recordType = FocusRecordType.fromName(doc.getString("recordType")),
                    title = doc.getString("title") ?: "Focus Session",
                    dateEpochDay = doc.getLong("dateEpochDay") ?: 0L,
                    durationMinutes = (doc.getLong("durationMinutes") ?: 15L).toInt().coerceIn(1, 720),
                    notes = doc.getString("notes") ?: "",
                    createdAtMillis = doc.estimateMillis("createdAt"),
                    updatedAtMillis = doc.estimateMillis("updatedAt"),
                    syncState = SyncState.SYNCED
                )
            }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    suspend fun upsertFocusRecord(f: FocusRecord): Result<Unit> {
        val path = "users/${f.userId}/focus_records/${f.id}"
        return try {
            val uid = requireUserId(f.userId)
            val docRef = userDoc(uid).collection("focus_records").document(f.id)
            val exists = docRef.get().await().exists()
            val mutable = buildMap<String, Any> {
                f.goalId?.takeIf { it.isNotBlank() }?.let { put("goalId", it.take(128)) }
                put("recordType", f.recordType.name)
                put("title", f.title.trim().ifBlank { f.recordType.label }.take(140))
                put("dateEpochDay", f.dateEpochDay)
                put("durationMinutes", f.durationMinutes.coerceIn(1, 720))
                put("notes", f.notes.take(600))
                put("updatedAt", FieldValue.serverTimestamp())
            }
            if (exists) {
                docRef.update(mutable).await()
            } else {
                docRef.set(mutable + mapOf("userId" to uid, "createdAt" to FieldValue.serverTimestamp())).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    // --- AI REPORTS ---

    suspend fun fetchReports(userId: String): Result<List<AiReport>> {
        val path = "users/$userId/ai_reports"
        return try {
            val uid = requireUserId(userId)
            val snaps = userDoc(uid).collection("ai_reports").get().await()
            val list = snaps.documents.map { doc ->
                AiReport(
                    id = doc.id,
                    userId = uid,
                    periodDays = (doc.getLong("periodDays") ?: 7L).toInt(),
                    title = doc.getString("title") ?: "Progress Report",
                    summary = doc.getString("summary") ?: "",
                    completionRate = (doc.getLong("completionRate") ?: 0L).toInt().coerceIn(0, 100),
                    completedCount = (doc.getLong("completedCount") ?: 0L).toInt(),
                    pendingCount = (doc.getLong("pendingCount") ?: 0L).toInt(),
                    skippedCount = (doc.getLong("skippedCount") ?: 0L).toInt(),
                    totalFocusMinutes = (doc.getLong("totalFocusMinutes") ?: 0L).toInt(),
                    strengths = doc.stringList("strengths"),
                    improvements = doc.stringList("improvements"),
                    obstacles = doc.stringList("obstacles"),
                    recommendations = doc.stringList("recommendations"),
                    nextPeriodPlan = doc.getString("nextPeriodPlan") ?: "",
                    createdAtMillis = doc.estimateMillis("createdAt"),
                    updatedAtMillis = doc.estimateMillis("updatedAt"),
                    syncState = SyncState.SYNCED
                )
            }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    suspend fun createReport(r: AiReport): Result<Unit> {
        val path = "users/${r.userId}/ai_reports/${r.id}"
        return try {
            val uid = requireUserId(r.userId)
            val docRef = userDoc(uid).collection("ai_reports").document(r.id)
            if (docRef.get().await().exists()) return Result.success(Unit)
            val validPeriod = if (r.periodDays in listOf(7, 10, 30)) r.periodDays else 7
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "periodDays" to validPeriod,
                    "title" to r.title.ifBlank { "$validPeriod-Day Report" }.take(140),
                    "summary" to r.summary.ifBlank { "Report summary" }.take(2500),
                    "completionRate" to r.completionRate.coerceIn(0, 100),
                    "completedCount" to r.completedCount.coerceIn(0, 10000),
                    "pendingCount" to r.pendingCount.coerceIn(0, 10000),
                    "skippedCount" to r.skippedCount.coerceIn(0, 10000),
                    "totalFocusMinutes" to r.totalFocusMinutes.coerceIn(0, 100000),
                    "strengths" to r.strengths.take(10),
                    "improvements" to r.improvements.take(10),
                    "obstacles" to r.obstacles.take(10),
                    "recommendations" to r.recommendations.take(10),
                    "nextPeriodPlan" to r.nextPeriodPlan.take(2000),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    // --- COACH MESSAGES ---

    suspend fun fetchCoachMessages(userId: String): Result<List<CoachMessage>> {
        val path = "users/$userId/coach_messages"
        return try {
            val uid = requireUserId(userId)
            val snaps = userDoc(uid).collection("coach_messages").get().await()
            val list = snaps.documents.map { doc ->
                CoachMessage(
                    id = doc.id,
                    userId = uid,
                    conversationId = doc.getString("conversationId") ?: "default",
                    sender = CoachSender.fromName(doc.getString("sender")),
                    content = doc.getString("content") ?: "",
                    createdAtMillis = doc.estimateMillis("createdAt"),
                    updatedAtMillis = doc.estimateMillis("updatedAt"),
                    syncState = SyncState.SYNCED
                )
            }.sortedBy { it.createdAtMillis }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    suspend fun createCoachMessage(m: CoachMessage): Result<Unit> {
        val path = "users/${m.userId}/coach_messages/${m.id}"
        return try {
            val uid = requireUserId(m.userId)
            val docRef = userDoc(uid).collection("coach_messages").document(m.id)
            if (docRef.get().await().exists()) return Result.success(Unit)
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "conversationId" to m.conversationId.ifBlank { "default" }.take(128),
                    "sender" to m.sender.name,
                    "content" to m.content.ifBlank { "..." }.take(6000),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    // --- OUTDOOR & EXTRACURRICULAR ACTIVITIES ---

    suspend fun fetchOutdoorActivities(userId: String): Result<List<OutdoorActivityRecord>> {
        val path = "users/$userId/outdoor_activities"
        return try {
            val uid = requireUserId(userId)
            val snaps = userDoc(uid).collection("outdoor_activities").get().await()
            val list = snaps.documents.map { doc ->
                OutdoorActivityRecord(
                    id = doc.id,
                    userId = uid,
                    recordKind = OutdoorRecordKind.fromName(doc.getString("recordKind")),
                    activityType = OutdoorActivityType.fromName(doc.getString("activityType")),
                    customTypeName = doc.getString("customTypeName") ?: "",
                    title = doc.getString("title") ?: "Outdoor Activity",
                    extracurricularCategory = ExtracurricularCategory.fromName(doc.getString("extracurricularCategory")),
                    startTimeMillis = doc.getLong("startTimeMillis") ?: 0L,
                    endTimeMillis = doc.getLong("endTimeMillis") ?: 0L,
                    dateEpochDay = doc.getLong("dateEpochDay") ?: 0L,
                    durationSeconds = (doc.getLong("durationSeconds") ?: 0L).coerceIn(0L, 172_800L),
                    distanceMeters = ((doc.get("distanceMeters") as? Number)?.toDouble() ?: 0.0).coerceIn(0.0, 1_000_000.0),
                    avgSpeedKmh = ((doc.get("avgSpeedKmh") as? Number)?.toDouble() ?: 0.0).coerceIn(0.0, 200.0),
                    avgPaceMinPerKm = ((doc.get("avgPaceMinPerKm") as? Number)?.toDouble() ?: 0.0).coerceIn(0.0, 120.0),
                    routePoints = OutdoorMetricsEngine.deserializeRoutePoints(doc.getString("routePointsJson") ?: "[]"),
                    locationLabel = doc.getString("locationLabel") ?: "",
                    description = doc.getString("description") ?: "",
                    attendanceStatus = AttendanceStatus.fromName(doc.getString("attendanceStatus")),
                    notes = doc.getString("notes") ?: "",
                    completionStatus = OutdoorCompletionStatus.fromName(doc.getString("completionStatus")),
                    linkedGoalId = doc.getString("linkedGoalId"),
                    createdAtMillis = doc.estimateMillis("createdAt"),
                    updatedAtMillis = doc.estimateMillis("updatedAt"),
                    syncState = SyncState.SYNCED
                )
            }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    suspend fun upsertOutdoorActivity(o: OutdoorActivityRecord): Result<Unit> {
        val path = "users/${o.userId}/outdoor_activities/${o.id}"
        return try {
            val uid = requireUserId(o.userId)
            val docRef = userDoc(uid).collection("outdoor_activities").document(o.id)
            val exists = docRef.get().await().exists()
            val routeJson = OutdoorMetricsEngine.serializeRoutePoints(o.routePoints).take(60_000)
            val mutable = buildMap<String, Any> {
                put("recordKind", o.recordKind.name)
                put("activityType", o.activityType.name)
                put("customTypeName", o.customTypeName.trim().take(80))
                put("title", o.displayTitle().trim().ifBlank { "Outdoor Activity" }.take(140))
                o.extracurricularCategory?.let { put("extracurricularCategory", it.name) }
                put("startTimeMillis", o.startTimeMillis.coerceAtLeast(0L))
                put("endTimeMillis", o.endTimeMillis.coerceAtLeast(0L))
                put("dateEpochDay", o.dateEpochDay)
                put("durationSeconds", o.durationSeconds.coerceIn(0L, 172_800L))
                put("distanceMeters", o.distanceMeters.coerceIn(0.0, 1_000_000.0))
                put("avgSpeedKmh", o.avgSpeedKmh.coerceIn(0.0, 200.0))
                put("avgPaceMinPerKm", o.avgPaceMinPerKm.coerceIn(0.0, 120.0))
                put("routePointsJson", routeJson)
                put("locationLabel", o.locationLabel.trim().take(160))
                put("description", o.description.trim().take(800))
                put("attendanceStatus", o.attendanceStatus.name)
                put("notes", o.notes.trim().take(1000))
                put("completionStatus", o.completionStatus.name)
                o.linkedGoalId?.takeIf { it.isNotBlank() }?.let { put("linkedGoalId", it.take(128)) }
                put("updatedAt", FieldValue.serverTimestamp())
            }
            if (exists) {
                docRef.update(mutable).await()
            } else {
                docRef.set(
                    mutable + mapOf(
                        "userId" to uid,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteCollection(userId: String, collection: String): Result<Unit> {
        val path = "users/$userId/$collection"
        return try {
            val uid = requireUserId(userId)
            val snaps = userDoc(uid).collection(collection).get().await()
            snaps.documents.forEach { it.reference.delete().await() }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteAllUserData(userId: String): Result<Unit> {
        val collections = listOf(
            "goals", "milestones", "tasks", "activity_logs",
            "wellness_logs", "focus_records", "ai_reports", "coach_messages",
            "outdoor_activities"
        )
        return try {
            val uid = requireUserId(userId)
            collections.forEach { col -> deleteCollection(uid, col) }
            userDoc(uid).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "users/$userId")
            Result.failure(e)
        }
    }
}
