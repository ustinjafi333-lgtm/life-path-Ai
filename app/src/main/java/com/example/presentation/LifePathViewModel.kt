package com.example.presentation

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.example.data.local.PreferencesManager
import com.example.data.remote.FirebaseAiService
import com.example.data.repository.LifePathRepository
import com.example.di.AppContainer
import com.example.domain.analytics.GoalPredictionEngine
import com.example.domain.analytics.PerformanceAnalyticsEngine
import com.example.domain.model.ActivityLog
import com.example.domain.model.ActivityStatus
import com.example.domain.model.AiReport
import com.example.domain.model.AiTone
import com.example.domain.model.CoachMessage
import com.example.domain.model.CoachSender
import com.example.domain.model.DailyPlanDraft
import com.example.domain.model.DailyTask
import com.example.domain.model.FocusRecord
import com.example.domain.model.FocusRecordType
import com.example.domain.model.Goal
import com.example.domain.model.GoalBreakdownDraft
import com.example.domain.model.GoalCategory
import com.example.domain.model.GoalPrediction
import com.example.domain.model.GoalStatus
import com.example.domain.model.Milestone
import com.example.domain.model.PerformanceAnalysisResult
import com.example.domain.model.PreferredTimeOfDay
import com.example.domain.model.Priority
import com.example.domain.model.RecoveryPlan
import com.example.domain.model.TaskStatus
import com.example.domain.model.ThemePreference
import com.example.domain.model.UiState
import com.example.domain.model.UserProfile
import com.example.domain.model.WellnessLog
import com.example.domain.model.WellnessLogType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

private const val TAG = "LifePathViewModel"

class LifePathViewModel(
    private val currentUserId: String,
    private val initialDisplayName: String,
    private val initialEmail: String,
    private val repository: LifePathRepository,
    private val aiService: FirebaseAiService,
    private val preferences: PreferencesManager
) : ViewModel() {

    val userProfile: StateFlow<UserProfile?> = repository.observeUserProfile(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val goals: StateFlow<List<Goal>> = repository.observeGoals(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val milestones: StateFlow<List<Milestone>> = repository.observeAllMilestones(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val tasks: StateFlow<List<DailyTask>> = repository.observeAllTasks(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val activityLogs: StateFlow<List<ActivityLog>> = repository.observeActivityLogs(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val wellnessLogs: StateFlow<List<WellnessLog>> = repository.observeWellnessLogs(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val focusRecords: StateFlow<List<FocusRecord>> = repository.observeFocusRecords(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val coachMessages: StateFlow<List<CoachMessage>> = repository.observeCoachMessages(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val reports: StateFlow<List<AiReport>> = repository.observeReports(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val themePreference: StateFlow<ThemePreference> = preferences.themePreference
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), ThemePreference.SYSTEM)

    val dailyReminderEnabled: StateFlow<Boolean> = preferences.dailyReminderEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), true)

    val weeklyReviewEnabled: StateFlow<Boolean> = preferences.weeklyReviewEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), true)

    val focusReminderEnabled: StateFlow<Boolean> = preferences.focusReminderEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), false)

    val lastSyncMillis: StateFlow<Long> = preferences.lastSyncMillis
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), 0L)

    // --- Transient UI & AI States ---

    private val _profileReady = MutableStateFlow(false)
    val profileReady: StateFlow<Boolean> = _profileReady.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _dailyInsightState = MutableStateFlow<UiState<String>>(UiState.Idle)
    val dailyInsightState: StateFlow<UiState<String>> = _dailyInsightState.asStateFlow()

    private val _breakdownState = MutableStateFlow<UiState<GoalBreakdownDraft>>(UiState.Idle)
    val breakdownState: StateFlow<UiState<GoalBreakdownDraft>> = _breakdownState.asStateFlow()

    private val _dailyPlanDraftState = MutableStateFlow<UiState<DailyPlanDraft>>(UiState.Idle)
    val dailyPlanDraftState: StateFlow<UiState<DailyPlanDraft>> = _dailyPlanDraftState.asStateFlow()

    private val _performanceAnalysisState = MutableStateFlow<UiState<PerformanceAnalysisResult>>(UiState.Idle)
    val performanceAnalysisState: StateFlow<UiState<PerformanceAnalysisResult>> = _performanceAnalysisState.asStateFlow()

    private val _reportGenState = MutableStateFlow<UiState<AiReport>>(UiState.Idle)
    val reportGenState: StateFlow<UiState<AiReport>> = _reportGenState.asStateFlow()

    private val _predictionState = MutableStateFlow<UiState<GoalPrediction>>(UiState.Idle)
    val predictionState: StateFlow<UiState<GoalPrediction>> = _predictionState.asStateFlow()

    private val _recoveryPlanState = MutableStateFlow<UiState<RecoveryPlan>>(UiState.Idle)
    val recoveryPlanState: StateFlow<UiState<RecoveryPlan>> = _recoveryPlanState.asStateFlow()

    private val _coachStreamingText = MutableStateFlow<String?>(null)
    val coachStreamingText: StateFlow<String?> = _coachStreamingText.asStateFlow()

    private val _coachError = MutableStateFlow<String?>(null)
    val coachError: StateFlow<String?> = _coachError.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    init {
        viewModelScope.launch {
            try {
                repository.ensureUserProfile(currentUserId, initialDisplayName, initialEmail)
                _profileReady.value = true
                syncNow()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Initial profile bootstrap failed", e)
                _profileReady.value = true
            }
        }
    }

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    fun showMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    fun syncNow() {
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                val res = repository.syncAll(currentUserId)
                if (res.isFailure) {
                    Log.w(TAG, "Sync completed with partial failure: ${res.exceptionOrNull()?.message}")
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isSyncing.value = false
            }
        }
    }

    // --- ONBOARDING & PROFILE ---

    fun completeOnboarding(
        ambition: String,
        mainGoals: String,
        dailyHours: Double,
        skills: String,
        challenges: String,
        focusAreas: List<String>,
        preferredTime: PreferredTimeOfDay,
        generateInitialRoadmap: Boolean,
        onComplete: (hasDraftToReview: Boolean) -> Unit
    ) {
        viewModelScope.launch {
            val base = userProfile.value ?: UserProfile(
                userId = currentUserId,
                displayName = initialDisplayName.ifBlank { "LifePath Member" },
                email = initialEmail
            )
            val updated = base.copy(
                onboardingCompleted = true,
                ambition = ambition.trim(),
                mainGoalsSummary = mainGoals.trim(),
                availableDailyHours = dailyHours.coerceIn(0.5, 16.0),
                currentSkills = skills.trim(),
                challenges = challenges.trim(),
                focusAreas = focusAreas.take(12),
                preferredTimeOfDay = preferredTime
            )
            repository.saveUserProfile(updated)

            val firstGoalTitle = mainGoals.lineSequence().map { it.trim().trimStart('-', '*', '1', '2', '3', '.', ')').trim() }
                .firstOrNull { it.isNotBlank() }
                ?: ambition.trim().take(80)

            if (generateInitialRoadmap && firstGoalTitle.isNotBlank()) {
                val cat = focusAreas.firstOrNull()?.let { GoalCategory.fromName(it) } ?: GoalCategory.PERSONAL_GROWTH
                requestGoalBreakdown(
                    goalId = null,
                    title = firstGoalTitle,
                    description = ambition.ifBlank { mainGoals },
                    category = cat,
                    priority = Priority.HIGH,
                    targetDateEpochDay = LocalDate.now().plusDays(45).toEpochDay()
                )
                onComplete(true)
            } else {
                onComplete(false)
            }
        }
    }

    fun updateProfile(
        displayName: String,
        ambition: String,
        mainGoalsSummary: String,
        availableDailyHours: Double,
        currentSkills: String,
        challenges: String,
        focusAreas: List<String>,
        preferredTime: PreferredTimeOfDay,
        aiTone: AiTone
    ) {
        viewModelScope.launch {
            val existing = userProfile.value ?: UserProfile(currentUserId, displayName, initialEmail, onboardingCompleted = true)
            repository.saveUserProfile(
                existing.copy(
                    displayName = displayName.trim().ifBlank { existing.displayName },
                    ambition = ambition.trim(),
                    mainGoalsSummary = mainGoalsSummary.trim(),
                    availableDailyHours = availableDailyHours.coerceIn(0.5, 16.0),
                    currentSkills = currentSkills.trim(),
                    challenges = challenges.trim(),
                    focusAreas = focusAreas.take(12),
                    preferredTimeOfDay = preferredTime,
                    aiTone = aiTone
                )
            )
            _snackbarMessage.value = "Profile saved"
        }
    }

    // --- HOME DAILY INSIGHT ---

    fun refreshDailyInsight() {
        viewModelScope.launch {
            _dailyInsightState.value = UiState.Loading
            try {
                val ctx = repository.buildCompactAiContext(currentUserId)
                val insight = aiService.generateDailyInsight(ctx)
                _dailyInsightState.value = UiState.Success(insight)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Daily insight failed", e)
                _dailyInsightState.value = UiState.Error(e.localizedMessage ?: "Unable to generate daily insight right now.")
            }
        }
    }

    // --- GOALS & AI BREAKDOWN ---

    fun saveGoalDirect(
        existingId: String?,
        title: String,
        description: String,
        category: GoalCategory,
        priority: Priority,
        targetDateEpochDay: Long,
        onSaved: (Goal) -> Unit = {}
    ) {
        viewModelScope.launch {
            val prev = existingId?.let { id -> goals.value.firstOrNull { it.id == id } }
            val goal = Goal(
                id = prev?.id ?: "",
                userId = currentUserId,
                title = title.trim(),
                description = description.trim(),
                category = category,
                priority = priority,
                status = prev?.status ?: GoalStatus.ACTIVE,
                startDateEpochDay = prev?.startDateEpochDay ?: LocalDate.now().toEpochDay(),
                targetDateEpochDay = targetDateEpochDay,
                completionPercent = prev?.completionPercent ?: 0,
                aiSummary = prev?.aiSummary ?: "",
                createdAtMillis = prev?.createdAtMillis ?: System.currentTimeMillis()
            )
            val saved = repository.saveGoal(goal)
            _snackbarMessage.value = if (prev == null) "Goal created" else "Goal updated"
            onSaved(saved)
        }
    }

    fun updateGoalStatus(goalId: String, status: GoalStatus) {
        viewModelScope.launch {
            repository.updateGoalStatus(currentUserId, goalId, status)
            _snackbarMessage.value = "Goal marked ${status.label}"
        }
    }

    fun deleteGoal(goalId: String, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            repository.deleteGoal(currentUserId, goalId)
            _snackbarMessage.value = "Goal deleted"
            onDeleted()
        }
    }

    fun addManualMilestone(goalId: String, title: String, description: String, targetDateEpochDay: Long) {
        viewModelScope.launch {
            val nextIdx = milestones.value.count { it.goalId == goalId }
            repository.saveMilestone(
                Milestone(
                    id = "",
                    userId = currentUserId,
                    goalId = goalId,
                    title = title.trim(),
                    description = description.trim(),
                    orderIndex = nextIdx,
                    completed = false,
                    targetDateEpochDay = targetDateEpochDay
                )
            )
            _snackbarMessage.value = "Milestone added"
        }
    }

    fun toggleMilestone(milestone: Milestone) {
        viewModelScope.launch {
            repository.toggleMilestone(currentUserId, milestone)
        }
    }

    fun deleteMilestone(milestone: Milestone) {
        viewModelScope.launch {
            repository.deleteMilestone(currentUserId, milestone)
        }
    }

    fun requestGoalBreakdown(
        goalId: String?,
        title: String,
        description: String,
        category: GoalCategory,
        priority: Priority,
        targetDateEpochDay: Long
    ) {
        viewModelScope.launch {
            _breakdownState.value = UiState.Loading
            try {
                val draft = aiService.breakdownGoal(
                    goalId = goalId,
                    goalTitle = title.trim(),
                    goalDescription = description.trim(),
                    category = category,
                    priority = priority,
                    targetDateEpochDay = targetDateEpochDay,
                    profile = userProfile.value
                )
                _breakdownState.value = UiState.Success(draft)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Goal breakdown failed", e)
                _breakdownState.value = UiState.Error(e.localizedMessage ?: "Failed to generate AI roadmap.")
            }
        }
    }

    fun updateBreakdownDraft(transform: (GoalBreakdownDraft) -> GoalBreakdownDraft) {
        val current = (_breakdownState.value as? UiState.Success)?.data ?: return
        _breakdownState.value = UiState.Success(transform(current))
    }

    fun approveCurrentBreakdown(onApproved: (Goal) -> Unit) {
        val draft = (_breakdownState.value as? UiState.Success)?.data ?: return
        viewModelScope.launch {
            val saved = repository.approveGoalBreakdown(currentUserId, draft)
            _breakdownState.value = UiState.Idle
            _snackbarMessage.value = "Roadmap approved and saved"
            onApproved(saved)
        }
    }

    fun discardBreakdown() {
        _breakdownState.value = UiState.Idle
    }

    // --- PLANNER & TASKS ---

    fun saveTask(
        existingId: String?,
        title: String,
        description: String,
        goalId: String?,
        category: GoalCategory,
        scheduledDateEpochDay: Long,
        scheduledTimeLabel: String,
        plannedMinutes: Int,
        actualMinutes: Int,
        priority: Priority,
        status: TaskStatus,
        notes: String,
        onSaved: () -> Unit = {}
    ) {
        viewModelScope.launch {
            val prev = existingId?.let { id -> tasks.value.firstOrNull { it.id == id } }
            repository.saveTask(
                DailyTask(
                    id = prev?.id ?: "",
                    userId = currentUserId,
                    goalId = goalId,
                    milestoneId = prev?.milestoneId,
                    title = title.trim(),
                    description = description.trim(),
                    category = category,
                    scheduledDateEpochDay = scheduledDateEpochDay,
                    scheduledTimeLabel = scheduledTimeLabel.trim().ifBlank { "09:00 AM" },
                    plannedMinutes = plannedMinutes.coerceIn(5, 480),
                    actualMinutes = actualMinutes.coerceIn(0, 720),
                    priority = priority,
                    status = status,
                    notes = notes.trim(),
                    createdAtMillis = prev?.createdAtMillis ?: System.currentTimeMillis()
                )
            )
            _snackbarMessage.value = if (prev == null) "Task scheduled" else "Task updated"
            onSaved()
        }
    }

    fun completeTask(task: DailyTask) {
        viewModelScope.launch {
            val next = if (task.status == TaskStatus.COMPLETED) TaskStatus.PENDING else TaskStatus.COMPLETED
            repository.setTaskStatus(task, next)
        }
    }

    fun skipTask(task: DailyTask) {
        viewModelScope.launch {
            repository.setTaskStatus(task, TaskStatus.SKIPPED)
            _snackbarMessage.value = "Task marked skipped"
        }
    }

    fun rescheduleTaskToTomorrow(task: DailyTask) {
        viewModelScope.launch {
            repository.rescheduleTask(task, LocalDate.now().plusDays(1).toEpochDay())
            _snackbarMessage.value = "Rescheduled to tomorrow"
        }
    }

    fun deleteTask(task: DailyTask, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            repository.deleteTask(currentUserId, task)
            _snackbarMessage.value = "Task deleted"
            onDeleted()
        }
    }

    fun logQuickActivity(title: String, category: GoalCategory, minutes: Int, goalId: String?, notes: String) {
        viewModelScope.launch {
            repository.logActivity(
                ActivityLog(
                    id = "",
                    userId = currentUserId,
                    goalId = goalId,
                    title = title.trim(),
                    category = category,
                    dateEpochDay = LocalDate.now().toEpochDay(),
                    plannedMinutes = minutes.coerceIn(5, 720),
                    actualMinutes = minutes.coerceIn(5, 720),
                    status = ActivityStatus.COMPLETED,
                    notes = notes.trim()
                )
            )
            _snackbarMessage.value = "Activity logged"
        }
    }

    fun generateAiDailyPlan(dateEpochDay: Long) {
        viewModelScope.launch {
            _dailyPlanDraftState.value = UiState.Loading
            try {
                val activeGoals = goals.value.filter { it.status == GoalStatus.ACTIVE }
                val existing = tasks.value.filter { it.scheduledDateEpochDay == dateEpochDay }
                val draft = aiService.generateDailyPlan(dateEpochDay, activeGoals, existing, userProfile.value)
                _dailyPlanDraftState.value = UiState.Success(draft)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Daily plan generation failed", e)
                _dailyPlanDraftState.value = UiState.Error(e.localizedMessage ?: "Failed to generate daily plan.")
            }
        }
    }

    fun approveDailyPlanDraft() {
        val draft = (_dailyPlanDraftState.value as? UiState.Success)?.data ?: return
        viewModelScope.launch {
            val primaryGoalId = goals.value.firstOrNull { it.status == GoalStatus.ACTIVE }?.id
            repository.approveDailyPlan(currentUserId, draft, primaryGoalId)
            _dailyPlanDraftState.value = UiState.Idle
            _snackbarMessage.value = "Daily plan added to schedule"
        }
    }

    fun dismissDailyPlanDraft() {
        _dailyPlanDraftState.value = UiState.Idle
    }

    // --- SMART RECOVERY & GOAL PREDICTION ---

    fun requestGoalPrediction(goal: Goal) {
        viewModelScope.launch {
            val goalMilestones = milestones.value.filter { it.goalId == goal.id }
            val goalTasks = tasks.value.filter { it.goalId == goal.id }
            val statistical = GoalPredictionEngine.estimateGoalProgress(goal, goalMilestones, goalTasks)
            _predictionState.value = UiState.Success(statistical)
            if (!statistical.hasSufficientData) return@launch
            try {
                val enriched = aiService.enrichGoalPrediction(goal, goalMilestones, goalTasks, statistical)
                _predictionState.value = UiState.Success(enriched)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "AI prediction enrichment skipped: ${e.message}")
            }
        }
    }

    fun clearPrediction() {
        _predictionState.value = UiState.Idle
    }

    fun requestSmartRecovery(goal: Goal?, userContext: String = "") {
        viewModelScope.launch {
            _recoveryPlanState.value = UiState.Loading
            try {
                val today = LocalDate.now().toEpochDay()
                val relevant = tasks.value.filter { t ->
                    (goal == null || t.goalId == goal.id) &&
                        (t.status == TaskStatus.SKIPPED || (t.status == TaskStatus.PENDING && t.scheduledDateEpochDay < today))
                }
                if (relevant.isEmpty()) {
                    _recoveryPlanState.value = UiState.Error("No missed or skipped tasks detected — you're right on schedule!")
                    return@launch
                }
                val plan = aiService.suggestRecovery(goal, relevant, userContext, userProfile.value)
                _recoveryPlanState.value = UiState.Success(plan)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Smart recovery failed", e)
                _recoveryPlanState.value = UiState.Error(e.localizedMessage ?: "Failed to generate recovery plan.")
            }
        }
    }

    fun approveRecoveryPlan() {
        val plan = (_recoveryPlanState.value as? UiState.Success)?.data ?: return
        viewModelScope.launch {
            repository.approveRecoveryPlan(currentUserId, plan)
            _recoveryPlanState.value = UiState.Idle
            _snackbarMessage.value = "Recovery schedule applied"
        }
    }

    fun dismissRecoveryPlan() {
        _recoveryPlanState.value = UiState.Idle
    }

    // --- AI COACH CHAT ---

    fun sendCoachMessage(messageText: String) {
        val trimmed = messageText.trim()
        if (trimmed.isEmpty() || _coachStreamingText.value != null) return
        viewModelScope.launch {
            _coachError.value = null
            val existingHistory = coachMessages.value
            repository.addCoachMessage(currentUserId, CoachSender.USER, trimmed)
            _coachStreamingText.value = ""
            try {
                val contextSummary = repository.buildCompactAiContext(currentUserId)
                var finalText = ""
                aiService.streamCoachChat(trimmed, existingHistory, contextSummary).collect { partial ->
                    finalText = partial
                    _coachStreamingText.value = partial
                }
                _coachStreamingText.value = null
                if (finalText.isNotBlank()) {
                    repository.addCoachMessage(currentUserId, CoachSender.COACH, finalText)
                }
            } catch (e: CancellationException) {
                _coachStreamingText.value = null
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Coach chat failed", e)
                _coachStreamingText.value = null
                _coachError.value = e.localizedMessage ?: "Unable to reach AI Coach. Check your connection and try again."
            }
        }
    }

    fun clearCoachHistory() {
        viewModelScope.launch {
            repository.clearCoachConversation(currentUserId)
            _coachError.value = null
            _snackbarMessage.value = "Conversation cleared"
        }
    }

    // --- REPORTS & PERFORMANCE ANALYSIS ---

    fun runPerformanceAnalysis(periodDays: Int) {
        viewModelScope.launch {
            _performanceAnalysisState.value = UiState.Loading
            try {
                val metrics = PerformanceAnalyticsEngine.computePeriodMetrics(
                    tasks = tasks.value,
                    activityLogs = activityLogs.value,
                    focusRecords = focusRecords.value,
                    periodDays = periodDays
                )
                val result = aiService.analysePerformance(metrics, goals.value, userProfile.value)
                _performanceAnalysisState.value = UiState.Success(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Performance analysis failed", e)
                _performanceAnalysisState.value = UiState.Error(e.localizedMessage ?: "Performance analysis failed.")
            }
        }
    }

    fun generateAndSaveReport(periodDays: Int, onGenerated: (AiReport) -> Unit = {}) {
        viewModelScope.launch {
            val metrics = PerformanceAnalyticsEngine.computePeriodMetrics(
                tasks = tasks.value,
                activityLogs = activityLogs.value,
                focusRecords = focusRecords.value,
                periodDays = periodDays
            )
            if (metrics.totalPlanned == 0 && metrics.totalFocusMinutes == 0) {
                _reportGenState.value = UiState.Error(
                    "Insufficient historical data for a $periodDays-day report. Complete at least one task or focus session first."
                )
                return@launch
            }
            _reportGenState.value = UiState.Loading
            try {
                val report = aiService.generateReport(currentUserId, metrics, goals.value)
                val saved = repository.saveReport(report)
                _reportGenState.value = UiState.Success(saved)
                _snackbarMessage.value = "$periodDays-day report generated"
                onGenerated(saved)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Report generation failed", e)
                _reportGenState.value = UiState.Error(e.localizedMessage ?: "Failed to generate report.")
            }
        }
    }

    fun deleteReport(reportId: String, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            repository.deleteReport(currentUserId, reportId)
            _snackbarMessage.value = "Report deleted"
            onDeleted()
        }
    }

    // --- WELLNESS ---

    fun addWellnessLog(type: WellnessLogType, title: String, amount: Double, unit: String, notes: String) {
        viewModelScope.launch {
            repository.saveWellnessLog(
                WellnessLog(
                    id = "",
                    userId = currentUserId,
                    logType = type,
                    title = title.trim().ifBlank { type.label },
                    dateEpochDay = LocalDate.now().toEpochDay(),
                    valueAmount = amount.coerceIn(0.0, 1440.0),
                    unit = unit.trim().ifBlank { type.defaultUnit },
                    notes = notes.trim()
                )
            )
            _snackbarMessage.value = "${type.label} logged"
        }
    }

    fun deleteWellnessLog(id: String) {
        viewModelScope.launch {
            repository.deleteWellnessLog(currentUserId, id)
        }
    }

    // --- FOCUS & SCREEN TIME ---

    fun addFocusRecord(type: FocusRecordType, title: String, durationMinutes: Int, goalId: String?, notes: String) {
        viewModelScope.launch {
            repository.saveFocusRecord(
                FocusRecord(
                    id = "",
                    userId = currentUserId,
                    goalId = goalId,
                    recordType = type,
                    title = title.trim().ifBlank { type.label },
                    dateEpochDay = LocalDate.now().toEpochDay(),
                    durationMinutes = durationMinutes.coerceIn(1, 720),
                    notes = notes.trim()
                )
            )
            _snackbarMessage.value = "${type.label} saved"
        }
    }

    fun deleteFocusRecord(id: String) {
        viewModelScope.launch {
            repository.deleteFocusRecord(currentUserId, id)
        }
    }

    // --- SETTINGS & PREFERENCES ---

    fun setTheme(theme: ThemePreference) {
        viewModelScope.launch { preferences.setTheme(theme) }
    }

    fun setDailyReminder(enabled: Boolean) {
        viewModelScope.launch { preferences.setDailyReminder(enabled) }
    }

    fun setWeeklyReview(enabled: Boolean) {
        viewModelScope.launch { preferences.setWeeklyReview(enabled) }
    }

    fun setFocusReminder(enabled: Boolean) {
        viewModelScope.launch { preferences.setFocusReminder(enabled) }
    }

    fun exportDataJson(onReady: (String) -> Unit) {
        viewModelScope.launch {
            val json = repository.exportUserDataJson(currentUserId)
            onReady(json)
        }
    }

    fun deleteAllData(onComplete: () -> Unit) {
        viewModelScope.launch {
            repository.deleteAllUserData(currentUserId)
            _snackbarMessage.value = "All personal data deleted"
            onComplete()
        }
    }

    companion object {
        fun provideFactory(
            context: Context,
            userId: String,
            displayName: String,
            email: String
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
                val container = AppContainer.getInstance(context)
                return LifePathViewModel(
                    currentUserId = userId,
                    initialDisplayName = displayName,
                    initialEmail = email,
                    repository = container.repository,
                    aiService = container.aiService,
                    preferences = container.preferences
                ) as T
            }
        }
    }
}
