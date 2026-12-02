package dev.smartdialer.feature.settings.appearance

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.common.Footnote
import dev.smartdialer.feature.settings.common.Labeled
import dev.smartdialer.feature.settings.common.SettingsScaffold
import dev.smartdialer.feature.settings.common.label
import dev.smartdialer.feature.settings.common.pageViewModel
import dev.smartdialer.feature.settings.common.rememberGate
import dev.smartdialer.model.AnswerStyle
import dev.smartdialer.model.AppearanceSettings
import dev.smartdialer.model.ColorSource
import dev.smartdialer.model.ColorStyle
import dev.smartdialer.model.FavoritesLayout
import dev.smartdialer.model.InCallLayout
import dev.smartdialer.model.ThemeMode
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.components.ConnectedChoice
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.Navigator

/** Theme and layout choices, with a preview that shows what the theme does. */
@Composable
internal fun AppearancePage(navigator: Navigator, modifier: Modifier) {
    val store = LocalRepositories.current.settings.appearance
    val model = pageViewModel { AppearanceViewModel(store) }
    val settings by model.settings.collectAsState()
    val saveFailed by model.saveFailed.collectAsState()

    SettingsScaffold(
        stringResource(R.string.settings_appearance_title),
        navigator,
        modifier,
        gate = rememberGate(FeatureId.Gestures),
        saveFailed = saveFailed,
    ) {
        ColorChoices(settings, model)
        Labeled(stringResource(R.string.settings_appearance_favorites)) {
            ConnectedChoice(
                FavoritesLayout.entries.map { it to stringResource(it.label) },
                settings.favoritesLayout,
                model::setFavoritesLayout,
                Modifier.fillMaxWidth(),
            )
        }
        Labeled(stringResource(R.string.settings_appearance_in_call)) {
            ConnectedChoice(
                InCallLayout.entries.map { it to stringResource(it.label) },
                settings.inCallLayout,
                model::setInCallLayout,
                Modifier.fillMaxWidth(),
            )
        }
        Labeled(stringResource(R.string.settings_answering)) {
            ConnectedChoice(
                AnswerStyle.entries.map { it to stringResource(it.label) },
                settings.answerStyle,
                model::setAnswerStyle,
                Modifier.fillMaxWidth(),
            )
        }
        Labeled(stringResource(R.string.settings_appearance_roles)) { ColorRoles() }
        Labeled(stringResource(R.string.settings_appearance_type)) { TypeScale() }
        Labeled(stringResource(R.string.settings_appearance_shapes)) { ShapeSamples() }
    }
}

@Composable
private fun ColorChoices(settings: AppearanceSettings, model: AppearanceViewModel) {
    val chosen = settings.colorSource == ColorSource.Seed
    Labeled(stringResource(R.string.settings_appearance_theme)) {
        ConnectedChoice(
            ThemeMode.entries.map { it to stringResource(it.label) },
            settings.themeMode,
            model::setThemeMode,
            Modifier.fillMaxWidth(),
        )
    }
    Labeled(stringResource(R.string.settings_appearance_source)) {
        ConnectedChoice(
            ColorSource.entries.map { it to stringResource(it.label) },
            settings.colorSource,
            model::setColorSource,
            Modifier.fillMaxWidth(),
        )
    }
    // Picking a color or a style replaces the wallpaper colors.
    val color = stringResource(R.string.settings_appearance_color)
    Labeled(color) {
        Seeds(R.string.settings_appearance_color_description, settings.seed.takeIf { chosen }, model::setSeed)
    }
    if (settings.colorStyle == ColorStyle.Cmf) {
        Labeled(stringResource(R.string.settings_appearance_second_color)) {
            Seeds(
                R.string.settings_appearance_second_color_description,
                settings.secondSeed.takeIf { chosen },
                model::setSecondSeed,
            )
        }
    }
    Footnote(
        stringResource(if (chosen) R.string.settings_appearance_using_seed else R.string.settings_appearance_wallpaper),
        Modifier.announceChanges(),
    )
    Labeled(stringResource(R.string.settings_appearance_style)) {
        val styles = ColorStyle.entries.map { it to stringResource(it.label) }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Five segments do not fit a narrow phone, so they wrap as chips there.
            if (maxWidth >= 480.dp) {
                ConnectedChoice(styles, settings.colorStyle, model::setColorStyle, Modifier.fillMaxWidth())
            } else {
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    styles.forEach { (style, label) ->
                        val selected = style == settings.colorStyle
                        FilterChip(
                            selected = selected,
                            onClick = { model.setColorStyle(style) },
                            label = { Text(label) },
                            leadingIcon = if (selected) {
                                {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(FilterChipDefaults.IconSize),
                                    )
                                }
                            } else {
                                null
                            },
                        )
                    }
                }
            }
        }
    }
}

private val ThemeMode.label: Int
    get() = when (this) {
        ThemeMode.System -> R.string.settings_appearance_theme_system
        ThemeMode.Light -> R.string.settings_appearance_theme_light
        ThemeMode.Dark -> R.string.settings_appearance_theme_dark
    }

private val ColorSource.label: Int
    get() = when (this) {
        ColorSource.Wallpaper -> R.string.settings_appearance_source_wallpaper
        ColorSource.Seed -> R.string.settings_appearance_source_chosen
    }

private val ColorStyle.label: Int
    get() = when (this) {
        ColorStyle.Tonal -> R.string.settings_appearance_style_tonal
        ColorStyle.Expressive -> R.string.settings_appearance_style_expressive
        ColorStyle.Vibrant -> R.string.settings_appearance_style_vibrant
        ColorStyle.Neutral -> R.string.settings_appearance_style_neutral
        ColorStyle.Cmf -> R.string.settings_appearance_style_cmf
    }

private val FavoritesLayout.label: Int
    get() = when (this) {
        FavoritesLayout.Row -> R.string.settings_appearance_favorites_row
        FavoritesLayout.Grid -> R.string.settings_appearance_favorites_grid
    }

private val InCallLayout.label: Int
    get() = when (this) {
        InCallLayout.FourAcross -> R.string.settings_appearance_in_call_four
        InCallLayout.LargePills -> R.string.settings_appearance_in_call_pills
    }
