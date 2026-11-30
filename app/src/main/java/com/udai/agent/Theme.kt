package com.udai.agent

import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext

/** FoneClaw-style brand anchors (design facts from the UI spec). */
object Brand {
    val Blue = Color(0xFF015FAA)
    val BlueLight = Color(0xFF4C9BE0)
    val Orange = Color(0xFFFD5602)
    val Ink = Color(0xFF232530)
    val DarkBg = Color(0xFF121316)
    val SplashLight = Color(0xFFFBFFFC)
    val Green = Color(0xFF188038)
    val IconBgNavy = Color(0xFF0B0B24)
}

/**
 * Phone Agent theme (v2.0): stock Material 3 with a tonal scheme built from a
 * seed colour — default seed is the brand blue #015FAA; the user's accent
 * choice acts as the seed. #FD5602 orange is reserved as the tertiary/accent
 * for approval-needed chips, recording and "agent is acting" moments.
 * Optional Android 12+ dynamic (wallpaper) scheme behind a settings toggle.
 */
@Composable
fun PhoneAgentTheme(
    themeMode: String,
    accent: Color,
    dynamicColor: Boolean,
    content: @Composable () -> Unit
) {
    val ctx = LocalContext.current
    val dark = themeMode == "Dark" || themeMode == "AMOLED"
    val scheme: ColorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        themeMode == "AMOLED" -> amoledScheme(accent)
        dark -> darkScheme(accent)
        else -> lightScheme(accent)
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

private fun lightScheme(seed: Color): ColorScheme = lightColorScheme(
    primary = seed,
    onPrimary = Color.White,
    primaryContainer = lerp(seed, Color.White, 0.84f),
    onPrimaryContainer = lerp(seed, Color.Black, 0.30f),
    secondary = lerp(seed, Color.White, 0.25f),
    onSecondary = Color.White,
    secondaryContainer = lerp(seed, Color.White, 0.86f),
    onSecondaryContainer = Brand.Ink,
    tertiary = Brand.Orange,
    onTertiary = Color.White,
    tertiaryContainer = lerp(Brand.Orange, Color.White, 0.85f),
    onTertiaryContainer = lerp(Brand.Orange, Color.Black, 0.35f),
    background = Color(0xFFFBFCFE),
    onBackground = Brand.Ink,
    surface = Color(0xFFFFFFFF),
    onSurface = Brand.Ink,
    surfaceVariant = Color(0xFFE7EDF3),
    onSurfaceVariant = Color(0xFF43505C),
    outline = Color(0xFF75828E),
    outlineVariant = Color(0xFFC9D2DC),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B)
)

private fun darkScheme(seed: Color): ColorScheme {
    val primary = lerp(seed, Color.White, 0.38f)
    return darkColorScheme(
        primary = primary,
        onPrimary = Color(0xFF06263F),
        primaryContainer = lerp(seed, Color.Black, 0.45f),
        onPrimaryContainer = lerp(seed, Color.White, 0.75f),
        secondary = lerp(primary, Color.White, 0.15f),
        onSecondary = Color(0xFF0B1B29),
        secondaryContainer = Color(0xFF2A3138),
        onSecondaryContainer = Color(0xFFD7DEE5),
        tertiary = lerp(Brand.Orange, Color.White, 0.25f),
        onTertiary = Color(0xFF3A1500),
        tertiaryContainer = lerp(Brand.Orange, Color.Black, 0.55f),
        onTertiaryContainer = lerp(Brand.Orange, Color.White, 0.7f),
        background = Brand.DarkBg,
        onBackground = Color(0xFFE4E6EA),
        surface = Color(0xFF1A1C1F),
        onSurface = Color(0xFFE4E6EA),
        surfaceVariant = Color(0xFF26292E),
        onSurfaceVariant = Color(0xFFA7B0B9),
        outline = Color(0xFF59636C),
        outlineVariant = Color(0xFF3A4046),
        error = Color(0xFFF2B8B5),
        onError = Color(0xFF601410),
        errorContainer = Color(0xFF8C1D18),
        onErrorContainer = Color(0xFFF9DEDC)
    )
}

private fun amoledScheme(seed: Color): ColorScheme {
    val base = darkScheme(seed)
    return base.copy(
        background = Color.Black,
        surface = Color(0xFF0B0B0B),
        surfaceVariant = Color(0xFF161616),
        surfaceContainerLowest = Color.Black,
        surfaceContainerLow = Color(0xFF0B0B0B),
        surfaceContainer = Color(0xFF101010),
        surfaceContainerHigh = Color(0xFF161616),
        surfaceContainerHighest = Color(0xFF1E1E1E)
    )
}
