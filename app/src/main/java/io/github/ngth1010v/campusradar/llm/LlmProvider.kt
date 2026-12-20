package io.github.ngth1010v.campusradar.llm

import java.time.ZoneId

data class ExtractionRequest(val system: String, val user: String, val schema: String)

data class Usage(val input: Long, val output: Long)

sealed interface LlmResult {
    data class Ok(val json: String, val usage: Usage) : LlmResult
    data class RateLimited(val retryAfterMs: Long?) : LlmResult
    data class QuotaExhausted(val resetAt: Long?) : LlmResult
    data object AuthFailed : LlmResult
    data class BadRequest(val detail: String) : LlmResult
    data class Transient(val detail: String) : LlmResult
    /** No key configured, or the provider can't be used right now. */
    data object Unavailable : LlmResult
}

data class Capabilities(
    val supportsJsonSchema: Boolean,
    val maxInputChars: Int,
    /** Where the provider's daily counters reset (Gemini: US Pacific midnight). */
    val resetZone: ZoneId,
)

/** One model behind one HTTP API. No tools, no actions: output is data that can only create a PENDING card. */
interface LlmProvider {
    val id: String
    val capabilities: Capabilities
    suspend fun extract(request: ExtractionRequest): LlmResult
    /** Model ids the key can use, for the settings picker; empty when unknown or on any error. */
    suspend fun listModels(): List<String> = emptyList()
}

enum class ProviderId { GEMINI, OPENAI, ANTHROPIC, DEMO }
