package io.github.ngth1010v.campusradar.ui.sources

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.ngth1010v.campusradar.R
import io.github.ngth1010v.campusradar.data.db.SourceEntity
import io.github.ngth1010v.campusradar.domain.FetchMode
import io.github.ngth1010v.campusradar.domain.SourceKind
import io.github.ngth1010v.campusradar.ui.BackTopBar
import io.github.ngth1010v.campusradar.ui.ChoiceField
import io.github.ngth1010v.campusradar.ui.InputField
import io.github.ngth1010v.campusradar.ui.SwitchField
import io.github.ngth1010v.campusradar.ui.LocalAppContainer
import kotlinx.coroutines.launch

@Composable
fun SourceEditScreen(id: Long, onBack: () -> Unit) {
    val c = LocalAppContainer.current
    val source by remember(id) { c.sourceRepository.observe(id) }.collectAsState(initial = null)
    Scaffold(topBar = { BackTopBar(source?.label.orEmpty(), onBack) }) { pad ->
        val s = source ?: return@Scaffold
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            EditForm(s, onSaved = onBack)
        }
    }
}

@Composable
private fun EditForm(s: SourceEntity, onSaved: () -> Unit) {
    val c = LocalAppContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var label by remember { mutableStateOf(s.label) }
    var kind by remember { mutableStateOf(s.kind) }
    var mode by remember { mutableStateOf(s.fetchMode) }
    var interval by remember { mutableStateOf(s.intervalMin) }
    var include by remember { mutableStateOf(s.includeKeywords) }
    var exclude by remember { mutableStateOf(s.excludeKeywords) }
    var sendAll by remember { mutableStateOf(!s.prefilterEnabled) }
    var localOnly by remember { mutableStateOf(s.localOnly) }
    var hosts by remember { mutableStateOf(s.allowedHosts) }
    var allowHttp by remember { mutableStateOf(s.allowHttp) }

    InputField(label, { label = it }, stringResource(R.string.source_label), Modifier)
    Text(s.url, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp))

    ChoiceField(stringResource(R.string.source_kind), SourceKind.entries, kind, { kindText(ctx, it) }) { kind = it }
    val modes = mapOf(FetchMode.AUTO to R.string.mode_AUTO, FetchMode.STATIC to R.string.mode_STATIC, FetchMode.WEBVIEW to R.string.mode_WEBVIEW)
    ChoiceField(stringResource(R.string.source_fetch_mode), modes.keys.toList(), mode, { stringResource(modes.getValue(it)) }) { mode = it }
    ChoiceField(stringResource(R.string.source_interval), Intervals.keys.toList(), interval, { Intervals[it]?.let { r -> stringResource(r) } ?: "$it min" }) { interval = it }

    OutlinedTextField(include, { include = it }, label = { Text(stringResource(R.string.source_include)) }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
    OutlinedTextField(exclude, { exclude = it }, label = { Text(stringResource(R.string.source_exclude)) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
    SwitchField(stringResource(R.string.source_send_all), sendAll) { sendAll = it }
    SwitchField(stringResource(R.string.source_local_only), localOnly) { localOnly = it }
    InputField(hosts, { hosts = it }, stringResource(R.string.source_allowed_hosts))
    if (s.url.startsWith("http://")) SwitchField(stringResource(R.string.source_allow_http), allowHttp) { allowHttp = it }

    Button(
        onClick = {
            scope.launch {
                c.sourceRepository.update(
                    s.copy(
                        label = label.ifBlank { s.label }, kind = kind, fetchMode = mode, intervalMin = interval,
                        includeKeywords = include, excludeKeywords = exclude, prefilterEnabled = !sendAll,
                        localOnly = localOnly, allowedHosts = hosts, allowHttp = allowHttp,
                        // A new type or reading mode needs a fresh baseline.
                        pageHash = if (kind != s.kind || mode != s.fetchMode) null else s.pageHash,
                        etag = null, lastModified = null, nextAllowedAt = 0,
                    ),
                )
                onSaved()
            }
        },
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
    ) { Text(stringResource(R.string.save)) }
}

/** Check intervals offered for a source, minutes to label. */
val Intervals = linkedMapOf(60 to R.string.interval_1h, 180 to R.string.interval_3h, 360 to R.string.interval_6h)
