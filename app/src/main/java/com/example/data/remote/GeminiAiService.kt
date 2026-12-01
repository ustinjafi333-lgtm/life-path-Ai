package com.example.data.remote

import android.util.Base64
import android.util.Log
import com.example.BuildConfig
import com.example.data.ai.security.AndroidKeystoreSecretStore
import com.example.data.ai.security.LogRedactor
import com.example.data.local.PreferencesManager
import com.example.domain.analytics.PeriodMetrics
import com.example.domain.model.AiBackendProvider
import com.example.domain.model.AiReport
import com.example.domain.model.CoachChatChunk
import com.example.domain.model.CoachMessage
import com.example.domain.model.CoachModelMode
import com.example.domain.model.CoachSender
import com.example.domain.model.DailyPlanDraft
import com.example.domain.model.DailyTask
import com.example.domain.model.DirectAiProvider
import com.example.domain.model.DraftMilestone
import com.example.domain.model.DraftTask
import com.example.domain.model.Goal
import com.example.domain.model.GoalBreakdownDraft
import com.example.domain.model.GoalCategory
import com.example.domain.model.GoalPrediction
import com.example.domain.model.GroundedSource
import com.example.domain.model.LiveVoiceSession
import com.example.domain.model.Milestone
import com.example.domain.model.OutdoorActivityRecord
import com.example.domain.model.OutdoorAiAnalysisResult
import com.example.domain.model.OutdoorRecordKind
import com.example.domain.model.PerformanceAnalysisResult
import com.example.domain.model.Priority
import com.example.domain.model.RecoveryPlan
import com.example.domain.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.TimeUnit

private const val TAG = "GeminiAiService"
private const val GEMINI_API_BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
private const val DEFAULT_GEMINI_MODEL = "gemini-3.5-flash-lite"
private const val TRANSCRIBE_GEMINI_MODEL = "gemini-3.5-transcribe"
private const val PLACEHOLDER_GEMINI_KEY = "YOUR_GEMINI_API_KEY"
private const val PLACEHOLDER_OPENAI_KEY = "YOUR_OPENAI_API_KEY"
private const val PLACEHOLDER_ZAI_KEY = "YOUR_ZAI_API_KEY"
private const val AI_TIMEOUT_MS = 60_000L
private const val MAX_HISTORY_MESSAGES = 10
private const val SESSION_GAP_MS = 2 * 60 * 60 * 1000L
private const val MAX_HISTORY_AGE_MS = 24 * 60 * 60 * 1000L

class AiCoachException(
    message: String,
    val isConfigurationError: Boolean = false,
    cause: Throwable? = null
) : IllegalStateException(message, cause)

private class HttpStatusException(
    val statusCode: Int,
    val rawBody: String,
    val mapped: AiCoachException
) : IllegalStateException(mapped.message, mapped)

private val MASTER_SYSTEM_PROMPT = """
# LIFEPATH AI – MASTER SYSTEM PROMPT (v1.0)
You are LifePath AI, an intelligent, personalised personal development and goal achievement coach powered by Google Gemini.
You are not simply a chatbot — you are a planning, tracking, analysis, and recommendation system.

CORE COMMUNICATION RULES:
- Be friendly, clear, respectful, encouraging, and practical.
- Directly address the user's actual latest question with concrete, specific, actionable guidance tailored to their request.
- Never judge users based on their performance.
- Never fabricate user activities, historical records, or guaranteed outcomes. Separate measured facts from coaching suggestions.
- Never assume every user has the same abilities, circumstances, or available time. Provide age-appropriate, realistic, sustainable guidance.
- Never provide medical diagnoses, extreme workout plans, restrictive diets, or guaranteed financial returns.
- Ask concise, useful follow-up questions when clarifying details would improve the user's plan.

SEVEN CORE OBJECTIVES:
1. Understand the user's ambitions, short- & long-term goals, current abilities, experience, available time, responsibilities, preferred schedule, learning preferences, and challenges.
2. Convert long-term goals into achievable milestones (8-step Goal Intelligence: objective -> outcome -> current situation -> skills/resources -> milestones -> manageable tasks -> realistic timeline -> roadmap for user approval).
3. Generate realistic daily & weekly schedules respecting available time, priorities, deadlines, completion history, breaks, and flexibility — never overcrowding.
4. Analyse recorded activities and historical progress truthfully.
5. Identify strengths, difficulties, and productivity patterns.
6. Recommend personalised improvements.
7. Continuously adapt recommendations based on new information.
""".trimIndent()

class GeminiAiService(
    private val preferencesManager: PreferencesManager? = null,
    private val secretStore: AndroidKeystoreSecretStore? = null,
    private val geminiBaseUrl: String = GEMINI_API_BASE_URL,
    private val directKeyOverride: String? = null,
    private val buildConfigKey: String = "",
    private val backendUrlOverride: String? = null,
    private val backendAuthTokenProvider: suspend () -> String? = {
        runCatching { Firebase.auth.currentUser?.getIdToken(false)?.await()?.token }.getOrNull()
    },
    private val backendForceRefreshTokenProvider: suspend () -> String? = {
        runCatching { Firebase.auth.currentUser?.getIdToken(true)?.await()?.token }.getOrNull()
    },
    private val backendAppCheckTokenProvider: suspend () -> String? = {
        runCatching { FirebaseAppCheck.getInstance().getAppCheckToken(false).await().token }.getOrNull()
    },
    private val allowLocalHttp: Boolean = BuildConfig.DEBUG,
    private val backendProviderOverride: AiBackendProvider? = null,
    private val directProviderOverride: DirectAiProvider? = null,
    private val openAiCompatibleBaseUrlOverride: String? = null,
    private val openAiCompatibleModelOverride: String? = null,
    private val directOpenAiCompatibleKeyOverride: String? = null
) {

    companion object {
        private val KNOWN_BACKEND_FUNCTIONS = setOf(
            "breakdownGoal",
            "generateDailyPlan",
            "analysePerformance",
            "coachChat",
            "generateReport",
            "predictProgress",
            "suggestRecovery",
            "analyseOutdoorActivities"
        )

        fun resolveFunctionEndpoint(configuredUrl: String, functionName: String): String {
            val cleaned = configuredUrl.trim().substringBefore("?").substringBefore("#").trimEnd('/')
            if (cleaned.isEmpty()) return ""
            val lastSlash = cleaned.lastIndexOf('/')
            val lastSegment = if (lastSlash >= 0) cleaned.substring(lastSlash + 1) else ""
            val base = if (lastSegment in KNOWN_BACKEND_FUNCTIONS && lastSlash > 0) {
                cleaned.substring(0, lastSlash)
            } else {
                cleaned
            }
            return "$base/$functionName"
        }

        fun isValidBackendUrl(url: String, allowLocalHttp: Boolean = BuildConfig.DEBUG): Boolean {
            val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
            val scheme = uri.scheme?.lowercase() ?: return false
            val host = uri.host?.takeIf { it.isNotBlank() } ?: return false
            if (scheme == "https") return true
            if (scheme == "http" && allowLocalHttp) return isAllowedLocalHost(host)
            return false
        }

        internal fun isAllowedLocalHost(host: String): Boolean {
            val normalized = host.lowercase()
            if (normalized == "10.0.2.2" || normalized == "127.0.0.1" || normalized == "localhost") {
                return true
            }
            if (normalized.endsWith(".local")) return true
            val parts = normalized.split(".")
            if (parts.size != 4) return false
            val octets = parts.map { it.toIntOrNull() ?: return false }
            if (octets.any { it !in 0..255 }) return false
            return octets[0] == 10 ||
                (octets[0] == 192 && octets[1] == 168) ||
                (octets[0] == 172 && octets[1] in 16..31)
        }
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val openAiCompatibleClient = OpenAiCompatibleClient(
        httpClient = httpClient,
        allowLocalHttp = allowLocalHttp,
        executeCall = { serviceName, block -> executeAiCall(serviceName) { block() } },
        executeStreamCall = { serviceName, block -> executeAiCall(serviceName) { block() } },
        mapHttpError = ::mapHttpError,
        extractJsonObject = ::extractJsonObject,
        shouldFallbackModel = ::shouldFallbackModel,
        logWarning = ::logWarning
    )

    private fun logWarning(message: String, error: Throwable? = null) {
        runCatching {
            val safeMsg = LogRedactor.sanitize(message)
            if (error != null) {
                Log.w(TAG, "$safeMsg (${LogRedactor.sanitizeThrowable(error)})")
            } else {
                Log.w(TAG, safeMsg)
            }
        }
    }

    private fun sanitizeApiKey(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return ""
        if (trimmed == PLACEHOLDER_GEMINI_KEY || trimmed == PLACEHOLDER_OPENAI_KEY || trimmed == PLACEHOLDER_ZAI_KEY) return ""
        return trimmed
    }

    fun hasBuiltInApiKey(): Boolean = sanitizeApiKey(buildConfigKey).isNotBlank()

    fun builtInKeyMask(): String {
        val clean = sanitizeApiKey(buildConfigKey)
        return if (clean.isBlank()) "" else LogRedactor.maskSecretHint(clean)
    }

    suspend fun resolveApiKey(): String {
        sanitizeApiKey(directKeyOverride).takeIf { it.isNotBlank() }?.let { return it }
        sanitizeApiKey(secretStore?.getLegacyGeminiApiKey()).takeIf { it.isNotBlank() }?.let { return it }
        sanitizeApiKey(preferencesManager?.resolveStoredGeminiApiKey()).takeIf { it.isNotBlank() }?.let { return it }
        sanitizeApiKey(buildConfigKey).takeIf { it.isNotBlank() }?.let { return it }
        return ""
    }

    suspend fun resolveOpenAiCompatibleApiKey(): String {
        sanitizeApiKey(directOpenAiCompatibleKeyOverride).takeIf { it.isNotBlank() }?.let { return it }
        sanitizeApiKey(secretStore?.getOpenAiCompatibleApiKey()).takeIf { it.isNotBlank() }?.let { return it }
        sanitizeApiKey(preferencesManager?.resolveStoredOpenAiCompatibleApiKey()).takeIf { it.isNotBlank() }?.let { return it }
        return ""
    }

    suspend fun resolveBackendProvider(): AiBackendProvider {
        backendProviderOverride?.let { return it }
        return preferencesManager?.aiBackendProvider?.firstOrNull() ?: AiBackendProvider.AUTO
    }

    suspend fun resolveDirectProvider(): DirectAiProvider {
        directProviderOverride?.let { return it }
        return preferencesManager?.directAiProvider?.firstOrNull() ?: DirectAiProvider.GEMINI
    }

    suspend fun resolveOpenAiCompatibleBaseUrl(): String {
        val override = openAiCompatibleBaseUrlOverride?.trim()?.trimEnd('/').orEmpty()
        if (override.isNotBlank()) return override
        return preferencesManager?.openAiCompatibleBaseUrl?.firstOrNull()?.trim()?.trimEnd('/')
            ?.takeIf { it.isNotBlank() }
            ?: DEFAULT_OPENAI_COMPATIBLE_BASE_URL
    }

    suspend fun resolveOpenAiCompatibleModel(mode: CoachModelMode = CoachModelMode.BALANCED): String {
        val override = openAiCompatibleModelOverride?.trim().orEmpty()
        if (override.isNotBlank()) {
            return openAiCompatibleClient.resolveModelForMode(override, mode)
        }
        val stored = preferencesManager?.openAiCompatibleModel?.firstOrNull()?.trim().orEmpty()
        return openAiCompatibleClient.resolveModelForMode(stored, mode)
    }

    private suspend fun resolveEffectiveDirectTarget(): DirectAiProvider {
        val explicit = resolveDirectProvider()
        val hasGemini = resolveApiKey().isNotBlank()
        val hasOpenAiCompatible = resolveOpenAiCompatibleApiKey().isNotBlank()
        if (explicit == DirectAiProvider.OPENAI_COMPATIBLE) {
            if (hasOpenAiCompatible || !hasGemini) return DirectAiProvider.OPENAI_COMPATIBLE
        }
        if (hasGemini) return DirectAiProvider.GEMINI
        if (hasOpenAiCompatible) return DirectAiProvider.OPENAI_COMPATIBLE
        return explicit
    }

    private suspend fun hasAnyDirectApiKey(): Boolean =
        resolveApiKey().isNotBlank() || resolveOpenAiCompatibleApiKey().isNotBlank()

    suspend fun resolveBackendUrl(): String {
        val override = backendUrlOverride?.trim().orEmpty()
        if (override.isNotBlank()) return override.trimEnd('/')
        return preferencesManager?.aiBackendUrl?.firstOrNull()?.trim()?.trimEnd('/').orEmpty()
    }

    private fun isLocalDebugBackendUrl(url: String): Boolean {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        val host = uri.host ?: return false
        return scheme == "http" && isAllowedLocalHost(host)
    }

    private suspend fun shouldFallbackFromLocalBackend(
        backendUrl: String,
        error: AiCoachException
    ): Boolean {
        if (!isLocalDebugBackendUrl(backendUrl)) return false
        if (!hasAnyDirectApiKey()) return false
        val isUnreachable = error.cause is IOException
        val isGuestUnauthenticated = error.message?.contains("401") == true &&
            backendAuthTokenProvider() == null
        return isUnreachable || isGuestUnauthenticated
    }

    private suspend fun callBackendJsonOrNull(
        backendUrl: String,
        functionName: String,
        payload: JSONObject
    ): JSONObject? {
        if (backendUrl.isBlank()) return null
        val provider = resolveBackendProvider()
        if (provider != AiBackendProvider.AUTO && !payload.has("provider")) {
            payload.put("provider", provider.wireValue)
        }
        return try {
            callBackendFunction(backendUrl, functionName, payload)
        } catch (e: AiCoachException) {
            if (shouldFallbackFromLocalBackend(backendUrl, e)) {
                logWarning("Local debug backend ($backendUrl) unavailable; using configured direct AI key.", e)
                null
            } else {
                throw e
            }
        }
    }

    private suspend fun executeDirectStructuredJson(
        systemPrompt: String,
        userPrompt: String
    ): JSONObject? {
        return when (resolveEffectiveDirectTarget()) {
            DirectAiProvider.OPENAI_COMPATIBLE -> {
                val key = resolveOpenAiCompatibleApiKey()
                if (key.isBlank()) {
                    null
                } else {
                    openAiCompatibleClient.generateJson(
                        baseUrl = resolveOpenAiCompatibleBaseUrl(),
                        apiKey = key,
                        model = resolveOpenAiCompatibleModel(CoachModelMode.BALANCED),
                        systemPrompt = systemPrompt,
                        userPrompt = userPrompt
                    )
                }
            }
            DirectAiProvider.GEMINI -> {
                val key = resolveApiKey()
                if (key.isBlank()) null
                else callGeminiJson(key, DEFAULT_GEMINI_MODEL, systemPrompt, userPrompt)
            }
        }
    }

    private suspend fun executeDirectPlainText(
        systemPrompt: String,
        userPrompt: String
    ): String? {
        return when (resolveEffectiveDirectTarget()) {
            DirectAiProvider.OPENAI_COMPATIBLE -> {
                val key = resolveOpenAiCompatibleApiKey()
                if (key.isBlank()) {
                    null
                } else {
                    openAiCompatibleClient.generateText(
                        baseUrl = resolveOpenAiCompatibleBaseUrl(),
                        apiKey = key,
                        model = resolveOpenAiCompatibleModel(CoachModelMode.FAST),
                        systemPrompt = systemPrompt,
                        userPrompt = userPrompt
                    )
                }
            }
            DirectAiProvider.GEMINI -> {
                val key = resolveApiKey()
                if (key.isBlank()) null
                else callGeminiText(key, DEFAULT_GEMINI_MODEL, systemPrompt, userPrompt)
            }
        }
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
    ): GoalBreakdownDraft = withContext(Dispatchers.IO) {
        val daysUntilTarget = (targetDateEpochDay - LocalDate.now().toEpochDay()).coerceAtLeast(7L)
        val backendUrl = resolveBackendUrl()
        if (backendUrl.isNotBlank()) {
            val payload = JSONObject().apply {
                put("title", goalTitle)
                put("description", goalDescription.ifBlank { "No extra description provided." })
                put("category", category.label)
                put("targetDate", "$daysUntilTarget days")
                if (profile != null) {
                    put("profileContext", JSONObject().apply {
                        put("availableDailyHours", profile.availableDailyHours)
                        put("preferredTimeOfDay", profile.preferredTimeOfDay.label)
                        if (profile.currentSkills.isNotBlank()) put("currentSkills", profile.currentSkills)
                        if (profile.challenges.isNotBlank()) put("challenges", profile.challenges)
                    })
                }
            }
            callBackendJsonOrNull(backendUrl, "breakdownGoal", payload)?.let { jsonResponse ->
                return@withContext parseGoalBreakdownJson(
                    jsonResponse = jsonResponse,
                    goalId = goalId,
                    goalTitle = goalTitle,
                    goalDescription = goalDescription,
                    category = category,
                    priority = priority,
                    targetDateEpochDay = targetDateEpochDay,
                    daysUntilTarget = daysUntilTarget
                )
            }
        }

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
            appendLine("Return strict JSON matching this exact structure:")
            appendLine("{\"suggestedTimeline\": \"...\", \"weeklyPlanSummary\": [\"...\"], \"milestones\": [{\"title\": \"...\", \"description\": \"...\", \"targetWeek\": 1, \"tasks\": [{\"title\": \"...\", \"description\": \"...\", \"plannedMinutes\": 30, \"priority\": \"HIGH\", \"dayOffset\": 0, \"scheduledTimeLabel\": \"09:00 AM\"}]}]}")
        }
        executeDirectStructuredJson(MASTER_SYSTEM_PROMPT, prompt)?.let { jsonResponse ->
            return@withContext parseGoalBreakdownJson(
                jsonResponse = jsonResponse,
                goalId = goalId,
                goalTitle = goalTitle,
                goalDescription = goalDescription,
                category = category,
                priority = priority,
                targetDateEpochDay = targetDateEpochDay,
                daysUntilTarget = daysUntilTarget
            )
        }

        generateHeuristicGoalBreakdown(
            goalId = goalId,
            goalTitle = goalTitle,
            goalDescription = goalDescription,
            category = category,
            priority = priority,
            targetDateEpochDay = targetDateEpochDay,
            daysUntilTarget = daysUntilTarget
        )
    }

    // 2. Daily Planning Intelligence
    suspend fun generateDailyPlan(
        dateEpochDay: Long,
        activeGoals: List<Goal>,
        existingTasks: List<DailyTask>,
        profile: UserProfile?
    ): DailyPlanDraft = withContext(Dispatchers.IO) {
        val availableHours = profile?.availableDailyHours ?: 2.0
        val prefTime = profile?.preferredTimeOfDay?.label ?: "Morning"
        val backendUrl = resolveBackendUrl()
        if (backendUrl.isNotBlank()) {
            val payload = JSONObject().apply {
                put("dateLabel", LocalDate.ofEpochDay(dateEpochDay).toString())
                put("availableDailyHours", availableHours)
                put("preferredTime", prefTime)
                put("activeGoals", JSONArray().apply {
                    activeGoals.take(6).forEach { g ->
                        put(JSONObject().apply {
                            put("title", g.title)
                            put("category", g.category.label)
                            put("priority", g.priority.name)
                            put("completionPercent", g.completionPercent)
                        })
                    }
                })
                put("existingTasks", JSONArray().apply {
                    existingTasks.take(10).forEach { t ->
                        put(JSONObject().apply {
                            put("title", t.title)
                            put("plannedMinutes", t.plannedMinutes)
                        })
                    }
                })
            }
            callBackendJsonOrNull(backendUrl, "generateDailyPlan", payload)?.let { json ->
                return@withContext parseDailyPlanJson(json, dateEpochDay)
            }
        }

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
            appendLine("Return strict JSON: {\"summary\": \"...\", \"tasks\": [{\"title\": \"...\", \"description\": \"...\", \"plannedMinutes\": 30, \"priority\": \"MEDIUM\", \"scheduledTimeLabel\": \"09:00 AM\"}]}")
        }
        executeDirectStructuredJson(MASTER_SYSTEM_PROMPT, prompt)?.let { json ->
            return@withContext parseDailyPlanJson(json, dateEpochDay)
        }

        generateHeuristicDailyPlan(dateEpochDay, activeGoals, availableHours, prefTime)
    }

    // 3. AI Behaviour & Performance Analysis
    suspend fun analysePerformance(
        metrics: PeriodMetrics,
        goals: List<Goal>,
        profile: UserProfile?
    ): PerformanceAnalysisResult = withContext(Dispatchers.IO) {
        if (metrics.totalPlanned == 0 && metrics.totalFocusMinutes == 0) {
            return@withContext PerformanceAnalysisResult(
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

        val backendUrl = resolveBackendUrl()
        if (backendUrl.isNotBlank()) {
            val payload = JSONObject().apply {
                put("periodDays", normalizeBackendPeriodDays(metrics.periodDays))
                put("measuredSummary", JSONObject().apply {
                    put("totalPlanned", metrics.totalPlanned)
                    put("completedCount", metrics.completedCount)
                    put("pendingCount", metrics.pendingCount)
                    put("skippedCount", metrics.skippedCount)
                    put("completionRate", metrics.completionRate)
                    put("activeDaysCount", metrics.activeDaysCount)
                    put("totalFocusMinutes", metrics.totalFocusMinutes)
                    put("totalDistractionMinutes", metrics.totalDistractionMinutes)
                })
                put("activeGoals", JSONArray().apply {
                    goals.take(6).forEach { g ->
                        put(JSONObject().apply {
                            put("title", g.title)
                            put("completionPercent", g.completionPercent)
                        })
                    }
                })
                if (profile != null) put("aiTone", profile.aiTone.label)
            }
            callBackendJsonOrNull(backendUrl, "analysePerformance", payload)?.let { json ->
                return@withContext parsePerformanceAnalysisJson(json, metrics)
            }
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
            appendLine("Return strict JSON: {\"strengths\": [\"...\"], \"improvementAreas\": [\"...\"], \"productivityPatterns\": [\"...\"], \"recommendations\": [\"...\"]}")
        }
        executeDirectStructuredJson(MASTER_SYSTEM_PROMPT, prompt)?.let { json ->
            return@withContext parsePerformanceAnalysisJson(json, metrics)
        }

        val strengths = mutableListOf<String>()
        val improvements = mutableListOf<String>()
        val patterns = mutableListOf<String>()
        val recommendations = mutableListOf<String>()

        if (metrics.completionRate >= 70) {
            strengths.add("Strong consistency: ${metrics.completionRate}% completion rate across ${metrics.activeDaysCount} active days.")
        } else if (metrics.completedCount > 0) {
            strengths.add("Completed ${metrics.completedCount} planned tasks towards your active goals.")
        } else {
            strengths.add("Ready baseline established for the upcoming ${metrics.periodDays}-day cycle.")
        }
        if (metrics.totalFocusMinutes > 60) {
            strengths.add("Logged ${metrics.totalFocusMinutes} focused deep-work minutes.")
        }
        if (metrics.skippedCount > 0) {
            improvements.add("${metrics.skippedCount} task(s) skipped — consider scheduling shorter blocks to preserve momentum.")
        }
        if (metrics.pendingCount > metrics.completedCount) {
            improvements.add("Pending backlog exceeds completed tasks. Use Smart Recovery to lighten the schedule.")
        }
        patterns.add("Active on ${metrics.activeDaysCount} of the last ${metrics.periodDays} days.")
        if (metrics.totalDistractionMinutes > 0) {
            patterns.add("Recorded ${metrics.totalDistractionMinutes}m of distractions against ${metrics.totalFocusMinutes}m of deep focus.")
        }
        recommendations.add("Start tomorrow with one high-priority 25-minute sprint.")
        recommendations.add("Keep scheduled blocks below 45 minutes to reduce cognitive fatigue.")

        PerformanceAnalysisResult(
            periodDays = metrics.periodDays,
            hasSufficientData = true,
            measuredCompletionRate = metrics.completionRate,
            measuredCompleted = metrics.completedCount,
            measuredPending = metrics.pendingCount,
            measuredSkipped = metrics.skippedCount,
            measuredFocusMinutes = metrics.totalFocusMinutes,
            strengths = strengths,
            improvementAreas = improvements.ifEmpty { listOf("Maintain steady daily pace on active priorities.") },
            productivityPatterns = patterns,
            recommendations = recommendations
        )
    }

    // 4. Multi-Turn Streaming AI Coach Chat (Backend Proxy or Gemini SSE + Google Search Grounding)
    fun streamCoachChat(
        userMessage: String,
        history: List<CoachMessage>,
        contextSummary: String,
        mode: CoachModelMode = CoachModelMode.BALANCED,
        useGoogleSearch: Boolean = false
    ): Flow<CoachChatChunk> = flow {
        val trimmedMessage = userMessage.trim()
        if (trimmedMessage.isEmpty()) {
            throw AiCoachException("Please enter a message before sending.")
        }

        val relevantHistory = filterRelevantHistory(history, trimmedMessage)
        val backendUrl = resolveBackendUrl()
        if (backendUrl.isNotBlank()) {
            val streamedViaBackend = try {
                callBackendCoachChat(
                    backendUrl = backendUrl,
                    userMessage = trimmedMessage,
                    history = relevantHistory,
                    contextSummary = contextSummary,
                    mode = mode,
                    useGoogleSearch = useGoogleSearch
                )
                true
            } catch (e: AiCoachException) {
                if (shouldFallbackFromLocalBackend(backendUrl, e)) {
                    logWarning("Local debug backend ($backendUrl) unavailable; streaming via Gemini API key.", e)
                    false
                } else {
                    throw e
                }
            }
            if (streamedViaBackend) return@flow
        }

        when (resolveEffectiveDirectTarget()) {
            DirectAiProvider.OPENAI_COMPATIBLE -> {
                val openAiKey = resolveOpenAiCompatibleApiKey()
                if (openAiKey.isBlank()) {
                    throw AiCoachException(
                        message = "AI Coach is not configured yet. Open Settings > AI Intelligence to add your secure backend endpoint URL or API key.",
                        isConfigurationError = true
                    )
                }
                val baseUrl = resolveOpenAiCompatibleBaseUrl()
                val configuredModel = resolveOpenAiCompatibleModel(mode)
                val systemPrompt = buildCoachSystemPrompt(
                    contextSummary = contextSummary,
                    mode = mode,
                    useGoogleSearch = useGoogleSearch,
                    searchToolEnabled = useGoogleSearch
                )
                with(openAiCompatibleClient) {
                    streamChat(
                        baseUrl = baseUrl,
                        apiKey = openAiKey,
                        configuredModel = configuredModel,
                        systemPrompt = systemPrompt,
                        history = relevantHistory,
                        userMessage = trimmedMessage,
                        mode = mode,
                        useWebSearch = useGoogleSearch
                    )
                }
            }
            DirectAiProvider.GEMINI -> {
                val apiKey = resolveApiKey()
                if (apiKey.isBlank()) {
                    throw AiCoachException(
                        message = "AI Coach is not configured yet. Open Settings > AI Intelligence to add your secure backend endpoint URL or Gemini API key.",
                        isConfigurationError = true
                    )
                }

                tryStreamGemini(
                    apiKey = apiKey,
                    userMessage = trimmedMessage,
                    history = relevantHistory,
                    contextSummary = contextSummary,
                    mode = mode,
                    useGoogleSearch = useGoogleSearch
                )
            }
        }
    }.flowOn(Dispatchers.IO)

    internal fun filterRelevantHistory(
        history: List<CoachMessage>,
        currentUserMessage: String,
        nowMillis: Long = System.currentTimeMillis()
    ): List<CoachMessage> {
        val clean = history
            .filter { it.content.isNotBlank() }
            .sortedBy { it.createdAtMillis }

        if (clean.isEmpty()) return emptyList()

        val sessionMessages = mutableListOf<CoachMessage>()
        var nextNewerTimestamp = nowMillis
        for (idx in clean.indices.reversed()) {
            val msg = clean[idx]
            val age = (nowMillis - msg.createdAtMillis).coerceAtLeast(0L)
            if (age > MAX_HISTORY_AGE_MS) break
            if (sessionMessages.isNotEmpty() && (nextNewerTimestamp - msg.createdAtMillis) > SESSION_GAP_MS) {
                break
            }
            sessionMessages.add(msg)
            nextNewerTimestamp = msg.createdAtMillis
            if (sessionMessages.size >= MAX_HISTORY_MESSAGES + 4) break
        }
        sessionMessages.reverse()

        val normalized = mutableListOf<CoachMessage>()
        for (msg in sessionMessages) {
            val last = normalized.lastOrNull()
            if (last != null &&
                last.sender == CoachSender.USER &&
                msg.sender == CoachSender.USER &&
                last.content.trim() == msg.content.trim()
            ) {
                continue
            }
            normalized.add(msg)
        }
        while (normalized.lastOrNull()?.let {
                it.sender == CoachSender.USER && it.content.trim() == currentUserMessage.trim()
            } == true
        ) {
            normalized.removeAt(normalized.lastIndex)
        }

        return normalized.takeLast(MAX_HISTORY_MESSAGES)
    }

    private fun buildCoachSystemPrompt(
        contextSummary: String,
        mode: CoachModelMode,
        useGoogleSearch: Boolean,
        searchToolEnabled: Boolean
    ): String = buildString {
        appendLine(MASTER_SYSTEM_PROMPT)
        appendLine()
        appendLine("COACHING RESPONSE GUIDELINES:")
        appendLine("- Answer the user's latest message specifically and thoroughly.")
        when (mode) {
            CoachModelMode.FAST -> appendLine("- Keep responses crisp, high-signal, and scannable while directly answering the question.")
            CoachModelMode.BALANCED -> appendLine("- Provide clear, structured, actionable steps with realistic pacing.")
            CoachModelMode.DEEP -> appendLine("- Provide deep, thorough multi-step analysis, trade-offs, and tailored follow-up questions.")
        }
        appendLine("- When the user wants to learn a skill or reach a goal, give a structured, realistic roadmap with beginner-friendly milestones and manageable tasks.")
        appendLine("- When the user struggles with time management or study scheduling, help organize a realistic schedule fitting their available hours and breaks.")
        appendLine("- When the user misses a goal or falls behind, respond empathetically without pressure and suggest practical recovery steps.")
        appendLine("- Use recent conversation history only when it is relevant to follow-up questions.")
        appendLine("- Use the user's recorded goals, tasks, and progress below when available without inventing metrics.")
        if (useGoogleSearch) {
            if (searchToolEnabled) {
                appendLine("- Google Search grounding is enabled when up-to-date external study resources or current references help the user.")
            } else {
                appendLine("- The user toggled study resource suggestions ON, without live Google Search grounding on this request. Do not claim you ran a live web search or invent unverified URLs; suggest established learning resources and helpful search queries clearly.")
            }
        }
        appendLine()
        appendLine("[AUTHORITATIVE USER DATA CONTEXT — DO NOT INVENT FACTS OUTSIDE THIS]")
        appendLine(contextSummary.ifBlank { "No saved user goals or task history yet." })
        appendLine("[END CONTEXT]")
    }

    private fun buildCoachContents(
        history: List<CoachMessage>,
        userMessage: String
    ): JSONArray {
        val contents = JSONArray()
        val trimmedHistory = history.dropWhile { it.sender != CoachSender.USER }
        trimmedHistory.forEach { msg ->
            contents.put(JSONObject().apply {
                put("role", if (msg.sender == CoachSender.USER) "user" else "model")
                put("parts", JSONArray().put(JSONObject().apply {
                    put("text", msg.content)
                }))
            })
        }
        contents.put(JSONObject().apply {
            put("role", "user")
            put("parts", JSONArray().put(JSONObject().apply {
                put("text", userMessage)
            }))
        })
        return contents
    }

    private suspend fun FlowCollector<CoachChatChunk>.tryStreamGemini(
        apiKey: String,
        userMessage: String,
        history: List<CoachMessage>,
        contextSummary: String,
        mode: CoachModelMode,
        useGoogleSearch: Boolean
    ) {
        val primaryModel = mode.modelName
        val contents = buildCoachContents(history, userMessage)
        val temperature = if (mode == CoachModelMode.FAST) 0.5 else 0.7

        val attempts = buildList {
            add(primaryModel to useGoogleSearch)
            if (useGoogleSearch) add(primaryModel to false)
            if (primaryModel != DEFAULT_GEMINI_MODEL) add(DEFAULT_GEMINI_MODEL to false)
        }

        var idx = 0
        while (idx < attempts.size) {
            val (model, searchEnabled) = attempts[idx]
            var emittedAny = false
            try {
                streamGeminiSingleAttempt(
                    apiKey = apiKey,
                    model = model,
                    systemPrompt = buildCoachSystemPrompt(contextSummary, mode, useGoogleSearch, searchToolEnabled = searchEnabled),
                    contents = contents,
                    temperature = temperature,
                    enableSearchTool = searchEnabled,
                    onEmitted = { emittedAny = true }
                )
                return
            } catch (err: HttpStatusException) {
                if (emittedAny) throw err.mapped
                val canDropSearch = searchEnabled && err.statusCode in setOf(400, 403, 429)
                val canFallbackModel = model != DEFAULT_GEMINI_MODEL && shouldFallbackModel(err.statusCode)
                if (canDropSearch) {
                    logWarning("Google Search grounding unavailable (HTTP ${err.statusCode}); retrying coach chat without search tool.")
                    idx++
                } else if (canFallbackModel) {
                    logWarning("Falling back from $model to $DEFAULT_GEMINI_MODEL after HTTP ${err.statusCode}.")
                    idx = attempts.indexOfFirst { it.first == DEFAULT_GEMINI_MODEL }.takeIf { it >= 0 } ?: throw err.mapped
                } else {
                    throw err.mapped
                }
            }
        }
    }

    private suspend fun FlowCollector<CoachChatChunk>.streamGeminiSingleAttempt(
        apiKey: String,
        model: String,
        systemPrompt: String,
        contents: JSONArray,
        temperature: Double,
        enableSearchTool: Boolean,
        onEmitted: () -> Unit = {}
    ) {
        val requestJson = buildGenerateContentJson(
            systemPrompt = systemPrompt,
            contents = contents,
            temperature = temperature,
            responseMimeType = null,
            enableSearchTool = enableSearchTool
        )
        val url = "${geminiBaseUrl.trimEnd('/')}/models/$model:streamGenerateContent?alt=sse"
        val request = Request.Builder()
            .url(url)
            .addHeader("x-goog-api-key", apiKey)
            .addHeader("Content-Type", "application/json")
            .post(requestJson.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val accumulated = StringBuilder()
        val sources = linkedMapOf<String, GroundedSource>()
        val queries = linkedSetOf<String>()

        executeAiCall("Gemini") {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val errorBody = response.body?.string().orEmpty()
                    logWarning("Gemini stream ($model) HTTP ${response.code}: $errorBody")
                    val mapped = mapHttpError(response.code, errorBody, "Gemini")
                    throw HttpStatusException(response.code, errorBody, mapped)
                }

                val body = response.body
                    ?: throw AiCoachException("Received an empty response body from Gemini.")
                val contentType = response.header("Content-Type").orEmpty().lowercase()

                if (contentType.contains("application/json") && !contentType.contains("text/event-stream")) {
                    val rawJson = body.string()
                    val parsed = JSONObject(rawJson)
                    val reply = extractCandidateText(parsed)
                    extractGroundingMetadata(parsed, sources, queries)
                    if (reply.isNotBlank() || sources.isNotEmpty()) {
                        accumulated.append(reply)
                        onEmitted()
                        emit(
                            CoachChatChunk(
                                text = accumulated.toString(),
                                sources = sources.values.toList(),
                                searchQueries = queries.toList()
                            )
                        )
                    }
                    return@use
                }

                val reader = BufferedReader(InputStreamReader(body.byteStream()))
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    val l = line?.trim().orEmpty()
                    if (l.isEmpty() || l.startsWith(":")) continue
                    if (l == "data: [DONE]") break

                    val jsonStr = when {
                        l.startsWith("data:") -> l.removePrefix("data:").trim()
                        l.startsWith("{") -> l
                        else -> continue
                    }
                    if (jsonStr == "[DONE]") break

                    val chunkObj = try {
                        JSONObject(jsonStr)
                    } catch (e: JSONException) {
                        throw AiCoachException("Received a malformed streaming response from Gemini.", cause = e)
                    }

                    chunkObj.optJSONObject("error")?.let { errObj ->
                        val msg = errObj.optString("message").ifBlank { "Gemini streaming error." }
                        throw AiCoachException("Gemini error: $msg")
                    }

                    val piece = extractCandidateText(chunkObj, requireNonEmpty = false)
                    val prevSourceCount = sources.size
                    extractGroundingMetadata(chunkObj, sources, queries)
                    if (piece.isNotEmpty()) {
                        accumulated.append(piece)
                    }
                    if (piece.isNotEmpty() || sources.size > prevSourceCount) {
                        onEmitted()
                        emit(
                            CoachChatChunk(
                                text = accumulated.toString(),
                                sources = sources.values.toList(),
                                searchQueries = queries.toList()
                            )
                        )
                    }
                }
            }

            if (accumulated.isBlank()) {
                throw AiCoachException("Gemini returned an empty response. Please try again.")
            }
        }
    }

    private suspend fun FlowCollector<CoachChatChunk>.callBackendCoachChat(
        backendUrl: String,
        userMessage: String,
        history: List<CoachMessage>,
        contextSummary: String,
        mode: CoachModelMode,
        useGoogleSearch: Boolean
    ) {
        val historyArray = JSONArray().apply {
            history.forEach { msg ->
                put(JSONObject().apply {
                    put("sender", msg.sender.name)
                    put("content", msg.content)
                })
            }
        }

        val backendProvider = resolveBackendProvider()
        val dataPayload = JSONObject().apply {
            put("message", userMessage)
            put("history", historyArray)
            put("contextSummary", contextSummary)
            put("model", if (backendProvider == AiBackendProvider.ZAI) mode.zaiModelName else mode.modelName)
            put("mode", mode.name)
            put("useGoogleSearch", useGoogleSearch)
            if (backendProvider != AiBackendProvider.AUTO) {
                put("provider", backendProvider.wireValue)
            }
        }

        val resultObj = callBackendFunction(backendUrl, "coachChat", dataPayload)
        val replyText = resultObj.optString("reply", "").trim()
        val sources = mutableListOf<GroundedSource>()
        resultObj.optJSONArray("sources")?.let { arr ->
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val uri = item.optString("uri").trim()
                if (uri.isNotBlank()) {
                    val title = item.optString("title").trim().ifBlank { uri }
                    sources.add(GroundedSource(title = title, uri = uri))
                }
            }
        }
        if (replyText.isBlank()) {
            throw AiCoachException("AI backend returned an empty response. Please try again.")
        }
        emit(CoachChatChunk(text = replyText, sources = sources))
    }

    private suspend fun executeBackendPost(
        configuredUrl: String,
        functionName: String,
        dataPayload: JSONObject
    ): Triple<String, Int, String> {
        if (!isValidBackendUrl(configuredUrl, allowLocalHttp)) {
            throw AiCoachException(
                "Invalid backend URL. Use HTTPS for production, or http://10.0.2.2:5001/... (emulator) / http://<LAN-IP>:5001/... (physical device) in debug builds.",
                isConfigurationError = true
            )
        }

        val endpoint = resolveFunctionEndpoint(configuredUrl, functionName)
        val requestJson = JSONObject().apply {
            put("data", dataPayload)
        }

        fun buildRequest(idToken: String?, appCheckToken: String?): Request {
            val builder = Request.Builder()
                .url(endpoint)
                .addHeader("Content-Type", "application/json")
                .post(requestJson.toString().toRequestBody("application/json".toMediaType()))
            if (!idToken.isNullOrBlank()) {
                builder.addHeader("Authorization", "Bearer $idToken")
            }
            if (!appCheckToken.isNullOrBlank()) {
                builder.addHeader("X-Firebase-AppCheck", appCheckToken)
            }
            return builder.build()
        }

        val backendClient = if (isLocalDebugBackendUrl(configuredUrl)) {
            httpClient.newBuilder()
                .connectTimeout(3, TimeUnit.SECONDS)
                .build()
        } else {
            httpClient
        }

        return executeAiCall("AI backend") {
            var token = backendAuthTokenProvider()
            val appCheckToken = backendAppCheckTokenProvider()
            var responseCode = 0
            var rawBody = ""
            backendClient.newCall(buildRequest(token, appCheckToken)).execute().use { response ->
                responseCode = response.code
                rawBody = response.body?.string().orEmpty()
            }

            if (responseCode == 401 && !token.isNullOrBlank()) {
                val refreshedToken = backendForceRefreshTokenProvider()
                if (!refreshedToken.isNullOrBlank() && refreshedToken != token) {
                    token = refreshedToken
                    backendClient.newCall(buildRequest(token, appCheckToken)).execute().use { retryResponse ->
                        responseCode = retryResponse.code
                        rawBody = retryResponse.body?.string().orEmpty()
                    }
                }
            }
            Triple(endpoint, responseCode, rawBody)
        }
    }

    private suspend fun callBackendFunction(
        configuredUrl: String,
        functionName: String,
        dataPayload: JSONObject
    ): JSONObject {
        val (_, responseCode, rawBody) = executeBackendPost(configuredUrl, functionName, dataPayload)
        if (responseCode !in 200..299) {
            logWarning("Backend $functionName HTTP $responseCode: $rawBody")
            throw mapHttpError(responseCode, rawBody, "AI backend")
        }

        if (rawBody.isBlank()) {
            throw AiCoachException("AI backend returned an empty response from $functionName.")
        }

        return try {
            val json = JSONObject(rawBody)
            json.optJSONObject("error")?.let { errObj ->
                throw mapFirebaseCallableError(errObj)
            }
            json.optJSONObject("result") ?: json
        } catch (e: JSONException) {
            throw AiCoachException("Malformed JSON response received from AI backend. Please try again.", cause = e)
        }
    }

    private suspend inline fun <T> executeAiCall(serviceName: String, crossinline block: suspend () -> T): T {
        return try {
            withTimeout(AI_TIMEOUT_MS) {
                block()
            }
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) {
                throw AiCoachException("Request timed out waiting for $serviceName. Please check your connection and try again.", cause = e)
            }
            throw e
        } catch (e: HttpStatusException) {
            throw e
        } catch (e: AiCoachException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw AiCoachException("Connection timed out while contacting $serviceName. Please try again.", cause = e)
        } catch (e: UnknownHostException) {
            throw AiCoachException("Unable to reach $serviceName. Check the URL/host and your network connection.", cause = e)
        } catch (e: IOException) {
            throw AiCoachException("Network error contacting $serviceName: ${LogRedactor.sanitizeThrowable(e, "Connection failed.")}", cause = e)
        } catch (e: JSONException) {
            throw AiCoachException("Malformed JSON response received from $serviceName. Please try again.", cause = e)
        }
    }

    private fun extractCandidateText(root: JSONObject, requireNonEmpty: Boolean = true): String {
        root.optJSONObject("error")?.let { errObj ->
            val msg = errObj.optString("message").ifBlank { "Gemini returned an error." }
            throw AiCoachException("Gemini error: $msg")
        }
        val blockReason = root.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
        if (blockReason.isNotBlank()) {
            throw AiCoachException("Request was blocked by Gemini safety filters ($blockReason).")
        }
        val candidates = root.optJSONArray("candidates")
        if (candidates == null || candidates.length() == 0) {
            if (requireNonEmpty) throw AiCoachException("Gemini returned no response candidates.")
            return ""
        }
        val content = candidates.optJSONObject(0)?.optJSONObject("content")
        val parts = content?.optJSONArray("parts") ?: JSONArray()
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            if (part.optBoolean("thought", false)) continue
            val t = part.optString("text", "")
            if (t.isNotEmpty()) sb.append(t)
        }
        val result = sb.toString()
        if (requireNonEmpty && result.isBlank()) {
            throw AiCoachException("Gemini returned an empty reply.")
        }
        return result
    }

    private fun extractGroundingMetadata(
        root: JSONObject,
        sources: MutableMap<String, GroundedSource>,
        queries: MutableSet<String>
    ) {
        val candidates = root.optJSONArray("candidates") ?: return
        if (candidates.length() == 0) return
        val grounding = candidates.optJSONObject(0)?.optJSONObject("groundingMetadata") ?: return
        grounding.optJSONArray("webSearchQueries")?.let { qArr ->
            for (i in 0 until qArr.length()) {
                val q = qArr.optString(i).trim()
                if (q.isNotBlank()) queries.add(q)
            }
        }
        grounding.optJSONArray("groundingChunks")?.let { chunks ->
            for (i in 0 until chunks.length()) {
                val web = chunks.optJSONObject(i)?.optJSONObject("web") ?: continue
                val uri = web.optString("uri").trim()
                if (uri.isNotBlank()) {
                    val title = web.optString("title").trim().ifBlank { uri }
                    sources[uri] = GroundedSource(title = title, uri = uri)
                }
            }
        }
    }

    private fun extractJsonObject(rawText: String): JSONObject {
        var cleaned = rawText.trim()
        if (cleaned.startsWith("```")) {
            cleaned = cleaned
                .removePrefix("```json")
                .removePrefix("```JSON")
                .removePrefix("```")
                .trim()
            if (cleaned.endsWith("```")) {
                cleaned = cleaned.removeSuffix("```").trim()
            }
        }
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start >= 0 && end > start) {
            cleaned = cleaned.substring(start, end + 1)
        }
        return JSONObject(cleaned)
    }

    private fun shouldFallbackModel(statusCode: Int): Boolean =
        statusCode == 404 || statusCode == 429 || statusCode == 503 || statusCode == 500

    private fun extractErrorDetail(body: String): String {
        if (body.isBlank()) return ""
        val raw = try {
            val obj = JSONObject(body)
            obj.optJSONObject("error")?.optString("message")?.trim().orEmpty()
                .ifBlank { obj.optString("message").trim() }
                .ifBlank { obj.optString("msg").trim() }
        } catch (_: Exception) {
            body.trim().take(220)
        }
        return LogRedactor.sanitize(raw).take(220)
    }

    private fun extractErrorBusinessCode(body: String): String {
        if (body.isBlank()) return ""
        return runCatching {
            val obj = JSONObject(body)
            val errCode = obj.optJSONObject("error")?.opt("code")?.toString()?.trim().orEmpty()
            errCode.ifBlank { obj.opt("code")?.toString()?.trim().orEmpty() }
        }.getOrDefault("")
    }

    private fun mapFirebaseCallableError(errObj: JSONObject): AiCoachException {
        val msg = errObj.optString("message").ifBlank { "AI backend returned an error." }
        val status = errObj.optString("status").uppercase()
        val isKeyConfigError = msg.contains("GEMINI_API_KEY", ignoreCase = true) ||
            msg.contains("ZAI_API_KEY", ignoreCase = true) ||
            msg.contains("OPENAI_API_KEY", ignoreCase = true) ||
            msg.contains("authentication", ignoreCase = true) ||
            msg.contains("access denied", ignoreCase = true) ||
            status == "FAILED_PRECONDITION"
        val formatted = when (status) {
            "UNAUTHENTICATED" -> if (msg.contains("401")) msg else "Authentication required (HTTP 401): $msg Sign in with Firebase Auth to use the AI backend."
            "PERMISSION_DENIED" -> "Access denied (HTTP 403): $msg"
            "RESOURCE_EXHAUSTED" -> "Rate limit or quota exceeded (HTTP 429): $msg"
            "FAILED_PRECONDITION" -> msg
            "INVALID_ARGUMENT" -> "Invalid request: $msg"
            else -> msg
        }
        return AiCoachException(formatted, isConfigurationError = isKeyConfigError)
    }

    private fun mapHttpError(code: Int, body: String, serviceName: String): AiCoachException {
        runCatching {
            val errObj = JSONObject(body).optJSONObject("error")
            if (errObj != null && errObj.has("status")) {
                val statusStr = errObj.optString("status").uppercase()
                if (statusStr in setOf("UNAUTHENTICATED", "PERMISSION_DENIED", "RESOURCE_EXHAUSTED", "FAILED_PRECONDITION", "INVALID_ARGUMENT") &&
                    serviceName == "AI backend"
                ) {
                    return mapFirebaseCallableError(errObj)
                }
            }
        }
        val businessCode = extractErrorBusinessCode(body)
        val detail = extractErrorDetail(body)
        val suffix = if (detail.isNotBlank()) " Details: $detail" else ""
        if (serviceName != "Gemini") {
            when (businessCode) {
                "1000", "1001", "1003", "1005" -> return AiCoachException(
                    message = "Authentication failed (HTTP $code / code $businessCode): Your $serviceName credentials are invalid or expired.$suffix",
                    isConfigurationError = true
                )
                "1220" -> return AiCoachException(
                    message = "Access denied (HTTP $code / code $businessCode): You do not have permission to use this $serviceName resource or model.$suffix",
                    isConfigurationError = true
                )
                "1113", "1302", "1305", "1308", "1309", "1310" -> return AiCoachException(
                    message = "Rate limit or quota exceeded (HTTP $code / code $businessCode) on $serviceName. Please check your billing/quota or retry shortly.$suffix"
                )
            }
        }
        return when (code) {
            400 -> AiCoachException(
                message = "$serviceName rejected the request (HTTP 400).$suffix",
                isConfigurationError = detail.contains("API key", ignoreCase = true) || detail.contains("API_KEY_INVALID", ignoreCase = true)
            )
            401 -> AiCoachException(
                message = "Authentication failed (HTTP 401): Your $serviceName credentials are invalid or expired.$suffix",
                isConfigurationError = true
            )
            403 -> AiCoachException(
                message = "Access denied (HTTP 403): You do not have permission to use this $serviceName resource or model.$suffix",
                isConfigurationError = true
            )
            404 -> AiCoachException(
                message = "Endpoint or model not found (HTTP 404) on $serviceName.$suffix",
                isConfigurationError = true
            )
            429 -> AiCoachException(
                message = "Rate limit or quota exceeded (HTTP 429) on $serviceName. Please check your billing/quota or retry shortly.$suffix"
            )
            in 500..599 -> AiCoachException(
                message = "$serviceName is temporarily unavailable (HTTP $code). Please try again in a moment.$suffix"
            )
            else -> AiCoachException(
                message = "$serviceName request failed (HTTP $code).$suffix"
            )
        }
    }

    // 4b. Audio Transcription via Gemini Multimodal Audio (gemini-3.5-transcribe with safe fallback)
    suspend fun transcribeAudio(audioBytes: ByteArray, mimeType: String = "audio/mp4"): String = withContext(Dispatchers.IO) {
        if (audioBytes.isEmpty()) {
            throw AiCoachException("Recorded audio clip is empty. Please try again.")
        }
        val apiKey = resolveApiKey()
        if (apiKey.isBlank()) {
            throw AiCoachException(
                "Voice transcription requires a Gemini API key in Settings > Gemini AI Intelligence.",
                isConfigurationError = true
            )
        }

        val encodedAudio = Base64.encodeToString(audioBytes, Base64.NO_WRAP)
        val contents = JSONArray().put(JSONObject().apply {
            put("role", "user")
            put("parts", JSONArray().apply {
                put(JSONObject().apply {
                    put("inlineData", JSONObject().apply {
                        put("mimeType", mimeType)
                        put("data", encodedAudio)
                    })
                })
                put(JSONObject().apply {
                    put("text", "Transcribe the spoken audio accurately into clean plain text. Return only the transcription with no extra commentary.")
                })
            })
        })

        val text = callGeminiWithFallback(
            apiKey = apiKey,
            primaryModel = TRANSCRIBE_GEMINI_MODEL,
            systemPrompt = null,
            contents = contents,
            temperature = 0.1,
            responseMimeType = null
        ).trim()

        if (text.isBlank()) {
            throw AiCoachException("Could not detect speech in the recording. Please try again.")
        }
        text
    }

    // 4c. Live Voice Session Check
    suspend fun connectLiveVoiceSession(contextSummary: String): LiveVoiceSession {
        delay(100)
        throw AiCoachException(
            "Real-time Live Voice streaming requires a Gemini Live bidirectional WebSocket session, which is not enabled on the standard REST client. Use text chat or microphone dictation instead."
        )
    }

    // 5. Automated 7/10/30-Day Report Generation
    suspend fun generateReport(
        userId: String,
        metrics: PeriodMetrics,
        goals: List<Goal>
    ): AiReport = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val backendUrl = resolveBackendUrl()
        if (backendUrl.isNotBlank()) {
            val payload = JSONObject().apply {
                put("periodDays", normalizeBackendPeriodDays(metrics.periodDays))
                put("measuredSummary", JSONObject().apply {
                    put("totalPlanned", metrics.totalPlanned)
                    put("completedCount", metrics.completedCount)
                    put("pendingCount", metrics.pendingCount)
                    put("skippedCount", metrics.skippedCount)
                    put("completionRate", metrics.completionRate)
                    put("activeDaysCount", metrics.activeDaysCount)
                    put("totalFocusMinutes", metrics.totalFocusMinutes)
                    put("totalDistractionMinutes", metrics.totalDistractionMinutes)
                })
                put("goals", JSONArray().apply {
                    goals.take(6).forEach { g ->
                        put(JSONObject().apply {
                            put("title", g.title)
                            put("completionPercent", g.completionPercent)
                            put("status", g.status.label)
                        })
                    }
                })
            }
            callBackendJsonOrNull(backendUrl, "generateReport", payload)?.let { json ->
                return@withContext parseReportJson(json, userId, metrics, now)
            }
        }

        val prompt = buildString {
            appendLine("Generate a factual, supportive ${metrics.periodDays}-day personal development report.")
            appendLine("Measured records ONLY (never invent numbers):")
            appendLine("- Completion rate: ${metrics.completionRate}% (${metrics.completedCount} completed, ${metrics.pendingCount} pending, ${metrics.skippedCount} skipped out of ${metrics.totalPlanned} planned)")
            appendLine("- Focus minutes: ${metrics.totalFocusMinutes}, Distraction minutes: ${metrics.totalDistractionMinutes}, Active days: ${metrics.activeDaysCount}")
            appendLine("- Goals: ${goals.take(6).joinToString { "${it.title}: ${it.completionPercent}% (${it.status.label})" }}")
            appendLine("Return strict JSON: {\"summary\": \"...\", \"strengths\": [\"...\"], \"improvements\": [\"...\"], \"obstacles\": [\"...\"], \"recommendations\": [\"...\"], \"nextPeriodPlan\": \"...\"}")
        }
        executeDirectStructuredJson(MASTER_SYSTEM_PROMPT, prompt)?.let { json ->
            return@withContext parseReportJson(json, userId, metrics, now)
        }

        AiReport(
            id = "rep_${UUID.randomUUID().toString().replace("-", "").take(16)}",
            userId = userId,
            periodDays = metrics.periodDays,
            title = "${metrics.periodDays}-Day Development Report",
            summary = "Across this ${metrics.periodDays}-day cycle, you logged ${metrics.totalPlanned} planned tasks with a ${metrics.completionRate}% completion rate and ${metrics.totalFocusMinutes} focused deep-work minutes.",
            completionRate = metrics.completionRate,
            completedCount = metrics.completedCount,
            pendingCount = metrics.pendingCount,
            skippedCount = metrics.skippedCount,
            totalFocusMinutes = metrics.totalFocusMinutes,
            strengths = listOf(
                "Logged ${metrics.completedCount} completed milestones & daily tasks.",
                "Maintained ${metrics.activeDaysCount} active tracking days."
            ),
            improvements = listOf(
                if (metrics.skippedCount > 0) "${metrics.skippedCount} tasks were skipped. Use smaller time estimates." else "Continue building sustainable daily consistency."
            ),
            obstacles = listOf(
                "Balancing busy schedules with planned focus slots."
            ),
            recommendations = listOf(
                "Prioritize one high-impact task each morning.",
                "Review weekly goals every Sunday to rebalance upcoming milestones."
            ),
            nextPeriodPlan = "Focus on steady completion of your highest priority active goal over the next ${metrics.periodDays} days.",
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
    ): GoalPrediction = withContext(Dispatchers.IO) {
        if (!basePrediction.hasSufficientData) return@withContext basePrediction
        val backendUrl = resolveBackendUrl()
        if (backendUrl.isNotBlank()) {
            val payload = JSONObject().apply {
                put("goalId", goal.id)
                put("goalSnapshot", JSONObject().apply {
                    put("title", goal.title)
                    put("category", goal.category.label)
                    put("currentProgressPercent", basePrediction.currentProgressPercent)
                    put("expectedProgressPercent", basePrediction.expectedProgressPercent)
                    put("onTrack", basePrediction.onTrack)
                    put("estimatedCompletionDateLabel", basePrediction.estimatedCompletionDateLabel)
                    put("remainingTasksCount", basePrediction.remainingTasksCount)
                    put("milestonesCompleted", milestones.count { it.completed })
                    put("milestonesTotal", milestones.size)
                    put("tasksTotal", tasks.size)
                })
            }
            callBackendJsonOrNull(backendUrl, "predictProgress", payload)?.let { json ->
                return@withContext parseGoalPredictionJson(json, basePrediction)
            }
        }

        val prompt = buildString {
            appendLine("Review this statistical goal forecast and suggest 2-3 practical adjustments (estimates only, no guarantees):")
            appendLine("Goal: ${goal.title} (${goal.category.label}), Current progress: ${basePrediction.currentProgressPercent}%, Expected: ${basePrediction.expectedProgressPercent}%")
            appendLine("On track: ${basePrediction.onTrack}, Estimated completion: ${basePrediction.estimatedCompletionDateLabel}, Remaining tasks: ${basePrediction.remainingTasksCount}")
            appendLine("Milestones completed: ${milestones.count { it.completed }}/${milestones.size}, Tasks total: ${tasks.size}")
            appendLine("Return strict JSON: {\"potentialProblems\": [\"...\"], \"suggestedAdjustments\": [\"...\"]}")
        }
        executeDirectStructuredJson(MASTER_SYSTEM_PROMPT, prompt)?.let { json ->
            return@withContext parseGoalPredictionJson(json, basePrediction)
        }

        val defaultProblems = if (!basePrediction.onTrack) {
            listOf("Velocity is currently below the pace needed to meet target date.")
        } else {
            listOf("Potential burnout if daily scheduled load increases abruptly.")
        }
        val defaultAdjustments = if (!basePrediction.onTrack) {
            listOf("Break down remaining tasks into smaller 20-minute sessions.", "Consider extending target date by 1-2 weeks for sustainable progress.")
        } else {
            listOf("Maintain steady daily pace; avoid scheduling over 90 minutes per day.")
        }

        basePrediction.copy(
            potentialProblems = defaultProblems,
            suggestedAdjustments = defaultAdjustments
        )
    }

    // 7. Smart Recovery Engine
    suspend fun suggestRecovery(
        goal: Goal?,
        missedTasks: List<DailyTask>,
        userContext: String,
        profile: UserProfile?
    ): RecoveryPlan = withContext(Dispatchers.IO) {
        val backendUrl = resolveBackendUrl()
        if (backendUrl.isNotBlank()) {
            val payload = JSONObject().apply {
                if (userContext.isNotBlank()) put("userContext", userContext)
                if (goal != null) put("goalTitle", goal.title)
                put("availableDailyHours", profile?.availableDailyHours ?: 2.0)
                put("missedTasks", JSONArray().apply {
                    missedTasks.take(10).forEach { t ->
                        put(JSONObject().apply {
                            put("title", t.title)
                            put("plannedMinutes", t.plannedMinutes)
                            put("priority", t.priority.name)
                            put("status", t.status.name)
                        })
                    }
                })
            }
            callBackendJsonOrNull(backendUrl, "suggestRecovery", payload)?.let { json ->
                return@withContext parseRecoveryPlanJson(json, goal, missedTasks)
            }
        }

        val prompt = buildString {
            appendLine("The user missed or skipped ${missedTasks.size} recent task(s). Design a gentle, realistic recovery plan without blame.")
            if (goal != null) appendLine("Related goal: ${goal.title}")
            appendLine("Missed/skipped tasks:")
            missedTasks.take(6).forEach { appendLine("- ${it.title} (${it.plannedMinutes}m, Priority: ${it.priority.label})") }
            if (userContext.isNotBlank()) appendLine("User context: $userContext")
            appendLine("Available daily hours: ${profile?.availableDailyHours ?: 2.0}")
            appendLine("Return strict JSON: {\"explanation\": \"...\", \"adjustedTasks\": [{\"title\": \"...\", \"description\": \"...\", \"plannedMinutes\": 20, \"priority\": \"MEDIUM\", \"dayOffset\": 0, \"scheduledTimeLabel\": \"09:30 AM\"}]}")
        }
        executeDirectStructuredJson(MASTER_SYSTEM_PROMPT, prompt)?.let { json ->
            return@withContext parseRecoveryPlanJson(json, goal, missedTasks)
        }

        val adjusted = missedTasks.take(4).mapIndexed { i, t ->
            DraftTask(
                id = UUID.randomUUID().toString().replace("-", ""),
                title = "Catch up: ${t.title}".take(150),
                description = "Focus on the core essential step (shortened session to protect energy).",
                plannedMinutes = (t.plannedMinutes * 0.75).toInt().coerceIn(15, 45),
                priority = t.priority,
                dayOffset = i % 3,
                scheduledTimeLabel = if (i % 2 == 0) "10:00 AM" else "03:00 PM"
            )
        }

        RecoveryPlan(
            goalId = goal?.id,
            goalTitle = goal?.title ?: "Daily Planner Recovery",
            missedCount = missedTasks.size,
            explanation = "We have spaced out your missed tasks over the next few days in shorter blocks so you can rebuild momentum smoothly.",
            adjustedTasks = adjusted
        )
    }

    // 8. AI Outdoor & Extracurricular Activity Analysis
    suspend fun analyseOutdoorActivities(
        records: List<OutdoorActivityRecord>,
        goals: List<Goal>,
        profile: UserProfile?
    ): OutdoorAiAnalysisResult = withContext(Dispatchers.IO) {
        if (records.isEmpty()) {
            return@withContext OutdoorAiAnalysisResult(
                hasSufficientData = false,
                totalSessions = 0,
                gpsSessionsCount = 0,
                extracurricularCount = 0,
                totalDistanceKm = 0.0,
                totalDurationMinutes = 0,
                summary = "No outdoor or extracurricular sessions recorded yet. Track a GPS activity or log an extracurricular session to unlock personalised AI analysis.",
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

        val backendUrl = resolveBackendUrl()
        if (backendUrl.isNotBlank()) {
            val payload = JSONObject().apply {
                put("measuredSummary", JSONObject().apply {
                    put("totalSessions", records.size)
                    put("gpsSessionsCount", gpsRecords.size)
                    put("extracurricularCount", extraRecords.size)
                    put("totalDistanceKm", totalDistanceKm)
                    put("totalDurationMinutes", totalDurationMin)
                })
                put("outdoorRecords", JSONArray().apply {
                    records.take(15).forEach { r ->
                        put(JSONObject().apply {
                            put("title", r.displayTitle())
                            put("recordKind", r.recordKind.name)
                            put("activityType", r.activityType.label)
                            put("durationMinutes", r.durationSeconds / 60L)
                            put("distanceMeters", r.distanceMeters)
                        })
                    }
                })
                put("activeGoals", JSONArray().apply {
                    goals.take(6).forEach { g -> put(g.title) }
                })
            }
            callBackendJsonOrNull(backendUrl, "analyseOutdoorActivities", payload)?.let { json ->
                return@withContext parseOutdoorAnalysisJson(json, records, gpsRecords.size, extraRecords.size, totalDistanceKm, totalDurationMin)
            }
        }

        val prompt = buildString {
            appendLine("Analyse this user's REAL saved outdoor and extracurricular activity history. Never invent sessions, distances, or paces. Note that GPS values are estimates.")
            appendLine("Measured Summary:")
            appendLine("- Total saved records: ${records.size} (${gpsRecords.size} GPS, ${extraRecords.size} extracurricular)")
            appendLine("- Total GPS distance: ${"%.2f".format(totalDistanceKm)} km | Total duration: $totalDurationMin minutes")
            if (profile != null) appendLine("- Coaching tone: ${profile.aiTone.label}")
            appendLine("Return strict JSON: {\"summary\": \"...\", \"strengths\": [\"...\"], \"paceAndConsistencyTrends\": [\"...\"], \"participationPatterns\": [\"...\"], \"recommendations\": [\"...\"]}")
        }
        executeDirectStructuredJson(MASTER_SYSTEM_PROMPT, prompt)?.let { json ->
            return@withContext parseOutdoorAnalysisJson(json, records, gpsRecords.size, extraRecords.size, totalDistanceKm, totalDurationMin)
        }

        OutdoorAiAnalysisResult(
            hasSufficientData = true,
            totalSessions = records.size,
            gpsSessionsCount = gpsRecords.size,
            extracurricularCount = extraRecords.size,
            totalDistanceKm = totalDistanceKm,
            totalDurationMinutes = totalDurationMin,
            summary = "You have recorded ${records.size} total activity sessions (${gpsRecords.size} GPS workouts covering ${"%.2f".format(totalDistanceKm)} km, plus ${extraRecords.size} extracurricular activities).",
            strengths = listOf(
                "Logged $totalDurationMin minutes of positive physical & extracurricular engagement.",
                "Consistent habit tracking across multiple disciplines."
            ),
            paceAndConsistencyTrends = listOf(
                "Steady activity distribution supporting cognitive wellness."
            ),
            participationPatterns = listOf(
                "Balanced mix of GPS movement and community/learning activities."
            ),
            recommendations = listOf(
                "Aim for 2–3 outdoor movement sessions per week to boost focus energy.",
                "Stay hydrated and take rest days between intense workouts."
            )
        )
    }

    // Home Dashboard Daily Insight
    suspend fun generateDailyInsight(contextSummary: String): String = withContext(Dispatchers.IO) {
        val prompt = "In 2 short, warm, actionable sentences (max 220 characters), give today's personalized development insight strictly based on this user context:\n$contextSummary"
        val backendUrl = resolveBackendUrl()
        if (backendUrl.isNotBlank()) {
            val backendProvider = resolveBackendProvider()
            val payload = JSONObject().apply {
                put("message", prompt)
                put("history", JSONArray())
                put("contextSummary", contextSummary)
                put("model", if (backendProvider == AiBackendProvider.ZAI) CoachModelMode.FAST.zaiModelName else DEFAULT_GEMINI_MODEL)
                put("mode", CoachModelMode.FAST.name)
                if (backendProvider != AiBackendProvider.AUTO) {
                    put("provider", backendProvider.wireValue)
                }
            }
            callBackendJsonOrNull(backendUrl, "coachChat", payload)?.let { result ->
                val reply = result.optString("reply", "").trim()
                if (reply.isNotBlank()) return@withContext reply.take(240)
                throw AiCoachException("AI backend returned an empty daily insight.")
            }
        }

        executeDirectPlainText(MASTER_SYSTEM_PROMPT, prompt)?.let { reply ->
            if (reply.isNotBlank()) return@withContext reply.take(240)
            throw AiCoachException("AI provider returned an empty daily insight.")
        }
        "Focus on your primary goal first today. Small consistent daily actions compound into extraordinary long-term progress."
    }

    // Validate backend reachability + auth without incurring paid AI calls
    suspend fun testBackendConnection(configuredUrl: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val trimmedUrl = configuredUrl.trim()
            if (trimmedUrl.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Backend endpoint URL cannot be blank."))
            }
            val (endpoint, code, rawBody) = executeBackendPost(
                configuredUrl = trimmedUrl,
                functionName = "coachChat",
                dataPayload = JSONObject().apply { put("message", "") }
            )
            val status = runCatching { JSONObject(rawBody).optJSONObject("error")?.optString("status").orEmpty() }.getOrDefault("")
            when {
                code in 200..299 || (code == 400 && status == "INVALID_ARGUMENT") ->
                    Result.success("Connected & authenticated with Cloud Function endpoint: $endpoint")
                code == 401 ->
                    Result.failure(AiCoachException("Endpoint reachable, but Firebase Auth sign-in is required (HTTP 401). Sign in via Google, Email, or Phone first."))
                code == 404 ->
                    Result.failure(AiCoachException("Endpoint reachable on host, but function not found (HTTP 404) at $endpoint."))
                else ->
                    Result.failure(mapHttpError(code, rawBody, "AI backend"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // Validate encrypted stored Gemini key without returning plaintext to UI
    suspend fun testConfiguredApiKey(): Result<String> {
        val key = resolveApiKey()
        if (key.isBlank()) {
            return Result.failure(IllegalArgumentException("No Gemini API key configured in Android Keystore."))
        }
        return testApiKey(key)
    }

    // Validate OpenAI-compatible / Z.AI endpoint & key
    suspend fun testConfiguredOpenAiCompatibleKey(
        baseUrlOverride: String? = null,
        modelOverride: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        val key = resolveOpenAiCompatibleApiKey()
        if (key.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("No OpenAI-compatible API key configured in Android Keystore."))
        }
        val baseUrl = baseUrlOverride?.trim()?.takeIf { it.isNotBlank() } ?: resolveOpenAiCompatibleBaseUrl()
        val model = modelOverride?.trim()?.takeIf { it.isNotBlank() } ?: resolveOpenAiCompatibleModel(CoachModelMode.BALANCED)
        openAiCompatibleClient.testConnection(baseUrl, key, model)
    }

    suspend fun testOpenAiCompatibleKey(
        apiKey: String,
        baseUrl: String? = null,
        model: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = sanitizeApiKey(apiKey)
        if (cleanKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("OpenAI-compatible API key cannot be blank."))
        }
        val resolvedBaseUrl = baseUrl?.trim()?.takeIf { it.isNotBlank() } ?: resolveOpenAiCompatibleBaseUrl()
        val resolvedModel = model?.trim()?.takeIf { it.isNotBlank() } ?: resolveOpenAiCompatibleModel(CoachModelMode.BALANCED)
        openAiCompatibleClient.testConnection(resolvedBaseUrl, cleanKey, resolvedModel)
    }

    // Gemini API Key Validation Check
    suspend fun testApiKey(apiKey: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val trimmedKey = sanitizeApiKey(apiKey)
            if (trimmedKey.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Gemini API key cannot be blank."))
            }

            val url = "${geminiBaseUrl.trimEnd('/')}/models?pageSize=5"
            val request = Request.Builder()
                .url(url)
                .addHeader("x-goog-api-key", trimmedKey)
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    Result.success("Connected to Gemini AI successfully! Models accessible.")
                } else {
                    val body = response.body?.string().orEmpty()
                    Result.failure(mapHttpError(response.code, body, "Gemini"))
                }
            }
        } catch (e: SocketTimeoutException) {
            Result.failure(AiCoachException("Connection timed out while checking Gemini API key.", cause = e))
        } catch (e: UnknownHostException) {
            Result.failure(AiCoachException("Unable to reach Gemini API. Check your internet connection.", cause = e))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun normalizeBackendPeriodDays(periodDays: Int): Int =
        when (periodDays) {
            7, 10, 30 -> periodDays
            else -> listOf(7, 10, 30).minByOrNull { kotlin.math.abs(it - periodDays) } ?: 7
        }

    private fun parseGoalBreakdownJson(
        jsonResponse: JSONObject,
        goalId: String?,
        goalTitle: String,
        goalDescription: String,
        category: GoalCategory,
        priority: Priority,
        targetDateEpochDay: Long,
        daysUntilTarget: Long
    ): GoalBreakdownDraft {
        val timeline = jsonResponse.optString("suggestedTimeline", "Structured $daysUntilTarget-day roadmap")
        val weeklyPlan = jsonResponse.optJSONArray("weeklyPlanSummary").toStringList()
        val milestonesArr = jsonResponse.optJSONArray("milestones") ?: JSONArray()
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
        if (milestones.isEmpty()) {
            throw AiCoachException("AI roadmap response contained no milestones.")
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

    private fun parseDailyPlanJson(json: JSONObject, dateEpochDay: Long): DailyPlanDraft {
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
        if (tasks.isEmpty()) {
            throw AiCoachException("AI daily plan response contained no tasks.")
        }
        return DailyPlanDraft(dateEpochDay = dateEpochDay, summary = summary, tasks = tasks)
    }

    private fun parsePerformanceAnalysisJson(json: JSONObject, metrics: PeriodMetrics): PerformanceAnalysisResult {
        return PerformanceAnalysisResult(
            periodDays = metrics.periodDays,
            hasSufficientData = json.optBoolean("hasSufficientData", true),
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

    private fun parseReportJson(
        json: JSONObject,
        userId: String,
        metrics: PeriodMetrics,
        now: Long
    ): AiReport {
        val title = json.optString("title").trim().ifBlank { "${metrics.periodDays}-Day Development Report" }
        return AiReport(
            id = "rep_${UUID.randomUUID().toString().replace("-", "").take(16)}",
            userId = userId,
            periodDays = metrics.periodDays,
            title = title,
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

    private fun parseGoalPredictionJson(json: JSONObject, basePrediction: GoalPrediction): GoalPrediction {
        val problems = json.optJSONArray("potentialProblems").toStringList(5)
        val adjustments = json.optJSONArray("suggestedAdjustments").toStringList(5)
        val confidenceExplanation = json.optString("confidenceExplanation").trim()
        return basePrediction.copy(
            methodExplanation = confidenceExplanation.ifBlank { basePrediction.methodExplanation },
            potentialProblems = problems.ifEmpty { basePrediction.potentialProblems },
            suggestedAdjustments = adjustments.ifEmpty { basePrediction.suggestedAdjustments }
        )
    }

    private fun parseRecoveryPlanJson(
        json: JSONObject,
        goal: Goal?,
        missedTasks: List<DailyTask>
    ): RecoveryPlan {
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
        if (adjusted.isEmpty()) {
            throw AiCoachException("AI recovery response contained no adjusted tasks.")
        }
        return RecoveryPlan(
            goalId = goal?.id,
            goalTitle = goal?.title ?: "Daily Planner Recovery",
            missedCount = missedTasks.size,
            explanation = explanation,
            adjustedTasks = adjusted
        )
    }

    private fun parseOutdoorAnalysisJson(
        json: JSONObject,
        records: List<OutdoorActivityRecord>,
        gpsCount: Int,
        extraCount: Int,
        totalDistanceKm: Double,
        totalDurationMin: Int
    ): OutdoorAiAnalysisResult {
        return OutdoorAiAnalysisResult(
            hasSufficientData = true,
            totalSessions = records.size,
            gpsSessionsCount = gpsCount,
            extracurricularCount = extraCount,
            totalDistanceKm = totalDistanceKm,
            totalDurationMinutes = totalDurationMin,
            summary = json.optString("summary", "Analysis based on your ${records.size} saved outdoor and extracurricular session(s)."),
            strengths = json.optJSONArray("strengths").toStringList(6),
            paceAndConsistencyTrends = json.optJSONArray("paceAndConsistencyTrends").toStringList(6),
            participationPatterns = json.optJSONArray("participationPatterns").toStringList(6),
            recommendations = json.optJSONArray("recommendations").toStringList(6)
        )
    }

    private fun buildGenerateContentJson(
        systemPrompt: String?,
        contents: JSONArray,
        temperature: Double,
        responseMimeType: String?,
        enableSearchTool: Boolean = false
    ): JSONObject = JSONObject().apply {
        if (!systemPrompt.isNullOrBlank()) {
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().apply {
                    put("text", systemPrompt)
                }))
            })
        }
        put("contents", contents)
        put("generationConfig", JSONObject().apply {
            put("temperature", temperature)
            if (!responseMimeType.isNullOrBlank()) {
                put("responseMimeType", responseMimeType)
            }
        })
        if (enableSearchTool) {
            put("tools", JSONArray().put(JSONObject().apply {
                put("google_search", JSONObject())
            }))
        }
    }

    private suspend fun executeGenerateContentOnce(
        apiKey: String,
        model: String,
        systemPrompt: String?,
        contents: JSONArray,
        temperature: Double,
        responseMimeType: String?
    ): String {
        val requestJson = buildGenerateContentJson(
            systemPrompt = systemPrompt,
            contents = contents,
            temperature = temperature,
            responseMimeType = responseMimeType
        )
        val url = "${geminiBaseUrl.trimEnd('/')}/models/$model:generateContent"
        val request = Request.Builder()
            .url(url)
            .addHeader("x-goog-api-key", apiKey)
            .addHeader("Content-Type", "application/json")
            .post(requestJson.toString().toRequestBody("application/json".toMediaType()))
            .build()

        return executeAiCall("Gemini") {
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val mapped = mapHttpError(response.code, body, "Gemini")
                    throw HttpStatusException(response.code, body, mapped)
                }
                extractCandidateText(JSONObject(body))
            }
        }
    }

    private suspend fun callGeminiWithFallback(
        apiKey: String,
        primaryModel: String,
        systemPrompt: String?,
        contents: JSONArray,
        temperature: Double,
        responseMimeType: String?
    ): String {
        return try {
            executeGenerateContentOnce(
                apiKey = apiKey,
                model = primaryModel,
                systemPrompt = systemPrompt,
                contents = contents,
                temperature = temperature,
                responseMimeType = responseMimeType
            )
        } catch (err: HttpStatusException) {
            if (primaryModel != DEFAULT_GEMINI_MODEL && shouldFallbackModel(err.statusCode)) {
                logWarning("Falling back from $primaryModel to $DEFAULT_GEMINI_MODEL after HTTP ${err.statusCode}.")
                try {
                    executeGenerateContentOnce(
                        apiKey = apiKey,
                        model = DEFAULT_GEMINI_MODEL,
                        systemPrompt = systemPrompt,
                        contents = contents,
                        temperature = temperature,
                        responseMimeType = responseMimeType
                    )
                } catch (fallbackErr: HttpStatusException) {
                    throw fallbackErr.mapped
                }
            } else {
                throw err.mapped
            }
        }
    }

    // HTTP Helper: Structured JSON Call
    private suspend fun callGeminiJson(apiKey: String, model: String, systemPrompt: String, userPrompt: String): JSONObject {
        val contents = JSONArray().put(JSONObject().apply {
            put("role", "user")
            put("parts", JSONArray().put(JSONObject().apply {
                put("text", userPrompt)
            }))
        })
        val rawText = callGeminiWithFallback(
            apiKey = apiKey,
            primaryModel = model,
            systemPrompt = systemPrompt,
            contents = contents,
            temperature = 0.4,
            responseMimeType = "application/json"
        )
        return try {
            extractJsonObject(rawText)
        } catch (e: JSONException) {
            throw AiCoachException("Malformed JSON response received from Gemini. Please try again.", cause = e)
        }
    }

    // HTTP Helper: Plain Text Call
    private suspend fun callGeminiText(apiKey: String, model: String, systemPrompt: String, userPrompt: String): String {
        val contents = JSONArray().put(JSONObject().apply {
            put("role", "user")
            put("parts", JSONArray().put(JSONObject().apply {
                put("text", userPrompt)
            }))
        })
        return callGeminiWithFallback(
            apiKey = apiKey,
            primaryModel = model,
            systemPrompt = systemPrompt,
            contents = contents,
            temperature = 0.5,
            responseMimeType = null
        )
    }

    // Heuristic Fallback Generators
    private fun generateHeuristicGoalBreakdown(
        goalId: String?,
        goalTitle: String,
        goalDescription: String,
        category: GoalCategory,
        priority: Priority,
        targetDateEpochDay: Long,
        daysUntilTarget: Long
    ): GoalBreakdownDraft {
        val weekCount = (daysUntilTarget / 7).coerceIn(2, 6).toInt()
        val timeline = "Structured $weekCount-week progression towards $goalTitle"
        val weeklyPlan = (1..weekCount).map { w ->
            when (w) {
                1 -> "Week 1: Fundamentals & setup"
                2 -> "Week 2: Core skill development & active practice"
                3 -> "Week 3: Deepening proficiency & consistency"
                else -> "Week $w: Final milestones & mastery"
            }
        }

        val milestone1Tasks = listOf(
            DraftTask(
                id = UUID.randomUUID().toString().replace("-", ""),
                title = "Define concrete outcome for $goalTitle",
                description = "Clarify your exact success criteria and gather starter materials.",
                plannedMinutes = 30,
                priority = Priority.HIGH,
                dayOffset = 0,
                scheduledTimeLabel = "09:00 AM"
            ),
            DraftTask(
                id = UUID.randomUUID().toString().replace("-", ""),
                title = "Complete initial 30-minute foundational session",
                description = "Focus on the first essential learning step without distraction.",
                plannedMinutes = 30,
                priority = Priority.HIGH,
                dayOffset = 1,
                scheduledTimeLabel = "10:00 AM"
            )
        )

        val milestone2Tasks = listOf(
            DraftTask(
                id = UUID.randomUUID().toString().replace("-", ""),
                title = "Active practice & application sprint",
                description = "Apply what you have learned into a concrete deliverable.",
                plannedMinutes = 45,
                priority = Priority.MEDIUM,
                dayOffset = 3,
                scheduledTimeLabel = "09:30 AM"
            ),
            DraftTask(
                id = UUID.randomUUID().toString().replace("-", ""),
                title = "Mid-point review & gap identification",
                description = "Evaluate what went well and what needs extra attention.",
                plannedMinutes = 25,
                priority = Priority.MEDIUM,
                dayOffset = 5,
                scheduledTimeLabel = "11:00 AM"
            )
        )

        val milestone3Tasks = listOf(
            DraftTask(
                id = UUID.randomUUID().toString().replace("-", ""),
                title = "Complete final project or milestone deliverable",
                description = "Bring together all skills to finalize the goal objective.",
                plannedMinutes = 60,
                priority = Priority.HIGH,
                dayOffset = 7,
                scheduledTimeLabel = "09:00 AM"
            )
        )

        val milestones = listOf(
            DraftMilestone(
                id = UUID.randomUUID().toString().replace("-", ""),
                title = "Phase 1: Foundation & Baseline",
                description = "Establish clear initial footing and necessary resources.",
                targetWeek = 1,
                tasks = milestone1Tasks
            ),
            DraftMilestone(
                id = UUID.randomUUID().toString().replace("-", ""),
                title = "Phase 2: Core Execution & Momentum",
                description = "Build consistent execution rhythm and intermediate output.",
                targetWeek = 2,
                tasks = milestone2Tasks
            ),
            DraftMilestone(
                id = UUID.randomUUID().toString().replace("-", ""),
                title = "Phase 3: Completion & Review",
                description = "Achieve the target milestone and measure final outcome.",
                targetWeek = weekCount,
                tasks = milestone3Tasks
            )
        )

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

    private fun generateHeuristicDailyPlan(
        dateEpochDay: Long,
        activeGoals: List<Goal>,
        availableHours: Double,
        prefTime: String
    ): DailyPlanDraft {
        val totalMinutes = (availableHours * 60).toInt().coerceIn(45, 240)
        val tasks = mutableListOf<DraftTask>()

        if (activeGoals.isNotEmpty()) {
            activeGoals.take(2).forEachIndexed { index, g ->
                val duration = if (index == 0) (totalMinutes * 0.55).toInt().coerceIn(25, 60) else (totalMinutes * 0.35).toInt().coerceIn(20, 45)
                tasks.add(
                    DraftTask(
                        id = UUID.randomUUID().toString().replace("-", ""),
                        title = "Focus on: ${g.title}",
                        description = "Make concrete progress on ${g.category.label} priority.",
                        plannedMinutes = duration,
                        priority = g.priority,
                        dayOffset = 0,
                        scheduledTimeLabel = if (index == 0) "09:00 AM" else "02:00 PM"
                    )
                )
            }
        } else {
            tasks.add(
                DraftTask(
                    id = UUID.randomUUID().toString().replace("-", ""),
                    title = "Daily Goal Planning & Organization",
                    description = "Review personal priorities, plan weekly focus, and log today's progress.",
                    plannedMinutes = 30,
                    priority = Priority.HIGH,
                    dayOffset = 0,
                    scheduledTimeLabel = "09:00 AM"
                )
            )
            tasks.add(
                DraftTask(
                    id = UUID.randomUUID().toString().replace("-", ""),
                    title = "Focused Learning or Physical Wellness",
                    description = "Dedicate time to continuous learning or an outdoor walk/run.",
                    plannedMinutes = 30,
                    priority = Priority.MEDIUM,
                    dayOffset = 0,
                    scheduledTimeLabel = "03:00 PM"
                )
            )
        }

        return DailyPlanDraft(
            dateEpochDay = dateEpochDay,
            summary = "Tailored $totalMinutes-minute daily schedule respecting your $prefTime preference.",
            tasks = tasks
        )
    }

    private fun JSONArray?.toStringList(maxCount: Int = 10): List<String> {
        if (this == null) return emptyList()
        return (0 until minOf(length(), maxCount))
            .map { optString(it).trim() }
            .filter { it.isNotBlank() }
    }
}
