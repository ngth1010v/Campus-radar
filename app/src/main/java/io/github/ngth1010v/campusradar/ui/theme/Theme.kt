package io.github.ngth1010v.campusradar.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ngth1010v.campusradar.util.ThemePrefs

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
)

/** The theme colors Settings offers, after "phone colors" (null). No reds or yellows: they read as warnings. */
val ThemeSwatches = listOf(0xFF0E5F7A, 0xFF1565C0, 0xFF3F51B5, 0xFF7B1FA2, 0xFFC2185B, 0xFF2E7D32, 0xFF00796B, 0xFF795548, 0xFF546E7A)
    .map { it.toInt() }

/** Whether the app draws dark: the Settings pick, or the phone's mode while it follows the phone. */
@Composable
fun isAppInDarkTheme(): Boolean = when (ThemePrefs.mode) {
    ThemePrefs.MODE_LIGHT -> false
    ThemePrefs.MODE_DARK -> true
    else -> isSystemInDarkTheme()
}

@Composable
fun CampusRadarTheme(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val seed = ThemePrefs.color
    val dark = isAppInDarkTheme()
    val scheme = remember(ctx, seed, dark) {
        when {
            dark && seed != null -> seededDark(Color(seed)).withDarkSurfaces()
            dark && Build.VERSION.SDK_INT >= 31 -> dynamicDarkColorScheme(ctx).withDarkSurfaces()
            dark -> Dark.withDarkSurfaces()
            seed != null -> seededLight(Color(seed))
            Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(ctx)
            else -> Light
        }
    }
    MaterialTheme(colorScheme = scheme, typography = AppType, shapes = AppShapes, content = content)
}

/** Clean minimal: softer, larger corners everywhere. */
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp), extraLarge = RoundedCornerShape(28.dp),
)

/** The default type scale with firmer weights and tighter large sizes, so hierarchy reads from weight, not color. */
private val AppType = Typography().run {
    fun TextStyle.w(weight: FontWeight, spacing: Float? = null) = copy(fontWeight = weight, letterSpacing = spacing?.sp ?: letterSpacing)
    copy(
        headlineLarge = headlineLarge.w(FontWeight.SemiBold, -0.5f),
        headlineMedium = headlineMedium.w(FontWeight.SemiBold, -0.4f),
        headlineSmall = headlineSmall.w(FontWeight.SemiBold, -0.2f),
        titleLarge = titleLarge.w(FontWeight.SemiBold),
        titleMedium = titleMedium.w(FontWeight.SemiBold, 0f),
        titleSmall = titleSmall.w(FontWeight.SemiBold),
        labelLarge = labelLarge.w(FontWeight.SemiBold),
        labelMedium = labelMedium.w(FontWeight.Medium),
        labelSmall = labelSmall.w(FontWeight.Medium),
    )
}

/**
 * Outgo's light scheme around a picked [seed]: the seed (darkened until white text reads on it)
 * is primary, the other roles are it mixed toward white, black or gray.
 * ponytail: plain RGB mixing, not Material's HCT tonal palettes; switch to material-color-utilities if shades look off.
 */
private fun seededLight(seed: Color): ColorScheme {
    var primary = seed
    while (primary.luminance() > 0.2f) primary = lerp(primary, Color.Black, 0.1f)
    val secondary = lerp(primary, Color(0xFF707070), 0.3f)
    fun tint(f: Float) = lerp(Color.White, primary, f)
    return lightColorScheme(
        primary = primary, onPrimary = Color.White,
        primaryContainer = lerp(primary, Color.White, 0.8f), onPrimaryContainer = lerp(primary, Color.Black, 0.6f),
        inversePrimary = lerp(primary, Color.White, 0.6f),
        secondary = secondary, onSecondary = Color.White,
        secondaryContainer = lerp(secondary, Color.White, 0.8f), onSecondaryContainer = lerp(secondary, Color.Black, 0.6f),
        tertiary = Color(0xFF8A5A00), onTertiary = Color.White,
        tertiaryContainer = Color(0xFFFFDDB3), onTertiaryContainer = Color(0xFF2B1700),
        background = tint(0.02f), onBackground = Color(0xFF1B1B1F),
        surface = tint(0.02f), onSurface = Color(0xFF1B1B1F),
        surfaceVariant = tint(0.12f), onSurfaceVariant = lerp(Color(0xFF45464F), primary, 0.15f),
        surfaceTint = primary,
        outline = lerp(Color(0xFF767680), primary, 0.15f), outlineVariant = lerp(Color(0xFFC6C6D0), primary, 0.1f),
        surfaceBright = tint(0.02f), surfaceDim = tint(0.14f),
        surfaceContainerLowest = Color.White, surfaceContainerLow = tint(0.04f), surfaceContainer = tint(0.06f),
        surfaceContainerHigh = tint(0.08f), surfaceContainerHighest = tint(0.11f),
    )
}

/** The dark twin of [seededLight]: the seed lightened until dark text reads on it. */
private fun seededDark(seed: Color): ColorScheme {
    var primary = seed
    while (primary.luminance() < 0.4f) primary = lerp(primary, Color.White, 0.1f)
    val secondary = lerp(primary, Color(0xFF909090), 0.3f)
    val base = Color(0xFF121316)
    return darkColorScheme(
        primary = primary, onPrimary = lerp(primary, Color.Black, 0.8f),
        primaryContainer = lerp(primary, base, 0.7f), onPrimaryContainer = lerp(primary, Color.White, 0.7f),
        inversePrimary = lerp(primary, Color.Black, 0.5f),
        secondary = secondary, onSecondary = lerp(secondary, Color.Black, 0.8f),
        secondaryContainer = lerp(secondary, base, 0.7f), onSecondaryContainer = lerp(secondary, Color.White, 0.7f),
        tertiary = Color(0xFFFFB951), onTertiary = Color(0xFF462A00),
        tertiaryContainer = Color(0xFF643F00), onTertiaryContainer = Color(0xFFFFDDB3),
        onBackground = Color(0xFFE4E2E6), onSurface = Color(0xFFE4E2E6),
        onSurfaceVariant = lerp(Color(0xFFC6C5D0), primary, 0.15f),
        surfaceTint = primary,
        outline = lerp(Color(0xFF90909A), primary, 0.15f), outlineVariant = lerp(Color(0xFF46464F), primary, 0.1f),
    )
}

/** Every dark scheme gets Outgo's softer backgrounds: a dark gray with a trace of the theme color. */
private fun ColorScheme.withDarkSurfaces(): ColorScheme {
    val base = Color(0xFF1E2024)
    fun tint(f: Float) = lerp(base, primary, f)
    return copy(
        background = tint(0.06f), surface = tint(0.06f), surfaceVariant = tint(0.2f),
        surfaceBright = tint(0.18f), surfaceDim = tint(0.06f),
        surfaceContainerLowest = lerp(base, Color.Black, 0.3f), surfaceContainerLow = tint(0.08f),
        surfaceContainer = tint(0.1f), surfaceContainerHigh = tint(0.13f), surfaceContainerHighest = tint(0.16f),
    )
}
