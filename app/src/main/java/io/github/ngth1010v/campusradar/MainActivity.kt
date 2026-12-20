package io.github.ngth1010v.campusradar

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import io.github.ngth1010v.campusradar.ui.LaunchRequest
import io.github.ngth1010v.campusradar.ui.LocalAppContainer
import io.github.ngth1010v.campusradar.ui.Root
import io.github.ngth1010v.campusradar.ui.theme.CampusRadarTheme
import io.github.ngth1010v.campusradar.ui.theme.isAppInDarkTheme
import io.github.ngth1010v.campusradar.util.LocalePrefs
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private val launch = MutableStateFlow<LaunchRequest?>(null)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocalePrefs.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_CampusRadar)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        val container = (application as CampusRadarApp).container
        setContent {
            // Bar icons follow the app's own light/dark pick, not only the phone's.
            val dark = isAppInDarkTheme()
            LaunchedEffect(dark) {
                val style = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark }
                enableEdgeToEdge(style, style)
            }
            CompositionLocalProvider(LocalAppContainer provides container) {
                CampusRadarTheme { Root(launch) { launch.value = null } }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        intent ?: return
        if (intent.hasExtra(EXTRA_EVENT_ID)) {
            launch.value = LaunchRequest.OpenEvent(intent.getLongExtra(EXTRA_EVENT_ID, -1), intent.getBooleanExtra(EXTRA_ACCEPT, false), intent.getBooleanExtra(EXTRA_LATER, false))
        } else if (intent.action == Intent.ACTION_SEND) {
            val url = intent.getStringExtra(Intent.EXTRA_TEXT)?.let { Regex("https?://\\S+").find(it)?.value }
            if (url != null) launch.value = LaunchRequest.AddUrl(url)
        }
    }

    companion object {
        const val EXTRA_EVENT_ID = "event_id"
        const val EXTRA_ACCEPT = "accept"
        const val EXTRA_LATER = "later"
    }
}
