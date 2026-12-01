package com.example.presentation

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.example.data.local.PreferencesManager
import com.example.data.remote.AiCoachException
import com.example.data.remote.GeminiAiService
import com.example.data.repository.LifePathRepository
import com.example.di.AppContainer
import com.example.domain.analytics.GoalPredictionEngine
import com.example.domain.analytics.PerformanceAnalyticsEngine
import com.example.domain.model.ActivityLog
import com.example.domain.model.ActivityStatus
import com.example.domain.model.AiBackendProvider
import com.example.domain.model.AiReport
import com.example.domain.model.AiTone
import com.example.domain.model.CoachMessage
import com.example.domain.model.CoachModelMode
import com.example.domain.model.CoachSender
import com.example.domain.model.DailyPlanDraft
import com.example.domain.model.DailyTask
import com.example.domain.model.DirectAiProvider
import com.example.domain.model.FocusRecord
import com.example.domain.model.FocusRecordType
import com.example.domain.model.FocusSpot
import com.example.domain.model.Goal
import com.example.domain.model.GoalBreakdownDraft
import com.example.domain.model.GoalCategory
import com.example.domain.model.GoalPrediction
import com.example.domain.model.GoalStatus
import com.example.domain.model.GroundedSource
import com.example.domain.model.LiveVoiceState
import com.example.domain.model.Milestone
import com.example.domain.model.PerformanceAnalysisResult
import com.example.domain.model.PreferredTimeOfDay
import com.example.domain.model.Priority
import com.example.domain.model.RecoveryPlan
import com.example.domain.model.TaskStatus
import com.example.domain.model.ThemePreference
import com.example.domain.model.UiState
import com.example.domain.model.UserProfile
import com.example.domain.model.AttendanceStatus
import com.example.domain.model.ExtracurricularCategory
import com.example.domain.model.NearbyPlaceItem
import com.example.domain.model.OutdoorActivityRecord
import com.example.domain.model.OutdoorActivityType
import com.example.domain.model.OutdoorAiAnalysisResult
import com.example.domain.model.OutdoorCompletionStatus
import com.example.domain.model.OutdoorRecordKind
import com.example.domain.model.LiveVoiceSession
import com.example.domain.model.WellnessLog
import com.example.domain.model.WellnessLogType
import com.example.location.NearbyDiscoveryCategory
import com.example.location.NearbyDiscoveryResult
import com.example.location.NearbyPlacesHelper
import com.example.location.OutdoorTrackingService
import com.example.location.OutdoorTrackingSessionState
import com.example.location.OutdoorTrackingStateHolder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID

private const val TAG = "LifePathViewModel"

class LifePathViewModel(
    private val currentUserId: String,
    private val initialDisplayName: String,
    private val initialEmail: String,
    private val repository: LifePathRepository,
    private val aiService: GeminiAiService,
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

    val geminiKeyHint: StateFlow<String> = preferences.geminiKeyHint
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), "")

    val geminiModel: StateFlow<String> = preferences.geminiModel
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), "gemini-3.5-flash-lite")

    val aiBackendUrl: StateFlow<String> = preferences.aiBackendUrl
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), "")

    val aiBackendProvider: StateFlow<AiBackendProvider> = preferences.aiBackendProvider
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), AiBackendProvider.AUTO)

    val directAiProvider: StateFlow<DirectAiProvider> = preferences.directAiProvider
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), DirectAiProvider.GEMINI)

    val openAiCompatibleBaseUrl: StateFlow<String> = preferences.openAiCompatibleBaseUrl
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), "https://api.z.ai/api/paas/v4")

    val openAiCompatibleModel: StateFlow<String> = preferences.openAiCompatibleModel
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), "glm-4.5")

    val openAiCompatibleKeyHint: StateFlow<String> = preferences.openAiCompatibleKeyHint
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), "")

    val hasBuiltInGeminiKey: Boolean = aiService.hasBuiltInApiKey()
    val builtInGeminiKeyMask: String = aiService.builtInKeyMask()

    val lastSyncMillis: StateFlow<Long> = preferences.lastSyncMillis
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), 0L)

    val focusSpots: StateFlow<List<FocusSpot>> = preferences.observeFocusSpots(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val outdoorActivities: StateFlow<List<OutdoorActivityRecord>> = repository.observeOutdoorActivities(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val outdoorTrackingState: StateFlow<OutdoorTrackingSessionState> = OutdoorTrackingStateHolder.sessionState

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

    private val _coachModelMode = MutableStateFlow(CoachModelMode.BALANCED)
    val coachModelMode: StateFlow<CoachModelMode> = _coachModelMode.asStateFlow()

    private val _coachSearchGroundingEnabled = MutableStateFlow(true)
    val coachSearchGroundingEnabled: StateFlow<Boolean> = _coachSearchGroundingEnabled.asStateFlow()

    private val _coachStreamingText = MutableStateFlow<String?>(null)
    val coachStreamingText: StateFlow<String?> = _coachStreamingText.asStateFlow()

    private val _coachStreamingSources = MutableStateFlow<List<GroundedSource>>(emptyList())
    val coachStreamingSources: StateFlow<List<GroundedSource>> = _coachStreamingSources.asStateFlow()

    private val _coachMessageSources = MutableStateFlow<Map<String, List<GroundedSource>>>(emptyMap())
    val coachMessageSources: StateFlow<Map<String, List<GroundedSource>>> = _coachMessageSources.asStateFlow()

    private val _coachError = MutableStateFlow<String?>(null)
    val coachError: StateFlow<String?> = _coachError.asStateFlow()

    private val _coachErrorIsConfig = MutableStateFlow(false)
    val coachErrorIsConfig: StateFlow<Boolean> = _coachErrorIsConfig.asStateFlow()

    private val _isSendingCoachMessage = MutableStateFlow(false)
    val isSendingCoachMessage: StateFlow<Boolean> = _isSendingCoachMessage.asStateFlow()

    private val _isTranscribingAudio = MutableStateFlow(false)
    val isTranscribingAudio: StateFlow<Boolean> = _isTranscribingAudio.asStateFlow()

    private val _liveVoiceState = MutableStateFlow<LiveVoiceState>(LiveVoiceState.Idle)
    val liveVoiceState: StateFlow<LiveVoiceState> = _liveVoiceState.asStateFlow()

    private var activeLiveSession: LiveVoiceSession? = null

    private val _outdoorAiAnalysisState = MutableStateFlow<UiState<OutdoorAiAnalysisResult>>(UiState.Idle)
    val outdoorAiAnalysisState: StateFlow<UiState<OutdoorAiAnalysisResult>> = _outdoorAiAnalysisState.asStateFlow()

    private val _nearbyDiscoveryState = MutableStateFlow<UiState<NearbyDiscoveryResult>>(UiState.Idle)
    val nearbyDiscoveryState: StateFlow<UiState<NearbyDiscoveryResult>> = _nearbyDiscoveryState.asStateFlow()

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
        viewModelScope.launch {
            OutdoorTrackingStateHolder.pendingAutoSaveSnapshot.collect { snapshot ->
                if (snapshot != null) {
                    OutdoorTrackingStateHolder.consumeAutoSaveSnapshot()
                    val label = if (snapshot.activityType == OutdoorActivityType.OTHER_OUTDOOR && snapshot.customTypeName.isNotBlank()) {
                        snapshot.customTypeName
                    } else {
                        snapshot.activityType.label
                    }
                    repository.saveOutdoorActivity(
                        OutdoorActivityRecord(
                            id = "",
                            userId = currentUserId,
                            recordKind = OutdoorRecordKind.GPS_OUTDOOR,
                            activityType = snapshot.activityType,
                            customTypeName = snapshot.customTypeName,
                            title = "$label Session",
                            startTimeMillis = snapshot.startTimeMillis,
                            endTimeMillis = snapshot.endTimeMillis,
                            dateEpochDay = LocalDate.now().toEpochDay(),
                            durationSeconds = snapshot.durationSeconds,
                            distanceMeters = snapshot.distanceMeters,
                            avgSpeedKmh = snapshot.avgSpeedKmh,
                            avgPaceMinPerKm = snapshot.avgPaceMinPerKm,
                            routePoints = snapshot.routePoints,
                            completionStatus = OutdoorCompletionStatus.COMPLETED
                        )
                    )
                    _snackbarMessage.value = "Outdoor session saved from notification"
                }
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

    // --- AI COACH CHAT, SEARCH GROUNDING, AUDIO TRANSCRIPTION & LIVE VOICE ---

    fun setCoachModelMode(mode: CoachModelMode) {
        _coachModelMode.value = mode
    }

    fun toggleCoachSearchGrounding() {
        _coachSearchGroundingEnabled.value = !_coachSearchGroundingEnabled.value
    }

    fun dismissCoachError() {
        _coachError.value = null
        _coachErrorIsConfig.value = false
    }

    fun retryLastCoachMessage() {
        val lastUserMsg = coachMessages.value.lastOrNull()?.takeIf { it.sender == CoachSender.USER } ?: return
        sendCoachMessage(lastUserMsg.content)
    }

    fun sendCoachMessage(messageText: String) {
        val trimmed = messageText.trim()
        if (trimmed.isEmpty() || _isSendingCoachMessage.value || _coachStreamingText.value != null) return

        // Set sending/streaming state synchronously before launch to prevent duplicate rapid submissions
        _isSendingCoachMessage.value = true
        _coachError.value = null
        _coachErrorIsConfig.value = false
        _coachStreamingText.value = ""
        _coachStreamingSources.value = emptyList()

        viewModelScope.launch {
            val existingHistory = coachMessages.value
            val isImmediateDuplicateRetry = existingHistory.lastOrNull()?.let {
                it.sender == CoachSender.USER && it.content.trim() == trimmed
            } == true

            try {
                if (!isImmediateDuplicateRetry) {
                    repository.addCoachMessage(currentUserId, CoachSender.USER, trimmed)
                }
                val contextSummary = repository.buildCompactAiContext(currentUserId)
                var finalText = ""
                var finalSources = emptyList<GroundedSource>()
                aiService.streamCoachChat(
                    userMessage = trimmed,
                    history = existingHistory,
                    contextSummary = contextSummary,
                    mode = _coachModelMode.value,
                    useGoogleSearch = _coachSearchGroundingEnabled.value
                ).collect { chunk ->
                    finalText = chunk.text
                    finalSources = chunk.sources
                    _coachStreamingText.value = chunk.text
                    _coachStreamingSources.value = chunk.sources
                }
                _coachStreamingText.value = null
                _coachStreamingSources.value = emptyList()
                if (finalText.isNotBlank()) {
                    val saved = repository.addCoachMessage(currentUserId, CoachSender.COACH, finalText)
                    if (finalSources.isNotEmpty()) {
                        _coachMessageSources.value = _coachMessageSources.value + (saved.id to finalSources)
                    }
                } else {
                    _coachError.value = "AI Coach returned an empty response. Please try again."
                }
            } catch (e: CancellationException) {
                _coachStreamingText.value = null
                _coachStreamingSources.value = emptyList()
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Coach chat failed", e)
                _coachStreamingText.value = null
                _coachStreamingSources.value = emptyList()
                _coachErrorIsConfig.value = (e as? AiCoachException)?.isConfigurationError == true
                _coachError.value = e.localizedMessage ?: "Unable to reach AI Coach. Check your connection and try again."
            } finally {
                _isSendingCoachMessage.value = false
            }
        }
    }

    fun transcribeAudioBytes(audioBytes: ByteArray, onTranscribed: (String) -> Unit) {
        if (_isTranscribingAudio.value) return
        viewModelScope.launch {
            _isTranscribingAudio.value = true
            _coachError.value = null
            try {
                val transcript = aiService.transcribeAudio(audioBytes, "audio/mp4")
                if (transcript.isNotBlank()) {
                    onTranscribed(transcript)
                } else {
                    _coachError.value = "Could not detect speech in the recording. Please try again."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Audio transcription failed", e)
                _coachError.value = e.localizedMessage ?: "Audio transcription failed. Check your connection and try again."
            } finally {
                _isTranscribingAudio.value = false
            }
        }
    }

    fun startLiveVoiceCoach() {
        if (_liveVoiceState.value is LiveVoiceState.Connecting || _liveVoiceState.value is LiveVoiceState.Active) return
        viewModelScope.launch {
            _liveVoiceState.value = LiveVoiceState.Connecting
            try {
                val contextSummary = repository.buildCompactAiContext(currentUserId)
                val session = aiService.connectLiveVoiceSession(contextSummary)
                activeLiveSession = session
                session.startAudioConversation()
                _liveVoiceState.value = LiveVoiceState.Active
            } catch (e: CancellationException) {
                stopLiveVoiceCoach()
                throw e
            } catch (e: SecurityException) {
                Log.e(TAG, "Microphone permission missing for Live Voice Coach", e)
                stopLiveVoiceCoachInternal()
                _liveVoiceState.value = LiveVoiceState.Error(
                    "Microphone permission is required for Live Voice Coach."
                )
            } catch (e: Exception) {
                Log.e(TAG, "Live Voice Coach failed", e)
                stopLiveVoiceCoachInternal()
                _liveVoiceState.value = LiveVoiceState.Error(
                    e.localizedMessage ?: "Unable to connect to Gemini Live Voice right now."
                )
            }
        }
    }

    fun stopLiveVoiceCoach() {
        viewModelScope.launch {
            stopLiveVoiceCoachInternal()
            _liveVoiceState.value = LiveVoiceState.Idle
        }
    }

    private suspend fun stopLiveVoiceCoachInternal() {
        val session = activeLiveSession
        activeLiveSession = null
        if (session != null) {
            try {
                session.stopAudioConversation()
            } catch (_: Exception) {
            }
            try {
                session.close()
            } catch (_: Exception) {
            }
        }
    }

    fun clearCoachHistory() {
        viewModelScope.launch {
            repository.clearCoachConversation(currentUserId)
            _coachMessageSources.value = emptyMap()
            _coachError.value = null
            _snackbarMessage.value = "Conversation cleared"
        }
    }

    // --- FOCUS SPOTS (GOOGLE MAPS PLATFORM) ---

    fun addFocusSpot(name: String, category: String, latitude: Double, longitude: Double, notes: String) {
        viewModelScope.launch {
            val newSpot = FocusSpot(
                id = "spot_${UUID.randomUUID().toString().replace("-", "").take(10)}",
                name = name.trim().ifBlank { "Focus Spot" },
                category = category.trim().ifBlank { "Study Spot" },
                latitude = latitude,
                longitude = longitude,
                notes = notes.trim()
            )
            preferences.saveFocusSpots(currentUserId, focusSpots.value + newSpot)
            _snackbarMessage.value = "Focus spot pinned"
        }
    }

    fun removeFocusSpot(spotId: String) {
        viewModelScope.launch {
            preferences.saveFocusSpots(currentUserId, focusSpots.value.filterNot { it.id == spotId })
            _snackbarMessage.value = "Focus spot removed"
        }
    }

    // --- OUTDOOR GPS TRACKING, EXTRACURRICULAR, NEARBY PLACES & AI ANALYSIS ---

    fun startOutdoorTracking(context: Context, activityType: OutdoorActivityType, customTypeName: String = "") {
        OutdoorTrackingService.start(context.applicationContext, activityType, customTypeName)
    }

    fun pauseOutdoorTracking(context: Context) {
        OutdoorTrackingService.sendAction(context.applicationContext, OutdoorTrackingService.ACTION_PAUSE)
    }

    fun resumeOutdoorTracking(context: Context) {
        OutdoorTrackingService.sendAction(context.applicationContext, OutdoorTrackingService.ACTION_RESUME)
    }

    fun cancelOutdoorTracking(context: Context) {
        OutdoorTrackingService.sendAction(context.applicationContext, OutdoorTrackingService.ACTION_CANCEL)
        _snackbarMessage.value = "Outdoor tracking cancelled"
    }

    fun finishAndSaveOutdoorTracking(
        context: Context,
        title: String,
        locationLabel: String,
        notes: String,
        linkedGoalId: String?
    ) {
        val current = OutdoorTrackingStateHolder.sessionState.value
        val endMillis = System.currentTimeMillis()
        OutdoorTrackingService.sendAction(context.applicationContext, OutdoorTrackingService.ACTION_FINISH)
        viewModelScope.launch {
            val typeLabel = if (current.activityType == OutdoorActivityType.OTHER_OUTDOOR && current.customTypeName.isNotBlank()) {
                current.customTypeName
            } else {
                current.activityType.label
            }
            repository.saveOutdoorActivity(
                OutdoorActivityRecord(
                    id = "",
                    userId = currentUserId,
                    recordKind = OutdoorRecordKind.GPS_OUTDOOR,
                    activityType = current.activityType,
                    customTypeName = current.customTypeName,
                    title = title.trim().ifBlank { "$typeLabel Session" },
                    startTimeMillis = if (current.startTimeMillis > 0L) current.startTimeMillis else endMillis,
                    endTimeMillis = endMillis,
                    dateEpochDay = LocalDate.now().toEpochDay(),
                    durationSeconds = current.elapsedSeconds,
                    distanceMeters = current.distanceMeters,
                    avgSpeedKmh = current.avgSpeedKmh,
                    avgPaceMinPerKm = current.avgPaceMinPerKm,
                    routePoints = current.routePoints,
                    locationLabel = locationLabel.trim(),
                    notes = notes.trim(),
                    completionStatus = OutdoorCompletionStatus.COMPLETED,
                    linkedGoalId = linkedGoalId
                )
            )
            _snackbarMessage.value = "Outdoor activity saved"
        }
    }

    fun saveExtracurricularActivity(
        existingId: String? = null,
        title: String,
        category: ExtracurricularCategory,
        dateEpochDay: Long,
        durationMinutes: Int,
        locationLabel: String,
        description: String,
        attendanceStatus: AttendanceStatus,
        notes: String,
        linkedGoalId: String?
    ) {
        viewModelScope.launch {
            val prev = existingId?.let { id -> outdoorActivities.value.firstOrNull { it.id == id } }
            val now = System.currentTimeMillis()
            val durationSec = durationMinutes.coerceIn(1, 1440) * 60L
            repository.saveOutdoorActivity(
                OutdoorActivityRecord(
                    id = prev?.id ?: "",
                    userId = currentUserId,
                    recordKind = OutdoorRecordKind.EXTRACURRICULAR,
                    activityType = OutdoorActivityType.OTHER_OUTDOOR,
                    customTypeName = "",
                    title = title.trim().ifBlank { category.label },
                    extracurricularCategory = category,
                    startTimeMillis = prev?.startTimeMillis ?: (now - durationSec * 1000L).coerceAtLeast(0L),
                    endTimeMillis = prev?.endTimeMillis ?: now,
                    dateEpochDay = dateEpochDay,
                    durationSeconds = durationSec,
                    distanceMeters = 0.0,
                    avgSpeedKmh = 0.0,
                    avgPaceMinPerKm = 0.0,
                    routePoints = emptyList(),
                    locationLabel = locationLabel.trim(),
                    description = description.trim(),
                    attendanceStatus = attendanceStatus,
                    notes = notes.trim(),
                    completionStatus = when (attendanceStatus) {
                        AttendanceStatus.MISSED -> OutdoorCompletionStatus.CANCELLED
                        else -> OutdoorCompletionStatus.COMPLETED
                    },
                    linkedGoalId = linkedGoalId,
                    createdAtMillis = prev?.createdAtMillis ?: now
                )
            )
            _snackbarMessage.value = if (prev == null) "Extracurricular activity saved" else "Activity updated"
        }
    }

    fun deleteOutdoorActivity(activityId: String) {
        viewModelScope.launch {
            repository.deleteOutdoorActivity(currentUserId, activityId)
            _snackbarMessage.value = "Activity record deleted"
        }
    }

    fun runOutdoorAiAnalysis() {
        viewModelScope.launch {
            _outdoorAiAnalysisState.value = UiState.Loading
            try {
                val res = aiService.analyseOutdoorActivities(
                    records = outdoorActivities.value,
                    goals = goals.value,
                    profile = userProfile.value
                )
                _outdoorAiAnalysisState.value = UiState.Success(res)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Outdoor AI analysis failed", e)
                _outdoorAiAnalysisState.value = UiState.Error(e.localizedMessage ?: "Unable to analyze outdoor activities right now.")
            }
        }
    }

    fun discoverNearbyPlaces(lat: Double, lng: Double, category: NearbyDiscoveryCategory) {
        viewModelScope.launch {
            _nearbyDiscoveryState.value = UiState.Loading
            try {
                val result = NearbyPlacesHelper.searchNearby(lat, lng, category)
                _nearbyDiscoveryState.value = UiState.Success(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _nearbyDiscoveryState.value = UiState.Error(e.localizedMessage ?: "Nearby search failed.")
            }
        }
    }

    fun clearNearbyDiscovery() {
        _nearbyDiscoveryState.value = UiState.Idle
    }

    override fun onCleared() {
        super.onCleared()
        try {
            activeLiveSession?.stopAudioConversation()
        } catch (_: Exception) {
        }
        activeLiveSession = null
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

    private fun isZaiKeyFormat(raw: String): Boolean =
        raw.trim().matches(Regex("^[0-9a-fA-F]{32}\\.[A-Za-z0-9_\\-]{12,}$"))

    fun setGeminiApiKey(key: String) {
        val trimmed = key.trim()
        viewModelScope.launch {
            if (trimmed.isBlank()) {
                preferences.setGeminiApiKey("")
                preferences.setOpenAiCompatibleApiKey("")
                preferences.setDirectAiProvider(DirectAiProvider.GEMINI)
                _snackbarMessage.value = "API key cleared"
            } else if (isZaiKeyFormat(trimmed)) {
                preferences.setOpenAiCompatibleBaseUrl("https://api.z.ai/api/paas/v4")
                preferences.setOpenAiCompatibleModel("glm-4.5")
                preferences.setOpenAiCompatibleApiKey(trimmed)
                preferences.setDirectAiProvider(DirectAiProvider.OPENAI_COMPATIBLE)
                preferences.setGeminiApiKey("")
                _snackbarMessage.value = "Z.AI API key saved"
            } else {
                preferences.setGeminiApiKey(trimmed)
                preferences.setDirectAiProvider(DirectAiProvider.GEMINI)
                preferences.setOpenAiCompatibleApiKey("")
                _snackbarMessage.value = "Gemini API key saved"
            }
            _coachError.value = null
            _coachErrorIsConfig.value = false
        }
    }

    fun setGeminiModel(model: String) {
        viewModelScope.launch {
            preferences.setGeminiModel(model)
            _snackbarMessage.value = "Gemini model set to $model"
        }
    }

    fun setAiBackendUrl(url: String) {
        val trimmed = url.trim().trimEnd('/')
        if (trimmed.isNotBlank() && !GeminiAiService.isValidBackendUrl(trimmed)) {
            _snackbarMessage.value = "Invalid backend URL. Use HTTPS, or http://10.0.2.2 / LAN IP in debug builds."
            return
        }
        viewModelScope.launch {
            preferences.setAiBackendUrl(trimmed)
            _coachError.value = null
            _coachErrorIsConfig.value = false
            _snackbarMessage.value = if (trimmed.isBlank()) "Backend proxy URL cleared" else "Secure backend URL saved"
        }
    }

    fun testBackendEndpoint(url: String, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val res = aiService.testBackendConnection(url)
            res.onSuccess { msg -> onResult(true, msg) }
            res.onFailure { err -> onResult(false, err.localizedMessage ?: "Backend connection failed") }
        }
    }

    fun clearGeminiApiKey() {
        setGeminiApiKey("")
    }

    fun testGeminiKey(key: String, onResult: (Boolean, String) -> Unit) {
        val trimmed = key.trim()
        viewModelScope.launch {
            val res = when {
                trimmed.isNotBlank() && isZaiKeyFormat(trimmed) ->
                    aiService.testOpenAiCompatibleKey(
                        apiKey = trimmed,
                        baseUrl = "https://api.z.ai/api/paas/v4",
                        model = "glm-4.5"
                    )
                trimmed.isNotBlank() ->
                    aiService.testApiKey(trimmed)
                directAiProvider.value == DirectAiProvider.OPENAI_COMPATIBLE ||
                    (openAiCompatibleKeyHint.value.isNotBlank() && geminiKeyHint.value.isBlank()) ->
                    aiService.testConfiguredOpenAiCompatibleKey()
                else ->
                    aiService.testConfiguredApiKey()
            }
            res.onSuccess { msg -> onResult(true, msg) }
            res.onFailure { err -> onResult(false, err.localizedMessage ?: "AI connection failed") }
        }
    }

    fun setAiBackendProvider(provider: AiBackendProvider) {
        viewModelScope.launch {
            preferences.setAiBackendProvider(provider)
            _coachError.value = null
            _coachErrorIsConfig.value = false
            _snackbarMessage.value = "Backend AI provider set to ${provider.label}"
        }
    }

    fun setDirectAiProvider(provider: DirectAiProvider) {
        viewModelScope.launch {
            preferences.setDirectAiProvider(provider)
            _coachError.value = null
            _coachErrorIsConfig.value = false
            _snackbarMessage.value = "Direct AI provider set to ${provider.label}"
        }
    }

    fun saveOpenAiCompatibleConfig(baseUrl: String, model: String, apiKey: String) {
        val cleanedUrl = baseUrl.trim().trimEnd('/')
        if (cleanedUrl.isNotBlank() && !GeminiAiService.isValidBackendUrl(cleanedUrl)) {
            _snackbarMessage.value = "Invalid endpoint URL. Use HTTPS (e.g. https://api.z.ai/api/paas/v4) or local HTTP in debug builds."
            return
        }
        viewModelScope.launch {
            preferences.setOpenAiCompatibleBaseUrl(cleanedUrl)
            preferences.setOpenAiCompatibleModel(model)
            if (apiKey.isNotBlank()) {
                preferences.setOpenAiCompatibleApiKey(apiKey)
            }
            _coachError.value = null
            _coachErrorIsConfig.value = false
            _snackbarMessage.value = "Z.AI / OpenAI-compatible settings saved"
        }
    }

    fun clearOpenAiCompatibleApiKey() {
        viewModelScope.launch {
            preferences.setOpenAiCompatibleApiKey("")
            _coachError.value = null
            _coachErrorIsConfig.value = false
            _snackbarMessage.value = "OpenAI-compatible API key cleared"
        }
    }

    fun testOpenAiCompatibleKey(
        apiKey: String,
        baseUrl: String,
        model: String,
        onResult: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            val res = if (apiKey.isBlank()) {
                aiService.testConfiguredOpenAiCompatibleKey(baseUrlOverride = baseUrl, modelOverride = model)
            } else {
                aiService.testOpenAiCompatibleKey(apiKey = apiKey, baseUrl = baseUrl, model = model)
            }
            res.onSuccess { msg -> onResult(true, msg) }
            res.onFailure { err -> onResult(false, err.localizedMessage ?: "OpenAI-compatible connection failed") }
        }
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
