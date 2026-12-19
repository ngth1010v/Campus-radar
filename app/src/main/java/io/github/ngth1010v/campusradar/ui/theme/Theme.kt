package io.github.ngth1010v.campusradar.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val Light = lightColorScheme(
    primary = Color(0xFF0E5F7A), onPrimary = Color.White,
    primaryContainer = Color(0xFFBDE9F7), onPrimaryContainer = Color(0xFF001F29),
    secondary = Color(0xFF4C626B), tertiary = Color(0xFF8A5A00),
    background = Color(0xFFF8FAFB), surface = Color(0xFFF8FAFB),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF7FD0EC), onPrimary = Color(0xFF003545),
    primaryContainer = Color(0xFF004D63), onPrimaryContainer = Color(0xFFBDE9F7),
    secondary = Color(0xFFB3CAD3), tertiary = Color(0xFFFFB951),
    background = Color(0xFF1A1C1E), surface = Color(0xFF1A1C1E),
)

@Composable
fun CampusRadarTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
