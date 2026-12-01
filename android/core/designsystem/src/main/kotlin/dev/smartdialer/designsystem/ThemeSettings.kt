package dev.smartdialer.designsystem

import androidx.compose.runtime.Immutable

enum class ThemeMode(val label: String) { System("System"), Light("Light"), Dark("Dark") }

/** Wallpaper follows Android's dynamic color; Seed builds the palette from a chosen color. */
enum class ColorSource(val label: String) { Wallpaper("Wallpaper"), Seed("Chosen color") }

enum class SeedColor(val label: String, val argb: Long) {
    Blue("Blue", 0xFF4285F4),
    Green("Green", 0xFF34A853),
    Violet("Violet", 0xFF8E5BD9),
    Orange("Orange", 0xFFE8710A),
    Rose("Rose", 0xFFD93A6A),
}

enum class ColorStyle(val label: String, internal val key: String) {
    Tonal("Tonal", "tonal"),
    Expressive("Expressive", "expressive"),
    Vibrant("Vibrant", "vibrant"),
    Neutral("Neutral", "neutral"),
    Cmf("CMF", "cmf"),
}

@Immutable
data class ThemeSettings(
    val mode: ThemeMode = ThemeMode.System,
    val source: ColorSource = ColorSource.Wallpaper,
    val seed: SeedColor = SeedColor.Blue,
    /** Used by CMF only. Choosing the same color as [seed] behaves like a single color. */
    val secondSeed: SeedColor = SeedColor.Orange,
    val style: ColorStyle = ColorStyle.Tonal,
)
