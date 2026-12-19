package io.github.ngth1010v.campusradar.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.ngth1010v.campusradar.R
import io.github.ngth1010v.campusradar.data.db.EventEntity
import io.github.ngth1010v.campusradar.data.repo.EventRepository.AcceptResult
import io.github.ngth1010v.campusradar.domain.CheckReason
import io.github.ngth1010v.campusradar.domain.Decision
import io.github.ngth1010v.campusradar.domain.EventFields
import io.github.ngth1010v.campusradar.domain.VN_ZONE
import io.github.ngth1010v.campusradar.domain.toVnDateTime
import io.github.ngth1010v.campusradar.ui.BackTopBar
import io.github.ngth1010v.campusradar.ui.CalendarSetupFlow
import io.github.ngth1010v.campusradar.ui.Chip
import io.github.ngth1010v.campusradar.ui.LabeledValue
import io.github.ngth1010v.campusradar.ui.LocalAppContainer
import io.github.ngth1010v.campusradar.ui.SectionTitle
import io.github.ngth1010v.campusradar.ui.openUrl
import io.github.ngth1010v.campusradar.util.EventFormat
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EventDetailScreen(id: Long, acceptOnOpen: Boolean, onBack: () -> Unit) {
    val c = LocalAppContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val event by remember(id) { c.eventRepository.observe(id) }.collectAsState(initial = null)
    val revisions by remember(id) { c.eventRepository.observeRevisions(id) }.collectAsState(initial = emptyList())
    val sources by remember { c.sourceRepository.observeAll() }.collectAsState(initial = emptyList())
    var setupCalendar by remember { mutableStateOf(false) }
    var calendarDenied by remember { mutableStateOf(false) }
    var userDeleted by remember { mutableStateOf(false) }
    var calendarFailed by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var laterMenu by remember { mutableStateOf(false) }
    var autoAcceptDone by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(id) { c.eventRepository.markSeen(id) }

    fun handle(r: AcceptResult) {
        when (r) {
            AcceptResult.NeedsCalendarSetup -> setupCalendar = true
            AcceptResult.UserDeletedFromCalendar -> userDeleted = true
            AcceptResult.CalendarFailed -> calendarFailed = true
            AcceptResult.Done, AcceptResult.NeedsReview -> Unit
        }
    }
    val onYes: () -> Unit = { scope.launch { handle(c.eventRepository.accept(id, reviewed = true)) } }

    val e = event
    LaunchedEffect(e != null) {
        if (e != null && acceptOnOpen && !autoAcceptDone && !e.needsCheck) { autoAcceptDone = true; onYes() }
    }

    Scaffold(topBar = { BackTopBar(stringResource(R.string.detail_title), onBack) }) { pad ->
        if (e == null) return@Scaffold
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text(e.title, style = MaterialTheme.typography.headlineSmall)
            val reasons = e.checkReasons.split(',').filter { it.isNotBlank() }.mapNotNull { r -> CheckReason.entries.firstOrNull { it.name == r } }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                sources.firstOrNull { it.id == e.sourceId }?.let { Chip(it.label) }
                if (e.changedUnseen) Chip(stringResource(R.string.chip_changed), MaterialTheme.colorScheme.primaryContainer)
                if (e.maybeRemoved) Chip(stringResource(R.string.chip_removed), MaterialTheme.colorScheme.errorContainer)
            }

            if (e.isNotice) {
                NoticeBody(e, reasons)
            } else {
                if (e.needsCheck) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer), modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(stringResource(R.string.detail_check_title), style = MaterialTheme.typography.titleSmall)
                            reasons.forEach { Text("• " + reasonText(ctx, it), style = MaterialTheme.typography.bodyMedium) }
                            Text(stringResource(R.string.detail_check_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
                if (e.maybeRemoved) Text(stringResource(R.string.detail_maybe_removed), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
                LabeledValue(stringResource(R.string.detail_when), e.startAt?.let { EventFormat.line(e.copy(location = null)) } ?: stringResource(R.string.detail_unknown))
                LabeledValue(stringResource(R.string.detail_where), e.location ?: stringResource(R.string.detail_unknown))
                e.regDeadlineAt?.let { LabeledValue(stringResource(R.string.detail_deadline), EventFormat.dateTime(it)) }
                e.regUrl?.let { url ->
                    TextButton(onClick = { openUrl(ctx, url) }) { Text(stringResource(R.string.detail_register) + ": " + url, maxLines = 1) }
                }
                TextButton(onClick = { editing = true }) { Text(stringResource(R.string.action_edit)) }
            }

            TextButton(onClick = { openUrl(ctx, e.sourceUrl) }) { Text(stringResource(R.string.action_open_page)) }
            val extra = e.extraSourceUrls.lines().filter { it.isNotBlank() }
            if (extra.isNotEmpty()) {
                SectionTitle(stringResource(R.string.detail_also_on))
                extra.forEach { u -> TextButton(onClick = { openUrl(ctx, u) }) { Text(u, maxLines = 1) } }
            }

            if (!e.isNotice) CalendarSection(e, onUpdate = { scope.launch { handle(c.eventRepository.updateCalendar(id)) } })

            if (revisions.isNotEmpty()) {
                SectionTitle(stringResource(R.string.detail_history))
                revisions.forEach { r ->
                    val changes = runCatching { Json.parseToJsonElement(r.changes).jsonObject }.getOrNull()
                    Text(EventFormat.dateTime(r.detectedAt), style = MaterialTheme.typography.labelMedium)
                    changes?.forEach { (k, v) ->
                        val arr = v.jsonArray
                        Text("$k: ${arr[0].jsonPrimitive.content} → ${arr[1].jsonPrimitive.content}".replace("null", "–"), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.detail_question), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                // Stays enabled after Yes until the calendar write succeeds, so a cancelled setup can be retried.
                Button(onClick = onYes, enabled = e.decision != Decision.ACCEPTED || (e.calEventId == null && !e.calViaIntent)) { Text(stringResource(R.string.action_yes)) }
                OutlinedButton(onClick = { scope.launch { c.eventRepository.decline(id) } }, enabled = e.decision != Decision.DECLINED) {
                    Text(stringResource(R.string.action_no))
                }
                Column {
                    OutlinedButton(onClick = { laterMenu = true }) { Text(stringResource(R.string.action_later)) }
                    DropdownMenu(expanded = laterMenu, onDismissRequest = { laterMenu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.later_3h)) }, onClick = {
                            laterMenu = false; scope.launch { c.eventRepository.snooze(id, 180) }
                        })
                        DropdownMenuItem(text = { Text(stringResource(R.string.later_tomorrow)) }, onClick = {
                            laterMenu = false
                            val at = LocalDate.now(VN_ZONE).plusDays(1).atTime(7, 30).atZone(VN_ZONE).toInstant().toEpochMilli()
                            scope.launch { c.eventRepository.snooze(id, ((at - System.currentTimeMillis()) / 60_000).toInt()) }
                        })
                    }
                }
            }
            if (e.decision != Decision.PENDING) {
                TextButton(onClick = { scope.launch { c.eventRepository.reset(id) } }) { Text(stringResource(R.string.action_undo_decision)) }
            }
            if (calendarDenied || calendarFailed) {
                Text(stringResource(if (calendarDenied) R.string.calendar_permission_denied else R.string.detail_calendar_failed), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
            }
            if ((calendarDenied || !c.calendarGateway.hasPermission()) && e.decision == Decision.ACCEPTED && e.calEventId == null && !e.calViaIntent) {
                OutlinedButton(onClick = {
                    runCatching { ctx.startActivity(c.calendarGateway.insertIntent(e, ctx.getString(R.string.calendar_deadline_title))) }
                    scope.launch { c.eventRepository.markAddedViaIntent(id) }
                }) { Text(stringResource(R.string.action_add_via_app)) }
            }
        }
    }

    if (setupCalendar) {
        CalendarSetupFlow(
            onReady = { setupCalendar = false; scope.launch { c.eventRepository.get(id)?.let { handle(c.eventRepository.writeCalendar(it)) } } },
            onDenied = { setupCalendar = false; calendarDenied = true },
            onDismiss = { setupCalendar = false },
        )
    }
    if (userDeleted) {
        AlertDialog(
            onDismissRequest = { userDeleted = false },
            text = { Text(stringResource(R.string.detail_removed_from_calendar)) },
            confirmButton = { TextButton(onClick = { userDeleted = false; scope.launch { handle(c.eventRepository.accept(id, reviewed = true, force = true)) } }) { Text(stringResource(R.string.detail_add_again)) } },
            dismissButton = { TextButton(onClick = { userDeleted = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (editing && e != null) EditDialog(e, onDismiss = { editing = false }) { f -> editing = false; scope.launch { c.eventRepository.edit(id, f) } }
}

@Composable
private fun NoticeBody(e: EventEntity, reasons: List<CheckReason>) {
    val ctx = LocalContext.current
    val text = when {
        CheckReason.LOCAL_ONLY in reasons -> R.string.detail_notice_local
        CheckReason.ATTACHMENT_ONLY in reasons -> R.string.detail_notice_attachment
        else -> R.string.detail_notice_unreadable
    }
    Text(stringResource(text), modifier = Modifier.padding(vertical = 12.dp))
    if (CheckReason.ATTACHMENT_ONLY in reasons) e.regUrl?.let { url ->
        TextButton(onClick = { openUrl(ctx, url) }) { Text(stringResource(R.string.detail_open_attachment)) }
    }
}

@Composable
private fun CalendarSection(e: EventEntity, onUpdate: () -> Unit) {
    if (e.decision != Decision.ACCEPTED) return
    SectionTitle(stringResource(R.string.detail_calendar))
    when {
        e.calViaIntent -> Text(stringResource(R.string.detail_via_app))
        e.calEventId != null && e.calFieldsHash != e.fieldsHash -> {
            Text(stringResource(R.string.detail_calendar_outdated))
            Button(onClick = onUpdate) { Text(stringResource(R.string.action_update_calendar)) }
        }
        e.calEventId != null -> Text(stringResource(R.string.detail_in_calendar))
        else -> Text(stringResource(R.string.detail_not_in_calendar))
    }
}

private val inputFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
private val inputDate = DateTimeFormatter.ofPattern("dd/MM/yyyy")

private fun Long.toInput(allDay: Boolean) = toVnDateTime().let { if (allDay) it.format(inputDate) else it.format(inputFormat) }

/** "" → null; "dd/MM/yyyy" → all-day; "dd/MM/yyyy HH:mm" → timed. Throws on anything else. */
private fun parseInput(s: String): Pair<LocalDateTime, Boolean>? {
    val t = s.trim()
    if (t.isEmpty()) return null
    return if (t.length <= 10) LocalDate.parse(t, inputDate).atStartOfDay() to true else LocalDateTime.parse(t, inputFormat) to false
}

@Composable
private fun EditDialog(e: EventEntity, onDismiss: () -> Unit, onSave: (EventFields) -> Unit) {
    var title by remember { mutableStateOf(e.title) }
    var start by remember { mutableStateOf(e.startAt?.toInput(e.allDay).orEmpty()) }
    var end by remember { mutableStateOf(e.endAt?.toInput(e.allDay).orEmpty()) }
    var location by remember { mutableStateOf(e.location.orEmpty()) }
    var deadline by remember { mutableStateOf(e.regDeadlineAt?.toInput(false).orEmpty()) }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.edit_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text(stringResource(R.string.edit_field_title)) })
                OutlinedTextField(start, { start = it }, label = { Text(stringResource(R.string.edit_field_start)) }, singleLine = true)
                OutlinedTextField(end, { end = it }, label = { Text(stringResource(R.string.edit_field_end)) }, singleLine = true)
                OutlinedTextField(location, { location = it }, label = { Text(stringResource(R.string.edit_field_location)) })
                OutlinedTextField(deadline, { deadline = it }, label = { Text(stringResource(R.string.edit_field_deadline)) }, singleLine = true)
                if (error) Text(stringResource(R.string.edit_bad_date), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                try {
                    val s = parseInput(start)
                    val en = parseInput(end)
                    val d = parseInput(deadline)
                    onSave(EventFields(title.trim().ifEmpty { e.title }, s?.first, en?.first, s?.second ?: false, location.trim().ifEmpty { null }, d?.first, e.regUrl))
                } catch (ex: Exception) {
                    error = true
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun reasonText(ctx: android.content.Context, r: CheckReason): String = ctx.getString(
    when (r) {
        CheckReason.LOW_CONFIDENCE -> R.string.reason_LOW_CONFIDENCE
        CheckReason.AMBIGUOUS -> R.string.reason_AMBIGUOUS
        CheckReason.TIME_MISSING -> R.string.reason_TIME_MISSING
        CheckReason.BAD_DATE -> R.string.reason_BAD_DATE
        CheckReason.DATE_OUT_OF_RANGE -> R.string.reason_DATE_OUT_OF_RANGE
        CheckReason.END_BEFORE_START -> R.string.reason_END_BEFORE_START
        CheckReason.TOO_LONG -> R.string.reason_TOO_LONG
        CheckReason.DEADLINE_AFTER_START -> R.string.reason_DEADLINE_AFTER_START
        CheckReason.SOURCE_TEXT_MISSING -> R.string.reason_SOURCE_TEXT_MISSING
        CheckReason.DATE_MISMATCH -> R.string.reason_DATE_MISMATCH
        CheckReason.WEEKDAY_MISMATCH -> R.string.reason_WEEKDAY_MISMATCH
        CheckReason.LOCATION_NOT_IN_TEXT -> R.string.reason_LOCATION_NOT_IN_TEXT
        CheckReason.NO_DATE -> R.string.reason_NO_DATE
        CheckReason.BAD_TITLE -> R.string.reason_BAD_TITLE
        CheckReason.ATTACHMENT_ONLY -> R.string.reason_ATTACHMENT_ONLY
        CheckReason.MAY_BE_REMOVED -> R.string.reason_MAY_BE_REMOVED
        CheckReason.UNREADABLE -> R.string.reason_UNREADABLE
        CheckReason.LOCAL_ONLY -> R.string.reason_LOCAL_ONLY
    },
)
