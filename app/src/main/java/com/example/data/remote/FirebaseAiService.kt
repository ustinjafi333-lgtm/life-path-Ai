package com.example.data.remote

import android.util.Log
import com.example.domain.analytics.PeriodMetrics
import com.example.domain.model.AiReport
import com.example.domain.model.CoachMessage
import com.example.domain.model.CoachSender
import com.example.domain.model.DailyPlanDraft
import com.example.domain.model.DailyTask
import com.example.domain.model.DraftMilestone
import com.example.domain.model.DraftTask
import com.example.domain.model.Goal
import com.example.domain.model.GoalCategory
import com.example.domain.model.GoalBreakdownDraft
import com.example.domain.model.GoalPrediction
import com.example.domain.model.Milestone
import com.example.domain.model.PerformanceAnalysisResult
import com.example.domain.model.Priority
import com.example.domain.model.RecoveryPlan
import com.example.domain.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

private const val TAG = "FirebaseAiService"
private const val DEFAULT_MODEL_NAME = "gemini-3.8-flash"
private const val AI_TIMEOUT_MS = 60_000L

class FirebaseAiService {

    private val generalModel by lazy {
        Firebase.ai.generativeModel(
            modelName = DEFAULT_MODEL_NAME,
            systemInstruction = content {
                text(
                    "You are LifePath AI, a calm, insightful, evidence-based personal development coach. " +
                        "Never fabricate user activities or historical statistics. Separate measured facts from coaching suggestions. " +
                        "Never provide medical diagnoses, extreme workout plans, restrictive diets, or guaranteed financial outcomes. " +
                        "Encourage realistic, sustainable growth with healthy breaks."
                )
            }
        )
    }

    private val breakdownModel by lazy {
        val taskSchema = Schema.obj(
            properties = mapOf(
                "title" to Schema.string(description = "Actionable task title"),
                "description" to Schema.string(description = "Clear task steps"),
                "plannedMinutes" to Schema.integer(description = "Realistic duration between 15 and 90 minutes"),
                "priority" to Schema.enumeration(listOf("LOW", "MEDIUM", "HIGH", "CRITICAL")),
                "dayOffset" to Schema.integer(description = "Days from today to schedule (0..14)"),
                "scheduledTimeLabel" to Schema.string(description = "Suggested time slot e.g. 09:00 AM")
            )
        )
        val milestoneSchema = Schema.obj(
            properties = mapOf(
                "title" to Schema.string(description = "Milestone title"),
                "description" to Schema.string(description = "What completing this milestone achieves"),
                "targetWeek" to Schema.integer(description = "Target week number starting at 1"),
                "tasks" to Schema.array(items = taskSchema)
            )
        )
        val rootSchema = Schema.obj(
            properties = mapOf(
                "suggestedTimeline" to Schema.string(description = "Realistic timeline summary"),
                "weeklyPlanSummary" to Schema.array(items = Schema.string(description = "Concise week focus")),
                "milestones" to Schema.array(items = milestoneSchema)
            )
        )
        Firebase.ai.generativeModel(
            modelName = DEFAULT_MODEL_NAME,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = rootSchema
            }
        )
    }

    private val dailyPlanModel by lazy {
        val taskSchema = Schema.obj(
            properties = mapOf(
                "title" to Schema.string(),
                "description" to Schema.string(),
                "plannedMinutes" to Schema.integer(),
                "priority" to Schema.enumeration(listOf("LOW", "MEDIUM", "HIGH", "CRITICAL")),
                "scheduledTimeLabel" to Schema.string()
            )
        )
        val schema = Schema.obj(
            properties = mapOf(
                "summary" to Schema.string(description = "Brief rationale respecting available hours and breaks"),
                "tasks" to Schema.array(items = taskSchema)
            )
        )
        Firebase.ai.generativeModel(
            modelName = DEFAULT_MODEL_NAME,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
            }
        )
    }

    private val analysisModel by lazy {
        val schema = Schema.obj(
            properties = mapOf(
                "strengths" to Schema.array(items = Schema.string()),
                "improvementAreas" to Schema.array(items = Schema.string()),
                "productivityPatterns" to Schema.array(items = Schema.string()),
                "recommendations" to Schema.array(items = Schema.string())
            )
        )
        Firebase.ai.generativeModel(
            modelName = DEFAULT_MODEL_NAME,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
            }
        )
    }

    private val reportModel by lazy {
        val schema = Schema.obj(
            properties = mapOf(
                "summary" to Schema.string(),
                "strengths" to Schema.array(items = Schema.string()),
                "improvements" to Schema.array(items = Schema.string()),
                "obstacles" to Schema.array(items = Schema.string()),
                "recommendations" to Schema.array(items = Schema.string()),
                "nextPeriodPlan" to Schema.string()
            )
        )
        Firebase.ai.generativeModel(
            modelName = DEFAULT_MODEL_NAME,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
            }
        )
    }

    private val recoveryModel by lazy {
        val taskSchema = Schema.obj(
            properties = mapOf(
                "title" to Schema.string(),
                "description" to Schema.string(),
                "plannedMinutes" to Schema.integer(),
                "priority" to Schema.enumeration(listOf("LOW", "MEDIUM", "HIGH", "CRITICAL")),
                "dayOffset" to Schema.integer(),
                "scheduledTimeLabel" to Schema.string()
            )
        )
        val schema = Schema.obj(
            properties = mapOf(
                "explanation" to Schema.string(description = "Supportive non-judgmental explanation of why this lighter schedule helps"),
                "adjustedTasks" to Schema.array(items = taskSchema)
            )
        )
        Firebase.ai.generativeModel(
            modelName = DEFAULT_MODEL_NAME,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
            }
        )
    }

    private val predictionNotesModel by lazy {
        val schema = Schema.obj(
            properties = mapOf(
                "potentialProblems" to Schema.array(items = Schema.string()),
                "suggestedAdjustments" to Schema.array(items = Schema.string())
            )
        )
        Firebase.ai.generativeModel(
            modelName = DEFAULT_MODEL_NAME,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
            }
        )
    }

    // 1. AI Goal Breakdown Engine
    suspend fun breakdownGoal(
        goalId: String?,
        goalTitle: String,
        goalDescription: String,
        category: GoalCategory,
        priority: Priority,
        targetDateEpochDay: Long,
        profile: UserProfile?
    ): GoalBreakdownDraft {
        val daysUntilTarget = (targetDateEpochDay - LocalDate.now().toEpochDay()).coerceAtLeast(7L)
        val prompt = buildString {
            appendLine("Create a realistic, structured personal development roadmap for this goal:")
            appendLine("Title: $goalTitle")
            appendLine("Description: ${goalDescription.ifBlank { "No extra description provided." }}")
            appendLine("Category: ${category.label}")
            appendLine("Priority: ${priority.label}")
            appendLine("Target timeframe: $daysUntilTarget days from today.")
            if (profile != null) {
                appendLine("User available daily hours: ${profile.availableDailyHours}")
                appendLine("Preferred time of day: ${profile.preferredTimeOfDay.label}")
                if (profile.currentSkills.isNotBlank()) appendLine("Existing skills: ${profile.currentSkills}")
                if (profile.challenges.isNotBlank()) appendLine("Known challenges: ${profile.challenges}")
            }
            appendLine("Generate 3 to 5 logical milestones ordered by dependency, each with 2 to 3 manageable daily tasks (15-60 min each) and a concise weeklyPlanSummary.")
        }

        val jsonText = executeWithTimeout("breakdownGoal") {
            breakdownModel.generateContent(prompt).text
        }
        val json = JSONObject(jsonText)
        val timeline = json.optString("suggestedTimeline", "Structured $daysUntilTarget-day roadmap")
        val weeklyPlan = json.optJSONArray("weeklyPlanSummary").toStringList()
        val milestonesArr = json.optJSONArray("milestones") ?: JSONArray()

        val milestones = (0 until milestonesArr.length()).map { idx ->
            val mObj = milestonesArr.getJSONObject(idx)
            val tasksArr = mObj.optJSONArray("tasks") ?: JSONArray()
            val tasks = (0 until tasksArr.length()).map { tIdx ->
                val tObj = tasksArr.getJSONObject(tIdx)
                DraftTask(
                    id = UUID.randomUUID().toString().replace("-", ""),
                    title = tObj.optString("title", "Action step ${tIdx + 1}").take(150),
                    description = tObj.optString("description", "").take(700),
                    plannedMinutes = tObj.optInt("plannedMinutes", 30).coerceIn(10, 180),
                    priority = Priority.fromName(tObj.optString("priority")),
                    dayOffset = tObj.optInt("dayOffset", idx * 2 + tIdx).coerceIn(0, 30),
                    scheduledTimeLabel = tObj.optString("scheduledTimeLabel", "09:00 AM").take(24)
                )
            }
            DraftMilestone(
                id = UUID.randomUUID().toString().replace("-", ""),
                title = mObj.optString("title", "Milestone ${idx + 1}").take(130),
                description = mObj.optString("description", "").take(550),
                targetWeek = mObj.optInt("targetWeek", idx + 1).coerceAtLeast(1),
                tasks = tasks
            )
        }

        return GoalBreakdownDraft(
            goalId = goalId,
            goalTitle = goalTitle,
            goalDescription = goalDescription,
            category = category,
            priority = priority,
            targetDateEpochDay = targetDateEpochDay,
            suggestedTimeline = timeline,
            weeklyPlanSummary = weeklyPlan,
            milestones = milestones
        )
    }

    // 2. Intelligent Daily Plan Generator
    suspend fun generateDailyPlan(
        dateEpochDay: Long,
        activeGoals: List<Goal>,
        existingTasks: List<DailyTask>,
        profile: UserProfile?
    ): DailyPlanDraft {
        val availableHours = profile?.availableDailyHours ?: 2.0
        val prefTime = profile?.preferredTimeOfDay?.label ?: "Morning"
        val prompt = buildString {
            appendLine("Create a realistic, sustainable daily schedule for ${LocalDate.ofEpochDay(dateEpochDay)}.")
            appendLine("User available time: $availableHours hours. Preferred time: $prefTime. Leave breathing room for breaks.")
            appendLine("Active goals:")
            if (activeGoals.isEmpty()) {
                appendLine("- General personal growth & daily organization")
            } else {
                activeGoals.take(6).forEach {
                    appendLine("- ${it.title} (${it.category.label}, Priority: ${it.priority.label}, Progress: ${it.completionPercent}%)")
                }
            }
            if (existingTasks.isNotEmpty()) {
                appendLine("Already scheduled today (do not duplicate):")
                existingTasks.take(8).forEach { appendLine("- ${it.title} (${it.plannedMinutes}m)") }
            }
            appendLine("Generate 3 to 5 balanced tasks fitting comfortably within ${(availableHours * 60).toInt()} minutes total.")
        }

        val jsonText = executeWithTimeout("generateDailyPlan") {
            dailyPlanModel.generateContent(prompt).text
        }
        val json = JSONObject(jsonText)
        val summary = json.optString("summary", "Balanced daily action plan tailored to your active goals.")
        val tasksArr = json.optJSONArray("tasks") ?: JSONArray()
        val tasks = (0 until tasksArr.length()).map { i ->
            val obj = tasksArr.getJSONObject(i)
            DraftTask(
                id = UUID.randomUUID().toString().replace("-", ""),
                title = obj.optString("title", "Focus task ${i + 1}").take(150),
                description = obj.optString("description", "").take(700),
                plannedMinutes = obj.optInt("plannedMinutes", 30).coerceIn(10, 120),
                priority = Priority.fromName(obj.optString("priority")),
                dayOffset = 0,
                scheduledTimeLabel = obj.optString("scheduledTimeLabel", "09:00 AM").take(24)
            )
        }
        return DailyPlanDraft(dateEpochDay = dateEpochDay, summary = summary, tasks = tasks)
    }

    // 3. AI Behaviour & Performance Analysis
    suspend fun analysePerformance(
        metrics: PeriodMetrics,
        goals: List<Goal>,
        profile: UserProfile?
    ): PerformanceAnalysisResult {
        if (metrics.totalPlanned == 0 && metrics.totalFocusMinutes == 0) {
            return PerformanceAnalysisResult(
                periodDays = metrics.periodDays,
                hasSufficientData = false,
                measuredCompletionRate = 0,
                measuredCompleted = 0,
                measuredPending = 0,
                measuredSkipped = 0,
                measuredFocusMinutes = 0,
                strengths = emptyList(),
                improvementAreas = emptyList(),
                productivityPatterns = emptyList(),
                recommendations = listOf("Log tasks or focus sessions to unlock AI performance analysis based on your real history.")
            )
        }

        val prompt = buildString {
            appendLine("Analyze this user's measured ${metrics.periodDays}-day historical performance without inventing any data:")
            appendLine("Measured Facts:")
            appendLine("- Planned tasks: ${metrics.totalPlanned}, Completed: ${metrics.completedCount}, Pending: ${metrics.pendingCount}, Skipped: ${metrics.skippedCount}")
            appendLine("- Completion rate: ${metrics.completionRate}%")
            appendLine("- Active days: ${metrics.activeDaysCount} / ${metrics.periodDays}")
            appendLine("- Focus minutes logged: ${metrics.totalFocusMinutes}, Distraction minutes logged: ${metrics.totalDistractionMinutes}")
            appendLine("- Active goals (${goals.size}): ${goals.take(5).joinToString { "${it.title} (${it.completionPercent}%)" }}")
            if (profile != null) appendLine("- Coaching tone: ${profile.aiTone.label}")
            appendLine("Return 2-4 concise strengths, improvementAreas, productivityPatterns, and realistic supportive recommendations.")
        }

        val jsonText = executeWithTimeout("analysePerformance") {
            analysisModel.generateContent(prompt).text
        }
        val json = JSONObject(jsonText)
        return PerformanceAnalysisResult(
            periodDays = metrics.periodDays,
            hasSufficientData = true,
            measuredCompletionRate = metrics.completionRate,
            measuredCompleted = metrics.completedCount,
            measuredPending = metrics.pendingCount,
            measuredSkipped = metrics.skippedCount,
            measuredFocusMinutes = metrics.totalFocusMinutes,
            strengths = json.optJSONArray("strengths").toStringList(6),
            improvementAreas = json.optJSONArray("improvementAreas").toStringList(6),
            productivityPatterns = json.optJSONArray("productivityPatterns").toStringList(6),
            recommendations = json.optJSONArray("recommendations").toStringList(6)
        )
    }

    // 4. Personal AI Coach Streaming Chat (grounded in user history)
    fun streamCoachChat(
        userMessage: String,
        history: List<CoachMessage>,
        contextSummary: String
    ): Flow<String> = flow {
        val chatHistory = history.takeLast(12).map { msg ->
            content(if (msg.sender == CoachSender.USER) "user" else "model") {
                text(msg.content)
            }
        }
        val groundedPrompt = buildString {
            appendLine("[AUTHORITATIVE USER DATA CONTEXT — DO NOT INVENT FACTS OUTSIDE THIS]")
            appendLine(contextSummary)
            appendLine("[END CONTEXT]")
            appendLine("User question: $userMessage")
        }

        val chat = generalModel.startChat(history = chatHistory)
        val accumulated = StringBuilder()
        try {
            withTimeout(AI_TIMEOUT_MS) {
                chat.sendMessageStream(groundedPrompt).collect { chunk ->
                    val piece = chunk.text.orEmpty()
                    if (piece.isNotEmpty()) {
                        accumulated.append(piece)
                        emit(accumulated.toString())
                    }
                }
            }
            if (accumulated.isBlank()) {
                throw IllegalStateException("AI Coach returned an empty response.")
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "streamCoachChat timed out", e)
            throw IllegalStateException("AI Coach timed out after 60 seconds. Please try again.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "streamCoachChat failed", e)
            throw e
        }
    }

    // 5. Automated 7/10/30-Day Report Generation
    suspend fun generateReport(
        userId: String,
        metrics: PeriodMetrics,
        goals: List<Goal>
    ): AiReport {
        val prompt = buildString {
            appendLine("Generate a factual, supportive ${metrics.periodDays}-day personal development report.")
            appendLine("Measured records ONLY (never invent numbers):")
            appendLine("- Completion rate: ${metrics.completionRate}% (${metrics.completedCount} completed, ${metrics.pendingCount} pending, ${metrics.skippedCount} skipped out of ${metrics.totalPlanned} planned)")
            appendLine("- Focus minutes: ${metrics.totalFocusMinutes}, Distraction minutes: ${metrics.totalDistractionMinutes}, Active days: ${metrics.activeDaysCount}")
            appendLine("- Goals: ${goals.take(6).joinToString { "${it.title}: ${it.completionPercent}% (${it.status.label})" }}")
            appendLine("Provide summary, strengths (max 4), improvements (max 4), obstacles (max 4), recommendations (max 4), and nextPeriodPlan.")
        }

        val jsonText = executeWithTimeout("generateReport") {
            reportModel.generateContent(prompt).text
        }
        val json = JSONObject(jsonText)
        val now = System.currentTimeMillis()
        return AiReport(
            id = "rep_${UUID.randomUUID().toString().replace("-", "").take(16)}",
            userId = userId,
            periodDays = metrics.periodDays,
            title = "${metrics.periodDays}-Day Development Report",
            summary = json.optString("summary", "Summary based on your recorded ${metrics.periodDays}-day activity.").take(2400),
            completionRate = metrics.completionRate,
            completedCount = metrics.completedCount,
            pendingCount = metrics.pendingCount,
            skippedCount = metrics.skippedCount,
            totalFocusMinutes = metrics.totalFocusMinutes,
            strengths = json.optJSONArray("strengths").toStringList(8),
            improvements = json.optJSONArray("improvements").toStringList(8),
            obstacles = json.optJSONArray("obstacles").toStringList(8),
            recommendations = json.optJSONArray("recommendations").toStringList(8),
            nextPeriodPlan = json.optString("nextPeriodPlan", "Continue steady daily steps on your top priority goal.").take(1900),
            createdAtMillis = now,
            updatedAtMillis = now
        )
    }

    // 6. Enrich Statistical Goal Prediction with AI Coaching Adjustments
    suspend fun enrichGoalPrediction(
        goal: Goal,
        milestones: List<Milestone>,
        tasks: List<DailyTask>,
        basePrediction: GoalPrediction
    ): GoalPrediction {
        if (!basePrediction.hasSufficientData) return basePrediction
        val prompt = buildString {
            appendLine("Review this statistical goal forecast and suggest 2-3 practical adjustments (estimates only, no guarantees):")
            appendLine("Goal: ${goal.title} (${goal.category.label}), Current progress: ${basePrediction.currentProgressPercent}%, Expected: ${basePrediction.expectedProgressPercent}%")
            appendLine("On track: ${basePrediction.onTrack}, Estimated completion: ${basePrediction.estimatedCompletionDateLabel}, Remaining tasks: ${basePrediction.remainingTasksCount}")
            appendLine("Milestones completed: ${milestones.count { it.completed }}/${milestones.size}, Tasks total: ${tasks.size}")
        }
        val jsonText = executeWithTimeout("enrichGoalPrediction") {
            predictionNotesModel.generateContent(prompt).text
        }
        val json = JSONObject(jsonText)
        val problems = json.optJSONArray("potentialProblems").toStringList(5)
        val adjustments = json.optJSONArray("suggestedAdjustments").toStringList(5)
        return basePrediction.copy(
            potentialProblems = problems.ifEmpty { basePrediction.potentialProblems },
            suggestedAdjustments = adjustments.ifEmpty { basePrediction.suggestedAdjustments }
        )
    }

    // 7. Smart Recovery Engine
    suspend fun suggestRecovery(
        goal: Goal?,
        missedTasks: List<DailyTask>,
        userContext: String,
        profile: UserProfile?
    ): RecoveryPlan {
        val prompt = buildString {
            appendLine("The user missed or skipped ${missedTasks.size} recent task(s). Design a gentle, realistic recovery plan without blame.")
            if (goal != null) appendLine("Related goal: ${goal.title}")
            appendLine("Missed/skipped tasks:")
            missedTasks.take(6).forEach { appendLine("- ${it.title} (${it.plannedMinutes}m, Priority: ${it.priority.label})") }
            if (userContext.isNotBlank()) appendLine("User context: $userContext")
            appendLine("Available daily hours: ${profile?.availableDailyHours ?: 2.0}")
            appendLine("Return a supportive explanation and 2-4 smaller, realistic rescheduled tasks over the next 1-5 days.")
        }
        val jsonText = executeWithTimeout("suggestRecovery") {
            recoveryModel.generateContent(prompt).text
        }
        val json = JSONObject(jsonText)
        val explanation = json.optString(
            "explanation",
            "Let's lighten the load with smaller, focused blocks so you can rebuild momentum sustainably."
        )
        val arr = json.optJSONArray("adjustedTasks") ?: JSONArray()
        val adjusted = (0 until arr.length()).map { i ->
            val obj = arr.getJSONObject(i)
            DraftTask(
                id = UUID.randomUUID().toString().replace("-", ""),
                title = obj.optString("title", "Recovery step ${i + 1}").take(150),
                description = obj.optString("description", "").take(700),
                plannedMinutes = obj.optInt("plannedMinutes", 20).coerceIn(10, 60),
                priority = Priority.fromName(obj.optString("priority")),
                dayOffset = obj.optInt("dayOffset", i).coerceIn(0, 7),
                scheduledTimeLabel = obj.optString("scheduledTimeLabel", "09:30 AM").take(24)
            )
        }
        return RecoveryPlan(
            goalId = goal?.id,
            goalTitle = goal?.title ?: "Daily Planner Recovery",
            missedCount = missedTasks.size,
            explanation = explanation,
            adjustedTasks = adjusted
        )
    }

    // Home Dashboard Daily Insight
    suspend fun generateDailyInsight(contextSummary: String): String {
        val prompt = buildString {
            appendLine("In 2 short, warm, actionable sentences (max 240 characters), give today's personalized development insight strictly based on this user data:")
            appendLine(contextSummary)
        }
        return executeWithTimeout("generateDailyInsight") {
            generalModel.generateContent(prompt).text
        }.trim()
    }

    private suspend fun executeWithTimeout(operation: String, block: suspend () -> String?): String {
        return try {
            val result = withTimeout(AI_TIMEOUT_MS) { block() }
            if (result.isNullOrBlank()) {
                throw IllegalStateException("AI model returned an empty response for $operation.")
            }
            result
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "$operation timed out", e)
            throw IllegalStateException("AI request timed out after 60 seconds. Please check your connection and try again.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "$operation failed", e)
            throw e
        }
    }

    private fun JSONArray?.toStringList(maxCount: Int = 10): List<String> {
        if (this == null) return emptyList()
        return (0 until minOf(length(), maxCount))
            .map { optString(it).trim() }
            .filter { it.isNotBlank() }
    }
}
