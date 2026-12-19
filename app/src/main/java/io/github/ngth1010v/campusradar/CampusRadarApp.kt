package io.github.ngth1010v.campusradar

import android.app.Application
import android.content.Context
import androidx.work.Configuration
import io.github.ngth1010v.campusradar.di.AppContainer
import io.github.ngth1010v.campusradar.util.LocalePrefs
import io.github.ngth1010v.campusradar.util.ThemePrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class CampusRadarApp : Application(), Configuration.Provider {

    lateinit var container: AppContainer
        private set

    /** Long-lived scope for work that outlives a screen (notification actions, warming up the DB). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(LocalePrefs.wrap(base))
    }

    // WorkManager starts on demand (its startup initializer is removed in the manifest).
    override val workManagerConfiguration: Configuration get() = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        ThemePrefs.load(this)
        container = AppContainer(this)
        appScope.launch(Dispatchers.IO) {
            // Open the DB off the main thread right away; never block the first frame on it.
            container.database.openHelper.writableDatabase
            container.mirrorPrefsToDatabase()
            container.notifier.createChannels()
        }
    }
}
