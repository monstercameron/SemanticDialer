package dev.smartdialer.model

import java.time.Duration

/** How the file of a portrait moves, over the still picture that stands for it. */
enum class Playback {
    /** It does not: there is no file, or the still picture is all of it. */
    Still,

    /** An animated image. */
    Animation,

    /** A video without sound, looping from the chosen moment. */
    Video,
}

/**
 * What fills a portrait. Types that [usesFile] show a file the user picked. What the screens need
 * to know about a kind is declared here, so that they ask the kind instead of listing the kinds.
 */
enum class PortraitType(val usesFile: Boolean, val playback: Playback = Playback.Still) {
    Typography(false),
    Preset(false),
    Photo(true),
    Gif(true, Playback.Animation),
    Video(true, Playback.Video),
}

/** How the name is laid out. */
enum class TypeLayout { Initials, Stack, Poster, Vertical, Flow }

/** The style of the portrait's letters. */
enum class LetterStyle { Wide, Bold, Light }

/** A built-in background. The UI knows its colors. A background that [moves] is animated. */
enum class PresetArt(val moves: Boolean = false) { Dusk, Lagoon, Plum, Slate, Aurora(moves = true) }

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
    /**
     * The whole picture is shown on every screen, over a plain ground where it does not reach the
     * edges. Otherwise it covers the screen and is cropped.
     */
    val showAll: Boolean = false,
    /** What the picked file was called, to tell the user which one it is. Null when not known. */
    val fileName: String? = null,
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
    /** The user chose to show this portrait's still in Contacts. */
    val useAsContactPicture: Boolean = false,
) {
    init {
        require(!type.usesFile || media != null) { "A $type portrait needs a file." }
    }
}

/** The video whose sound is this person's ringtone, or null where their calls ring as chosen. */
val Portrait.soundVideo: PortraitMedia?
    get() = media?.takeIf { type == PortraitType.Video && it.useVideoSound }

/** Whether anything in this portrait can move, and so needs a way to stop it. */
val Portrait.mayMove: Boolean
    get() = when (type) {
        PortraitType.Typography -> layout == TypeLayout.Flow
        PortraitType.Preset -> preset.moves
        PortraitType.Photo, PortraitType.Gif, PortraitType.Video -> type.playback != Playback.Still
    }
