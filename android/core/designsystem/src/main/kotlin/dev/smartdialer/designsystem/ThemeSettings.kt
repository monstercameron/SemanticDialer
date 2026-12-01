package dev.smartdialer.designsystem

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable

// Screens show `labelRes`, which follows the phone's language. `label` is the English name, kept for
// code that already reads it; do not show it, compare it or store it.

/** Light, dark, or whatever the phone is set to. */
enum class ThemeMode(val label: String, @param:StringRes val labelRes: Int) {
    System("System", R.string.designsystem_mode_system),
    Light("Light", R.string.designsystem_mode_light),
    Dark("Dark", R.string.designsystem_mode_dark),
}

/** Wallpaper follows Android's dynamic color; Seed builds the palette from a chosen color. */
enum class ColorSource(val label: String, @param:StringRes val labelRes: Int) {
    Wallpaper("Wallpaper", R.string.designsystem_source_wallpaper),
    Seed("Chosen color", R.string.designsystem_source_seed),
}

/** The colors a palette can be built from. [argb] is the seed itself. */
enum class SeedColor(val label: String, val argb: Long, @param:StringRes val labelRes: Int) {
    Blue("Blue", 0xFF4285F4, R.string.designsystem_color_blue),
    Green("Green", 0xFF34A853, R.string.designsystem_color_green),
    Violet("Violet", 0xFF8E5BD9, R.string.designsystem_color_violet),
    Orange("Orange", 0xFFE8710A, R.string.designsystem_color_orange),
    Rose("Rose", 0xFFD93A6A, R.string.designsystem_color_rose),
}

/** How a palette is built from its seed. [key] names it among the generated schemes. */
enum class ColorStyle(val label: String, internal val key: String, @param:StringRes val labelRes: Int) {
    Tonal("Tonal", "tonal", R.string.designsystem_style_tonal),
    Expressive("Expressive", "expressive", R.string.designsystem_style_expressive),
    Vibrant("Vibrant", "vibrant", R.string.designsystem_style_vibrant),
    Neutral("Neutral", "neutral", R.string.designsystem_style_neutral),
    Cmf("CMF", "cmf", R.string.designsystem_style_cmf),
}

/** The appearance the user chose. */
@Immutable
data class ThemeSettings(
    val mode: ThemeMode = ThemeMode.System,
    val source: ColorSource = ColorSource.Wallpaper,
    val seed: SeedColor = SeedColor.Blue,
    /** Used by CMF only. Choosing the same color as [seed] behaves like a single color. */
    val secondSeed: SeedColor = SeedColor.Orange,
    val style: ColorStyle = ColorStyle.Tonal,
)
