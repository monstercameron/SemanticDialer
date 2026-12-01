package dev.smartdialer.feature.sound.editor

import dev.smartdialer.feature.sound.model.PreviewState
import dev.smartdialer.feature.sound.model.SoundName
import dev.smartdialer.model.VibrationPattern

internal const val DEFAULT_STEP_MILLIS = 125
internal const val DEFAULT_LENGTH = 16
internal const val DEFAULT_BRUSH = VibrationPattern.MAX_STRENGTH

/** The name offered while the user has typed none. The screen words it. */
internal sealed interface SuggestedName {
    /** A new melody, the [number]th of the user's. */
    data class New(val number: Int) : SuggestedName

    /** A copy of the built-in melody called [source]. */
    data class CopyOf(val source: SoundName) : SuggestedName

    /** The user's own melody keeps its name. */
    data class Kept(val name: String) : SuggestedName
}

/** The melody being edited. Nothing changes in the repositories until it is saved. */
internal data class EditorState(
    val suggested: SuggestedName,
    /** What the user typed, or null while the suggestion stands. */
    val name: String? = null,
    val stepMillis: Int = DEFAULT_STEP_MILLIS,
    val steps: List<Int> = List(DEFAULT_LENGTH) { 0 },
    /** The strength that drawing and tapping use. */
    val brush: Int = DEFAULT_BRUSH,
    /** A saved melody of the user's, which saving replaces and which can be deleted. */
    val mine: Boolean = false,
    val recording: Boolean = false,
    val preview: PreviewState = PreviewState(),
    val canVibrate: Boolean = true,
    val saveFailed: Boolean = false,
    /** The ringtone is being read, to make a melody that follows it. */
    val following: Boolean = false,
    /** How following the ringtone went, until the steps change again. */
    val followed: Followed? = null,
    /** Saved or deleted: the page is done. */
    val finished: Boolean = false,
)

/** What can be done on the editor page. */
internal interface EditorActions {
    fun setName(name: String)

    fun setBrush(strength: Int)

    /** Gives one step a strength. */
    fun paint(step: Int, strength: Int)

    /** Gives one step the next strength. */
    fun cycle(step: Int)

    fun setSpeed(stepMillis: Int)

    fun setLength(steps: Int)

    fun clear()

    /** A finger goes down on the tap pad. */
    fun press()

    /** The finger comes up. */
    fun lift()

    fun togglePlay()

    /** Replaces the melody with one that follows the loudness of the chosen ringtone. */
    fun follow()

    /** Saves under [name] and chooses the melody for whoever it is being made for. */
    fun save(name: String)

    fun delete()
}
