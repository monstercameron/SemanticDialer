package dev.smartdialer.model

/** Light, dark or as the phone is set. */
enum class ThemeMode { System, Light, Dark }

/** Colors from the wallpaper, or built from a chosen color. */
enum class ColorSource { Wallpaper, Seed }

/** A color the user can build the theme from. The UI knows its value. */
enum class SeedColor { Blue, Green, Violet, Orange, Rose }

/** How the theme's colors are derived. */
enum class ColorStyle { Tonal, Expressive, Vibrant, Neutral, Cmf }

/** How a ringing call is answered. */
enum class AnswerStyle { Swipe, Tap }

/** How favorites are shown. */
enum class FavoritesLayout { Row, Grid }

/** How the buttons of a call in progress are arranged. */
enum class InCallLayout { FourAcross, LargePills }

/** How the app looks. */
data class AppearanceSettings(
    val themeMode: ThemeMode = ThemeMode.System,
    val colorSource: ColorSource = ColorSource.Wallpaper,
    val seed: SeedColor = SeedColor.Blue,
    /** Used by the CMF style only. */
    val secondSeed: SeedColor = SeedColor.Orange,
    val colorStyle: ColorStyle = ColorStyle.Tonal,
    val answerStyle: AnswerStyle = AnswerStyle.Swipe,
    val favoritesLayout: FavoritesLayout = FavoritesLayout.Row,
    val inCallLayout: InCallLayout = InCallLayout.FourAcross,
)

/** What the phone's movements and sensors do during calls. */
data class GestureSettings(val flipToSilence: Boolean = true, val pocketProtection: Boolean = true)

/** Choices about the export file. */
data class BackupSettings(val includeRecordings: Boolean = true)
