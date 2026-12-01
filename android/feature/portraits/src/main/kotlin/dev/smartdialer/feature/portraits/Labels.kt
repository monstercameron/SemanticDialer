// How model values are drawn and worded.

package dev.smartdialer.feature.portraits

import androidx.annotation.StringRes
import dev.smartdialer.designsystem.SeedColor
import dev.smartdialer.model.LetterStyle
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.PresetArt
import dev.smartdialer.model.ScreenShape
import dev.smartdialer.model.TypeLayout
import dev.smartdialer.ui.data.PortraitCard
import dev.smartdialer.ui.data.PortraitType as CardType
import dev.smartdialer.ui.data.PresetArt as CardPreset
import dev.smartdialer.ui.data.TypeLayout as CardLayout

/**
 * What core:ui's `PortraitView` draws for this portrait. It knows typography and backgrounds only,
 * so a portrait with a file becomes its typography stand-in. Goes when core:ui takes the model.
 */
internal fun Portrait.card(name: String): PortraitCard = PortraitCard(
    name = name,
    type = if (type == PortraitType.Preset) CardType.Preset else CardType.Typography,
    layout = CardLayout.valueOf(layout.name),
    seed = seedColor,
    preset = preset.art,
    letterStyle = letterStyle.ordinal,
    nameAtBottom = nameAtBottom,
    matchColors = matchColors,
    keepDuringCall = keepDuringCall,
    fullScreen = fullScreen,
)

/** The background's colors and whether it moves. */
internal val PresetArt.art: CardPreset get() = CardPreset.valueOf(name)

/** The color a built-in background lends to the call screen. */
internal val PresetArt.callColor: Long
    get() = art.colors[if (this == PresetArt.Plum) 0 else 1]

/** Whether this portrait's artwork moves, given whether its file can be shown. */
internal fun Portrait.moves(fileShown: Boolean): Boolean = when (type) {
    // The stand-in for a missing picture moves when its layout does.
    PortraitType.Gif, PortraitType.Video -> fileShown || layout == TypeLayout.Flow

    PortraitType.Photo -> !fileShown && layout == TypeLayout.Flow

    PortraitType.Typography -> layout == TypeLayout.Flow

    PortraitType.Preset -> preset.art.moving
}

@get:StringRes
internal val TypeLayout.label: Int
    get() = when (this) {
        TypeLayout.Initials -> R.string.portraits_layout_initials
        TypeLayout.Stack -> R.string.portraits_layout_stack
        TypeLayout.Poster -> R.string.portraits_layout_poster
        TypeLayout.Vertical -> R.string.portraits_layout_vertical
        TypeLayout.Flow -> R.string.portraits_layout_flow
    }

@get:StringRes
internal val PresetArt.label: Int
    get() = when (this) {
        PresetArt.Dusk -> R.string.portraits_preset_dusk
        PresetArt.Lagoon -> R.string.portraits_preset_lagoon
        PresetArt.Plum -> R.string.portraits_preset_plum
        PresetArt.Slate -> R.string.portraits_preset_slate
        PresetArt.Aurora -> R.string.portraits_preset_aurora
    }

@get:StringRes
internal val SeedColor.nameRes: Int
    get() = when (this) {
        SeedColor.Blue -> R.string.portraits_color_blue
        SeedColor.Green -> R.string.portraits_color_green
        SeedColor.Violet -> R.string.portraits_color_violet
        SeedColor.Orange -> R.string.portraits_color_orange
        SeedColor.Rose -> R.string.portraits_color_rose
    }

@get:StringRes
internal val LetterStyle.label: Int
    get() = when (this) {
        LetterStyle.Wide -> R.string.portraits_letters_wide
        LetterStyle.Bold -> R.string.portraits_letters_bold
        LetterStyle.Light -> R.string.portraits_letters_light
    }

@get:StringRes
internal val ScreenShape.label: Int
    get() = when (this) {
        ScreenShape.Phone -> R.string.portraits_shape_phone
        ScreenShape.FoldClosed -> R.string.portraits_shape_fold_closed
        ScreenShape.FoldOpen -> R.string.portraits_shape_fold_open
    }

@get:StringRes
internal val PortraitType.label: Int
    get() = when (this) {
        PortraitType.Typography -> R.string.portraits_kind_typography
        PortraitType.Preset -> R.string.portraits_kind_preset
        PortraitType.Photo -> R.string.portraits_kind_photo
        PortraitType.Gif -> R.string.portraits_kind_gif
        PortraitType.Video -> R.string.portraits_kind_video
    }

/** The button that switches back to a picture that is kept but not shown. */
@get:StringRes
internal val PortraitType.useAction: Int
    get() = when (this) {
        PortraitType.Gif -> R.string.portraits_use_gif_action
        PortraitType.Video -> R.string.portraits_use_video_action
        else -> R.string.portraits_use_photo_action
    }

@get:StringRes
internal val ContactPictureProblem.message: Int
    get() = when (this) {
        ContactPictureProblem.NoPermission -> R.string.portraits_contact_no_permission
        ContactPictureProblem.NotFound -> R.string.portraits_contact_not_found
        ContactPictureProblem.ReadOnly -> R.string.portraits_contact_read_only
        ContactPictureProblem.NoPicture -> R.string.portraits_contact_no_picture
        ContactPictureProblem.Failed -> R.string.portraits_contact_failed
    }

@get:StringRes
internal val ContactPictureStatus.Saved.message: Int
    get() = if (enabled) R.string.portraits_contact_saved else R.string.portraits_contact_disabled

@get:StringRes
internal val EditorProblem.message: Int
    get() = when (this) {
        EditorProblem.Unsupported -> R.string.portraits_problem_unsupported
        EditorProblem.TooLarge -> R.string.portraits_problem_too_large
        EditorProblem.TooLong -> R.string.portraits_problem_too_long
        EditorProblem.NoSpace -> R.string.portraits_problem_no_space
        EditorProblem.Unreadable -> R.string.portraits_problem_unreadable
        EditorProblem.NotSaved -> R.string.portraits_problem_not_saved
        EditorProblem.NoColors -> R.string.portraits_problem_no_colors
    }
