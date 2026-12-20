package io.github.ngth1010v.campusradar.ui.settings

import android.app.Activity
import android.app.TimePickerDialog
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.ngth1010v.campusradar.BuildConfig
import io.github.ngth1010v.campusradar.CampusRadarApp
import io.github.ngth1010v.campusradar.R
import io.github.ngth1010v.campusradar.data.backup.RestoreError
import io.github.ngth1010v.campusradar.data.backup.RestoreException
import io.github.ngth1010v.campusradar.data.repo.SettingRepository.Defaults
import io.github.ngth1010v.campusradar.data.repo.SettingRepository.Keys
import io.github.ngth1010v.campusradar.di.AppContainer
import io.github.ngth1010v.campusradar.llm.ExtractionRequest
import io.github.ngth1010v.campusradar.llm.LlmResult
import io.github.ngth1010v.campusradar.llm.OpenAiCompatProvider
import io.github.ngth1010v.campusradar.llm.ProviderId
import io.github.ngth1010v.campusradar.ui.BackTopBar
import io.github.ngth1010v.campusradar.ui.ColorPickerSheet
import io.github.ngth1010v.campusradar.ui.InputField
import io.github.ngth1010v.campusradar.ui.LocalAppContainer
import io.github.ngth1010v.campusradar.ui.Navigator
import io.github.ngth1010v.campusradar.ui.OptionSheet
import io.github.ngth1010v.campusradar.ui.PickerField
import io.github.ngth1010v.campusradar.ui.Route
import io.github.ngth1010v.campusradar.ui.ScreenHeader
import io.github.ngth1010v.campusradar.ui.SectionLabel
import io.github.ngth1010v.campusradar.ui.SettingRow
import io.github.ngth1010v.campusradar.ui.SwitchField
import io.github.ngth1010v.campusradar.ui.guide.GuideMenuDialog
import io.github.ngth1010v.campusradar.ui.openUrl
import io.github.ngth1010v.campusradar.ui.theme.isAppInDarkTheme
import io.github.ngth1010v.campusradar.util.LocalePrefs
import io.github.ngth1010v.campusradar.util.ThemePrefs
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.launch

// Placeholder: the privacy policy site is not built yet.
const val PRIVACY_URL = "https://ngth1010v.github.io/Campus-radar/privacy"

@Composable
fun SettingsScreen(nav: Navigator) {
    val ctx = LocalContext.current
    var guideMenu by remember { mutableStateOf(false) }
    if (guideMenu) GuideMenuDialog { guideMenu = false }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
      ScreenHeader(stringResource(R.string.nav_settings))
      Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp)) {
        SectionLabel(stringResource(R.string.settings_section_general))
        GeneralSettings()

        SectionDivider()
        SectionLabel(stringResource(R.string.settings_section_checks))
        SettingRow(stringResource(R.string.settings_ai), stringResource(R.string.settings_ai_desc), onClick = { nav.push(Route.AiSettings) })
        QuietHours()
        SettingRow(stringResource(R.string.settings_system_notifications), null, onClick = {
            ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
        })

        SectionDivider()
        SectionLabel(stringResource(R.string.settings_section_data))
        DataSettings()

        SectionDivider()
        SectionLabel(stringResource(R.string.settings_about))
        SettingRow(stringResource(R.string.guide_menu_title), null, onClick = { guideMenu = true })
        SettingRow(stringResource(R.string.settings_policy), PRIVACY_URL.removePrefix("https://"), onClick = { openUrl(ctx, PRIVACY_URL) })
        SettingRow(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME), stringResource(R.string.not_official), onClick = null)
      }
    }
}

/** The AI settings, pushed from the Settings tab. */
@Composable
fun AiSettingsScreen(onBack: () -> Unit) {
    Scaffold(topBar = { BackTopBar(stringResource(R.string.settings_ai), onBack) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 32.dp)) {
            AiSettings()
        }
    }
}

/** Solid line between sections, as in Outgo. */
@Composable
private fun SectionDivider() = HorizontalDivider(Modifier.padding(vertical = 16.dp))

/** Language, theme color, dark mode. All three live in SharedPreferences, mirrored into the database for backups. */
@Composable
private fun GeneralSettings() {
    val c = LocalAppContainer.current
    val ctx = LocalContext.current
    val mirror = { (ctx.applicationContext as CampusRadarApp).appScope.launch { c.mirrorPrefsToDatabase() } }
    val langs = mapOf("" to R.string.lang_system, "vi" to R.string.lang_vi, "en" to R.string.lang_en)
    val current = LocalePrefs.get(ctx)
    var langOpen by remember { mutableStateOf(false) }
    SettingRow(stringResource(R.string.settings_language), stringResource(langs[current] ?: R.string.lang_system), onClick = { langOpen = true })
    if (langOpen) OptionSheet(stringResource(R.string.settings_language), langs.keys.toList(), current, { stringResource(langs.getValue(it)) }, onSelect = { tag ->
        langOpen = false
        if (tag != current) {
            LocalePrefs.set(ctx, tag)
            mirror()
            (ctx as? Activity)?.recreate()
        }
    }, onDismiss = { langOpen = false })

    var colorOpen by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.settings_theme_color), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Box(
            Modifier.padding(end = 4.dp).size(32.dp)
                .background(MaterialTheme.colorScheme.primary, CircleShape)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
        )
        OutlinedButton(onClick = { colorOpen = true }) { Text(stringResource(R.string.choose_color), maxLines = 1) }
    }
    if (colorOpen) ColorPickerSheet(
        ThemePrefs.color, { ThemePrefs.save(ctx, it); mirror(); colorOpen = false }, { colorOpen = false },
        stringResource(R.string.settings_theme_default),
    )

    SwitchField(stringResource(R.string.settings_dark_mode), isAppInDarkTheme(), Modifier, bordered = false) { dark ->
        ThemePrefs.saveMode(ctx, if (dark) ThemePrefs.MODE_DARK else ThemePrefs.MODE_LIGHT)
        mirror()
    }
}

private fun hhmm(min: Int) = "%02d:%02d".format(min / 60, min % 60)

/** A row showing the quiet window; a tap opens a bottom sheet to turn it on/off and set its hours. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuietHours() {
    val c = LocalAppContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = c.settingRepository
    val enabled by remember { repo.observeBool(Keys.QUIET_ENABLED, true) }.collectAsState(initial = true)
    val start by remember { repo.observeInt(Keys.QUIET_START_MIN, Defaults.QUIET_START_MIN) }.collectAsState(initial = Defaults.QUIET_START_MIN)
    val end by remember { repo.observeInt(Keys.QUIET_END_MIN, Defaults.QUIET_END_MIN) }.collectAsState(initial = Defaults.QUIET_END_MIN)
    var open by remember { mutableStateOf(false) }
    SettingRow(
        stringResource(R.string.settings_quiet),
        if (enabled) stringResource(R.string.settings_quiet_on, hhmm(start), hhmm(end)) else stringResource(R.string.settings_quiet_off),
        onClick = { open = true },
    )
    if (!open) return
    var on by remember { mutableStateOf(enabled) }
    var from by remember { mutableIntStateOf(start) }
    var to by remember { mutableIntStateOf(end) }
    fun pick(value: Int, set: (Int) -> Unit) =
        TimePickerDialog(ctx, { _, h, m -> set(h * 60 + m) }, value / 60, value % 60, true).show()
    ModalBottomSheet(onDismissRequest = { open = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            Text(stringResource(R.string.settings_quiet), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
            SwitchField(stringResource(R.string.settings_quiet_enable), on, Modifier, bordered = false) { on = it }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PickerField(stringResource(R.string.settings_quiet_from), hhmm(from), { pick(from) { from = it } }, Modifier.weight(1f).padding(top = 8.dp), enabled = on)
                PickerField(stringResource(R.string.settings_quiet_to), hhmm(to), { pick(to) { to = it } }, Modifier.weight(1f).padding(top = 8.dp), enabled = on)
            }
            Button(modifier = Modifier.fillMaxWidth().padding(top = 16.dp), onClick = {
                open = false
                scope.launch {
                    repo.put(Keys.QUIET_ENABLED, on)
                    repo.put(Keys.QUIET_START_MIN, from)
                    repo.put(Keys.QUIET_END_MIN, to)
                }
            }) { Text(stringResource(R.string.save)) }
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
    val providerName: @Composable (ProviderId) -> String = { p ->
        stringResource(
            when (p) {
                ProviderId.GEMINI -> R.string.provider_GEMINI
                ProviderId.OPENAI -> R.string.provider_OPENAI
                ProviderId.ANTHROPIC -> R.string.provider_ANTHROPIC
                ProviderId.DEMO -> R.string.provider_DEMO
            },
        )
    }
    var providerOpen by remember { mutableStateOf(false) }
    if (!compact) SectionLabel(stringResource(R.string.settings_section_supplier))
    SettingRow(stringResource(R.string.settings_provider), providerName(provider), onClick = { providerOpen = true })
    if (providerOpen) OptionSheet(stringResource(R.string.settings_provider), providers, provider, providerName, onSelect = { p ->
        providerOpen = false
        scope.launch { c.selectProvider(p) }
    }, onDismiss = { providerOpen = false })
    if (provider == ProviderId.DEMO) return

    if (provider == ProviderId.GEMINI) {
        SwitchField(stringResource(R.string.onb_age), ageOk, Modifier, bordered = false) { v -> scope.launch { c.settingRepository.put(Keys.AGE_CONFIRMED, v) } }
        if (!ageOk) { Text(stringResource(R.string.onb_age_body), style = MaterialTheme.typography.bodySmall); return }
    }
    intro?.invoke(provider)

    if (!compact) { SectionDivider(); SectionLabel(stringResource(R.string.settings_key)) }
    InputField(
        keyInput, { keyInput = it.trim() }, stringResource(R.string.settings_key_paste),
        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
    Text(
        stringResource(R.string.settings_key_current, masked ?: stringResource(R.string.settings_key_none)),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp),
    )
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(modifier = Modifier.weight(1f), enabled = keyInput.length >= 8, onClick = {
            status = ctx.getString(R.string.settings_key_testing)
            scope.launch {
                c.apiKeyStore.put(provider.name, keyInput)
                keyInput = ""
                keyVersion++
                c.settingRepository.put(Keys.KEY_REJECTED, false)
                status = testMessage(ctx, testKey(c.provider(provider)))
                if (c.database.itemDao().queueSize() > 0) c.syncScheduler.extractNow()
            }
        }) { Text(stringResource(R.string.settings_key_test), maxLines = 1) }
        if (masked != null) Button(
            modifier = Modifier.weight(1f),
            onClick = { c.apiKeyStore.delete(provider.name); keyVersion++ },
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
        ) { Text(stringResource(R.string.settings_key_delete), maxLines = 1) }
    }
    status?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp)) }
    if (compact) return

    SectionDivider()
    SectionLabel(stringResource(R.string.settings_section_model))
    val (modelKey, modelDefault) = when (provider) {
        ProviderId.OPENAI -> Keys.OPENAI_MODEL to Defaults.OPENAI_MODEL
        ProviderId.ANTHROPIC -> Keys.ANTHROPIC_MODEL to Defaults.ANTHROPIC_MODEL
        else -> Keys.GEMINI_MODEL to Defaults.GEMINI_MODEL
    }
    if (provider == ProviderId.OPENAI) {
        SettingText(stringResource(R.string.settings_base_url), Keys.OPENAI_BASE_URL, Defaults.OPENAI_BASE_URL) { OpenAiCompatProvider.isAllowedBaseUrl(it) }
        Text(stringResource(R.string.settings_base_url_warning), style = MaterialTheme.typography.bodySmall)
    }
    val model by remember(modelKey) { c.settingRepository.observe(modelKey) }.collectAsState(initial = null)
    var modelOpen by remember { mutableStateOf(false) }
    SettingRow(stringResource(R.string.settings_model), model ?: modelDefault, onClick = { modelOpen = true })
    if (modelOpen) ModelSheet(provider, modelKey, model ?: modelDefault) { modelOpen = false }
    SettingText(stringResource(R.string.settings_budget), Keys.DAILY_BUDGET, Defaults.DAILY_BUDGET.toString(), numeric = true, modifier = Modifier.padding(top = 16.dp)) { (it.toIntOrNull() ?: 0) in 1..500 }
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

private fun testMessage(ctx: android.content.Context, r: LlmResult): String = when (r) {
    is LlmResult.Ok, is LlmResult.RateLimited, is LlmResult.QuotaExhausted -> ctx.getString(R.string.settings_key_ok)
    LlmResult.AuthFailed -> ctx.getString(R.string.settings_key_bad)
    else -> ctx.getString(R.string.settings_key_error, r.toString().take(60))
}

/** Bottom sheet: the models the provider reports for this key, plus a field for any other model id. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelSheet(provider: ProviderId, modelKey: String, current: String, onDismiss: () -> Unit) {
    val c = LocalAppContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var models by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(provider) { models = c.provider(provider).listModels() }
    var custom by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            Text(stringResource(R.string.settings_model), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
            val list = models
            when {
                list == null -> CircularProgressIndicator(Modifier.padding(16.dp).align(Alignment.CenterHorizontally))
                list.isEmpty() -> Text(stringResource(R.string.settings_model_none), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // Shrinks first, so the field and button below stay above the keyboard.
                else -> LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 360.dp), rememberLazyListState(list.indexOf(current).coerceAtLeast(0))) {
                    items(list) { m ->
                        val pick = { scope.launch { c.settingRepository.put(modelKey, m) }; onDismiss() }
                        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClick = pick).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(m == current, onClick = pick)
                            Text(m, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
            // Above the field: the keyboard stays up in the sheet and would hide a line under the button.
            status?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp)) }
            InputField(custom, { custom = it.trim() }, stringResource(R.string.settings_model_custom), Modifier.padding(top = 16.dp))
            Button(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), enabled = custom.isNotEmpty(), onClick = {
                status = ctx.getString(R.string.settings_key_testing)
                scope.launch {
                    c.settingRepository.put(modelKey, custom)
                    status = testMessage(ctx, testKey(c.provider(provider)))
                }
            }) { Text(stringResource(R.string.settings_key_test)) }
        }
    }
}

@Composable
private fun SettingText(label: String, key: String, default: String, numeric: Boolean = false, modifier: Modifier = Modifier.padding(top = 8.dp), valid: (String) -> Boolean = { it.isNotBlank() }) {
    val c = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    var value by remember(key) { mutableStateOf<String?>(null) }
    LaunchedEffect(key) { value = c.settingRepository.get(key, default) }
    val v = value ?: return
    InputField(
        v, { new -> value = new; if (valid(new.trim())) scope.launch { c.settingRepository.put(key, new.trim()) } },
        label, modifier, isError = !valid(v.trim()),
        keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
    )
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
