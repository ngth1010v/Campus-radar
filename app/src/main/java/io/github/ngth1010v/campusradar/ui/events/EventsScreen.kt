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
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.foundation.layout.PaddingValues
import io.github.ngth1010v.campusradar.ui.EmptyState
import io.github.ngth1010v.campusradar.ui.ScreenHeader
import io.github.ngth1010v.campusradar.ui.Tile
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.Box
import io.github.ngth1010v.campusradar.ui.detail.LaterMenu
import androidx.compose.runtime.remember
import androidx.compose.ui.res.painterResource
import io.github.ngth1010v.campusradar.ui.InputField
import io.github.ngth1010v.campusradar.ui.SegmentedTabs
import androidx.compose.material3.MaterialTheme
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
import io.github.ngth1010v.campusradar.ui.guide.Guide
import io.github.ngth1010v.campusradar.ui.guide.GuideDialog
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
    fun later(id: Long, minutes: Int) = viewModelScope.launch { c.eventRepository.snooze(id, minutes) }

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
        ScreenHeader(stringResource(R.string.nav_events))
        SegmentedTabs(
            listOf(R.string.tab_waiting, R.string.tab_upcoming, R.string.tab_all).map { stringResource(it) }, tab, { tab = it },
            Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
        )
        var batteryGuide by remember { mutableStateOf(false) }
        if (batteryGuide) GuideDialog(Guide.BATTERY) { batteryGuide = false }
        BannerStack(banners, goToSettings, goToSources, onFix = { batteryGuide = true })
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

private val Statuses = listOf(null to R.string.filter_all, Decision.PENDING to R.string.filter_pending,
    Decision.ACCEPTED to R.string.filter_accepted, Decision.DECLINED to R.string.filter_declined)

@Composable
private fun AllTab(vm: EventsViewModel, open: (Long) -> Unit) {
    val q by vm.query.collectAsStateWithLifecycle()
    val f by vm.filter.collectAsStateWithLifecycle()
    val rows by vm.all.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    Column {
        FilterBar(q, f, onOpen = { editing = true })
        EventList(rows, stringResource(R.string.empty_all), open, decisionRow = false, vm = vm)
    }
    if (editing) FilterSheet(vm, q, f, onDismiss = { editing = false })
}

/** The current filter on the left (or "No filter"), the filter button on the right (Outgo's History row). */
@Composable
private fun FilterBar(q: String, f: Decision?, onOpen: () -> Unit) {
    val empty = q.isBlank() && f == null
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 20.dp, end = 8.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (empty) Text(stringResource(R.string.filter_none), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            f?.let { d -> Chip(stringResource(Statuses.first { it.first == d }.second)) }
            if (q.isNotBlank()) Text("“${q.trim()}”", style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onOpen) {
            Icon(
                painterResource(R.drawable.ph_funnel_simple), stringResource(R.string.filter_title), Modifier.size(20.dp),
                tint = if (empty) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterSheet(vm: EventsViewModel, q: String, f: Decision?, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.filter_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { vm.query.value = ""; vm.filter.value = null }) { Text(stringResource(R.string.clear)) }
            }
            InputField(q, { vm.query.value = it }, stringResource(R.string.search_hint), Modifier, trailingIcon = {
                Icon(painterResource(R.drawable.ph_magnifying_glass), null, Modifier.size(18.dp))
            })
            Text(stringResource(R.string.filter_status), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
            SegmentedTabs(Statuses.map { stringResource(it.second) }, Statuses.indexOfFirst { it.first == f }, { vm.filter.value = Statuses[it].first })
        }
    }
}

@Composable
private fun EventList(rows: List<EventRow>, empty: String, open: (Long) -> Unit, decisionRow: Boolean, vm: EventsViewModel) {
    if (rows.isEmpty()) {
        EmptyState(empty, R.drawable.ph_bell)
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(rows, key = { it.id }, contentType = { if (decisionRow) 1 else 0 }) { row ->
            EventRowItem(row, open, decisionRow, vm)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EventRowItem(row: EventRow, open: (Long) -> Unit, decisionRow: Boolean, vm: EventsViewModel) {
    Tile(onClick = { open(row.id) }) { Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = if (showDecision(row, decisionRow)) 6.dp else 14.dp)) {
        if (row.line.isNotEmpty()) Text(row.line, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 2.dp))
        Text(row.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) {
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
        if (showDecision(row, decisionRow)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 8.dp)) {
                FilledTonalButton(onClick = { vm.accept(row.id) { open(row.id) } }) { Text(stringResource(R.string.action_yes)) }
                TextButton(onClick = { vm.decline(row.id) }) { Text(stringResource(R.string.action_no)) }
                Box {
                    var laterMenu by remember { mutableStateOf(false) }
                    TextButton(onClick = { laterMenu = true }) { Text(stringResource(R.string.action_later)) }
                    LaterMenu(laterMenu, { laterMenu = false }) { vm.later(row.id, it) }
                }
            }
        }
    } }
}

private fun showDecision(row: EventRow, decisionRow: Boolean) = decisionRow && !row.needsCheck && !row.notice
