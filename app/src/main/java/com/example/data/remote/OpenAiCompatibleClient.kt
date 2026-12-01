package com.example.data.remote

import com.example.data.ai.security.LogRedactor
import com.example.domain.model.CoachChatChunk
import com.example.domain.model.CoachMessage
import com.example.domain.model.CoachModelMode
import com.example.domain.model.CoachSender
import com.example.domain.model.GroundedSource
import kotlinx.coroutines.flow.FlowCollector
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.SocketTimeoutException
import java.net.UnknownHostException

internal const val DEFAULT_OPENAI_COMPATIBLE_BASE_URL = "https://api.z.ai/api/paas/v4"
internal const val DEFAULT_ZAI_MODEL = "glm-4.5"
internal const val FAST_ZAI_MODEL = "glm-4.5-air"

internal class OpenAiCompatibleClient(
    private val httpClient: OkHttpClient,
    private val allowLocalHttp: Boolean,
    private val executeCall: suspend (serviceName: String, block: suspend () -> String) -> String,
    private val executeStreamCall: suspend (serviceName: String, block: suspend () -> Unit) -> Unit,
    private val mapHttpError: (code: Int, body: String, serviceName: String) -> AiCoachException,
    private val extractJsonObject: (rawText: String) -> JSONObject,
    private val shouldFallbackModel: (statusCode: Int) -> Boolean,
    private val logWarning: (message: String, error: Throwable?) -> Unit
) {

    fun resolveChatCompletionsUrl(baseUrl: String): String {
        val cleaned = baseUrl.trim().trimEnd('/')
        return if (cleaned.endsWith("/chat/completions")) cleaned else "$cleaned/chat/completions"
    }

    fun resolveModelForMode(configuredModel: String, mode: CoachModelMode): String {
        val trimmed = configuredModel.trim()
        if (trimmed.isBlank() || trimmed == DEFAULT_ZAI_MODEL || trimmed == FAST_ZAI_MODEL) {
            return if (mode == CoachModelMode.FAST) FAST_ZAI_MODEL else DEFAULT_ZAI_MODEL
        }
        return trimmed
    }

    private fun fallbackModelFor(model: String): String? = when {
        model != FAST_ZAI_MODEL && (model.startsWith("glm-") || model == DEFAULT_ZAI_MODEL) -> FAST_ZAI_MODEL
        model == FAST_ZAI_MODEL -> DEFAULT_ZAI_MODEL
        else -> null
    }

    private fun supportsThinkingToggle(model: String, baseUrl: String): Boolean {
        val lowerModel = model.lowercase()
        val lowerUrl = baseUrl.lowercase()
        return lowerModel.startsWith("glm-4.5") ||
            lowerModel.startsWith("glm-4.6") ||
            lowerModel.startsWith("glm-4.7") ||
            lowerModel.startsWith("glm-5") ||
            lowerUrl.contains("api.z.ai") ||
            lowerUrl.contains("bigmodel.cn")
    }

    private fun validateEndpoint(baseUrl: String): String {
        val cleaned = baseUrl.trim().trimEnd('/')
        if (cleaned.isBlank() || !GeminiAiService.isValidBackendUrl(cleaned, allowLocalHttp)) {
            throw AiCoachException(
                "Invalid OpenAI-compatible base URL. Use HTTPS (e.g. https://api.z.ai/api/paas/v4), or local HTTP in debug builds.",
                isConfigurationError = true
            )
        }
        return resolveChatCompletionsUrl(cleaned)
    }

    private fun buildMessages(
        systemPrompt: String?,
        history: List<CoachMessage>,
        userMessage: String
    ): JSONArray = JSONArray().apply {
        if (!systemPrompt.isNullOrBlank()) {
            put(JSONObject().apply {
                put("role", "system")
                put("content", systemPrompt)
            })
        }
        val trimmedHistory = history.dropWhile { it.sender != CoachSender.USER }
        trimmedHistory.forEach { msg ->
            put(JSONObject().apply {
                put("role", if (msg.sender == CoachSender.USER) "user" else "assistant")
                put("content", msg.content)
            })
        }
        put(JSONObject().apply {
            put("role", "user")
            put("content", userMessage)
        })
    }

    private fun buildPayload(
        model: String,
        baseUrl: String,
        messages: JSONArray,
        temperature: Double,
        stream: Boolean,
        enableThinking: Boolean,
        jsonObjectFormat: Boolean = false,
        enableWebSearch: Boolean = false,
        maxTokens: Int? = null
    ): JSONObject = JSONObject().apply {
        put("model", model)
        put("messages", messages)
        put("temperature", temperature)
        put("stream", stream)
        if (maxTokens != null) {
            put("max_tokens", maxTokens)
        }
        if (supportsThinkingToggle(model, baseUrl)) {
            put("thinking", JSONObject().apply {
                put("type", if (enableThinking) "enabled" else "disabled")
            })
        }
        if (jsonObjectFormat) {
            put("response_format", JSONObject().apply {
                put("type", "json_object")
            })
        }
        if (enableWebSearch) {
            put("tools", JSONArray().put(JSONObject().apply {
                put("type", "web_search")
                put("web_search", JSONObject().apply {
                    put("enable", true)
                    put("search_result", true)
                })
            }))
        }
    }

    private fun extractContentFromMessage(messageObj: JSONObject?): String {
        val raw = messageObj?.opt("content") ?: return ""
        if (raw is String) return raw
        if (raw is JSONArray) {
            return buildString {
                for (i in 0 until raw.length()) {
                    val part = raw.optJSONObject(i) ?: continue
                    val text = part.optString("text", "")
                    if (text.isNotEmpty()) append(text)
                }
            }
        }
        return ""
    }

    private fun extractSearchSources(root: JSONObject, out: MutableMap<String, GroundedSource>) {
        val searchArr = root.optJSONArray("web_search") ?: return
        for (i in 0 until searchArr.length()) {
            val item = searchArr.optJSONObject(i) ?: continue
            val uri = item.optString("link").trim().ifBlank { item.optString("uri").trim() }
            if (uri.isNotBlank()) {
                val title = item.optString("title").trim().ifBlank { uri }
                out[uri] = GroundedSource(title = title, uri = uri)
            }
        }
    }

    private fun extractResponseText(root: JSONObject, requireNonEmpty: Boolean = true): String {
        root.optJSONObject("error")?.let { errObj ->
            val msg = LogRedactor.sanitize(errObj.optString("message").ifBlank { "AI provider returned an error." })
            throw AiCoachException("OpenAI-compatible error: $msg")
        }
        val choices = root.optJSONArray("choices")
        if (choices == null || choices.length() == 0) {
            if (requireNonEmpty) throw AiCoachException("AI provider returned no response choices.")
            return ""
        }
        val first = choices.optJSONObject(0)
        val text = extractContentFromMessage(first?.optJSONObject("message"))
        if (requireNonEmpty && text.isBlank()) {
            throw AiCoachException("AI provider returned an empty reply.")
        }
        return text
    }

    suspend fun generateJson(
        baseUrl: String,
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String
    ): JSONObject {
        val messages = buildMessages(systemPrompt, emptyList(), userPrompt)
        val rawText = try {
            callWithFallback(
                baseUrl = baseUrl,
                apiKey = apiKey,
                primaryModel = model,
                messages = messages,
                temperature = 0.4,
                enableThinking = false,
                jsonObjectFormat = true
            )
        } catch (err: AiCoachException) {
            if (err.message.orEmpty().contains("response_format", ignoreCase = true)) {
                callWithFallback(
                    baseUrl = baseUrl,
                    apiKey = apiKey,
                    primaryModel = model,
                    messages = messages,
                    temperature = 0.4,
                    enableThinking = false,
                    jsonObjectFormat = false
                )
            } else {
                throw err
            }
        }
        return try {
            extractJsonObject(rawText)
        } catch (e: JSONException) {
            throw AiCoachException("Malformed JSON response received from AI provider. Please try again.", cause = e)
        }
    }

    suspend fun generateText(
        baseUrl: String,
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String
    ): String {
        val messages = buildMessages(systemPrompt, emptyList(), userPrompt)
        return callWithFallback(
            baseUrl = baseUrl,
            apiKey = apiKey,
            primaryModel = model,
            messages = messages,
            temperature = 0.5,
            enableThinking = false,
            jsonObjectFormat = false
        )
    }

    private suspend fun callOnce(
        endpoint: String,
        baseUrl: String,
        apiKey: String,
        model: String,
        messages: JSONArray,
        temperature: Double,
        enableThinking: Boolean,
        jsonObjectFormat: Boolean,
        maxTokens: Int? = null
    ): String {
        val payload = buildPayload(
            model = model,
            baseUrl = baseUrl,
            messages = messages,
            temperature = temperature,
            stream = false,
            enableThinking = enableThinking,
            jsonObjectFormat = jsonObjectFormat,
            maxTokens = maxTokens
        )
        val request = Request.Builder()
            .url(endpoint)
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        return executeCall("OpenAI-compatible AI") {
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val mapped = mapHttpError(response.code, body, "OpenAI-compatible AI")
                    throw OpenAiHttpStatusException(response.code, body, mapped)
                }
                extractResponseText(JSONObject(body))
            }
        }
    }

    private suspend fun callWithFallback(
        baseUrl: String,
        apiKey: String,
        primaryModel: String,
        messages: JSONArray,
        temperature: Double,
        enableThinking: Boolean,
        jsonObjectFormat: Boolean
    ): String {
        val endpoint = validateEndpoint(baseUrl)
        return try {
            callOnce(endpoint, baseUrl, apiKey, primaryModel, messages, temperature, enableThinking, jsonObjectFormat)
        } catch (err: OpenAiHttpStatusException) {
            val fallback = fallbackModelFor(primaryModel)
            if (fallback != null && shouldFallbackModel(err.statusCode)) {
                logWarning("Falling back from $primaryModel to $fallback after HTTP ${err.statusCode}.", null)
                try {
                    callOnce(endpoint, baseUrl, apiKey, fallback, messages, temperature, enableThinking, jsonObjectFormat)
                } catch (fallbackErr: OpenAiHttpStatusException) {
                    throw fallbackErr.mapped
                }
            } else {
                throw err.mapped
            }
        }
    }

    suspend fun FlowCollector<CoachChatChunk>.streamChat(
        baseUrl: String,
        apiKey: String,
        configuredModel: String,
        systemPrompt: String,
        history: List<CoachMessage>,
        userMessage: String,
        mode: CoachModelMode,
        useWebSearch: Boolean
    ) {
        val endpoint = validateEndpoint(baseUrl)
        val primaryModel = resolveModelForMode(configuredModel, mode)
        val fallbackModel = fallbackModelFor(primaryModel)
        val messages = buildMessages(systemPrompt, history, userMessage)
        val temperature = if (mode == CoachModelMode.FAST) 0.5 else 0.7
        val enableThinking = mode == CoachModelMode.DEEP

        val attempts = buildList {
            add(primaryModel to useWebSearch)
            if (useWebSearch) add(primaryModel to false)
            if (fallbackModel != null) add(fallbackModel to false)
        }

        var idx = 0
        while (idx < attempts.size) {
            val (model, webSearch) = attempts[idx]
            var emittedAny = false
            try {
                streamSingleAttempt(
                    endpoint = endpoint,
                    baseUrl = baseUrl,
                    apiKey = apiKey,
                    model = model,
                    messages = messages,
                    temperature = temperature,
                    enableThinking = enableThinking,
                    enableWebSearch = webSearch,
                    onEmitted = { emittedAny = true }
                )
                return
            } catch (err: OpenAiHttpStatusException) {
                if (emittedAny) throw err.mapped
                val canDropSearch = webSearch && err.statusCode in setOf(400, 403, 429)
                val canFallbackModel = fallbackModel != null && model != fallbackModel && shouldFallbackModel(err.statusCode)
                if (canDropSearch) {
                    logWarning("Web search unavailable on $model (HTTP ${err.statusCode}); retrying without web_search.", null)
                    idx++
                } else if (canFallbackModel) {
                    logWarning("Falling back from $model to $fallbackModel after HTTP ${err.statusCode}.", null)
                    idx = attempts.indexOfFirst { it.first == fallbackModel }.takeIf { it >= 0 } ?: throw err.mapped
                } else {
                    throw err.mapped
                }
            }
        }
    }

    private suspend fun FlowCollector<CoachChatChunk>.streamSingleAttempt(
        endpoint: String,
        baseUrl: String,
        apiKey: String,
        model: String,
        messages: JSONArray,
        temperature: Double,
        enableThinking: Boolean,
        enableWebSearch: Boolean,
        onEmitted: () -> Unit
    ) {
        val payload = buildPayload(
            model = model,
            baseUrl = baseUrl,
            messages = messages,
            temperature = temperature,
            stream = true,
            enableThinking = enableThinking,
            jsonObjectFormat = false,
            enableWebSearch = enableWebSearch
        )
        val request = Request.Builder()
            .url(endpoint)
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val accumulated = StringBuilder()
        val sources = linkedMapOf<String, GroundedSource>()

        executeStreamCall("OpenAI-compatible AI") {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val errorBody = response.body?.string().orEmpty()
                    logWarning("OpenAI-compatible stream ($model) HTTP ${response.code}: $errorBody", null)
                    val mapped = mapHttpError(response.code, errorBody, "OpenAI-compatible AI")
                    throw OpenAiHttpStatusException(response.code, errorBody, mapped)
                }

                val body = response.body
                    ?: throw AiCoachException("Received an empty response body from AI provider.")
                val contentType = response.header("Content-Type").orEmpty().lowercase()

                if (contentType.contains("application/json") && !contentType.contains("text/event-stream")) {
                    val parsed = JSONObject(body.string())
                    val reply = extractResponseText(parsed)
                    extractSearchSources(parsed, sources)
                    if (reply.isNotBlank() || sources.isNotEmpty()) {
                        accumulated.append(reply)
                        onEmitted()
                        emit(CoachChatChunk(text = accumulated.toString(), sources = sources.values.toList()))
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
                        throw AiCoachException("Received a malformed streaming response from AI provider.", cause = e)
                    }

                    chunkObj.optJSONObject("error")?.let { errObj ->
                        val msg = LogRedactor.sanitize(errObj.optString("message").ifBlank { "Streaming error." })
                        throw AiCoachException("OpenAI-compatible error: $msg")
                    }

                    val prevSourceCount = sources.size
                    extractSearchSources(chunkObj, sources)

                    val choices = chunkObj.optJSONArray("choices")
                    val choice = choices?.optJSONObject(0)
                    val deltaObj = choice?.optJSONObject("delta") ?: choice?.optJSONObject("message")
                    val piece = extractContentFromMessage(deltaObj)

                    if (piece.isNotEmpty()) {
                        accumulated.append(piece)
                    }
                    if (piece.isNotEmpty() || sources.size > prevSourceCount) {
                        onEmitted()
                        emit(
                            CoachChatChunk(
                                text = accumulated.toString(),
                                sources = sources.values.toList()
                            )
                        )
                    }
                }
            }

            if (accumulated.isBlank()) {
                throw AiCoachException("AI provider returned an empty response. Please try again.")
            }
        }
    }

    suspend fun testConnection(
        baseUrl: String,
        apiKey: String,
        model: String
    ): Result<String> {
        return try {
            val cleanKey = apiKey.trim()
            if (cleanKey.isBlank()) {
                return Result.failure(IllegalArgumentException("API key cannot be blank."))
            }
            val endpoint = validateEndpoint(baseUrl)
            val targetModel = model.trim().ifBlank { DEFAULT_ZAI_MODEL }
            val messages = buildMessages(null, emptyList(), "Reply with OK.")
            callOnce(
                endpoint = endpoint,
                baseUrl = baseUrl,
                apiKey = cleanKey,
                model = targetModel,
                messages = messages,
                temperature = 0.0,
                enableThinking = false,
                jsonObjectFormat = false,
                maxTokens = 8
            )
            Result.success("Connected to OpenAI-compatible AI ($targetModel) successfully!")
        } catch (e: OpenAiHttpStatusException) {
            Result.failure(e.mapped)
        } catch (e: SocketTimeoutException) {
            Result.failure(AiCoachException("Connection timed out while checking OpenAI-compatible endpoint.", cause = e))
        } catch (e: UnknownHostException) {
            Result.failure(AiCoachException("Unable to reach OpenAI-compatible endpoint. Check the URL and internet connection.", cause = e))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

internal class OpenAiHttpStatusException(
    val statusCode: Int,
    val rawBody: String,
    val mapped: AiCoachException
) : IllegalStateException(mapped.message, mapped)
