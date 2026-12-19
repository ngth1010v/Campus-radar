package io.github.ngth1010v.campusradar.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import io.github.ngth1010v.campusradar.ui.calendar.CalendarScreen
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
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

/** Bottom bar order. */
private enum class Tab(val icon: ImageVector, val label: Int) {
    EVENTS(Icons.Default.Notifications, R.string.nav_events),
    CALENDAR(Icons.Default.DateRange, R.string.nav_calendar),
    SOURCES(Icons.AutoMirrored.Filled.List, R.string.nav_sources),
    SETTINGS(Icons.Default.Settings, R.string.nav_settings),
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
        bottomBar = {
            // Icons only and shorter than the 80dp default; the bar colour still runs under the gesture area.
            Surface(color = NavigationBarDefaults.containerColor, tonalElevation = NavigationBarDefaults.Elevation) {
                NavigationBar(
                    modifier = Modifier.navigationBarsPadding().height(56.dp),
                    windowInsets = WindowInsets(0),
                    containerColor = Color.Transparent,
                ) {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = tab == t.ordinal, onClick = { tab = t.ordinal }, alwaysShowLabel = false,
                            icon = {
                                val label = stringResource(t.label)
                                if (t == Tab.EVENTS) {
                                    BadgedBox(badge = { if (waiting > 0) Badge { Text("$waiting") } }) { Icon(t.icon, contentDescription = label) }
                                } else {
                                    Icon(t.icon, contentDescription = label)
                                }
                            },
                        )
                    }
                }
            }
        },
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
