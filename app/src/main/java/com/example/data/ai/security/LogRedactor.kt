package com.example.data.ai.security

/**
 * Redacts API keys, OAuth tokens, authorization headers, and secret query/JSON parameters
 * before diagnostic logs or user-facing error summaries are emitted.
 */
object LogRedactor {

    private val bearerRegex = Regex("(?i)\\bBearer\\s+[A-Za-z0-9._\\-~+/=]{6,}")
    private val headerLineRegex = Regex("(?i)\\b(authorization|x-goog-api-key|x-api-key|x-firebase-appcheck|api-key)\\s*[:=]\\s*(?:Bearer\\s+)?[^\\s,;\"'\\]}]+")
    private val jsonSecretFieldRegex = Regex("(?i)(\"(?:apiKey|api_key|accessToken|access_token|refreshToken|refresh_token|idToken|id_token|clientSecret|client_secret|codeVerifier|code_verifier|secret|password|authorization)\"\\s*:\\s*\")([^\"]*)(\")")
    private val querySecretParamRegex = Regex("(?i)([?&](?:key|api_key|apiKey|token|access_token|refresh_token|id_token|code|secret|code_verifier)=)[^&\\s\"']+")
    private val providerKeyRegex = Regex("\\b(?:AQ\\.[A-Za-z0-9._\\-]{8,}|AIza[0-9A-Za-z_\\-]{10,}|sk-(?:ant-|proj-|svcacct-)?[A-Za-z0-9_\\-]{10,}|gsk_[A-Za-z0-9_\\-]{10,}|[0-9a-fA-F]{32}\\.[A-Za-z0-9_\\-]{12,})\\b")

    /**
     * Produces a safe non-recoverable hint (only trailing 4 characters when long enough).
     */
    fun maskSecretHint(secret: String?): String {
        val clean = secret?.trim().orEmpty()
        if (clean.isEmpty()) return ""
        return if (clean.length <= 6) "••••" else "••••${clean.takeLast(4)}"
    }

    /**
     * Strips credentials and token-like substrings from logs or mapped error strings.
     */
    fun sanitize(input: String?): String {
        if (input.isNullOrEmpty()) return ""
        var out = input
        out = jsonSecretFieldRegex.replace(out) { m -> "${m.groupValues[1]}[REDACTED]${m.groupValues[3]}" }
        out = headerLineRegex.replace(out) { m -> "${m.groupValues[1]}: [REDACTED]" }
        out = bearerRegex.replace(out, "Bearer [REDACTED]")
        out = querySecretParamRegex.replace(out) { m -> "${m.groupValues[1]}[REDACTED]" }
        out = providerKeyRegex.replace(out, "[REDACTED_KEY]")
        return out
    }

    /**
     * Returns a sanitized throwable description without leaking embedded secrets.
     */
    fun sanitizeThrowable(error: Throwable?, fallback: String = "Operation failed"): String {
        val raw = error?.localizedMessage?.takeIf { it.isNotBlank() } ?: error?.message
        val clean = sanitize(raw).trim()
        return clean.ifBlank { fallback }
    }
}
