package io.github.ngth1010v.campusradar.data.repo

import io.github.ngth1010v.campusradar.data.db.SettingDao
import io.github.ngth1010v.campusradar.data.db.SettingEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Key/value settings in the `setting` table (Outgo pattern). API keys are NOT here: see ApiKeyStore. */
class SettingRepository(private val dao: SettingDao) {

    object Keys {
        const val ONBOARDING_DONE = "onboarding_done"
        const val CONSENT_VERSION = "consent_version"
        const val CONSENT_AT = "consent_at"
        const val AGE_CONFIRMED = "age_confirmed"
        const val PROVIDER = "llm_provider"
        const val GEMINI_MODEL = "gemini_model"
        const val OPENAI_BASE_URL = "openai_base_url"
        const val OPENAI_MODEL = "openai_model"
        const val ANTHROPIC_MODEL = "anthropic_model"
        const val DAILY_BUDGET = "daily_budget"
        const val KEY_REJECTED = "key_rejected"
        const val CALENDAR_ID = "calendar_id"
        const val QUIET_ENABLED = "quiet_enabled"
        const val QUIET_START_MIN = "quiet_start_min"
        const val QUIET_END_MIN = "quiet_end_min"
        const val DEADLINE_LEAD_H = "deadline_lead_h"
        const val EVENT_LEAD_MIN = "event_lead_min"
        const val LAST_SYNC_OK_AT = "last_sync_ok_at"

        // Mirrored in SharedPreferences (LocalePrefs, ThemePrefs), read before the database opens.
        const val LOCALE = "locale"
        const val THEME_COLOR = "theme_color"
        const val THEME_MODE = "theme_mode"
        /** Comma-separated ARGB ints, newest first: the color sheet's "My custom colors". */
        const val CUSTOM_COLORS = "custom_colors"
    }

    object Defaults {
        const val GEMINI_MODEL = "gemini-flash-lite-latest" // [VERIFY] current Flash-Lite id before release
        const val OPENAI_BASE_URL = "https://api.openai.com/v1"
        const val OPENAI_MODEL = "gpt-4o-mini"
        const val ANTHROPIC_MODEL = "claude-haiku-5-5"
        const val DAILY_BUDGET = 15
        const val QUIET_START_MIN = 22 * 60
        const val QUIET_END_MIN = 7 * 60
        const val DEADLINE_LEAD_H = 24
        const val EVENT_LEAD_MIN = 60
        const val CONSENT_VERSION = "1"
    }

    suspend fun get(key: String): String? = dao.get(key)
    suspend fun get(key: String, default: String): String = dao.get(key) ?: default
    suspend fun getInt(key: String, default: Int): Int = dao.get(key)?.toIntOrNull() ?: default
    suspend fun getLong(key: String): Long? = dao.get(key)?.toLongOrNull()
    suspend fun getBool(key: String, default: Boolean = false): Boolean = dao.get(key)?.toBooleanStrictOrNull() ?: default

    fun observe(key: String): Flow<String?> = dao.observe(key)
    fun observeInt(key: String, default: Int): Flow<Int> = dao.observe(key).map { it?.toIntOrNull() ?: default }
    fun observeBool(key: String, default: Boolean = false): Flow<Boolean> = dao.observe(key).map { it?.toBooleanStrictOrNull() ?: default }

    suspend fun put(key: String, value: Any) = dao.put(SettingEntity(key, value.toString()))
    suspend fun remove(key: String) = dao.remove(key)
}
