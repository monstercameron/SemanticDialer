package dev.smartdialer.feature.settings.appearance

import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.feature.settings.common.SettingsViewModel
import dev.smartdialer.model.AnswerStyle
import dev.smartdialer.model.AppearanceSettings
import dev.smartdialer.model.ColorSource
import dev.smartdialer.model.ColorStyle
import dev.smartdialer.model.FavoritesLayout
import dev.smartdialer.model.InCallLayout
import dev.smartdialer.model.SeedColor
import dev.smartdialer.model.ThemeMode
import kotlinx.coroutines.flow.StateFlow

internal class AppearanceViewModel(private val store: SettingsStore<AppearanceSettings>) : SettingsViewModel() {
    val settings: StateFlow<AppearanceSettings> = store.value

    fun setThemeMode(mode: ThemeMode) = change { it.copy(themeMode = mode) }

    fun setColorSource(source: ColorSource) = change { it.copy(colorSource = source) }

    /** Picking a color replaces the wallpaper colors. */
    fun setSeed(seed: SeedColor) = change { it.copy(colorSource = ColorSource.Seed, seed = seed) }

    fun setSecondSeed(seed: SeedColor) = change { it.copy(colorSource = ColorSource.Seed, secondSeed = seed) }

    /** Picking a style replaces the wallpaper colors too. */
    fun setColorStyle(style: ColorStyle) = change { it.copy(colorSource = ColorSource.Seed, colorStyle = style) }

    fun setFavoritesLayout(layout: FavoritesLayout) = change { it.copy(favoritesLayout = layout) }

    fun setInCallLayout(layout: InCallLayout) = change { it.copy(inCallLayout = layout) }

    fun setAnswerStyle(style: AnswerStyle) = change { it.copy(answerStyle = style) }

    private fun change(change: (AppearanceSettings) -> AppearanceSettings) = save { store.update(change) }
}
