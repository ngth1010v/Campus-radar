package io.github.ngth1010v.campusradar.ui.sources

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.size
import io.github.ngth1010v.campusradar.ui.EmptyState
import io.github.ngth1010v.campusradar.ui.ScreenHeader
import io.github.ngth1010v.campusradar.ui.Tile
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.github.ngth1010v.campusradar.ui.ChoiceField
import io.github.ngth1010v.campusradar.ui.InputField
import io.github.ngth1010v.campusradar.ui.SwitchField
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ngth1010v.campusradar.R
import io.github.ngth1010v.campusradar.data.db.SourceEntity
import io.github.ngth1010v.campusradar.domain.SourceKind
import io.github.ngth1010v.campusradar.domain.SourceStatus
import io.github.ngth1010v.campusradar.ingest.HttpFetcher
import io.github.ngth1010v.campusradar.source.ProbeOutcome
import io.github.ngth1010v.campusradar.source.ProbeResult
import io.github.ngth1010v.campusradar.ui.Chip
import io.github.ngth1010v.campusradar.ui.LocalAppContainer
import io.github.ngth1010v.campusradar.ui.Navigator
import io.github.ngth1010v.campusradar.ui.Route
import io.github.ngth1010v.campusradar.ui.SectionTitle
import io.github.ngth1010v.campusradar.ui.relativeTime
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcesScreen(nav: Navigator, addUrl: String?, onAddUrlConsumed: () -> Unit) {
    val c = LocalAppContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val sources by remember { c.sourceRepository.observeAll() }.collectAsState(initial = null)
    var adding by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<SourceEntity?>(null) }
    LaunchedEffect(addUrl) { if (addUrl != null) { adding = addUrl; onAddUrlConsumed() } }

    Scaffold(
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { adding = "" }, icon = { Icon(painterResource(R.drawable.ph_plus), null) }, text = { Text(stringResource(R.string.source_add)) })
        },
        snackbarHost = { SnackbarHost(snackbar) },
        // The tab host already pads for the system bars.
        contentWindowInsets = WindowInsets(0),
    ) { pad ->
        val list = sources ?: return@Scaffold
        LazyColumn(
            Modifier.padding(pad).fillMaxSize(),
            // Bottom room so the last row clears the add button.
            contentPadding = PaddingValues(bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(contentType = "header") { ScreenHeader(stringResource(R.string.nav_sources)) }
            if (list.isEmpty()) item(contentType = "empty") { EmptyState(stringResource(R.string.sources_empty), R.drawable.ph_globe_simple) }
            items(list, key = { it.id }) { s ->
                Box(Modifier.padding(horizontal = 16.dp)) { SourceRow(
                    s,
                    onEdit = { nav.push(Route.SourceEdit(s.id)) },
                    onCheck = { scope.launch { c.sourceRepository.checkNow(s) } },
                    onTryAi = {
                        scope.launch {
                            if (c.sourceRepository.tryAiOnNewest(s.id)) snackbar.showSnackbar(ctx.getString(R.string.source_try_ai_started))
                        }
                    },
                    onPause = { scope.launch { c.sourceRepository.setPaused(s, !s.paused) } },
                    onRemove = { removing = s },
                ) }
            }
        }
    }

    adding?.let { initial ->
        ModalBottomSheet(onDismissRequest = { adding = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.verticalScroll(rememberScrollState())) { AddSourceContent(initial, onAdded = { adding = null }) }
        }
    }
    removing?.let { s ->
        AlertDialog(
            onDismissRequest = { removing = null },
            text = { Text(stringResource(R.string.source_remove_confirm, s.label)) },
            confirmButton = { TextButton(onClick = { removing = null; scope.launch { c.sourceRepository.remove(s.id) } }) { Text(stringResource(R.string.source_remove)) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceRow(s: SourceEntity, onEdit: () -> Unit, onCheck: () -> Unit, onTryAi: () -> Unit, onPause: () -> Unit, onRemove: () -> Unit) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    Tile(onClick = onEdit) { Row(Modifier.padding(start = 16.dp, top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(s.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(s.url, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(top = 6.dp),
            ) {
                if (s.paused) Chip(stringResource(R.string.source_paused))
                else Chip(statusText(ctx, s.status, s.statusDetail), if (s.status.needsAttention) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer)
                val muted = MaterialTheme.colorScheme.onSurfaceVariant
                Text(
                    if (s.lastCheckedAt == null) stringResource(R.string.source_never_checked)
                    else stringResource(R.string.source_checked_ago, relativeTime(ctx, s.lastCheckedAt)),
                    style = MaterialTheme.typography.labelSmall, color = muted,
                )
                s.lastNewItemAt?.let { Text(stringResource(R.string.source_last_new, relativeTime(ctx, it)), style = MaterialTheme.typography.labelSmall, color = muted) }
            }
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(painterResource(R.drawable.ph_dots_three_vertical), stringResource(R.string.more)) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.source_check_now)) }, onClick = { menu = false; onCheck() })
                if (!s.localOnly) DropdownMenuItem(text = { Text(stringResource(R.string.source_try_ai)) }, onClick = { menu = false; onTryAi() })
                DropdownMenuItem(text = { Text(stringResource(if (s.paused) R.string.source_resume else R.string.source_pause)) }, onClick = { menu = false; onPause() })
                DropdownMenuItem(text = { Text(stringResource(R.string.source_edit)) }, onClick = { menu = false; onEdit() })
                DropdownMenuItem(text = { Text(stringResource(R.string.source_remove), color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; onRemove() })
            }
        }
    } }
}

fun statusText(ctx: Context, status: SourceStatus, detail: String?): String {
    if (detail == HttpFetcher.DETAIL_INSECURE) return ctx.getString(R.string.status_insecure)
    val base = ctx.getString(
        when (status) {
            SourceStatus.NEW -> R.string.status_NEW
            SourceStatus.OK -> R.string.status_OK
            SourceStatus.NO_CHANGE_LONG -> R.string.status_NO_CHANGE_LONG
            SourceStatus.EMPTY_PAGE -> R.string.status_EMPTY_PAGE
            SourceStatus.JS_REQUIRED -> R.string.status_JS_REQUIRED
            SourceStatus.BLOCKED_ROBOTS -> R.string.status_BLOCKED_ROBOTS
            SourceStatus.TLS_ERROR -> R.string.status_TLS_ERROR
            SourceStatus.HTTP_ERROR -> R.string.status_HTTP_ERROR
            SourceStatus.NETWORK -> R.string.status_NETWORK
            SourceStatus.PARSER_SUSPECT -> R.string.status_PARSER_SUSPECT
        },
    )
    return if (status == SourceStatus.HTTP_ERROR && detail != null) "$base ($detail)" else base
}

fun kindText(ctx: Context, k: SourceKind) = ctx.getString(
    when (k) {
        SourceKind.PAGE -> R.string.kind_PAGE
        SourceKind.LISTING -> R.string.kind_LISTING
        SourceKind.FEED -> R.string.kind_FEED
    },
)

/** Paste URL → check (no AI) → "What we found" → save. Also used by onboarding. */
@Composable
fun AddSourceContent(initialUrl: String, onAdded: () -> Unit) {
    val c = LocalAppContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(initialUrl) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var found by remember { mutableStateOf<ProbeResult?>(null) }

    fun probe() {
        busy = true; error = null; found = null
        scope.launch {
            if (c.sourceRepository.exists(url)) { error = ctx.getString(R.string.source_exists); busy = false; return@launch }
            when (val r = c.sourceRepository.probe(url)) {
                is ProbeOutcome.Found -> found = r.result
                is ProbeOutcome.Failed -> error = statusText(ctx, r.status, r.detail)
                ProbeOutcome.InvalidUrl -> error = ctx.getString(R.string.source_invalid_url)
            }
            busy = false
        }
    }

    // Not scrollable itself: callers (sheet, onboarding) already scroll.
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text(stringResource(R.string.source_add_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))
        InputField(url, { url = it; found = null }, stringResource(R.string.source_url_hint))
        Button(onClick = ::probe, enabled = url.isNotBlank() && !busy, modifier = Modifier.padding(top = 12.dp).fillMaxWidth()) { Text(stringResource(R.string.source_test)) }
        if (busy) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 16.dp)) {
            CircularProgressIndicator(Modifier.padding(end = 12.dp).size(24.dp), strokeWidth = 3.dp)
            Text(stringResource(R.string.source_testing), style = MaterialTheme.typography.bodySmall)
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
        found?.let { FoundContent(it, onAdded) }
    }
}

@Composable
private fun FoundContent(p: ProbeResult, onAdded: () -> Unit) {
    val c = LocalAppContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var label by remember(p) { mutableStateOf(p.title.take(60)) }
    var kind by remember(p) { mutableStateOf(p.suggestedKind) }
    var useFeed by remember(p) { mutableStateOf(p.feedUrl != null && p.suggestedKind != SourceKind.FEED) }
    var localOnly by remember(p) { mutableStateOf(p.aiBlocked) }

    SectionTitle(stringResource(R.string.source_found))
    Tile { Column(Modifier.padding(16.dp)) {
        Text(p.title, style = MaterialTheme.typography.titleMedium)
        Text(kindText(ctx, p.suggestedKind) + " · " + stringResource(R.string.source_found_items, p.itemCount), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (p.newest.isNotEmpty()) {
            Text(stringResource(R.string.source_found_newest), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))
            p.newest.forEach { Text("• " + it.text.ifEmpty { it.url }, style = MaterialTheme.typography.bodySmall, maxLines = 2) }
        }
        if (p.dates.isNotEmpty()) {
            Text(stringResource(R.string.source_found_dates), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))
            p.dates.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, maxLines = 2) }
        }
        if (p.attachments.isNotEmpty()) {
            Text(stringResource(R.string.source_found_attachments), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))
            p.attachments.forEach { Text("• " + it.text.ifEmpty { it.url }, style = MaterialTheme.typography.bodySmall, maxLines = 1) }
        }
    } }
    if (p.fetchMode == io.github.ngth1010v.campusradar.domain.FetchMode.WEBVIEW) Text(stringResource(R.string.source_found_webview), modifier = Modifier.padding(top = 8.dp))
    if (p.aiBlocked) Text(stringResource(R.string.source_ai_blocked), color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.padding(top = 8.dp))

    InputField(label, { label = it }, stringResource(R.string.source_label), Modifier.padding(top = 12.dp))
    if (p.feedUrl != null && p.suggestedKind != SourceKind.FEED) {
        Text(stringResource(R.string.source_found_feed), modifier = Modifier.padding(top = 8.dp))
        SwitchField(stringResource(R.string.source_use_feed), useFeed) { useFeed = it }
    }
    if (!useFeed && p.suggestedKind != SourceKind.FEED) {
        ChoiceField(stringResource(R.string.source_kind), listOf(SourceKind.LISTING, SourceKind.PAGE), kind, { kindText(ctx, it) }) { kind = it }
    }
    SwitchField(stringResource(R.string.source_local_only), localOnly) { localOnly = it }
    Button(
        onClick = { scope.launch { c.sourceRepository.add(p, label, kind, useFeed, localOnly); onAdded() } },
        modifier = Modifier.padding(top = 16.dp).fillMaxWidth(),
    ) { Text(stringResource(R.string.source_save)) }
}
