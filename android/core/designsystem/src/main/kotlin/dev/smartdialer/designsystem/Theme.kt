package dev.smartdialer.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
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

/** Material 3 Expressive: colors from the settings, expressive motion, default type and shapes. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SmartDialerTheme(settings: ThemeSettings = ThemeSettings(), content: @Composable () -> Unit) {
    val dark = settings.isDark()
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val key = schemeKey(settings.style, settings.seed, settings.secondSeed, dark)
    // Kept: a new but equal scheme or motion would redraw everything inside the theme.
    val colors = when (settings.source) {
        ColorSource.Wallpaper -> remember(context, configuration, dark) {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        ColorSource.Seed -> remember(key) { generatedScheme(key, dark) }
    }
    // With wallpaper colors there is no seed, so the custom colors use the default one.
    val customKey = if (settings.source == ColorSource.Seed) {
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
