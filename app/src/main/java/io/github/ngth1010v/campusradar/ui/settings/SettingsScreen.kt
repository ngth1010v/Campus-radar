package io.github.ngth1010v.campusradar.ui.settings

import android.app.Activity
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import io.github.ngth1010v.campusradar.CampusRadarApp
import io.github.ngth1010v.campusradar.data.backup.RestoreError
import io.github.ngth1010v.campusradar.data.backup.RestoreException
import io.github.ngth1010v.campusradar.ui.ChoiceField
import io.github.ngth1010v.campusradar.ui.InputField
import io.github.ngth1010v.campusradar.ui.PickerField
import io.github.ngth1010v.campusradar.ui.SectionLabel
import io.github.ngth1010v.campusradar.ui.SettingRow
import io.github.ngth1010v.campusradar.ui.SwitchField
import io.github.ngth1010v.campusradar.ui.sources.Intervals
import io.github.ngth1010v.campusradar.ui.theme.ThemeSwatches
import io.github.ngth1010v.campusradar.ui.theme.isAppInDarkTheme
import io.github.ngth1010v.campusradar.util.ThemePrefs
import java.io.File
import java.time.LocalDate
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.ngth1010v.campusradar.BuildConfig
import io.github.ngth1010v.campusradar.R
import io.github.ngth1010v.campusradar.calendar.CalendarInfo
import io.github.ngth1010v.campusradar.data.repo.SettingRepository.Defaults
import io.github.ngth1010v.campusradar.data.repo.SettingRepository.Keys
import io.github.ngth1010v.campusradar.llm.ExtractionRequest
import io.github.ngth1010v.campusradar.llm.LlmResult
import io.github.ngth1010v.campusradar.llm.OpenAiCompatProvider
import io.github.ngth1010v.campusradar.llm.ProviderId
import io.github.ngth1010v.campusradar.ui.CalendarSetupFlow
import io.github.ngth1010v.campusradar.ui.ScreenHeader
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import io.github.ngth1010v.campusradar.ui.LocalAppContainer
import io.github.ngth1010v.campusradar.ui.Navigator
import io.github.ngth1010v.campusradar.di.AppContainer
import io.github.ngth1010v.campusradar.ui.guide.Guide
import io.github.ngth1010v.campusradar.ui.guide.GuideDialog
import io.github.ngth1010v.campusradar.ui.guide.GuideMenuDialog
import io.github.ngth1010v.campusradar.ui.openUrl
import io.github.ngth1010v.campusradar.ui.relativeTime
import io.github.ngth1010v.campusradar.util.LocalePrefs
import kotlinx.coroutines.launch

// Placeholder: the privacy policy site is not built yet.
const val PRIVACY_URL = "https://ngth1010v.github.io/Campus-radar/privacy"

@Composable
fun SettingsScreen(nav: Navigator) {
    val c = LocalAppContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var guide by remember { mutableStateOf<Guide?>(null) }
    var guideMenu by remember { mutableStateOf(false) }
    guide?.let { GuideDialog(it) { guide = null } }
    if (guideMenu) GuideMenuDialog { guideMenu = false }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
      ScreenHeader(stringResource(R.string.nav_settings))
      Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp)) {
        SectionLabel(stringResource(R.string.settings_section_general))
        GeneralSettings()

        Divider()
        SectionLabel(stringResource(R.string.settings_section_data))
        DataSettings()

        Divider()
        SectionLabel(stringResource(R.string.settings_section_checks))
        AiSettings()
        CalendarSetting()
        val lastOk by remember { c.settingRepository.observe(Keys.LAST_SYNC_OK_AT) }.collectAsState(initial = null)
        SettingRow(
            stringResource(R.string.settings_last_check, relativeTime(ctx, lastOk?.toLongOrNull())),
            stringResource(R.string.settings_background_help),
            onClick = { guide = Guide.BATTERY },
        )
        val quiet by remember { c.settingRepository.observeBool(Keys.QUIET_ENABLED, true) }.collectAsState(initial = true)
        SwitchField(stringResource(R.string.settings_quiet), quiet) { v -> scope.launch { c.settingRepository.put(Keys.QUIET_ENABLED, v) } }
        val later by remember { c.settingRepository.observeInt(Keys.LATER_MIN, Defaults.LATER_MIN) }.collectAsState(initial = Defaults.LATER_MIN)
        ChoiceField(stringResource(R.string.settings_later), Intervals.keys.toList(), later, { Intervals[it]?.let { r -> stringResource(r) } ?: "$it min" }) { m ->
            scope.launch { c.settingRepository.put(Keys.LATER_MIN, m) }
        }
        SettingRow(stringResource(R.string.settings_system_notifications), null, onClick = {
            ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
        })

        Divider()
        SectionLabel(stringResource(R.string.settings_about))
        SettingRow(stringResource(R.string.guide_menu_title), null, onClick = { guideMenu = true })
        SettingRow(stringResource(R.string.settings_policy), PRIVACY_URL.removePrefix("https://"), onClick = { openUrl(ctx, PRIVACY_URL) })
        SettingRow(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME), stringResource(R.string.not_official), onClick = null)
      }
    }
}

@Composable
private fun Divider() = Spacer(Modifier.height(32.dp))

/** Language, theme color, dark mode. All three live in SharedPreferences, mirrored into the database for backups. */
@Composable
private fun GeneralSettings() {
    val c = LocalAppContainer.current
    val ctx = LocalContext.current
    val mirror = { (ctx.applicationContext as CampusRadarApp).appScope.launch { c.mirrorPrefsToDatabase() } }
    val langs = mapOf("" to R.string.lang_system, "vi" to R.string.lang_vi, "en" to R.string.lang_en)
    ChoiceField(stringResource(R.string.settings_language), langs.keys.toList(), LocalePrefs.get(ctx), { stringResource(langs.getValue(it)) }) { tag ->
        LocalePrefs.set(ctx, tag)
        mirror()
        (ctx as? Activity)?.recreate()
    }
    Text(stringResource(R.string.settings_theme_color), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
    ThemeSwatchRow(ThemePrefs.color) { ThemePrefs.save(ctx, it); mirror() }
    SwitchField(stringResource(R.string.settings_dark_mode), isAppInDarkTheme(), Modifier.padding(top = 12.dp)) { dark ->
        ThemePrefs.saveMode(ctx, if (dark) ThemePrefs.MODE_DARK else ThemePrefs.MODE_LIGHT)
        mirror()
    }
}

/** "Phone colors" (a rainbow ring) then the preset colors; the picked one carries a tick. */
@Composable
private fun ThemeSwatchRow(selected: Int?, onPick: (Int?) -> Unit) {
    val rainbow = Brush.sweepGradient(listOf(Color(0xFFE57373), Color(0xFFFFD54F), Color(0xFF81C784), Color(0xFF64B5F6), Color(0xFFBA68C8), Color(0xFFE57373)))
    val auto = stringResource(R.string.settings_theme_default)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        (listOf<Int?>(null) + ThemeSwatches).forEach { color ->
            Box(
                Modifier.size(36.dp).clip(CircleShape)
                    .then(if (color == null) Modifier.background(rainbow) else Modifier.background(Color(color)))
                    .clickable(onClickLabel = auto.takeIf { color == null }) { onPick(color) },
                contentAlignment = Alignment.Center,
            ) {
                if (color == selected) Icon(painterResource(R.drawable.ph_check), null, Modifier.size(18.dp), tint = Color.White)
            }
        }
    }
}

/** Export / import the whole database as one SQLite file, and delete everything. */
@Composable
private fun DataSettings() {
    val c = LocalAppContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<File?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) scope.launch {
            status = c.backupManager.export(uri).fold(
                { ctx.getString(R.string.backup_export_ok, "${(it + 1023) / 1024} KB") },
                { ctx.getString(R.string.backup_export_failed) },
            )
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            c.backupManager.validate(uri).onSuccess { pending = it }.onFailure { t ->
                status = ctx.getString(
                    when ((t as? RestoreException)?.error) {
                        RestoreError.NEWER_APP -> R.string.backup_newer
                        RestoreError.CORRUPTED -> R.string.backup_corrupted
                        else -> R.string.backup_not_ours
                    },
                )
            }
        }
    }
    SettingRow(stringResource(R.string.settings_export), stringResource(R.string.settings_export_desc), onClick = {
        export.launch("campus-radar-${LocalDate.now()}.sqlite")
    })
    SettingRow(stringResource(R.string.settings_import), stringResource(R.string.settings_import_desc), onClick = { import.launch(arrayOf("*/*")) })
    DeleteAll()
    status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
    pending?.let { file ->
        AlertDialog(
            onDismissRequest = { file.delete(); pending = null },
            text = { Text(stringResource(R.string.backup_restore_confirm)) },
            confirmButton = {
                TextButton(onClick = { pending = null; (ctx.applicationContext as CampusRadarApp).appScope.launch { c.backupManager.applyAndRestart(file) } }) {
                    Text(stringResource(R.string.backup_restore), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { file.delete(); pending = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
fun AiSettings(compact: Boolean = false, intro: (@Composable (ProviderId) -> Unit)? = null) {
    val c = LocalAppContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val providerSetting by remember { c.settingRepository.observe(Keys.PROVIDER) }.collectAsState(initial = null)
    val provider = providerSetting?.let { runCatching { ProviderId.valueOf(it) }.getOrNull() } ?: ProviderId.GEMINI
    val ageOk by remember { c.settingRepository.observeBool(Keys.AGE_CONFIRMED) }.collectAsState(initial = false)
    var keyVersion by remember { mutableIntStateOf(0) }
    val masked = remember(provider, keyVersion) { c.apiKeyStore.masked(provider.name) }
    var keyInput by remember(provider) { mutableStateOf("") }
    var status by remember(provider) { mutableStateOf<String?>(null) }

    val providers = ProviderId.entries.filter { it != ProviderId.DEMO || BuildConfig.DEBUG }
    ChoiceField(stringResource(R.string.settings_provider), providers, provider, { p ->
        stringResource(
            when (p) {
                ProviderId.GEMINI -> R.string.provider_GEMINI
                ProviderId.OPENAI -> R.string.provider_OPENAI
                ProviderId.ANTHROPIC -> R.string.provider_ANTHROPIC
                ProviderId.DEMO -> R.string.provider_DEMO
            },
        )
    }) { p -> scope.launch { c.selectProvider(p) } }
    if (provider == ProviderId.DEMO) return

    if (provider == ProviderId.GEMINI) {
        SwitchField(stringResource(R.string.onb_age), ageOk) { v -> scope.launch { c.settingRepository.put(Keys.AGE_CONFIRMED, v) } }
        if (!ageOk) { Text(stringResource(R.string.onb_age_body), style = MaterialTheme.typography.bodySmall); return }
    }
    intro?.invoke(provider)

    Text(stringResource(R.string.settings_key) + ": " + (masked ?: stringResource(R.string.settings_key_none)), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
    InputField(
        keyInput, { keyInput = it.trim() }, stringResource(R.string.settings_key_paste),
        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Button(enabled = keyInput.length >= 8, onClick = {
            status = ctx.getString(R.string.settings_key_testing)
            scope.launch {
                c.apiKeyStore.put(provider.name, keyInput)
                keyInput = ""
                keyVersion++
                c.settingRepository.put(Keys.KEY_REJECTED, false)
                status = when (val r = testKey(c.provider(provider))) {
                    is LlmResult.Ok, is LlmResult.RateLimited, is LlmResult.QuotaExhausted -> ctx.getString(R.string.settings_key_ok)
                    LlmResult.AuthFailed -> ctx.getString(R.string.settings_key_bad)
                    else -> ctx.getString(R.string.settings_key_error, r.toString().take(60))
                }
                if (c.database.itemDao().queueSize() > 0) c.syncScheduler.extractNow()
            }
        }) { Text(stringResource(R.string.settings_key_test)) }
        if (masked != null) TextButton(onClick = { c.apiKeyStore.delete(provider.name); keyVersion++ }) { Text(stringResource(R.string.settings_key_delete)) }
    }
    status?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    if (compact) return

    val (modelKey, modelDefault) = when (provider) {
        ProviderId.OPENAI -> Keys.OPENAI_MODEL to Defaults.OPENAI_MODEL
        ProviderId.ANTHROPIC -> Keys.ANTHROPIC_MODEL to Defaults.ANTHROPIC_MODEL
        else -> Keys.GEMINI_MODEL to Defaults.GEMINI_MODEL
    }
    SettingText(stringResource(R.string.settings_model), modelKey, modelDefault)
    if (provider == ProviderId.OPENAI) {
        SettingText(stringResource(R.string.settings_base_url), Keys.OPENAI_BASE_URL, Defaults.OPENAI_BASE_URL) { OpenAiCompatProvider.isAllowedBaseUrl(it) }
        Text(stringResource(R.string.settings_base_url_warning), style = MaterialTheme.typography.bodySmall)
    }
    SettingText(stringResource(R.string.settings_budget), Keys.DAILY_BUDGET, Defaults.DAILY_BUDGET.toString(), numeric = true) { (it.toIntOrNull() ?: 0) in 1..500 }
    val usage by remember(provider) { c.llmBudget.observeToday(c.provider(provider)) }.collectAsState(initial = null)
    Text(stringResource(R.string.settings_usage_today, usage?.calls ?: 0), style = MaterialTheme.typography.bodySmall)
}

suspend fun AppContainer.selectProvider(p: ProviderId) {
    settingRepository.put(Keys.PROVIDER, p.name)
    settingRepository.put(Keys.KEY_REJECTED, false)
    // Items queued while no provider was usable start now if this one is.
    if (activeProvider() != null && database.itemDao().queueSize() > 0) syncScheduler.extractNow()
}

/** A 1-token-ish test call: proves the key works without reading any announcement. */
private suspend fun testKey(p: io.github.ngth1010v.campusradar.llm.LlmProvider): LlmResult =
    p.extract(ExtractionRequest("Reply with the JSON object {\"ok\":true}.", "ping", """{"type":"object","properties":{"ok":{"type":"boolean"}},"required":["ok"],"additionalProperties":false}"""))

@Composable
private fun SettingText(label: String, key: String, default: String, numeric: Boolean = false, valid: (String) -> Boolean = { it.isNotBlank() }) {
    val c = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    var value by remember(key) { mutableStateOf<String?>(null) }
    LaunchedEffect(key) { value = c.settingRepository.get(key, default) }
    val v = value ?: return
    InputField(
        v, { new -> value = new; if (valid(new.trim())) scope.launch { c.settingRepository.put(key, new.trim()) } },
        label, isError = !valid(v.trim()),
        keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
    )
}

@Composable
private fun CalendarSetting() {
    val c = LocalAppContainer.current
    val calId by remember { c.settingRepository.observe(Keys.CALENDAR_ID) }.collectAsState(initial = null)
    var calendars by remember { mutableStateOf<List<CalendarInfo>>(emptyList()) }
    var picking by remember { mutableStateOf(false) }
    LaunchedEffect(calId, picking) { calendars = c.calendarGateway.writableCalendars() }
    val name = calendars.firstOrNull { it.id.toString() == calId }?.let { "${it.name} (${it.account})" }
    PickerField(stringResource(R.string.settings_calendar), name ?: stringResource(R.string.settings_calendar_none), { picking = true })
    if (picking) CalendarSetupFlow(onReady = { picking = false }, onDenied = { picking = false }, onDismiss = { picking = false })
}

@Composable
private fun DeleteAll() {
    val c = LocalAppContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    var alsoCalendar by remember { mutableStateOf(true) }
    SettingRow(stringResource(R.string.settings_delete_all), null, onClick = { confirm = true }, titleColor = MaterialTheme.colorScheme.error)
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        text = {
            Column {
                Text(stringResource(R.string.delete_all_confirm))
                if (c.calendarGateway.hasPermission()) SwitchField(stringResource(R.string.delete_all_calendar), alsoCalendar) { alsoCalendar = it }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                confirm = false
                scope.launch {
                    c.deleteEverything(alsoCalendar)
                    (ctx as? Activity)?.recreate()
                }
            }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
    )
}
