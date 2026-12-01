package dev.smartdialer

import dev.smartdialer.designsystem.ColorSource
import dev.smartdialer.designsystem.ColorStyle
import dev.smartdialer.designsystem.SeedColor
import dev.smartdialer.designsystem.ThemeMode
import dev.smartdialer.designsystem.ThemeSettings
import dev.smartdialer.model.AppearanceSettings

/** The theme the user's saved appearance asks for. The two sets of choices share their names. */
internal fun AppearanceSettings.theme() = ThemeSettings(
    mode = ThemeMode.valueOf(themeMode.name),
    source = ColorSource.valueOf(colorSource.name),
    seed = SeedColor.valueOf(seed.name),
    secondSeed = SeedColor.valueOf(secondSeed.name),
    style = ColorStyle.valueOf(colorStyle.name),
)
