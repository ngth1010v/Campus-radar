package io.github.ngth1010v.campusradar.ui.settings

import android.app.Activity
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import io.github.ngth1010v.campusradar.ui.LocalAppContainer
import io.github.ngth1010v.campusradar.ui.Navigator
import io.github.ngth1010v.campusradar.ui.Route
import io.github.ngth1010v.campusradar.ui.SectionTitle
import io.github.ngth1010v.campusradar.ui.openUrl
import io.github.ngth1010v.campusradar.ui.relativeTime
import io.github.ngth1010v.campusradar.ui.sources.CheckRow
import io.github.ngth1010v.campusradar.util.LocalePrefs
import kotlinx.coroutines.launch

const val PRIVACY_URL = "https://ngth1010v.github.io/Campus-radar/privacy"

@Composable
fun SettingsScreen(nav: Navigator) {
    val c = LocalAppContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        AiSettings(nav)

        SectionTitle(stringResource(R.string.settings_calendar))
        CalendarSetting()

        SectionTitle(stringResource(R.string.settings_notifications))
        val quiet by remember { c.settingRepository.observeBool(Keys.QUIET_ENABLED, true) }.collectAsState(initial = true)
        CheckRow(stringResource(R.string.settings_quiet), quiet) { v -> scope.launch { c.settingRepository.put(Keys.QUIET_ENABLED, v) } }
        val later by remember { c.settingRepository.observeInt(Keys.LATER_MIN, Defaults.LATER_MIN) }.collectAsState(initial = Defaults.LATER_MIN)
        Text(stringResource(R.string.settings_later), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
        listOf(60 to R.string.interval_1h, 180 to R.string.interval_3h, 360 to R.string.interval_6h).forEach { (m, res) ->
            Radio(stringResource(res), later == m) { scope.launch { c.settingRepository.put(Keys.LATER_MIN, m) } }
        }
        TextButton(onClick = {
            ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
        }) { Text(stringResource(R.string.settings_system_notifications)) }

        SectionTitle(stringResource(R.string.settings_background))
        val lastOk by remember { c.settingRepository.observe(Keys.LAST_SYNC_OK_AT) }.collectAsState(initial = null)
        Text(stringResource(R.string.settings_last_check, relativeTime(ctx, lastOk?.toLongOrNull())), style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = { nav.push(Route.OemGuide) }) { Text(stringResource(R.string.settings_background_help)) }

        SectionTitle(stringResource(R.string.settings_language))
        val current = LocalePrefs.get(ctx)
        listOf("" to R.string.lang_system, "vi" to R.string.lang_vi, "en" to R.string.lang_en).forEach { (tag, res) ->
            Radio(stringResource(res), current == tag) {
                LocalePrefs.set(ctx, tag)
                (ctx as? Activity)?.recreate()
            }
        }

        SectionTitle(stringResource(R.string.settings_privacy))
        TextButton(onClick = { nav.push(Route.WhatSent) }) { Text(stringResource(R.string.settings_what_sent)) }
        TextButton(onClick = { openUrl(ctx, PRIVACY_URL) }) { Text(stringResource(R.string.settings_policy)) }
        DeleteAll()

        SectionTitle(stringResource(R.string.settings_about))
        Text(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.not_official), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun AiSettings(nav: Navigator?, compact: Boolean = false) {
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

    SectionTitle(stringResource(R.string.settings_ai))
    Text(stringResource(R.string.settings_provider), style = MaterialTheme.typography.labelLarge)
    ProviderId.entries.filter { it != ProviderId.DEMO || BuildConfig.DEBUG }.forEach { p ->
        val res = when (p) {
            ProviderId.GEMINI -> R.string.provider_GEMINI
            ProviderId.OPENAI -> R.string.provider_OPENAI
            ProviderId.ANTHROPIC -> R.string.provider_ANTHROPIC
            ProviderId.DEMO -> R.string.provider_DEMO
        }
        Radio(stringResource(res), provider == p) {
            scope.launch {
                c.settingRepository.put(Keys.PROVIDER, p.name)
                c.settingRepository.put(Keys.KEY_REJECTED, false)
                // Items queued while no provider was usable start now if this one is.
                if (c.activeProvider() != null && c.database.itemDao().queueSize() > 0) c.syncScheduler.extractNow()
            }
        }
    }
    if (provider == ProviderId.DEMO) return

    if (provider == ProviderId.GEMINI) {
        CheckRow(stringResource(R.string.onb_age), ageOk) { v -> scope.launch { c.settingRepository.put(Keys.AGE_CONFIRMED, v) } }
        if (!ageOk) { Text(stringResource(R.string.onb_age_body), style = MaterialTheme.typography.bodySmall); return }
        if (nav != null) TextButton(onClick = { nav.push(Route.KeyGuide) }) { Text(stringResource(R.string.settings_key_guide)) }
    }

    Text(stringResource(R.string.settings_key) + ": " + (masked ?: stringResource(R.string.settings_key_none)), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
    OutlinedTextField(
        keyInput, { keyInput = it.trim() }, singleLine = true, label = { Text(stringResource(R.string.settings_key_paste)) },
        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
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
    OutlinedTextField(
        v, { new -> value = new; if (valid(new.trim())) scope.launch { c.settingRepository.put(key, new.trim()) } },
        label = { Text(label) }, singleLine = true, isError = !valid(v.trim()),
        keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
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
    Text(name ?: stringResource(R.string.settings_calendar_none), style = MaterialTheme.typography.bodyMedium)
    OutlinedButton(onClick = { picking = true }) { Text(stringResource(R.string.settings_calendar_choose)) }
    if (picking) CalendarSetupFlow(onReady = { picking = false }, onDenied = { picking = false }, onDismiss = { picking = false })
}

@Composable
private fun DeleteAll() {
    val c = LocalAppContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    var alsoCalendar by remember { mutableStateOf(true) }
    TextButton(onClick = { confirm = true }) { Text(stringResource(R.string.settings_delete_all), color = MaterialTheme.colorScheme.error) }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        text = {
            Column {
                Text(stringResource(R.string.delete_all_confirm))
                if (c.calendarGateway.hasPermission()) CheckRow(stringResource(R.string.delete_all_calendar), alsoCalendar) { alsoCalendar = it }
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

@Composable
private fun Radio(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected, onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick = onClick)
        Text(text)
    }
}
