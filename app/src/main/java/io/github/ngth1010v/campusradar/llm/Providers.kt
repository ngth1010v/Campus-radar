package io.github.ngth1010v.campusradar.llm

import io.github.ngth1010v.campusradar.ingest.HttpFetcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId

private val JSON_TYPE = "application/json".toMediaType()
private val json = Json { ignoreUnknownKeys = true }

private class HttpReply(val code: Int, val body: String, val retryAfter: String?)

private suspend fun post(client: OkHttpClient, url: String, headers: Map<String, String>, body: JsonElement): HttpReply? =
    withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).post(body.toString().toRequestBody(JSON_TYPE))
            .apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        try {
            client.newCall(req).execute().use { r: Response -> HttpReply(r.code, r.body?.string().orEmpty(), r.header("Retry-After")) }
        } catch (e: IOException) {
            null
        }
    }

/** GET [url] and pull every [field] out of the objects in the top-level [array]; empty on any failure. */
private suspend fun listIds(client: OkHttpClient, url: String, headers: Map<String, String>, array: String, field: String = "id", keep: (JsonObject) -> Boolean = { true }): List<String> =
    withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).get().apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        runCatching {
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use emptyList()
                (obj(r.body?.string().orEmpty())?.get(array) as? JsonArray).orEmpty()
                    .mapNotNull { (it as? JsonObject)?.takeIf(keep)?.get(field)?.jsonPrimitive?.content }
            }
        }.getOrDefault(emptyList()).sorted()
    }

private fun obj(s: String): JsonObject? = runCatching { json.parseToJsonElement(s).jsonObject }.getOrNull()

private fun nextMidnight(zone: ZoneId): Long = LocalDate.now(zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

/** Schema-rejected requests are retried once without the schema: the local validator still checks everything. */
private fun schemaProblem(r: HttpReply) = r.code == 400 && Regex("schema|response_format|json_schema|output_config", RegexOption.IGNORE_CASE).containsMatchIn(r.body)

/** Google Gemini (default): generateContent with a JSON schema; key in a header, never in the URL. */
class GeminiProvider(
    private val client: OkHttpClient,
    private val apiKey: () -> String?,
    private val model: suspend () -> String,
) : LlmProvider {
    override val id = ProviderId.GEMINI.name
    override val capabilities = Capabilities(true, 40_000, ZoneId.of("America/Los_Angeles"))

    override suspend fun listModels(): List<String> {
        val key = apiKey() ?: return emptyList()
        return listIds(client, "https://generativelanguage.googleapis.com/v1beta/models?pageSize=1000", mapOf("x-goog-api-key" to key), "models", "name") { m ->
            (m["supportedGenerationMethods"] as? JsonArray).orEmpty().any { it.jsonPrimitive.content == "generateContent" }
        }.map { it.removePrefix("models/") }
    }

    override suspend fun extract(request: ExtractionRequest): LlmResult {
        val key = apiKey() ?: return LlmResult.Unavailable
        var withSchema = true
        while (true) {
            val body = buildJsonObject {
                put("systemInstruction", buildJsonObject { put("parts", buildJsonArray { add(buildJsonObject { put("text", request.system) }) }) })
                put("contents", buildJsonArray {
                    add(buildJsonObject {
                        put("role", "user")
                        put("parts", buildJsonArray { add(buildJsonObject { put("text", request.user) }) })
                    })
                })
                put("generationConfig", buildJsonObject {
                    put("responseMimeType", "application/json")
                    put("temperature", 0)
                    if (withSchema) put("responseJsonSchema", json.parseToJsonElement(request.schema)) // [VERIFY] field name
                })
            }
            val r = post(client, "https://generativelanguage.googleapis.com/v1beta/models/${model()}:generateContent", mapOf("x-goog-api-key" to key), body)
                ?: return LlmResult.Transient("network")
            if (withSchema && schemaProblem(r) && "API key" !in r.body) { withSchema = false; continue }
            return when {
                r.code == 200 -> {
                    val o = obj(r.body) ?: return LlmResult.Transient("bad envelope")
                    val text = o["candidates"]?.jsonArray?.firstOrNull()?.jsonObject?.get("content")?.jsonObject
                        ?.get("parts")?.jsonArray?.joinToString("") { it.jsonObject["text"]?.jsonPrimitive?.content.orEmpty() }
                        ?: return LlmResult.BadRequest("no candidates (blocked?)")
                    val u = o["usageMetadata"]?.jsonObject
                    LlmResult.Ok(text, Usage(u.long("promptTokenCount"), u.long("candidatesTokenCount")))
                }
                r.code == 401 || r.code == 403 || (r.code == 400 && "API key" in r.body) -> LlmResult.AuthFailed
                r.code == 429 -> if (Regex("PerDay|per day|daily", RegexOption.IGNORE_CASE).containsMatchIn(r.body)) {
                    LlmResult.QuotaExhausted(nextMidnight(capabilities.resetZone))
                } else {
                    val delay = Regex("\"retryDelay\"\\s*:\\s*\"(\\d+)s\"").find(r.body)?.groupValues?.get(1)?.toLongOrNull()?.times(1000)
                    LlmResult.RateLimited(delay ?: HttpFetcher.retryAfterMs(r.retryAfter))
                }
                r.code >= 500 -> LlmResult.Transient("HTTP ${r.code}")
                else -> LlmResult.BadRequest("HTTP ${r.code}")
            }
        }
    }
}

/** OpenAI and every server that speaks its chat/completions dialect (OpenRouter, Groq, DeepSeek, local). */
class OpenAiCompatProvider(
    private val client: OkHttpClient,
    private val apiKey: () -> String?,
    private val baseUrl: suspend () -> String,
    private val model: suspend () -> String,
) : LlmProvider {
    override val id = ProviderId.OPENAI.name
    override val capabilities = Capabilities(true, 40_000, ZoneId.of("UTC"))

    override suspend fun listModels(): List<String> {
        val key = apiKey() ?: return emptyList()
        val base = baseUrl().trimEnd('/')
        if (!isAllowedBaseUrl(base)) return emptyList()
        return listIds(client, "$base/models", mapOf("Authorization" to "Bearer $key"), "data")
    }

    override suspend fun extract(request: ExtractionRequest): LlmResult {
        val key = apiKey() ?: return LlmResult.Unavailable
        val base = baseUrl().trimEnd('/')
        if (!isAllowedBaseUrl(base)) return LlmResult.BadRequest("Base URL must use https://")
        var withSchema = true
        while (true) {
            val body = buildJsonObject {
                put("model", model())
                put("temperature", 0)
                put("messages", buildJsonArray {
                    add(buildJsonObject { put("role", "system"); put("content", request.system) })
                    add(buildJsonObject { put("role", "user"); put("content", request.user) })
                })
                put("response_format", if (withSchema) buildJsonObject {
                    put("type", "json_schema")
                    put("json_schema", buildJsonObject {
                        put("name", "extraction"); put("strict", true); put("schema", json.parseToJsonElement(request.schema))
                    })
                } else buildJsonObject { put("type", "json_object") })
            }
            val r = post(client, "$base/chat/completions", mapOf("Authorization" to "Bearer $key"), body) ?: return LlmResult.Transient("network")
            if (withSchema && schemaProblem(r)) { withSchema = false; continue }
            return when {
                r.code == 200 -> {
                    val o = obj(r.body) ?: return LlmResult.Transient("bad envelope")
                    val text = o["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonObject?.get("content")
                        ?.let { (it as? JsonPrimitive)?.content } ?: return LlmResult.BadRequest("empty response")
                    val u = o["usage"]?.jsonObject
                    LlmResult.Ok(text, Usage(u.long("prompt_tokens"), u.long("completion_tokens")))
                }
                r.code == 401 || r.code == 403 -> LlmResult.AuthFailed
                r.code == 429 && "insufficient_quota" in r.body -> LlmResult.QuotaExhausted(null)
                r.code == 429 -> LlmResult.RateLimited(HttpFetcher.retryAfterMs(r.retryAfter))
                r.code >= 500 -> LlmResult.Transient("HTTP ${r.code}")
                else -> LlmResult.BadRequest("HTTP ${r.code}")
            }
        }
    }

    companion object {
        /** https only, except localhost/LAN (the settings screen warns about those). */
        fun isAllowedBaseUrl(url: String): Boolean {
            if (url.startsWith("https://")) return true
            val host = runCatching { java.net.URI(url).host }.getOrNull() ?: return false
            return url.startsWith("http://") && (host == "localhost" || host == "127.0.0.1" || host.startsWith("192.168.") || host.startsWith("10.") || host.endsWith(".local"))
        }
    }
}

/** Anthropic Messages API with structured outputs (output_config.format json_schema). */
class AnthropicProvider(
    private val client: OkHttpClient,
    private val apiKey: () -> String?,
    private val model: suspend () -> String,
) : LlmProvider {
    override val id = ProviderId.ANTHROPIC.name
    override val capabilities = Capabilities(true, 40_000, ZoneId.of("UTC"))

    override suspend fun listModels(): List<String> {
        val key = apiKey() ?: return emptyList()
        return listIds(client, "https://api.anthropic.com/v1/models?limit=1000", mapOf("x-api-key" to key, "anthropic-version" to "2026-10-21"), "data")
    }

    override suspend fun extract(request: ExtractionRequest): LlmResult {
        val key = apiKey() ?: return LlmResult.Unavailable
        var withSchema = true
        while (true) {
            val body = buildJsonObject {
                put("model", model())
                put("max_tokens", 4096)
                put("system", request.system)
                put("messages", buildJsonArray { add(buildJsonObject { put("role", "user"); put("content", request.user) }) })
                put("output_config", buildJsonObject {
                    put("effort", "low")
                    if (withSchema) put("format", buildJsonObject { put("type", "json_schema"); put("schema", json.parseToJsonElement(request.schema)) })
                })
            }
            val r = post(client, "https://api.anthropic.com/v1/messages", mapOf("x-api-key" to key, "anthropic-version" to "2026-10-21"), body)
                ?: return LlmResult.Transient("network")
            if (withSchema && schemaProblem(r)) { withSchema = false; continue }
            return when {
                r.code == 200 -> {
                    val o = obj(r.body) ?: return LlmResult.Transient("bad envelope")
                    if (o["stop_reason"]?.jsonPrimitive?.content == "refusal") return LlmResult.BadRequest("refusal")
                    val text = (o["content"] as? JsonArray).orEmpty()
                        .filter { it.jsonObject["type"]?.jsonPrimitive?.content == "text" }
                        .joinToString("") { it.jsonObject["text"]?.jsonPrimitive?.content.orEmpty() }
                    if (text.isBlank()) return LlmResult.BadRequest("empty response")
                    val u = o["usage"]?.jsonObject
                    LlmResult.Ok(text, Usage(u.long("input_tokens"), u.long("output_tokens")))
                }
                r.code == 401 || r.code == 403 -> LlmResult.AuthFailed
                r.code == 400 && "credit balance" in r.body -> LlmResult.QuotaExhausted(null)
                r.code == 429 -> LlmResult.RateLimited(HttpFetcher.retryAfterMs(r.retryAfter))
                r.code >= 500 -> LlmResult.Transient("HTTP ${r.code}")
                else -> LlmResult.BadRequest("HTTP ${r.code}")
            }
        }
    }
}

private fun JsonObject?.long(k: String): Long = (this?.get(k) as? JsonPrimitive)?.longOrNull ?: 0
