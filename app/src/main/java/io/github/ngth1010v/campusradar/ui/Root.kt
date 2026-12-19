package io.github.ngth1010v.campusradar.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import io.github.ngth1010v.campusradar.ui.calendar.CalendarScreen
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.ngth1010v.campusradar.R
import io.github.ngth1010v.campusradar.data.repo.SettingRepository.Keys
import io.github.ngth1010v.campusradar.ui.detail.EventDetailScreen
import io.github.ngth1010v.campusradar.ui.events.EventsScreen
import io.github.ngth1010v.campusradar.ui.guide.KeyGuideScreen
import io.github.ngth1010v.campusradar.ui.guide.OemGuideScreen
import io.github.ngth1010v.campusradar.ui.guide.WhatSentScreen
import io.github.ngth1010v.campusradar.ui.onboarding.OnboardingScreen
import io.github.ngth1010v.campusradar.ui.settings.SettingsScreen
import io.github.ngth1010v.campusradar.ui.sources.SourceEditScreen
import io.github.ngth1010v.campusradar.ui.sources.SourcesScreen
import kotlinx.coroutines.flow.StateFlow

sealed interface Route {
    data class Detail(val id: Long, val accept: Boolean = false) : Route
    data class SourceEdit(val id: Long) : Route
    data object KeyGuide : Route
    data object OemGuide : Route
    data object WhatSent : Route
}

/** What a notification tap or a share asked the app to open. */
sealed interface LaunchRequest {
    data class OpenEvent(val id: Long, val accept: Boolean) : LaunchRequest
    data class AddUrl(val url: String) : LaunchRequest
}

/** Bottom bar order; Phosphor icons, filled while selected. */
private enum class Tab(val icon: Int, val iconSelected: Int, val label: Int) {
    EVENTS(R.drawable.ph_bell, R.drawable.ph_bell_fill, R.string.nav_events),
    CALENDAR(R.drawable.ph_calendar_blank, R.drawable.ph_calendar_blank_fill, R.string.nav_calendar),
    SOURCES(R.drawable.ph_globe_simple, R.drawable.ph_globe_simple_fill, R.string.nav_sources),
    SETTINGS(R.drawable.ph_gear_six, R.drawable.ph_gear_six_fill, R.string.nav_settings),
}

/** Hand-rolled back stack: a few screens, no navigation library needed. */
class Navigator {
    val stack = mutableStateListOf<Route>()
    fun push(r: Route) { stack += r }
    fun pop() { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
}

@Composable
fun Root(launch: StateFlow<LaunchRequest?>, consume: () -> Unit) {
    val c = LocalAppContainer.current
    val onboardingDone by remember { c.settingRepository.observeBool(Keys.ONBOARDING_DONE) }.collectAsState(initial = null)
    Surface(Modifier.fillMaxSize()) {
        when (onboardingDone) {
            null -> Unit
            false -> OnboardingScreen()
            true -> Main(launch, consume)
        }
    }
}

@Composable
private fun Main(launch: StateFlow<LaunchRequest?>, consume: () -> Unit) {
    val c = LocalAppContainer.current
    val nav = remember { Navigator() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var addUrl by remember { mutableStateOf<String?>(null) }
    val request by launch.collectAsState()
    LaunchedEffect(request) {
        when (val r = request) {
            is LaunchRequest.OpenEvent -> if (r.id >= 0) nav.push(Route.Detail(r.id, r.accept)) else tab = 0
            is LaunchRequest.AddUrl -> { tab = Tab.SOURCES.ordinal; addUrl = r.url }
            null -> return@LaunchedEffect
        }
        consume()
    }
    LaunchedEffect(Unit) { c.syncScheduler.ensurePeriodic() }

    // Keeps each tab's saved state (calendar layer, zoom) while a pushed screen replaces the tabs.
    val tabState = rememberSaveableStateHolder()
    BackHandler(enabled = nav.stack.isNotEmpty()) { nav.pop() }
    val top = nav.stack.lastOrNull()
    if (top != null) {
        when (top) {
            is Route.Detail -> EventDetailScreen(top.id, top.accept, onBack = nav::pop)
            is Route.SourceEdit -> SourceEditScreen(top.id, onBack = nav::pop)
            Route.KeyGuide -> KeyGuideScreen(onBack = nav::pop)
            Route.OemGuide -> OemGuideScreen(onBack = nav::pop)
            Route.WhatSent -> WhatSentScreen(onBack = nav::pop)
        }
        return
    }

    val waiting by remember { c.eventRepository.observeWaitingCount() }.collectAsState(initial = 0)
    Scaffold(
        bottomBar = { BottomBar(tab, waiting) { tab = it } },
    ) { pad ->
        Box(Modifier.padding(pad)) {
            tabState.SaveableStateProvider(tab) {
                when (Tab.entries[tab]) {
                    Tab.EVENTS -> EventsScreen(nav, goToSettings = { tab = Tab.SETTINGS.ordinal }, goToSources = { tab = Tab.SOURCES.ordinal })
                    Tab.CALENDAR -> CalendarScreen(nav)
                    Tab.SOURCES -> SourcesScreen(nav, addUrl = addUrl, onAddUrlConsumed = { addUrl = null })
                    Tab.SETTINGS -> SettingsScreen(nav)
                }
            }
        }
    }
}

/**
 * Own bar, not NavigationBar (its pill indicator can't be reshaped): 40dp (0.7x the 56dp it was)
 * above the system navigation inset. A rounded rectangle slides to the picked tab while the icons
 * fade between their colors (Outgo).
 */
@Composable
private fun BottomBar(selected: Int, waiting: Int, onSelect: (Int) -> Unit) {
    Surface(color = NavigationBarDefaults.containerColor, tonalElevation = NavigationBarDefaults.Elevation) {
        BoxWithConstraints(Modifier.fillMaxWidth().windowInsetsPadding(NavigationBarDefaults.windowInsets).height(40.dp).padding(horizontal = 8.dp)) {
            val itemW = maxWidth / Tab.entries.size
            val x by animateDpAsState(itemW * selected + (itemW - IndicatorW) / 2, label = "nav-indicator")
            Box(
                Modifier.offset(x = x).align(Alignment.CenterStart).size(IndicatorW, 28.dp)
                    .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(8.dp)),
            )
            Row(Modifier.fillMaxSize().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
                Tab.entries.forEach { t ->
                    val on = t.ordinal == selected
                    val tint by animateColorAsState(
                        if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant, label = "nav-icon",
                    )
                    Box(
                        Modifier.weight(1f).fillMaxHeight().selectable(
                            selected = on, onClick = { onSelect(t.ordinal) }, role = Role.Tab,
                            interactionSource = null, indication = ripple(bounded = false, radius = 24.dp),
                        ),
                        contentAlignment = Alignment.Center,
                    ) {
                        val label = stringResource(t.label)
                        BadgedBox(badge = { if (t == Tab.EVENTS && waiting > 0) Badge { Text("$waiting") } }) {
                            Icon(painterResource(if (on) t.iconSelected else t.icon), label, Modifier.size(20.dp), tint = tint)
                        }
                    }
                }
            }
        }
    }
}

private val IndicatorW = 52.dp
