package dev.smartdialer.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

/** The call and warning colors that go with the current theme. Provided by [SmartDialerTheme]. */
val LocalCallColors = staticCompositionLocalOf<CallColors> { error("SmartDialerTheme is missing") }

/** Whether these settings draw dark right now. */
@Composable
fun ThemeSettings.isDark(): Boolean = when (mode) {
    ThemeMode.System -> isSystemInDarkTheme()
    ThemeMode.Light -> false
    ThemeMode.Dark -> true
}

/**
 * The colors of a theme that is not taken from the wallpaper: those of the settings' chosen color
 * and style, or, with a [tint], those of that color in the settings' style.
 */
fun builtScheme(settings: ThemeSettings, dark: Boolean, tint: Long? = null): ColorScheme {
    if (tint == null) {
        return generatedScheme(schemeKey(settings.style, settings.seed, settings.secondSeed, dark), dark)
    }
    return tintedScheme(generatedScheme(tintBaseKey(settings.style, dark), dark), tint)
}

/** The generated scheme that a tint turns to its own hue. */
private fun tintBaseKey(style: ColorStyle, dark: Boolean) = schemeKey(style, SeedColor.Blue, SeedColor.Blue, dark)

/**
 * Material 3 Expressive: colors from the settings, expressive motion, default type and shapes. A
 * [tint], a color as 0xAARRGGBB with a hue (see [canTint]), builds the colors from that color in
 * the settings' style instead of from their own source.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SmartDialerTheme(settings: ThemeSettings = ThemeSettings(), tint: Long? = null, content: @Composable () -> Unit) {
    val dark = settings.isDark()
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val key = if (tint == null) {
        schemeKey(settings.style, settings.seed, settings.secondSeed, dark)
    } else {
        tintBaseKey(settings.style, dark)
    }
    // Kept: a new but equal scheme or motion would redraw everything inside the theme.
    val colors = if (tint == null && settings.source == ColorSource.Wallpaper) {
        remember(context, configuration, dark) {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
    } else {
        remember(key, tint) { builtScheme(settings, dark, tint) }
    }
    // With wallpaper colors there is no seed, so the custom colors use the default one.
    val customKey = if (tint != null || settings.source == ColorSource.Seed) {
        key
    } else {
        schemeKey(ColorStyle.Tonal, SeedColor.Blue, SeedColor.Blue, dark)
    }
    val custom = remember(customKey) { callColors(customKey) }

    val motion = remember { MotionScheme.expressive() }

    CompositionLocalProvider(LocalCallColors provides custom) {
        MaterialExpressiveTheme(colorScheme = colors, motionScheme = motion, content = content)
    }
}
