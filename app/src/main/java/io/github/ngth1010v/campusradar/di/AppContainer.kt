package io.github.ngth1010v.campusradar.di

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import io.github.ngth1010v.campusradar.BuildConfig
import io.github.ngth1010v.campusradar.R
import io.github.ngth1010v.campusradar.calendar.CalendarGateway
import io.github.ngth1010v.campusradar.data.backup.BackupManager
import io.github.ngth1010v.campusradar.data.db.CampusRadarDatabase
import io.github.ngth1010v.campusradar.data.repo.EventRepository
import io.github.ngth1010v.campusradar.data.repo.SettingRepository
import io.github.ngth1010v.campusradar.data.repo.SettingRepository.Defaults
import io.github.ngth1010v.campusradar.data.repo.SettingRepository.Keys
import io.github.ngth1010v.campusradar.data.repo.SourceRepository
import io.github.ngth1010v.campusradar.data.secure.ApiKeyStore
import io.github.ngth1010v.campusradar.domain.toVnDate
import io.github.ngth1010v.campusradar.ingest.HostThrottle
import io.github.ngth1010v.campusradar.ingest.HttpFetcher
import io.github.ngth1010v.campusradar.ingest.PageLoader
import io.github.ngth1010v.campusradar.ingest.RobotsPolicy
import io.github.ngth1010v.campusradar.ingest.WebViewFetcher
import io.github.ngth1010v.campusradar.llm.AnthropicProvider
import io.github.ngth1010v.campusradar.llm.DemoLlmProvider
import io.github.ngth1010v.campusradar.llm.GeminiProvider
import io.github.ngth1010v.campusradar.llm.LlmBudget
import io.github.ngth1010v.campusradar.llm.LlmProvider
import io.github.ngth1010v.campusradar.llm.OpenAiCompatProvider
import io.github.ngth1010v.campusradar.llm.ProviderId
import io.github.ngth1010v.campusradar.notify.Notifier
import io.github.ngth1010v.campusradar.source.SourceFactory
import io.github.ngth1010v.campusradar.source.SourceProber
import io.github.ngth1010v.campusradar.sync.SyncEngine
import io.github.ngth1010v.campusradar.sync.SyncScheduler
import io.github.ngth1010v.campusradar.util.LocalePrefs
import io.github.ngth1010v.campusradar.util.ThemePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Hand-rolled dependency graph (Outgo pattern): everything `by lazy`, so building it costs nothing. */
class AppContainer(private val context: Context) {

    val database: CampusRadarDatabase by lazy { CampusRadarDatabase.build(context) }
    val settingRepository by lazy { SettingRepository(database.settingDao()) }
    val apiKeyStore by lazy { ApiKeyStore(context) }
    val backupManager by lazy { BackupManager(context) { database } }

    /** Copies the language and theme prefs into the database, so a backup carries them. */
    suspend fun mirrorPrefsToDatabase() {
        settingRepository.put(Keys.LOCALE, LocalePrefs.get(context))
        settingRepository.put(Keys.THEME_MODE, ThemePrefs.mode)
        ThemePrefs.color?.let { settingRepository.put(Keys.THEME_COLOR, it) } ?: settingRepository.remove(Keys.THEME_COLOR)
    }

    private val userAgent = "CampusRadar/${BuildConfig.VERSION_NAME.substringBefore(' ')} (Android; +https://ngth1010v.github.io/Campus-radar)"

    /** Page fetches: no cookies, no automatic redirects (HttpFetcher follows ≤ 5 itself). No logging of bodies or headers. */
    private val webClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false)
            .build()
    }
    private val llmClient by lazy {
        webClient.newBuilder().followRedirects(true).followSslRedirects(true).readTimeout(90, TimeUnit.SECONDS).build()
    }

    private val httpFetcher by lazy { HttpFetcher(webClient, userAgent) }
    private val pageLoader by lazy {
        PageLoader(httpFetcher, WebViewFetcher(context, userAgent), RobotsPolicy(httpFetcher), HostThrottle())
    }
    private val sourceFactory by lazy { SourceFactory(pageLoader) }

    val syncScheduler by lazy { SyncScheduler(context) }
    val calendarGateway by lazy { CalendarGateway(context) }
    val notifier by lazy {
        Notifier(context, settingRepository, syncScheduler, database.eventDao(), database.sourceDao(), calendarGateway)
    }

    val sourceRepository by lazy {
        SourceRepository(database.sourceDao(), database.itemDao(), SourceProber(pageLoader) { System.currentTimeMillis().toVnDate() }, syncScheduler)
    }
    val eventRepository by lazy {
        EventRepository(database.eventDao(), calendarGateway, settingRepository, notifier, { context.getString(R.string.calendar_deadline_title) })
    }

    val llmBudget by lazy { LlmBudget(database.usageDao(), { settingRepository.getInt(Keys.DAILY_BUDGET, Defaults.DAILY_BUDGET) }) }

    private val providers by lazy {
        mapOf(
            ProviderId.GEMINI to GeminiProvider(llmClient, { apiKeyStore.get(ProviderId.GEMINI.name) }) {
                settingRepository.get(Keys.GEMINI_MODEL, Defaults.GEMINI_MODEL)
            },
            ProviderId.OPENAI to OpenAiCompatProvider(
                llmClient, { apiKeyStore.get(ProviderId.OPENAI.name) },
                { settingRepository.get(Keys.OPENAI_BASE_URL, Defaults.OPENAI_BASE_URL) },
                { settingRepository.get(Keys.OPENAI_MODEL, Defaults.OPENAI_MODEL) },
            ),
            ProviderId.ANTHROPIC to AnthropicProvider(llmClient, { apiKeyStore.get(ProviderId.ANTHROPIC.name) }) {
                settingRepository.get(Keys.ANTHROPIC_MODEL, Defaults.ANTHROPIC_MODEL)
            },
            ProviderId.DEMO to DemoLlmProvider(),
        )
    }

    suspend fun selectedProviderId(): ProviderId =
        settingRepository.get(Keys.PROVIDER)?.let { runCatching { ProviderId.valueOf(it) }.getOrNull() }
            ?.takeIf { it != ProviderId.DEMO || BuildConfig.DEBUG } ?: ProviderId.GEMINI

    fun provider(id: ProviderId): LlmProvider = providers.getValue(id)

    /** The provider extraction may use now: null without a key, or while the key is marked rejected (queue paused). */
    suspend fun activeProvider(): LlmProvider? {
        val id = selectedProviderId()
        if (id != ProviderId.DEMO && !apiKeyStore.has(id.name)) return null
        if (settingRepository.getBool(Keys.KEY_REJECTED)) return null
        return provider(id)
    }

    val syncEngine by lazy {
        SyncEngine(database, sourceFactory, settingRepository, { activeProvider() }, llmBudget, notifier)
    }

    /**
     * Delete all my data: work, notifications, (optionally) calendar entries we created, database,
     * key files and Keystore alias, WebView cookies/storage, prefs.
     */
    suspend fun deleteEverything(alsoCalendar: Boolean) {
        syncScheduler.cancelAll()
        notifier.cancelEverything()
        if (alsoCalendar) calendarGateway.deleteAllCreated()
        withContext(Dispatchers.IO) { database.clearAllTables() }
        apiKeyStore.wipe()
        withContext(Dispatchers.Main) {
            CookieManager.getInstance().removeAllCookies(null)
            WebStorage.getInstance().deleteAllData()
        }
        context.getSharedPreferences(LocalePrefs.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }
}
