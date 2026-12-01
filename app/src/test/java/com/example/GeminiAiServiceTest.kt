package com.example

import com.example.data.remote.AiCoachException
import com.example.data.remote.GeminiAiService
import com.example.domain.analytics.PerformanceAnalyticsEngine
import com.example.domain.model.AiBackendProvider
import com.example.domain.model.CoachMessage
import com.example.domain.model.CoachModelMode
import com.example.domain.model.CoachSender
import com.example.domain.model.DailyTask
import com.example.domain.model.DirectAiProvider
import com.example.domain.model.Goal
import com.example.domain.model.GoalCategory
import com.example.domain.model.GoalPrediction
import com.example.domain.model.GoalStatus
import com.example.domain.model.OutdoorActivityRecord
import com.example.domain.model.OutdoorActivityType
import com.example.domain.model.OutdoorRecordKind
import com.example.domain.model.Priority
import com.example.domain.model.TaskStatus
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import java.time.LocalDate
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GeminiAiServiceTest {

    private val unconfiguredService = GeminiAiService(
        preferencesManager = null,
        buildConfigKey = ""
    )

    @Test
    fun resolveApiKey_returnsEmptyWhenNoBuildConfigKeyOrKeystoreConfigured() = runBlocking {
        val defaultService = GeminiAiService(preferencesManager = null, buildConfigKey = "")
        assertFalse(
            "BuildConfig should no longer embed AI API keys after Stage 1 security migration",
            defaultService.hasBuiltInApiKey()
        )
        val resolved = defaultService.resolveApiKey()
        assertTrue(
            "resolveApiKey must return empty when no key source is configured",
            resolved.isEmpty()
        )
    }

    @Test
    fun resolveApiKey_returnsDirectKeyOverrideWhenProvided() = runBlocking {
        val service = GeminiAiService(
            preferencesManager = null,
            directKeyOverride = "test-direct-key-12345"
        )
        assertEquals("test-direct-key-12345", service.resolveApiKey())
    }

    @Test
    fun resolveApiKey_usesBuiltInKeyFallbackAndMasksHintWhenConfigured() = runBlocking {
        val builtInService = GeminiAiService(
            preferencesManager = null,
            buildConfigKey = "AQ.MockBuiltInKey9876"
        )
        assertTrue(builtInService.hasBuiltInApiKey())
        assertEquals("••••9876", builtInService.builtInKeyMask())
        assertEquals("AQ.MockBuiltInKey9876", builtInService.resolveApiKey())

        val overriddenService = GeminiAiService(
            preferencesManager = null,
            directKeyOverride = "AQ.CustomUserKey1111",
            buildConfigKey = "AQ.MockBuiltInKey9876"
        )
        assertEquals("AQ.CustomUserKey1111", overriddenService.resolveApiKey())
    }

    @Test
    fun logRedactor_masksKnownSecretPatterns() {
        val masked = com.example.data.ai.security.LogRedactor.sanitize(
            "Authorization: Bearer sk-proj-abcdefghij1234 and key AQ.AbcDef123456789 visible"
        )
        assertFalse("Bearer token should be redacted", masked.contains("sk-proj-abcdefghij1234"))
        assertFalse("AQ. key should be redacted", masked.contains("AQ.AbcDef123456789"))
        assertTrue("Redaction placeholder present", masked.contains("[REDACTED"))
    }

    @Test
    fun logRedactor_maskSecretHint_showsOnlyTrailingChars() {
        val hint = com.example.data.ai.security.LogRedactor.maskSecretHint("AQ.AbcDefGhiJkLmNoPqRsT")
        assertTrue("Hint should start with dots", hint.startsWith("••••"))
        assertTrue("Hint should end with last 4 chars", hint.endsWith("RsT"))
        assertFalse("Full key must not appear", hint.contains("AQ."))
    }

    @Test
    fun streamCoachChat_throwsConfigurationErrorWhenKeyAndBackendAreMissing() = runBlocking {
        try {
            unconfiguredService.streamCoachChat(
                userMessage = "I want to learn Python programming.",
                history = emptyList(),
                contextSummary = "Goals (0): None yet.",
                mode = CoachModelMode.BALANCED,
                useGoogleSearch = false
            ).toList()
            fail("Expected AiCoachException when neither backend URL nor Gemini key is configured")
        } catch (e: AiCoachException) {
            assertTrue(e.isConfigurationError)
            assertTrue(
                "Expected clear configuration guidance, got: ${e.message}",
                e.message.orEmpty().contains("Settings", ignoreCase = true)
            )
        }
    }

    @Test
    fun streamCoachChat_streamsGeminiSseWithXGoogApiKeyAndGroundingAndFallbacks() = runBlocking {
        val capturedCalls = mutableListOf<Pair<String, JSONObject>>()
        val capturedKeys = mutableListOf<String?>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1beta/models/") { exchange ->
            val path = exchange.requestURI.path
            val reqBody = exchange.requestBody.bufferedReader().readText()
            val json = JSONObject(reqBody)
            capturedCalls.add(path to json)
            capturedKeys.add(exchange.requestHeaders.getFirst("x-goog-api-key"))

            // Simulate Free Tier Google Search grounding 429 on first attempt
            if (json.has("tools")) {
                val err = """{"error":{"code":429,"message":"Quota exceeded for search grounding"}}""".toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(429, err.size.toLong())
                exchange.responseBody.use { it.write(err) }
                return@createContext
            }

            // Simulate DEEP model (gemini-3.6-flash) temporary 503 -> falls back to gemini-3.5-flash-lite
            if (path.contains("gemini-3.6-flash")) {
                val err = """{"error":{"code":503,"message":"Model busy"}}""".toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(503, err.size.toLong())
                exchange.responseBody.use { it.write(err) }
                return@createContext
            }

            val contents = json.getJSONArray("contents")
            val latestUserText = contents.getJSONObject(contents.length() - 1)
                .getJSONArray("parts").getJSONObject(0).getString("text")
            val reply = when {
                latestUserText.contains("Python", ignoreCase = true) ->
                    "Python Roadmap: Week 1 variables & loops, Week 2 functions & lists."
                latestUserText.contains("study time", ignoreCase = true) ->
                    "Study Schedule: Two focused 45-minute blocks with a 10-minute break."
                else -> "Custom reply for: $latestUserText"
            }
            val mid = reply.length / 2
            val part1 = reply.substring(0, mid)
            val part2 = reply.substring(mid)

            val ssePayload = buildString {
                // Thought-only part should not leak into visible output
                appendLine("data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"internal thought\",\"thought\":true}]}}]}")
                appendLine()
                appendLine("data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":${JSONObject.quote(part1)}}]}}]}")
                appendLine()
                appendLine("data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":${JSONObject.quote(part2)}}]},\"groundingMetadata\":{\"groundingChunks\":[{\"web\":{\"uri\":\"https://docs.python.org\",\"title\":\"Python Docs\"}}]}}]}")
                appendLine()
            }.toByteArray(Charsets.UTF_8)

            exchange.responseHeaders.add("Content-Type", "text/event-stream; charset=utf-8")
            exchange.sendResponseHeaders(200, ssePayload.size.toLong())
            exchange.responseBody.use { it.write(ssePayload) }
        }
        server.start()

        val collectorDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}/v1beta"
            val service = GeminiAiService(
                preferencesManager = null,
                geminiBaseUrl = baseUrl,
                directKeyOverride = "AQ.test-runtime-key",
                buildConfigKey = ""
            )

            // 1. BALANCED mode with useGoogleSearch = true -> retries without tools after 429
            val chunksPython = withContext(collectorDispatcher) {
                service.streamCoachChat(
                    userMessage = "I want to learn Python programming.",
                    history = emptyList(),
                    contextSummary = "User: Alex | Daily Hours: 1.5h | Goals (1): Learn Python [Active, High, 10%]",
                    mode = CoachModelMode.BALANCED,
                    useGoogleSearch = true
                ).toList()
            }

            // 2. DEEP mode -> tries gemini-3.6-flash (503) -> falls back to gemini-3.5-flash-lite (200)
            val chunksStudy = withContext(collectorDispatcher) {
                service.streamCoachChat(
                    userMessage = "I cannot manage my study time.",
                    history = emptyList(),
                    contextSummary = "User: Alex | Daily Hours: 1.5h",
                    mode = CoachModelMode.DEEP,
                    useGoogleSearch = false
                ).toList()
            }

            assertEquals(2, chunksPython.size)
            assertEquals("Python Roadmap: Week 1 variables & loops, Week 2 functions & lists.", chunksPython.last().text)
            assertEquals(1, chunksPython.last().sources.size)
            assertEquals("Python Docs", chunksPython.last().sources.first().title)

            assertEquals(2, chunksStudy.size)
            assertEquals("Study Schedule: Two focused 45-minute blocks with a 10-minute break.", chunksStudy.last().text)
            assertTrue(capturedKeys.all { it == "AQ.test-runtime-key" })
            assertEquals(4, capturedCalls.size)
            assertTrue(capturedCalls[0].first.contains("gemini-3.5-flash-lite:streamGenerateContent"))
            assertTrue(capturedCalls[0].second.has("tools"))
            assertFalse(capturedCalls[1].second.has("tools"))
            assertTrue(capturedCalls[2].first.contains("gemini-3.6-flash:streamGenerateContent"))
            assertTrue(capturedCalls[3].first.contains("gemini-3.5-flash-lite:streamGenerateContent"))
        } finally {
            collectorDispatcher.close()
            server.stop(0)
        }
    }

    @Test
    fun filterRelevantHistory_dropsStaleSessionsAndDuplicateTrailingUserMessages() {
        val now = 1_800_000_000_000L
        val threeHoursMs = 3 * 60 * 60 * 1000L
        val twoMinutesMs = 2 * 60 * 1000L

        val history = listOf(
            CoachMessage(
                id = "old_1",
                userId = "u1",
                sender = CoachSender.USER,
                content = "Old unrelated question",
                createdAtMillis = now - threeHoursMs - twoMinutesMs
            ),
            CoachMessage(
                id = "old_2",
                userId = "u1",
                sender = CoachSender.COACH,
                content = "Old answer",
                createdAtMillis = now - threeHoursMs
            ),
            CoachMessage(
                id = "cur_1",
                userId = "u1",
                sender = CoachSender.USER,
                content = "I want to learn Python",
                createdAtMillis = now - 3 * twoMinutesMs
            ),
            CoachMessage(
                id = "cur_2",
                userId = "u1",
                sender = CoachSender.COACH,
                content = "Start with syntax and loops.",
                createdAtMillis = now - 2 * twoMinutesMs
            ),
            CoachMessage(
                id = "dup_1",
                userId = "u1",
                sender = CoachSender.USER,
                content = "What should I build in week 2?",
                createdAtMillis = now - twoMinutesMs
            ),
            CoachMessage(
                id = "dup_2",
                userId = "u1",
                sender = CoachSender.USER,
                content = "What should I build in week 2?",
                createdAtMillis = now - 30_000L
            )
        )

        val filtered = unconfiguredService.filterRelevantHistory(
            history = history,
            currentUserMessage = "What should I build in week 2?",
            nowMillis = now
        )

        assertEquals(2, filtered.size)
        assertEquals("cur_1", filtered[0].id)
        assertEquals("cur_2", filtered[1].id)
    }

    @Test
    fun streamCoachChat_surfacesHttp401_403_429_500AndMalformedErrors() = runBlocking {
        val statusesAndExpectations = listOf(
            401 to "401",
            403 to "403",
            429 to "429",
            502 to "502"
        )

        for ((status, expectedCode) in statusesAndExpectations) {
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            server.createContext("/v1beta/models/") { exchange ->
                val body = """{"error":{"message":"Simulated failure $status"}}""".toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(status, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            server.start()
            try {
                val baseUrl = "http://127.0.0.1:${server.address.port}/v1beta"
                val service = GeminiAiService(
                    preferencesManager = null,
                    geminiBaseUrl = baseUrl,
                    directKeyOverride = "AQ.test-runtime-key",
                    buildConfigKey = ""
                )
                try {
                    service.streamCoachChat("Hello", emptyList(), "").toList()
                    fail("Expected AiCoachException for HTTP $status")
                } catch (e: AiCoachException) {
                    assertTrue(
                        "Expected $expectedCode in error message, got: ${e.message}",
                        e.message.orEmpty().contains(expectedCode)
                    )
                }
            } finally {
                server.stop(0)
            }
        }

        val badServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        badServer.createContext("/v1beta/models/") { exchange ->
            val body = "data: {not-valid-json}\n\n".toByteArray()
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        badServer.start()
        try {
            val baseUrl = "http://127.0.0.1:${badServer.address.port}/v1beta"
            val service = GeminiAiService(
                preferencesManager = null,
                geminiBaseUrl = baseUrl,
                directKeyOverride = "AQ.test-runtime-key",
                buildConfigKey = ""
            )
            try {
                service.streamCoachChat("Hello", emptyList(), "", mode = CoachModelMode.DEEP, useGoogleSearch = true).toList()
                fail("Expected AiCoachException when both primary and fallback models fail")
            } catch (e: AiCoachException) {
                assertTrue(e.message.orEmpty().contains("malformed", ignoreCase = true))
            }
        } finally {
            badServer.stop(0)
        }
    }

    @Test
    fun structuredJsonAndAudioTranscription_workWithGeminiApiAndMarkdownFences() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1beta/models/") { exchange ->
            val path = exchange.requestURI.path
            val bodyText = exchange.requestBody.bufferedReader().readText()
            val reqJson = JSONObject(bodyText)
            assertEquals("AQ.test-runtime-key", exchange.requestHeaders.getFirst("x-goog-api-key"))

            val textReply = when {
                path.contains("gemini-3.5-transcribe") -> {
                    val parts = reqJson.getJSONArray("contents").getJSONObject(0).getJSONArray("parts")
                    assertTrue(parts.getJSONObject(0).has("inlineData"))
                    "Focus on Android Compose today"
                }
                else -> {
                    // Wrap JSON inside markdown fences to verify resilient JSON extraction
                    """```json
                    {"suggestedTimeline":"3 weeks","weeklyPlanSummary":["Week 1 setup"],"milestones":[{"title":"M1","description":"Basics","targetWeek":1,"tasks":[{"title":"Install SDK","description":"Setup","plannedMinutes":25,"priority":"HIGH","dayOffset":0,"scheduledTimeLabel":"09:00 AM"}]}]}
                    ```""".trimIndent()
                }
            }

            val resp = JSONObject().put(
                "candidates",
                JSONArray().put(
                    JSONObject().put(
                        "content",
                        JSONObject().put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", textReply))
                        )
                    )
                )
            ).toString().toByteArray()

            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.start()

        try {
            val service = GeminiAiService(
                preferencesManager = null,
                geminiBaseUrl = "http://127.0.0.1:${server.address.port}/v1beta",
                directKeyOverride = "AQ.test-runtime-key",
                buildConfigKey = ""
            )

            val transcript = service.transcribeAudio(byteArrayOf(1, 2, 3, 4), "audio/mp4")
            assertEquals("Focus on Android Compose today", transcript)

            val draft = service.breakdownGoal(
                goalId = "g1",
                goalTitle = "Learn Kotlin",
                goalDescription = "Build apps",
                category = GoalCategory.CAREER,
                priority = Priority.HIGH,
                targetDateEpochDay = LocalDate.now().plusDays(21).toEpochDay(),
                profile = null
            )
            assertEquals("M1", draft.milestones.first().title)
            assertEquals("Install SDK", draft.milestones.first().tasks.first().title)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun streamCoachChat_routesThroughSecureBackendEndpointWhenConfigured() = runBlocking {
        var capturedAuthHeader: String? = null
        var capturedPayload: JSONObject? = null
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/coachChat") { exchange ->
            capturedAuthHeader = exchange.requestHeaders.getFirst("Authorization")
            capturedPayload = JSONObject(exchange.requestBody.bufferedReader().readText())
            val resp = """{"result":{"reply":"Backend tailored recovery plan for missed study goal."}}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.start()
        try {
            var capturedAppCheckHeader: String? = null
            server.createContext("/appCheckCapture") { exchange ->
                capturedAppCheckHeader = exchange.requestHeaders.getFirst("X-Firebase-AppCheck")
                val resp = """{"result":{"reply":"App Check verified."}}""".toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, resp.size.toLong())
                exchange.responseBody.use { it.write(resp) }
            }
            val service = GeminiAiService(
                preferencesManager = null,
                buildConfigKey = "",
                backendUrlOverride = "http://127.0.0.1:${server.address.port}/coachChat",
                backendAuthTokenProvider = { "firebase-id-token-123" },
                backendAppCheckTokenProvider = { "appcheck-test-token-xyz" }
            )
            val chunks = service.streamCoachChat(
                userMessage = "I missed my goal yesterday.",
                history = emptyList(),
                contextSummary = "Goals (1): Read Daily [Active]",
                mode = CoachModelMode.BALANCED
            ).toList()

            assertEquals(1, chunks.size)
            assertEquals("Backend tailored recovery plan for missed study goal.", chunks.first().text)
            assertEquals("Bearer firebase-id-token-123", capturedAuthHeader)
            val dataObj = capturedPayload?.getJSONObject("data")
            assertEquals("I missed my goal yesterday.", dataObj?.getString("message"))
            assertEquals("gemini-3.5-flash-lite", dataObj?.getString("model"))

            // Verify App Check header on a separate endpoint call
            val appCheckService = GeminiAiService(
                preferencesManager = null,
                buildConfigKey = "",
                backendUrlOverride = "http://127.0.0.1:${server.address.port}/appCheckCapture",
                backendAuthTokenProvider = { "firebase-id-token-123" },
                backendAppCheckTokenProvider = { "appcheck-test-token-xyz" }
            )
            val appCheckChunks = appCheckService.streamCoachChat(
                userMessage = "Test App Check",
                history = emptyList(),
                contextSummary = "Test",
                mode = CoachModelMode.BALANCED
            ).toList()
            assertEquals(1, appCheckChunks.size)
            assertEquals("appcheck-test-token-xyz", capturedAppCheckHeader)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun unreachableLocalDebugBackend_fallsBackToGeminiApiKeyWhenConfigured() = runBlocking {
        val geminiServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        geminiServer.createContext("/v1beta/models/") { exchange ->
            val resp = """{"candidates":[{"content":{"parts":[{"text":"Direct Gemini fallback works!"}]}}]}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        geminiServer.start()

        val deadBackendServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val deadPort = deadBackendServer.address.port
        deadBackendServer.stop(0)

        try {
            val service = GeminiAiService(
                preferencesManager = null,
                geminiBaseUrl = "http://127.0.0.1:${geminiServer.address.port}/v1beta",
                directKeyOverride = "AQ.test-runtime-key",
                buildConfigKey = "",
                backendUrlOverride = "http://127.0.0.1:$deadPort/lifepath-ai-d1f72/us-central1/coachChat",
                allowLocalHttp = true
            )

            val chunks = service.streamCoachChat(
                userMessage = "Help me plan my day.",
                history = emptyList(),
                contextSummary = "",
                mode = CoachModelMode.BALANCED,
                useGoogleSearch = false
            ).toList()
            assertEquals("Direct Gemini fallback works!", chunks.last().text)

            val insight = service.generateDailyInsight("Goals: 1 active")
            assertEquals("Direct Gemini fallback works!", insight)
        } finally {
            geminiServer.stop(0)
        }
    }

    @Test
    fun heuristicFallbacks_workWhenUnconfigured() = runBlocking {
        val targetEpoch = LocalDate.now().plusDays(30).toEpochDay()
        val draft = unconfiguredService.breakdownGoal(
            goalId = "g123",
            goalTitle = "Master Android Jetpack Compose",
            goalDescription = "Build beautiful modern Android applications",
            category = GoalCategory.CAREER,
            priority = Priority.HIGH,
            targetDateEpochDay = targetEpoch,
            profile = null
        )

        assertNotNull(draft)
        assertEquals("g123", draft.goalId)
        assertEquals("Master Android Jetpack Compose", draft.goalTitle)
        assertTrue("Expected milestones", draft.milestones.size >= 3)
        assertTrue("Expected tasks in first milestone", draft.milestones.first().tasks.isNotEmpty())
        assertTrue("Expected timeline summary", draft.suggestedTimeline.isNotBlank())

        val today = LocalDate.now().toEpochDay()
        val plan = unconfiguredService.generateDailyPlan(today, emptyList(), emptyList(), null)
        assertTrue("Expected daily plan tasks", plan.tasks.isNotEmpty())
        assertTrue("Expected summary", plan.summary.isNotBlank())

        val metrics = PerformanceAnalyticsEngine.computePeriodMetrics(emptyList(), emptyList(), emptyList(), 7, today)
        val analysis = unconfiguredService.analysePerformance(metrics, emptyList(), null)
        assertEquals(7, analysis.periodDays)
        assertFalse(analysis.hasSufficientData)
        assertTrue(analysis.recommendations.isNotEmpty())
    }

    @Test
    fun testApiKey_validatesWithXGoogApiKeyHeaderAndRejectsBlank() = runBlocking {
        assertTrue(unconfiguredService.testApiKey("").isFailure)

        var capturedKeyHeader: String? = null
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1beta/models") { exchange ->
            capturedKeyHeader = exchange.requestHeaders.getFirst("x-goog-api-key")
            val body = """{"models":[{"name":"models/gemini-3.5-flash-lite"}]}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val service = GeminiAiService(
                preferencesManager = null,
                geminiBaseUrl = "http://127.0.0.1:${server.address.port}/v1beta",
                buildConfigKey = ""
            )
            val res = service.testApiKey("AQ.sample-key")
            assertTrue(res.isSuccess)
            assertEquals("AQ.sample-key", capturedKeyHeader)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun backendUrlValidation_supportsEmulatorAndLanInDebugOnlyAndResolvesAllEightEndpoints() {
        assertTrue(GeminiAiService.isValidBackendUrl("https://us-central1-lifepath-ai-d1f72.cloudfunctions.net/coachChat", allowLocalHttp = false))
        assertTrue(GeminiAiService.isValidBackendUrl("http://10.0.2.2:5001/lifepath-ai-d1f72/us-central1/coachChat", allowLocalHttp = true))
        assertTrue(GeminiAiService.isValidBackendUrl("http://10.238.124.128:5001/lifepath-ai-d1f72/us-central1/coachChat", allowLocalHttp = true))
        assertTrue(GeminiAiService.isValidBackendUrl("http://192.168.1.45:5001/lifepath-ai-d1f72/us-central1/coachChat", allowLocalHttp = true))
        assertTrue(GeminiAiService.isValidBackendUrl("http://172.16.0.10:5001/lifepath-ai-d1f72/us-central1/coachChat", allowLocalHttp = true))

        assertFalse(GeminiAiService.isValidBackendUrl("http://10.0.2.2:5001/lifepath-ai-d1f72/us-central1/coachChat", allowLocalHttp = false))
        assertFalse(GeminiAiService.isValidBackendUrl("http://10.238.124.128:5001/lifepath-ai-d1f72/us-central1/coachChat", allowLocalHttp = false))
        assertFalse(GeminiAiService.isValidBackendUrl("http://8.8.8.8:5001/coachChat", allowLocalHttp = true))
        assertFalse(GeminiAiService.isValidBackendUrl("http://example.com/coachChat", allowLocalHttp = true))

        val base = "http://10.0.2.2:5001/lifepath-ai-d1f72/us-central1/coachChat"
        assertEquals("http://10.0.2.2:5001/lifepath-ai-d1f72/us-central1/breakdownGoal", GeminiAiService.resolveFunctionEndpoint(base, "breakdownGoal"))
        assertEquals("http://10.0.2.2:5001/lifepath-ai-d1f72/us-central1/analyseOutdoorActivities", GeminiAiService.resolveFunctionEndpoint("http://10.0.2.2:5001/lifepath-ai-d1f72/us-central1", "analyseOutdoorActivities"))
    }

    @Test
    fun allEightBackendEndpoints_routeCorrectlyAndPropagateErrorsWithoutSilentFallbacks() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val calledPaths = mutableListOf<String>()
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.path
            calledPaths.add(path)
            val req = JSONObject(exchange.requestBody.bufferedReader().readText()).getJSONObject("data")
            val auth = exchange.requestHeaders.getFirst("Authorization")
            if (auth == null || auth == "Bearer expired-token") {
                val err = """{"error":{"status":"UNAUTHENTICATED","message":"Authentication required."}}""".toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(401, err.size.toLong())
                exchange.responseBody.use { it.write(err) }
                return@createContext
            }

            if (path.endsWith("/coachChat") && req.optString("message").isEmpty()) {
                val err = """{"error":{"status":"INVALID_ARGUMENT","message":"message must be a non-empty string."}}""".toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(400, err.size.toLong())
                exchange.responseBody.use { it.write(err) }
                return@createContext
            }

            val resultJson = when {
                path.endsWith("/coachChat") -> JSONObject().put("reply", "Tailored coach answer for ${req.getString("message")}")
                path.endsWith("/breakdownGoal") -> JSONObject(
                    """{"suggestedTimeline":"3 weeks","weeklyPlanSummary":["W1"],"milestones":[{"title":"M1","description":"D","targetWeek":1,"tasks":[{"title":"T1","description":"TD","plannedMinutes":25,"priority":"HIGH","dayOffset":0,"scheduledTimeLabel":"09:00 AM"}]}]}"""
                )
                path.endsWith("/generateDailyPlan") -> JSONObject(
                    """{"summary":"Plan summary","tasks":[{"title":"Study Kotlin","description":"Compose","plannedMinutes":30,"priority":"HIGH","scheduledTimeLabel":"09:00 AM"}]}"""
                )
                path.endsWith("/analysePerformance") -> JSONObject(
                    """{"hasSufficientData":true,"strengths":["Good focus"],"improvementAreas":["Fewer breaks"],"productivityPatterns":["AM"],"recommendations":["Keep going"]}"""
                )
                path.endsWith("/generateReport") -> JSONObject(
                    """{"title":"7-Day Backend Report","summary":"Measured summary","strengths":["S"],"improvements":["I"],"obstacles":["O"],"recommendations":["R"],"nextPeriodPlan":"Next"}"""
                )
                path.endsWith("/predictProgress") -> JSONObject(
                    """{"potentialProblems":["Tight schedule"],"suggestedAdjustments":["Shift 20m"],"confidenceExplanation":"Estimated from completion rate"}"""
                )
                path.endsWith("/suggestRecovery") -> JSONObject(
                    """{"explanation":"Gentle recovery","adjustedTasks":[{"title":"Resume reading","description":"15m","plannedMinutes":15,"priority":"MEDIUM","dayOffset":0,"scheduledTimeLabel":"10:00 AM"}]}"""
                )
                path.endsWith("/analyseOutdoorActivities") -> JSONObject(
                    """{"summary":"2 outdoor sessions","strengths":["Consistent"],"paceAndConsistencyTrends":["Steady"],"participationPatterns":["Morning"],"recommendations":["Warm up"]}"""
                )
                else -> JSONObject()
            }
            val resp = JSONObject().put("result", resultJson).toString().toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.start()

        try {
            val coachEndpoint = "http://127.0.0.1:${server.address.port}/lifepath-ai-d1f72/us-central1/coachChat"
            val service = GeminiAiService(
                preferencesManager = null,
                buildConfigKey = "",
                backendUrlOverride = coachEndpoint,
                backendAuthTokenProvider = { "expired-token" },
                backendForceRefreshTokenProvider = { "fresh-token" },
                allowLocalHttp = true
            )

            val pingResult = service.testBackendConnection(coachEndpoint)
            assertTrue("Expected testBackendConnection success, got: $pingResult", pingResult.isSuccess)

            val today = LocalDate.now().toEpochDay()
            val goal = Goal(
                id = "g1",
                userId = "u1",
                title = "Learn Python",
                description = "Basics",
                category = GoalCategory.SKILLS,
                priority = Priority.HIGH,
                status = GoalStatus.ACTIVE
            )
            val task = DailyTask(id = "t1", userId = "u1", title = "Variables", status = TaskStatus.COMPLETED, scheduledDateEpochDay = today)
            val metrics = PerformanceAnalyticsEngine.computePeriodMetrics(listOf(task), emptyList(), emptyList(), 7, today)

            assertEquals("M1", service.breakdownGoal("g1", "Learn Python", "Basics", GoalCategory.SKILLS, Priority.HIGH, today + 14, null).milestones.first().title)
            assertEquals("Plan summary", service.generateDailyPlan(today, listOf(goal), listOf(task), null).summary)
            assertEquals("Good focus", service.analysePerformance(metrics, listOf(goal), null).strengths.first())
            assertEquals("7-Day Backend Report", service.generateReport("u1", metrics, listOf(goal)).title)
            val pred = service.enrichGoalPrediction(
                goal = goal,
                milestones = emptyList(),
                tasks = listOf(task),
                basePrediction = GoalPrediction(true, 40, 50, false, "Next month", 1, "Medium", "Base", emptyList(), emptyList())
            )
            assertEquals("Tight schedule", pred.potentialProblems.first())
            assertEquals("Gentle recovery", service.suggestRecovery(goal, listOf(task), "", null).explanation)
            val outdoorRes = service.analyseOutdoorActivities(
                records = listOf(
                    OutdoorActivityRecord(id = "o1", userId = "u1", recordKind = OutdoorRecordKind.GPS_OUTDOOR, activityType = OutdoorActivityType.RUNNING, title = "Run", durationSeconds = 900, distanceMeters = 2000.0)
                ),
                goals = listOf(goal),
                profile = null
            )
            assertEquals("2 outdoor sessions", outdoorRes.summary)

            val unauthService = GeminiAiService(
                preferencesManager = null,
                buildConfigKey = "",
                backendUrlOverride = coachEndpoint,
                backendAuthTokenProvider = { null },
                backendForceRefreshTokenProvider = { null },
                allowLocalHttp = true
            )
            try {
                unauthService.generateDailyPlan(today, listOf(goal), listOf(task), null)
                fail("Expected AiCoachException when unauthenticated")
            } catch (e: AiCoachException) {
                assertTrue(e.message.orEmpty().contains("401") || e.message.orEmpty().contains("Authentication"))
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun streamCoachChatAndStructuredJson_supportZaiOpenAiCompatibleDirectExecution() = runBlocking {
        val capturedCalls = mutableListOf<Pair<String?, JSONObject>>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/paas/v4/chat/completions") { exchange ->
            val auth = exchange.requestHeaders.getFirst("Authorization")
            val body = JSONObject(exchange.requestBody.bufferedReader().readText())
            capturedCalls.add(auth to body)

            // Simulate web_search quota 429 on first attempt
            if (body.has("tools")) {
                val err = """{"error":{"code":"1302","message":"Search limit reached"}}""".toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(429, err.size.toLong())
                exchange.responseBody.use { it.write(err) }
                return@createContext
            }

            // Simulate glm-4.5 temporary 503 during DEEP streaming -> fallback to glm-4.5-air
            if (body.optBoolean("stream", false) && body.optString("model") == "glm-4.5") {
                val err = """{"error":{"code":"1305","message":"Model busy"}}""".toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(503, err.size.toLong())
                exchange.responseBody.use { it.write(err) }
                return@createContext
            }

            if (body.optBoolean("stream", false)) {
                val sse = buildString {
                    appendLine("""data: {"choices":[{"delta":{"reasoning_content":"hidden reasoning"}}]}""")
                    appendLine()
                    appendLine("""data: {"choices":[{"delta":{"content":"GLM-4.5 "}}]}""")
                    appendLine()
                    appendLine("""data: {"choices":[{"delta":{"content":"coaching reply"}}],"web_search":[{"title":"Z.AI Guide","link":"https://docs.z.ai"}]}""")
                    appendLine()
                    appendLine("data: [DONE]")
                    appendLine()
                }.toByteArray(Charsets.UTF_8)
                exchange.responseHeaders.add("Content-Type", "text/event-stream; charset=utf-8")
                exchange.sendResponseHeaders(200, sse.size.toLong())
                exchange.responseBody.use { it.write(sse) }
            } else if (body.optJSONObject("response_format")?.optString("type") == "json_object") {
                val jsonContent = """{"suggestedTimeline":"2 weeks","weeklyPlanSummary":["W1"],"milestones":[{"title":"ZAI M1","description":"D","targetWeek":1,"tasks":[{"title":"Task 1","description":"TD","plannedMinutes":25,"priority":"HIGH","dayOffset":0,"scheduledTimeLabel":"09:00 AM"}]}]}"""
                val resp = JSONObject().put(
                    "choices",
                    JSONArray().put(JSONObject().put("message", JSONObject().put("content", jsonContent)))
                ).toString().toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, resp.size.toLong())
                exchange.responseBody.use { it.write(resp) }
            } else {
                val resp = JSONObject().put(
                    "choices",
                    JSONArray().put(JSONObject().put("message", JSONObject().put("content", "OK")))
                ).toString().toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, resp.size.toLong())
                exchange.responseBody.use { it.write(resp) }
            }
        }
        server.start()

        val collectorDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        try {
            val zaiKey = "0123456789abcdef0123456789abcdef.MockZaiKeyToken123456"
            val baseUrl = "http://127.0.0.1:${server.address.port}/api/paas/v4"
            val service = GeminiAiService(
                preferencesManager = null,
                buildConfigKey = "",
                allowLocalHttp = true,
                directProviderOverride = DirectAiProvider.OPENAI_COMPATIBLE,
                openAiCompatibleBaseUrlOverride = baseUrl,
                openAiCompatibleModelOverride = "glm-4.5",
                directOpenAiCompatibleKeyOverride = zaiKey
            )

            val chunks = withContext(collectorDispatcher) {
                service.streamCoachChat(
                    userMessage = "Plan my Python sprint",
                    history = emptyList(),
                    contextSummary = "Goals (1): Learn Python",
                    mode = CoachModelMode.DEEP,
                    useGoogleSearch = true
                ).toList()
            }
            assertEquals("GLM-4.5 coaching reply", chunks.last().text)
            assertEquals("Z.AI Guide", chunks.last().sources.first().title)

            val draft = service.breakdownGoal(
                goalId = "g1",
                goalTitle = "Learn Python",
                goalDescription = "Start",
                category = GoalCategory.SKILLS,
                priority = Priority.HIGH,
                targetDateEpochDay = LocalDate.now().plusDays(14).toEpochDay(),
                profile = null
            )
            assertEquals("ZAI M1", draft.milestones.first().title)

            val connRes = service.testConfiguredOpenAiCompatibleKey()
            assertTrue("Expected Z.AI connection test success, got: $connRes", connRes.isSuccess)
            assertTrue(capturedCalls.all { it.first == "Bearer $zaiKey" })
        } finally {
            collectorDispatcher.close()
            server.stop(0)
        }
    }

    @Test
    fun backendProviderZai_forwardsProviderAndGlmModelToBackendEndpoints() = runBlocking {
        val capturedBodies = mutableListOf<Pair<String, JSONObject>>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.path
            val body = JSONObject(exchange.requestBody.bufferedReader().readText())
            capturedBodies.add(path to body)
            val resultJson = if (path.endsWith("/coachChat")) {
                JSONObject().put("reply", "Z.AI backend reply")
            } else {
                JSONObject("""{"suggestedTimeline":"2w","weeklyPlanSummary":["W1"],"milestones":[{"title":"M1","description":"D","targetWeek":1,"tasks":[{"title":"T1","description":"TD","plannedMinutes":20,"priority":"MEDIUM","dayOffset":0,"scheduledTimeLabel":"09:00 AM"}]}]}""")
            }
            val resp = JSONObject().put("result", resultJson).toString().toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.start()
        try {
            val service = GeminiAiService(
                preferencesManager = null,
                buildConfigKey = "",
                backendUrlOverride = "http://127.0.0.1:${server.address.port}/lifepath-ai-d1f72/us-central1/coachChat",
                backendAuthTokenProvider = { "firebase-id-token-123" },
                allowLocalHttp = true,
                backendProviderOverride = AiBackendProvider.ZAI
            )

            val chunks = service.streamCoachChat("Hi", emptyList(), "", mode = CoachModelMode.FAST).toList()
            assertEquals("Z.AI backend reply", chunks.first().text)
            val chatData = capturedBodies[0].second.getJSONObject("data")
            assertEquals("zai", chatData.getString("provider"))
            assertEquals("glm-4.5-air", chatData.getString("model"))

            val draft = service.breakdownGoal("g1", "Goal", "Desc", GoalCategory.CAREER, Priority.HIGH, LocalDate.now().plusDays(14).toEpochDay(), null)
            assertEquals("M1", draft.milestones.first().title)
            val breakdownData = capturedBodies[1].second.getJSONObject("data")
            assertEquals("zai", breakdownData.getString("provider"))
        } finally {
            server.stop(0)
        }
    }
}
