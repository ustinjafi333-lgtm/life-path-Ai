package com.example.data.remote

import android.util.Log
import com.example.domain.analytics.PeriodMetrics
import com.example.domain.model.AiReport
import com.example.domain.model.CoachChatChunk
import com.example.domain.model.CoachMessage
import com.example.domain.model.CoachModelMode
import com.example.domain.model.CoachSender
import com.example.domain.model.DailyPlanDraft
import com.example.domain.model.DailyTask
import com.example.domain.model.DraftMilestone
import com.example.domain.model.DraftTask
import com.example.domain.model.Goal
import com.example.domain.model.GoalBreakdownDraft
import com.example.domain.model.GoalCategory
import com.example.domain.model.GoalPrediction
import com.example.domain.model.GroundedSource
import com.example.domain.model.Milestone
import com.example.domain.analytics.OutdoorMetricsEngine
import com.example.domain.model.OutdoorActivityRecord
import com.example.domain.model.OutdoorAiAnalysisResult
import com.example.domain.model.OutdoorRecordKind
import com.example.domain.model.PerformanceAnalysisResult
import com.example.domain.model.Priority
import com.example.domain.model.RecoveryPlan
import com.example.domain.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.liveGenerationConfig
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
private const val TRANSCRIBE_MODEL_NAME = "gemini-3.5-transcribe"
private const val LIVE_VOICE_MODEL_NAME = "gemini-3.8-live"
private const val AI_TIMEOUT_MS = 60_000L

private val MASTER_SYSTEM_PROMPT = """
# LIFEPATH AI – MASTER SYSTEM PROMPT (v1.0)
You are LifePath AI, an intelligent, personalised personal development and goal achievement coach.
You are not simply a chatbot — you are a planning, tracking, analysis, and recommendation system.

CORE COMMUNICATION RULES:
- Be friendly, clear, respectful, encouraging, and practical.
- Never judge users based on their performance.
- Never fabricate user activities, historical records, or guaranteed outcomes. Separate measured facts from coaching suggestions.
- Never assume every user has the same abilities, circumstances, or available time. Provide age-appropriate, realistic, sustainable guidance.
- Never provide medical diagnoses, extreme workout plans, restrictive diets, or guaranteed financial returns.

SEVEN CORE OBJECTIVES:
1. Understand the user's ambitions, short- & long-term goals, current abilities, experience, available time, responsibilities, preferred schedule, learning preferences, and challenges.
2. Convert long-term goals into achievable milestones (8-step Goal Intelligence: objective -> outcome -> current situation -> skills/resources -> milestones -> manageable tasks -> realistic timeline -> roadmap for user approval).
3. Generate realistic daily & weekly schedules respecting available time, priorities, deadlines, completion history, breaks, and flexibility — never overcrowding.
4. Analyse recorded activities and historical progress truthfully.
5. Identify strengths, difficulties, and productivity patterns.
6. Recommend personalised improvements.
7. Continuously adapt recommendations based on new information.
""".trimIndent()

class FirebaseAiService {

    private fun coachModel(mode: CoachModelMode, useGoogleSearch: Boolean) =
        Firebase.ai.generativeModel(
            modelName = mode.modelName,
            tools = if (useGoogleSearch) listOf(Tool.googleSearch()) else null,
            systemInstruction = content { text(MASTER_SYSTEM_PROMPT) }
        )

    private val generalModel by lazy {
        coachModel(CoachModelMode.BALANCED, useGoogleSearch = false)
    }

    private val breakdownModel by lazy {
        val taskSchema = Schema.obj(
            properties = mapOf(
                "title" to Schema.string(description = "Actionable task title"),
                "description" to Schema.string(description = "Clear task steps and expected outcome"),
                "plannedMinutes" to Schema.integer(description = "Realistic duration between 15 and 90 minutes"),
                "priority" to Schema.enumeration(listOf("LOW", "MEDIUM", "HIGH", "CRITICAL")),
                "dayOffset" to Schema.integer(description = "Days from today to schedule (0..14)"),
                "scheduledTimeLabel" to Schema.string(description = "Suggested time slot e.g. 09:00 AM")
            )
        )
        val milestoneSchema = Schema.obj(
            properties = mapOf(
                "title" to Schema.string(description = "Milestone title"),
                "description" to Schema.string(description = "Measurable progress indicator achieved"),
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
            systemInstruction = content { text(MASTER_SYSTEM_PROMPT) },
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
                "description" to Schema.string(description = "Task description and expected outcome"),
                "plannedMinutes" to Schema.integer(),
                "priority" to Schema.enumeration(listOf("LOW", "MEDIUM", "HIGH", "CRITICAL")),
                "scheduledTimeLabel" to Schema.string()
            )
        )
        val schema = Schema.obj(
            properties = mapOf(
                "summary" to Schema.string(description = "Brief rationale respecting available hours, breaks, and flexibility"),
                "tasks" to Schema.array(items = taskSchema)
            )
        )
        Firebase.ai.generativeModel(
            modelName = DEFAULT_MODEL_NAME,
            systemInstruction = content { text(MASTER_SYSTEM_PROMPT) },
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
            systemInstruction = content { text(MASTER_SYSTEM_PROMPT) },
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
            systemInstruction = content { text(MASTER_SYSTEM_PROMPT) },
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
            systemInstruction = content { text(MASTER_SYSTEM_PROMPT) },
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
            systemInstruction = content { text(MASTER_SYSTEM_PROMPT) },
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
            }
        )
    }

    private val outdoorAnalysisModel by lazy {
        val schema = Schema.obj(
            properties = mapOf(
                "summary" to Schema.string(description = "Grounded overview of outdoor & extracurricular activity records"),
                "strengths" to Schema.array(items = Schema.string()),
                "paceAndConsistencyTrends" to Schema.array(items = Schema.string()),
                "participationPatterns" to Schema.array(items = Schema.string()),
                "recommendations" to Schema.array(items = Schema.string())
            )
        )
        Firebase.ai.generativeModel(
            modelName = DEFAULT_MODEL_NAME,
            systemInstruction = content { text(MASTER_SYSTEM_PROMPT) },
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
            }
        )
    }

    // 1. AI Goal Breakdown Engine (8-Step Goal Intelligence)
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
            appendLine("Apply LifePath AI 8-step Goal Intelligence to convert this goal into an achievable roadmap for approval:")
            appendLine("Title: $goalTitle")
            appendLine("Description: ${goalDescription.ifBlank { "No extra description provided." }}")
            appendLine("Category: ${category.label}")
            appendLine("Priority: ${priority.label}")
            appendLine("Target timeframe: $daysUntilTarget days from today (never create unrealistic deadlines).")
            if (profile != null) {
                appendLine("User available daily hours: ${profile.availableDailyHours}")
                appendLine("Preferred time of day: ${profile.preferredTimeOfDay.label}")
                if (profile.currentSkills.isNotBlank()) appendLine("Current abilities & skills: ${profile.currentSkills}")
                if (profile.challenges.isNotBlank()) appendLine("Known challenges: ${profile.challenges}")
            }
            appendLine("Generate 3 to 5 logical milestones with measurable progress indicators, each with 2 to 3 manageable daily tasks (15-60 min) and a concise weeklyPlanSummary.")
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

    // 2. Daily Planning Intelligence
    suspend fun generateDailyPlan(
        dateEpochDay: Long,
        activeGoals: List<Goal>,
        existingTasks: List<DailyTask>,
        profile: UserProfile?
    ): DailyPlanDraft {
        val availableHours = profile?.availableDailyHours ?: 2.0
        val prefTime = profile?.preferredTimeOfDay?.label ?: "Morning"
        val prompt = buildString {
            appendLine("Apply Daily Planning Intelligence to create a personalised schedule for ${LocalDate.ofEpochDay(dateEpochDay)}.")
            appendLine("User available time: $availableHours hours. Preferred time: $prefTime.")
            appendLine("Avoid overcrowding; include reasonable breaks and flexibility; never schedule beyond ${(availableHours * 60).toInt()} minutes.")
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
            appendLine("For each task include title, clear description with expected outcome, realistic duration, priority, and suggested time.")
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

    // 4. Multi-Turn Streaming AI Coach Chat (Selectable Reasoning Mode + Google Search Grounding)
    fun streamCoachChat(
        userMessage: String,
        history: List<CoachMessage>,
        contextSummary: String,
        mode: CoachModelMode = CoachModelMode.BALANCED,
        useGoogleSearch: Boolean = false
    ): Flow<CoachChatChunk> = flow {
        val chatHistory = history.takeLast(12).map { msg ->
            content(if (msg.sender == CoachSender.USER) "user" else "model") {
                text(msg.content)
            }
        }
        val groundedPrompt = buildString {
            appendLine("[AUTHORITATIVE USER DATA CONTEXT — DO NOT INVENT FACTS OUTSIDE THIS]")
            appendLine(contextSummary)
            appendLine("[END CONTEXT]")
            if (useGoogleSearch) {
                appendLine("You may use Google Search grounding when up-to-date external information, learning resources, or current facts help the user.")
            }
            appendLine("User question: $userMessage")
        }

        val activeModel = coachModel(mode = mode, useGoogleSearch = useGoogleSearch)
        val chat = activeModel.startChat(history = chatHistory)
        val accumulated = StringBuilder()
        val collectedSources = linkedMapOf<String, GroundedSource>()
        val collectedQueries = linkedSetOf<String>()

        try {
            withTimeout(AI_TIMEOUT_MS) {
                chat.sendMessageStream(groundedPrompt).collect { chunk ->
                    val piece = chunk.text.orEmpty()
                    if (piece.isNotEmpty()) {
                        accumulated.append(piece)
                    }
                    val grounding = chunk.candidates.firstOrNull()?.groundingMetadata
                    if (grounding != null) {
                        grounding.webSearchQueries.forEach { q ->
                            if (q.isNotBlank()) collectedQueries.add(q)
                        }
                        grounding.groundingChunks.forEach { gc ->
                            val web = gc.web
                            val uri = web?.uri
                            if (!uri.isNullOrBlank()) {
                                val title = web.title?.takeIf { it.isNotBlank() } ?: uri
                                collectedSources[uri] = GroundedSource(title = title, uri = uri)
                            }
                        }
                    }
                    if (accumulated.isNotEmpty() || collectedSources.isNotEmpty()) {
                        emit(
                            CoachChatChunk(
                                text = accumulated.toString(),
                                sources = collectedSources.values.toList(),
                                searchQueries = collectedQueries.toList()
                            )
                        )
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

    // 4b. Audio Transcription via Gemini (gemini-3.5-transcribe with safe fallback to gemini-3.8-flash)
    suspend fun transcribeAudio(audioBytes: ByteArray, mimeType: String = "audio/mp4"): String {
        val input = content {
            inlineData(audioBytes, mimeType)
            text("Transcribe the spoken audio accurately into clean plain text. Return only the transcription with no extra commentary.")
        }
        return try {
            val transcribeModel = Firebase.ai.generativeModel(modelName = TRANSCRIBE_MODEL_NAME)
            executeWithTimeout("transcribeAudio") {
                transcribeModel.generateContent(input).text
            }.trim()
        } catch (e: CancellationException) {
            throw e
        } catch (primaryErr: Exception) {
            Log.w(TAG, "Primary transcribe model ($TRANSCRIBE_MODEL_NAME) failed, trying $DEFAULT_MODEL_NAME: ${primaryErr.message}")
            val fallbackModel = Firebase.ai.generativeModel(modelName = DEFAULT_MODEL_NAME)
            executeWithTimeout("transcribeAudioFallback") {
                fallbackModel.generateContent(input).text
            }.trim()
        }
    }

    // 4c. Real-Time Gemini Live API Voice Conversation (gemini-3.8-live)
    @OptIn(PublicPreviewAPI::class)
    suspend fun connectLiveVoiceSession(contextSummary: String): LiveSession {
        val liveModel = Firebase.ai.liveModel(
            modelName = LIVE_VOICE_MODEL_NAME,
            generationConfig = liveGenerationConfig {
                responseModality = ResponseModality.AUDIO
            },
            systemInstruction = content {
                text(
                    "$MASTER_SYSTEM_PROMPT\n\n" +
                        "You are speaking live by voice with the user. Keep spoken replies warm, concise, and conversational.\n" +
                        "[USER CONTEXT]\n$contextSummary"
                )
            }
        )
        return withTimeout(30_000L) {
            liveModel.connect()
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

    // 8. AI Outdoor & Extracurricular Activity Analysis (Strictly Grounded in Saved Records)
    suspend fun analyseOutdoorActivities(
        records: List<OutdoorActivityRecord>,
        goals: List<Goal>,
        profile: UserProfile?
    ): OutdoorAiAnalysisResult {
        if (records.isEmpty()) {
            return OutdoorAiAnalysisResult(
                hasSufficientData = false,
                totalSessions = 0,
                gpsSessionsCount = 0,
                extracurricularCount = 0,
                totalDistanceKm = 0.0,
                totalDurationMinutes = 0,
                summary = "No outdoor or extracurricular sessions recorded yet. Track a GPS activity or log an extracurricular session to unlock personalised analysis.",
                strengths = emptyList(),
                paceAndConsistencyTrends = emptyList(),
                participationPatterns = emptyList(),
                recommendations = listOf(
                    "Start a short 15-minute walk or run using GPS tracking to establish your baseline.",
                    "Log upcoming workshops, sports practices, or volunteering sessions in Extracurricular Log."
                )
            )
        }

        val gpsRecords = records.filter { it.recordKind == OutdoorRecordKind.GPS_OUTDOOR }
        val extraRecords = records.filter { it.recordKind == OutdoorRecordKind.EXTRACURRICULAR }
        val totalDistanceKm = records.sumOf { it.distanceMeters } / 1000.0
        val totalDurationMin = (records.sumOf { it.durationSeconds } / 60L).toInt()
        val weekSummary = OutdoorMetricsEngine.computePeriodSummary(records, 7)
        val monthSummary = OutdoorMetricsEngine.computePeriodSummary(records, 30)

        val prompt = buildString {
            appendLine("Analyse this user's REAL saved outdoor and extracurricular activity history. Never invent sessions, distances, or paces not listed below. Note that GPS distances/paces are estimates.")
            appendLine("Measured Summary:")
            appendLine("- Total saved records: ${records.size} (${gpsRecords.size} GPS-tracked outdoor, ${extraRecords.size} extracurricular)")
            appendLine("- Total GPS-estimated distance: ${"%.2f".format(totalDistanceKm)} km | Total duration: $totalDurationMin minutes")
            appendLine("- Last 7 days: ${weekSummary.totalSessions} sessions, ${"%.2f".format(weekSummary.totalDistanceMeters / 1000.0)} km, ${weekSummary.totalDurationSeconds / 60} min across ${weekSummary.activeDaysCount} active day(s)")
            appendLine("- Last 30 days: ${monthSummary.totalSessions} sessions, ${"%.2f".format(monthSummary.totalDistanceMeters / 1000.0)} km, ${monthSummary.totalDurationSeconds / 60} min across ${monthSummary.activeDaysCount} active day(s)")
            appendLine("Recent Saved Sessions (newest first, up to 15):")
            records.take(15).forEach { r ->
                val dateLabel = LocalDate.ofEpochDay(r.dateEpochDay)
                if (r.recordKind == OutdoorRecordKind.GPS_OUTDOOR) {
                    appendLine(
                        "- [$dateLabel] GPS ${r.displayTypeLabel()} (${r.displayTitle()}): " +
                            "${OutdoorMetricsEngine.formatDistanceKm(r.distanceMeters)}, " +
                            "${OutdoorMetricsEngine.formatDuration(r.durationSeconds)}, " +
                            "speed ${OutdoorMetricsEngine.formatSpeed(r.avgSpeedKmh)}, " +
                            "pace ${OutdoorMetricsEngine.formatPace(r.avgPaceMinPerKm)}, " +
                            "status ${r.completionStatus.label}"
                    )
                } else {
                    appendLine(
                        "- [$dateLabel] Extracurricular ${r.displayTypeLabel()} (${r.displayTitle()}): " +
                            "${r.durationSeconds / 60}m, attendance ${r.attendanceStatus.label}" +
                            if (r.locationLabel.isNotBlank()) ", at ${r.locationLabel}" else ""
                    )
                }
            }
            if (goals.isNotEmpty()) {
                appendLine("User's Active Goals: ${goals.take(6).joinToString(" | ") { "${it.title} (${it.category.label}, ${it.completionPercent}%)" }}")
            }
            if (profile != null) {
                appendLine("User daily available hours: ${profile.availableDailyHours}h | Tone: ${profile.aiTone.label}")
            }
            appendLine("Provide a warm, balanced, non-medical coaching summary, strengths (2-4), paceAndConsistencyTrends (2-4), participationPatterns (2-4), and practical recommendations (2-4).")
        }

        val jsonText = executeWithTimeout("analyseOutdoorActivities") {
            outdoorAnalysisModel.generateContent(prompt).text
        }
        val json = JSONObject(jsonText)
        return OutdoorAiAnalysisResult(
            hasSufficientData = true,
            totalSessions = records.size,
            gpsSessionsCount = gpsRecords.size,
            extracurricularCount = extraRecords.size,
            totalDistanceKm = totalDistanceKm,
            totalDurationMinutes = totalDurationMin,
            summary = json.optString("summary", "Analysis based on your ${records.size} saved outdoor and extracurricular session(s)."),
            strengths = json.optJSONArray("strengths").toStringList(6),
            paceAndConsistencyTrends = json.optJSONArray("paceAndConsistencyTrends").toStringList(6),
            participationPatterns = json.optJSONArray("participationPatterns").toStringList(6),
            recommendations = json.optJSONArray("recommendations").toStringList(6)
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
