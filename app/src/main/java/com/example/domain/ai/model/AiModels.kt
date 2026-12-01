package com.example.domain.ai.model

import com.example.domain.model.SyncState
import org.json.JSONObject

/**
 * Supported AI provider families across cloud, custom, and local execution paths.
 */
enum class AiProviderType(val label: String) {
    GEMINI("Google Gemini"),
    OPENAI("OpenAI"),
    ANTHROPIC("Anthropic"),
    OPENAI_COMPATIBLE("OpenAI-Compatible Endpoint"),
    LOCAL_ON_DEVICE("On-Device AI"),
    LOCAL_LAN("Local Network AI (Ollama / LM Studio)");

    companion object {
        fun fromName(raw: String?): AiProviderType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: GEMINI
    }
}

/**
 * Official authorization mechanisms supported by LifePath AI.
 */
enum class AiAuthMethod(val label: String) {
    PLATFORM_MANAGED("Backend Managed"),
    API_KEY("API Key (BYOK)"),
    OAUTH_PKCE("OAuth 2.0 (PKCE)"),
    CUSTOM_HEADER("Custom Auth Header"),
    NONE("No Authentication");

    companion object {
        fun fromName(raw: String?): AiAuthMethod =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: API_KEY
    }
}

/**
 * Network topology separating trusted backend proxy execution from device-local AI execution.
 */
enum class AiExecutionMode(val label: String) {
    BACKEND_PROXY("Firebase Backend Proxy"),
    DEVICE_DIRECT("Direct Device Request"),
    LOCAL_ON_DEVICE("On-Device Inference"),
    LOCAL_LAN("Local Network Service");

    companion object {
        fun fromName(raw: String?): AiExecutionMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: BACKEND_PROXY
    }
}

/**
 * Storage boundary identifying where a connection's credential material resides.
 */
enum class AiSecretStorageLocation {
    BACKEND_ENCRYPTED,
    DEVICE_KEYSTORE,
    NONE;

    companion object {
        fun fromName(raw: String?): AiSecretStorageLocation =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NONE
    }
}

/**
 * Lifecycle state verified strictly by real connection checks.
 */
enum class AiConnectionStatus(val label: String) {
    UNVERIFIED("Unverified"),
    CONNECTED("Connected"),
    ERROR("Connection Error"),
    EXPIRED("Authorization Expired");

    companion object {
        fun fromName(raw: String?): AiConnectionStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UNVERIFIED
    }
}

/**
 * Provider-independent capability flags used for graceful feature degradation and routing.
 */
data class AiCapabilities(
    val supportsText: Boolean = true,
    val supportsStructuredJson: Boolean = true,
    val supportsStreaming: Boolean = false,
    val supportsAudioTranscription: Boolean = false,
    val supportsVision: Boolean = false,
    val supportsToolCalling: Boolean = false,
    val contextWindowTokens: Int? = null,
    val maxOutputTokens: Int? = null
) {
    fun toJsonString(): String = JSONObject().apply {
        put("supportsText", supportsText)
        put("supportsStructuredJson", supportsStructuredJson)
        put("supportsStreaming", supportsStreaming)
        put("supportsAudioTranscription", supportsAudioTranscription)
        put("supportsVision", supportsVision)
        put("supportsToolCalling", supportsToolCalling)
        if (contextWindowTokens != null) put("contextWindowTokens", contextWindowTokens)
        if (maxOutputTokens != null) put("maxOutputTokens", maxOutputTokens)
    }.toString()

    companion object {
        fun fromJsonString(raw: String?): AiCapabilities {
            if (raw.isNullOrBlank()) return AiCapabilities()
            return try {
                val obj = JSONObject(raw)
                AiCapabilities(
                    supportsText = obj.optBoolean("supportsText", true),
                    supportsStructuredJson = obj.optBoolean("supportsStructuredJson", true),
                    supportsStreaming = obj.optBoolean("supportsStreaming", false),
                    supportsAudioTranscription = obj.optBoolean("supportsAudioTranscription", false),
                    supportsVision = obj.optBoolean("supportsVision", false),
                    supportsToolCalling = obj.optBoolean("supportsToolCalling", false),
                    contextWindowTokens = if (obj.has("contextWindowTokens") && !obj.isNull("contextWindowTokens")) {
                        obj.optInt("contextWindowTokens")
                    } else null,
                    maxOutputTokens = if (obj.has("maxOutputTokens") && !obj.isNull("maxOutputTokens")) {
                        obj.optInt("maxOutputTokens")
                    } else null
                )
            } catch (_: Exception) {
                AiCapabilities()
            }
        }
    }
}

/**
 * Non-secret connection metadata safe for Room caching and owner-scoped Firestore storage.
 */
data class AiConnectionMetadata(
    val id: String,
    val userId: String,
    val providerType: AiProviderType,
    val authMethod: AiAuthMethod,
    val displayName: String,
    val endpointUrl: String? = null,
    val selectedModel: String = "",
    val customAuthHeaderName: String? = null,
    val secretKeyHint: String = "",
    val storageLocation: AiSecretStorageLocation = AiSecretStorageLocation.NONE,
    val executionMode: AiExecutionMode = AiExecutionMode.BACKEND_PROXY,
    val capabilities: AiCapabilities = AiCapabilities(),
    val status: AiConnectionStatus = AiConnectionStatus.UNVERIFIED,
    val isDefault: Boolean = false,
    val lastTestedAtMillis: Long = 0L,
    val lastErrorSummary: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val syncState: SyncState = SyncState.PENDING
)
