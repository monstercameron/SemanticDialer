package dev.smartdialer.model

import java.time.Duration

/** What fills a portrait. Types that [usesFile] show a file the user picked. */
enum class PortraitType(val usesFile: Boolean) {
    Typography(false),
    Preset(false),
    Photo(true),
    Gif(true),
    Video(true),
}

/** How the name is laid out. */
enum class TypeLayout { Initials, Stack, Poster, Vertical, Flow }

/** The style of the portrait's letters. */
enum class LetterStyle { Wide, Bold, Light }

/** A built-in background. The UI knows its colors. */
enum class PresetArt { Dusk, Lagoon, Plum, Slate, Aurora }

/** A screen shape that a picture is framed for separately. */
enum class ScreenShape { Phone, FoldClosed, FoldOpen }

/**
 * How a picture sits on a screen. A [zoom] of 1 just covers it. Offsets move the picture from its
 * middle (0) to an edge (-1 or 1).
 */
data class Framing(val zoom: Float = 1f, val offsetX: Float = 0f, val offsetY: Float = 0f) {
    init {
        require(zoom >= 1f) { "Zoom cannot be below 1." }
        require(offsetX in -1f..1f && offsetY in -1f..1f) { "Offsets must be between -1 and 1." }
    }
}

/** A picked photo, GIF or video, copied into the app's storage. */
data class PortraitMedia(
    val file: FileRef,
    /** A shape without an entry uses the default [Framing]. */
    val framing: Map<ScreenShape, Framing> = emptyMap(),
    /** Where a video starts before it loops. */
    val videoStart: Duration = Duration.ZERO,
    /** The video's sound plays in place of the ringtone. */
    val useVideoSound: Boolean = false,
)

/** What is shown for one person's calls. The name it draws comes from the [Person]. */
data class Portrait(
    val person: PersonId,
    val type: PortraitType = PortraitType.Typography,
    val layout: TypeLayout = TypeLayout.Initials,
    /** The color behind typography and for call screen colors, as 0xAARRGGBB. */
    val seedColor: Long = 0xFF4285F4,
    val preset: PresetArt = PresetArt.Dusk,
    /** May be kept while [type] does not use it, so that switching back loses nothing. */
    val media: PortraitMedia? = null,
    val letterStyle: LetterStyle = LetterStyle.Wide,
    val nameAtBottom: Boolean = false,
    val matchColors: Boolean = true,
    val keepDuringCall: Boolean = true,
    /** Fills the screen while the phone is in use, instead of showing a banner. */
    val fullScreen: Boolean = true,
) {
    init {
        require(!type.usesFile || media != null) { "A $type portrait needs a file." }
    }
}
