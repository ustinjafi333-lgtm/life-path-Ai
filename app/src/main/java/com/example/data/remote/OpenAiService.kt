package com.example.data.remote

/**
 * Backward compatibility alias for LifePath AI.
 * The AI engine uses Google Gemini via GeminiAiService.
 */
@Deprecated("Use GeminiAiService directly", ReplaceWith("GeminiAiService"))
typealias OpenAiService = GeminiAiService
