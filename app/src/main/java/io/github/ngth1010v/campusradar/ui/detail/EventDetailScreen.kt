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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import io.github.ngth1010v.campusradar.ui.Tile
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
import io.github.ngth1010v.campusradar.ui.DateTimeField
import io.github.ngth1010v.campusradar.ui.InputField
import io.github.ngth1010v.campusradar.ui.SwitchField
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EventDetailScreen(id: Long, acceptOnOpen: Boolean, laterOnOpen: Boolean, onBack: () -> Unit) {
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

    Scaffold(
        topBar = { BackTopBar(stringResource(R.string.detail_title), onBack) },
        bottomBar = {
            if (e != null) DecisionBar(
                e, laterOnOpen, onYes = onYes,
                onNo = { scope.launch { c.eventRepository.decline(id) } },
                onLater = { minutes -> scope.launch { c.eventRepository.snooze(id, minutes) } },
                onUndo = { scope.launch { c.eventRepository.reset(id) } },
            )
        },
    ) { pad ->
        if (e == null) return@Scaffold
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(e.title, style = MaterialTheme.typography.headlineSmall)
            val reasons = e.checkReasons.split(',').filter { it.isNotBlank() }.mapNotNull { r -> CheckReason.entries.firstOrNull { it.name == r } }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 8.dp)) {
                sources.firstOrNull { it.id == e.sourceId }?.let { Chip(it.label) }
                if (e.changedUnseen) Chip(stringResource(R.string.chip_changed), MaterialTheme.colorScheme.primaryContainer)
                if (e.maybeRemoved) Chip(stringResource(R.string.chip_removed), MaterialTheme.colorScheme.errorContainer)
            }

            if (e.isNotice) {
                NoticeBody(e, reasons)
            } else {
                if (e.needsCheck) {
                    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
                        Column(Modifier.padding(16.dp)) {
                            Text(stringResource(R.string.detail_check_title), style = MaterialTheme.typography.titleSmall)
                            reasons.forEach { Text("• " + reasonText(ctx, it), style = MaterialTheme.typography.bodyMedium) }
                            Text(stringResource(R.string.detail_check_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
                if (e.maybeRemoved) Text(stringResource(R.string.detail_maybe_removed), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
                Tile(Modifier.padding(top = 16.dp)) {
                    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp)) {
                        LabeledValue(stringResource(R.string.detail_when), e.startAt?.let { EventFormat.line(e.copy(location = null)) } ?: stringResource(R.string.detail_unknown))
                        LabeledValue(stringResource(R.string.detail_where), e.location ?: stringResource(R.string.detail_unknown))
                        e.regDeadlineAt?.let { LabeledValue(stringResource(R.string.detail_deadline), EventFormat.dateTime(it)) }
                        e.regUrl?.let { url ->
                            TextButton(onClick = { openUrl(ctx, url) }, contentPadding = PaddingValues(0.dp)) {
                                Text(stringResource(R.string.detail_register) + ": " + url, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 12.dp)) {
                if (!e.isNotice) OutlinedButton(onClick = { editing = true }) { Text(stringResource(R.string.action_edit)) }
                OutlinedButton(onClick = { openUrl(ctx, e.sourceUrl) }) { Text(stringResource(R.string.action_open_page)) }
            }
            val extra = e.extraSourceUrls.lines().filter { it.isNotBlank() }
            if (extra.isNotEmpty()) {
                SectionTitle(stringResource(R.string.detail_also_on))
                extra.forEach { u -> TextButton(onClick = { openUrl(ctx, u) }) { Text(u, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
            }

            if (!e.isNotice) CalendarSection(e, onUpdate = { scope.launch { handle(c.eventRepository.updateCalendar(id)) } })
            if (calendarDenied || calendarFailed) {
                Text(stringResource(if (calendarDenied) R.string.calendar_permission_denied else R.string.detail_calendar_failed), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
            }
            if ((calendarDenied || !c.calendarGateway.hasPermission()) && e.decision == Decision.ACCEPTED && e.calEventId == null && !e.calViaIntent) {
                OutlinedButton(onClick = {
                    runCatching { ctx.startActivity(c.calendarGateway.insertIntent(e, ctx.getString(R.string.calendar_deadline_title))) }
                    scope.launch { c.eventRepository.markAddedViaIntent(id) }
                }, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.action_add_via_app)) }
            }

            if (revisions.isNotEmpty()) {
                SectionTitle(stringResource(R.string.detail_history))
                revisions.forEach { r ->
                    val changes = runCatching { Json.parseToJsonElement(r.changes).jsonObject }.getOrNull()
                    Text(EventFormat.dateTime(r.detectedAt), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                    changes?.forEach { (k, v) ->
                        val arr = v.jsonArray
                        Text("$k: ${arr[0].jsonPrimitive.content} → ${arr[1].jsonPrimitive.content}".replace("null", "–"), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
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

/** "Are you attending?" pinned above the system bar, so the answer is always one tap away. */
@Composable
private fun DecisionBar(e: EventEntity, laterOnOpen: Boolean, onYes: () -> Unit, onNo: () -> Unit, onLater: (Int) -> Unit, onUndo: () -> Unit) {
    // Opened by the notification's Later: ask how long right away.
    var laterMenu by rememberSaveable { mutableStateOf(laterOnOpen) }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.detail_question), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (e.decision != Decision.PENDING) TextButton(onClick = onUndo) { Text(stringResource(R.string.action_undo_decision)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                // Stays enabled after Yes until the calendar write succeeds, so a cancelled setup can be retried.
                Button(onClick = onYes, enabled = e.decision != Decision.ACCEPTED || (e.calEventId == null && !e.calViaIntent), modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.action_yes), maxLines = 1)
                }
                OutlinedButton(onClick = onNo, enabled = e.decision != Decision.DECLINED, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.action_no), maxLines = 1) }
                Box(Modifier.weight(1f)) {
                    OutlinedButton(onClick = { laterMenu = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_later), maxLines = 1) }
                    LaterMenu(laterMenu, { laterMenu = false }, onLater)
                }
            }
        }
    }
}

/** "Later": asks how long to wait each time; [onPick] gets minutes. */
@Composable
fun LaterMenu(expanded: Boolean, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(text = { Text(stringResource(R.string.later_1h)) }, onClick = { onDismiss(); onPick(60) })
        DropdownMenuItem(text = { Text(stringResource(R.string.later_3h)) }, onClick = { onDismiss(); onPick(180) })
        DropdownMenuItem(text = { Text(stringResource(R.string.later_tomorrow)) }, onClick = {
            onDismiss()
            val at = LocalDate.now(VN_ZONE).plusDays(1).atTime(7, 30).atZone(VN_ZONE).toInstant().toEpochMilli()
            onPick(((at - System.currentTimeMillis()) / 60_000).toInt())
        })
    }
}

@Composable
private fun NoticeBody(e: EventEntity, reasons: List<CheckReason>) {
    val ctx = LocalContext.current
    val text = when {
        CheckReason.LOCAL_ONLY in reasons -> R.string.detail_notice_local
        CheckReason.ATTACHMENT_ONLY in reasons -> R.string.detail_notice_attachment
        else -> R.string.detail_notice_unreadable
    }
    Text(stringResource(text), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 16.dp))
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
            FilledTonalButton(onClick = onUpdate, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.action_update_calendar)) }
        }
        e.calEventId != null -> Text(stringResource(R.string.detail_in_calendar))
        else -> Text(stringResource(R.string.detail_not_in_calendar))
    }
}

@Composable
private fun EditDialog(e: EventEntity, onDismiss: () -> Unit, onSave: (EventFields) -> Unit) {
    var title by remember { mutableStateOf(e.title) }
    var allDay by remember { mutableStateOf(e.allDay) }
    var start by remember { mutableStateOf(e.startAt?.toVnDateTime()) }
    var end by remember { mutableStateOf(e.endAt?.toVnDateTime()) }
    var location by remember { mutableStateOf(e.location.orEmpty()) }
    var deadline by remember { mutableStateOf(e.regDeadlineAt?.toVnDateTime()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.edit_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                InputField(title, { title = it }, stringResource(R.string.edit_field_title))
                SwitchField(stringResource(R.string.edit_field_all_day), allDay) { allDay = it }
                DateTimeField(stringResource(R.string.edit_field_start), start, withTime = !allDay) { start = it }
                DateTimeField(stringResource(R.string.edit_field_end), end, withTime = !allDay, from = start) { end = it }
                InputField(location, { location = it }, stringResource(R.string.edit_field_location))
                DateTimeField(stringResource(R.string.edit_field_deadline), deadline, withTime = true, from = start) { deadline = it }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                fun LocalDateTime.day() = if (allDay) toLocalDate().atStartOfDay() else this
                onSave(EventFields(title.trim().ifEmpty { e.title }, start?.day(), end?.day(), allDay && start != null, location.trim().ifEmpty { null }, deadline, e.regUrl))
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
