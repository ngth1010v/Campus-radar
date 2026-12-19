package io.github.ngth1010v.campusradar.util

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The theme color and light/dark mode (Outgo pattern). The `setting` table holds them too, so a
 * backup carries them; this SharedPreferences mirror lets the first frame use them before the
 * database opens.
 */
object ThemePrefs {
    private const val KEY = "theme_color"
    private const val KEY_MODE = "theme_mode"

    const val MODE_SYSTEM = ""
    const val MODE_LIGHT = "light"
    const val MODE_DARK = "dark"

    /** The seed color, or null for the phone's colors. Snapshot state, so a change recolors the app at once. */
    var color by mutableStateOf<Int?>(null)

    /** [MODE_SYSTEM], [MODE_LIGHT] or [MODE_DARK]. */
    var mode by mutableStateOf(MODE_SYSTEM)

    fun load(context: Context) {
        val prefs = context.getSharedPreferences(LocalePrefs.PREFS_NAME, Context.MODE_PRIVATE)
        color = if (prefs.contains(KEY)) prefs.getInt(KEY, 0) else null
        mode = prefs.getString(KEY_MODE, MODE_SYSTEM) ?: MODE_SYSTEM
    }

    fun save(context: Context, value: Int?) {
        color = value
        val edit = context.getSharedPreferences(LocalePrefs.PREFS_NAME, Context.MODE_PRIVATE).edit()
        (if (value == null) edit.remove(KEY) else edit.putInt(KEY, value)).commit()
    }

    fun saveMode(context: Context, value: String) {
        mode = value
        context.getSharedPreferences(LocalePrefs.PREFS_NAME, Context.MODE_PRIVATE).edit().putString(KEY_MODE, value).commit()
        // Also tells the system (API 31+), so the starting window matches the pick before Compose draws.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(UiModeManager::class.java).setApplicationNightMode(
                when (value) {
                    MODE_LIGHT -> UiModeManager.MODE_NIGHT_NO
                    MODE_DARK -> UiModeManager.MODE_NIGHT_YES
                    else -> UiModeManager.MODE_NIGHT_AUTO
                },
            )
        }
    }
}
