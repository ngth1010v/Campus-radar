package io.github.ngth1010v.campusradar.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/** The JSON contract between the app and any model: schema text plus a strict, tolerant-of-noise parser. */
object ExtractionContract {
    const val MAX_EVENTS = 5
    const val MAX_TITLE = 200
    const val MAX_FIELD = 300

    sealed interface Parsed {
        data class Ok(val extraction: Extraction) : Parsed
        data class Invalid(val errors: List<String>) : Parsed
    }

    private val nullableString = """{"type":["string","null"]}"""

    /** JSON Schema shared by all providers (all fields required, nullables as type arrays). */
    val SCHEMA: String = """
    {"type":"object","additionalProperties":false,"required":["kind","events"],
     "properties":{
      "kind":{"type":"string","enum":["EVENTS","DEADLINE_ONLY","NOT_AN_EVENT"]},
      "events":{"type":"array","maxItems":$MAX_EVENTS,"items":{
        "type":"object","additionalProperties":false,
        "required":["title","start_local","end_local","start_source","location","registration_deadline_local","registration_deadline_source","registration_link_index","confidence","ambiguities"],
        "properties":{
          "title":{"type":"string"},
          "start_local":$nullableString,
          "end_local":$nullableString,
          "start_source":$nullableString,
          "location":$nullableString,
          "registration_deadline_local":$nullableString,
          "registration_deadline_source":$nullableString,
          "registration_link_index":{"type":["integer","null"]},
          "confidence":{"type":"number"},
          "ambiguities":{"type":"array","items":{"type":"string","enum":[${Ambiguity.entries.joinToString(",") { "\"$it\"" }}]}}
        }}}
     }}
    """.trimIndent().replace(Regex("\\n\\s*"), "")

    private val json = Json { ignoreUnknownKeys = true; isLenient = false }
    private val localDateTime = Regex("^\\d{4}-\\d{2}-\\d{2}(T\\d{2}:\\d{2})?$")

    fun parse(raw: String): Parsed {
        val text = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val root = try {
            json.parseToJsonElement(text) as? JsonObject
        } catch (e: Exception) {
            null
        } ?: return Parsed.Invalid(listOf("Output is not a JSON object."))

        val errors = mutableListOf<String>()
        val kind = (root["kind"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?.let { k -> EventKind.entries.firstOrNull { it.name == k } }
        if (kind == null) errors += "\"kind\" must be one of EVENTS, DEADLINE_ONLY, NOT_AN_EVENT."
        val arr = root["events"] as? JsonArray
        if (arr == null) errors += "\"events\" must be an array."
        val events = arr.orEmpty().take(MAX_EVENTS).mapIndexedNotNull { i, el ->
            val o = el as? JsonObject ?: run { errors += "events[$i] is not an object."; return@mapIndexedNotNull null }
            parseEvent(o, i, errors)
        }
        if (errors.isNotEmpty() || kind == null) return Parsed.Invalid(errors)
        return Parsed.Ok(Extraction(kind, if (kind == EventKind.NOT_AN_EVENT) emptyList() else events))
    }

    private fun parseEvent(o: JsonObject, i: Int, errors: MutableList<String>): ExtractedEvent? {
        val title = str(o["title"])?.take(MAX_TITLE)
        if (title == null) { errors += "events[$i].title is required."; return null }
        fun dt(key: String): String? {
            val v = str(o[key]) ?: return null
            if (!localDateTime.matches(v)) { errors += "events[$i].$key must be YYYY-MM-DDTHH:MM, YYYY-MM-DD or null."; return null }
            return v
        }
        val linkEl = o["registration_link_index"]
        val link = (linkEl as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
        if (linkEl != null && linkEl !is JsonNull && link == null) errors += "events[$i].registration_link_index must be an integer or null."
        val conf = (o["confidence"] as? JsonPrimitive)?.takeIf { !it.isString && it.booleanOrNull == null }?.doubleOrNull
        if (conf == null || conf !in 0.0..1.0) errors += "events[$i].confidence must be a number from 0 to 1."
        val amb = (o["ambiguities"] as? JsonArray).orEmpty().mapNotNull { a ->
            str(a)?.let { s -> Ambiguity.entries.firstOrNull { it.name == s } ?: Ambiguity.OTHER }
        }
        return ExtractedEvent(
            title = title,
            startLocal = dt("start_local"),
            endLocal = dt("end_local"),
            startSource = str(o["start_source"])?.take(MAX_FIELD),
            location = str(o["location"])?.take(MAX_FIELD),
            deadlineLocal = dt("registration_deadline_local"),
            deadlineSource = str(o["registration_deadline_source"])?.take(MAX_FIELD),
            linkIndex = link,
            confidence = conf?.coerceIn(0.0, 1.0) ?: 0.0,
            ambiguities = amb,
        )
    }

    private fun str(e: JsonElement?): String? =
        (e as? JsonPrimitive)?.takeIf { it.isString }?.content?.let { TextNormalizer.stripInvisible(it).trim() }?.ifEmpty { null }
}
