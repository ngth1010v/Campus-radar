package io.github.ngth1010v.campusradar.ui.events

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ngth1010v.campusradar.R
import io.github.ngth1010v.campusradar.data.db.EventEntity
import io.github.ngth1010v.campusradar.data.db.SourceEntity
import io.github.ngth1010v.campusradar.data.repo.SettingRepository.Keys
import io.github.ngth1010v.campusradar.di.AppContainer
import io.github.ngth1010v.campusradar.domain.Decision
import io.github.ngth1010v.campusradar.llm.ProviderId
import io.github.ngth1010v.campusradar.ui.Banner
import io.github.ngth1010v.campusradar.ui.Chip
import io.github.ngth1010v.campusradar.ui.LocalAppContainer
import io.github.ngth1010v.campusradar.ui.Navigator
import io.github.ngth1010v.campusradar.ui.Route
import io.github.ngth1010v.campusradar.util.EventFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class EventRow(
    val id: Long,
    val title: String,
    val line: String,
    val source: String,
    val decision: Decision,
    val needsCheck: Boolean,
    val changed: Boolean,
    val removed: Boolean,
    val notice: Boolean,
)

@Immutable
data class Banners(
    val delayed: Boolean = false,
    val noKey: Boolean = false,
    val keyRejected: Boolean = false,
    val queue: Int = 0,
    val quotaUntil: String? = null,
    val noSources: Boolean = false,
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class EventsViewModel(private val c: AppContainer) : ViewModel() {
    private val sources = c.sourceRepository.observeAll()
    val query = MutableStateFlow("")
    val filter = MutableStateFlow<Decision?>(null)

    private fun rows(events: Flow<List<EventEntity>>): StateFlow<List<EventRow>> =
        combine(events, sources) { list, src -> list.map { it.toRow(src) } }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val waiting = rows(c.eventRepository.observeWaiting())
    val upcoming = rows(c.eventRepository.observeUpcoming())
    val all = rows(
        combine(query.debounce(200).distinctUntilChanged(), filter) { q, f -> q to f }
            .flatMapLatest { (q, f) -> c.eventRepository.search(q).map { list -> if (f == null) list else list.filter { it.decision == f } } },
    )

    val banners: StateFlow<Banners> = combine(
        c.sourceRepository.observeQueueSize(),
        c.settingRepository.observeBool(Keys.KEY_REJECTED),
        c.settingRepository.observe(Keys.LAST_SYNC_OK_AT),
        c.settingRepository.observe(Keys.PROVIDER),
        sources,
    ) { queue, rejected, lastOk, _, src ->
        val id = c.selectedProviderId()
        val provider = c.provider(id)
        val noKey = id != ProviderId.DEMO && !c.apiKeyStore.has(id.name)
        val quota = c.llmBudget.blockedUntil(provider)
        val last = lastOk?.toLongOrNull()
        Banners(
            delayed = src.any { !it.paused } && last != null && System.currentTimeMillis() - last > 6 * 3600_000L,
            noKey = noKey && src.isNotEmpty(),
            keyRejected = rejected,
            queue = queue,
            quotaUntil = quota?.let { EventFormat.timeOf(it) },
            noSources = src.isEmpty(),
        )
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Banners())

    fun accept(id: Long, onNeedsDetail: () -> Unit) = viewModelScope.launch {
        if (c.eventRepository.accept(id, reviewed = false) != io.github.ngth1010v.campusradar.data.repo.EventRepository.AcceptResult.Done) onNeedsDetail()
    }

    fun decline(id: Long) = viewModelScope.launch { c.eventRepository.decline(id) }
    fun later(id: Long) = viewModelScope.launch { c.eventRepository.snooze(id) }

    private fun EventEntity.toRow(src: List<SourceEntity>) = EventRow(
        id = id, title = title, line = EventFormat.line(this), source = src.firstOrNull { it.id == sourceId }?.label.orEmpty(),
        decision = decision, needsCheck = needsCheck, changed = changedUnseen, removed = maybeRemoved, notice = isNotice,
    )
}

@Composable
fun EventsScreen(nav: Navigator, goToSettings: () -> Unit, goToSources: () -> Unit) {
    val c = LocalAppContainer.current
    val vm: EventsViewModel = viewModel { EventsViewModel(c) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val banners by vm.banners.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tab) {
            listOf(R.string.tab_waiting, R.string.tab_upcoming, R.string.tab_all).forEachIndexed { i, res ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(stringResource(res)) })
            }
        }
        BannerStack(banners, goToSettings, goToSources, onFix = { nav.push(Route.OemGuide) })
        val open = { id: Long -> nav.push(Route.Detail(id)) }
        when (tab) {
            0 -> {
                val rows by vm.waiting.collectAsStateWithLifecycle()
                EventList(rows, stringResource(R.string.empty_waiting), open, decisionRow = true, vm = vm)
            }
            1 -> {
                val rows by vm.upcoming.collectAsStateWithLifecycle()
                EventList(rows, stringResource(R.string.empty_upcoming), open, decisionRow = false, vm = vm)
            }
            else -> AllTab(vm, open)
        }
    }
}

@Composable
private fun BannerStack(b: Banners, goToSettings: () -> Unit, goToSources: () -> Unit, onFix: () -> Unit) {
    if (b.noSources) Banner(stringResource(R.string.empty_no_sources), stringResource(R.string.nav_sources), goToSources)
    if (b.delayed) Banner(stringResource(R.string.banner_delayed), stringResource(R.string.banner_delayed_action), onFix)
    if (b.keyRejected) Banner(stringResource(R.string.banner_key_rejected), stringResource(R.string.banner_action_settings), goToSettings)
    else if (b.noKey) Banner(stringResource(R.string.banner_no_key), stringResource(R.string.banner_action_settings), goToSettings)
    else if (b.queue > 0 && b.quotaUntil != null) Banner(stringResource(R.string.banner_quota, b.queue, b.quotaUntil))
    else if (b.queue > 0) Banner(stringResource(R.string.banner_queue, b.queue))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AllTab(vm: EventsViewModel, open: (Long) -> Unit) {
    val q by vm.query.collectAsStateWithLifecycle()
    val f by vm.filter.collectAsStateWithLifecycle()
    val rows by vm.all.collectAsStateWithLifecycle()
    Column {
        OutlinedTextField(
            value = q, onValueChange = { vm.query.value = it }, singleLine = true,
            placeholder = { Text(stringResource(R.string.search_hint)) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        )
        FlowRow(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(null to R.string.filter_all, Decision.PENDING to R.string.filter_pending,
                Decision.ACCEPTED to R.string.filter_accepted, Decision.DECLINED to R.string.filter_declined).forEach { (d, res) ->
                FilterChip(selected = f == d, onClick = { vm.filter.value = d }, label = { Text(stringResource(res)) })
            }
        }
        EventList(rows, stringResource(R.string.empty_all), open, decisionRow = false, vm = vm)
    }
}

@Composable
private fun EventList(rows: List<EventRow>, empty: String, open: (Long) -> Unit, decisionRow: Boolean, vm: EventsViewModel) {
    if (rows.isEmpty()) {
        Text(empty, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(rows, key = { it.id }, contentType = { if (decisionRow) 1 else 0 }) { row ->
            EventRowItem(row, open, decisionRow, vm)
            HorizontalDivider()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EventRowItem(row: EventRow, open: (Long) -> Unit, decisionRow: Boolean, vm: EventsViewModel) {
    Column(Modifier.fillMaxWidth().clickable { open(row.id) }.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(row.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (row.line.isNotEmpty()) Text(row.line, style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
            Text(row.source, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (row.notice) Chip(stringResource(R.string.chip_notice))
            else if (row.needsCheck) Chip(stringResource(R.string.chip_needs_check), MaterialTheme.colorScheme.tertiaryContainer)
            if (row.changed) Chip(stringResource(R.string.chip_changed), MaterialTheme.colorScheme.primaryContainer)
            if (row.removed) Chip(stringResource(R.string.chip_removed), MaterialTheme.colorScheme.errorContainer)
            when (row.decision) {
                Decision.SNOOZED -> Chip(stringResource(R.string.chip_snoozed))
                Decision.ACCEPTED -> if (!decisionRow) Chip(stringResource(R.string.chip_going))
                Decision.DECLINED -> Chip(stringResource(R.string.chip_not_going))
                Decision.PENDING -> Unit
            }
        }
        if (decisionRow && !row.needsCheck && !row.notice) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { vm.accept(row.id) { open(row.id) } }) { Text(stringResource(R.string.action_yes)) }
                TextButton(onClick = { vm.decline(row.id) }) { Text(stringResource(R.string.action_no)) }
                TextButton(onClick = { vm.later(row.id) }) { Text(stringResource(R.string.action_later)) }
            }
        }
    }
}
